package com.quizroyale.quiz_royale.services.practice;

import com.quizroyale.quiz_royale.dto.practice.*;
import com.quizroyale.quiz_royale.entities.practice.PracticeQuestion;
import com.quizroyale.quiz_royale.entities.practice.PracticeSession;
import com.quizroyale.quiz_royale.entities.practice.PracticeSession.PracticeMode;
import com.quizroyale.quiz_royale.entities.practice.PracticeSession.PracticeStatus;
import com.quizroyale.quiz_royale.entities.practice.UserCategoryStats;
import com.quizroyale.quiz_royale.entities.question.Question;
import com.quizroyale.quiz_royale.entities.question.Question.Category;
import com.quizroyale.quiz_royale.entities.question.Question.OptionChoice;
import com.quizroyale.quiz_royale.entities.user.User;
import com.quizroyale.quiz_royale.repositories.practice.PracticeSessionRepository;
import com.quizroyale.quiz_royale.repositories.practice.UserCategoryStatsRepository;
import com.quizroyale.quiz_royale.services.question.QuestionService;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

@Service
public class PracticeService {

    private static final int DEFAULT_DURATION_SECONDS = 180;
    private static final Duration COMPLETED_SESSION_TTL = Duration.ofMinutes(60);
    private static final Duration ABANDONED_SESSION_TTL = Duration.ofMinutes(120);

    private final PracticeSessionRepository practiceSessionRepository;
    private final QuestionService questionService;
    private final UserCategoryStatsRepository userCategoryStatsRepository;

    public PracticeService(
            PracticeSessionRepository practiceSessionRepository,
            QuestionService questionService,
            UserCategoryStatsRepository userCategoryStatsRepository
    ) {
        this.practiceSessionRepository = practiceSessionRepository;
        this.questionService = questionService;
        this.userCategoryStatsRepository = userCategoryStatsRepository;
    }

    @Transactional
    public PracticeSessionResponse startSession(User currentUser, StartPracticeRequest request) {
        List<Question> matchingQuestions = questionService.findMatchingEntities(
                request.category(),
                request.difficulty()
        );

        if (matchingQuestions.size() < request.questionCount()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Not enough questions available (requested "
                            + request.questionCount() + ", found " + matchingQuestions.size() + ")"
            );
        }

        List<PracticeSession> finishedSessions = practiceSessionRepository.findByUserIdAndStatus(
                currentUser.getId(), PracticeStatus.COMPLETED
        );
        if (!finishedSessions.isEmpty()) {
            practiceSessionRepository.deleteAll(finishedSessions);
        }

        List<Question> selected = QuestionService.selectQuestionsWithExclusions(
                matchingQuestions,
                request.questionCount(),
                request.excludeQuestionIds()
        );

        Integer durationSeconds = null;
        Instant now = Instant.now();
        Instant sessionDeadline = null;

        if (request.mode() == PracticeMode.TIMED) {
            durationSeconds = (request.durationSeconds() != null)
                    ? request.durationSeconds()
                    : DEFAULT_DURATION_SECONDS;
            sessionDeadline = now.plusSeconds(durationSeconds);
        }

        PracticeSession session = new PracticeSession(
                currentUser,
                request.category(),
                request.difficulty(),
                request.mode(),
                durationSeconds,
                selected.size(),
                now,
                sessionDeadline
        );

        for (int i = 0; i < selected.size(); i++) {
            session.addQuestion(new PracticeQuestion(i, selected.get(i)));
        }

        PracticeSession saved = practiceSessionRepository.save(session);
        return PracticeSessionResponse.from(saved);
    }

    @Transactional
    public PracticeAnswerFeedbackResponse submitAnswer(
            User currentUser,
            Long sessionId,
            PracticeAnswerRequest request
    ) {
        PracticeSession session = loadOwnedSession(currentUser, sessionId);

        if (session.getStatus() == PracticeStatus.COMPLETED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Practice session is already completed");
        }

        PracticeQuestion current = session.getQuestions().get(session.getCurrentQuestionIndex());
        Instant now = Instant.now();

        if (finalizeExpiredSessionIfNeeded(session, now)) {
            practiceSessionRepository.save(session);
            return new PracticeAnswerFeedbackResponse(
                    session.getId(),
                    current.getQuestionOrder() + 1,
                    false,
                    null,
                    session.getTotalQuestions(),
                    false
            );
        }

        if (current.isAnswered()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Current question has already been answered. Move to the next question."
            );
        }

        recordAnswer(currentUser, session, current, request.selectedOption(), now);
        practiceSessionRepository.save(session);

        boolean hasNext = (session.getCurrentQuestionIndex() + 1) < session.getTotalQuestions();
        return new PracticeAnswerFeedbackResponse(
                session.getId(),
                current.getQuestionOrder() + 1,
                true,
                request.selectedOption().name(),
                session.getTotalQuestions(),
                hasNext
        );
    }

    @Transactional
    public PracticeSessionResponse nextQuestion(User currentUser, Long sessionId) {
        return nextQuestion(currentUser, sessionId, null);
    }

    @Transactional
    public PracticeSessionResponse nextQuestion(
            User currentUser,
            Long sessionId,
            PracticeAnswerRequest request
    ) {
        PracticeSession session = loadOwnedSession(currentUser, sessionId);

        if (session.getStatus() == PracticeStatus.COMPLETED) {
            return PracticeSessionResponse.from(session);
        }

        Instant now = Instant.now();
        if (finalizeExpiredSessionIfNeeded(session, now)) {
            PracticeSession completed = practiceSessionRepository.save(session);
            return PracticeSessionResponse.from(completed);
        }

        PracticeQuestion current = session.getQuestions().get(session.getCurrentQuestionIndex());
        if (!current.isAnswered()) {
            if (request == null || request.selectedOption() == null) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Please select an option before moving to the next question"
                );
            }
            recordAnswer(currentUser, session, current, request.selectedOption(), now);
        }

        int nextIndex = session.getCurrentQuestionIndex() + 1;
        if (nextIndex < session.getTotalQuestions()) {
            session.setCurrentQuestionIndex(nextIndex);
        } else {
            markSessionCompleted(session, now);
        }

        PracticeSession saved = practiceSessionRepository.save(session);
        return PracticeSessionResponse.from(saved);
    }

    @Transactional
    public PracticeSessionResponse getSession(User currentUser, Long sessionId) {
        PracticeSession session = loadOwnedSession(currentUser, sessionId);
        if (finalizeExpiredSessionIfNeeded(session, Instant.now())) {
            session = practiceSessionRepository.save(session);
        }
        return PracticeSessionResponse.from(session);
    }

    @Transactional(readOnly = true)
    public List<CategoryStatsResponse> getCategoryStats(User currentUser) {
        Map<Category, UserCategoryStats> statsByCategory = new EnumMap<>(Category.class);
        for (UserCategoryStats stat : userCategoryStatsRepository.findByUserId(currentUser.getId())) {
            statsByCategory.put(stat.getCategory(), stat);
        }

        return Arrays.stream(Category.values())
                .map(category -> {
                    UserCategoryStats stat = statsByCategory.get(category);
                    long answered = (stat != null) ? stat.getAnsweredCount() : 0L;
                    long correct = (stat != null) ? stat.getCorrectCount() : 0L;
                    return new CategoryStatsResponse(category.name(), category.getDisplayName(), answered, correct);
                })
                .toList();
    }

    private PracticeSession loadOwnedSession(User currentUser, Long sessionId) {
        PracticeSession session = practiceSessionRepository.findById(sessionId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Practice session not found with id: " + sessionId
                ));

        if (!session.getUser().getId().equals(currentUser.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have access to this practice session");
        }

        return session;
    }

    private boolean isSessionExpired(PracticeSession session, Instant now) {
        return session.getMode() == PracticeMode.TIMED
                && session.getSessionDeadline() != null
                && now.isAfter(session.getSessionDeadline());
    }

    private boolean finalizeExpiredSessionIfNeeded(PracticeSession session, Instant now) {
        if (session.getStatus() == PracticeStatus.COMPLETED || !isSessionExpired(session, now)) {
            return false;
        }
        for (PracticeQuestion q : session.getQuestions()) {
            if (!q.isAnswered()) {
                q.setTimedOut(true);
                q.setCorrect(false);
            }
        }
        markSessionCompleted(session, now);
        return true;
    }

    private void recordAnswer(
            User currentUser,
            PracticeSession session,
            PracticeQuestion question,
            OptionChoice selectedOption,
            Instant now
    ) {
        boolean isCorrect = (selectedOption == question.getCorrectOption());
        question.setAnswered(true);
        question.setAnsweredAt(now);
        question.setTimedOut(false);
        question.setSelectedOption(selectedOption);
        question.setCorrect(isCorrect);
        if (isCorrect) {
            session.setScore(session.getScore() + 1);
        }
        recordCategoryAttempt(currentUser, question.getCategory(), isCorrect);
    }

    private void markSessionCompleted(PracticeSession session, Instant now) {
        session.setStatus(PracticeStatus.COMPLETED);
        session.setCompletedAt(now);
        session.setSessionDeadline(null);
    }

    @Transactional
    public void cleanupSessionsOnLogout(Long userId) {
        if (userId == null) {
            return;
        }
        List<PracticeSession> sessions = practiceSessionRepository.findByUserId(userId);
        if (!sessions.isEmpty()) {
            practiceSessionRepository.deleteAll(sessions);
        }
    }

    @Scheduled(fixedDelayString = "${app.cleanup.interval-ms:900000}")
    @Transactional
    public void cleanupStalePracticeSessions() {
        cleanupStaleSessions(Instant.now());
    }

    int cleanupStaleSessions(Instant now) {
        Instant completedCutoff = now.minus(COMPLETED_SESSION_TTL);
        Instant abandonedCutoff = now.minus(ABANDONED_SESSION_TTL);
        List<PracticeSession> stale = practiceSessionRepository.findStaleSessions(
                PracticeStatus.COMPLETED,
                PracticeStatus.IN_PROGRESS,
                PracticeMode.TIMED,
                completedCutoff,
                abandonedCutoff
        );
        if (stale.isEmpty()) {
            return 0;
        }
        practiceSessionRepository.deleteAll(stale);
        return stale.size();
    }

    private void recordCategoryAttempt(User user, Category category, boolean isCorrect) {
        UserCategoryStats stats = userCategoryStatsRepository
                .findByUserIdAndCategory(user.getId(), category)
                .orElseGet(() -> new UserCategoryStats(user, category));
        stats.recordAttempt(isCorrect);
        userCategoryStatsRepository.save(stats);
    }
}

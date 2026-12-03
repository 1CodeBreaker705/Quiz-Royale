package com.quizroyale.quiz_royale.services.practice;

import com.quizroyale.quiz_royale.dto.practice.*;
import com.quizroyale.quiz_royale.entities.practice.PracticeQuestion;
import com.quizroyale.quiz_royale.entities.practice.PracticeSession;
import com.quizroyale.quiz_royale.entities.practice.PracticeSession.PracticeMode;
import com.quizroyale.quiz_royale.entities.practice.PracticeSession.PracticeStatus;
import com.quizroyale.quiz_royale.entities.practice.UserCategoryStats;
import com.quizroyale.quiz_royale.entities.question.Question;
import com.quizroyale.quiz_royale.entities.question.Question.Category;
import com.quizroyale.quiz_royale.entities.question.Question.Difficulty;
import com.quizroyale.quiz_royale.entities.question.Question.OptionChoice;
import com.quizroyale.quiz_royale.entities.user.User;
import com.quizroyale.quiz_royale.repositories.practice.PracticeSessionRepository;
import com.quizroyale.quiz_royale.repositories.practice.UserCategoryStatsRepository;
import com.quizroyale.quiz_royale.services.question.QuestionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PracticeServiceTest {

    @Mock
    private PracticeSessionRepository practiceSessionRepository;

    @Mock
    private QuestionService questionService;

    @Mock
    private UserCategoryStatsRepository userCategoryStatsRepository;

    @InjectMocks
    private PracticeService practiceService;

    private User player;
    private User otherPlayer;
    private Question q1;
    private Question q2;

    @BeforeEach
    void setUp() {
        player = new User("alice", "alice@example.com", "hash", User.Role.PLAYER);
        player.setId(1L);

        otherPlayer = new User("bob", "bob@example.com", "hash", User.Role.PLAYER);
        otherPlayer.setId(2L);

        q1 = new Question("Q1", "A1", "B1", "C1", "D1", OptionChoice.A, "Exp1", Category.DSA, Difficulty.EASY);
        q1.setId(10L);

        q2 = new Question("Q2", "A2", "B2", "C2", "D2", OptionChoice.C, "Exp2", Category.DSA, Difficulty.MEDIUM);
        q2.setId(11L);
    }

    @Test
    void startSession_timedModeDefaultsTo180SecondsAndHidesAnswers() {
        StartPracticeRequest request = new StartPracticeRequest(Category.DSA, null, 2, PracticeMode.TIMED, null);
        when(questionService.findMatchingEntities(Category.DSA, null)).thenReturn(List.of(q1, q2));
        when(practiceSessionRepository.save(any(PracticeSession.class))).thenAnswer(inv -> {
            PracticeSession s = inv.getArgument(0);
            s.setId(100L);
            return s;
        });

        PracticeSessionResponse response = practiceService.startSession(player, request);

        assertThat(response.sessionId()).isEqualTo(100L);
        assertThat(response.mode()).isEqualTo("TIMED");
        assertThat(response.durationSeconds()).isEqualTo(180);
        assertThat(response.sessionDeadline()).isNotNull();
        assertThat(response.score()).isZero();
        assertThat(response.review()).isEmpty();
        assertThat(response.currentQuestion().correctOption()).isNull();
        assertThat(response.currentQuestion().explanation()).isNull();
        assertThat(response.currentQuestion().correct()).isNull();
        assertThat(response.questions()).hasSize(2);
        assertThat(response.questions()).allSatisfy(q -> {
            assertThat(q.questionId()).isIn(10L, 11L);
            assertThat(q.correctOption()).isNull();
            assertThat(q.explanation()).isNull();
            assertThat(q.correct()).isNull();
        });
    }

    @Test
    void startSession_cleansCompletedSessionsFirstAndExcludesSeenQuestions() {
        PracticeSession finishedPrev = buildSession(player, PracticeMode.UNTIMED, null);
        finishedPrev.setStatus(PracticeStatus.COMPLETED);
        when(questionService.findMatchingEntities(Category.DSA, null)).thenReturn(List.of(q1, q2));
        when(practiceSessionRepository.findByUserIdAndStatus(1L, PracticeStatus.COMPLETED))
                .thenReturn(List.of(finishedPrev));
        when(practiceSessionRepository.save(any(PracticeSession.class))).thenAnswer(inv -> {
            PracticeSession s = inv.getArgument(0);
            s.setId(200L);
            return s;
        });

        StartPracticeRequest req = new StartPracticeRequest(Category.DSA, null, 1, PracticeMode.UNTIMED, null, Set.of(10L));
        PracticeSessionResponse res = practiceService.startSession(player, req);

        verify(practiceSessionRepository).deleteAll(List.of(finishedPrev));
        assertThat(res.questions()).hasSize(1);
        assertThat(res.questions().get(0).questionId()).isEqualTo(11L);
    }

    @Test
    void cleanupOnLogoutAndStaleSchedule_deleteExpectedPracticeSessions() {
        PracticeSession s = buildSession(player, PracticeMode.UNTIMED, null);
        when(practiceSessionRepository.findByUserId(1L)).thenReturn(List.of(s));

        practiceService.cleanupSessionsOnLogout(1L);
        verify(practiceSessionRepository).deleteAll(List.of(s));

        when(practiceSessionRepository.findStaleSessions(any(), any(), any(), any(), any())).thenReturn(List.of());
        assertThat(practiceService.cleanupStaleSessions(Instant.now())).isZero();
        verify(practiceSessionRepository, never()).deleteAll(List.of());
    }

    @Test
    void startSession_throwsBadRequestWhenInsufficientQuestionsExist() {
        StartPracticeRequest request = new StartPracticeRequest(Category.DSA, Difficulty.HARD, 5, PracticeMode.UNTIMED, null);
        when(questionService.findMatchingEntities(Category.DSA, Difficulty.HARD)).thenReturn(List.of(q1));

        assertThatThrownBy(() -> practiceService.startSession(player, request))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rse.getReason()).isEqualTo("Not enough questions available (requested 5, found 1)");
                });
    }

    @Test
    void submitAnswer_recordsWithoutSpoilersUpdatesStatsAndRejectsDuplicate() {
        PracticeSession session = buildSession(player, PracticeMode.UNTIMED, null);
        when(practiceSessionRepository.findById(100L)).thenReturn(Optional.of(session));
        when(userCategoryStatsRepository.findByUserIdAndCategory(1L, Category.DSA)).thenReturn(Optional.empty());

        PracticeAnswerFeedbackResponse ack = practiceService.submitAnswer(
                player, 100L, new PracticeAnswerRequest(OptionChoice.A)
        );

        assertThat(ack.accepted()).isTrue();
        assertThat(ack.selectedOption()).isEqualTo("A");
        assertThat(ack.hasNextQuestion()).isTrue();
        verify(userCategoryStatsRepository).save(any(UserCategoryStats.class));

        // Even after answering Q1, live session hides score, right/wrong, and explanations until COMPLETED
        PracticeSessionResponse inProgress = practiceService.getSession(player, 100L);
        assertThat(inProgress.score()).isZero();
        assertThat(inProgress.answeredCount()).isEqualTo(1);
        assertThat(inProgress.review()).isEmpty();
        assertThat(inProgress.currentQuestion().correctOption()).isNull();
        assertThat(inProgress.currentQuestion().explanation()).isNull();

        assertThatThrownBy(() -> practiceService.submitAnswer(
                player, 100L, new PracticeAnswerRequest(OptionChoice.B)
        ))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void nextQuestion_requiresOptionAdvancesHiddenAndUnlocksReviewAfterFinalQuestion() {
        PracticeSession session = buildSession(player, PracticeMode.UNTIMED, null);
        when(practiceSessionRepository.findById(100L)).thenReturn(Optional.of(session));
        when(userCategoryStatsRepository.findByUserIdAndCategory(1L, Category.DSA)).thenReturn(Optional.empty());
        when(practiceSessionRepository.save(any(PracticeSession.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThatThrownBy(() -> practiceService.nextQuestion(player, 100L))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        // 1-click submit & move to Q2 without revealing Q1 score/explanation
        PracticeSessionResponse moved = practiceService.nextQuestion(
                player, 100L, new PracticeAnswerRequest(OptionChoice.A)
        );
        assertThat(moved.status()).isEqualTo("IN_PROGRESS");
        assertThat(moved.currentQuestionIndex()).isEqualTo(1);
        assertThat(moved.answeredCount()).isEqualTo(1);
        assertThat(moved.score()).isZero();
        assertThat(moved.review()).isEmpty();
        assertThat(moved.currentQuestion().questionText()).isEqualTo("Q2");

        // Final question completes session and unlocks score + full review with explanations
        PracticeSessionResponse completed = practiceService.nextQuestion(
                player, 100L, new PracticeAnswerRequest(OptionChoice.B)
        );
        assertThat(completed.status()).isEqualTo(PracticeStatus.COMPLETED.name());
        assertThat(completed.currentQuestion()).isNull();
        assertThat(completed.questions()).isEmpty();
        assertThat(completed.score()).isEqualTo(1);
        assertThat(completed.accuracyPercentage()).isEqualTo(50.0);
        assertThat(completed.review()).hasSize(2);
        assertThat(completed.review().get(0).correct()).isTrue();
        assertThat(completed.review().get(0).correctOption()).isEqualTo("A");
        assertThat(completed.review().get(0).explanation()).isEqualTo("Exp1");
        assertThat(completed.review().get(1).correct()).isFalse();
        assertThat(completed.review().get(1).correctOption()).isEqualTo("C");
        assertThat(completed.review().get(1).explanation()).isEqualTo("Exp2");
    }

    @Test
    void expiredTimedSession_finalizesRemainingQuestionsAndUnlocksReview() {
        PracticeSession session = buildSession(player, PracticeMode.TIMED, Instant.now().minusSeconds(5));
        when(practiceSessionRepository.findById(100L)).thenReturn(Optional.of(session));
        when(practiceSessionRepository.save(any(PracticeSession.class))).thenAnswer(inv -> inv.getArgument(0));

        PracticeSessionResponse completed = practiceService.nextQuestion(
                player, 100L, new PracticeAnswerRequest(OptionChoice.A)
        );

        assertThat(completed.status()).isEqualTo(PracticeStatus.COMPLETED.name());
        assertThat(completed.score()).isZero();
        assertThat(completed.answeredCount()).isZero();
        assertThat(completed.review()).hasSize(2);
        assertThat(completed.review().get(0).answered()).isFalse();
        assertThat(completed.review().get(0).timedOut()).isTrue();
        assertThat(completed.review().get(0).correctOption()).isEqualTo("A");
        assertThat(completed.review().get(0).explanation()).isEqualTo("Exp1");
    }

    @Test
    void sessionEndpoints_rejectDifferentOwnerWithForbidden() {
        PracticeSession session = buildSession(player, PracticeMode.UNTIMED, null);
        when(practiceSessionRepository.findById(100L)).thenReturn(Optional.of(session));

        assertThatThrownBy(() -> practiceService.getSession(otherPlayer, 100L))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void getCategoryStats_returnsAllNineSubjectsWithAccuracy() {
        UserCategoryStats dsaStats = new UserCategoryStats(player, Category.DSA);
        dsaStats.recordAttempt(true);
        dsaStats.recordAttempt(false);

        when(userCategoryStatsRepository.findByUserId(1L)).thenReturn(List.of(dsaStats));

        List<CategoryStatsResponse> stats = practiceService.getCategoryStats(player);

        assertThat(stats).hasSize(9);
        assertThat(stats.get(0).category()).isEqualTo("DSA");
        assertThat(stats.get(0).answeredCount()).isEqualTo(2);
        assertThat(stats.get(0).correctCount()).isEqualTo(1);
        assertThat(stats.get(0).accuracyPercentage()).isEqualTo(50.0);
        assertThat(stats.get(1).answeredCount()).isZero();
    }

    private PracticeSession buildSession(User owner, PracticeMode mode, Instant deadline) {
        Integer duration = (mode == PracticeMode.TIMED) ? 180 : null;
        PracticeSession session = new PracticeSession(
                owner, Category.DSA, null, mode, duration, 2, Instant.now(), deadline
        );
        session.setId(100L);
        session.addQuestion(new PracticeQuestion(0, q1));
        session.addQuestion(new PracticeQuestion(1, q2));
        return session;
    }
}

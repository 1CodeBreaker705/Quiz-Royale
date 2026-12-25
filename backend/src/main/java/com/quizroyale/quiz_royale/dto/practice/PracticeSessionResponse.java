package com.quizroyale.quiz_royale.dto.practice;

import com.quizroyale.quiz_royale.entities.practice.PracticeQuestion;
import com.quizroyale.quiz_royale.entities.practice.PracticeSession;
import com.quizroyale.quiz_royale.entities.practice.PracticeSession.PracticeMode;
import com.quizroyale.quiz_royale.entities.practice.PracticeSession.PracticeStatus;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

public record PracticeSessionResponse(
        Long sessionId,
        String mode,
        String status,
        String category,
        String difficulty,
        int totalQuestions,
        int currentQuestionIndex,
        int answeredCount,
        int score,
        double accuracyPercentage,
        Integer durationSeconds,
        Instant sessionDeadline,
        Long remainingSeconds,
        PracticeQuestionView currentQuestion,
        List<PracticeQuestionView> questions,
        List<PracticeQuestionView> review
) {
    public static PracticeSessionResponse from(PracticeSession session) {
        boolean completed = (session.getStatus() == PracticeStatus.COMPLETED);
        int answeredCount = (int) session.getQuestions().stream()
                .filter(PracticeQuestion::isAnswered)
                .count();

        double accuracy = (completed && session.getTotalQuestions() > 0)
                ? Math.round((session.getScore() * 1000.0) / session.getTotalQuestions()) / 10.0
                : 0.0;

        Long remainingSeconds = (session.getMode() == PracticeMode.TIMED) ? 0L : null;
        PracticeQuestionView currentQuestion = null;
        List<PracticeQuestionView> questions = List.of();

        if (!completed) {
            if (session.getMode() == PracticeMode.TIMED && session.getSessionDeadline() != null) {
                long msLeft = Duration.between(Instant.now(), session.getSessionDeadline()).toMillis();
                long rawSeconds = (msLeft <= 0) ? 0L : (long) Math.ceil(msLeft / 1000.0);
                remainingSeconds = (session.getDurationSeconds() != null)
                        ? Math.min(session.getDurationSeconds().longValue(), rawSeconds)
                        : rawSeconds;
            }
            questions = session.getQuestions().stream()
                    .map(q -> PracticeQuestionView.from(q, false))
                    .toList();
            if (session.getCurrentQuestionIndex() < questions.size()) {
                currentQuestion = questions.get(session.getCurrentQuestionIndex());
            }
        }

        List<PracticeQuestionView> review = completed
                ? session.getQuestions().stream()
                        .map(q -> PracticeQuestionView.from(q, true))
                        .toList()
                : List.of();

        return new PracticeSessionResponse(
                session.getId(),
                session.getMode().name(),
                session.getStatus().name(),
                (session.getCategory() != null) ? session.getCategory().name() : null,
                (session.getDifficulty() != null) ? session.getDifficulty().name() : null,
                session.getTotalQuestions(),
                session.getCurrentQuestionIndex(),
                answeredCount,
                completed ? session.getScore() : 0,
                accuracy,
                session.getDurationSeconds(),
                session.getSessionDeadline(),
                remainingSeconds,
                currentQuestion,
                questions,
                review
        );
    }
}

package com.quizroyale.quiz_royale.dto.practice;

public record PracticeAnswerFeedbackResponse(
        Long sessionId,
        int questionNumber,
        boolean accepted,
        String selectedOption,
        int totalQuestions,
        boolean hasNextQuestion
) {}

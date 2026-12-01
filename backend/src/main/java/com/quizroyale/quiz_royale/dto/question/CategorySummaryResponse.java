package com.quizroyale.quiz_royale.dto.question;

public record CategorySummaryResponse(
        String category,
        String displayName,
        long totalQuestions,
        long easyCount,
        long mediumCount,
        long hardCount
) {}

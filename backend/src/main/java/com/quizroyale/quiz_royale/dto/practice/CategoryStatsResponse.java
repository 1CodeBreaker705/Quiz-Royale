package com.quizroyale.quiz_royale.dto.practice;

public record CategoryStatsResponse(
        String category,
        String displayName,
        long answeredCount,
        long correctCount,
        double accuracyPercentage
) {
    public CategoryStatsResponse(String category, String displayName, long answeredCount, long correctCount) {
        this(
                category,
                displayName,
                answeredCount,
                correctCount,
                (answeredCount > 0) ? Math.round((correctCount * 1000.0) / answeredCount) / 10.0 : 0.0
        );
    }
}

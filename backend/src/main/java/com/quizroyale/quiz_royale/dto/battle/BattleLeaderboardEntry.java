package com.quizroyale.quiz_royale.dto.battle;

public record BattleLeaderboardEntry(
        int rank,
        String username,
        int score,
        int correctAnswers,
        int answeredCount,
        int currentQuestionNumber,
        boolean finished,
        long totalResponseTimeMs,
        boolean host,
        boolean ready,
        boolean connected
) {}

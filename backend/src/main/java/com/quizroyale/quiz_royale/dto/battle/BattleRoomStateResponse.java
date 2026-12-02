package com.quizroyale.quiz_royale.dto.battle;

import java.time.Instant;
import java.util.List;

public record BattleRoomStateResponse(
        String roomCode,
        String status,
        String hostUsername,
        String category,
        String difficulty,
        int questionCount,
        int durationSeconds,
        int maxPlayers,
        Instant matchDeadline,
        long remainingSeconds,
        List<BattleLeaderboardEntry> participants,
        BattleQuestionView currentQuestion,
        List<BattleQuestionView> questions,
        boolean viewerFinished,
        List<BattleQuestionReviewView> review,
        String winnerUsername,
        Instant createdAt,
        Instant startedAt,
        Instant completedAt
) {}

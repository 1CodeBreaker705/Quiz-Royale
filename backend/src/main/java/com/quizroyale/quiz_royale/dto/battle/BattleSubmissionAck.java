package com.quizroyale.quiz_royale.dto.battle;

import java.time.Instant;

public record BattleSubmissionAck(
        boolean accepted,
        int questionNumber,
        String selectedOption,
        String reason,
        Instant timestamp
) {}

package com.quizroyale.quiz_royale.dto.battle;

import jakarta.validation.constraints.Size;

import java.util.Set;

public record StartBattleRequest(
        @Size(max = 5000, message = "Too many excluded question IDs")
        Set<Long> excludeQuestionIds
) {}

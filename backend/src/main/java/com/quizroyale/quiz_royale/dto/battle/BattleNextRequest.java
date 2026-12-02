package com.quizroyale.quiz_royale.dto.battle;

import com.quizroyale.quiz_royale.entities.question.Question.OptionChoice;
import jakarta.validation.constraints.NotNull;

public record BattleNextRequest(
        @NotNull(message = "Selected option (A, B, C, or D) is required")
        OptionChoice selectedOption
) {}

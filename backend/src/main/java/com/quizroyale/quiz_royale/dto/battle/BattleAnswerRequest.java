package com.quizroyale.quiz_royale.dto.battle;

import com.quizroyale.quiz_royale.entities.question.Question.OptionChoice;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record BattleAnswerRequest(
        @Min(value = 1, message = "Question number must be at least 1")
        int questionNumber,

        @NotNull(message = "Selected option (A, B, C, or D) is required")
        OptionChoice selectedOption
) {}

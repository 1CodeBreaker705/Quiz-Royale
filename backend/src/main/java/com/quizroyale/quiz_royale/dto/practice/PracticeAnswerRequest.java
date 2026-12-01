package com.quizroyale.quiz_royale.dto.practice;

import com.quizroyale.quiz_royale.entities.question.Question.OptionChoice;
import jakarta.validation.constraints.NotNull;

public record PracticeAnswerRequest(
        @NotNull(message = "Selected option (A, B, C, or D) is required")
        OptionChoice selectedOption
) {}

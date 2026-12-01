package com.quizroyale.quiz_royale.dto.question;

import com.quizroyale.quiz_royale.entities.question.Question.Category;
import com.quizroyale.quiz_royale.entities.question.Question.Difficulty;
import com.quizroyale.quiz_royale.entities.question.Question.OptionChoice;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record QuestionRequest(
        @NotBlank(message = "Question text is required")
        String questionText,

        @NotBlank(message = "Option A is required")
        @Size(max = 500, message = "Option A must be at most 500 characters")
        String optionA,

        @NotBlank(message = "Option B is required")
        @Size(max = 500, message = "Option B must be at most 500 characters")
        String optionB,

        @NotBlank(message = "Option C is required")
        @Size(max = 500, message = "Option C must be at most 500 characters")
        String optionC,

        @NotBlank(message = "Option D is required")
        @Size(max = 500, message = "Option D must be at most 500 characters")
        String optionD,

        @NotNull(message = "Correct option (A, B, C, or D) is required")
        OptionChoice correctOption,

        @NotBlank(message = "Explanation is required")
        String explanation,

        @NotNull(message = "Category is required")
        Category category,

        @NotNull(message = "Difficulty is required")
        Difficulty difficulty
) {}

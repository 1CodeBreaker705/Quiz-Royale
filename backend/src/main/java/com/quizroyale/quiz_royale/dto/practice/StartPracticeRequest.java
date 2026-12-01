package com.quizroyale.quiz_royale.dto.practice;

import com.quizroyale.quiz_royale.entities.practice.PracticeSession.PracticeMode;
import com.quizroyale.quiz_royale.entities.question.Question.Category;
import com.quizroyale.quiz_royale.entities.question.Question.Difficulty;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record StartPracticeRequest(
        Category category,
        Difficulty difficulty,

        @Min(value = 1, message = "Question count must be at least 1")
        @Max(value = 50, message = "Question count cannot exceed 50")
        Integer questionCount,

        @NotNull(message = "Practice mode (TIMED or UNTIMED) is required")
        PracticeMode mode,

        @Min(value = 5, message = "Practice duration must be at least 5 seconds")
        @Max(value = 1800, message = "Practice duration cannot exceed 30 minutes (1800 seconds)")
        Integer durationSeconds
) {
    public StartPracticeRequest {
        if (questionCount == null) {
            questionCount = 10;
        }
    }
}

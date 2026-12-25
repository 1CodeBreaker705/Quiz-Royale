package com.quizroyale.quiz_royale.dto.battle;

import com.quizroyale.quiz_royale.entities.question.Question.Category;
import com.quizroyale.quiz_royale.entities.question.Question.Difficulty;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record CreateRoomRequest(
        Category category,
        Difficulty difficulty,

        @Min(value = 1, message = "Question count must be at least 1")
        @Max(value = 50, message = "Question count cannot exceed 50")
        Integer questionCount,

        @Min(value = 5, message = "Battle time limit must be at least 5 seconds")
        @Max(value = 1800, message = "Battle time limit cannot exceed 1800 seconds (30 minutes)")
        Integer durationSeconds,

        @Min(value = 2, message = "Max players must be at least 2")
        @Max(value = 16, message = "Max players cannot exceed 16")
        Integer maxPlayers
) {
    public CreateRoomRequest {
        if (questionCount == null) {
            questionCount = 10;
        }
        if (durationSeconds == null) {
            durationSeconds = 180;
        }
        if (maxPlayers == null) {
            maxPlayers = 8;
        }
    }
}

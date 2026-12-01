package com.quizroyale.quiz_royale.dto.question;

import com.quizroyale.quiz_royale.entities.question.Question;

import java.time.LocalDateTime;

public record QuestionResponse(
        Long id,
        String questionText,
        String optionA,
        String optionB,
        String optionC,
        String optionD,
        String correctOption,
        String explanation,
        String category,
        String categoryDisplayName,
        String difficulty,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public static QuestionResponse from(Question question) {
        return new QuestionResponse(
                question.getId(),
                question.getQuestionText(),
                question.getOptionA(),
                question.getOptionB(),
                question.getOptionC(),
                question.getOptionD(),
                question.getCorrectOption().name(),
                question.getExplanation(),
                question.getCategory().name(),
                question.getCategory().getDisplayName(),
                question.getDifficulty().name(),
                question.getCreatedAt(),
                question.getUpdatedAt()
        );
    }
}

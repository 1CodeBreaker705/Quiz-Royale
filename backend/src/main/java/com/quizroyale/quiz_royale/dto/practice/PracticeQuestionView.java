package com.quizroyale.quiz_royale.dto.practice;

import com.quizroyale.quiz_royale.entities.practice.PracticeQuestion;

public record PracticeQuestionView(
        int questionNumber,
        Long questionId,
        String questionText,
        String optionA,
        String optionB,
        String optionC,
        String optionD,
        String category,
        String categoryDisplayName,
        String difficulty,
        boolean answered,
        String selectedOption,
        String correctOption,
        String explanation,
        Boolean correct,
        Boolean timedOut
) {
    public static PracticeQuestionView from(PracticeQuestion question, boolean revealAnswers) {
        return new PracticeQuestionView(
                question.getQuestionOrder() + 1,
                question.getSourceQuestionId(),
                question.getQuestionText(),
                question.getOptionA(),
                question.getOptionB(),
                question.getOptionC(),
                question.getOptionD(),
                question.getCategory().name(),
                question.getCategory().getDisplayName(),
                question.getDifficulty().name(),
                question.isAnswered(),
                (question.getSelectedOption() != null) ? question.getSelectedOption().name() : null,
                revealAnswers ? question.getCorrectOption().name() : null,
                revealAnswers ? question.getExplanation() : null,
                revealAnswers ? question.isCorrect() : null,
                revealAnswers ? question.isTimedOut() : null
        );
    }
}

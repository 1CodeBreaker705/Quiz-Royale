package com.quizroyale.quiz_royale.dto.battle;

import com.quizroyale.quiz_royale.entities.battle.BattleAnswer;
import com.quizroyale.quiz_royale.entities.battle.BattleQuestion;

public record BattleQuestionReviewView(
        int questionNumber,
        String questionText,
        String optionA,
        String optionB,
        String optionC,
        String optionD,
        String category,
        String categoryDisplayName,
        String difficulty,
        String correctOption,
        String explanation,
        String selectedOption,
        boolean answered,
        boolean correct
) {
    public static BattleQuestionReviewView from(BattleQuestion question, BattleAnswer answer) {
        return new BattleQuestionReviewView(
                question.getQuestionOrder() + 1,
                question.getQuestionText(),
                question.getOptionA(),
                question.getOptionB(),
                question.getOptionC(),
                question.getOptionD(),
                question.getCategory().name(),
                question.getCategory().getDisplayName(),
                question.getDifficulty().name(),
                question.getCorrectOption().name(),
                question.getExplanation(),
                answer != null ? answer.getSelectedOption().name() : null,
                answer != null,
                answer != null && answer.isCorrect()
        );
    }
}

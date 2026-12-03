package com.quizroyale.quiz_royale.dto.battle;

import com.quizroyale.quiz_royale.entities.battle.BattleQuestion;

public record BattleQuestionView(
        int questionNumber,
        Long questionId,
        int totalQuestions,
        String questionText,
        String optionA,
        String optionB,
        String optionC,
        String optionD,
        String category,
        String categoryDisplayName,
        String difficulty,
        boolean alreadyAnswered,
        String selectedOption
) {
    public static BattleQuestionView from(
            BattleQuestion question,
            int totalQuestions,
            boolean alreadyAnswered,
            String selectedOption
    ) {
        return new BattleQuestionView(
                question.getQuestionOrder() + 1,
                question.getSourceQuestionId(),
                totalQuestions,
                question.getQuestionText(),
                question.getOptionA(),
                question.getOptionB(),
                question.getOptionC(),
                question.getOptionD(),
                question.getCategory().name(),
                question.getCategory().getDisplayName(),
                question.getDifficulty().name(),
                alreadyAnswered,
                selectedOption
        );
    }
}

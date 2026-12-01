package com.quizroyale.quiz_royale.repositories.question;

import com.quizroyale.quiz_royale.entities.question.Question;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface QuestionRepository extends JpaRepository<Question, Long> {

    boolean existsByQuestionTextIgnoreCase(String questionText);

    boolean existsByQuestionTextIgnoreCaseAndIdNot(String questionText, Long id);

    long countByCategory(Question.Category category);

    // Single GROUP BY aggregate query replacing 24 separate COUNT(*) queries in getCategorySummaries()
    @Query("SELECT q.category, q.difficulty, COUNT(q) FROM Question q GROUP BY q.category, q.difficulty")
    List<Object[]> countGroupedByCategoryAndDifficulty();

    // Single bulk query for O(1) in-memory duplicate detection during CSV imports
    @Query("SELECT LOWER(q.questionText) FROM Question q")
    List<String> findAllLowercaseQuestionTexts();

    List<Question> findAllByOrderByIdDesc();

    List<Question> findByCategoryOrderByIdDesc(Question.Category category);

    List<Question> findByDifficultyOrderByIdDesc(Question.Difficulty difficulty);

    List<Question> findByCategoryAndDifficultyOrderByIdDesc(
            Question.Category category,
            Question.Difficulty difficulty
    );
}

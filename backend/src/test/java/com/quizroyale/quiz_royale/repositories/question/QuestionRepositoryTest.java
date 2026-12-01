package com.quizroyale.quiz_royale.repositories.question;

import com.quizroyale.quiz_royale.entities.question.Question;
import com.quizroyale.quiz_royale.entities.question.Question.Category;
import com.quizroyale.quiz_royale.entities.question.Question.Difficulty;
import com.quizroyale.quiz_royale.entities.question.Question.OptionChoice;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
class QuestionRepositoryTest {

    @Autowired
    private QuestionRepository questionRepository;

    private Question dsaEasy;
    private Question javaHard;

    @BeforeEach
    void setUp() {
        questionRepository.deleteAll();

        dsaEasy = questionRepository.save(new Question(
                "What is the time complexity of binary search on a sorted array?",
                "O(1)",
                "O(log n)",
                "O(n)",
                "O(n log n)",
                OptionChoice.B,
                "Binary search halves the search space at each step, resulting in O(log n) time.",
                Category.DSA,
                Difficulty.EASY
        ));

        javaHard = questionRepository.save(new Question(
                "Which keyword guarantees visibility of changes to variables across threads without locking?",
                "transient",
                "synchronized",
                "volatile",
                "strictfp",
                OptionChoice.C,
                "volatile ensures reads and writes go directly to main memory, providing happens-before visibility.",
                Category.JAVA,
                Difficulty.HARD
        ));
    }

    @Test
    void save_populatesIdAndTimestamps() {
        assertThat(dsaEasy.getId()).isNotNull();
        assertThat(dsaEasy.getCreatedAt()).isNotNull();
        assertThat(dsaEasy.getUpdatedAt()).isNotNull();
    }

    @Test
    void existsByQuestionTextIgnoreCase_detectsDuplicatesAndExcludesSelfOnEdit() {
        assertThat(questionRepository.existsByQuestionTextIgnoreCase(
                "what is the time complexity of binary search on a sorted array?"
        )).isTrue();

        assertThat(questionRepository.existsByQuestionTextIgnoreCaseAndIdNot(
                "what is the time complexity of binary search on a sorted array?",
                dsaEasy.getId()
        )).isFalse();

        assertThat(questionRepository.existsByQuestionTextIgnoreCaseAndIdNot(
                "what is the time complexity of binary search on a sorted array?",
                javaHard.getId()
        )).isTrue();
    }

    @Test
    void filterQueries_handleCategoryAndDifficultyCombinations() {
        List<Question> all = questionRepository.findAllByOrderByIdDesc();
        assertThat(all).hasSize(2);
        assertThat(all.get(0).getId()).isGreaterThan(all.get(1).getId());

        List<Question> dsaOnly = questionRepository.findByCategoryOrderByIdDesc(Category.DSA);
        assertThat(dsaOnly).hasSize(1);
        assertThat(dsaOnly.get(0).getCategory()).isEqualTo(Category.DSA);

        List<Question> hardOnly = questionRepository.findByDifficultyOrderByIdDesc(Difficulty.HARD);
        assertThat(hardOnly).hasSize(1);
        assertThat(hardOnly.get(0).getCategory()).isEqualTo(Category.JAVA);

        List<Question> javaHardFiltered = questionRepository.findByCategoryAndDifficultyOrderByIdDesc(
                Category.JAVA,
                Difficulty.HARD
        );
        assertThat(javaHardFiltered).hasSize(1);
        assertThat(javaHardFiltered.get(0).getDifficulty()).isEqualTo(Difficulty.HARD);

        List<Question> none = questionRepository.findByCategoryOrderByIdDesc(Category.DBMS);
        assertThat(none).isEmpty();
    }

    @Test
    void hardDelete_removesQuestionFromDatabase() {
        questionRepository.deleteById(javaHard.getId());

        assertThat(questionRepository.findById(javaHard.getId())).isEmpty();
        assertThat(questionRepository.count()).isEqualTo(1);
    }
}

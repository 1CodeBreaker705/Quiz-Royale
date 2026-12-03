package com.quizroyale.quiz_royale.services.question;

import com.quizroyale.quiz_royale.dto.question.QuestionRequest;
import com.quizroyale.quiz_royale.dto.question.QuestionResponse;
import com.quizroyale.quiz_royale.entities.question.Question;
import com.quizroyale.quiz_royale.entities.question.Question.Category;
import com.quizroyale.quiz_royale.entities.question.Question.Difficulty;
import com.quizroyale.quiz_royale.entities.question.Question.OptionChoice;
import com.quizroyale.quiz_royale.repositories.question.QuestionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuestionServiceTest {

    @Mock
    private QuestionRepository questionRepository;

    @InjectMocks
    private QuestionService questionService;

    private Question savedQuestion;
    private QuestionRequest validRequest;

    @BeforeEach
    void setUp() {
        savedQuestion = new Question(
                "What is the time complexity of binary search?",
                "O(1)",
                "O(log n)",
                "O(n)",
                "O(n log n)",
                OptionChoice.B,
                "Each comparison halves the search interval.",
                Category.DSA,
                Difficulty.EASY
        );
        savedQuestion.setId(1L);

        validRequest = new QuestionRequest(
                "  What   is the time complexity of binary search? ",
                " O(1) ",
                "O(log n)",
                "O(n)",
                "O(n log n)",
                OptionChoice.B,
                " Each comparison halves the search interval. ",
                Category.DSA,
                Difficulty.EASY
        );
    }

    @Test
    void createQuestion_normalizesTextAndSaves() {
        when(questionRepository.existsByQuestionTextIgnoreCase("What is the time complexity of binary search?"))
                .thenReturn(false);
        when(questionRepository.save(any(Question.class))).thenReturn(savedQuestion);

        QuestionResponse response = questionService.createQuestion(validRequest);

        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.correctOption()).isEqualTo("B");
        assertThat(response.category()).isEqualTo("DSA");
        assertThat(response.categoryDisplayName()).isEqualTo("DSA");
        verify(questionRepository).save(any(Question.class));
    }

    @Test
    void createQuestion_throwsConflictOnDuplicate() {
        when(questionRepository.existsByQuestionTextIgnoreCase("What is the time complexity of binary search?"))
                .thenReturn(true);

        assertThatThrownBy(() -> questionService.createQuestion(validRequest))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(rse.getReason()).isEqualTo("A question with this text already exists");
                });

        verify(questionRepository, never()).save(any());
    }

    @Test
    void updateQuestion_updatesFieldsWhenUnique() {
        when(questionRepository.findById(1L)).thenReturn(Optional.of(savedQuestion));
        when(questionRepository.existsByQuestionTextIgnoreCaseAndIdNot(
                "What is the time complexity of binary search?", 1L)).thenReturn(false);
        when(questionRepository.save(savedQuestion)).thenReturn(savedQuestion);

        QuestionResponse response = questionService.updateQuestion(1L, validRequest);

        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.optionA()).isEqualTo("O(1)");
        verify(questionRepository).save(savedQuestion);
    }

    @Test
    void updateQuestion_throwsConflictWhenTextMatchesDifferentQuestion() {
        when(questionRepository.findById(1L)).thenReturn(Optional.of(savedQuestion));
        when(questionRepository.existsByQuestionTextIgnoreCaseAndIdNot(
                "What is the time complexity of binary search?", 1L)).thenReturn(true);

        assertThatThrownBy(() -> questionService.updateQuestion(1L, validRequest))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        verify(questionRepository, never()).save(any());
    }

    @Test
    void getQuestionById_throwsNotFoundWhenMissing() {
        when(questionRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> questionService.getQuestionById(99L))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void getQuestions_routesAllFourFilterCombinations() {
        when(questionRepository.findAllByOrderByIdDesc()).thenReturn(List.of(savedQuestion));
        when(questionRepository.findByCategoryOrderByIdDesc(Category.DSA)).thenReturn(List.of(savedQuestion));
        when(questionRepository.findByDifficultyOrderByIdDesc(Difficulty.EASY)).thenReturn(List.of(savedQuestion));
        when(questionRepository.findByCategoryAndDifficultyOrderByIdDesc(Category.DSA, Difficulty.EASY))
                .thenReturn(List.of(savedQuestion));

        assertThat(questionService.getQuestions(null, null)).hasSize(1);
        assertThat(questionService.getQuestions(Category.DSA, null)).hasSize(1);
        assertThat(questionService.getQuestions(null, Difficulty.EASY)).hasSize(1);
        assertThat(questionService.getQuestions(Category.DSA, Difficulty.EASY)).hasSize(1);

        verify(questionRepository).findAllByOrderByIdDesc();
        verify(questionRepository).findByCategoryOrderByIdDesc(Category.DSA);
        verify(questionRepository).findByDifficultyOrderByIdDesc(Difficulty.EASY);
        verify(questionRepository).findByCategoryAndDifficultyOrderByIdDesc(Category.DSA, Difficulty.EASY);
    }

    @Test
    void deleteQuestion_deletesWhenPresentAndThrowsNotFoundWhenMissing() {
        when(questionRepository.existsById(1L)).thenReturn(true);
        questionService.deleteQuestion(1L);
        verify(questionRepository).deleteById(1L);

        when(questionRepository.existsById(99L)).thenReturn(false);
        assertThatThrownBy(() -> questionService.deleteQuestion(99L))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void getCategorySummaries_aggregatesSingleGroupByQueryIntoAllCategories() {
        when(questionRepository.countGroupedByCategoryAndDifficulty()).thenReturn(List.of(
                new Object[]{Category.DSA, Difficulty.EASY, 5L},
                new Object[]{Category.DSA, Difficulty.HARD, 2L},
                new Object[]{Category.JAVA, Difficulty.MEDIUM, 3L}
        ));

        var summaries = questionService.getCategorySummaries();

        assertThat(summaries).hasSize(Category.values().length);
        var dsa = summaries.stream().filter(s -> s.category().equals("DSA")).findFirst().orElseThrow();
        assertThat(dsa.totalQuestions()).isEqualTo(7L);
        assertThat(dsa.easyCount()).isEqualTo(5L);
        assertThat(dsa.mediumCount()).isEqualTo(0L);
        assertThat(dsa.hardCount()).isEqualTo(2L);

        var java = summaries.stream().filter(s -> s.category().equals("JAVA")).findFirst().orElseThrow();
        assertThat(java.totalQuestions()).isEqualTo(3L);
        assertThat(java.mediumCount()).isEqualTo(3L);

        var os = summaries.stream().filter(s -> s.category().equals("OPERATING_SYSTEMS")).findFirst().orElseThrow();
        assertThat(os.totalQuestions()).isEqualTo(0L);
    }

    @Test
    void selectQuestionsWithExclusions_picksUnseenFirstThenRandomFallbackWhenExhausted() {
        Question q2 = new Question("Q2", "A", "B", "C", "D", OptionChoice.A, "E", Category.DSA, Difficulty.EASY);
        q2.setId(2L);
        Question q3 = new Question("Q3", "A", "B", "C", "D", OptionChoice.A, "E", Category.DSA, Difficulty.EASY);
        q3.setId(3L);
        Question q4 = new Question("Q4", "A", "B", "C", "D", OptionChoice.A, "E", Category.DSA, Difficulty.EASY);
        q4.setId(4L);

        List<Question> pool = List.of(savedQuestion, q2, q3, q4);
        Set<Long> excludeOneAndTwo = Set.of(1L, 2L);

        List<Question> pickedTwo = QuestionService.selectQuestionsWithExclusions(pool, 2, excludeOneAndTwo);
        assertThat(pickedTwo).extracting(Question::getId).containsExactlyInAnyOrder(3L, 4L);

        // Requesting 3 when only 2 are unseen puts unseen (3, 4) first, then 1 random fallback from (1, 2)
        List<Question> pickedThree = QuestionService.selectQuestionsWithExclusions(pool, 3, excludeOneAndTwo);
        assertThat(pickedThree.subList(0, 2)).extracting(Question::getId).containsExactlyInAnyOrder(3L, 4L);
        assertThat(pickedThree.get(2).getId()).isIn(1L, 2L);

        // Once all questions are seen, selection still fills randomly across the full pool
        List<Question> resetPicked = QuestionService.selectQuestionsWithExclusions(pool, 2, Set.of(1L, 2L, 3L, 4L));
        assertThat(resetPicked).hasSize(2);
    }
}

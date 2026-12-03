package com.quizroyale.quiz_royale.services.question;

import com.quizroyale.quiz_royale.dto.question.CategorySummaryResponse;
import com.quizroyale.quiz_royale.dto.question.QuestionRequest;
import com.quizroyale.quiz_royale.dto.question.QuestionResponse;
import com.quizroyale.quiz_royale.entities.question.Question;
import com.quizroyale.quiz_royale.entities.question.Question.Category;
import com.quizroyale.quiz_royale.entities.question.Question.Difficulty;
import com.quizroyale.quiz_royale.repositories.question.QuestionRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class QuestionService {

    private final QuestionRepository questionRepository;

    public QuestionService(QuestionRepository questionRepository) {
        this.questionRepository = questionRepository;
    }

    @Transactional
    public QuestionResponse createQuestion(QuestionRequest request) {
        String normalizedText = normalizeText(request.questionText());

        if (questionRepository.existsByQuestionTextIgnoreCase(normalizedText)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A question with this text already exists");
        }

        Question question = new Question(
                normalizedText,
                request.optionA().trim(),
                request.optionB().trim(),
                request.optionC().trim(),
                request.optionD().trim(),
                request.correctOption(),
                request.explanation().trim(),
                request.category(),
                request.difficulty()
        );

        Question saved = questionRepository.save(question);
        return QuestionResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public List<QuestionResponse> getQuestions(Category category, Difficulty difficulty) {
        return findMatchingEntities(category, difficulty)
                .stream()
                .map(QuestionResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<Question> findMatchingEntities(Category category, Difficulty difficulty) {
        if (category != null && difficulty != null) {
            return questionRepository.findByCategoryAndDifficultyOrderByIdDesc(category, difficulty);
        } else if (category != null) {
            return questionRepository.findByCategoryOrderByIdDesc(category);
        } else if (difficulty != null) {
            return questionRepository.findByDifficultyOrderByIdDesc(difficulty);
        } else {
            return questionRepository.findAllByOrderByIdDesc();
        }
    }

    @Transactional(readOnly = true)
    public QuestionResponse getQuestionById(Long id) {
        Question question = questionRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Question not found with id: " + id));
        return QuestionResponse.from(question);
    }

    @Transactional
    public QuestionResponse updateQuestion(Long id, QuestionRequest request) {
        Question existing = questionRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Question not found with id: " + id));

        String normalizedText = normalizeText(request.questionText());
        if (questionRepository.existsByQuestionTextIgnoreCaseAndIdNot(normalizedText, id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Another question with this text already exists");
        }

        existing.setQuestionText(normalizedText);
        existing.setOptionA(request.optionA().trim());
        existing.setOptionB(request.optionB().trim());
        existing.setOptionC(request.optionC().trim());
        existing.setOptionD(request.optionD().trim());
        existing.setCorrectOption(request.correctOption());
        existing.setExplanation(request.explanation().trim());
        existing.setCategory(request.category());
        existing.setDifficulty(request.difficulty());

        Question updated = questionRepository.save(existing);
        return QuestionResponse.from(updated);
    }

    @Transactional
    public void deleteQuestion(Long id) {
        if (!questionRepository.existsById(id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Question not found with id: " + id);
        }
        questionRepository.deleteById(id);
    }

    @Transactional(readOnly = true)
    public List<CategorySummaryResponse> getCategorySummaries() {
        Map<Category, Map<Difficulty, Long>> counts = new EnumMap<>(Category.class);
        for (Category category : Category.values()) {
            counts.put(category, new EnumMap<>(Difficulty.class));
        }

        for (Object[] row : questionRepository.countGroupedByCategoryAndDifficulty()) {
            Category category = (Category) row[0];
            Difficulty difficulty = (Difficulty) row[1];
            long count = ((Number) row[2]).longValue();
            counts.get(category).put(difficulty, count);
        }

        return Arrays.stream(Category.values())
                .map(category -> {
                    Map<Difficulty, Long> byDifficulty = counts.get(category);
                    long easy = byDifficulty.getOrDefault(Difficulty.EASY, 0L);
                    long medium = byDifficulty.getOrDefault(Difficulty.MEDIUM, 0L);
                    long hard = byDifficulty.getOrDefault(Difficulty.HARD, 0L);
                    return new CategorySummaryResponse(
                            category.name(),
                            category.getDisplayName(),
                            easy + medium + hard,
                            easy,
                            medium,
                            hard
                    );
                })
                .toList();
    }

    /**
     * Converts aggregate `[questionId, lastSeenTimestamp]` query rows into a lookup map keyed by source question ID.
     */
    public static Map<Long, Instant> toLastSeenMap(List<Object[]> rows) {
        Map<Long, Instant> map = new HashMap<>();
        if (rows == null) {
            return map;
        }
        for (Object[] row : rows) {
            if (row == null || row.length < 2 || row[0] == null || row[1] == null) {
                continue;
            }
            Long questionId = ((Number) row[0]).longValue();
            Instant seenAt = switch (row[1]) {
                case Instant inst -> inst;
                case Timestamp ts -> ts.toInstant();
                default -> null;
            };
            if (seenAt != null) {
                map.merge(questionId, seenAt, (a, b) -> a.isAfter(b) ? a : b);
            }
        }
        return map;
    }

    /**
     * Shuffles candidate questions, then prioritizes unseen questions first and oldest-seen questions next
     * to avoid repeating identical questions across consecutive sessions or matches.
     */
    public static List<Question> selectQuestionsPrioritizingUnseen(
            List<Question> pool,
            int count,
            Map<Long, Instant> lastSeenByQuestionId
    ) {
        List<Question> shuffled = new ArrayList<>(pool);
        Collections.shuffle(shuffled);
        if (lastSeenByQuestionId != null && !lastSeenByQuestionId.isEmpty()) {
            shuffled.sort(Comparator.comparing(
                    q -> (q.getId() != null) ? lastSeenByQuestionId.get(q.getId()) : null,
                    Comparator.nullsFirst(Comparator.naturalOrder())
            ));
        }
        return new ArrayList<>(shuffled.subList(0, count));
    }

    private String normalizeText(String text) {
        return text.trim().replaceAll("\\s+", " ");
    }
}

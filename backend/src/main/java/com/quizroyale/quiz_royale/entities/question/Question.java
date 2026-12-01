package com.quizroyale.quiz_royale.entities.question;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Entity
@Table(name = "questions")
public class Question {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "question_text", nullable = false, columnDefinition = "TEXT")
    private String questionText;

    @Column(name = "option_a", nullable = false, length = 500)
    private String optionA;

    @Column(name = "option_b", nullable = false, length = 500)
    private String optionB;

    @Column(name = "option_c", nullable = false, length = 500)
    private String optionC;

    @Column(name = "option_d", nullable = false, length = 500)
    private String optionD;

    @Enumerated(EnumType.STRING)
    @Column(name = "correct_option", nullable = false, length = 1)
    private OptionChoice correctOption;

    @Column(name = "explanation", nullable = false, columnDefinition = "TEXT")
    private String explanation;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 30)
    private Category category;

    @Enumerated(EnumType.STRING)
    @Column(name = "difficulty", nullable = false, length = 10)
    private Difficulty difficulty;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public Question() {}

    public Question(
            String questionText,
            String optionA,
            String optionB,
            String optionC,
            String optionD,
            OptionChoice correctOption,
            String explanation,
            Category category,
            Difficulty difficulty
    ) {
        this.questionText = questionText;
        this.optionA = optionA;
        this.optionB = optionB;
        this.optionC = optionC;
        this.optionD = optionD;
        this.correctOption = correctOption;
        this.explanation = explanation;
        this.category = category;
        this.difficulty = difficulty;
    }

    public Long getId() { return id; }

    public String getQuestionText() { return questionText; }

    public String getOptionA() { return optionA; }

    public String getOptionB() { return optionB; }

    public String getOptionC() { return optionC; }

    public String getOptionD() { return optionD; }

    public OptionChoice getCorrectOption() { return correctOption; }

    public String getExplanation() { return explanation; }

    public Category getCategory() { return category; }

    public Difficulty getDifficulty() { return difficulty; }

    public LocalDateTime getCreatedAt() { return createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }

    public void setId(Long id) { this.id = id; }

    public void setQuestionText(String questionText) { this.questionText = questionText; }

    public void setOptionA(String optionA) { this.optionA = optionA; }

    public void setOptionB(String optionB) { this.optionB = optionB; }

    public void setOptionC(String optionC) { this.optionC = optionC; }

    public void setOptionD(String optionD) { this.optionD = optionD; }

    public void setCorrectOption(OptionChoice correctOption) { this.correctOption = correctOption; }

    public void setExplanation(String explanation) { this.explanation = explanation; }

    public void setCategory(Category category) { this.category = category; }

    public void setDifficulty(Difficulty difficulty) { this.difficulty = difficulty; }

    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }

    public enum OptionChoice {
        A, B, C, D
    }

    public enum Category {
        DSA("DSA"),
        JAVA("Java"),
        PYTHON("Python"),
        CPP("C++"),
        OOPS("OOPS"),
        DBMS("DBMS"),
        OPERATING_SYSTEMS("Operating Systems"),
        COMPUTER_NETWORKS("Computer Networks"),
        SYSTEM_DESIGN("System Design");

        private final String displayName;

        Category(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    public enum Difficulty {
        EASY, MEDIUM, HARD
    }
}

package com.quizroyale.quiz_royale.entities.practice;

import com.quizroyale.quiz_royale.entities.question.Question;
import com.quizroyale.quiz_royale.entities.question.Question.Category;
import com.quizroyale.quiz_royale.entities.question.Question.Difficulty;
import com.quizroyale.quiz_royale.entities.question.Question.OptionChoice;
import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "practice_questions")
public class PracticeQuestion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "session_id", nullable = false)
    private PracticeSession session;

    @Column(name = "question_order", nullable = false)
    private int questionOrder;

    // Plain ID (no FK) so admins can freely edit or hard-delete source questions
    @Column(name = "source_question_id", nullable = false)
    private Long sourceQuestionId;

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

    @Enumerated(EnumType.STRING)
    @Column(name = "selected_option", length = 1)
    private OptionChoice selectedOption;

    @Column(name = "answered", nullable = false)
    private boolean answered;

    @Column(name = "correct", nullable = false)
    private boolean correct;

    @Column(name = "timed_out", nullable = false)
    private boolean timedOut;

    @Column(name = "answered_at")
    private Instant answeredAt;

    public PracticeQuestion() {}

    public PracticeQuestion(int questionOrder, Question source) {
        this.questionOrder = questionOrder;
        this.sourceQuestionId = source.getId();
        this.questionText = source.getQuestionText();
        this.optionA = source.getOptionA();
        this.optionB = source.getOptionB();
        this.optionC = source.getOptionC();
        this.optionD = source.getOptionD();
        this.correctOption = source.getCorrectOption();
        this.explanation = source.getExplanation();
        this.category = source.getCategory();
        this.difficulty = source.getDifficulty();
    }

    public Long getId() { return id; }

    public PracticeSession getSession() { return session; }

    public int getQuestionOrder() { return questionOrder; }

    public Long getSourceQuestionId() { return sourceQuestionId; }

    public String getQuestionText() { return questionText; }

    public String getOptionA() { return optionA; }

    public String getOptionB() { return optionB; }

    public String getOptionC() { return optionC; }

    public String getOptionD() { return optionD; }

    public OptionChoice getCorrectOption() { return correctOption; }

    public String getExplanation() { return explanation; }

    public Category getCategory() { return category; }

    public Difficulty getDifficulty() { return difficulty; }

    public OptionChoice getSelectedOption() { return selectedOption; }

    public boolean isAnswered() { return answered; }

    public boolean isCorrect() { return correct; }

    public boolean isTimedOut() { return timedOut; }

    public Instant getAnsweredAt() { return answeredAt; }

    public void setId(Long id) { this.id = id; }

    public void setSession(PracticeSession session) { this.session = session; }

    public void setQuestionOrder(int questionOrder) { this.questionOrder = questionOrder; }

    public void setSourceQuestionId(Long sourceQuestionId) { this.sourceQuestionId = sourceQuestionId; }

    public void setQuestionText(String questionText) { this.questionText = questionText; }

    public void setOptionA(String optionA) { this.optionA = optionA; }

    public void setOptionB(String optionB) { this.optionB = optionB; }

    public void setOptionC(String optionC) { this.optionC = optionC; }

    public void setOptionD(String optionD) { this.optionD = optionD; }

    public void setCorrectOption(OptionChoice correctOption) { this.correctOption = correctOption; }

    public void setExplanation(String explanation) { this.explanation = explanation; }

    public void setCategory(Category category) { this.category = category; }

    public void setDifficulty(Difficulty difficulty) { this.difficulty = difficulty; }

    public void setSelectedOption(OptionChoice selectedOption) { this.selectedOption = selectedOption; }

    public void setAnswered(boolean answered) { this.answered = answered; }

    public void setCorrect(boolean correct) { this.correct = correct; }

    public void setTimedOut(boolean timedOut) { this.timedOut = timedOut; }

    public void setAnsweredAt(Instant answeredAt) { this.answeredAt = answeredAt; }
}

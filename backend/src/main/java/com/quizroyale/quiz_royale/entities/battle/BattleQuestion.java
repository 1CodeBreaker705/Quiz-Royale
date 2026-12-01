package com.quizroyale.quiz_royale.entities.battle;

import com.quizroyale.quiz_royale.entities.question.Question;
import com.quizroyale.quiz_royale.entities.question.Question.Category;
import com.quizroyale.quiz_royale.entities.question.Question.Difficulty;
import com.quizroyale.quiz_royale.entities.question.Question.OptionChoice;
import jakarta.persistence.*;

@Entity
@Table(name = "battle_questions")
public class BattleQuestion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "room_id", nullable = false)
    private BattleRoom room;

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

    public BattleQuestion() {}

    public BattleQuestion(int questionOrder, Question source) {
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

    public BattleRoom getRoom() { return room; }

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

    public void setId(Long id) { this.id = id; }

    public void setRoom(BattleRoom room) { this.room = room; }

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
}

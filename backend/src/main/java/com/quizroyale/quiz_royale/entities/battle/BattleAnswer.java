package com.quizroyale.quiz_royale.entities.battle;

import com.quizroyale.quiz_royale.entities.question.Question.OptionChoice;
import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(
        name = "battle_answers",
        uniqueConstraints = @UniqueConstraint(columnNames = {"battle_question_id", "user_id"})
)
public class BattleAnswer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "battle_question_id", nullable = false)
    private BattleQuestion battleQuestion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "participant_id", nullable = false)
    private BattleParticipant participant;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "selected_option", nullable = false, length = 1)
    private OptionChoice selectedOption;

    @Column(name = "is_correct", nullable = false)
    private boolean correct;

    @Column(name = "points_awarded", nullable = false)
    private int pointsAwarded;

    @Column(name = "response_time_ms", nullable = false)
    private long responseTimeMs;

    @Column(name = "submitted_at", nullable = false)
    private Instant submittedAt;

    public BattleAnswer() {}

    public BattleAnswer(
            BattleQuestion battleQuestion,
            BattleParticipant participant,
            Long userId,
            OptionChoice selectedOption,
            boolean correct,
            int pointsAwarded,
            long responseTimeMs,
            Instant submittedAt
    ) {
        this.battleQuestion = battleQuestion;
        this.participant = participant;
        this.userId = userId;
        this.selectedOption = selectedOption;
        this.correct = correct;
        this.pointsAwarded = pointsAwarded;
        this.responseTimeMs = responseTimeMs;
        this.submittedAt = submittedAt;
    }

    public Long getId() { return id; }

    public BattleQuestion getBattleQuestion() { return battleQuestion; }

    public BattleParticipant getParticipant() { return participant; }

    public Long getUserId() { return userId; }

    public OptionChoice getSelectedOption() { return selectedOption; }

    public boolean isCorrect() { return correct; }

    public int getPointsAwarded() { return pointsAwarded; }

    public long getResponseTimeMs() { return responseTimeMs; }

    public Instant getSubmittedAt() { return submittedAt; }

    public void setId(Long id) { this.id = id; }

    public void setBattleQuestion(BattleQuestion battleQuestion) { this.battleQuestion = battleQuestion; }

    public void setParticipant(BattleParticipant participant) { this.participant = participant; }

    public void setUserId(Long userId) { this.userId = userId; }

    public void setSelectedOption(OptionChoice selectedOption) { this.selectedOption = selectedOption; }

    public void setCorrect(boolean correct) { this.correct = correct; }

    public void setPointsAwarded(int pointsAwarded) { this.pointsAwarded = pointsAwarded; }

    public void setResponseTimeMs(long responseTimeMs) { this.responseTimeMs = responseTimeMs; }

    public void setSubmittedAt(Instant submittedAt) { this.submittedAt = submittedAt; }
}

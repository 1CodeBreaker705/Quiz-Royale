package com.quizroyale.quiz_royale.entities.battle;

import com.quizroyale.quiz_royale.entities.user.User;
import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(
        name = "battle_participants",
        uniqueConstraints = @UniqueConstraint(columnNames = {"room_id", "user_id"})
)
public class BattleParticipant {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "room_id", nullable = false)
    private BattleRoom room;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "is_host", nullable = false)
    private boolean host;

    @Column(name = "is_ready", nullable = false)
    private boolean ready;

    @Column(name = "is_connected", nullable = false)
    private boolean connected = true;

    @Column(name = "disconnected_at")
    private Instant disconnectedAt;

    @Column(name = "current_question_index", nullable = false)
    private int currentQuestionIndex;

    @Column(name = "question_started_at")
    private Instant questionStartedAt;

    @Column(name = "answered_count", nullable = false)
    private int answeredCount;

    @Column(name = "is_finished", nullable = false)
    private boolean finished;

    @Column(name = "score", nullable = false)
    private int score;

    @Column(name = "correct_answers", nullable = false)
    private int correctAnswers;

    @Column(name = "total_response_time_ms", nullable = false)
    private long totalResponseTimeMs;

    @Column(name = "final_rank")
    private Integer finalRank;

    @Column(name = "joined_at", nullable = false, updatable = false)
    private Instant joinedAt;

    public BattleParticipant() {}

    public BattleParticipant(User user, boolean host, boolean ready) {
        this.user = user;
        this.host = host;
        this.ready = ready;
        this.connected = true;
        this.currentQuestionIndex = 0;
        this.answeredCount = 0;
        this.finished = false;
        this.score = 0;
        this.correctAnswers = 0;
        this.totalResponseTimeMs = 0L;
        this.joinedAt = Instant.now();
    }

    public Long getId() { return id; }

    public BattleRoom getRoom() { return room; }

    public User getUser() { return user; }

    public boolean isHost() { return host; }

    public boolean isReady() { return ready; }

    public boolean isConnected() { return connected; }

    public Instant getDisconnectedAt() { return disconnectedAt; }

    public int getCurrentQuestionIndex() { return currentQuestionIndex; }

    public Instant getQuestionStartedAt() { return questionStartedAt; }

    public int getAnsweredCount() { return answeredCount; }

    public boolean isFinished() { return finished; }

    public int getScore() { return score; }

    public int getCorrectAnswers() { return correctAnswers; }

    public long getTotalResponseTimeMs() { return totalResponseTimeMs; }

    public Integer getFinalRank() { return finalRank; }

    public Instant getJoinedAt() { return joinedAt; }

    public void setId(Long id) { this.id = id; }

    public void setRoom(BattleRoom room) { this.room = room; }

    public void setUser(User user) { this.user = user; }

    public void setHost(boolean host) { this.host = host; }

    public void setReady(boolean ready) { this.ready = ready; }

    public void setConnected(boolean connected) { this.connected = connected; }

    public void setDisconnectedAt(Instant disconnectedAt) { this.disconnectedAt = disconnectedAt; }

    public void setCurrentQuestionIndex(int currentQuestionIndex) { this.currentQuestionIndex = currentQuestionIndex; }

    public void setQuestionStartedAt(Instant questionStartedAt) { this.questionStartedAt = questionStartedAt; }

    public void setAnsweredCount(int answeredCount) { this.answeredCount = answeredCount; }

    public void setFinished(boolean finished) { this.finished = finished; }

    public void setScore(int score) { this.score = score; }

    public void setCorrectAnswers(int correctAnswers) { this.correctAnswers = correctAnswers; }

    public void setTotalResponseTimeMs(long totalResponseTimeMs) { this.totalResponseTimeMs = totalResponseTimeMs; }

    public void setFinalRank(Integer finalRank) { this.finalRank = finalRank; }

    public void setJoinedAt(Instant joinedAt) { this.joinedAt = joinedAt; }
}

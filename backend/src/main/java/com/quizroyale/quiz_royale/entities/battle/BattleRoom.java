package com.quizroyale.quiz_royale.entities.battle;

import com.quizroyale.quiz_royale.entities.question.Question.Category;
import com.quizroyale.quiz_royale.entities.question.Question.Difficulty;
import com.quizroyale.quiz_royale.entities.user.User;
import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "battle_rooms")
public class BattleRoom {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "room_code", unique = true, nullable = false, length = 8)
    private String roomCode;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "host_user_id", nullable = false)
    private User host;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", length = 30)
    private Category category;

    @Enumerated(EnumType.STRING)
    @Column(name = "difficulty", length = 10)
    private Difficulty difficulty;

    @Column(name = "question_count", nullable = false)
    private int questionCount;

    @Column(name = "duration_seconds", nullable = false)
    private int durationSeconds;

    @Column(name = "max_players", nullable = false)
    private int maxPlayers;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private RoomStatus status = RoomStatus.WAITING;

    @Column(name = "match_deadline")
    private Instant matchDeadline;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @OneToMany(mappedBy = "room", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("joinedAt ASC, id ASC")
    private List<BattleParticipant> participants = new ArrayList<>();

    @OneToMany(mappedBy = "room", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("questionOrder ASC")
    private List<BattleQuestion> questions = new ArrayList<>();

    public BattleRoom() {}

    public BattleRoom(
            String roomCode,
            User host,
            Category category,
            Difficulty difficulty,
            int questionCount,
            int durationSeconds,
            int maxPlayers
    ) {
        this.roomCode = roomCode;
        this.host = host;
        this.category = category;
        this.difficulty = difficulty;
        this.questionCount = questionCount;
        this.durationSeconds = durationSeconds;
        this.maxPlayers = maxPlayers;
        this.status = RoomStatus.WAITING;
    }

    public void addParticipant(BattleParticipant participant) {
        participants.add(participant);
        participant.setRoom(this);
    }

    public void removeParticipant(BattleParticipant participant) {
        participants.remove(participant);
        participant.setRoom(null);
    }

    public void addQuestion(BattleQuestion question) {
        questions.add(question);
        question.setRoom(this);
    }

    public Long getId() { return id; }

    public String getRoomCode() { return roomCode; }

    public User getHost() { return host; }

    public Category getCategory() { return category; }

    public Difficulty getDifficulty() { return difficulty; }

    public int getQuestionCount() { return questionCount; }

    public int getDurationSeconds() { return durationSeconds; }

    public int getMaxPlayers() { return maxPlayers; }

    public RoomStatus getStatus() { return status; }

    public Instant getMatchDeadline() { return matchDeadline; }

    public Instant getCreatedAt() { return createdAt; }

    public Instant getStartedAt() { return startedAt; }

    public Instant getCompletedAt() { return completedAt; }

    public List<BattleParticipant> getParticipants() { return participants; }

    public List<BattleQuestion> getQuestions() { return questions; }

    public void setId(Long id) { this.id = id; }

    public void setRoomCode(String roomCode) { this.roomCode = roomCode; }

    public void setHost(User host) { this.host = host; }

    public void setCategory(Category category) { this.category = category; }

    public void setDifficulty(Difficulty difficulty) { this.difficulty = difficulty; }

    public void setQuestionCount(int questionCount) { this.questionCount = questionCount; }

    public void setDurationSeconds(int durationSeconds) { this.durationSeconds = durationSeconds; }

    public void setMaxPlayers(int maxPlayers) { this.maxPlayers = maxPlayers; }

    public void setStatus(RoomStatus status) { this.status = status; }

    public void setMatchDeadline(Instant matchDeadline) { this.matchDeadline = matchDeadline; }

    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }

    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }

    public void setParticipants(List<BattleParticipant> participants) { this.participants = participants; }

    public void setQuestions(List<BattleQuestion> questions) { this.questions = questions; }

    public enum RoomStatus {
        WAITING,
        IN_PROGRESS,
        COMPLETED,
        CANCELLED
    }
}

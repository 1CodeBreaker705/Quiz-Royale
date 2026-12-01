package com.quizroyale.quiz_royale.entities.practice;

import com.quizroyale.quiz_royale.entities.question.Question.Category;
import com.quizroyale.quiz_royale.entities.question.Question.Difficulty;
import com.quizroyale.quiz_royale.entities.user.User;
import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "practice_sessions")
public class PracticeSession {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", length = 30)
    private Category category;

    @Enumerated(EnumType.STRING)
    @Column(name = "difficulty", length = 10)
    private Difficulty difficulty;

    @Enumerated(EnumType.STRING)
    @Column(name = "mode", nullable = false, length = 15)
    private PracticeMode mode;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PracticeStatus status = PracticeStatus.IN_PROGRESS;

    @Column(name = "duration_seconds")
    private Integer durationSeconds;

    @Column(name = "total_questions", nullable = false)
    private int totalQuestions;

    @Column(name = "current_question_index", nullable = false)
    private int currentQuestionIndex;

    @Column(name = "score", nullable = false)
    private int score;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "session_deadline")
    private Instant sessionDeadline;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @OneToMany(mappedBy = "session", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("questionOrder ASC")
    private List<PracticeQuestion> questions = new ArrayList<>();

    public PracticeSession() {}

    public PracticeSession(
            User user,
            Category category,
            Difficulty difficulty,
            PracticeMode mode,
            Integer durationSeconds,
            int totalQuestions,
            Instant startedAt,
            Instant sessionDeadline
    ) {
        this.user = user;
        this.category = category;
        this.difficulty = difficulty;
        this.mode = mode;
        this.status = PracticeStatus.IN_PROGRESS;
        this.durationSeconds = durationSeconds;
        this.totalQuestions = totalQuestions;
        this.currentQuestionIndex = 0;
        this.score = 0;
        this.startedAt = startedAt;
        this.sessionDeadline = sessionDeadline;
    }

    public void addQuestion(PracticeQuestion practiceQuestion) {
        questions.add(practiceQuestion);
        practiceQuestion.setSession(this);
    }

    public Long getId() { return id; }

    public User getUser() { return user; }

    public Category getCategory() { return category; }

    public Difficulty getDifficulty() { return difficulty; }

    public PracticeMode getMode() { return mode; }

    public PracticeStatus getStatus() { return status; }

    public Integer getDurationSeconds() { return durationSeconds; }

    public int getTotalQuestions() { return totalQuestions; }

    public int getCurrentQuestionIndex() { return currentQuestionIndex; }

    public int getScore() { return score; }

    public Instant getStartedAt() { return startedAt; }

    public Instant getSessionDeadline() { return sessionDeadline; }

    public Instant getCreatedAt() { return createdAt; }

    public Instant getCompletedAt() { return completedAt; }

    public List<PracticeQuestion> getQuestions() { return questions; }

    public void setId(Long id) { this.id = id; }

    public void setUser(User user) { this.user = user; }

    public void setCategory(Category category) { this.category = category; }

    public void setDifficulty(Difficulty difficulty) { this.difficulty = difficulty; }

    public void setMode(PracticeMode mode) { this.mode = mode; }

    public void setStatus(PracticeStatus status) { this.status = status; }

    public void setDurationSeconds(Integer durationSeconds) { this.durationSeconds = durationSeconds; }

    public void setTotalQuestions(int totalQuestions) { this.totalQuestions = totalQuestions; }

    public void setCurrentQuestionIndex(int currentQuestionIndex) { this.currentQuestionIndex = currentQuestionIndex; }

    public void setScore(int score) { this.score = score; }

    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }

    public void setSessionDeadline(Instant sessionDeadline) { this.sessionDeadline = sessionDeadline; }

    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }

    public void setQuestions(List<PracticeQuestion> questions) { this.questions = questions; }

    public enum PracticeMode {
        TIMED, UNTIMED
    }

    public enum PracticeStatus {
        IN_PROGRESS, COMPLETED
    }
}

package com.quizroyale.quiz_royale.entities.practice;

import com.quizroyale.quiz_royale.entities.question.Question.Category;
import com.quizroyale.quiz_royale.entities.user.User;
import jakarta.persistence.*;

@Entity
@Table(
        name = "user_category_stats",
        uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "category"})
)
public class UserCategoryStats {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 30)
    private Category category;

    @Column(name = "answered_count", nullable = false)
    private long answeredCount;

    @Column(name = "correct_count", nullable = false)
    private long correctCount;

    public UserCategoryStats() {}

    public UserCategoryStats(User user, Category category) {
        this.user = user;
        this.category = category;
        this.answeredCount = 0;
        this.correctCount = 0;
    }

    public void recordAttempt(boolean isCorrect) {
        this.answeredCount++;
        if (isCorrect) {
            this.correctCount++;
        }
    }

    public Long getId() { return id; }

    public User getUser() { return user; }

    public Category getCategory() { return category; }

    public long getAnsweredCount() { return answeredCount; }

    public long getCorrectCount() { return correctCount; }

    public void setId(Long id) { this.id = id; }

    public void setUser(User user) { this.user = user; }

    public void setCategory(Category category) { this.category = category; }

    public void setAnsweredCount(long answeredCount) { this.answeredCount = answeredCount; }

    public void setCorrectCount(long correctCount) { this.correctCount = correctCount; }
}

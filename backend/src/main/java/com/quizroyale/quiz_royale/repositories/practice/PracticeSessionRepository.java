package com.quizroyale.quiz_royale.repositories.practice;

import com.quizroyale.quiz_royale.entities.practice.PracticeSession;
import com.quizroyale.quiz_royale.entities.practice.PracticeSession.PracticeMode;
import com.quizroyale.quiz_royale.entities.practice.PracticeSession.PracticeStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface PracticeSessionRepository extends JpaRepository<PracticeSession, Long> {

    @Override
    @EntityGraph(attributePaths = {"user", "questions"})
    Optional<PracticeSession> findById(Long id);

    List<PracticeSession> findByUserId(Long userId);

    List<PracticeSession> findByUserIdAndStatus(Long userId, PracticeStatus status);

    @Query("""
            SELECT ps FROM PracticeSession ps
            WHERE (ps.status = :completedStatus
                   AND (ps.completedAt < :completedCutoff OR (ps.completedAt IS NULL AND ps.createdAt < :completedCutoff)))
               OR (ps.status = :inProgressStatus
                   AND ((ps.mode = :timedMode AND ps.sessionDeadline IS NOT NULL AND ps.sessionDeadline < :completedCutoff)
                        OR ps.createdAt < :abandonedCutoff))
            """)
    List<PracticeSession> findStaleSessions(
            @Param("completedStatus") PracticeStatus completedStatus,
            @Param("inProgressStatus") PracticeStatus inProgressStatus,
            @Param("timedMode") PracticeMode timedMode,
            @Param("completedCutoff") Instant completedCutoff,
            @Param("abandonedCutoff") Instant abandonedCutoff
    );
}

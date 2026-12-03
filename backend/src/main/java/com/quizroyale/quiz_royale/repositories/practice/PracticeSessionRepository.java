package com.quizroyale.quiz_royale.repositories.practice;

import com.quizroyale.quiz_royale.entities.practice.PracticeSession;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PracticeSessionRepository extends JpaRepository<PracticeSession, Long> {

    @Override
    @EntityGraph(attributePaths = {"user", "questions"})
    Optional<PracticeSession> findById(Long id);

    @Query("SELECT pq.sourceQuestionId, MAX(ps.createdAt) FROM PracticeQuestion pq JOIN pq.session ps WHERE ps.user.id = :userId GROUP BY pq.sourceQuestionId")
    List<Object[]> findSeenQuestionTimestampsByUserId(@Param("userId") Long userId);
}

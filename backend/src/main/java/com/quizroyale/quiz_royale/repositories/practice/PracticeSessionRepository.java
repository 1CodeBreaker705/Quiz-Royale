package com.quizroyale.quiz_royale.repositories.practice;

import com.quizroyale.quiz_royale.entities.practice.PracticeSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface PracticeSessionRepository extends JpaRepository<PracticeSession, Long> {
}

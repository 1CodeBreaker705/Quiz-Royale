package com.quizroyale.quiz_royale.repositories.practice;

import com.quizroyale.quiz_royale.entities.practice.UserCategoryStats;
import com.quizroyale.quiz_royale.entities.question.Question.Category;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserCategoryStatsRepository extends JpaRepository<UserCategoryStats, Long> {

    Optional<UserCategoryStats> findByUserIdAndCategory(Long userId, Category category);

    List<UserCategoryStats> findByUserId(Long userId);
}

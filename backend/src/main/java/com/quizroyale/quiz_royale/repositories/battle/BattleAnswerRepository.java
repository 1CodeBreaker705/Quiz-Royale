package com.quizroyale.quiz_royale.repositories.battle;

import com.quizroyale.quiz_royale.entities.battle.BattleAnswer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface BattleAnswerRepository extends JpaRepository<BattleAnswer, Long> {

    boolean existsByBattleQuestionIdAndUserId(Long battleQuestionId, Long userId);

    Optional<BattleAnswer> findByBattleQuestionIdAndUserId(Long battleQuestionId, Long userId);

    List<BattleAnswer> findByBattleQuestionRoomIdAndUserId(Long roomId, Long userId);
}

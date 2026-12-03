package com.quizroyale.quiz_royale.repositories.battle;

import com.quizroyale.quiz_royale.entities.battle.BattleAnswer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface BattleAnswerRepository extends JpaRepository<BattleAnswer, Long> {

    boolean existsByBattleQuestionIdAndUserId(Long battleQuestionId, Long userId);

    Optional<BattleAnswer> findByBattleQuestionIdAndUserId(Long battleQuestionId, Long userId);

    List<BattleAnswer> findByBattleQuestionRoomIdAndUserId(Long roomId, Long userId);

    @Modifying
    @Query("DELETE FROM BattleAnswer ba WHERE ba.battleQuestion.id IN (SELECT bq.id FROM BattleQuestion bq WHERE bq.room.id IN :roomIds)")
    void deleteByRoomIds(@Param("roomIds") Collection<Long> roomIds);
}

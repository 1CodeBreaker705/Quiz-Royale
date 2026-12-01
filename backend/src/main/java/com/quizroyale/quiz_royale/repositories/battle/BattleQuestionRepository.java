package com.quizroyale.quiz_royale.repositories.battle;

import com.quizroyale.quiz_royale.entities.battle.BattleQuestion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface BattleQuestionRepository extends JpaRepository<BattleQuestion, Long> {

    Optional<BattleQuestion> findByRoomIdAndQuestionOrder(Long roomId, int questionOrder);
}

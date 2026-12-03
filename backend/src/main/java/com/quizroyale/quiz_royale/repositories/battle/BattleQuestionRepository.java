package com.quizroyale.quiz_royale.repositories.battle;

import com.quizroyale.quiz_royale.entities.battle.BattleQuestion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface BattleQuestionRepository extends JpaRepository<BattleQuestion, Long> {

    Optional<BattleQuestion> findByRoomIdAndQuestionOrder(Long roomId, int questionOrder);

    @Query("SELECT bq.sourceQuestionId, MAX(r.createdAt) FROM BattleQuestion bq JOIN bq.room r JOIN r.participants p WHERE p.user.id IN :userIds GROUP BY bq.sourceQuestionId")
    List<Object[]> findSeenQuestionTimestampsByParticipantIds(@Param("userIds") Collection<Long> userIds);
}

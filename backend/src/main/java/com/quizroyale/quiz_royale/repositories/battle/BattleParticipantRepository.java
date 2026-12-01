package com.quizroyale.quiz_royale.repositories.battle;

import com.quizroyale.quiz_royale.entities.battle.BattleParticipant;
import com.quizroyale.quiz_royale.entities.battle.BattleRoom.RoomStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface BattleParticipantRepository extends JpaRepository<BattleParticipant, Long> {

    Optional<BattleParticipant> findByRoomIdAndUserId(Long roomId, Long userId);

    @Query("""
            SELECT bp FROM BattleParticipant bp
            JOIN FETCH bp.room r
            WHERE bp.user.username = :username
              AND r.status IN :activeStatuses
            """)
    List<BattleParticipant> findActiveParticipationsByUsername(
            @Param("username") String username,
            @Param("activeStatuses") List<RoomStatus> activeStatuses
    );
}

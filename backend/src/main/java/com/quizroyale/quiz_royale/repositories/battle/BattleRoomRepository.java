package com.quizroyale.quiz_royale.repositories.battle;

import com.quizroyale.quiz_royale.entities.battle.BattleRoom;
import com.quizroyale.quiz_royale.entities.battle.BattleRoom.RoomStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface BattleRoomRepository extends JpaRepository<BattleRoom, Long> {

    Optional<BattleRoom> findByRoomCode(String roomCode);

    boolean existsByRoomCode(String roomCode);

    @Query("""
            SELECT DISTINCT r FROM BattleRoom r
            LEFT JOIN r.participants p
            WHERE r.status = :waitingStatus
               OR (r.status = :inProgressStatus AND p.user.id = :userId)
            ORDER BY r.createdAt DESC
            """)
    List<BattleRoom> findJoinableOrActiveRoomsForUser(
            @Param("userId") Long userId,
            @Param("waitingStatus") RoomStatus waitingStatus,
            @Param("inProgressStatus") RoomStatus inProgressStatus
    );

    @Query("""
            SELECT DISTINCT r FROM BattleRoom r
            JOIN r.participants p
            WHERE p.user.id = :userId
              AND r.status IN :statuses
            """)
    List<BattleRoom> findRoomsByParticipantUserIdAndStatusIn(
            @Param("userId") Long userId,
            @Param("statuses") Collection<RoomStatus> statuses
    );

    @Query("""
            SELECT r FROM BattleRoom r
            WHERE (r.status IN :finishedStatuses
                   AND (r.completedAt < :finishedCutoff OR (r.completedAt IS NULL AND r.createdAt < :finishedCutoff)))
               OR (r.status = :waitingStatus AND r.createdAt < :waitingCutoff)
               OR (r.status = :inProgressStatus AND r.matchDeadline IS NOT NULL AND r.matchDeadline < :finishedCutoff)
            """)
    List<BattleRoom> findStaleRooms(
            @Param("finishedStatuses") Collection<RoomStatus> finishedStatuses,
            @Param("finishedCutoff") Instant finishedCutoff,
            @Param("waitingStatus") RoomStatus waitingStatus,
            @Param("waitingCutoff") Instant waitingCutoff,
            @Param("inProgressStatus") RoomStatus inProgressStatus
    );
}

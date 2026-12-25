package com.quizroyale.quiz_royale.dto.battle;

import java.time.Instant;

public record BattleRoomEvent(
        EventType type,
        String roomCode,
        String message,
        BattleRoomStateResponse room,
        String winnerUsername,
        Instant timestamp
) {
    public enum EventType {
        PLAYER_JOINED,
        PLAYER_LEFT,
        PLAYER_DISCONNECTED,
        PLAYER_RECONNECTED,
        READY_CHANGED,
        MATCH_STARTED,
        PROGRESS_UPDATED,
        MATCH_COMPLETED,
        ROOM_CANCELLED
    }
}

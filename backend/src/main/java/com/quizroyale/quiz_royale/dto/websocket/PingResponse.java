package com.quizroyale.quiz_royale.dto.websocket;

import java.time.Instant;

public record PingResponse(
        String username,
        String reply,
        Instant timestamp
) {}

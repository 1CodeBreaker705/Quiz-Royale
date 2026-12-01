package com.quizroyale.quiz_royale.controllers.websocket;

import com.quizroyale.quiz_royale.dto.websocket.PingMessage;
import com.quizroyale.quiz_royale.dto.websocket.PingResponse;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.SendTo;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

import java.security.Principal;
import java.time.Instant;

@Controller
public class WebSocketPingController {

    private final SimpMessagingTemplate messagingTemplate;

    public WebSocketPingController(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    // Client sends to /app/ping -> server broadcasts to everyone subscribed to /topic/pong
    @MessageMapping("/ping")
    @SendTo("/topic/pong")
    public PingResponse broadcastPing(PingMessage request, Principal principal) {
        return new PingResponse(
                principal.getName(),
                "Broadcast pong: " + request.message(),
                Instant.now()
        );
    }

    // Client sends to /app/ping/private -> server replies privately to /user/queue/reply
    @MessageMapping("/ping/private")
    public void privatePing(PingMessage request, Principal principal) {
        PingResponse reply = new PingResponse(
                principal.getName(),
                "Private pong: " + request.message(),
                Instant.now()
        );
        messagingTemplate.convertAndSendToUser(principal.getName(), "/queue/reply", reply);
    }
}

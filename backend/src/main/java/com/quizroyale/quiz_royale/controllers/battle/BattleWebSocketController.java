package com.quizroyale.quiz_royale.controllers.battle;

import com.quizroyale.quiz_royale.dto.battle.BattleAnswerRequest;
import com.quizroyale.quiz_royale.dto.battle.ReadyToggleRequest;
import com.quizroyale.quiz_royale.dto.battle.StartBattleRequest;
import com.quizroyale.quiz_royale.services.battle.BattleService;
import jakarta.validation.Valid;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.stereotype.Controller;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.time.Instant;
import java.util.Map;

@Controller
public class BattleWebSocketController {

    private final BattleService battleService;

    public BattleWebSocketController(BattleService battleService) {
        this.battleService = battleService;
    }

    @MessageMapping("/room/{roomCode}/ready")
    public void toggleReady(
            @DestinationVariable String roomCode,
            @Valid ReadyToggleRequest request,
            Principal principal
    ) {
        battleService.toggleReady(principal.getName(), roomCode, request.ready());
    }

    @MessageMapping("/room/{roomCode}/start")
    public void startMatch(
            @DestinationVariable String roomCode,
            @Payload(required = false) StartBattleRequest request,
            Principal principal
    ) {
        battleService.startMatch(
                principal.getName(),
                roomCode,
                request != null ? request.excludeQuestionIds() : null
        );
    }

    @MessageMapping("/room/{roomCode}/answer")
    public void submitAnswer(
            @DestinationVariable String roomCode,
            BattleAnswerRequest request,
            Principal principal
    ) {
        battleService.submitAnswer(principal.getName(), roomCode, request);
    }

    @MessageExceptionHandler(ResponseStatusException.class)
    @SendToUser("/queue/errors")
    public Map<String, Object> handleStatusError(ResponseStatusException ex) {
        String message = (ex.getReason() != null) ? ex.getReason() : "Battle action rejected";
        return Map.of(
                "status", ex.getStatusCode().value(),
                "message", message,
                "timestamp", Instant.now().toString()
        );
    }
}

package com.quizroyale.quiz_royale.controllers.battle;

import com.quizroyale.quiz_royale.dto.battle.BattleNextRequest;
import com.quizroyale.quiz_royale.dto.battle.BattleRoomStateResponse;
import com.quizroyale.quiz_royale.dto.battle.CreateRoomRequest;
import com.quizroyale.quiz_royale.dto.battle.ReadyToggleRequest;
import com.quizroyale.quiz_royale.dto.battle.StartBattleRequest;
import com.quizroyale.quiz_royale.entities.user.User;
import com.quizroyale.quiz_royale.services.battle.BattleService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/battle/rooms")
public class BattleController {

    private final BattleService battleService;

    public BattleController(BattleService battleService) {
        this.battleService = battleService;
    }

    @GetMapping
    public ResponseEntity<List<BattleRoomStateResponse>> listRooms(@AuthenticationPrincipal User currentUser) {
        return ResponseEntity.ok(battleService.listJoinableOrActiveRooms(currentUser));
    }

    @PostMapping
    public ResponseEntity<BattleRoomStateResponse> createRoom(
            @AuthenticationPrincipal User currentUser,
            @Valid @RequestBody CreateRoomRequest request
    ) {
        return new ResponseEntity<>(battleService.createRoom(currentUser, request), HttpStatus.CREATED);
    }

    @GetMapping("/{roomCode}")
    public ResponseEntity<BattleRoomStateResponse> getRoom(
            @AuthenticationPrincipal User currentUser,
            @PathVariable String roomCode
    ) {
        return ResponseEntity.ok(battleService.getRoomState(currentUser, roomCode));
    }

    @PostMapping("/{roomCode}/join")
    public ResponseEntity<BattleRoomStateResponse> joinRoom(
            @AuthenticationPrincipal User currentUser,
            @PathVariable String roomCode
    ) {
        return ResponseEntity.ok(battleService.joinRoom(currentUser, roomCode));
    }

    @PostMapping("/{roomCode}/leave")
    public ResponseEntity<Void> leaveRoom(
            @AuthenticationPrincipal User currentUser,
            @PathVariable String roomCode
    ) {
        battleService.leaveRoom(currentUser, roomCode);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{roomCode}/ready")
    public ResponseEntity<BattleRoomStateResponse> toggleReady(
            @AuthenticationPrincipal User currentUser,
            @PathVariable String roomCode,
            @RequestBody ReadyToggleRequest request
    ) {
        return ResponseEntity.ok(battleService.toggleReady(currentUser.getUsername(), roomCode, request.ready()));
    }

    @PostMapping("/{roomCode}/start")
    public ResponseEntity<BattleRoomStateResponse> startMatch(
            @AuthenticationPrincipal User currentUser,
            @PathVariable String roomCode,
            @Valid @RequestBody(required = false) StartBattleRequest request
    ) {
        return ResponseEntity.ok(battleService.startMatch(
                currentUser.getUsername(),
                roomCode,
                request != null ? request.excludeQuestionIds() : null
        ));
    }

    @PostMapping("/{roomCode}/next")
    public ResponseEntity<BattleRoomStateResponse> nextQuestion(
            @AuthenticationPrincipal User currentUser,
            @PathVariable String roomCode,
            @Valid @RequestBody(required = false) BattleNextRequest request
    ) {
        return ResponseEntity.ok(battleService.advanceQuestion(currentUser, roomCode, request));
    }

    @PostMapping("/{roomCode}/cancel")
    public ResponseEntity<BattleRoomStateResponse> cancelRoom(
            @AuthenticationPrincipal User currentUser,
            @PathVariable String roomCode
    ) {
        return ResponseEntity.ok(battleService.cancelRoom(currentUser, roomCode));
    }
}

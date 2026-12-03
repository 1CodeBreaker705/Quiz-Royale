package com.quizroyale.quiz_royale.controllers.user;

import com.quizroyale.quiz_royale.dto.user.AuthResponse;
import com.quizroyale.quiz_royale.dto.user.LoginRequest;
import com.quizroyale.quiz_royale.dto.user.RegisterRequest;
import com.quizroyale.quiz_royale.entities.user.User;
import com.quizroyale.quiz_royale.services.battle.BattleService;
import com.quizroyale.quiz_royale.services.practice.PracticeService;
import com.quizroyale.quiz_royale.services.user.UserService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserService userService;
    private final PracticeService practiceService;
    private final BattleService battleService;

    public AuthController(
            UserService userService,
            PracticeService practiceService,
            BattleService battleService
    ) {
        this.userService = userService;
        this.practiceService = practiceService;
        this.battleService = battleService;
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        return ResponseEntity.ok(Map.of("status", "UP"));
    }

    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        AuthResponse response = userService.register(request);
        return new ResponseEntity<>(response, HttpStatus.CREATED);
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        AuthResponse response = userService.login(request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal User currentUser) {
        if (currentUser != null) {
            practiceService.cleanupSessionsOnLogout(currentUser.getId());
            battleService.handleUserLogout(currentUser);
        }
        return ResponseEntity.noContent().build();
    }
}

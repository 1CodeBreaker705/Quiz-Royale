package com.quizroyale.quiz_royale.controllers.practice;

import com.quizroyale.quiz_royale.dto.practice.*;
import com.quizroyale.quiz_royale.entities.user.User;
import com.quizroyale.quiz_royale.services.practice.PracticeService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/practice")
public class PracticeController {

    private final PracticeService practiceService;

    public PracticeController(PracticeService practiceService) {
        this.practiceService = practiceService;
    }

    @PostMapping("/start")
    public ResponseEntity<PracticeSessionResponse> startSession(
            @AuthenticationPrincipal User currentUser,
            @Valid @RequestBody StartPracticeRequest request
    ) {
        PracticeSessionResponse response = practiceService.startSession(currentUser, request);
        return new ResponseEntity<>(response, HttpStatus.CREATED);
    }

    @GetMapping("/stats")
    public ResponseEntity<List<CategoryStatsResponse>> getCategoryStats(
            @AuthenticationPrincipal User currentUser
    ) {
        return ResponseEntity.ok(practiceService.getCategoryStats(currentUser));
    }

    @PostMapping("/{sessionId}/answer")
    public ResponseEntity<PracticeAnswerFeedbackResponse> submitAnswer(
            @AuthenticationPrincipal User currentUser,
            @PathVariable Long sessionId,
            @Valid @RequestBody PracticeAnswerRequest request
    ) {
        return ResponseEntity.ok(practiceService.submitAnswer(currentUser, sessionId, request));
    }

    @PostMapping("/{sessionId}/next")
    public ResponseEntity<PracticeSessionResponse> nextQuestion(
            @AuthenticationPrincipal User currentUser,
            @PathVariable Long sessionId,
            @Valid @RequestBody(required = false) PracticeAnswerRequest request
    ) {
        return ResponseEntity.ok(practiceService.nextQuestion(currentUser, sessionId, request));
    }

    @GetMapping("/{sessionId}")
    public ResponseEntity<PracticeSessionResponse> getSession(
            @AuthenticationPrincipal User currentUser,
            @PathVariable Long sessionId
    ) {
        return ResponseEntity.ok(practiceService.getSession(currentUser, sessionId));
    }
}

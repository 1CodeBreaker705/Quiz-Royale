package com.quizroyale.quiz_royale.services.battle;

import com.quizroyale.quiz_royale.dto.battle.BattleAnswerRequest;
import com.quizroyale.quiz_royale.dto.battle.BattleLeaderboardEntry;
import com.quizroyale.quiz_royale.dto.battle.BattleNextRequest;
import com.quizroyale.quiz_royale.dto.battle.BattleQuestionReviewView;
import com.quizroyale.quiz_royale.dto.battle.BattleQuestionView;
import com.quizroyale.quiz_royale.dto.battle.BattleRoomEvent;
import com.quizroyale.quiz_royale.dto.battle.BattleRoomEvent.EventType;
import com.quizroyale.quiz_royale.dto.battle.BattleRoomStateResponse;
import com.quizroyale.quiz_royale.dto.battle.BattleSubmissionAck;
import com.quizroyale.quiz_royale.dto.battle.CreateRoomRequest;
import com.quizroyale.quiz_royale.entities.battle.BattleAnswer;
import com.quizroyale.quiz_royale.entities.battle.BattleParticipant;
import com.quizroyale.quiz_royale.entities.battle.BattleQuestion;
import com.quizroyale.quiz_royale.entities.battle.BattleRoom;
import com.quizroyale.quiz_royale.entities.battle.BattleRoom.RoomStatus;
import com.quizroyale.quiz_royale.entities.question.Question;
import com.quizroyale.quiz_royale.entities.question.Question.OptionChoice;
import com.quizroyale.quiz_royale.entities.user.User;
import com.quizroyale.quiz_royale.repositories.battle.BattleAnswerRepository;
import com.quizroyale.quiz_royale.repositories.battle.BattleParticipantRepository;
import com.quizroyale.quiz_royale.repositories.battle.BattleQuestionRepository;
import com.quizroyale.quiz_royale.repositories.battle.BattleRoomRepository;
import com.quizroyale.quiz_royale.repositories.user.UserRepository;
import com.quizroyale.quiz_royale.services.question.QuestionService;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.security.Principal;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class BattleService {

    private static final int ROOM_CODE_LENGTH = 6;
    private static final String ROOM_CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int POINTS_PER_CORRECT = 100;
    private static final int LOCK_STRIPES = 256;
    private static final Duration FINISHED_ROOM_TTL = Duration.ofMinutes(30);
    private static final Duration WAITING_ROOM_TTL = Duration.ofMinutes(120);

    private final BattleRoomRepository roomRepository;
    private final BattleParticipantRepository participantRepository;
    private final BattleQuestionRepository battleQuestionRepository;
    private final BattleAnswerRepository answerRepository;
    private final QuestionService questionService;
    private final UserRepository userRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final TransactionTemplate transactionTemplate;

    private final long disconnectGraceSeconds;

    private final SecureRandom random = new SecureRandom();
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(4, r -> {
        Thread thread = new Thread(r, "battle-scheduler");
        thread.setDaemon(true);
        return thread;
    });
    private final Object[] lockStripes = new Object[LOCK_STRIPES];
    private final ConcurrentHashMap<String, ScheduledFuture<?>> activeRoomTimers = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ScheduledFuture<?>> disconnectTimers = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Set<String>> userActiveSessions = new ConcurrentHashMap<>();

    public BattleService(
            BattleRoomRepository roomRepository,
            BattleParticipantRepository participantRepository,
            BattleQuestionRepository battleQuestionRepository,
            BattleAnswerRepository answerRepository,
            QuestionService questionService,
            UserRepository userRepository,
            SimpMessagingTemplate messagingTemplate,
            PlatformTransactionManager transactionManager,
            @Value("${battle.disconnect-grace-seconds:30}") long disconnectGraceSeconds
    ) {
        this.roomRepository = roomRepository;
        this.participantRepository = participantRepository;
        this.battleQuestionRepository = battleQuestionRepository;
        this.answerRepository = answerRepository;
        this.questionService = questionService;
        this.userRepository = userRepository;
        this.messagingTemplate = messagingTemplate;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.disconnectGraceSeconds = disconnectGraceSeconds;
        for (int i = 0; i < LOCK_STRIPES; i++) {
            lockStripes[i] = new Object();
        }
    }

    @PreDestroy
    public void shutdownScheduler() {
        scheduler.shutdownNow();
    }

    // ── REST / LOBBY OPERATIONS ─────────────────────────────────────────────

    public List<BattleRoomStateResponse> listJoinableOrActiveRooms(User currentUser) {
        List<BattleRoomStateResponse> rooms = transactionTemplate.execute(status ->
                roomRepository.findJoinableOrActiveRoomsForUser(
                                currentUser.getId(), RoomStatus.WAITING, RoomStatus.IN_PROGRESS
                        ).stream()
                        .map(room -> buildStateResponse(room, currentUser.getId()))
                        .toList()
        );
        return (rooms != null) ? rooms : List.of();
    }

    public BattleRoomStateResponse createRoom(User host, CreateRoomRequest request) {
        String roomCode = generateUniqueRoomCode();
        Object lock = lockFor(roomCode);

        synchronized (lock) {
            return transactionTemplate.execute(status -> {
                BattleRoom room = new BattleRoom(
                        roomCode,
                        host,
                        request.category(),
                        request.difficulty(),
                        request.questionCount(),
                        request.durationSeconds(),
                        request.maxPlayers()
                );
                room.addParticipant(new BattleParticipant(host, true, true));
                BattleRoom saved = roomRepository.save(room);
                return buildStateResponse(saved, host.getId());
            });
        }
    }

    public BattleRoomStateResponse joinRoom(User user, String rawRoomCode) {
        String code = normalizeCode(rawRoomCode);
        Object lock = lockFor(code);
        List<BattleRoomEvent> outboundEvents = new ArrayList<>();

        BattleRoomStateResponse response;
        synchronized (lock) {
            response = transactionTemplate.execute(status -> {
                BattleRoom room = findRoomOrThrow(code);
                Optional<BattleParticipant> existingOpt =
                        participantRepository.findByRoomIdAndUserId(room.getId(), user.getId());

                if (existingOpt.isPresent()) {
                    if (room.getStatus() == RoomStatus.COMPLETED || room.getStatus() == RoomStatus.CANCELLED) {
                        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This match has already ended");
                    }

                    BattleParticipant existing = existingOpt.get();
                    boolean wasDisconnected = !existing.isConnected();
                    existing.setConnected(true);
                    existing.setDisconnectedAt(null);
                    cancelDisconnectTimer(code, user.getUsername());

                    BattleRoom saved = roomRepository.save(room);
                    BattleRoomStateResponse state = buildStateResponse(saved, user.getId());

                    if (wasDisconnected) {
                        outboundEvents.add(roomUpdateEvent(
                                EventType.PLAYER_RECONNECTED,
                                code,
                                user.getUsername() + " reconnected to the room",
                                buildStateResponse(saved, null)
                        ));
                    }
                    return state;
                }

                if (room.getStatus() != RoomStatus.WAITING) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Match has already started or ended");
                }
                if (room.getParticipants().size() >= room.getMaxPlayers()) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Room is full");
                }

                room.addParticipant(new BattleParticipant(user, false, false));
                BattleRoom saved = roomRepository.save(room);

                outboundEvents.add(roomUpdateEvent(
                        EventType.PLAYER_JOINED,
                        code,
                        user.getUsername() + " joined the room",
                        buildStateResponse(saved, null)
                ));
                return buildStateResponse(saved, user.getId());
            });
        }

        publishEvents(outboundEvents);
        return response;
    }

    public BattleRoomStateResponse getRoomState(User user, String rawRoomCode) {
        String code = normalizeCode(rawRoomCode);
        Object lock = lockFor(code);

        synchronized (lock) {
            return transactionTemplate.execute(status -> {
                BattleRoom room = findRoomOrThrow(code);
                boolean isParticipant = participantRepository
                        .findByRoomIdAndUserId(room.getId(), user.getId())
                        .isPresent();

                if (room.getStatus() != RoomStatus.WAITING && !isParticipant) {
                    throw new ResponseStatusException(
                            HttpStatus.FORBIDDEN,
                            "Only room participants can view an active or finished match"
                    );
                }

                return buildStateResponse(room, user.getId());
            });
        }
    }

    public BattleRoomStateResponse toggleReady(String username, String rawRoomCode, boolean ready) {
        String code = normalizeCode(rawRoomCode);
        Object lock = lockFor(code);
        List<BattleRoomEvent> outboundEvents = new ArrayList<>();

        BattleRoomStateResponse response;
        synchronized (lock) {
            response = transactionTemplate.execute(status -> {
                User user = findUserOrThrow(username);
                BattleRoom room = findRoomOrThrow(code);

                if (room.getStatus() != RoomStatus.WAITING) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Ready state can only change in lobby");
                }

                BattleParticipant participant = findParticipantOrThrow(room, user.getId());
                participant.setReady(ready);
                BattleRoom saved = roomRepository.save(room);

                outboundEvents.add(roomUpdateEvent(
                        EventType.READY_CHANGED,
                        code,
                        username + (ready ? " is ready" : " is not ready"),
                        buildStateResponse(saved, null)
                ));
                return buildStateResponse(saved, user.getId());
            });
        }

        publishEvents(outboundEvents);
        return response;
    }

    public void leaveRoom(User user, String rawRoomCode) {
        String code = normalizeCode(rawRoomCode);
        Object lock = lockFor(code);
        List<BattleRoomEvent> outboundEvents = new ArrayList<>();
        boolean completedAll = false;

        synchronized (lock) {
            Boolean shouldComplete = transactionTemplate.execute(status -> {
                BattleRoom room = findRoomOrThrow(code);
                BattleParticipant participant = findParticipantOrThrow(room, user.getId());
                cancelDisconnectTimer(code, user.getUsername());

                if (room.getStatus() == RoomStatus.COMPLETED || room.getStatus() == RoomStatus.CANCELLED) {
                    participant.setConnected(false);
                    participant.setDisconnectedAt(Instant.now());
                    boolean anyConnected = room.getParticipants().stream().anyMatch(BattleParticipant::isConnected);
                    if (!anyConnected) {
                        deleteRooms(List.of(room));
                        return false;
                    }
                    roomRepository.save(room);
                    return false;
                }

                if (room.getStatus() == RoomStatus.WAITING) {
                    removeParticipantInWaitingRoom(
                            room,
                            participant,
                            code,
                            "Room closed because all players left",
                            user.getUsername() + " left the room",
                            outboundEvents
                    );
                    return false;
                }

                // Leaving while IN_PROGRESS
                participant.setConnected(false);
                participant.setDisconnectedAt(Instant.now());
                if (participant.isHost()) {
                    promoteConnectedHostInProgress(room, participant);
                }

                long connectedCount = room.getParticipants().stream().filter(BattleParticipant::isConnected).count();
                if (connectedCount == 0) {
                    cancelRoomTimer(code);
                    room.setStatus(RoomStatus.CANCELLED);
                    room.setCompletedAt(Instant.now());
                    BattleRoom saved = roomRepository.save(room);
                    outboundEvents.add(roomUpdateEvent(
                            EventType.ROOM_CANCELLED,
                            code,
                            "Match cancelled because all players left",
                            buildStateResponse(saved, null)
                    ));
                    return false;
                }

                if (hasEveryConnectedPlayerFinished(room)) {
                    finalizeMatch(room, Instant.now(), "Match completed — remaining players finished!", outboundEvents);
                    return true;
                }

                BattleRoom saved = roomRepository.save(room);
                outboundEvents.add(roomUpdateEvent(
                        EventType.PLAYER_LEFT,
                        code,
                        user.getUsername() + " left the match",
                        buildStateResponse(saved, null)
                ));
                return false;
            });
            completedAll = Boolean.TRUE.equals(shouldComplete);
        }

        if (completedAll) {
            cancelRoomTimer(code);
        }
        publishEvents(outboundEvents);
    }

    public BattleRoomStateResponse cancelRoom(User user, String rawRoomCode) {
        String code = normalizeCode(rawRoomCode);
        Object lock = lockFor(code);
        List<BattleRoomEvent> outboundEvents = new ArrayList<>();

        BattleRoomStateResponse response;
        synchronized (lock) {
            response = transactionTemplate.execute(status -> {
                BattleRoom room = findRoomOrThrow(code);
                if (!room.getHost().getId().equals(user.getId())) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the host can cancel the room");
                }
                if (room.getStatus() == RoomStatus.COMPLETED || room.getStatus() == RoomStatus.CANCELLED) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Match is already finished or cancelled");
                }

                cancelRoomTimer(code);
                room.setStatus(RoomStatus.CANCELLED);
                room.setCompletedAt(Instant.now());
                BattleRoom saved = roomRepository.save(room);

                BattleRoomStateResponse state = buildStateResponse(saved, user.getId());
                outboundEvents.add(roomUpdateEvent(
                        EventType.ROOM_CANCELLED,
                        code,
                        "Match cancelled by host",
                        buildStateResponse(saved, null)
                ));
                return state;
            });
        }

        publishEvents(outboundEvents);
        return response;
    }

    // ── MATCH START, PER-PLAYER SUBMIT & MANUAL NEXT ADVANCEMENT ────────────

    public BattleRoomStateResponse startMatch(String username, String rawRoomCode) {
        return startMatch(username, rawRoomCode, null);
    }

    public BattleRoomStateResponse startMatch(
            String username,
            String rawRoomCode,
            Collection<Long> excludeQuestionIds
    ) {
        String code = normalizeCode(rawRoomCode);
        Object lock = lockFor(code);
        List<BattleRoomEvent> outboundEvents = new ArrayList<>();
        Instant[] deadlineHolder = new Instant[1];

        BattleRoomStateResponse response;
        synchronized (lock) {
            response = transactionTemplate.execute(status -> {
                User user = findUserOrThrow(username);
                BattleRoom room = findRoomOrThrow(code);

                if (!room.getHost().getId().equals(user.getId())) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the host can start the match");
                }
                if (room.getStatus() != RoomStatus.WAITING) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Match has already started or ended");
                }
                if (room.getParticipants().size() < 2) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "At least 2 players are required to start");
                }

                boolean allReady = room.getParticipants().stream()
                        .allMatch(p -> p.isHost() || p.isReady());
                if (!allReady) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "All players must be ready before starting");
                }

                List<Question> pool = questionService.findMatchingEntities(room.getCategory(), room.getDifficulty());
                if (pool.size() < room.getQuestionCount()) {
                    throw new ResponseStatusException(
                            HttpStatus.BAD_REQUEST,
                            "Not enough questions available (requested " + room.getQuestionCount() + ", found " + pool.size() + ")"
                    );
                }

                List<Question> selected = QuestionService.selectQuestionsWithExclusions(
                        pool,
                        room.getQuestionCount(),
                        excludeQuestionIds
                );

                Instant now = Instant.now();
                Instant deadline = now.plusSeconds(room.getDurationSeconds());
                deadlineHolder[0] = deadline;

                room.setStatus(RoomStatus.IN_PROGRESS);
                room.setStartedAt(now);
                room.setMatchDeadline(deadline);

                for (BattleParticipant p : room.getParticipants()) {
                    p.setReady(true);
                    p.setCurrentQuestionIndex(0);
                    p.setQuestionStartedAt(now);
                    p.setAnsweredCount(0);
                    p.setFinished(false);
                    p.setScore(0);
                    p.setCorrectAnswers(0);
                    p.setTotalResponseTimeMs(0L);
                    p.setFinalRank(null);
                }
                for (int i = 0; i < selected.size(); i++) {
                    room.addQuestion(new BattleQuestion(i, selected.get(i)));
                }

                BattleRoom saved = roomRepository.save(room);

                outboundEvents.add(roomUpdateEvent(
                        EventType.MATCH_STARTED,
                        code,
                        "Match started! Battle timer: " + formatDurationLabel(saved.getDurationSeconds()),
                        buildStateResponse(saved, null)
                ));

                return buildStateResponse(saved, user.getId());
            });
        }

        publishEvents(outboundEvents);
        scheduleMatchTimeout(code, deadlineHolder[0]);
        return response;
    }

    public void submitAnswer(String username, String rawRoomCode, BattleAnswerRequest request) {
        Instant now = Instant.now();
        if (request == null || request.selectedOption() == null || request.questionNumber() < 1) {
            int qNum = (request != null) ? request.questionNumber() : 0;
            BattleSubmissionAck invalidAck = new BattleSubmissionAck(
                    false, qNum, null,
                    "Valid questionNumber (>= 1) and selectedOption (A, B, C, or D) are required",
                    now
            );
            messagingTemplate.convertAndSendToUser(username, "/queue/battle", invalidAck);
            return;
        }

        String code = normalizeCode(rawRoomCode);
        Object lock = lockFor(code);

        BattleSubmissionAck ack;
        List<BattleRoomEvent> outboundEvents = new ArrayList<>();
        boolean expiredNow = false;

        synchronized (lock) {
            SubmissionOutcome outcome = transactionTemplate.execute(status -> {
                User user = userRepository.findByUsername(username).orElse(null);
                BattleRoom room = roomRepository.findByRoomCode(code).orElse(null);

                if (user == null || room == null) {
                    return SubmissionOutcome.rejected(request.questionNumber(), "Room or user not found", now);
                }
                if (room.getStatus() != RoomStatus.IN_PROGRESS) {
                    return SubmissionOutcome.rejected(request.questionNumber(), "Match is not in progress", now);
                }
                if (room.getMatchDeadline() != null && now.isAfter(room.getMatchDeadline())) {
                    finalizeMatch(room, now, "Battle timer ended — final scores locked!", outboundEvents);
                    return SubmissionOutcome.expired(request.questionNumber(), now);
                }

                BattleParticipant participant = participantRepository
                        .findByRoomIdAndUserId(room.getId(), user.getId())
                        .orElse(null);
                if (participant == null) {
                    return SubmissionOutcome.rejected(request.questionNumber(), "You are not a participant in this room", now);
                }
                if (participant.isFinished()) {
                    return SubmissionOutcome.rejected(request.questionNumber(), "You already finished all questions", now);
                }

                int expectedOrder = participant.getCurrentQuestionIndex();
                if (request.questionNumber() - 1 != expectedOrder) {
                    return SubmissionOutcome.rejected(request.questionNumber(), "Question is not your active question", now);
                }

                BattleQuestion activeQuestion = battleQuestionRepository
                        .findByRoomIdAndQuestionOrder(room.getId(), expectedOrder)
                        .orElse(null);
                if (activeQuestion == null) {
                    return SubmissionOutcome.rejected(request.questionNumber(), "Active question not found", now);
                }

                if (answerRepository.existsByBattleQuestionIdAndUserId(activeQuestion.getId(), user.getId())) {
                    return SubmissionOutcome.rejected(
                            request.questionNumber(),
                            "Duplicate submission: you already answered this question",
                            now
                    );
                }

                recordParticipantAnswer(user, room, participant, activeQuestion, request.selectedOption(), now);

                BattleRoom saved = roomRepository.save(room);
                outboundEvents.add(roomUpdateEvent(
                        EventType.PROGRESS_UPDATED,
                        code,
                        username + " answered question " + request.questionNumber() + " of " + saved.getQuestionCount(),
                        buildStateResponse(saved, null)
                ));

                BattleSubmissionAck acceptedAck = new BattleSubmissionAck(
                        true,
                        request.questionNumber(),
                        request.selectedOption().name(),
                        null,
                        now
                );
                return new SubmissionOutcome(acceptedAck, false);
            });

            ack = outcome.ack();
            expiredNow = outcome.timerExpired();
        }

        if (expiredNow) {
            cancelRoomTimer(code);
        }

        // Send private acknowledgement WITHOUT spoiling right/wrong before match end
        messagingTemplate.convertAndSendToUser(username, "/queue/battle", ack);
        publishEvents(outboundEvents);
    }

    public BattleRoomStateResponse advanceQuestion(User user, String rawRoomCode) {
        return advanceQuestion(user, rawRoomCode, null);
    }

    public BattleRoomStateResponse advanceQuestion(User user, String rawRoomCode, BattleNextRequest request) {
        String code = normalizeCode(rawRoomCode);
        Object lock = lockFor(code);
        List<BattleRoomEvent> outboundEvents = new ArrayList<>();
        boolean shouldCancelTimer = false;
        Instant now = Instant.now();

        BattleRoomStateResponse response;
        synchronized (lock) {
            AdvanceOutcome outcome = transactionTemplate.execute(status -> {
                BattleRoom room = findRoomOrThrow(code);
                BattleParticipant participant = findParticipantOrThrow(room, user.getId());

                if (room.getStatus() == RoomStatus.COMPLETED) {
                    return new AdvanceOutcome(buildStateResponse(room, user.getId()), false);
                }
                if (room.getStatus() != RoomStatus.IN_PROGRESS) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Match is not in progress");
                }

                if (room.getMatchDeadline() != null && now.isAfter(room.getMatchDeadline())) {
                    finalizeMatch(room, now, "Battle timer ended — final scores locked!", outboundEvents);
                    return new AdvanceOutcome(buildStateResponse(room, user.getId()), true);
                }

                if (participant.isFinished()) {
                    return new AdvanceOutcome(buildStateResponse(room, user.getId()), false);
                }

                int currentOrder = participant.getCurrentQuestionIndex();
                BattleQuestion currentQuestion = battleQuestionRepository
                        .findByRoomIdAndQuestionOrder(room.getId(), currentOrder)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Current question not found"));

                boolean alreadyAnswered = answerRepository.existsByBattleQuestionIdAndUserId(
                        currentQuestion.getId(), user.getId()
                );
                if (!alreadyAnswered) {
                    if (request == null || request.selectedOption() == null) {
                        throw new ResponseStatusException(
                                HttpStatus.BAD_REQUEST,
                                "Please select an option before moving to the next question"
                        );
                    }
                    recordParticipantAnswer(user, room, participant, currentQuestion, request.selectedOption(), now);
                }

                if (currentOrder + 1 < room.getQuestionCount()) {
                    participant.setCurrentQuestionIndex(currentOrder + 1);
                    participant.setQuestionStartedAt(now);
                    BattleRoom saved = roomRepository.save(room);

                    outboundEvents.add(roomUpdateEvent(
                            EventType.PROGRESS_UPDATED,
                            code,
                            user.getUsername() + " moved to question " + (currentOrder + 2) + " of " + saved.getQuestionCount(),
                            buildStateResponse(saved, null)
                    ));
                    return new AdvanceOutcome(buildStateResponse(saved, user.getId()), false);
                }

                // Player finished the last question
                participant.setFinished(true);
                BattleRoom saved = roomRepository.save(room);

                if (hasEveryConnectedPlayerFinished(saved)) {
                    finalizeMatch(saved, now, "All players finished! Final scores locked.", outboundEvents);
                    return new AdvanceOutcome(buildStateResponse(saved, user.getId()), true);
                }

                outboundEvents.add(roomUpdateEvent(
                        EventType.PROGRESS_UPDATED,
                        code,
                        user.getUsername() + " finished all " + saved.getQuestionCount() + " questions!",
                        buildStateResponse(saved, null)
                ));
                return new AdvanceOutcome(buildStateResponse(saved, user.getId()), false);
            });

            response = outcome.response();
            shouldCancelTimer = outcome.cancelTimer();
        }

        if (shouldCancelTimer) {
            cancelRoomTimer(code);
        }
        publishEvents(outboundEvents);
        return response;
    }

    private void recordParticipantAnswer(
            User user,
            BattleRoom room,
            BattleParticipant participant,
            BattleQuestion question,
            OptionChoice selectedOption,
            Instant now
    ) {
        Instant qStart = (participant.getQuestionStartedAt() != null)
                ? participant.getQuestionStartedAt()
                : room.getStartedAt();
        long elapsedMs = (qStart != null) ? Math.max(0L, Duration.between(qStart, now).toMillis()) : 0L;

        boolean isCorrect = (selectedOption == question.getCorrectOption());
        int points = isCorrect ? POINTS_PER_CORRECT : 0;

        BattleAnswer answer = new BattleAnswer(
                question,
                participant,
                user.getId(),
                selectedOption,
                isCorrect,
                points,
                elapsedMs,
                now
        );
        answerRepository.save(answer);

        participant.setScore(participant.getScore() + points);
        participant.setTotalResponseTimeMs(participant.getTotalResponseTimeMs() + elapsedMs);
        participant.setAnsweredCount(participant.getAnsweredCount() + 1);
        if (isCorrect) {
            participant.setCorrectAnswers(participant.getCorrectAnswers() + 1);
        }
        participantRepository.save(participant);
    }

    // ── MATCH TIMEOUT FINALIZATION ──────────────────────────────────────────

    private void safeCompleteMatchByTimeout(String code) {
        try {
            completeMatchByTimeout(code);
        } catch (Exception ignored) {
            // Keep scheduler resilient
        }
    }

    private void completeMatchByTimeout(String code) {
        activeRoomTimers.remove(code);
        Object lock = lockFor(code);
        List<BattleRoomEvent> outboundEvents = new ArrayList<>();

        synchronized (lock) {
            transactionTemplate.executeWithoutResult(status -> {
                BattleRoom room = roomRepository.findByRoomCode(code).orElse(null);
                if (room == null || room.getStatus() != RoomStatus.IN_PROGRESS) {
                    return;
                }
                finalizeMatch(room, Instant.now(), "Time is up! Final scores locked for all players.", outboundEvents);
            });
        }

        publishEvents(outboundEvents);
    }

    private void finalizeMatch(
            BattleRoom room,
            Instant now,
            String eventMessage,
            List<BattleRoomEvent> outboundEvents
    ) {
        List<BattleParticipant> sorted = sortFinalStandings(room);
        for (int i = 0; i < sorted.size(); i++) {
            sorted.get(i).setFinalRank(i + 1);
        }

        room.setStatus(RoomStatus.COMPLETED);
        room.setCompletedAt(now);
        BattleRoom saved = roomRepository.save(room);

        BattleRoomStateResponse finalState = buildStateResponse(saved, null);
        outboundEvents.add(new BattleRoomEvent(
                EventType.MATCH_COMPLETED,
                saved.getRoomCode(),
                eventMessage,
                finalState,
                finalState.participants(),
                finalState.winnerUsername(),
                now
        ));
    }

    // ── WEBSOCKET PRESENCE & GRACE PERIOD RECONNECTION ──────────────────────

    @EventListener
    public void handleWebSocketConnected(SessionConnectedEvent event) {
        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(event.getMessage());
        Principal userPrincipal = (event.getUser() != null) ? event.getUser() : accessor.getUser();
        String sessionId = accessor.getSessionId();
        if (userPrincipal == null || sessionId == null) {
            return;
        }

        String username = userPrincipal.getName();
        userActiveSessions.computeIfAbsent(username, k -> ConcurrentHashMap.newKeySet()).add(sessionId);

        List<BattleParticipant> active = participantRepository.findActiveParticipationsByUsername(
                username, List.of(RoomStatus.WAITING, RoomStatus.IN_PROGRESS)
        );
        for (BattleParticipant bp : active) {
            String code = bp.getRoom().getRoomCode();
            cancelDisconnectTimer(code, username);
            if (!bp.isConnected()) {
                markParticipantReconnected(code, username);
            }
        }
    }

    @EventListener
    public void handleWebSocketDisconnected(SessionDisconnectEvent event) {
        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(event.getMessage());
        Principal userPrincipal = (event.getUser() != null) ? event.getUser() : accessor.getUser();
        String sessionId = (event.getSessionId() != null) ? event.getSessionId() : accessor.getSessionId();
        if (userPrincipal == null || sessionId == null) {
            return;
        }

        String username = userPrincipal.getName();
        Set<String> sessions = userActiveSessions.get(username);
        if (sessions != null) {
            sessions.remove(sessionId);
            if (!sessions.isEmpty()) {
                return;
            }
            userActiveSessions.remove(username);
        }

        List<BattleParticipant> active = participantRepository.findActiveParticipationsByUsername(
                username, List.of(RoomStatus.WAITING, RoomStatus.IN_PROGRESS)
        );
        for (BattleParticipant bp : active) {
            markParticipantDisconnected(bp.getRoom().getRoomCode(), username);
        }
    }

    private void markParticipantReconnected(String code, String username) {
        Object lock = lockFor(code);
        List<BattleRoomEvent> outboundEvents = new ArrayList<>();

        synchronized (lock) {
            transactionTemplate.executeWithoutResult(status -> {
                BattleRoom room = roomRepository.findByRoomCode(code).orElse(null);
                User user = userRepository.findByUsername(username).orElse(null);
                if (room == null || user == null) {
                    return;
                }
                if (room.getStatus() != RoomStatus.WAITING && room.getStatus() != RoomStatus.IN_PROGRESS) {
                    return;
                }

                BattleParticipant participant = participantRepository
                        .findByRoomIdAndUserId(room.getId(), user.getId())
                        .orElse(null);
                if (participant == null || participant.isConnected()) {
                    return;
                }

                participant.setConnected(true);
                participant.setDisconnectedAt(null);
                BattleRoom saved = roomRepository.save(room);

                outboundEvents.add(roomUpdateEvent(
                        EventType.PLAYER_RECONNECTED,
                        code,
                        username + " reconnected",
                        buildStateResponse(saved, null)
                ));
            });
        }

        publishEvents(outboundEvents);
    }

    private void markParticipantDisconnected(String code, String username) {
        Object lock = lockFor(code);
        List<BattleRoomEvent> outboundEvents = new ArrayList<>();
        boolean scheduleGrace;

        synchronized (lock) {
            Boolean updated = transactionTemplate.execute(status -> {
                BattleRoom room = roomRepository.findByRoomCode(code).orElse(null);
                User user = userRepository.findByUsername(username).orElse(null);
                if (room == null || user == null) {
                    return false;
                }
                if (room.getStatus() != RoomStatus.WAITING && room.getStatus() != RoomStatus.IN_PROGRESS) {
                    return false;
                }

                BattleParticipant participant = participantRepository
                        .findByRoomIdAndUserId(room.getId(), user.getId())
                        .orElse(null);
                if (participant == null || !participant.isConnected()) {
                    return false;
                }

                participant.setConnected(false);
                participant.setDisconnectedAt(Instant.now());
                BattleRoom saved = roomRepository.save(room);

                outboundEvents.add(roomUpdateEvent(
                        EventType.PLAYER_DISCONNECTED,
                        code,
                        username + " disconnected (grace period: " + disconnectGraceSeconds + "s)",
                        buildStateResponse(saved, null)
                ));
                return true;
            });
            scheduleGrace = Boolean.TRUE.equals(updated);
        }

        publishEvents(outboundEvents);

        if (scheduleGrace) {
            String key = disconnectKey(code, username);
            cancelDisconnectTimer(code, username);
            ScheduledFuture<?> future = scheduler.schedule(
                    () -> safeHandleDisconnectGraceExpired(code, username),
                    disconnectGraceSeconds,
                    TimeUnit.SECONDS
            );
            disconnectTimers.put(key, future);
        }
    }

    private void safeHandleDisconnectGraceExpired(String code, String username) {
        try {
            handleDisconnectGraceExpired(code, username);
        } catch (Exception ignored) {
            // Keep scheduler resilient
        }
    }

    private void handleDisconnectGraceExpired(String code, String username) {
        disconnectTimers.remove(disconnectKey(code, username));
        Object lock = lockFor(code);
        List<BattleRoomEvent> outboundEvents = new ArrayList<>();
        boolean completedAll = false;

        synchronized (lock) {
            Boolean shouldCancelTimer = transactionTemplate.execute(status -> {
                BattleRoom room = roomRepository.findByRoomCode(code).orElse(null);
                User user = userRepository.findByUsername(username).orElse(null);
                if (room == null || user == null) {
                    return false;
                }
                BattleParticipant participant = participantRepository
                        .findByRoomIdAndUserId(room.getId(), user.getId())
                        .orElse(null);
                if (participant == null || participant.isConnected()) {
                    return false;
                }

                if (room.getStatus() == RoomStatus.WAITING) {
                    removeParticipantInWaitingRoom(
                            room,
                            participant,
                            code,
                            "Room closed after disconnect timeout",
                            username + " removed after disconnect timeout",
                            outboundEvents
                    );
                    return false;
                }

                if (room.getStatus() == RoomStatus.IN_PROGRESS) {
                    if (participant.isHost()) {
                        promoteConnectedHostInProgress(room, participant);
                    }
                    long connectedCount = room.getParticipants().stream().filter(BattleParticipant::isConnected).count();
                    if (connectedCount == 0) {
                        cancelRoomTimer(code);
                        room.setStatus(RoomStatus.CANCELLED);
                        room.setCompletedAt(Instant.now());
                        BattleRoom saved = roomRepository.save(room);
                        outboundEvents.add(roomUpdateEvent(
                                EventType.ROOM_CANCELLED,
                                code,
                                "Match cancelled because all players disconnected",
                                buildStateResponse(saved, null)
                        ));
                        return true;
                    }
                    if (hasEveryConnectedPlayerFinished(room)) {
                        finalizeMatch(room, Instant.now(), "All connected players finished!", outboundEvents);
                        return true;
                    }
                    roomRepository.save(room);
                    return false;
                }

                return false;
            });
            completedAll = Boolean.TRUE.equals(shouldCancelTimer);
        }

        if (completedAll) {
            cancelRoomTimer(code);
        }
        publishEvents(outboundEvents);
    }

    public void handleUserLogout(User user) {
        if (user == null || user.getId() == null) {
            return;
        }
        List<BattleRoom> finishedRooms = transactionTemplate.execute(status ->
                roomRepository.findRoomsByParticipantUserIdAndStatusIn(
                        user.getId(),
                        List.of(RoomStatus.COMPLETED, RoomStatus.CANCELLED)
                )
        );
        if (finishedRooms == null || finishedRooms.isEmpty()) {
            return;
        }
        for (BattleRoom candidate : finishedRooms) {
            String code = candidate.getRoomCode();
            synchronized (lockFor(code)) {
                transactionTemplate.executeWithoutResult(status -> {
                    BattleRoom room = roomRepository.findByRoomCode(code).orElse(null);
                    if (room == null
                            || (room.getStatus() != RoomStatus.COMPLETED && room.getStatus() != RoomStatus.CANCELLED)) {
                        return;
                    }
                    room.getParticipants().stream()
                            .filter(p -> p.getUser().getId().equals(user.getId()))
                            .findFirst()
                            .ifPresent(p -> {
                                p.setConnected(false);
                                p.setDisconnectedAt(Instant.now());
                            });
                    boolean anyConnected = room.getParticipants().stream().anyMatch(BattleParticipant::isConnected);
                    if (!anyConnected) {
                        deleteRooms(List.of(room));
                    } else {
                        roomRepository.save(room);
                    }
                });
            }
        }
    }

    @Scheduled(fixedDelayString = "${app.cleanup.interval-ms:900000}")
    public void cleanupStaleBattleRooms() {
        cleanupStaleRooms(Instant.now());
    }

    int cleanupStaleRooms(Instant now) {
        Instant finishedCutoff = now.minus(FINISHED_ROOM_TTL);
        Instant waitingCutoff = now.minus(WAITING_ROOM_TTL);
        List<BattleRoom> candidates = transactionTemplate.execute(status ->
                roomRepository.findStaleRooms(
                        List.of(RoomStatus.COMPLETED, RoomStatus.CANCELLED),
                        finishedCutoff,
                        RoomStatus.WAITING,
                        waitingCutoff,
                        RoomStatus.IN_PROGRESS
                )
        );
        if (candidates == null || candidates.isEmpty()) {
            return 0;
        }
        int deleted = 0;
        for (BattleRoom candidate : candidates) {
            String code = candidate.getRoomCode();
            synchronized (lockFor(code)) {
                Boolean removed = transactionTemplate.execute(status -> {
                    BattleRoom room = roomRepository.findByRoomCode(code).orElse(null);
                    if (room == null) {
                        return false;
                    }
                    deleteRooms(List.of(room));
                    return true;
                });
                if (Boolean.TRUE.equals(removed)) {
                    deleted++;
                }
            }
        }
        return deleted;
    }

    private void deleteRooms(Collection<BattleRoom> rooms) {
        if (rooms == null || rooms.isEmpty()) {
            return;
        }
        List<Long> roomIds = new ArrayList<>();
        for (BattleRoom room : rooms) {
            cancelRoomTimer(room.getRoomCode());
            for (BattleParticipant p : room.getParticipants()) {
                if (p.getUser() != null) {
                    cancelDisconnectTimer(room.getRoomCode(), p.getUser().getUsername());
                }
            }
            if (room.getId() != null) {
                roomIds.add(room.getId());
            }
        }
        if (!roomIds.isEmpty()) {
            answerRepository.deleteByRoomIds(roomIds);
        }
        roomRepository.deleteAll(rooms);
    }

    // ── INTERNAL HELPERS ────────────────────────────────────────────────────

    private void scheduleMatchTimeout(String code, Instant deadline) {
        cancelRoomTimer(code);
        long delayMs = Math.max(0L, Duration.between(Instant.now(), deadline).toMillis());
        ScheduledFuture<?> future = scheduler.schedule(
                () -> safeCompleteMatchByTimeout(code),
                delayMs,
                TimeUnit.MILLISECONDS
        );
        activeRoomTimers.put(code, future);
    }

    private void cancelRoomTimer(String code) {
        ScheduledFuture<?> existing = activeRoomTimers.remove(code);
        if (existing != null) {
            existing.cancel(false);
        }
    }

    private void cancelDisconnectTimer(String code, String username) {
        ScheduledFuture<?> existing = disconnectTimers.remove(disconnectKey(code, username));
        if (existing != null) {
            existing.cancel(false);
        }
    }

    private String disconnectKey(String code, String username) {
        return code + ":" + username;
    }

    private void removeParticipantInWaitingRoom(
            BattleRoom room,
            BattleParticipant participant,
            String code,
            String emptyMessage,
            String leaveMessage,
            List<BattleRoomEvent> outboundEvents
    ) {
        boolean wasHost = participant.isHost();
        room.removeParticipant(participant);

        if (room.getParticipants().isEmpty()) {
            cancelRoomTimer(code);
            room.setStatus(RoomStatus.CANCELLED);
            room.setCompletedAt(Instant.now());
            BattleRoom saved = roomRepository.save(room);
            outboundEvents.add(roomUpdateEvent(
                    EventType.ROOM_CANCELLED,
                    code,
                    emptyMessage,
                    buildStateResponse(saved, null)
            ));
            return;
        }

        if (wasHost) {
            BattleParticipant nextHost = room.getParticipants().get(0);
            nextHost.setHost(true);
            nextHost.setReady(true);
            room.setHost(nextHost.getUser());
        }

        BattleRoom saved = roomRepository.save(room);
        outboundEvents.add(roomUpdateEvent(
                EventType.PLAYER_LEFT,
                code,
                leaveMessage,
                buildStateResponse(saved, null)
        ));
    }

    private void promoteConnectedHostInProgress(BattleRoom room, BattleParticipant leavingHost) {
        room.getParticipants().stream()
                .filter(p -> p.isConnected() && !p.getId().equals(leavingHost.getId()))
                .findFirst()
                .ifPresent(nextHost -> {
                    leavingHost.setHost(false);
                    nextHost.setHost(true);
                    room.setHost(nextHost.getUser());
                });
    }

    private Object lockFor(String code) {
        return lockStripes[Math.floorMod(code.hashCode(), LOCK_STRIPES)];
    }

    private boolean hasEveryConnectedPlayerFinished(BattleRoom room) {
        List<BattleParticipant> connected = room.getParticipants().stream()
                .filter(BattleParticipant::isConnected)
                .toList();
        return !connected.isEmpty() && connected.stream().allMatch(BattleParticipant::isFinished);
    }

    private BattleRoomStateResponse buildStateResponse(BattleRoom room, Long viewerUserId) {
        boolean completed = (room.getStatus() == RoomStatus.COMPLETED);
        boolean inProgress = (room.getStatus() == RoomStatus.IN_PROGRESS);
        List<BattleParticipant> sorted = completed
                ? sortFinalStandings(room)
                : sortLiveProgress(room);
        List<BattleLeaderboardEntry> leaderboard = buildLeaderboardFromSorted(sorted, room.getQuestionCount(), !inProgress);

        BattleQuestionView currentQuestionView = null;
        List<BattleQuestionView> questions = List.of();
        boolean viewerFinished = false;
        List<BattleQuestionReviewView> review = List.of();

        if (inProgress && !room.getQuestions().isEmpty() && viewerUserId != null) {
            BattleParticipant viewer = room.getParticipants().stream()
                    .filter(p -> p.getUser().getId().equals(viewerUserId))
                    .findFirst()
                    .orElse(null);

            if (viewer != null) {
                viewerFinished = viewer.isFinished();
                if (!viewerFinished && viewer.getCurrentQuestionIndex() < room.getQuestions().size()) {
                    Map<Long, BattleAnswer> answersByQuestionId = answerRepository
                            .findByBattleQuestionRoomIdAndUserId(room.getId(), viewerUserId)
                            .stream()
                            .collect(Collectors.toMap(a -> a.getBattleQuestion().getId(), Function.identity()));

                    questions = room.getQuestions().stream()
                            .map(q -> {
                                BattleAnswer ans = answersByQuestionId.get(q.getId());
                                return BattleQuestionView.from(
                                        q,
                                        room.getQuestionCount(),
                                        ans != null,
                                        ans != null ? ans.getSelectedOption().name() : null
                                );
                            })
                            .toList();

                    currentQuestionView = questions.get(viewer.getCurrentQuestionIndex());
                }
            }
        } else if (completed && !room.getQuestions().isEmpty() && viewerUserId != null) {
            Map<Long, BattleAnswer> answersByQuestionId = answerRepository
                    .findByBattleQuestionRoomIdAndUserId(room.getId(), viewerUserId)
                    .stream()
                    .collect(Collectors.toMap(a -> a.getBattleQuestion().getId(), Function.identity()));

            review = room.getQuestions().stream()
                    .map(q -> BattleQuestionReviewView.from(q, answersByQuestionId.get(q.getId())))
                    .toList();
        }

        long remainingSeconds = 0L;
        if (inProgress && room.getMatchDeadline() != null) {
            remainingSeconds = Math.max(0L, Duration.between(Instant.now(), room.getMatchDeadline()).getSeconds());
        }

        String winnerUsername = null;
        if (completed && !sorted.isEmpty()) {
            winnerUsername = sorted.get(0).getUser().getUsername();
        }

        return new BattleRoomStateResponse(
                room.getRoomCode(),
                room.getStatus().name(),
                room.getHost().getUsername(),
                (room.getCategory() != null) ? room.getCategory().name() : null,
                (room.getDifficulty() != null) ? room.getDifficulty().name() : null,
                room.getQuestionCount(),
                room.getDurationSeconds(),
                room.getMaxPlayers(),
                room.getMatchDeadline(),
                remainingSeconds,
                leaderboard,
                currentQuestionView,
                questions,
                viewerFinished,
                review,
                winnerUsername,
                room.getCreatedAt(),
                room.getStartedAt(),
                room.getCompletedAt()
        );
    }

    private List<BattleParticipant> sortFinalStandings(BattleRoom room) {
        return room.getParticipants().stream()
                .sorted(Comparator
                        .comparingInt(BattleParticipant::getScore).reversed()
                        .thenComparingLong(BattleParticipant::getTotalResponseTimeMs)
                        .thenComparing(BattleParticipant::getJoinedAt))
                .toList();
    }

    private List<BattleParticipant> sortLiveProgress(BattleRoom room) {
        return room.getParticipants().stream()
                .sorted(Comparator
                        .comparing(BattleParticipant::isFinished).reversed()
                        .thenComparing(Comparator.comparingInt(BattleParticipant::getAnsweredCount).reversed())
                        .thenComparingLong(BattleParticipant::getTotalResponseTimeMs)
                        .thenComparing(BattleParticipant::getJoinedAt))
                .toList();
    }

    private List<BattleLeaderboardEntry> buildLeaderboardFromSorted(
            List<BattleParticipant> sorted,
            int totalQuestions,
            boolean revealScores
    ) {
        List<BattleLeaderboardEntry> entries = new ArrayList<>();
        for (int i = 0; i < sorted.size(); i++) {
            BattleParticipant p = sorted.get(i);
            int rank = (p.getFinalRank() != null) ? p.getFinalRank() : (i + 1);
            entries.add(new BattleLeaderboardEntry(
                    rank,
                    p.getUser().getUsername(),
                    revealScores ? p.getScore() : 0,
                    revealScores ? p.getCorrectAnswers() : 0,
                    p.getAnsweredCount(),
                    p.isFinished() ? totalQuestions : p.getCurrentQuestionIndex() + 1,
                    p.isFinished(),
                    p.getTotalResponseTimeMs(),
                    p.isHost(),
                    p.isReady(),
                    p.isConnected()
            ));
        }
        return entries;
    }

    private String formatDurationLabel(int durationSeconds) {
        if (durationSeconds < 60) {
            return durationSeconds + "s";
        }
        if (durationSeconds % 60 == 0) {
            return (durationSeconds / 60) + "m";
        }
        return (durationSeconds / 60) + "m " + (durationSeconds % 60) + "s";
    }

    private BattleRoomEvent roomUpdateEvent(
            EventType type,
            String roomCode,
            String message,
            BattleRoomStateResponse state
    ) {
        return new BattleRoomEvent(
                type,
                roomCode,
                message,
                state,
                state.participants(),
                state.winnerUsername(),
                Instant.now()
        );
    }

    private void publishEvents(List<BattleRoomEvent> events) {
        for (BattleRoomEvent event : events) {
            messagingTemplate.convertAndSend("/topic/room/" + event.roomCode(), event);
        }
    }

    private BattleRoom findRoomOrThrow(String code) {
        return roomRepository.findByRoomCode(code)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Battle room not found: " + code
                ));
    }

    private User findUserOrThrow(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "User not found: " + username
                ));
    }

    private BattleParticipant findParticipantOrThrow(BattleRoom room, Long userId) {
        return participantRepository.findByRoomIdAndUserId(room.getId(), userId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "You are not a participant in this room"
                ));
    }

    private String normalizeCode(String rawCode) {
        return rawCode.trim().toUpperCase(Locale.ROOT);
    }

    private String generateUniqueRoomCode() {
        for (int attempt = 0; attempt < 15; attempt++) {
            StringBuilder sb = new StringBuilder(ROOM_CODE_LENGTH);
            for (int i = 0; i < ROOM_CODE_LENGTH; i++) {
                sb.append(ROOM_CODE_CHARS.charAt(random.nextInt(ROOM_CODE_CHARS.length())));
            }
            String candidate = sb.toString();
            if (!roomRepository.existsByRoomCode(candidate)) {
                return candidate;
            }
        }
        throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Unable to generate unique room code");
    }

    private record SubmissionOutcome(BattleSubmissionAck ack, boolean timerExpired) {
        static SubmissionOutcome rejected(int questionNumber, String reason, Instant timestamp) {
            return new SubmissionOutcome(
                    new BattleSubmissionAck(false, questionNumber, null, reason, timestamp),
                    false
            );
        }

        static SubmissionOutcome expired(int questionNumber, Instant timestamp) {
            return new SubmissionOutcome(
                    new BattleSubmissionAck(false, questionNumber, null, "Battle time expired", timestamp),
                    true
            );
        }
    }

    private record AdvanceOutcome(BattleRoomStateResponse response, boolean cancelTimer) {}
}

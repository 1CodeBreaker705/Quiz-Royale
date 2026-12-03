package com.quizroyale.quiz_royale.services.battle;

import com.quizroyale.quiz_royale.dto.battle.BattleAnswerRequest;
import com.quizroyale.quiz_royale.dto.battle.BattleLeaderboardEntry;
import com.quizroyale.quiz_royale.dto.battle.BattleNextRequest;
import com.quizroyale.quiz_royale.dto.battle.BattleQuestionView;
import com.quizroyale.quiz_royale.dto.battle.BattleRoomEvent;
import com.quizroyale.quiz_royale.dto.battle.BattleRoomStateResponse;
import com.quizroyale.quiz_royale.dto.battle.BattleSubmissionAck;
import com.quizroyale.quiz_royale.dto.battle.CreateRoomRequest;
import com.quizroyale.quiz_royale.entities.battle.BattleParticipant;
import com.quizroyale.quiz_royale.entities.battle.BattleQuestion;
import com.quizroyale.quiz_royale.entities.battle.BattleRoom;
import com.quizroyale.quiz_royale.entities.question.Question;
import com.quizroyale.quiz_royale.entities.question.Question.Category;
import com.quizroyale.quiz_royale.entities.question.Question.Difficulty;
import com.quizroyale.quiz_royale.entities.question.Question.OptionChoice;
import com.quizroyale.quiz_royale.entities.user.User;
import com.quizroyale.quiz_royale.repositories.battle.BattleAnswerRepository;
import com.quizroyale.quiz_royale.repositories.battle.BattleParticipantRepository;
import com.quizroyale.quiz_royale.repositories.battle.BattleQuestionRepository;
import com.quizroyale.quiz_royale.repositories.battle.BattleRoomRepository;
import com.quizroyale.quiz_royale.repositories.user.UserRepository;
import com.quizroyale.quiz_royale.services.question.QuestionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BattleServiceTest {

    @Mock
    private BattleRoomRepository roomRepository;

    @Mock
    private BattleParticipantRepository participantRepository;

    @Mock
    private BattleQuestionRepository battleQuestionRepository;

    @Mock
    private BattleAnswerRepository answerRepository;

    @Mock
    private QuestionService questionService;

    @Mock
    private UserRepository userRepository;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @Mock
    private PlatformTransactionManager transactionManager;

    private BattleService battleService;

    private User alice;
    private User bob;
    private User charlie;

    @BeforeEach
    void setUp() {
        battleService = new BattleService(
                roomRepository,
                participantRepository,
                battleQuestionRepository,
                answerRepository,
                questionService,
                userRepository,
                messagingTemplate,
                transactionManager,
                2L
        );

        alice = new User("alice", "alice@quizroyale.com", "pass", User.Role.PLAYER);
        alice.setId(1L);
        bob = new User("bob", "bob@quizroyale.com", "pass", User.Role.PLAYER);
        bob.setId(2L);
        charlie = new User("charlie", "charlie@quizroyale.com", "pass", User.Role.PLAYER);
        charlie.setId(3L);
    }

    @AfterEach
    void tearDown() {
        battleService.shutdownScheduler();
    }

    @Test
    void createRoom_createsWaitingRoomWithHostParticipant() {
        when(roomRepository.existsByRoomCode(any())).thenReturn(false);
        when(roomRepository.save(any(BattleRoom.class))).thenAnswer(inv -> {
            BattleRoom room = inv.getArgument(0);
            ReflectionTestUtils.setField(room, "id", 10L);
            return room;
        });

        CreateRoomRequest request = new CreateRoomRequest(Category.DSA, Difficulty.EASY, 25, 180, 4);
        BattleRoomStateResponse response = battleService.createRoom(alice, request);

        assertThat(response.roomCode()).hasSize(6);
        assertThat(response.status()).isEqualTo("WAITING");
        assertThat(response.hostUsername()).isEqualTo("alice");
        assertThat(response.questionCount()).isEqualTo(25);
        assertThat(response.durationSeconds()).isEqualTo(180);
        assertThat(response.maxPlayers()).isEqualTo(4);
        assertThat(response.participants()).hasSize(1);
        assertThat(response.participants().get(0).host()).isTrue();
        assertThat(response.participants().get(0).ready()).isTrue();
    }

    @Test
    void joinRoom_throwsConflictWhenRoomIsFull() {
        BattleRoom room = new BattleRoom("ABC123", alice, Category.DSA, Difficulty.EASY, 5, 20, 2);
        ReflectionTestUtils.setField(room, "id", 10L);
        room.addParticipant(new BattleParticipant(alice, true, true));
        room.addParticipant(new BattleParticipant(bob, false, false));

        when(roomRepository.findByRoomCode("ABC123")).thenReturn(Optional.of(room));
        when(participantRepository.findByRoomIdAndUserId(10L, charlie.getId())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> battleService.joinRoom(charlie, "abc123"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(rse.getReason()).isEqualTo("Room is full");
                });
    }

    @Test
    void startMatch_throwsForbiddenWhenCalledByNonHost() {
        BattleRoom room = new BattleRoom("ABC123", alice, Category.DSA, Difficulty.EASY, 2, 20, 4);
        ReflectionTestUtils.setField(room, "id", 10L);

        when(userRepository.findByUsername("bob")).thenReturn(Optional.of(bob));
        when(roomRepository.findByRoomCode("ABC123")).thenReturn(Optional.of(room));

        assertThatThrownBy(() -> battleService.startMatch("bob", "ABC123"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void startMatch_throwsBadRequestWhenFewerThanTwoPlayers() {
        BattleRoom room = new BattleRoom("ABC123", alice, Category.DSA, Difficulty.EASY, 2, 20, 4);
        ReflectionTestUtils.setField(room, "id", 10L);
        room.addParticipant(new BattleParticipant(alice, true, true));

        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(alice));
        when(roomRepository.findByRoomCode("ABC123")).thenReturn(Optional.of(room));

        assertThatThrownBy(() -> battleService.startMatch("alice", "ABC123"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rse.getReason()).contains("At least 2 players");
                });
    }

    @Test
    void startMatch_throwsBadRequestWhenAnyPlayerNotReady() {
        BattleRoom room = new BattleRoom("ABC123", alice, Category.DSA, Difficulty.EASY, 2, 20, 4);
        ReflectionTestUtils.setField(room, "id", 10L);
        room.addParticipant(new BattleParticipant(alice, true, true));
        room.addParticipant(new BattleParticipant(bob, false, false));

        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(alice));
        when(roomRepository.findByRoomCode("ABC123")).thenReturn(Optional.of(room));

        assertThatThrownBy(() -> battleService.startMatch("alice", "ABC123"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rse.getReason()).contains("All players must be ready");
                });
    }

    @Test
    void leaveRoom_promotesNextParticipantWhenHostLeavesWaitingRoom() {
        BattleRoom room = new BattleRoom("ABC123", alice, Category.DSA, Difficulty.EASY, 2, 20, 4);
        ReflectionTestUtils.setField(room, "id", 10L);
        BattleParticipant aliceP = new BattleParticipant(alice, true, true);
        BattleParticipant bobP = new BattleParticipant(bob, false, false);
        room.addParticipant(aliceP);
        room.addParticipant(bobP);

        when(roomRepository.findByRoomCode("ABC123")).thenReturn(Optional.of(room));
        when(participantRepository.findByRoomIdAndUserId(10L, alice.getId())).thenReturn(Optional.of(aliceP));
        when(roomRepository.save(room)).thenReturn(room);

        battleService.leaveRoom(alice, "ABC123");

        assertThat(room.getHost().getUsername()).isEqualTo("bob");
        assertThat(bobP.isHost()).isTrue();
        assertThat(bobP.isReady()).isTrue();
        assertThat(room.getParticipants()).hasSize(1);
    }

    @Test
    void cancelRoom_transitionsToCancelledAndBroadcastsEvent() {
        BattleRoom room = new BattleRoom("ABC123", alice, Category.DSA, Difficulty.EASY, 2, 20, 4);
        ReflectionTestUtils.setField(room, "id", 10L);
        room.addParticipant(new BattleParticipant(alice, true, true));

        when(roomRepository.findByRoomCode("ABC123")).thenReturn(Optional.of(room));
        when(roomRepository.save(room)).thenReturn(room);

        BattleRoomStateResponse state = battleService.cancelRoom(alice, "ABC123");

        assertThat(state.status()).isEqualTo("CANCELLED");

        ArgumentCaptor<BattleRoomEvent> eventCaptor = ArgumentCaptor.forClass(BattleRoomEvent.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/room/ABC123"), eventCaptor.capture());
        assertThat(eventCaptor.getValue().type()).isEqualTo(BattleRoomEvent.EventType.ROOM_CANCELLED);
    }

    @Test
    void submitAnswer_rejectsInvalidPayloadPrivately() {
        battleService.submitAnswer("alice", "ABC123", new BattleAnswerRequest(0, null));

        ArgumentCaptor<BattleSubmissionAck> invalidCaptor = ArgumentCaptor.forClass(BattleSubmissionAck.class);
        verify(messagingTemplate).convertAndSendToUser(eq("alice"), eq("/queue/battle"), invalidCaptor.capture());
        assertThat(invalidCaptor.getValue().accepted()).isFalse();
        assertThat(invalidCaptor.getValue().reason()).contains("required");
    }

    @Test
    void submitAnswer_awardsFlat100PointsAndMasksLiveLeaderboardAndAck() {
        BattleRoom room = new BattleRoom("ABC123", alice, Category.DSA, Difficulty.EASY, 2, 180, 2);
        ReflectionTestUtils.setField(room, "id", 10L);
        room.setStatus(BattleRoom.RoomStatus.IN_PROGRESS);
        Instant now = Instant.now();
        room.setStartedAt(now.minusSeconds(2));
        room.setMatchDeadline(now.plusSeconds(178));

        BattleParticipant aliceP = new BattleParticipant(alice, true, true);
        aliceP.setQuestionStartedAt(now.minusSeconds(2));
        BattleParticipant bobP = new BattleParticipant(bob, false, true);
        bobP.setQuestionStartedAt(now.minusSeconds(2));
        room.addParticipant(aliceP);
        room.addParticipant(bobP);

        Question q = new Question("Binary search?", "O(1)", "O(log n)", "O(n)", "O(n^2)",
                OptionChoice.B, "Halves search space", Category.DSA, Difficulty.EASY);
        q.setId(100L);
        BattleQuestion bq = new BattleQuestion(0, q);
        bq.setId(500L);
        room.addQuestion(bq);

        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(alice));
        when(roomRepository.findByRoomCode("ABC123")).thenReturn(Optional.of(room));
        when(participantRepository.findByRoomIdAndUserId(10L, alice.getId())).thenReturn(Optional.of(aliceP));
        when(battleQuestionRepository.findByRoomIdAndQuestionOrder(10L, 0)).thenReturn(Optional.of(bq));
        when(answerRepository.existsByBattleQuestionIdAndUserId(500L, alice.getId())).thenReturn(false);
        when(roomRepository.save(room)).thenReturn(room);

        battleService.submitAnswer("alice", "ABC123", new BattleAnswerRequest(1, OptionChoice.B));

        ArgumentCaptor<BattleSubmissionAck> ackCaptor = ArgumentCaptor.forClass(BattleSubmissionAck.class);
        verify(messagingTemplate).convertAndSendToUser(eq("alice"), eq("/queue/battle"), ackCaptor.capture());
        BattleSubmissionAck ack = ackCaptor.getValue();
        assertThat(ack.accepted()).isTrue();
        assertThat(ack.questionNumber()).isEqualTo(1);
        assertThat(ack.selectedOption()).isEqualTo("B");

        assertThat(aliceP.getScore()).isEqualTo(100);
        assertThat(aliceP.getCorrectAnswers()).isEqualTo(1);
        assertThat(aliceP.getAnsweredCount()).isEqualTo(1);
        assertThat(aliceP.isFinished()).isFalse();

        ArgumentCaptor<BattleRoomEvent> eventCaptor = ArgumentCaptor.forClass(BattleRoomEvent.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/room/ABC123"), eventCaptor.capture());
        assertThat(eventCaptor.getValue().type()).isEqualTo(BattleRoomEvent.EventType.PROGRESS_UPDATED);
        // Live leaderboard hides scores until COMPLETED
        assertThat(eventCaptor.getValue().leaderboard().get(0).score()).isEqualTo(0);
    }

    @Test
    void advanceQuestion_requiresCurrentAnswerThenAdvancesAndCompletesMatch() {
        BattleRoom room = new BattleRoom("ABC123", alice, Category.DSA, Difficulty.EASY, 2, 180, 2);
        ReflectionTestUtils.setField(room, "id", 10L);
        room.setStatus(BattleRoom.RoomStatus.IN_PROGRESS);
        Instant now = Instant.now();
        room.setStartedAt(now.minusSeconds(5));
        room.setMatchDeadline(now.plusSeconds(175));

        BattleParticipant aliceP = new BattleParticipant(alice, true, true);
        aliceP.setQuestionStartedAt(now.minusSeconds(5));
        BattleParticipant bobP = new BattleParticipant(bob, false, true);
        bobP.setFinished(true);
        bobP.setAnsweredCount(2);
        bobP.setScore(100);
        bobP.setCorrectAnswers(1);
        bobP.setTotalResponseTimeMs(4000L);
        room.addParticipant(aliceP);
        room.addParticipant(bobP);

        Question q1 = new Question("Q1?", "A1", "B1", "C1", "D1",
                OptionChoice.B, "Exp1", Category.DSA, Difficulty.EASY);
        q1.setId(100L);
        Question q2 = new Question("Q2?", "A2", "B2", "C2", "D2",
                OptionChoice.C, "Exp2", Category.DSA, Difficulty.EASY);
        q2.setId(101L);
        BattleQuestion bq1 = new BattleQuestion(0, q1);
        bq1.setId(500L);
        BattleQuestion bq2 = new BattleQuestion(1, q2);
        bq2.setId(501L);
        room.addQuestion(bq1);
        room.addQuestion(bq2);

        when(roomRepository.findByRoomCode("ABC123")).thenReturn(Optional.of(room));
        when(participantRepository.findByRoomIdAndUserId(10L, alice.getId())).thenReturn(Optional.of(aliceP));
        when(battleQuestionRepository.findByRoomIdAndQuestionOrder(10L, 0)).thenReturn(Optional.of(bq1));
        when(answerRepository.existsByBattleQuestionIdAndUserId(500L, alice.getId())).thenReturn(false);

        assertThatThrownBy(() -> battleService.advanceQuestion(alice, "ABC123"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));

        when(answerRepository.existsByBattleQuestionIdAndUserId(500L, alice.getId())).thenReturn(true);
        when(roomRepository.save(room)).thenReturn(room);

        BattleRoomStateResponse afterFirstNext = battleService.advanceQuestion(alice, "ABC123");
        assertThat(aliceP.getCurrentQuestionIndex()).isEqualTo(1);
        assertThat(afterFirstNext.status()).isEqualTo("IN_PROGRESS");
        BattleQuestionView secondQuestion = afterFirstNext.currentQuestion();
        assertThat(secondQuestion).isNotNull();
        assertThat(secondQuestion.questionNumber()).isEqualTo(2);

        aliceP.setScore(200);
        aliceP.setCorrectAnswers(2);
        aliceP.setAnsweredCount(2);
        aliceP.setTotalResponseTimeMs(3000L);
        when(battleQuestionRepository.findByRoomIdAndQuestionOrder(10L, 1)).thenReturn(Optional.of(bq2));
        when(answerRepository.existsByBattleQuestionIdAndUserId(501L, alice.getId())).thenReturn(true);
        when(answerRepository.findByBattleQuestionRoomIdAndUserId(10L, alice.getId())).thenReturn(List.of());

        BattleRoomStateResponse completedState = battleService.advanceQuestion(alice, "ABC123");
        assertThat(aliceP.isFinished()).isTrue();
        assertThat(completedState.status()).isEqualTo("COMPLETED");
        assertThat(completedState.winnerUsername()).isEqualTo("alice");
        assertThat(completedState.review()).hasSize(2);
    }

    @Test
    void advanceQuestion_withNextRequest_submitsLocksAndBroadcastsMaskedProgressInOneStep() {
        BattleRoom room = new BattleRoom("ABC123", alice, Category.DSA, Difficulty.EASY, 2, 180, 2);
        ReflectionTestUtils.setField(room, "id", 10L);
        room.setStatus(BattleRoom.RoomStatus.IN_PROGRESS);
        Instant now = Instant.now();
        room.setStartedAt(now.minusSeconds(3));
        room.setMatchDeadline(now.plusSeconds(177));

        BattleParticipant aliceP = new BattleParticipant(alice, true, true);
        aliceP.setQuestionStartedAt(now.minusSeconds(3));
        BattleParticipant bobP = new BattleParticipant(bob, false, true);
        bobP.setQuestionStartedAt(now.minusSeconds(3));
        room.addParticipant(aliceP);
        room.addParticipant(bobP);

        Question q1 = new Question("Q1?", "A1", "B1", "C1", "D1",
                OptionChoice.B, "Exp1", Category.DSA, Difficulty.EASY);
        q1.setId(100L);
        Question q2 = new Question("Q2?", "A2", "B2", "C2", "D2",
                OptionChoice.C, "Exp2", Category.DSA, Difficulty.EASY);
        q2.setId(101L);
        BattleQuestion bq1 = new BattleQuestion(0, q1);
        bq1.setId(500L);
        BattleQuestion bq2 = new BattleQuestion(1, q2);
        bq2.setId(501L);
        room.addQuestion(bq1);
        room.addQuestion(bq2);

        when(roomRepository.findByRoomCode("ABC123")).thenReturn(Optional.of(room));
        when(participantRepository.findByRoomIdAndUserId(10L, alice.getId())).thenReturn(Optional.of(aliceP));
        when(battleQuestionRepository.findByRoomIdAndQuestionOrder(10L, 0)).thenReturn(Optional.of(bq1));
        when(answerRepository.existsByBattleQuestionIdAndUserId(500L, alice.getId())).thenReturn(false);
        when(roomRepository.save(room)).thenReturn(room);

        assertThatThrownBy(() -> battleService.advanceQuestion(alice, "ABC123", new BattleNextRequest(null)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));

        BattleRoomStateResponse response = battleService.advanceQuestion(
                alice, "ABC123", new BattleNextRequest(OptionChoice.B)
        );

        assertThat(aliceP.getScore()).isEqualTo(100);
        assertThat(aliceP.getCorrectAnswers()).isEqualTo(1);
        assertThat(aliceP.getAnsweredCount()).isEqualTo(1);
        assertThat(aliceP.getCurrentQuestionIndex()).isEqualTo(1);
        assertThat(response.currentQuestion().questionNumber()).isEqualTo(2);
        assertThat(response.questions()).hasSize(2);

        ArgumentCaptor<BattleRoomEvent> eventCaptor = ArgumentCaptor.forClass(BattleRoomEvent.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/room/ABC123"), eventCaptor.capture());
        assertThat(eventCaptor.getValue().type()).isEqualTo(BattleRoomEvent.EventType.PROGRESS_UPDATED);
        assertThat(eventCaptor.getValue().leaderboard()).allSatisfy((BattleLeaderboardEntry entry) ->
                assertThat(entry.score()).isZero()
        );
    }

    @Test
    void leaveRoom_afterCompletion_deletesRoomOnlyWhenNoConnectedPlayerRemains() {
        BattleRoom room = new BattleRoom("ABC123", alice, Category.DSA, Difficulty.EASY, 2, 20, 4);
        ReflectionTestUtils.setField(room, "id", 10L);
        room.setStatus(BattleRoom.RoomStatus.COMPLETED);
        BattleParticipant aliceP = new BattleParticipant(alice, true, true);
        BattleParticipant bobP = new BattleParticipant(bob, false, true);
        room.addParticipant(aliceP);
        room.addParticipant(bobP);

        when(roomRepository.findByRoomCode("ABC123")).thenReturn(Optional.of(room));
        when(participantRepository.findByRoomIdAndUserId(10L, alice.getId())).thenReturn(Optional.of(aliceP));
        when(participantRepository.findByRoomIdAndUserId(10L, bob.getId())).thenReturn(Optional.of(bobP));

        // First player leaves -> second still connected, room preserved
        battleService.leaveRoom(alice, "ABC123");
        assertThat(aliceP.isConnected()).isFalse();
        verify(roomRepository).save(room);

        // Last connected player leaves -> answers cleared then room deleted
        battleService.leaveRoom(bob, "ABC123");
        assertThat(bobP.isConnected()).isFalse();
        verify(answerRepository).deleteByRoomIds(List.of(10L));
        verify(roomRepository).deleteAll(List.of(room));
    }

    @Test
    void cleanupStaleRooms_clearsAnswersAndDeletesExpiredRooms() {
        BattleRoom stale = new BattleRoom("OLD123", alice, Category.DSA, Difficulty.EASY, 2, 20, 2);
        ReflectionTestUtils.setField(stale, "id", 55L);
        stale.setStatus(BattleRoom.RoomStatus.COMPLETED);
        stale.addParticipant(new BattleParticipant(alice, true, true));

        when(roomRepository.findStaleRooms(any(), any(), any(), any(), any())).thenReturn(List.of(stale));
        when(roomRepository.findByRoomCode("OLD123")).thenReturn(Optional.of(stale));

        int deletedCount = battleService.cleanupStaleRooms(Instant.now().plusSeconds(7200));

        assertThat(deletedCount).isEqualTo(1);
        verify(answerRepository).deleteByRoomIds(List.of(55L));
        verify(roomRepository).deleteAll(List.of(stale));
    }
}

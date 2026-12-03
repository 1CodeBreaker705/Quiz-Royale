package com.quizroyale.quiz_royale;

import com.quizroyale.quiz_royale.dto.battle.BattleAnswerRequest;
import com.quizroyale.quiz_royale.dto.battle.BattleNextRequest;
import com.quizroyale.quiz_royale.dto.battle.BattleQuestionView;
import com.quizroyale.quiz_royale.dto.battle.BattleRoomEvent;
import com.quizroyale.quiz_royale.dto.battle.BattleRoomEvent.EventType;
import com.quizroyale.quiz_royale.dto.battle.BattleRoomStateResponse;
import com.quizroyale.quiz_royale.dto.battle.BattleSubmissionAck;
import com.quizroyale.quiz_royale.dto.battle.CreateRoomRequest;
import com.quizroyale.quiz_royale.dto.battle.ReadyToggleRequest;
import com.quizroyale.quiz_royale.dto.battle.StartBattleRequest;
import com.quizroyale.quiz_royale.entities.question.Question;
import com.quizroyale.quiz_royale.entities.question.Question.Category;
import com.quizroyale.quiz_royale.entities.question.Question.Difficulty;
import com.quizroyale.quiz_royale.entities.question.Question.OptionChoice;
import com.quizroyale.quiz_royale.entities.user.User;
import com.quizroyale.quiz_royale.repositories.battle.BattleAnswerRepository;
import com.quizroyale.quiz_royale.repositories.battle.BattleRoomRepository;
import com.quizroyale.quiz_royale.repositories.practice.PracticeSessionRepository;
import com.quizroyale.quiz_royale.repositories.practice.UserCategoryStatsRepository;
import com.quizroyale.quiz_royale.repositories.question.QuestionRepository;
import com.quizroyale.quiz_royale.repositories.user.UserRepository;
import com.quizroyale.quiz_royale.services.user.JwtService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.messaging.converter.JacksonJsonMessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import tools.jackson.databind.ObjectMapper;

import java.lang.reflect.Type;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "battle.disconnect-grace-seconds=1"
})
class BattleIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private BattleAnswerRepository answerRepository;

    @Autowired
    private BattleRoomRepository roomRepository;

    @Autowired
    private PracticeSessionRepository practiceSessionRepository;

    @Autowired
    private UserCategoryStatsRepository userCategoryStatsRepository;

    @Autowired
    private QuestionRepository questionRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    private WebSocketStompClient stompClient;
    private String wsUrl;
    private String aliceToken;
    private String bobToken;
    private Map<String, OptionChoice> answersByQuestionText;

    @BeforeEach
    void setUp() {
        cleanDatabase();

        User alice = userRepository.save(new User(
                "battle_alice", "battle_alice@quizroyale.com", passwordEncoder.encode("pass123"), User.Role.PLAYER
        ));
        User bob = userRepository.save(new User(
                "battle_bob", "battle_bob@quizroyale.com", passwordEncoder.encode("pass123"), User.Role.PLAYER
        ));

        aliceToken = jwtService.generateToken(alice);
        bobToken = jwtService.generateToken(bob);

        Question q1 = questionRepository.save(new Question(
                "What is the time complexity of binary search?",
                "O(1)", "O(log n)", "O(n)", "O(n log n)",
                OptionChoice.B,
                "Binary search halves the remaining elements each step.",
                Category.DSA, Difficulty.EASY
        ));
        Question q2 = questionRepository.save(new Question(
                "Which data structure follows LIFO order?",
                "Queue", "Heap", "Stack", "Graph",
                OptionChoice.C,
                "A stack removes the most recently pushed element first.",
                Category.DSA, Difficulty.EASY
        ));

        answersByQuestionText = Map.of(
                q1.getQuestionText(), OptionChoice.B,
                q2.getQuestionText(), OptionChoice.C
        );

        stompClient = new WebSocketStompClient(new StandardWebSocketClient());
        stompClient.setMessageConverter(new JacksonJsonMessageConverter());
        wsUrl = "ws://localhost:" + port + "/ws";
    }

    @AfterEach
    void tearDown() {
        if (stompClient != null) {
            stompClient.stop();
        }
        cleanDatabase();
    }

    private void cleanDatabase() {
        answerRepository.deleteAll();
        roomRepository.deleteAll();
        practiceSessionRepository.deleteAll();
        userCategoryStatsRepository.deleteAll();
        questionRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void fullBattleLifecycle_selfPacedNextAndMaskedUntilCompleted_completesAndUnlocksReview() throws Exception {
        CreateRoomRequest createRequest = new CreateRoomRequest(Category.DSA, Difficulty.EASY, 2, 30, 4);
        MvcResult createResult = mockMvc.perform(post("/api/battle/rooms")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createRequest)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("WAITING"))
                .andExpect(jsonPath("$.hostUsername").value("battle_alice"))
                .andExpect(jsonPath("$.durationSeconds").value(30))
                .andReturn();

        BattleRoomStateResponse created = objectMapper.readValue(
                createResult.getResponse().getContentAsString(), BattleRoomStateResponse.class
        );
        String roomCode = created.roomCode();

        // Bob can discover waiting rooms via GET /api/battle/rooms
        mockMvc.perform(get("/api/battle/rooms")
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].roomCode").value(roomCode));

        // Bob joins via REST
        mockMvc.perform(post("/api/battle/rooms/" + roomCode + "/join")
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.participants.length()").value(2));

        // Connect STOMP sessions and subscribe
        StompSession aliceStomp = connectWithToken(aliceToken);
        StompSession bobStomp = connectWithToken(bobToken);

        BlockingQueue<BattleRoomEvent> aliceEvents = new LinkedBlockingQueue<>();
        BlockingQueue<BattleRoomEvent> bobEvents = new LinkedBlockingQueue<>();
        BlockingQueue<BattleSubmissionAck> aliceAcks = new LinkedBlockingQueue<>();
        BlockingQueue<BattleSubmissionAck> bobAcks = new LinkedBlockingQueue<>();

        aliceStomp.subscribe("/topic/room/" + roomCode, eventHandler(aliceEvents));
        bobStomp.subscribe("/topic/room/" + roomCode, eventHandler(bobEvents));
        aliceStomp.subscribe("/user/queue/battle", ackHandler(aliceAcks));
        bobStomp.subscribe("/user/queue/battle", ackHandler(bobAcks));

        Thread.sleep(200);

        // Bob marks ready via STOMP
        bobStomp.send("/app/room/" + roomCode + "/ready", new ReadyToggleRequest(true));
        BattleRoomEvent readyEvent = awaitEvent(aliceEvents, EventType.READY_CHANGED, 5);
        assertThat(readyEvent.message()).contains("battle_bob is ready");

        // Non-host Bob cannot start match
        mockMvc.perform(post("/api/battle/rooms/" + roomCode + "/start")
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isForbidden());

        // Host Alice starts match over STOMP -> broadcasts MATCH_STARTED with continuous battle timer
        aliceStomp.send("/app/room/" + roomCode + "/start", new byte[0]);
        BattleRoomEvent startedEvent = awaitEvent(aliceEvents, EventType.MATCH_STARTED, 5);
        awaitEvent(bobEvents, EventType.MATCH_STARTED, 5);
        assertThat(startedEvent.room().matchDeadline()).isNotNull();

        // Alice fetches her personalized state for Q1
        BattleRoomStateResponse aliceState1 = fetchRoomState(roomCode, aliceToken);
        BattleQuestionView q1View = aliceState1.currentQuestion();
        assertThat(q1View).isNotNull();
        assertThat(q1View.questionNumber()).isEqualTo(1);
        assertThat(q1View.totalQuestions()).isEqualTo(2);
        assertThat(aliceState1.review()).isEmpty();

        // Cannot click Next before answering Q1
        mockMvc.perform(post("/api/battle/rooms/" + roomCode + "/next")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isBadRequest());

        OptionChoice q1Correct = answersByQuestionText.get(q1View.questionText());
        OptionChoice q1Wrong = (q1Correct == OptionChoice.A) ? OptionChoice.D : OptionChoice.A;

        // Alice answers Q1 right over STOMP; ack confirms choice without revealing correctness
        aliceStomp.send("/app/room/" + roomCode + "/answer", new BattleAnswerRequest(1, q1Correct));
        BattleSubmissionAck aliceQ1Ack = aliceAcks.poll(5, TimeUnit.SECONDS);
        assertThat(aliceQ1Ack).isNotNull();
        assertThat(aliceQ1Ack.accepted()).isTrue();
        assertThat(aliceQ1Ack.selectedOption()).isEqualTo(q1Correct.name());

        // Duplicate answer for Q1 is rejected
        aliceStomp.send("/app/room/" + roomCode + "/answer", new BattleAnswerRequest(1, q1Wrong));
        BattleSubmissionAck aliceDupAck = aliceAcks.poll(5, TimeUnit.SECONDS);
        assertThat(aliceDupAck).isNotNull();
        assertThat(aliceDupAck.accepted()).isFalse();
        assertThat(aliceDupAck.reason()).contains("Duplicate");

        // Broadcast progress update masks scores while IN_PROGRESS
        BattleRoomEvent progressEvent = awaitEvent(bobEvents, EventType.PROGRESS_UPDATED, 5);
        assertThat(progressEvent.leaderboard()).allSatisfy(entry -> assertThat(entry.score()).isEqualTo(0));

        // Alice manually clicks Next -> Alice moves to Q2 while Bob remains on Q1
        mockMvc.perform(post("/api/battle/rooms/" + roomCode + "/next")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.currentQuestion.questionNumber").value(2));

        BattleRoomStateResponse bobStillOnQ1 = fetchRoomState(roomCode, bobToken);
        assertThat(bobStillOnQ1.currentQuestion().questionNumber()).isEqualTo(1);

        // Alice answers Q2 right and clicks Next (finishes all questions early; room waits for Bob)
        BattleRoomStateResponse aliceState2 = fetchRoomState(roomCode, aliceToken);
        OptionChoice q2Correct = answersByQuestionText.get(aliceState2.currentQuestion().questionText());
        aliceStomp.send("/app/room/" + roomCode + "/answer", new BattleAnswerRequest(2, q2Correct));
        assertThat(aliceAcks.poll(5, TimeUnit.SECONDS).accepted()).isTrue();

        mockMvc.perform(post("/api/battle/rooms/" + roomCode + "/next")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.viewerFinished").value(true));

        // Bob answers Q1 wrong, clicks Next -> Q2, answers Q2 right, clicks Next -> completes match!
        OptionChoice bobQ1Correct = answersByQuestionText.get(bobStillOnQ1.currentQuestion().questionText());
        OptionChoice bobQ1Wrong = (bobQ1Correct == OptionChoice.A) ? OptionChoice.D : OptionChoice.A;
        bobStomp.send("/app/room/" + roomCode + "/answer", new BattleAnswerRequest(1, bobQ1Wrong));
        assertThat(bobAcks.poll(5, TimeUnit.SECONDS).accepted()).isTrue();

        BattleRoomStateResponse bobState2 = objectMapper.readValue(
                mockMvc.perform(post("/api/battle/rooms/" + roomCode + "/next")
                                .header("Authorization", "Bearer " + bobToken))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString(),
                BattleRoomStateResponse.class
        );
        OptionChoice bobQ2Correct = answersByQuestionText.get(bobState2.currentQuestion().questionText());
        bobStomp.send("/app/room/" + roomCode + "/answer", new BattleAnswerRequest(2, bobQ2Correct));
        assertThat(bobAcks.poll(5, TimeUnit.SECONDS).accepted()).isTrue();

        mockMvc.perform(post("/api/battle/rooms/" + roomCode + "/next")
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        BattleRoomEvent completed = awaitEvent(aliceEvents, EventType.MATCH_COMPLETED, 5);
        assertThat(completed.winnerUsername()).isEqualTo("battle_alice");
        assertThat(completed.leaderboard()).hasSize(2);
        assertThat(completed.leaderboard().get(0).username()).isEqualTo("battle_alice");
        assertThat(completed.leaderboard().get(0).rank()).isEqualTo(1);
        assertThat(completed.leaderboard().get(0).score()).isEqualTo(200);
        assertThat(completed.leaderboard().get(0).correctAnswers()).isEqualTo(2);
        assertThat(completed.leaderboard().get(1).username()).isEqualTo("battle_bob");
        assertThat(completed.leaderboard().get(1).rank()).isEqualTo(2);
        assertThat(completed.leaderboard().get(1).score()).isEqualTo(100);
        assertThat(completed.leaderboard().get(1).correctAnswers()).isEqualTo(1);

        // Full review with correct answers & explanations unlocks once COMPLETED
        mockMvc.perform(get("/api/battle/rooms/" + roomCode)
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.review.length()").value(2))
                .andExpect(jsonPath("$.review[0].correct").value(true))
                .andExpect(jsonPath("$.review[0].explanation").isNotEmpty());

        aliceStomp.disconnect();
        bobStomp.disconnect();
    }

    @Test
    void oneClickNextWithSelectedOption_locksAnswerOnNextWithoutAutoLockingOnSelect() throws Exception {
        CreateRoomRequest createRequest = new CreateRoomRequest(Category.DSA, Difficulty.EASY, 2, 30, 2);
        MvcResult createResult = mockMvc.perform(post("/api/battle/rooms")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createRequest)))
                .andExpect(status().isCreated())
                .andReturn();
        String roomCode = objectMapper.readTree(createResult.getResponse().getContentAsString()).get("roomCode").asText();

        mockMvc.perform(post("/api/battle/rooms/" + roomCode + "/join")
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isOk());

        StompSession aliceStomp = connectWithToken(aliceToken);
        StompSession bobStomp = connectWithToken(bobToken);
        BlockingQueue<BattleRoomEvent> bobEvents = new LinkedBlockingQueue<>();
        bobStomp.subscribe("/topic/room/" + roomCode, eventHandler(bobEvents));
        Thread.sleep(200);

        bobStomp.send("/app/room/" + roomCode + "/ready", new ReadyToggleRequest(true));
        awaitEvent(bobEvents, EventType.READY_CHANGED, 5);
        aliceStomp.send("/app/room/" + roomCode + "/start", new byte[0]);
        awaitEvent(bobEvents, EventType.MATCH_STARTED, 5);

        // Active room returns spoiler-free questions[] (without correctOption/explanation) for instant Next transitions
        MvcResult aliceRaw = mockMvc.perform(get("/api/battle/rooms/" + roomCode)
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.questions.length()").value(2))
                .andExpect(jsonPath("$.questions[0].alreadyAnswered").value(false))
                .andExpect(jsonPath("$.questions[1].alreadyAnswered").value(false))
                .andExpect(jsonPath("$.questions[0].correctOption").doesNotExist())
                .andExpect(jsonPath("$.questions[1].explanation").doesNotExist())
                .andReturn();
        BattleRoomStateResponse aliceState1 = objectMapper.readValue(
                aliceRaw.getResponse().getContentAsString(), BattleRoomStateResponse.class
        );

        // Missing selectedOption in /next body fails 400
        mockMvc.perform(post("/api/battle/rooms/" + roomCode + "/next")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        OptionChoice aQ1 = answersByQuestionText.get(aliceState1.questions().get(0).questionText());
        OptionChoice aQ2 = answersByQuestionText.get(aliceState1.questions().get(1).questionText());

        // Single POST /next registers & locks Q1, moves Alice to Q2, broadcasts masked progress
        mockMvc.perform(post("/api/battle/rooms/" + roomCode + "/next")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BattleNextRequest(aQ1))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.currentQuestion.questionNumber").value(2));

        BattleRoomEvent progress = awaitEvent(bobEvents, EventType.PROGRESS_UPDATED, 5);
        assertThat(progress.leaderboard()).allSatisfy(entry -> assertThat(entry.score()).isZero());

        // Alice finishes Q2 via 1-click /next
        mockMvc.perform(post("/api/battle/rooms/" + roomCode + "/next")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BattleNextRequest(aQ2))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.viewerFinished").value(true));

        // Bob finishes Q1 (wrong) and Q2 (wrong) via 1-click /next -> match completes cleanly
        BattleRoomStateResponse bobState1 = fetchRoomState(roomCode, bobToken);
        OptionChoice bQ1Correct = answersByQuestionText.get(bobState1.questions().get(0).questionText());
        OptionChoice bQ2Correct = answersByQuestionText.get(bobState1.questions().get(1).questionText());
        OptionChoice bQ1Wrong = (bQ1Correct == OptionChoice.A) ? OptionChoice.D : OptionChoice.A;
        OptionChoice bQ2Wrong = (bQ2Correct == OptionChoice.A) ? OptionChoice.D : OptionChoice.A;

        mockMvc.perform(post("/api/battle/rooms/" + roomCode + "/next")
                        .header("Authorization", "Bearer " + bobToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BattleNextRequest(bQ1Wrong))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentQuestion.questionNumber").value(2));

        mockMvc.perform(post("/api/battle/rooms/" + roomCode + "/next")
                        .header("Authorization", "Bearer " + bobToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BattleNextRequest(bQ2Wrong))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.winnerUsername").value("battle_alice"))
                .andExpect(jsonPath("$.review.length()").value(2));

        aliceStomp.disconnect();
        bobStomp.disconnect();
    }

    @Test
    void matchTimerExpiry_finalizesScoresForUnfinishedPlayersWhenDeadlinePasses() throws Exception {
        CreateRoomRequest createRequest = new CreateRoomRequest(Category.DSA, Difficulty.EASY, 2, 5, 2);
        MvcResult createResult = mockMvc.perform(post("/api/battle/rooms")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createRequest)))
                .andExpect(status().isCreated())
                .andReturn();

        String roomCode = objectMapper.readTree(createResult.getResponse().getContentAsString())
                .get("roomCode").asText();

        mockMvc.perform(post("/api/battle/rooms/" + roomCode + "/join")
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isOk());

        StompSession aliceStomp = connectWithToken(aliceToken);
        StompSession bobStomp = connectWithToken(bobToken);

        BlockingQueue<BattleRoomEvent> aliceEvents = new LinkedBlockingQueue<>();
        BlockingQueue<BattleRoomEvent> bobEvents = new LinkedBlockingQueue<>();
        BlockingQueue<BattleSubmissionAck> aliceAcks = new LinkedBlockingQueue<>();

        aliceStomp.subscribe("/topic/room/" + roomCode, eventHandler(aliceEvents));
        bobStomp.subscribe("/topic/room/" + roomCode, eventHandler(bobEvents));
        aliceStomp.subscribe("/user/queue/battle", ackHandler(aliceAcks));

        Thread.sleep(200);

        bobStomp.send("/app/room/" + roomCode + "/ready", new ReadyToggleRequest(true));
        awaitEvent(aliceEvents, EventType.READY_CHANGED, 5);

        aliceStomp.send("/app/room/" + roomCode + "/start", new byte[0]);
        awaitEvent(aliceEvents, EventType.MATCH_STARTED, 5);

        // Alice quickly answers Q1 right and advances; Bob stays stuck on Q1 without answering
        BattleRoomStateResponse aliceState1 = fetchRoomState(roomCode, aliceToken);
        OptionChoice q1Correct = answersByQuestionText.get(aliceState1.currentQuestion().questionText());
        aliceStomp.send("/app/room/" + roomCode + "/answer", new BattleAnswerRequest(1, q1Correct));
        assertThat(aliceAcks.poll(5, TimeUnit.SECONDS).accepted()).isTrue();

        mockMvc.perform(post("/api/battle/rooms/" + roomCode + "/next")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk());

        // Continuous 5-second battle timer expires and finalizes scores for everyone
        BattleRoomEvent completed = awaitEvent(bobEvents, EventType.MATCH_COMPLETED, 8);
        assertThat(completed.winnerUsername()).isEqualTo("battle_alice");
        assertThat(completed.leaderboard().get(0).username()).isEqualTo("battle_alice");
        assertThat(completed.leaderboard().get(0).score()).isEqualTo(100);
        assertThat(completed.leaderboard().get(1).username()).isEqualTo("battle_bob");
        assertThat(completed.leaderboard().get(1).score()).isEqualTo(0);
        assertThat(completed.leaderboard().get(1).finished()).isFalse();

        aliceStomp.disconnect();
        bobStomp.disconnect();
    }

    @Test
    void disconnectAndReconnect_restoresMatchStateAndCancelsWhenAllGraceExpires() throws Exception {
        CreateRoomRequest createRequest = new CreateRoomRequest(Category.DSA, Difficulty.EASY, 1, 30, 4);
        MvcResult createResult = mockMvc.perform(post("/api/battle/rooms")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createRequest)))
                .andExpect(status().isCreated())
                .andReturn();

        String roomCode = objectMapper.readTree(createResult.getResponse().getContentAsString())
                .get("roomCode").asText();

        mockMvc.perform(post("/api/battle/rooms/" + roomCode + "/join")
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isOk());

        StompSession aliceStomp = connectWithToken(aliceToken);
        StompSession bobStomp = connectWithToken(bobToken);

        BlockingQueue<BattleRoomEvent> bobEvents = new LinkedBlockingQueue<>();
        BlockingQueue<BattleSubmissionAck> aliceAcks = new LinkedBlockingQueue<>();

        bobStomp.subscribe("/topic/room/" + roomCode, eventHandler(bobEvents));
        aliceStomp.subscribe("/user/queue/battle", ackHandler(aliceAcks));

        Thread.sleep(200);

        bobStomp.send("/app/room/" + roomCode + "/ready", new ReadyToggleRequest(true));
        awaitEvent(bobEvents, EventType.READY_CHANGED, 5);

        aliceStomp.send("/app/room/" + roomCode + "/start", new byte[0]);
        awaitEvent(bobEvents, EventType.MATCH_STARTED, 5);
        BattleRoomStateResponse aliceState1 = fetchRoomState(roomCode, aliceToken);
        OptionChoice q1Correct = answersByQuestionText.get(aliceState1.currentQuestion().questionText());

        // Alice answers Q1 then disconnects STOMP abruptly
        aliceStomp.send("/app/room/" + roomCode + "/answer", new BattleAnswerRequest(1, q1Correct));
        BattleSubmissionAck ack = aliceAcks.poll(5, TimeUnit.SECONDS);
        assertThat(ack).isNotNull();
        assertThat(ack.accepted()).isTrue();

        aliceStomp.disconnect();
        BattleRoomEvent disconnectedEvent = awaitEvent(bobEvents, EventType.PLAYER_DISCONNECTED, 5);
        assertThat(disconnectedEvent.message()).contains("battle_alice disconnected");

        // Reconnect quickly before 1s grace period expires
        Thread.sleep(150);
        mockMvc.perform(post("/api/battle/rooms/" + roomCode + "/join")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.currentQuestion.alreadyAnswered").value(true))
                .andExpect(jsonPath("$.currentQuestion.selectedOption").value(q1Correct.name()));

        StompSession aliceReconnected = connectWithToken(aliceToken);
        awaitEvent(bobEvents, EventType.PLAYER_RECONNECTED, 5);

        // Both players now disconnect -> 1s grace period expires -> match cancels cleanly
        aliceReconnected.disconnect();
        bobStomp.disconnect();

        Thread.sleep(1500);

        mockMvc.perform(get("/api/battle/rooms/" + roomCode)
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void consecutiveBattles_respectExcludeIdsAndCleanupOnLeaveAfterEnd() throws Exception {
        questionRepository.save(new Question(
                "Which algorithm builds a Minimum Spanning Tree greedily edge by edge?",
                "Kruskal", "Dijkstra", "BFS", "KMP",
                OptionChoice.A, "Kruskal picks minimum weight edges without forming cycles.",
                Category.DSA, Difficulty.EASY
        ));
        questionRepository.save(new Question(
                "What traversal uses a FIFO queue on a graph?",
                "DFS", "BFS", "Inorder", "Postorder",
                OptionChoice.B, "Breadth-first search visits level by level using a queue.",
                Category.DSA, Difficulty.EASY
        ));

        BattleRoomStateResponse room1 = startQuickTwoPlayerRoom(null);
        Set<Long> match1Ids = room1.questions().stream()
                .map(BattleQuestionView::questionId)
                .collect(Collectors.toSet());
        assertThat(match1Ids).hasSize(2).doesNotContainNull();

        // Cancel room 1 -> leave by both participants deletes finished/cancelled room cleanly
        mockMvc.perform(post("/api/battle/rooms/" + room1.roomCode() + "/cancel")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk());

        // Bob leaves first -> Alice is still connected so room remains readable until Alice also leaves
        mockMvc.perform(post("/api/battle/rooms/" + room1.roomCode() + "/leave")
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isNoContent());
        assertThat(roomRepository.findByRoomCode(room1.roomCode())).isPresent();

        mockMvc.perform(post("/api/battle/rooms/" + room1.roomCode() + "/leave")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isNoContent());
        assertThat(roomRepository.findByRoomCode(room1.roomCode())).isEmpty();

        // Start match 2 passing match1's seen question IDs: selects only unseen questions!
        BattleRoomStateResponse room2 = startQuickTwoPlayerRoom(match1Ids);
        Set<Long> match2Ids = room2.questions().stream()
                .map(BattleQuestionView::questionId)
                .collect(Collectors.toSet());
        assertThat(match2Ids).hasSize(2).doesNotContainAnyElementsOf(match1Ids);
    }

    private BattleRoomStateResponse startQuickTwoPlayerRoom(Set<Long> excludeIds) throws Exception {
        CreateRoomRequest createRequest = new CreateRoomRequest(Category.DSA, Difficulty.EASY, 2, 180, 2);
        MvcResult createResult = mockMvc.perform(post("/api/battle/rooms")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createRequest)))
                .andExpect(status().isCreated())
                .andReturn();
        String roomCode = objectMapper.readTree(createResult.getResponse().getContentAsString()).get("roomCode").asText();

        mockMvc.perform(post("/api/battle/rooms/" + roomCode + "/join")
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/battle/rooms/" + roomCode + "/ready")
                        .header("Authorization", "Bearer " + bobToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReadyToggleRequest(true))))
                .andExpect(status().isOk());
        var startBuilder = post("/api/battle/rooms/" + roomCode + "/start")
                .header("Authorization", "Bearer " + aliceToken);
        if (excludeIds != null && !excludeIds.isEmpty()) {
            startBuilder.contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(new StartBattleRequest(excludeIds)));
        }
        MvcResult startedRaw = mockMvc.perform(startBuilder)
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readValue(startedRaw.getResponse().getContentAsString(), BattleRoomStateResponse.class);
    }

    private BattleRoomStateResponse fetchRoomState(String roomCode, String token) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/battle/rooms/" + roomCode)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), BattleRoomStateResponse.class);
    }

    private StompSession connectWithToken(String token) throws Exception {
        StompHeaders headers = new StompHeaders();
        headers.add("Authorization", "Bearer " + token);
        return stompClient
                .connectAsync(wsUrl, new WebSocketHttpHeaders(), headers, new StompSessionHandlerAdapter() {})
                .get(5, TimeUnit.SECONDS);
    }

    private StompFrameHandler eventHandler(BlockingQueue<BattleRoomEvent> queue) {
        return new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return BattleRoomEvent.class;
            }

            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                queue.offer((BattleRoomEvent) payload);
            }
        };
    }

    private StompFrameHandler ackHandler(BlockingQueue<BattleSubmissionAck> queue) {
        return new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return BattleSubmissionAck.class;
            }

            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                queue.offer((BattleSubmissionAck) payload);
            }
        };
    }

    private BattleRoomEvent awaitEvent(BlockingQueue<BattleRoomEvent> queue, EventType expectedType, int timeoutSec)
            throws InterruptedException {
        long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSec);
        while (System.nanoTime() < deadlineNanos) {
            long remainingMs = TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime());
            BattleRoomEvent event = queue.poll(Math.max(1L, remainingMs), TimeUnit.MILLISECONDS);
            if (event != null && event.type() == expectedType) {
                return event;
            }
        }
        throw new AssertionError("Timed out waiting for BattleRoomEvent of type " + expectedType);
    }
}

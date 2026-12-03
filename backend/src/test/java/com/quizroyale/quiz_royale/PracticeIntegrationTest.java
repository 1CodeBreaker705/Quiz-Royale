package com.quizroyale.quiz_royale;

import com.quizroyale.quiz_royale.dto.practice.PracticeAnswerRequest;
import com.quizroyale.quiz_royale.dto.practice.PracticeQuestionView;
import com.quizroyale.quiz_royale.dto.practice.PracticeSessionResponse;
import com.quizroyale.quiz_royale.dto.practice.StartPracticeRequest;
import com.quizroyale.quiz_royale.entities.practice.PracticeSession;
import com.quizroyale.quiz_royale.entities.practice.PracticeSession.PracticeMode;
import com.quizroyale.quiz_royale.entities.question.Question;
import com.quizroyale.quiz_royale.entities.question.Question.Category;
import com.quizroyale.quiz_royale.entities.question.Question.Difficulty;
import com.quizroyale.quiz_royale.entities.question.Question.OptionChoice;
import com.quizroyale.quiz_royale.entities.user.User;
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
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class PracticeIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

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

    private String playerToken;
    private String otherPlayerToken;
    private String adminToken;
    private Question savedDsa1;
    private Question savedDsa2;

    @BeforeEach
    void setUp() {
        cleanDatabase();

        User player = userRepository.save(new User(
                "practice_alice", "practice_alice@quizroyale.com", passwordEncoder.encode("pass123"), User.Role.PLAYER
        ));
        User otherPlayer = userRepository.save(new User(
                "practice_bob", "practice_bob@quizroyale.com", passwordEncoder.encode("pass123"), User.Role.PLAYER
        ));
        User admin = userRepository.save(new User(
                "practice_admin", "practice_admin@quizroyale.com", passwordEncoder.encode("admin123"), User.Role.ADMIN
        ));

        playerToken = jwtService.generateToken(player);
        otherPlayerToken = jwtService.generateToken(otherPlayer);
        adminToken = jwtService.generateToken(admin);

        savedDsa1 = questionRepository.save(new Question(
                "What is the complexity of stack push?",
                "O(1)", "O(log n)", "O(n)", "O(n^2)",
                OptionChoice.A, "Pushing onto stack top takes constant time.", Category.DSA, Difficulty.EASY
        ));
        savedDsa2 = questionRepository.save(new Question(
                "What is the complexity of queue enqueue in a linked list?",
                "O(1)", "O(log n)", "O(n)", "O(n log n)",
                OptionChoice.A, "Appending at tail pointer takes constant time.", Category.DSA, Difficulty.EASY
        ));
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    private void cleanDatabase() {
        practiceSessionRepository.deleteAll();
        userCategoryStatsRepository.deleteAll();
        questionRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void untimedPracticeFlow_hidesAnswersUntilCompletedAndSurvivesAdminHardDelete() throws Exception {
        StartPracticeRequest startRequest = new StartPracticeRequest(
                Category.DSA, Difficulty.EASY, 2, PracticeMode.UNTIMED, null
        );

        MvcResult startResult = mockMvc.perform(post("/api/practice/start")
                        .header("Authorization", "Bearer " + playerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(startRequest)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mode").value("UNTIMED"))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.totalQuestions").value(2))
                .andExpect(jsonPath("$.score").value(0))
                .andExpect(jsonPath("$.review.length()").value(0))
                .andExpect(jsonPath("$.questions.length()").value(2))
                .andExpect(jsonPath("$.questions[1].correctOption").doesNotExist())
                .andExpect(jsonPath("$.questions[1].explanation").doesNotExist())
                .andExpect(jsonPath("$.currentQuestion.questionNumber").value(1))
                .andExpect(jsonPath("$.currentQuestion.correctOption").doesNotExist())
                .andExpect(jsonPath("$.currentQuestion.explanation").doesNotExist())
                .andReturn();

        long sessionId = objectMapper.readTree(startResult.getResponse().getContentAsString()).get("sessionId").asLong();

        // 1-click Next submits Q1 (right) and advances to Q2 while keeping scores & explanations hidden
        mockMvc.perform(post("/api/practice/" + sessionId + "/next")
                        .header("Authorization", "Bearer " + playerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new PracticeAnswerRequest(OptionChoice.A))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.currentQuestionIndex").value(1))
                .andExpect(jsonPath("$.answeredCount").value(1))
                .andExpect(jsonPath("$.score").value(0))
                .andExpect(jsonPath("$.review.length()").value(0))
                .andExpect(jsonPath("$.currentQuestion.questionNumber").value(2));

        // Direct /answer endpoint also stays spoiler-free and rejects duplicate picks
        mockMvc.perform(post("/api/practice/" + sessionId + "/answer")
                        .header("Authorization", "Bearer " + playerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new PracticeAnswerRequest(OptionChoice.C))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(true))
                .andExpect(jsonPath("$.selectedOption").value("C"))
                .andExpect(jsonPath("$.hasNextQuestion").value(false));

        mockMvc.perform(post("/api/practice/" + sessionId + "/answer")
                        .header("Authorization", "Bearer " + playerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new PracticeAnswerRequest(OptionChoice.B))))
                .andExpect(status().isConflict());

        // Finishing last question unlocks score, right/wrong flags, and explanations
        mockMvc.perform(post("/api/practice/" + sessionId + "/next")
                        .header("Authorization", "Bearer " + playerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.score").value(1))
                .andExpect(jsonPath("$.accuracyPercentage").value(50.0))
                .andExpect(jsonPath("$.review.length()").value(2))
                .andExpect(jsonPath("$.review[0].correct").value(true))
                .andExpect(jsonPath("$.review[0].correctOption").value("A"))
                .andExpect(jsonPath("$.review[0].explanation").isNotEmpty())
                .andExpect(jsonPath("$.review[1].correct").value(false))
                .andExpect(jsonPath("$.review[1].correctOption").value("A"))
                .andExpect(jsonPath("$.review[1].explanation").isNotEmpty());

        mockMvc.perform(get("/api/practice/stats")
                        .header("Authorization", "Bearer " + playerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].category").value("DSA"))
                .andExpect(jsonPath("$[0].answeredCount").value(2))
                .andExpect(jsonPath("$[0].correctCount").value(1))
                .andExpect(jsonPath("$[0].accuracyPercentage").value(50.0));

        mockMvc.perform(delete("/api/admin/questions/" + savedDsa1.getId())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(delete("/api/admin/questions/" + savedDsa2.getId())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/practice/" + sessionId)
                        .header("Authorization", "Bearer " + playerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.review.length()").value(2));
    }

    @Test
    void timedPractice_finalizesWhenSessionDeadlineExpiresAndBlocksOtherUsers() throws Exception {
        StartPracticeRequest startRequest = new StartPracticeRequest(
                Category.DSA, null, 2, PracticeMode.TIMED, 30
        );

        MvcResult startResult = mockMvc.perform(post("/api/practice/start")
                        .header("Authorization", "Bearer " + playerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(startRequest)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mode").value("TIMED"))
                .andExpect(jsonPath("$.durationSeconds").value(30))
                .andExpect(jsonPath("$.sessionDeadline").isNotEmpty())
                .andReturn();

        JsonNode json = objectMapper.readTree(startResult.getResponse().getContentAsString());
        long sessionId = json.get("sessionId").asLong();

        mockMvc.perform(get("/api/practice/" + sessionId)
                        .header("Authorization", "Bearer " + otherPlayerToken))
                .andExpect(status().isForbidden());

        // Answer Q1 right and move to Q2 before deadline
        mockMvc.perform(post("/api/practice/" + sessionId + "/next")
                        .header("Authorization", "Bearer " + playerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new PracticeAnswerRequest(OptionChoice.A))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.score").value(0));

        // Simulate whole-session deadline expiring while user is on Q2
        PracticeSession session = practiceSessionRepository.findById(sessionId).orElseThrow();
        session.setSessionDeadline(Instant.now().minusSeconds(5));
        practiceSessionRepository.save(session);

        // Fetching session auto-completes and unlocks Q1 score + Q2 unanswered review
        mockMvc.perform(get("/api/practice/" + sessionId)
                        .header("Authorization", "Bearer " + playerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.score").value(1))
                .andExpect(jsonPath("$.answeredCount").value(1))
                .andExpect(jsonPath("$.review.length()").value(2))
                .andExpect(jsonPath("$.review[0].correct").value(true))
                .andExpect(jsonPath("$.review[1].answered").value(false))
                .andExpect(jsonPath("$.review[1].timedOut").value(true))
                .andExpect(jsonPath("$.review[1].explanation").isNotEmpty());

        PracticeSession updated = practiceSessionRepository.findById(sessionId).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(PracticeSession.PracticeStatus.COMPLETED);
        assertThat(updated.getScore()).isEqualTo(1);
    }

    @Test
    void consecutiveSessions_respectExcludeIdsAndCleanupFinishedOrLoggedOutSessions() throws Exception {
        Question extra3 = questionRepository.save(new Question(
                "DSA Extra Q3?", "A3", "B3", "C3", "D3",
                OptionChoice.A, "Exp3", Category.DSA, Difficulty.EASY
        ));
        Question extra4 = questionRepository.save(new Question(
                "DSA Extra Q4?", "A4", "B4", "C4", "D4",
                OptionChoice.B, "Exp4", Category.DSA, Difficulty.MEDIUM
        ));

        StartPracticeRequest req1 = new StartPracticeRequest(Category.DSA, null, 2, PracticeMode.UNTIMED, null);
        MvcResult firstRaw = mockMvc.perform(post("/api/practice/start")
                        .header("Authorization", "Bearer " + playerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req1)))
                .andExpect(status().isCreated())
                .andReturn();
        PracticeSessionResponse first = objectMapper.readValue(
                firstRaw.getResponse().getContentAsString(), PracticeSessionResponse.class
        );
        Set<Long> seenIds = first.questions().stream()
                .map(PracticeQuestionView::questionId)
                .collect(Collectors.toSet());
        assertThat(seenIds).hasSize(2).doesNotContainNull();

        // Finish session 1 -> starting session 2 with excludeQuestionIds both picks unseen questions AND cleans session 1
        mockMvc.perform(post("/api/practice/" + first.sessionId() + "/next")
                        .header("Authorization", "Bearer " + playerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new PracticeAnswerRequest(OptionChoice.A))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/practice/" + first.sessionId() + "/next")
                        .header("Authorization", "Bearer " + playerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new PracticeAnswerRequest(OptionChoice.A))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        StartPracticeRequest req2 = new StartPracticeRequest(Category.DSA, null, 2, PracticeMode.UNTIMED, null, seenIds);
        MvcResult secondRaw = mockMvc.perform(post("/api/practice/start")
                        .header("Authorization", "Bearer " + playerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req2)))
                .andExpect(status().isCreated())
                .andReturn();
        PracticeSessionResponse second = objectMapper.readValue(
                secondRaw.getResponse().getContentAsString(), PracticeSessionResponse.class
        );
        Set<Long> secondIds = second.questions().stream()
                .map(PracticeQuestionView::questionId)
                .collect(Collectors.toSet());
        assertThat(secondIds).hasSize(2).doesNotContainAnyElementsOf(seenIds);
        Set<Long> allDrawnIds = new java.util.HashSet<>(seenIds);
        allDrawnIds.addAll(secondIds);
        assertThat(allDrawnIds).containsExactlyInAnyOrder(
                savedDsa1.getId(), savedDsa2.getId(), extra3.getId(), extra4.getId()
        );
        assertThat(practiceSessionRepository.findById(first.sessionId())).isEmpty();
        assertThat(practiceSessionRepository.findById(second.sessionId())).isPresent();

        // Calling POST /api/auth/logout clears remaining active/finished practice sessions for that user cleanly
        mockMvc.perform(post("/api/auth/logout")
                        .header("Authorization", "Bearer " + playerToken))
                .andExpect(status().isNoContent());
        assertThat(practiceSessionRepository.findById(second.sessionId())).isEmpty();
    }
}

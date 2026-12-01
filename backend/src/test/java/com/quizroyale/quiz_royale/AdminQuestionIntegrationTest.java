package com.quizroyale.quiz_royale;

import com.quizroyale.quiz_royale.dto.question.QuestionRequest;
import com.quizroyale.quiz_royale.entities.question.Question.Category;
import com.quizroyale.quiz_royale.entities.question.Question.Difficulty;
import com.quizroyale.quiz_royale.entities.question.Question.OptionChoice;
import com.quizroyale.quiz_royale.entities.user.User;
import com.quizroyale.quiz_royale.repositories.question.QuestionRepository;
import com.quizroyale.quiz_royale.repositories.user.UserRepository;
import com.quizroyale.quiz_royale.services.user.JwtService;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AdminQuestionIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private QuestionRepository questionRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    private String adminToken;
    private String playerToken;

    @BeforeEach
    void setUp() {
        questionRepository.deleteAll();
        userRepository.deleteAll();

        User admin = userRepository.save(new User(
                "admin_user",
                "admin_user@quizroyale.com",
                passwordEncoder.encode("admin123"),
                User.Role.ADMIN
        ));
        User player = userRepository.save(new User(
                "player_user",
                "player_user@quizroyale.com",
                passwordEncoder.encode("player123"),
                User.Role.PLAYER
        ));

        adminToken = jwtService.generateToken(admin);
        playerToken = jwtService.generateToken(player);
    }

    @Test
    void adminEndpoints_rejectUnauthenticatedAndPlayerUsers() throws Exception {
        QuestionRequest request = sampleRequest("What does ACID stand for in DBMS?", Category.DBMS, Difficulty.EASY);

        mockMvc.perform(get("/api/admin/questions"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/admin/questions")
                        .header("Authorization", "Bearer " + playerToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/admin/questions")
                        .header("Authorization", "Bearer " + playerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminCrudLifecycle_createFilterUpdateDuplicateAndHardDelete() throws Exception {
        QuestionRequest createReq = sampleRequest(
                "What does ACID stand for in DBMS?",
                Category.DBMS,
                Difficulty.EASY
        );

        MvcResult createResult = mockMvc.perform(post("/api/admin/questions")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.correctOption").value("A"))
                .andExpect(jsonPath("$.explanation").isNotEmpty())
                .andExpect(jsonPath("$.category").value("DBMS"))
                .andExpect(jsonPath("$.difficulty").value("EASY"))
                .andReturn();

        JsonNode createdJson = objectMapper.readTree(createResult.getResponse().getContentAsString());
        long questionId = createdJson.get("id").asLong();

        QuestionRequest duplicateReq = sampleRequest(
                "  what   does acid stand for in dbms? ",
                Category.DBMS,
                Difficulty.MEDIUM
        );
        mockMvc.perform(post("/api/admin/questions")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(duplicateReq)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value("A question with this text already exists"));

        QuestionRequest dsaReq = sampleRequest(
                "Which data structure uses LIFO ordering?",
                Category.DSA,
                Difficulty.EASY
        );
        mockMvc.perform(post("/api/admin/questions")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dsaReq)))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/admin/questions?category=DBMS")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(questionId));

        QuestionRequest updateReq = sampleRequest(
                "What does ACID stand for in relational databases?",
                Category.DBMS,
                Difficulty.MEDIUM
        );
        mockMvc.perform(put("/api/admin/questions/" + questionId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.questionText").value("What does ACID stand for in relational databases?"))
                .andExpect(jsonPath("$.difficulty").value("MEDIUM"));

        mockMvc.perform(delete("/api/admin/questions/" + questionId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isNoContent());

        assertThat(questionRepository.findById(questionId)).isEmpty();

        mockMvc.perform(get("/api/admin/questions/" + questionId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void createQuestion_returnsStructuredValidationErrorOnInvalidInput() throws Exception {
        QuestionRequest invalidReq = new QuestionRequest("", "", "B", "C", "D", null, "", null, null);

        mockMvc.perform(post("/api/admin/questions")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidReq)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.errors.questionText").isNotEmpty())
                .andExpect(jsonPath("$.errors.correctOption").isNotEmpty());
    }

    private QuestionRequest sampleRequest(String text, Category category, Difficulty difficulty) {
        return new QuestionRequest(
                text,
                "Atomicity, Consistency, Isolation, Durability",
                "Availability, Consistency, Isolation, Distribution",
                "Atomicity, Concurrency, Integrity, Durability",
                "Authentication, Consistency, Isolation, Data",
                OptionChoice.A,
                "ACID guarantees reliable database transactions.",
                category,
                difficulty
        );
    }
}

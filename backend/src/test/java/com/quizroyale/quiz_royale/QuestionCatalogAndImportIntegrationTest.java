package com.quizroyale.quiz_royale;

import com.quizroyale.quiz_royale.entities.question.Question;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class QuestionCatalogAndImportIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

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
                "import_admin",
                "import_admin@quizroyale.com",
                passwordEncoder.encode("admin123"),
                User.Role.ADMIN
        ));
        User player = userRepository.save(new User(
                "catalog_player",
                "catalog_player@quizroyale.com",
                passwordEncoder.encode("player123"),
                User.Role.PLAYER
        ));

        adminToken = jwtService.generateToken(admin);
        playerToken = jwtService.generateToken(player);
    }

    @Test
    void categoriesEndpoint_requiresAuthAndReturnsCountsPerDifficulty() throws Exception {
        questionRepository.save(new Question(
                "Q1", "A", "B", "C", "D", OptionChoice.A, "Exp1", Category.DSA, Difficulty.EASY
        ));
        questionRepository.save(new Question(
                "Q2", "A", "B", "C", "D", OptionChoice.B, "Exp2", Category.DSA, Difficulty.HARD
        ));

        mockMvc.perform(get("/api/questions/categories"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/questions/categories")
                        .header("Authorization", "Bearer " + playerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(9))
                .andExpect(jsonPath("$[0].category").value("DSA"))
                .andExpect(jsonPath("$[0].displayName").value("DSA"))
                .andExpect(jsonPath("$[0].totalQuestions").value(2))
                .andExpect(jsonPath("$[0].easyCount").value(1))
                .andExpect(jsonPath("$[0].mediumCount").value(0))
                .andExpect(jsonPath("$[0].hardCount").value(1));
    }

    @Test
    void importCsvEndpoint_enforcesAdminRoleAndImportsValidRows() throws Exception {
        String csvContent = """
                questionText,optionA,optionB,optionC,optionD,correctOption,explanation,category,difficulty
                "What is FIFO?","First In First Out","First In Last Out","Fast Input Fast Output","None",A,"Queues process items in arrival order.",DSA,EASY
                "Invalid row missing fields","A","B"
                """;

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "questions.csv",
                "text/csv",
                csvContent.getBytes(StandardCharsets.UTF_8)
        );

        mockMvc.perform(multipart("/api/admin/questions/import")
                        .file(file)
                        .header("Authorization", "Bearer " + playerToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(multipart("/api/admin/questions/import")
                        .file(file)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRows").value(2))
                .andExpect(jsonPath("$.importedCount").value(1))
                .andExpect(jsonPath("$.duplicateCount").value(0))
                .andExpect(jsonPath("$.invalidCount").value(1));
    }

    @Test
    void importCsvEndpoint_rejectsEmptyFileWithBadRequest() throws Exception {
        MockMultipartFile emptyFile = new MockMultipartFile(
                "file",
                "empty.csv",
                "text/csv",
                new byte[0]
        );

        mockMvc.perform(multipart("/api/admin/questions/import")
                        .file(emptyFile)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }
}

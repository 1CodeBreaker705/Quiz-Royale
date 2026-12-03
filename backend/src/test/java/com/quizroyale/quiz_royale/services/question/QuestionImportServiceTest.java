package com.quizroyale.quiz_royale.services.question;

import com.quizroyale.quiz_royale.dto.question.CsvImportResponse;
import com.quizroyale.quiz_royale.entities.question.Question.Category;
import com.quizroyale.quiz_royale.repositories.question.QuestionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
class QuestionImportServiceTest {

    @Autowired
    private QuestionRepository questionRepository;

    private QuestionImportService importService;

    @BeforeEach
    void setUp() {
        questionRepository.deleteAll();
        importService = new QuestionImportService(questionRepository);
    }

    @Test
    void importSeedCsv_importsExact200QuestionsWithExactCategoryCounts() throws Exception {
        ClassPathResource seedFile = new ClassPathResource("data/questions-seed.csv");

        CsvImportResponse report;
        try (InputStream stream = seedFile.getInputStream()) {
            report = importService.importFromStream(stream);
        }

        assertThat(report.totalRows()).isEqualTo(200);
        assertThat(report.importedCount()).isEqualTo(200);
        assertThat(report.duplicateCount()).isZero();
        assertThat(report.invalidCount()).isZero();

        assertThat(questionRepository.count()).isEqualTo(200);
        assertThat(questionRepository.countByCategory(Category.DSA)).isEqualTo(30);
        assertThat(questionRepository.countByCategory(Category.JAVA)).isEqualTo(30);
        assertThat(questionRepository.countByCategory(Category.PYTHON)).isEqualTo(20);
        assertThat(questionRepository.countByCategory(Category.CPP)).isEqualTo(20);
        assertThat(questionRepository.countByCategory(Category.OOPS)).isEqualTo(20);
        assertThat(questionRepository.countByCategory(Category.DBMS)).isEqualTo(20);
        assertThat(questionRepository.countByCategory(Category.OPERATING_SYSTEMS)).isEqualTo(20);
        assertThat(questionRepository.countByCategory(Category.COMPUTER_NETWORKS)).isEqualTo(20);
        assertThat(questionRepository.countByCategory(Category.SYSTEM_DESIGN)).isEqualTo(20);

        CsvImportResponse secondRun;
        try (InputStream stream = seedFile.getInputStream()) {
            secondRun = importService.importFromStream(stream);
        }
        assertThat(secondRun.importedCount()).isZero();
        assertThat(secondRun.duplicateCount()).isEqualTo(200);
        assertThat(questionRepository.count()).isEqualTo(200);
    }

    @Test
    void importTemplateCsv_importsAll9BackendCategoriesAndCanonicalLabelsCleanly() throws Exception {
        ClassPathResource templateFile = new ClassPathResource("data/quiz-royale-template.csv");

        CsvImportResponse report;
        try (InputStream stream = templateFile.getInputStream()) {
            report = importService.importFromStream(stream);
        }

        assertThat(report.totalRows()).isEqualTo(9);
        assertThat(report.importedCount()).isEqualTo(9);
        assertThat(report.duplicateCount()).isZero();
        assertThat(report.invalidCount()).isZero();
        for (Category category : Category.values()) {
            assertThat(questionRepository.countByCategory(category)).isEqualTo(1);
        }
    }

    @Test
    void importFromStream_acceptsFriendlyAliasesAndRejectsMalformedRows() {
        String csv = """
                questionText,optionA,optionB,optionC,optionD,correctOption,explanation,category,difficulty
                "What does ""ACID"" mean in DBMS?","Atomicity, Consistency, Isolation, Durability","Availability, Cache, Index, Data","All, Columns, In, DB","None",A,"ACID protects transactions.",DB,EASY
                "What does ""ACID"" mean in DBMS?","A","B","C","D",A,"Duplicate inside same CSV",DBMS,EASY
                "Bad option row","A","B","C","D",Z,"Invalid option Z",JAVA,MEDIUM
                "Missing column row","A","B"
                "Unknown category row","A","B","C","D",B,"Explanation",PHYSICS,EASY
                "What does nullptr prevent in C++?","Leak","Ambiguous int overload","Stack overflow","Copy",B,"nullptr matches pointers only.",C++,EASY
                "Which component manages CPU scheduling?","OS kernel","GPU","HTML","DNS",A,"The operating system kernel schedules processes.",OS,EASY
                "What does Encapsulation bundle together?","Data and methods","Ports and IPs","SQL tables","Threads only",A,"Encapsulation groups fields and methods.",OOP,EASY
                "Which protocol translates domain names to IP addresses?","DNS","ARP","ICMP","FTP",A,"DNS resolves hostnames.",CN,EASY
                "Which component distributes traffic evenly across replicas?","Load Balancer","Trie","Mutex","Heap",A,"Load balancers balance client load.",SYS_DESIGN,HARD
                """;

        CsvImportResponse report = importService.importFromStream(
                new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8))
        );

        assertThat(report.totalRows()).isEqualTo(10);
        assertThat(report.importedCount()).isEqualTo(6);
        assertThat(report.duplicateCount()).isEqualTo(1);
        assertThat(report.invalidCount()).isEqualTo(3);
        assertThat(questionRepository.countByCategory(Category.DBMS)).isEqualTo(1);
        assertThat(questionRepository.countByCategory(Category.CPP)).isEqualTo(1);
        assertThat(questionRepository.countByCategory(Category.OPERATING_SYSTEMS)).isEqualTo(1);
        assertThat(questionRepository.countByCategory(Category.OOPS)).isEqualTo(1);
        assertThat(questionRepository.countByCategory(Category.COMPUTER_NETWORKS)).isEqualTo(1);
        assertThat(questionRepository.countByCategory(Category.SYSTEM_DESIGN)).isEqualTo(1);
    }

    @Test
    void importFromStream_detectsQuotedFieldsDuplicatesAndInvalidRows() {
        String csv = """
                questionText,optionA,optionB,optionC,optionD,correctOption,explanation,category,difficulty
                "What does ""ACID"" mean in DBMS?","Atomicity, Consistency, Isolation, Durability","Availability, Cache, Index, Data","All, Columns, In, DB","None",A,"ACID protects transactions.",DBMS,EASY
                "What does ""ACID"" mean in DBMS?","A","B","C","D",A,"Duplicate inside same CSV",DBMS,EASY
                "Bad option row","A","B","C","D",Z,"Invalid option Z",JAVA,MEDIUM
                "Missing column row","A","B"
                "Unknown category row","A","B","C","D",B,"Explanation",PHYSICS,EASY
                "What does nullptr prevent in C++?","Leak","Ambiguous int overload","Stack overflow","Copy",B,"nullptr matches pointers only.",C++,EASY
                "Which component manages CPU scheduling?","OS kernel","GPU","HTML","DNS",A,"The operating system kernel schedules processes.",OS,EASY
                "What does Encapsulation bundle together?","Data and methods","Ports and IPs","SQL tables","Threads only",A,"Encapsulation groups fields and methods.",OOP,EASY
                """;

        CsvImportResponse report = importService.importFromStream(
                new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8))
        );

        assertThat(report.totalRows()).isEqualTo(8);
        assertThat(report.importedCount()).isEqualTo(4);
        assertThat(report.duplicateCount()).isEqualTo(1);
        assertThat(report.skippedDuplicates().get(0).rowNumber()).isEqualTo(3);

        assertThat(report.invalidCount()).isEqualTo(3);
        assertThat(report.invalidRows().get(0).rowNumber()).isEqualTo(4);
        assertThat(report.invalidRows().get(1).rowNumber()).isEqualTo(5);
        assertThat(report.invalidRows().get(2).rowNumber()).isEqualTo(6);
        assertThat(questionRepository.countByCategory(Category.CPP)).isEqualTo(1);
        assertThat(questionRepository.countByCategory(Category.OPERATING_SYSTEMS)).isEqualTo(1);
        assertThat(questionRepository.countByCategory(Category.OOPS)).isEqualTo(1);
    }

    @Test
    void importFromStream_rejectsInvalidHeader() {
        String badHeaderCsv = "wrong,headers,only\n1,2,3\n";

        assertThatThrownBy(() -> importService.importFromStream(
                new ByteArrayInputStream(badHeaderCsv.getBytes(StandardCharsets.UTF_8))
        ))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void parseCsvLine_handlesCommasAndEscapedQuotes() {
        List<String> fields = importService.parseCsvLine(
                "\"Hello, \"\"world\"\"\",simple,\"A, B, C\""
        );

        assertThat(fields).containsExactly("Hello, \"world\"", "simple", "A, B, C");
    }
}

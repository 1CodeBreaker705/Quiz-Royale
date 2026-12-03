package com.quizroyale.quiz_royale.services.question;

import com.quizroyale.quiz_royale.dto.question.CsvImportResponse;
import com.quizroyale.quiz_royale.dto.question.CsvImportResponse.RowIssue;
import com.quizroyale.quiz_royale.entities.question.Question;
import com.quizroyale.quiz_royale.entities.question.Question.Category;
import com.quizroyale.quiz_royale.entities.question.Question.Difficulty;
import com.quizroyale.quiz_royale.entities.question.Question.OptionChoice;
import com.quizroyale.quiz_royale.repositories.question.QuestionRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class QuestionImportService {

    private static final List<String> EXPECTED_HEADERS = List.of(
            "questionText", "optionA", "optionB", "optionC", "optionD",
            "correctOption", "explanation", "category", "difficulty"
    );

    private final QuestionRepository questionRepository;

    public QuestionImportService(QuestionRepository questionRepository) {
        this.questionRepository = questionRepository;
    }

    @Transactional
    public CsvImportResponse importCsvFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Uploaded CSV file is empty");
        }

        try (InputStream inputStream = file.getInputStream()) {
            return importFromStream(inputStream);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Failed to read uploaded CSV file");
        }
    }

    @Transactional
    public CsvImportResponse importFromStream(InputStream inputStream) {
        List<Question> validQuestions = new ArrayList<>();
        List<RowIssue> skippedDuplicates = new ArrayList<>();
        List<RowIssue> invalidRows = new ArrayList<>();
        // Track both DB-existing and intra-batch normalized texts in 1 bulk query (no per-row SELECT loop)
        Set<String> seenKeys = new HashSet<>(questionRepository.findAllLowercaseQuestionTexts());

        int totalDataRows = 0;

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
            String headerLine = reader.readLine();
            if (headerLine == null || headerLine.isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "CSV file has no header row");
            }

            if (headerLine.startsWith("\uFEFF")) {
                headerLine = headerLine.substring(1);
            }

            List<String> headerColumns = parseCsvLine(headerLine);
            validateHeader(headerColumns);

            String line;
            int rowNumber = 1;
            while ((line = reader.readLine()) != null) {
                rowNumber++;
                if (line.isBlank()) {
                    continue;
                }

                totalDataRows++;
                List<String> columns = parseCsvLine(line);
                if (columns == null) {
                    invalidRows.add(new RowIssue(rowNumber, "Malformed CSV quotes"));
                    continue;
                }

                if (columns.size() != EXPECTED_HEADERS.size()) {
                    invalidRows.add(new RowIssue(
                            rowNumber,
                            "Expected " + EXPECTED_HEADERS.size() + " columns but found " + columns.size()
                    ));
                    continue;
                }

                String questionText = normalizeText(columns.get(0));
                String optionA = columns.get(1).trim();
                String optionB = columns.get(2).trim();
                String optionC = columns.get(3).trim();
                String optionD = columns.get(4).trim();
                String correctRaw = columns.get(5).trim();
                String explanation = columns.get(6).trim();
                String categoryRaw = columns.get(7).trim();
                String difficultyRaw = columns.get(8).trim();

                String validationError = validateRequiredFields(
                        questionText, optionA, optionB, optionC, optionD, explanation
                );
                if (validationError != null) {
                    invalidRows.add(new RowIssue(rowNumber, validationError));
                    continue;
                }

                OptionChoice correctOption = parseOptionChoice(correctRaw);
                if (correctOption == null) {
                    invalidRows.add(new RowIssue(rowNumber, "Invalid correctOption '" + correctRaw + "' (expected A, B, C, or D)"));
                    continue;
                }

                Category category = parseCategory(categoryRaw);
                if (category == null) {
                    invalidRows.add(new RowIssue(rowNumber, "Invalid category '" + categoryRaw + "'"));
                    continue;
                }

                Difficulty difficulty = parseDifficulty(difficultyRaw);
                if (difficulty == null) {
                    invalidRows.add(new RowIssue(rowNumber, "Invalid difficulty '" + difficultyRaw + "' (expected EASY, MEDIUM, or HARD)"));
                    continue;
                }

                String normalizedKey = questionText.toLowerCase(Locale.ROOT);
                if (!seenKeys.add(normalizedKey)) {
                    skippedDuplicates.add(new RowIssue(rowNumber, "Duplicate question: " + questionText));
                    continue;
                }

                validQuestions.add(new Question(
                        questionText,
                        optionA,
                        optionB,
                        optionC,
                        optionD,
                        correctOption,
                        explanation,
                        category,
                        difficulty
                ));
            }
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Failed to read CSV stream");
        }

        if (!validQuestions.isEmpty()) {
            questionRepository.saveAll(validQuestions);
        }

        return new CsvImportResponse(totalDataRows, validQuestions.size(), skippedDuplicates, invalidRows);
    }

    private void validateHeader(List<String> headers) {
        if (headers == null || headers.size() != EXPECTED_HEADERS.size()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid CSV header. Expected columns: " + String.join(",", EXPECTED_HEADERS)
            );
        }
        for (int i = 0; i < EXPECTED_HEADERS.size(); i++) {
            if (!EXPECTED_HEADERS.get(i).equalsIgnoreCase(headers.get(i).trim())) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Invalid CSV header at column " + (i + 1) + ": expected '" + EXPECTED_HEADERS.get(i) + "'"
                );
            }
        }
    }

    private String validateRequiredFields(
            String questionText,
            String optionA,
            String optionB,
            String optionC,
            String optionD,
            String explanation
    ) {
        if (questionText.isBlank()) {
            return "questionText is required";
        }
        if (optionA.isBlank() || optionB.isBlank() || optionC.isBlank() || optionD.isBlank()) {
            return "All four options (A, B, C, D) are required";
        }
        if (optionA.length() > 500 || optionB.length() > 500 || optionC.length() > 500 || optionD.length() > 500) {
            return "Options must be at most 500 characters each";
        }
        if (explanation.isBlank()) {
            return "explanation is required";
        }
        return null;
    }

    private OptionChoice parseOptionChoice(String raw) {
        try {
            return OptionChoice.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private Category parseCategory(String raw) {
        String normalized = raw.trim()
                .toUpperCase(Locale.ROOT)
                .replace(' ', '_')
                .replace('-', '_');
        if ("C++".equals(normalized) || "C_PLUS_PLUS".equals(normalized)) {
            return Category.CPP;
        }
        if ("OS".equals(normalized)) {
            return Category.OPERATING_SYSTEMS;
        }
        if ("OOP".equals(normalized) || "OBJECT_ORIENTED_PROGRAMMING".equals(normalized)) {
            return Category.OOPS;
        }
        if ("CN".equals(normalized) || "NETWORKS".equals(normalized) || "NETWORKING".equals(normalized)) {
            return Category.COMPUTER_NETWORKS;
        }
        if ("SYS_DESIGN".equals(normalized) || "SYSTEMS_DESIGN".equals(normalized)) {
            return Category.SYSTEM_DESIGN;
        }
        if ("DB".equals(normalized) || "DATABASE".equals(normalized) || "DATABASES".equals(normalized)) {
            return Category.DBMS;
        }
        try {
            return Category.valueOf(normalized);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private Difficulty parseDifficulty(String raw) {
        try {
            return Difficulty.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private String normalizeText(String text) {
        return text.trim().replaceAll("\\s+", " ");
    }

    public List<String> parseCsvLine(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);

            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        current.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    current.append(ch);
                }
            } else {
                if (ch == '"') {
                    inQuotes = true;
                } else if (ch == ',') {
                    fields.add(current.toString());
                    current.setLength(0);
                } else {
                    current.append(ch);
                }
            }
        }

        if (inQuotes) {
            return null;
        }

        fields.add(current.toString());
        return fields;
    }
}

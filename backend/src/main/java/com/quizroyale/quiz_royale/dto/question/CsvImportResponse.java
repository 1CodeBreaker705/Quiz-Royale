package com.quizroyale.quiz_royale.dto.question;

import java.util.List;

public record CsvImportResponse(
        int totalRows,
        int importedCount,
        int duplicateCount,
        int invalidCount,
        List<RowIssue> skippedDuplicates,
        List<RowIssue> invalidRows
) {
    public CsvImportResponse(
            int totalRows,
            int importedCount,
            List<RowIssue> skippedDuplicates,
            List<RowIssue> invalidRows
    ) {
        this(totalRows, importedCount, skippedDuplicates.size(), invalidRows.size(), skippedDuplicates, invalidRows);
    }

    public record RowIssue(int rowNumber, String detail) {}
}

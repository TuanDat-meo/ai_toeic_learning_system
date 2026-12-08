package com.toeic.ai.toeic_api.mocktest;

import java.util.List;

public record MockTestImportResult(
        MockTestItem test,
        int importedQuestions,
        int listeningSyncedCards,
        int readingSyncedCards,
        List<String> syncedListeningTitles,
        List<String> syncedReadingTitles,
        List<ImportQuestionOutcome> questionOutcomes
) {
    public MockTestImportResult(
            MockTestItem test,
            int importedQuestions,
            int listeningSyncedCards,
            int readingSyncedCards,
            List<String> syncedListeningTitles,
            List<String> syncedReadingTitles) {
        this(test, importedQuestions, listeningSyncedCards, readingSyncedCards,
                syncedListeningTitles, syncedReadingTitles, List.of());
    }

    public record ImportQuestionOutcome(
            int questionNum,
            String action,
            String reason,
            Long questionId
    ) {}
}

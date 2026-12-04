package com.toeic.ai.toeic_api.mocktest;

import java.util.List;

public record MockTestImportResult(
        MockTestItem test,
        int importedQuestions,
        int listeningSyncedCards,
        int readingSyncedCards,
        List<String> syncedListeningTitles,
        List<String> syncedReadingTitles
) {}

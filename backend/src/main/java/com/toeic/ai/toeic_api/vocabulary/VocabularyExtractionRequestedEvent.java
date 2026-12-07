package com.toeic.ai.toeic_api.vocabulary;

import java.util.List;

public record VocabularyExtractionRequestedEvent(
        String sourceType,
        String sourceId,
        String sourceTitle,
        List<VocabularyExtractionService.ExtractedWord> words,
        List<String> existingWordIds
) {
    public VocabularyExtractionRequestedEvent(
            String sourceType,
            String sourceId,
            String sourceTitle,
            List<VocabularyExtractionService.ExtractedWord> words) {
        this(sourceType, sourceId, sourceTitle, words, List.of());
    }
}

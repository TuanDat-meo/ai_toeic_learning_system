package com.toeic.ai.toeic_api.mocktest;

import java.util.List;
import java.util.Map;

public record MockTestImportRequest(
        String volId,
        String title,
        String difficulty,
        String description,
        Integer durationMinutes,
        String status,
        Boolean overwriteExisting,
        Boolean syncToReadingAndListening,
        List<MockTestImportQuestionItem> questions,
        List<Map<String, Object>> keyVocab,
        Boolean overrideEdited
) {
    public MockTestImportRequest(
            String volId,
            String title,
            String difficulty,
            String description,
            Integer durationMinutes,
            String status,
            Boolean overwriteExisting,
            Boolean syncToReadingAndListening,
            List<MockTestImportQuestionItem> questions,
            List<Map<String, Object>> keyVocab) {
        this(volId, title, difficulty, description, durationMinutes, status,
                overwriteExisting, syncToReadingAndListening, questions, keyVocab, Boolean.FALSE);
    }

    public record MockTestImportQuestionItem(
            Integer questionNum,
            String part,
            String questionText,
            String passage,
            String bilingualPassage,
            String audioUrl,
            String imageUrl,
            Map<String, String> options,
            Map<String, String> optionTranslations,
            String correctAnswer,
            String explanation,
            String transcript,
            String translation,
            String trapNote,
            List<Map<String, Object>> vocabList
    ) {}
}

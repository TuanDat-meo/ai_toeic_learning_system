package com.toeic.ai.toeic_api.mocktest;

import java.util.List;
import java.util.Map;

public record MockTestItem(
        int id,
        String volId,
        String title,
        String difficulty,
        String description,
        Integer durationMinutes,
        Integer totalQuestions,
        Integer score,
        Integer listeningScore,
        Integer readingScore,
        String status,
        String completedAt,
        List<Map<String, Object>> keyVocab,
        List<MockTestAttempt> historyAttempts,
        Double avgScore,
        Integer attemptCount,
        String creationSource
) {
    public MockTestItem(
            int id,
            String volId,
            String title,
            String difficulty,
            String description,
            Integer durationMinutes,
            Integer totalQuestions,
            Integer score,
            Integer listeningScore,
            Integer readingScore,
            String status,
            String completedAt,
            List<Map<String, Object>> keyVocab,
            List<MockTestAttempt> historyAttempts,
            Double avgScore,
            Integer attemptCount
    ) {
        this(id, volId, title, difficulty, description, durationMinutes, totalQuestions, score, listeningScore,
                readingScore, status, completedAt, keyVocab, historyAttempts, avgScore, attemptCount, "MANUAL");
    }

    public MockTestItem(
            int id,
            String volId,
            String title,
            String difficulty,
            String description,
            Integer durationMinutes,
            Integer totalQuestions,
            Integer score,
            Integer listeningScore,
            Integer readingScore,
            String status,
            String completedAt,
            List<Map<String, Object>> keyVocab,
            List<MockTestAttempt> historyAttempts
    ) {
        this(id, volId, title, difficulty, description, durationMinutes, totalQuestions, score, listeningScore,
                readingScore, status, completedAt, keyVocab, historyAttempts, null, 0, "MANUAL");
    }
}

package com.toeic.ai.toeic_api.mocktest;

import java.time.Instant;
import java.util.List;

public record MockTestScoringConfigDto(
        String scoringMode,
        int pointsPerCorrect,
        int listeningMaxScore,
        int readingMaxScore,
        int totalMaxScore,
        List<Integer> listeningConversion,
        List<Integer> readingConversion,
        Instant updatedAt
) {}

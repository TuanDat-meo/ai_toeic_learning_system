package com.toeic.ai.toeic_api.mocktest;

public record MockTestCollectionDto(
        String id,
        String name,
        String description,
        Integer releaseYear,
        String badgeColor,
        int displayOrder,
        boolean visibleToStudents,
        int totalTests,
        int publishedTests,
        int draftTests,
        int attemptCount
) {}

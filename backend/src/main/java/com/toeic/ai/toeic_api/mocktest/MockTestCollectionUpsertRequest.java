package com.toeic.ai.toeic_api.mocktest;

public record MockTestCollectionUpsertRequest(
        String id,
        String name,
        String description,
        Integer releaseYear,
        String badgeColor,
        Integer displayOrder,
        Boolean visibleToStudents
) {}

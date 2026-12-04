package com.toeic.ai.toeic_api.mocktest;

import java.util.List;

public record MockTestDuplicateCheckResponse(
        boolean hasDuplicate,
        Integer existingTestId,
        String existingTestTitle,
        String existingTestStatus,
        List<String> duplicateListeningTitles,
        List<String> duplicateReadingTitles,
        String message
) {}

package com.toeic.ai.toeic_api.questionbank;

import java.util.List;

public record QuestionBankAggregationRequestedEvent(
        String sourceType,
        String sourceId,
        String sourceTitle,
        List<QuestionBankAggregationService.SourceQuestion> questions
) {
}

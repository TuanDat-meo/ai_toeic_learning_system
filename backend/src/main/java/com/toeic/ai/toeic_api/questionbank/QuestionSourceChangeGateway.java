package com.toeic.ai.toeic_api.questionbank;

import java.util.List;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

@Component
public class QuestionSourceChangeGateway {
    private final ApplicationEventPublisher eventPublisher;

    public QuestionSourceChangeGateway(ApplicationEventPublisher eventPublisher) {
        this.eventPublisher = eventPublisher;
    }

    public QuestionBankAggregationService.SyncOutcome publishAndSync(
            String sourceType,
            String sourceId,
            String sourceTitle,
            List<QuestionBankAggregationService.SourceQuestion> questions) {
        return publishAndSync(sourceType, sourceId, sourceTitle, questions, false);
    }

    public QuestionBankAggregationService.SyncOutcome publishAndSync(
            String sourceType,
            String sourceId,
            String sourceTitle,
            List<QuestionBankAggregationService.SourceQuestion> questions,
            boolean overrideEdited) {
        QuestionSourceChangedEvent event =
                new QuestionSourceChangedEvent(sourceType, sourceId, sourceTitle, questions, overrideEdited);
        eventPublisher.publishEvent(event);
        if (event.outcome() == null) {
            throw new IllegalStateException("QuestionSourceChangedEvent was not handled synchronously.");
        }
        return event.outcome();
    }
}

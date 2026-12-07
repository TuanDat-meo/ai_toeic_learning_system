package com.toeic.ai.toeic_api.questionbank;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

public final class QuestionSourceChangedEvent {
    private final String sourceType;
    private final String sourceId;
    private final String sourceTitle;
    private final List<QuestionBankAggregationService.SourceQuestion> questions;
    private final boolean overrideEdited;
    private final AtomicReference<QuestionBankAggregationService.SyncOutcome> outcome = new AtomicReference<>();

    public QuestionSourceChangedEvent(
            String sourceType,
            String sourceId,
            String sourceTitle,
            List<QuestionBankAggregationService.SourceQuestion> questions,
            boolean overrideEdited) {
        this.sourceType = sourceType;
        this.sourceId = sourceId;
        this.sourceTitle = sourceTitle;
        this.questions = List.copyOf(questions);
        this.overrideEdited = overrideEdited;
    }

    public String sourceType() { return sourceType; }
    public String sourceId() { return sourceId; }
    public String sourceTitle() { return sourceTitle; }
    public List<QuestionBankAggregationService.SourceQuestion> questions() { return questions; }
    public boolean overrideEdited() { return overrideEdited; }
    public QuestionBankAggregationService.SyncOutcome outcome() { return outcome.get(); }
    public void complete(QuestionBankAggregationService.SyncOutcome value) { outcome.set(value); }
}

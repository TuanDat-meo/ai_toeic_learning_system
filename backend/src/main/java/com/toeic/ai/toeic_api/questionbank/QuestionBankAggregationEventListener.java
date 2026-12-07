package com.toeic.ai.toeic_api.questionbank;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class QuestionBankAggregationEventListener {
    private static final Logger log = LoggerFactory.getLogger(QuestionBankAggregationEventListener.class);

    private final QuestionBankAggregationService aggregationService;
    private final QuestionBankVocabularyService vocabularyService;

    @Autowired
    public QuestionBankAggregationEventListener(
            QuestionBankAggregationService aggregationService,
            @Autowired(required = false) QuestionBankVocabularyService vocabularyService) {
        this.aggregationService = aggregationService;
        this.vocabularyService = vocabularyService;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onAggregationRequested(QuestionBankAggregationRequestedEvent event) {
        if (event == null) return;
        QuestionBankAggregationService.SyncOutcome outcome = null;
        try {
            outcome = aggregationService.syncInNewTx(
                    event.sourceType(),
                    event.sourceId(),
                    event.sourceTitle(),
                    event.questions());
        } catch (Exception ex) {
            log.warn("Async question bank aggregation failed for {}:{} - {}",
                    event.sourceType(), event.sourceId(), ex.getMessage(), ex);
            return;
        }

        if (vocabularyService != null && outcome != null && !outcome.syncedQuestionIds().isEmpty()) {
            try {
                vocabularyService.reconcileInNewTx(false, outcome.syncedQuestionIds(), null);
            } catch (Exception ex) {
                log.warn("Async question-bank vocabulary linking failed for {}:{} - {}",
                        event.sourceType(), event.sourceId(), ex.getMessage(), ex);
            }
        }
    }

    @EventListener
    public void onQuestionSourceChanged(QuestionSourceChangedEvent event) {
        QuestionBankAggregationService.SyncOutcome outcome = aggregationService.sync(
                event.sourceType(), event.sourceId(), event.sourceTitle(), event.questions(),
                event.overrideEdited());
        event.complete(outcome);
    }
}

package com.toeic.ai.toeic_api.vocabulary;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class VocabularyExtractionEventListener {

    private static final Logger log = LoggerFactory.getLogger(VocabularyExtractionEventListener.class);

    private final VocabularyExtractionService extractionService;

    public VocabularyExtractionEventListener(VocabularyExtractionService extractionService) {
        this.extractionService = extractionService;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onVocabularyExtractionRequested(VocabularyExtractionRequestedEvent event) {
        if (event == null) return;
        try {
            if (event.existingWordIds() != null && !event.existingWordIds().isEmpty()) {
                extractionService.extractExistingWords(
                        event.sourceType(),
                        event.sourceId(),
                        event.sourceTitle(),
                        event.existingWordIds()
                );
            }
            if (event.words() != null && !event.words().isEmpty()) {
                extractionService.extract(
                        event.sourceType(),
                        event.sourceId(),
                        event.sourceTitle(),
                        event.words()
                );
            }
        } catch (Exception ex) {
            log.error("Failed to extract vocabulary for sourceType={}, sourceId={}: {}",
                    event.sourceType(), event.sourceId(), ex.getMessage(), ex);
        }
    }
}

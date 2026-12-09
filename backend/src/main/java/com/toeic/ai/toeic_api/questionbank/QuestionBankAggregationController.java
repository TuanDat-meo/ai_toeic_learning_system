package com.toeic.ai.toeic_api.questionbank;

import java.util.List;
import java.util.UUID;

import com.toeic.ai.toeic_api.user.UserAccountService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class QuestionBankAggregationController {
    private final QuestionBankAggregationService aggregationService;
    private final QuestionBankVocabularyService vocabularyLinkService;
    private final UserAccountService userAccountService;

    @Autowired
    public QuestionBankAggregationController(
            QuestionBankAggregationService aggregationService,
            QuestionBankVocabularyService vocabularyLinkService,
            @Autowired(required = false) UserAccountService userAccountService) {
        this.aggregationService = aggregationService;
        this.vocabularyLinkService = vocabularyLinkService;
        this.userAccountService = userAccountService;
    }

    @PostMapping("/api/admin/question-bank/aggregation/backfill")
    public QuestionBankAggregationService.BackfillReport backfillAggregation(
            @RequestParam(defaultValue = "true") boolean dryRun,
            @RequestParam(defaultValue = "100") int limit,
            @RequestParam(defaultValue = "0") int offset,
            Authentication authentication) {
        return aggregationService.backfillAllSources(dryRun, limit, offset, resolveAdminId(authentication));
    }

    @PostMapping("/api/admin/question-bank/aggregate/{origin}")
    public QuestionBankAggregationService.BackfillReport backfillOrigin(
            @PathVariable String origin,
            @RequestParam(defaultValue = "true") boolean dryRun,
            @RequestParam(defaultValue = "100") int limit,
            @RequestParam(defaultValue = "0") int offset,
            Authentication authentication) {
        return aggregationService.backfillOrigin(
                origin, dryRun, limit, offset, resolveAdminId(authentication));
    }

    @PostMapping("/api/admin/question-bank/aggregation/reconcile-listening-keys")
    public QuestionBankAggregationService.ListeningKeyReconcileReport reconcileListeningLegacyKeys() {
        return aggregationService.reconcileListeningLegacyKeysDryRun();
    }

    @PostMapping("/api/admin/question-bank/vocabulary-links/reconcile")
    public QuestionBankVocabularyService.ReconcileResult reconcileVocabularyLinks(
            @RequestParam(defaultValue = "true") boolean dryRun,
            Authentication authentication) {
        return vocabularyLinkService.reconcileLinks(dryRun, null, resolveAdminId(authentication));
    }

    @GetMapping("/api/admin/question-bank/questions/{id}/vocabulary")
    public List<QuestionBankVocabularyService.LinkedVocabularyDto> getQuestionVocabulary(@PathVariable long id) {
        return vocabularyLinkService.getQuestionVocabulary(id);
    }

    @PostMapping("/api/admin/question-bank/questions/{id}/vocabulary")
    public QuestionBankVocabularyService.LinkBulkResult addQuestionVocabulary(
            @PathVariable long id,
            @RequestBody VocabIdsRequest request,
            Authentication authentication) {
        return vocabularyLinkService.addManualLinks(
                id, request == null ? null : request.vocabularyIds(), resolveAdminId(authentication));
    }

    @DeleteMapping("/api/admin/question-bank/questions/{id}/vocabulary")
    public QuestionBankVocabularyService.LinkBulkResult removeQuestionVocabulary(
            @PathVariable long id,
            @RequestBody VocabIdsRequest request,
            Authentication authentication) {
        return vocabularyLinkService.removeLinks(
                id, request == null ? null : request.vocabularyIds(), resolveAdminId(authentication));
    }

    private UUID resolveAdminId(Authentication authentication) {
        if (authentication == null || userAccountService == null) return null;
        try {
            return userAccountService.findManagedUser(authentication.getName()).id();
        } catch (Exception ex) {
            return null;
        }
    }

    public record VocabIdsRequest(List<String> vocabularyIds) {}
}

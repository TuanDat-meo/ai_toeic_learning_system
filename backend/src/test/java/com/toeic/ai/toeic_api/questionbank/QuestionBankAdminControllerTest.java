package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;

class QuestionBankAdminControllerTest {
    private QuestionBankAdminService adminService;
    private QuestionBankVocabularyService vocabularyService;
    private UserAccountService userAccountService;
    private QuestionBankImportService importService;
    private QuestionBankConflictService conflictService;
    private QuestionBankService questionBankService;
    private QuestionBankAdminController controller;
    private Authentication auth;
    private final UUID adminId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        adminService = mock(QuestionBankAdminService.class);
        vocabularyService = mock(QuestionBankVocabularyService.class);
        userAccountService = mock(UserAccountService.class);
        importService = mock(QuestionBankImportService.class);
        conflictService = mock(QuestionBankConflictService.class);
        questionBankService = mock(QuestionBankService.class);
        controller = new QuestionBankAdminController(
                adminService, vocabularyService, userAccountService, importService, conflictService, questionBankService);

        auth = mock(Authentication.class);
        when(auth.getName()).thenReturn("admin@toeic.local");
        ManagedUser admin = mock(ManagedUser.class);
        when(admin.id()).thenReturn(adminId);
        when(userAccountService.findManagedUser("admin@toeic.local")).thenReturn(admin);
    }

    @Test
    void delegatesStimuliConflictsDuplicatesAndMaintenanceEndpoints() {
        QuestionBankAdminController fiveArg = new QuestionBankAdminController(
                adminService, vocabularyService, userAccountService, importService, conflictService);
        assertThat(fiveArg).isNotNull();

        controller.getStimulusDetail(12L);
        verify(adminService).getStimulusDetail(12L);

        controller.getSyncStatus();
        verify(adminService).getSyncStatus();

        UUID batchUuid = UUID.randomUUID();
        controller.rollbackImportBatch(batchUuid, auth);
        verify(importService).rollbackBatch(batchUuid, adminId);

        controller.listConflictClusters(1, 10);
        verify(conflictService).listOpenClusters(1, 10);

        controller.getConflictCluster(5L);
        verify(conflictService).clusterDetail(5L);

        var clusterReq = mock(QuestionBankConflictService.ClusterResolutionRequest.class);
        controller.resolveConflictCluster(5L, clusterReq, auth);
        verify(conflictService).resolveCluster(5L, clusterReq, adminId);

        controller.getConflict(9L);
        verify(conflictService).detail(9L);

        var resReq = mock(QuestionBankConflictService.ResolutionRequest.class);
        controller.resolveConflict(9L, resReq, auth);
        verify(conflictService).resolve(9L, resReq, adminId);

        controller.reevaluateConflicts(false, auth);
        verify(conflictService).reevaluateOpenConflicts(false, adminId);

        controller.rollbackConflictReevaluation("batch-1", auth);
        verify(conflictService).rollbackReevaluation("batch-1", adminId);

        clearInvocations(adminService);
        controller.excludeDuplicatePair(null, auth);
        verifyNoInteractions(adminService);

        controller.excludeDuplicatePair(new QuestionBankAdminController.ExcludeDuplicateRequest(1L, 2L, "h"), auth);
        verify(adminService).excludeDuplicatePair(1L, 2L, "h", adminId);

        controller.backfillContentHashesV2(true, auth);
        verify(questionBankService).backfillContentHashes(true, adminId);

        // Also cover exception fallback inside resolveAdminId
        when(auth.getName()).thenReturn("broken@toeic.local");
        when(userAccountService.findManagedUser("broken@toeic.local")).thenThrow(new RuntimeException("boom"));
        controller.auditMedia(false, "SYSTEM", "https://cdn.example.com", true, auth);
        verify(questionBankService).auditMedia(eq(false), eq("SYSTEM"), eq("https://cdn.example.com"), eq(true), eq(null));
    }
}

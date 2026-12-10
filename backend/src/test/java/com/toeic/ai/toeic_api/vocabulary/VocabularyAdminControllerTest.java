package com.toeic.ai.toeic_api.vocabulary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.toeic.ai.toeic_api.questionbank.QuestionBankVocabularyService;
import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;
import java.lang.reflect.Field;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;

class VocabularyAdminControllerTest {
    private VocabularyAdminService adminService;
    private VocabularyExtractionService extractionService;
    private UserAccountService userAccountService;
    private VocabularyAdminController controller;
    private final UUID adminId = UUID.randomUUID();
    private Authentication auth;

    @BeforeEach
    void setUp() {
        adminService = mock(VocabularyAdminService.class);
        extractionService = mock(VocabularyExtractionService.class);
        userAccountService = mock(UserAccountService.class);
        controller = new VocabularyAdminController(adminService, extractionService, userAccountService);

        auth = mock(Authentication.class);
        when(auth.isAuthenticated()).thenReturn(true);
        when(auth.getName()).thenReturn("admin@toeic.local");
        ManagedUser admin = mock(ManagedUser.class);
        when(admin.id()).thenReturn(adminId);
        when(userAccountService.findManagedUser("admin@toeic.local")).thenReturn(admin);
    }

    @Test
    void delegatesSetAndWordEndpointsWithResolvedAdminId() {
        var setPage = new VocabularyAdminService.PageResult<VocabularyAdminService.AdminVocabSetDto>(List.of(), 0, 20, 0, 1);
        when(adminService.listSets(any(), any(), any(), any(), any(), eq(false), eq(0), eq(20))).thenReturn(setPage);
        assertThat(controller.listSets(null, null, null, null, null, false, 0, 20)).isSameAs(setPage);

        var patchReq = new VocabularyAdminService.PatchSetRequest("Title", null, null, null, null, null, null, null);
        controller.patchSet("set-1", patchReq, auth);
        verify(adminService).patchSet("set-1", patchReq, adminId);

        var approveReq = new VocabularyAdminService.ApproveSetRequest(List.of(), true);
        controller.approveSet("set-1", approveReq, auth);
        verify(adminService).approveSet("set-1", approveReq, adminId);

        controller.reExtractSet("set-1", auth);
        verify(adminService).reExtractSet("set-1", adminId);

        controller.adoptOrphanedSet("set-1", auth);
        verify(adminService).adoptOrphanedSet("set-1", adminId);

        controller.listWords(null, null, null, null, null, null, null, null, null, 0, 25);
        verify(adminService).listWords(null, null, null, null, null, null, null, null, null, 0, 25);

        controller.listWordIds(null, null, null, null, null, null, null, null, null);
        verify(adminService).listWordIds(null, null, null, null, null, null, null, null, null);

        controller.getWordDetail("w-1");
        verify(adminService).getWordDetail("w-1");

        var patchWord = new VocabularyAdminService.PatchWordRequest(null, null, null, null, null, null, null, null, null, null, null, null);
        controller.patchWord("w-1", patchWord, auth);
        verify(adminService).patchWord("w-1", patchWord, adminId);

        var bulkReq = new VocabularyAdminService.BulkWordIdsRequest(List.of("w-1"));
        controller.approveWords(bulkReq, auth);
        controller.rejectWords(bulkReq, auth);
        controller.removeWordsFromSet("set-1", bulkReq, auth);
        verify(adminService).approveWords(List.of("w-1"), adminId);
        verify(adminService).rejectWords(List.of("w-1"), adminId);
        verify(adminService).removeWordsFromSet("set-1", List.of("w-1"), adminId);

        controller.addWordsToSet(new VocabularyAdminService.AddWordsToSetRequest(List.of("w-1"), "set-1"), auth);
        verify(adminService).addWordsToSet("set-1", List.of("w-1"), adminId);

        controller.findDuplicates();
        verify(adminService).findDuplicates();

        controller.previewMerge(new VocabularyAdminService.MergeWordsRequest("w-1", List.of("w-2")));
        verify(adminService).previewMerge("w-1", List.of("w-2"));

        controller.mergeWords(new VocabularyAdminService.MergeWordsRequest("w-1", List.of("w-2")), auth);
        verify(adminService).mergeWords("w-1", List.of("w-2"), adminId);

        controller.listTrashSets("kw", 0, 20);
        controller.listTrashWords("kw", 0, 25);
        controller.restoreSet("set-1", auth);
        controller.restoreWord("w-1", auth);
        verify(adminService).listTrashSets("kw", 0, 20);
        verify(adminService).listTrashWords("kw", 0, 25);
        verify(adminService).restoreSet("set-1", adminId);
        verify(adminService).restoreWord("w-1", adminId);
    }

    @Test
    void validatesNullRequestsAndHandlesOptionalQuestionBankServiceAndBackfill() throws Exception {
        assertThatThrownBy(() -> controller.addWordsToSet(new VocabularyAdminService.AddWordsToSetRequest(List.of("w-1"), " "), auth))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThatThrownBy(() -> controller.previewMerge(null))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controller.mergeWords(null, auth))
                .isInstanceOf(ResponseStatusException.class);

        // When questionBankVocabularyService is null
        assertThat(controller.getWordQuestions("w-1", 0, 20).items()).isEmpty();

        // When questionBankVocabularyService is injected
        QuestionBankVocabularyService qbVocab = mock(QuestionBankVocabularyService.class);
        Field field = VocabularyAdminController.class.getDeclaredField("questionBankVocabularyService");
        field.setAccessible(true);
        field.set(controller, qbVocab);
        var qbPage = new QuestionBankVocabularyService.PageResult<QuestionBankVocabularyService.LinkedQuestionDto>(List.of(), 0, 20, 0, 1);
        when(qbVocab.getVocabularyQuestions("w-1", 0, 20)).thenReturn(qbPage);
        assertThat(controller.getWordQuestions("w-1", 0, 20)).isSameAs(qbPage);

        // Backfill dryRun=true vs false, anonymous/exception auth fallback
        var report = new VocabularyExtractionService.BackfillReport(false, 5, 2, 10, 3, List.of(), List.of());
        when(extractionService.backfillExistingSources(true, 100, 0)).thenReturn(report);
        controller.backfillExistingSources(true, 100, 0, null);
        verify(adminService, never()).recordAdminAuditRequired(any(), any(), any(), any());

        Authentication anon = mock(Authentication.class);
        when(anon.isAuthenticated()).thenReturn(true);
        when(anon.getName()).thenReturn("anonymousUser");
        when(userAccountService.findManagedUser("broken@toeic.local")).thenThrow(new RuntimeException("db"));
        when(extractionService.backfillExistingSources(false, 50, 10)).thenReturn(report);

        controller.backfillExistingSources(false, 50, 10, anon);
        verify(adminService).recordAdminAuditRequired(eq(null), eq("VOCAB_EXTRACTION_BACKFILL"), eq(null), any());
    }
}

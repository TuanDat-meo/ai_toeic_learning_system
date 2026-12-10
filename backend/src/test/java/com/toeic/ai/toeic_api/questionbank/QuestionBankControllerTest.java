package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.web.multipart.MultipartFile;

class QuestionBankControllerTest {

    @Test
    void delegatesAllEndpointsAndResolvesAdminIdSafely() {
        QuestionBankService qbService = mock(QuestionBankService.class);
        UserAccountService userAccountService = mock(UserAccountService.class);
        QuestionBankController oneArg = new QuestionBankController(qbService);
        QuestionBankController controller = new QuestionBankController(qbService, userAccountService);

        UUID adminId = UUID.randomUUID();
        Authentication auth = mock(Authentication.class);
        when(auth.getName()).thenReturn("admin@toeic.local");
        when(userAccountService.findManagedUser("admin@toeic.local"))
                .thenReturn(new ManagedUser(adminId, "admin@toeic.local", "Admin", "ADMIN", "ACTIVE", Instant.now()));

        oneArg.listQuestions(null, null, null, null, false, false, null);
        verify(qbService).listQuestions();
        oneArg.listQuestions("MANUAL", null, null, null, false, false, null);
        verify(qbService).listQuestions("MANUAL", null, null, null, false, false, null);

        var req = mock(QuestionBankQuestionRequest.class);
        controller.createQuestion(req, auth);
        verify(qbService).createQuestion(req, adminId);

        MultipartFile file = mock(MultipartFile.class);
        controller.uploadMedia(file);
        verify(qbService).uploadMedia(file);

        controller.updateQuestion(1L, req, auth);
        verify(qbService).updateQuestion(1L, req, adminId);

        controller.createNewVersion(1L, req, auth);
        verify(qbService).createNewVersion(1L, req, adminId);

        controller.approveQuestion(1L, auth);
        controller.rejectQuestion(1L, auth);
        controller.unapproveQuestion(1L, auth);
        verify(qbService).approveQuestion(1L, adminId);
        verify(qbService).rejectQuestion(1L, adminId);
        verify(qbService).unapproveQuestion(1L, adminId);

        controller.bulkApprove(null, auth);
        controller.bulkReject(new QuestionBankController.BulkIdsRequest(List.of(1L)), auth);
        controller.bulkUnapprove(null, auth);
        controller.approveBySource(new QuestionBankController.ApproveBySourceRequest("READING_CARD", "r1"), auth);
        controller.backfillHashes(true, auth);
        controller.previewLegacyGroups();
        var stimReq = mock(QuestionBankService.StimulusUpdateRequest.class);
        controller.updateStimulus(2L, stimReq, auth);
        controller.deleteQuestion(1L, auth);
        controller.deleteQuestions(List.of(1L, 2L), auth);

        verify(qbService).bulkApprove(null, adminId);
        verify(qbService).bulkReject(List.of(1L), adminId);
        verify(qbService).bulkUnapprove(null, adminId);
        verify(qbService).approveBySource("READING_CARD", "r1", adminId);
        verify(qbService).backfillContentHashes(true, adminId);
        verify(qbService).previewLegacyGroupBackfill();
        verify(qbService).updateStimulus(2L, stimReq, adminId);
        verify(qbService).deleteQuestion(1L, adminId);
        verify(qbService).deleteQuestions(List.of(1L, 2L), adminId);

        when(auth.getName()).thenReturn("broken@toeic.local");
        when(userAccountService.findManagedUser("broken@toeic.local")).thenThrow(new RuntimeException("err"));
        controller.approveQuestion(9L, auth);
        verify(qbService).approveQuestion(eq(9L), eq(null));
        assertThat(controller).isNotNull();
    }
}


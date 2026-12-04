package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import com.toeic.ai.toeic_api.audit.AuditLogService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;

class QuestionBankServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final QuestionBankService questionBankService = new QuestionBankService(jdbc);

    @Test
    void rejectsQuestionWhenCorrectAnswerDoesNotMatchAnOption() {
        QuestionBankQuestionRequest request = new QuestionBankQuestionRequest(
                null,
                "Part 5",
                "Choose the correct answer.",
                null,
                null,
                null,
                List.of(
                        new QuestionBankOption("A", "First answer", false),
                        new QuestionBankOption("B", "Second answer", false)),
                "C",
                "Grammar (Ngữ pháp)",
                "650-750",
                "Explanation",
                "DRAFT");

        assertThatThrownBy(() -> questionBankService.createQuestion(request))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(exception -> assertThat(((ResponseStatusException) exception).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
        verifyNoInteractions(jdbc);
    }

    @Test
    void refusesToSoftDeleteQuestionUsedByPublishedTestOrAttempt() {
        long questionId = 42L;
        when(jdbc.queryForObject(
                contains("toeic_question_bank WHERE id = ? AND deleted_at IS NULL"),
                eq(Boolean.class), eq(questionId))).thenReturn(true);
        when(jdbc.queryForObject(
                contains("SELECT 1 FROM mock_test_question_links l"),
                eq(Boolean.class), eq(questionId), eq(questionId), eq(questionId))).thenReturn(true);

        assertThatThrownBy(() -> questionBankService.deleteQuestion(questionId, null))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(exception -> assertThat(((ResponseStatusException) exception).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));

        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void bulkUnapproveFailsClosedWhenAuditWriteFailsAndIsTransactional() throws Exception {
        AuditLogService audit = mock(AuditLogService.class);
        QuestionBankService auditedService = new QuestionBankService(jdbc, audit);
        long questionId = 7L;
        UUID adminId = UUID.randomUUID();
        when(jdbc.queryForList(anyString(), eq(questionId))).thenReturn(List.of());
        doThrow(new IllegalStateException("audit unavailable"))
                .when(audit).record(eq(adminId), eq("QB_QUESTIONS_BULK_UNAPPROVE"), eq("QUESTION_BANK"),
                        any(), anyString(), any());

        assertThatThrownBy(() -> auditedService.bulkReject(List.of(questionId), adminId))
                .isInstanceOf(IllegalStateException.class);
        assertThat(QuestionBankService.class.getMethod("bulkReject", List.class, UUID.class)
                .isAnnotationPresent(Transactional.class)).isTrue();
    }
}

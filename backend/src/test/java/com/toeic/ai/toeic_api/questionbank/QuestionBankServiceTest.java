package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.UUID;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;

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
                .when(audit).record(eq(adminId), eq("QB_QUESTIONS_BULK_REJECT"), eq("QUESTION_BANK"),
                        any(), anyString(), any());

        assertThatThrownBy(() -> auditedService.bulkReject(List.of(questionId), adminId))
                .isInstanceOf(IllegalStateException.class);
        assertThat(QuestionBankService.class.getMethod("bulkReject", List.class, UUID.class)
                .isAnnotationPresent(Transactional.class)).isTrue();
    }

    @Test
    void singleApprovalRejectsQuestionWhenCorrectAnswerIsMissingFromOptions() {
        long questionId = 15L;
        when(jdbc.queryForList(contains("FOR UPDATE"), eq(questionId)))
                .thenReturn(List.of(Map.of("id", questionId)));
        when(jdbc.queryForList(contains("LEFT JOIN question_bank_stimuli"), eq(questionId)))
                .thenReturn(List.of(approvalDetails("C")));

        assertThatThrownBy(() -> questionBankService.approveQuestion(questionId, UUID.randomUUID()))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(exception -> {
                    ResponseStatusException response = (ResponseStatusException) exception;
                    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(response.getReason()).contains("Đáp án đúng không nằm trong options");
                });

        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void approvalValidationRejectsNonCurrentOrOrphanedAndMalformedQuestionContent() {
        assertApprovalRejected(101L, Map.of("is_current", false));
        assertApprovalRejected(102L, Map.of("source_status", "ORPHANED"));
        assertApprovalRejected(103L, Map.of("options_json", ""));
        assertApprovalRejected(104L, Map.of("options_json", "{broken"));
        assertApprovalRejected(105L, Map.of("options_json", "[]"));
    }

    private void assertApprovalRejected(long id, Map<String, Object> overrides) {
        Map<String, Object> details = new HashMap<>(approvalDetails("A"));
        details.putAll(overrides);
        when(jdbc.queryForList(contains("FOR UPDATE"), eq(id))).thenReturn(List.of(Map.of("id", id)));
        when(jdbc.queryForList(contains("LEFT JOIN question_bank_stimuli"), eq(id)))
                .thenReturn(List.of(details));

        assertThatThrownBy(() -> questionBankService.approveQuestion(id, UUID.randomUUID()))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> {
                    ResponseStatusException response = (ResponseStatusException) error;
                    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(response.getReason()).isNotBlank();
                });
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void bulkApprovalReturnsFailureForInvalidQuestionWithoutUpdatingIt() {
        AuditLogService audit = mock(AuditLogService.class);
        QuestionBankService auditedService = new QuestionBankService(jdbc, audit);
        long questionId = 16L;
        UUID adminId = UUID.randomUUID();
        when(jdbc.queryForList(contains("FOR UPDATE"), eq(questionId)))
                .thenReturn(List.of(Map.of(
                        "approval_status", "DRAFT",
                        "is_current", true,
                        "source_status", "ACTIVE")));
        when(jdbc.queryForList(contains("LEFT JOIN question_bank_stimuli"), eq(questionId)))
                .thenReturn(List.of(approvalDetails("C")));

        QuestionBankService.BulkActionResult result = auditedService.bulkApprove(List.of(questionId), adminId);

        assertThat(result.successCount()).isZero();
        assertThat(result.failedCount()).isEqualTo(1);
        assertThat(result.items()).singleElement().satisfies(item -> {
            assertThat(item.status()).isEqualTo("FAILED");
            assertThat(item.reason()).contains("Đáp án đúng không nằm trong options");
        });
        verify(jdbc, never()).update(anyString(), any(Object[].class));
        verify(audit).record(eq(adminId), eq("QB_QUESTIONS_BULK_APPROVE"), eq("QUESTION_BANK"),
                any(), anyString(), any());
    }

    private static Map<String, Object> approvalDetails(String correctAnswer) {
        return Map.ofEntries(
                Map.entry("part", "PART_5"),
                Map.entry("question_text", "Choose the best answer."),
                Map.entry("passage", ""),
                Map.entry("effective_audio_url", ""),
                Map.entry("effective_image_url", ""),
                Map.entry("effective_transcript", ""),
                Map.entry("options_json", "{\"A\":\"First answer\",\"B\":\"Second answer\"}"),
                Map.entry("correct_answer", correctAnswer),
                Map.entry("difficulty", "650-750"),
                Map.entry("content_hash", ""),
                Map.entry("is_current", true),
                Map.entry("source_status", "ACTIVE"));
    }

    @Test
    void auditsMissingPartOneMediaAndMockTestAudioIdentityMismatches() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        QuestionBankService service = new QuestionBankService(jdbc);
        Map<String, Object> missingMedia = Map.of(
                "id", 11L, "origin", "ETS", "part", "PART_1", "question_text", "A photo",
                "correct_answer", "A", "audio_url", "https://media.test/part1.mp3",
                "image_url", "", "approval_status", "APPROVED", "status_reason", "");
        Map<String, Object> mismatchedMock = Map.of(
                "id", 12L, "origin", "MOCK_TEST", "part", "PART_5", "question_text", "Different question",
                "correct_answer", "B", "audio_url", "https://media.test/shared-audio.mp3",
                "image_url", "", "approval_status", "APPROVED", "status_reason", "");
        Map<String, Object> listening = Map.of(
                "id", 20L, "question_text", "Original listening question", "correct_answer", "A",
                "audio_url", "https://media.test/shared-audio.mp3", "image_url", "");
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenAnswer(invocation ->
                invocation.<String>getArgument(0).contains("SELECT q.id")
                        ? List.of(missingMedia, mismatchedMock)
                        : List.of(listening));
        when(jdbc.queryForList(contains("SELECT id, question_text"))).thenReturn(List.of(listening));
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class))).thenReturn(false);

        var result = service.auditMedia(true, null, "https://media.test", false, UUID.randomUUID());

        assertThat(result.dryRun()).isTrue();
        assertThat(result.scanned()).isEqualTo(2);
        assertThat(result.missingCount()).isEqualTo(1);
        assertThat(result.mismatchCount()).isEqualTo(1);
        assertThat(result.demotedCount()).isEqualTo(2);
        assertThat(result.items()).extracting(QuestionBankService.MediaAuditItem::issueType)
                .containsExactly("MISSING_MEDIA", "SUSPECTED_MISMATCH_MEDIA");
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void appliesMediaAuditDemotionButKeepsLockedApprovedQuestions() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        AuditLogService audit = mock(AuditLogService.class);
        QuestionBankService service = new QuestionBankService(jdbc, audit);
        Map<String, Object> demotable = Map.of(
                "id", 31L, "origin", "ETS", "part", "PART_1", "question_text", "A photo",
                "correct_answer", "A", "audio_url", "", "image_url", "", "approval_status", "APPROVED");
        Map<String, Object> locked = Map.of(
                "id", 32L, "origin", "ETS", "part", "PART_2", "question_text", "A response",
                "correct_answer", "A", "audio_url", "", "image_url", "", "approval_status", "APPROVED");
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenAnswer(invocation ->
                invocation.<String>getArgument(0).contains("SELECT q.id")
                        ? List.of(demotable, locked) : List.of());
        when(jdbc.queryForList(contains("SELECT id, question_text"))).thenReturn(List.of());
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class))).thenReturn(false, true);
        UUID adminId = UUID.randomUUID();

        var result = service.auditMedia(false, " ets ", "https://media.test", false, adminId);

        assertThat(result.dryRun()).isFalse();
        assertThat(result.missingCount()).isEqualTo(2);
        assertThat(result.demotedCount()).isEqualTo(1);
        assertThat(result.lockedWarningCount()).isEqualTo(1);
        assertThat(result.items()).extracting(QuestionBankService.MediaAuditItem::approvalStatusAfter)
                .containsExactly("DRAFT", "APPROVED");
        verify(jdbc).update(contains("approval_status = 'DRAFT'"), any(Object[].class));
        verify(jdbc, org.mockito.Mockito.times(2)).update(contains("status_reason = ?"), any(Object[].class));
        verify(audit).record(eq(adminId), eq("QB_MEDIA_AUDIT"), eq("QUESTION_BANK"),
                isNull(), anyString(), isNull());
    }

    @Test
    void probesRemoteMediaAndFallsBackToGetWhenHeadIsUnsupported() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            if ("HEAD".equals(exchange.getRequestMethod())) {
                int status = exchange.getRequestURI().getPath().equals("/fallback") ? 405 : 503;
                exchange.sendResponseHeaders(status, -1);
            } else {
                exchange.sendResponseHeaders(200, -1);
            }
            exchange.close();
        });
        server.start();
        try {
            int port = server.getAddress().getPort();
            JdbcTemplate jdbc = mock(JdbcTemplate.class);
            QuestionBankService service = new QuestionBankService(jdbc);
            Map<String, Object> fallback = Map.of(
                    "id", 41L, "origin", "ETS", "part", "PART_5", "question_text", "Fallback probe",
                    "correct_answer", "A", "audio_url", "http://127.0.0.1:" + port + "/fallback",
                    "image_url", "", "approval_status", "APPROVED");
            Map<String, Object> broken = Map.of(
                    "id", 42L, "origin", "ETS", "part", "PART_5", "question_text", "Broken probe",
                    "correct_answer", "A", "audio_url", "http://127.0.0.1:" + port + "/broken",
                    "image_url", "", "approval_status", "APPROVED");
            when(jdbc.queryForList(anyString(), any(Object[].class))).thenAnswer(invocation ->
                    invocation.<String>getArgument(0).contains("SELECT q.id")
                            ? List.of(fallback, broken) : List.of());
            when(jdbc.queryForList(contains("SELECT id, question_text"))).thenReturn(List.of());
            when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class))).thenReturn(false);

            var result = service.auditMedia(true, null, null, true, UUID.randomUUID());

            assertThat(result.brokenCount()).isEqualTo(1);
            assertThat(result.items()).extracting(QuestionBankService.MediaAuditItem::issueType)
                    .containsExactly("BROKEN_MEDIA_URL");
            assertThat(result.items().getFirst().mediaUrl()).endsWith("/broken");
        } finally {
            server.stop(0);
        }
    }
}

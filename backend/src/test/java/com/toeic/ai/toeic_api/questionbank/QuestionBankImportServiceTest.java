package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.toeic.ai.toeic_api.audit.AuditLogService;
import com.toeic.ai.toeic_api.contentimport.ContentType;
import com.toeic.ai.toeic_api.contentimport.ImportFileParser;
import com.toeic.ai.toeic_api.contentimport.ParsedImportRow;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

class QuestionBankImportServiceTest {
    private ImportFileParser parser;
    private QuestionBankAggregationService aggregationService;
    private QuestionBankService qbService;
    private QuestionBankImportMediaService mediaService;
    private JdbcTemplate jdbc;
    private AuditLogService auditLogService;
    private QuestionBankImportService service;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final UUID adminId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        parser = mock(ImportFileParser.class);
        aggregationService = mock(QuestionBankAggregationService.class);
        qbService = mock(QuestionBankService.class);
        mediaService = mock(QuestionBankImportMediaService.class);
        jdbc = mock(JdbcTemplate.class);
        auditLogService = mock(AuditLogService.class);
        service = new QuestionBankImportService(parser, aggregationService, qbService, mediaService, jdbc, auditLogService);
    }

    @Test
    void importFileHandlesEmptyFileDuplicateKeysMetadataAndRejectedSyncRows() throws Exception {
        assertThatThrownBy(() -> service.importFile(null, true, adminId))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.importFile(new MockMultipartFile("file", "q.json", "application/json", new byte[0]), true, adminId))
                .isInstanceOf(IllegalArgumentException.class);

        MockMultipartFile file = new MockMultipartFile("file", "q.json", "application/json", "[{}]".getBytes());
        var row1 = new ParsedImportRow(1, objectMapper.readTree("""
                {"sourceQuestionKey":"Q1","part":"5","questionText":"Choose the best option.",
                 "options":["Opt A","Opt B","Opt C","Opt D"],"correctAnswer":"A",
                 "vocabList":[{"word":"invoice"}],"tags":["business","grammar"],
                 "sourcePage":"12","documentTitle":"ETS 2026"}
                """));
        var row2 = new ParsedImportRow(2, objectMapper.readTree("""
                {"sourceQuestionKey":"Q1","part":"5","questionText":"Duplicate key row."}
                """));
        var row3 = new ParsedImportRow(3, objectMapper.readTree("""
                {"sourceQuestionKey":"Q3","part":"5","questionText":"Bad options","options":["Only one"],"correctAnswer":"A"}
                """));
        when(parser.parse(file, ContentType.QUESTION)).thenReturn(List.of(row1, row2, row3));
        when(jdbc.queryForList(contains("WHERE content_hash = ?"), anyString())).thenReturn(List.of());

        var outcome = mock(QuestionBankAggregationService.SyncOutcome.class);
        when(outcome.createdCount()).thenReturn(1);
        when(outcome.skippedByReason()).thenReturn(Map.of("DUPLICATE", 0));
        when(outcome.rejectedTotal()).thenReturn(1);
        when(outcome.rejectedQuestions()).thenReturn(List.of(
                new QuestionBankAggregationService.RejectedQuestion("IMPORT_FILE", "src", "Q1", "CONFLICT")));
        when(outcome.syncedQuestionIds()).thenReturn(List.of(501L));
        when(aggregationService.syncInNewTx(eq("IMPORT_FILE"), anyString(), eq("q.json"), any()))
                .thenReturn(outcome);

        var report = service.importFile(file, false, adminId);
        assertThat(report.importedCount()).isEqualTo(1);
        assertThat(report.errorCount()).isEqualTo(3);
        verify(jdbc).update(contains("SET import_batch_id = ?"), any(), eq(501L));
    }

    @Test
    void rollbackBatchValidatesStatusAndSkipsLockedQuestions() {
        UUID batchId = UUID.randomUUID();
        when(jdbc.query(contains("FROM question_bank_import_batches WHERE id = ? FOR UPDATE"),
                org.mockito.ArgumentMatchers.<RowMapper<String>>any(), eq(batchId)))
                .thenReturn(List.of(), List.of("ROLLED_BACK"), List.of("DRY_RUN"), List.of("COMMITTED"));

        assertThatThrownBy(() -> service.rollbackBatch(batchId, adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        assertThat(service.rollbackBatch(batchId, adminId).deletedCount()).isZero();

        assertThatThrownBy(() -> service.rollbackBatch(batchId, adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        when(jdbc.query(contains("WHERE import_batch_id = ? AND deleted_at IS NULL"),
                org.mockito.ArgumentMatchers.<RowMapper<Long>>any(), eq(batchId)))
                .thenReturn(List.of(10L, 11L));
        when(jdbc.queryForObject(contains("SELECT count(DISTINCT asset_id)"), eq(Integer.class), eq(batchId))).thenReturn(0);
        when(jdbc.queryForObject(contains("FROM mock_test_question_links"), eq(Boolean.class), eq(10L))).thenReturn(false);
        when(jdbc.queryForObject(contains("FROM mock_test_question_links"), eq(Boolean.class), eq(11L))).thenReturn(false);
        when(qbService.isQuestionLocked(10L)).thenReturn(true);
        when(qbService.isQuestionLocked(11L)).thenReturn(false);

        var rb = service.rollbackBatch(batchId, adminId);
        assertThat(rb.skippedLockedCount()).isEqualTo(1);
        assertThat(rb.deletedCount()).isEqualTo(1);
        verify(auditLogService).record(eq(adminId), eq("QB_IMPORT_ROLLBACK"), eq("QUESTION_BANK_IMPORT_BATCH"), eq(batchId), anyString(), eq(null));
    }
}


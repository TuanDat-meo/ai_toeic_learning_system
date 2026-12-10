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

import com.toeic.ai.toeic_api.audit.AuditLogService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;

class QuestionBankConflictServiceTest {
    private JdbcTemplate jdbc;
    private QuestionBankService qbService;
    private AuditLogService auditLogService;
    private QuestionBankConflictService service;
    private final UUID adminId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        qbService = mock(QuestionBankService.class);
        auditLogService = mock(AuditLogService.class);
        service = new QuestionBankConflictService(jdbc, qbService, auditLogService);
    }

    @Test
    void reevaluateOpenConflictsClassifiesAllFalsePositivesAndRollbackWorks() {
        List<Map<String, Object>> rows = List.of(
                row(1L, 11L, 12L, "PART_5", "PART_5", "Same stem", "Same stem", "A", "B", "{\"A\":\"1\"}", "{\"A\":\"1\"}", "2026-01-01", null, null, null, null, null, null, null, null),
                row(2L, 21L, 22L, "PART_5", "PART_6", "Same", "Same", "A", "B", "{}", "{}", null, null, null, null, null, null, null, null, null),
                row(3L, 31L, 32L, "PART_5", "PART_5", "Stem A", "Stem B", "A", "B", "{}", "{}", null, null, null, null, null, null, null, null, null),
                row(4L, 41L, 42L, "PART_6", "PART_6", "Same", "Same", "A", "B", "{}", "{}", null, null, "Passage A", "Passage B", null, null, null, null, null),
                row(5L, 51L, 52L, "PART_1", "PART_1", "Same", "Same", "A", "B", "{}", "{}", null, null, null, null, "audio1.mp3", "audio2.mp3", "img1.jpg", "img1.jpg", null),
                row(6L, 61L, 62L, "PART_1", "PART_1", "Same", "Same", "A", "B", "{}", "{}", null, null, null, null, "audio1.mp3", "audio1.mp3", "img1.jpg", "img2.jpg", null),
                row(7L, 71L, 72L, "PART_5", "PART_5", "Same", "Same", "A", "A", "{\"A\":\"1\"}", "{\"A\":\"1\"}", null, null, null, null, null, null, null, null, null),
                row(8L, 81L, 82L, "PART_5", "PART_5", "Real", "Real", "A", "B", "{\"A\":\"1\",\"B\":\"2\"}", "{\"A\":\"1\",\"B\":\"2\"}", null, null, null, null, null, null, null, null, null)
        );
        when(jdbc.queryForList(contains("FROM question_bank_conflicts c"))).thenReturn(rows);

        var applyResult = service.reevaluateOpenConflicts(false, adminId);
        assertThat(applyResult.scannedCount()).isEqualTo(8);
        assertThat(applyResult.dismissedCount()).isEqualTo(7);
        assertThat(applyResult.keptCount()).isEqualTo(1);
        assertThat(applyResult.candidates().stream().map(QuestionBankConflictService.ReevaluationCandidate::reason).toList())
                .containsExactly(
                        "QUESTION_DELETED", "DIFFERENT_PART", "DIFFERENT_STEM",
                        "DIFFERENT_CONTEXT", "DIFFERENT_AUDIO", "DIFFERENT_IMAGE", "NO_LONGER_CONFLICTING");
        verify(auditLogService).record(eq(adminId), eq("QB_CONFLICT_REEVALUATE"), eq("QUESTION_BANK_CONFLICT"), any(), anyString(), eq(null));

        assertThatThrownBy(() -> service.rollbackReevaluation(" ", adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        when(jdbc.queryForList(contains("WHERE status = 'AUTO_DISMISSED'"), eq("missing"))).thenReturn(List.of());
        assertThatThrownBy(() -> service.rollbackReevaluation("missing", adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        when(jdbc.queryForList(contains("WHERE status = 'AUTO_DISMISSED'"), eq("batch-1")))
                .thenReturn(List.of(Map.of("id", 1L, "question_id_a", 11L, "question_id_b", 12L)));
        when(jdbc.update(contains("SET status = 'OPEN'"), eq("batch-1"))).thenReturn(1);
        var rb = service.rollbackReevaluation("batch-1", adminId);
        assertThat(rb.reopenedCount()).isEqualTo(1);
    }

    @Test
    void resolveValidatesRequestsLocksAndStatuses() {
        assertThatThrownBy(() -> service.resolve(1L, null, adminId))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.resolve(1L, new QuestionBankConflictService.ResolutionRequest("MERGE", 10L, " ", null), adminId))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.resolve(1L, new QuestionBankConflictService.ResolutionRequest("INVALID", 10L, "note", null), adminId))
                .isInstanceOf(ResponseStatusException.class);

        when(jdbc.queryForMap(contains("FROM question_bank_conflicts WHERE id = ?"), eq(1L)))
                .thenReturn(Map.of("question_id_a", 10L, "question_id_b", 20L, "status", "RESOLVED"));
        when(jdbc.query(contains("FROM question_bank_conflicts c"), org.mockito.ArgumentMatchers.<RowMapper<Object>>any()))
                .thenReturn(List.of());
        assertThatThrownBy(() -> service.resolve(1L, new QuestionBankConflictService.ResolutionRequest("MERGE", 10L, "note", null), adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        when(jdbc.queryForMap(contains("FROM question_bank_conflicts WHERE id = ?"), eq(2L)))
                .thenReturn(Map.of("question_id_a", 10L, "question_id_b", 20L, "status", "OPEN"));
        assertThatThrownBy(() -> service.resolve(2L, new QuestionBankConflictService.ResolutionRequest("MERGE", 99L, "note", null), adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        when(qbService.isQuestionLocked(10L)).thenReturn(true);
        when(qbService.isQuestionLocked(20L)).thenReturn(true);
        assertThatThrownBy(() -> service.resolve(2L, new QuestionBankConflictService.ResolutionRequest("MERGE", 10L, "note", null), adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        when(qbService.isQuestionLocked(20L)).thenReturn(false);
        assertThatThrownBy(() -> service.resolve(2L, new QuestionBankConflictService.ResolutionRequest("MERGE", 20L, "note", null), adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
    }

    private static Map<String, Object> row(
            long id, long a, long b, String partA, String partB, String textA, String textB,
            String ansA, String ansB, String optsA, String optsB, String delA, String delB,
            String passA, String passB, String audA, String audB, String imgA, String imgB, String txA) {
        Map<String, Object> m = new HashMap<>();
        m.put("conflict_id", id);
        m.put("question_id_a", a);
        m.put("question_id_b", b);
        m.put("part_a", partA);
        m.put("part_b", partB);
        m.put("text_a", textA);
        m.put("text_b", textB);
        m.put("ans_a", ansA);
        m.put("ans_b", ansB);
        m.put("opts_a", optsA);
        m.put("opts_b", optsB);
        m.put("del_a", delA);
        m.put("del_b", delB);
        m.put("passage_a", passA);
        m.put("passage_b", passB);
        m.put("transcript_a", txA);
        m.put("transcript_b", txA);
        m.put("audio_a", audA);
        m.put("audio_b", audB);
        m.put("image_a", imgA);
        m.put("image_b", imgB);
        return m;
    }
}


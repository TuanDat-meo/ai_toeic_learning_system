package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.toeic.ai.toeic_api.audit.AuditLogService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;

class QuestionBankAdminServiceTest {
    private JdbcTemplate jdbc;
    private QuestionBankService qbService;
    private AuditLogService auditLogService;
    private QuestionBankAdminService service;
    private final UUID adminId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        qbService = mock(QuestionBankService.class);
        auditLogService = mock(AuditLogService.class);
        service = new QuestionBankAdminService(jdbc, qbService, auditLogService);
    }

    @Test
    void loadsSyncStatusStimulusDetailAndValidatesEmptyBulkLists() {
        when(jdbc.queryForMap(contains("AS total_questions"))).thenReturn(Map.of(
                "total_questions", 10L,
                "orphaned_count", 1L,
                "missing_difficulty_count", 2L,
                "conflict_count", 3L));
        when(jdbc.queryForList(contains("AS key, count(*) AS value")))
                .thenReturn(List.of(Map.of("key", "MANUAL", "value", 10L)));

        var sync = service.getSyncStatus();
        assertThat(sync.totalQuestions()).isEqualTo(10L);
        assertThat(sync.byOrigin()).containsEntry("MANUAL", 10L);

        when(jdbc.query(contains("FROM question_bank_stimuli s"), org.mockito.ArgumentMatchers.<RowMapper<Object>>any(), eq(99L)))
                .thenReturn(List.of());
        assertThatThrownBy(() -> service.getStimulusDetail(99L))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        var summary = mock(QuestionBankAdminService.StimulusGroupSummaryDto.class);
        when(jdbc.query(contains("FROM question_bank_stimuli s"), org.mockito.ArgumentMatchers.<RowMapper<Object>>any(), eq(10L)))
                .thenReturn(List.of(summary));
        when(jdbc.query(contains("WHERE q.stimulus_id = ?"), org.mockito.ArgumentMatchers.<RowMapper<Object>>any(), eq(10L)))
                .thenReturn(List.of());
        assertThat(service.getStimulusDetail(10L).stimulus()).isSameAs(summary);

        assertThatThrownBy(() -> service.softDeleteDuplicateQuestions(List.of(), adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        assertThatThrownBy(() -> service.restoreQuestions(null, adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void excludesDuplicatePairsAndRequiresAuditForAdminActions() {
        service.excludeDuplicatePair(20L, 10L, "hash-1", adminId);
        verify(jdbc).update(contains("INSERT INTO question_bank_duplicate_exclusions"), eq(10L), eq(20L), eq("hash-1"), eq(adminId));
        verify(auditLogService).record(eq(adminId), eq("QB_DUPLICATE_EXCLUDE"), eq("QUESTION_BANK"), any(), any(), eq(null));

        var restoreRes = service.restoreQuestions(List.of(1L), adminId);
        assertThat(restoreRes).isNotNull();
    }
}


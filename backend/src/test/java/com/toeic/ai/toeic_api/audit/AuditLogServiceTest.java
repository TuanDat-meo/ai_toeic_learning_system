package com.toeic.ai.toeic_api.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class AuditLogServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final AuditLogService service = new AuditLogService(jdbc);

    @Test
    void recordsBasicAndDetailedEntriesWithNullsNormalized() {
        UUID actor = UUID.randomUUID();
        UUID entity = UUID.randomUUID();

        service.record(actor, "UPDATE", "PROFILE", entity, null, null);
        service.recordWithDetails(actor, "REJECT", "IMPORT", entity, null, null, null, "");

        verify(jdbc).update(anyString(), eq(actor), eq("UPDATE"), eq("PROFILE"), eq(entity), eq(null), eq(""));
        verify(jdbc).update(org.mockito.ArgumentMatchers.contains("'category', ?"), eq(actor), eq("REJECT"),
                eq("IMPORT"), eq(entity), eq(""), eq(""), eq(""), eq(""));
    }

    @Test
    void clampsRequestedHistoryLimitsToDatabaseSafeRange() {
        UUID userId = UUID.randomUUID();
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<AuditLogService.AuditLogEntry>>any(),
                eq(userId), eq(1))).thenReturn(List.of());
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<AuditLogService.AuditLogEntry>>any(),
                eq(userId), eq(50))).thenReturn(List.of());
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<AuditLogService.AuditLogEntry>>any(),
                eq(userId), eq(100))).thenReturn(List.of());

        assertThat(service.listForUser(userId, -1)).isEmpty();
        assertThat(service.listForUser(userId, 50)).isEmpty();
        assertThat(service.listForUser(userId, 500)).isEmpty();
        verify(jdbc).query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<AuditLogService.AuditLogEntry>>any(), eq(userId), eq(1));
        verify(jdbc).query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<AuditLogService.AuditLogEntry>>any(), eq(userId), eq(50));
        verify(jdbc).query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<AuditLogService.AuditLogEntry>>any(), eq(userId), eq(100));
    }
}

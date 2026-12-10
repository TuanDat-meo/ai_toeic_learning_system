package com.toeic.ai.toeic_api.audit;

import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class AuditLogServiceTest {

    @Test
    void recordHandlesNonNullAndNullIpAddress() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        AuditLogService service = new AuditLogService(jdbcTemplate);
        UUID userId = UUID.randomUUID();
        UUID entityId = UUID.randomUUID();

        service.record(userId, "LOGIN", "USER", entityId, "User logged in", "127.0.0.1");
        service.record(userId, "LOGOUT", "USER", entityId, "User logged out", null);

        verify(jdbcTemplate).update(anyString(), eq(userId), eq("LOGIN"), eq("USER"), eq(entityId),
                eq("User logged in"), eq("127.0.0.1"));
        verify(jdbcTemplate).update(anyString(), eq(userId), eq("LOGOUT"), eq("USER"), eq(entityId),
                eq("User logged out"), eq(""));
    }

    @Test
    void recordWithDetailsNormalizesNullFieldsAndPreservesNonNullFields() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        AuditLogService service = new AuditLogService(jdbcTemplate);
        UUID userId = UUID.randomUUID();
        UUID entityId = UUID.randomUUID();

        service.recordWithDetails(userId, "BAN_USER", "USER", entityId,
                "Banned account", "MODERATION", "Spam", "10.0.0.1");
        service.recordWithDetails(userId, "UNBAN_USER", "USER", entityId,
                null, null, null, null);

        verify(jdbcTemplate).update(anyString(), eq(userId), eq("BAN_USER"), eq("USER"), eq(entityId),
                eq("Banned account"), eq("MODERATION"), eq("Spam"), eq("10.0.0.1"));
        verify(jdbcTemplate).update(anyString(), eq(userId), eq("UNBAN_USER"), eq("USER"), eq(entityId),
                eq(""), eq(""), eq(""), eq(""));
    }

    @Test
    @SuppressWarnings("unchecked")
    void listForUserClampsLimitAndMapsAuditLogEntries() throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        AuditLogService service = new AuditLogService(jdbcTemplate);

        UUID userId = UUID.randomUUID();
        UUID logId = UUID.randomUUID();
        UUID entityId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-04-10T08:30:00Z");

        ResultSet rs = mock(ResultSet.class);
        when(rs.getObject("id", UUID.class)).thenReturn(logId);
        when(rs.getString("action")).thenReturn("UPDATE_PROFILE");
        when(rs.getString("entity_type")).thenReturn("USER");
        when(rs.getObject("entity_id", UUID.class)).thenReturn(entityId);
        when(rs.getString("summary")).thenReturn("Updated display name");
        when(rs.getTimestamp("created_at")).thenReturn(Timestamp.from(createdAt));

        when(jdbcTemplate.query(anyString(), any(RowMapper.class), any(), any()))
                .thenAnswer(invocation -> {
                    RowMapper<AuditLogService.AuditLogEntry> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(rs, 0));
                });

        List<AuditLogService.AuditLogEntry> minClamped = service.listForUser(userId, 0);
        List<AuditLogService.AuditLogEntry> maxClamped = service.listForUser(userId, 500);

        verify(jdbcTemplate).query(anyString(), any(RowMapper.class), eq(userId), eq(1));
        verify(jdbcTemplate).query(anyString(), any(RowMapper.class), eq(userId), eq(100));

        assertThat(minClamped).hasSize(1);
        assertThat(maxClamped).hasSize(1);
        AuditLogService.AuditLogEntry entry = minClamped.get(0);
        assertThat(entry.id()).isEqualTo(logId);
        assertThat(entry.action()).isEqualTo("UPDATE_PROFILE");
        assertThat(entry.entityType()).isEqualTo("USER");
        assertThat(entry.entityId()).isEqualTo(entityId);
        assertThat(entry.summary()).isEqualTo("Updated display name");
        assertThat(entry.createdAt()).isEqualTo(createdAt);
    }
}

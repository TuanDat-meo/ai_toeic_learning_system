package com.toeic.ai.toeic_api.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;

class EntitlementServiceUnitTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final EntitlementService service = new EntitlementService(jdbc);

    @Test
    void enforcesQuotaInAssertCanUseAndSupportsMonthAndPlanTermPeriodsAndIdempotentConsume() {
        UUID userId = UUID.randomUUID();
        UUID subId = UUID.randomUUID();
        Instant start = Instant.parse("2026-05-01T00:00:00Z");

        // listUsage: no active subscription -> 403
        when(jdbc.query(contains("SELECT id, entitlements_snapshot"), ArgumentMatchers.<RowMapper<Object>>any(), eq(userId)))
                .thenReturn(List.of());
        assertThatThrownBy(() -> service.listUsage(userId))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("403");

        // listUsage: malformed JSON snapshot -> SQLException
        when(jdbc.query(contains("SELECT id, entitlements_snapshot"), ArgumentMatchers.<RowMapper<Object>>any(), eq(userId)))
                .thenAnswer(inv -> {
                    RowMapper<?> rm = inv.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(subId);
                    when(rs.getString("entitlements_snapshot")).thenReturn("not-json");
                    return List.of(rm.mapRow(rs, 0));
                });
        assertThatThrownBy(() -> service.listUsage(userId)).isInstanceOf(SQLException.class);

        // assertCanUse with MONTH period: quota exceeded -> 429
        when(jdbc.query(contains("SELECT s.id, s.entitlements_snapshot"), ArgumentMatchers.<RowMapper<Object>>any(), eq(userId)))
                .thenAnswer(inv -> {
                    RowMapper<?> rm = inv.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(subId);
                    when(rs.getString("entitlements_snapshot"))
                            .thenReturn("{\"AI_ASSISTANT\":{\"enabled\":true,\"limit\":5,\"unit\":\"requests\",\"period\":\"MONTH\",\"config\":{}}}");
                    when(rs.getTimestamp("start_at")).thenReturn(Timestamp.from(start));
                    when(rs.getTimestamp("end_at")).thenReturn(null);
                    return List.of(rm.mapRow(rs, 0));
                });
        when(jdbc.query(contains("FROM learning_feature_catalog WHERE feature_key=?"),
                ArgumentMatchers.<RowMapper<Object>>any(), eq("AI_ASSISTANT")))
                .thenAnswer(inv -> {
                    RowMapper<?> rm = inv.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getString("lifecycle_status")).thenReturn("AVAILABLE");
                    when(rs.getString("control_type")).thenReturn("METERED");
                    when(rs.getString("parent_feature_key")).thenReturn(null);
                    return List.of(rm.mapRow(rs, 0));
                });
        when(jdbc.query(contains("SELECT usage_count FROM feature_usage"), ArgumentMatchers.<ResultSetExtractor<Long>>any(),
                eq(subId), eq("AI_ASSISTANT"), any(Timestamp.class)))
                .thenReturn(5L, 3L);

        assertThatThrownBy(() -> service.assertCanUse(userId, "AI_ASSISTANT"))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("429");
        service.assertCanUse(userId, "AI_ASSISTANT");

        // consumeUse idempotent retry (newOperation == 0) with PLAN_TERM & null end_at
        when(jdbc.query(contains("SELECT s.id, s.entitlements_snapshot"), ArgumentMatchers.<RowMapper<Object>>any(), eq(userId)))
                .thenAnswer(inv -> {
                    RowMapper<?> rm = inv.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(subId);
                    when(rs.getString("entitlements_snapshot"))
                            .thenReturn("{\"AI_ASSISTANT\":{\"enabled\":true,\"limit\":5,\"unit\":\"requests\",\"period\":\"PLAN_TERM\",\"config\":{}}}");
                    when(rs.getTimestamp("start_at")).thenReturn(Timestamp.from(start));
                    when(rs.getTimestamp("end_at")).thenReturn(null);
                    return List.of(rm.mapRow(rs, 0));
                });
        when(jdbc.update(contains("INSERT INTO feature_usage_operations"), any(Object[].class))).thenReturn(0);
        when(jdbc.query(contains("SELECT usage_count FROM feature_usage"), ArgumentMatchers.<ResultSetExtractor<Long>>any(),
                eq(subId), eq("AI_ASSISTANT"), any(Timestamp.class)))
                .thenReturn(2L);
        assertThat(service.consumeUse(userId, "AI_ASSISTANT", UUID.randomUUID())).isEqualTo(2L);

        // Missing period/unit on METERED feature -> 403
        when(jdbc.query(contains("SELECT s.id, s.entitlements_snapshot"), ArgumentMatchers.<RowMapper<Object>>any(), eq(userId)))
                .thenAnswer(inv -> {
                    RowMapper<?> rm = inv.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(subId);
                    when(rs.getString("entitlements_snapshot"))
                            .thenReturn("{\"AI_ASSISTANT\":{\"enabled\":true,\"limit\":5,\"unit\":null,\"period\":null,\"config\":{}}}");
                    when(rs.getTimestamp("start_at")).thenReturn(Timestamp.from(start));
                    when(rs.getTimestamp("end_at")).thenReturn(null);
                    return List.of(rm.mapRow(rs, 0));
                });
        assertThatThrownBy(() -> service.assertCanUse(userId, "AI_ASSISTANT"))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("403");
    }
}


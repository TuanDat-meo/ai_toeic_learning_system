package com.toeic.ai.toeic_api.aireview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.toeic.ai.toeic_api.audit.AuditLogService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class AiReviewServiceTest {
    @Mock
    private JdbcTemplate jdbc;

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private AiContentPublishService publishService;

    @InjectMocks
    private AiReviewService aiReviewService;

    @Test
    void approvesPendingContentPublishesToLearningBankAndAuditsDecision() {
        UUID contentId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        Instant reviewedAt = Instant.now();
        Map<String, Object> payload = Map.of(
                "question", "Test?",
                "options", Map.of("A", "1", "B", "2"),
                "correctAnswer", "A");
        AiReviewService.ReviewItem item = new AiReviewService.ReviewItem(
                contentId, "QUESTION", payload, AiReviewStatus.APPROVED,
                "GENERATE_QUESTION", "test-model", reviewedAt, reviewedAt,
                "Admin TOEIC", null, null, null);
        AiContentPublishService.PublishedTarget target = new AiContentPublishService.PublishedTarget(
                "QUESTION_BANK", "42", "Ngân hàng câu hỏi (P5-000042)", "/admin/content/questions", "/admin/content/questions");

        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<AiReviewService.ReviewItem>>any(),
                eq(contentId))).thenReturn(List.of(item));
        when(publishService.publish(eq("QUESTION"), any(JsonNode.class), eq(adminId))).thenReturn(target);

        AiReviewService.ReviewItem result = aiReviewService.review(
                contentId, adminId, AiReviewDecision.APPROVE, "127.0.0.1");

        assertThat(result.status()).isEqualTo(AiReviewStatus.APPROVED);
        assertThat(result.publishedTarget()).isEqualTo(target);
        verify(publishService).publish(eq("QUESTION"), any(JsonNode.class), eq(adminId));
        verify(auditLogService).record(eq(adminId), eq("APPROVE_AI_CONTENT"), eq("AI_GENERATED_CONTENT"), eq(contentId),
                contains("duyệt"), eq("127.0.0.1"));
    }

    @Test
    void rejectsPendingContentWithReasonCategoryWithoutPublishing() {
        UUID contentId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        Instant reviewedAt = Instant.now();
        Map<String, Object> payload = Map.of("question", "Bad question?");
        AiReviewService.ReviewItem item = new AiReviewService.ReviewItem(
                contentId, "QUESTION", payload, AiReviewStatus.REJECTED,
                "GENERATE_QUESTION", "test-model", reviewedAt, reviewedAt,
                "Admin TOEIC", null, null, null);

        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<AiReviewService.ReviewItem>>any(),
                eq(contentId))).thenReturn(List.of(item));

        AiReviewService.ReviewItem result = aiReviewService.review(
                contentId, adminId, AiReviewDecision.REJECT,
                "Sai đáp án", "Đáp án B mới đúng ngữ pháp", "127.0.0.1");

        assertThat(result.status()).isEqualTo(AiReviewStatus.REJECTED);
        assertThat(result.reviewCategory()).isEqualTo("Sai đáp án");
        assertThat(result.reviewNote()).isEqualTo("Đáp án B mới đúng ngữ pháp");
        assertThat(result.publishedTarget()).isNull();
        verify(publishService, never()).publish(anyString(), any(), any());
        verify(auditLogService).recordWithDetails(
                eq(adminId), eq("REJECT_AI_CONTENT"), eq("AI_GENERATED_CONTENT"), eq(contentId),
                contains("Sai đáp án"), eq("Sai đáp án"), eq("Đáp án B mới đúng ngữ pháp"), eq("127.0.0.1"));
    }

    @Test
    void updatesPendingPayloadAndRecordsAudit() {
        UUID contentId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        Instant now = Instant.now();
        Map<String, Object> updatedPayload = Map.of("question", "Edited?");
        AiReviewService.ReviewItem item = new AiReviewService.ReviewItem(
                contentId, "QUESTION", updatedPayload, AiReviewStatus.PENDING,
                "GENERATE_QUESTION", "test-model", now, null, null, null, null, null);

        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<AiReviewService.ReviewItem>>any(),
                eq(contentId))).thenReturn(List.of(item));

        AiReviewService.ReviewItem result = aiReviewService.updatePayload(contentId, updatedPayload, adminId, "127.0.0.1");

        assertThat(result.payload()).isEqualTo(updatedPayload);
        verify(auditLogService).record(eq(adminId), eq("EDIT_AI_CONTENT"), eq("AI_GENERATED_CONTENT"), eq(contentId),
                contains("hiệu chỉnh"), eq("127.0.0.1"));
    }

    @Test
    void rejectsConcurrentDecisionWhenContentIsNoLongerPending() {
        UUID contentId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(0);
        when(jdbc.queryForObject(anyString(), eq(String.class), eq(contentId))).thenReturn("PASSED");

        assertThatThrownBy(() -> aiReviewService.review(contentId, adminId, AiReviewDecision.REJECT, "127.0.0.1"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(exception -> assertThat(((ResponseStatusException) exception).getStatusCode().value())
                        .isEqualTo(409));
        verify(publishService, never()).publish(anyString(), any(), any());
        verify(auditLogService, never()).record(eq(adminId), anyString(), anyString(), eq(contentId),
                anyString(), anyString());
    }

    @Test
    void returnsNotFoundWhenReviewingMissingContent() {
        UUID contentId = UUID.randomUUID();
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(0);
        when(jdbc.queryForObject(anyString(), eq(String.class), eq(contentId)))
                .thenThrow(new org.springframework.dao.EmptyResultDataAccessException(1));

        assertThatThrownBy(() -> aiReviewService.review(contentId, UUID.randomUUID(),
                AiReviewDecision.APPROVE, "127.0.0.1"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(exception -> assertThat(((ResponseStatusException) exception).getStatusCode().value())
                        .isEqualTo(404));
    }

    @Test
    void rejectsNullAndEmptyPayloadWithoutDatabaseOrAuditChanges() {
        UUID contentId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();

        assertThatThrownBy(() -> aiReviewService.updatePayload(contentId, null, adminId, "127.0.0.1"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(exception -> assertThat(((ResponseStatusException) exception).getStatusCode().value())
                        .isEqualTo(400));
        assertThatThrownBy(() -> aiReviewService.updatePayload(contentId, Map.of(), adminId, "127.0.0.1"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(exception -> assertThat(((ResponseStatusException) exception).getStatusCode().value())
                        .isEqualTo(400));

        verify(jdbc, never()).update(anyString(), any(Object[].class));
        verify(auditLogService, never()).record(any(), anyString(), anyString(), any(), anyString(), anyString());
    }

    @Test
    void appliesQueueStatusFiltersAndClampsRequestedLimits() {
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<AiReviewService.ReviewItem>>any(),
                org.mockito.ArgumentMatchers.anyInt())).thenReturn(List.of());
        when(jdbc.queryForObject(anyString(),
                org.mockito.ArgumentMatchers.<RowMapper<AiReviewService.Counts>>any()))
                        .thenReturn(new AiReviewService.Counts(2, 3, 4));

        var pending = aiReviewService.getQueue(AiReviewStatus.PENDING, 0);
        aiReviewService.getQueue(AiReviewStatus.APPROVED, 20);
        aiReviewService.getQueue(AiReviewStatus.REJECTED, 200);
        aiReviewService.getQueue(AiReviewStatus.ALL, 50);

        assertThat(pending.counts()).isEqualTo(new AiReviewService.Counts(2, 3, 4));
        verify(jdbc).query(contains("validation_status = 'PENDING'"),
                org.mockito.ArgumentMatchers.<RowMapper<AiReviewService.ReviewItem>>any(), eq(1));
        verify(jdbc).query(contains("validation_status = 'PASSED'"),
                org.mockito.ArgumentMatchers.<RowMapper<AiReviewService.ReviewItem>>any(), eq(20));
        verify(jdbc).query(contains("validation_status = 'REJECTED'"),
                org.mockito.ArgumentMatchers.<RowMapper<AiReviewService.ReviewItem>>any(), eq(100));
        verify(jdbc).query(contains("ORDER BY CASE"),
                org.mockito.ArgumentMatchers.<RowMapper<AiReviewService.ReviewItem>>any(), eq(50));
    }

    @Test
    void mapsAuditOverviewQueueItemsAndHandlesInvalidStatusesAndMissingReloads() throws Exception {
        UUID id = UUID.randomUUID();
        UUID entityId = UUID.randomUUID();
        Instant now = Instant.parse("2026-05-01T10:00:00Z");

        when(jdbc.queryForObject(contains("FROM ai_interactions"),
                org.mockito.ArgumentMatchers.<RowMapper<AiReviewService.InteractionStats>>any()))
                .thenAnswer(inv -> {
                    RowMapper<AiReviewService.InteractionStats> rm = inv.getArgument(1);
                    java.sql.ResultSet rs = org.mockito.Mockito.mock(java.sql.ResultSet.class);
                    when(rs.getInt("total")).thenReturn(10);
                    when(rs.getInt("success_count")).thenReturn(8);
                    when(rs.getInt("failed_count")).thenReturn(2);
                    when(rs.getInt("content_gen_count")).thenReturn(6);
                    when(rs.getInt("tutor_count")).thenReturn(4);
                    return rm.mapRow(rs, 0);
                });
        when(jdbc.query(contains("FROM audit_logs a"),
                org.mockito.ArgumentMatchers.<RowMapper<AiReviewService.AuditItem>>any(), eq(10)))
                .thenAnswer(inv -> {
                    RowMapper<AiReviewService.AuditItem> rm = inv.getArgument(1);
                    java.sql.ResultSet rs = org.mockito.Mockito.mock(java.sql.ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(id);
                    when(rs.getString("action")).thenReturn("REJECT_AI_CONTENT");
                    when(rs.getObject("entity_id", UUID.class)).thenReturn(entityId);
                    when(rs.getString("actor_name")).thenReturn("Admin");
                    when(rs.getString("summary")).thenReturn("Rejected");
                    when(rs.getString("category")).thenReturn("Accuracy");
                    when(rs.getString("reason")).thenReturn("Wrong key");
                    when(rs.getTimestamp("created_at")).thenReturn(java.sql.Timestamp.from(now));
                    return List.of(rm.mapRow(rs, 0));
                });
        when(jdbc.query(contains("AND action = 'REJECT_AI_CONTENT'"),
                org.mockito.ArgumentMatchers.<RowMapper<AiReviewService.RejectionBreakdown>>any()))
                .thenAnswer(inv -> {
                    RowMapper<AiReviewService.RejectionBreakdown> rm = inv.getArgument(1);
                    java.sql.ResultSet rs = org.mockito.Mockito.mock(java.sql.ResultSet.class);
                    when(rs.getString("category")).thenReturn("Accuracy");
                    when(rs.getInt("total")).thenReturn(3);
                    return List.of(rm.mapRow(rs, 0));
                });

        var overview = aiReviewService.getAuditOverview(10);
        assertThat(overview.stats().total()).isEqualTo(10);
        assertThat(overview.logs()).hasSize(1);
        assertThat(overview.rejectionBreakdown()).hasSize(1);

        // Queue RowMapper for PENDING, PASSED, REJECTED + invalid payload/status
        when(jdbc.query(contains("validation_status = 'PENDING'"),
                org.mockito.ArgumentMatchers.<RowMapper<AiReviewService.ReviewItem>>any(), eq(5)))
                .thenAnswer(inv -> {
                    RowMapper<AiReviewService.ReviewItem> rm = inv.getArgument(1);
                    java.sql.ResultSet rs = org.mockito.Mockito.mock(java.sql.ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(id);
                    when(rs.getString("content_type")).thenReturn("QUESTION");
                    when(rs.getString("payload_json")).thenReturn("{\"q\":\"hello\"}");
                    when(rs.getString("validation_status")).thenReturn("PENDING", "PASSED", "REJECTED");
                    when(rs.getString("interaction_type")).thenReturn("GENERATE_QUESTION");
                    when(rs.getString("model")).thenReturn("gemini");
                    when(rs.getTimestamp("created_at")).thenReturn(java.sql.Timestamp.from(now));
                    when(rs.getTimestamp("reviewed_at")).thenReturn(null, java.sql.Timestamp.from(now), java.sql.Timestamp.from(now), null);
                    when(rs.getString("reviewer_name")).thenReturn("Admin");
                    when(rs.getString("review_category")).thenReturn(" ", "Cat", null);
                    when(rs.getString("review_note")).thenReturn("Note");
                    return List.of(rm.mapRow(rs, 0), rm.mapRow(rs, 1), rm.mapRow(rs, 2));
                });
        when(jdbc.queryForObject(contains("FILTER (WHERE validation_status = 'PENDING')"),
                org.mockito.ArgumentMatchers.<RowMapper<AiReviewService.Counts>>any()))
                .thenAnswer(inv -> {
                    RowMapper<AiReviewService.Counts> rm = inv.getArgument(1);
                    java.sql.ResultSet rs = org.mockito.Mockito.mock(java.sql.ResultSet.class);
                    when(rs.getInt("pending")).thenReturn(1);
                    when(rs.getInt("approved")).thenReturn(1);
                    when(rs.getInt("rejected")).thenReturn(1);
                    return rm.mapRow(rs, 0);
                });
        var queue = aiReviewService.getQueue(AiReviewStatus.PENDING, 5);
        assertThat(queue.items()).hasSize(3);
        assertThat(queue.counts().pending()).isEqualTo(1);

        // Reject without category/reason -> uses auditLogService.record
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        when(jdbc.query(contains("WHERE generated.id = ?"),
                org.mockito.ArgumentMatchers.<RowMapper<AiReviewService.ReviewItem>>any(), eq(id)))
                .thenReturn(List.of(queue.items().get(2)), List.of());
        aiReviewService.review(id, entityId, AiReviewDecision.REJECT, null, "  ", "127.0.0.1");
        verify(auditLogService).record(eq(entityId), eq("REJECT_AI_CONTENT"), eq("AI_GENERATED_CONTENT"), eq(id),
                contains("từ chối"), eq("127.0.0.1"));

        // Empty reload after update -> IllegalStateException
        assertThatThrownBy(() -> aiReviewService.review(id, entityId, AiReviewDecision.REJECT, "127.0.0.1"))
                .isInstanceOf(IllegalStateException.class);
    }
}

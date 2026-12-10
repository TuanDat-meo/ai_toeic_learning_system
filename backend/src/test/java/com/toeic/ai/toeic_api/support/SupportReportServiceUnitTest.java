package com.toeic.ai.toeic_api.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.toeic.ai.toeic_api.notification.NotificationService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;

class SupportReportServiceUnitTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final NotificationService notificationService = mock(NotificationService.class);
    private final SupportReportService service = new SupportReportService(jdbc, notificationService);

    @Test
    void coversUpdateStatusesListOptionsCorrectionValidationAndGracefulNotificationErrors() {
        UUID id = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        UUID reporterId = UUID.randomUUID();
        SupportReport report = new SupportReport(id, "TK-001", reporterId.toString(), "Student", "s@test.com",
                "QUESTION_ERROR", "Typo", "Desc", "READING", "Q-1", null, null, "HIGH", "PENDING",
                null, null, Instant.now(), Instant.now(), null);
        when(jdbc.query(contains("WHERE r.id = ?"), ArgumentMatchers.<RowMapper<SupportReport>>any(), eq(id)))
                .thenReturn(List.of(report));

        // Update with list-based options correction + IN_PROGRESS / REJECTED / PENDING statuses
        service.update(id, adminId, new UpdateSupportReportRequest("IN_PROGRESS", "Working on it",
                Map.of("questionText", "Fixed?", "correctAnswer", "B", "options", List.of("One", "Two")), "MEDIUM"));
        service.update(id, adminId, new UpdateSupportReportRequest("REJECTED", "a".repeat(130), null, "LOW"));

        // Notification failure is gracefully ignored during update and delete
        doThrow(new RuntimeException("notif down")).when(notificationService)
                .createNotification(any(), anyString(), anyString(), anyString(), anyString(), anyString());
        service.update(id, adminId, new UpdateSupportReportRequest("PENDING", "", null, "LOW"));

        doThrow(new RuntimeException("notif delete failed")).when(notificationService)
                .deleteSupportReportNotifications("TK-001");
        service.delete(id);

        // Invalid list options (only 1 option) -> 400
        assertThatThrownBy(() -> service.update(id, adminId, new UpdateSupportReportRequest("RESOLVED", "Done",
                Map.of("questionText", "Fixed?", "correctAnswer", "A", "options", List.of("Only one")), "HIGH")))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");

        // findQuestionCorrection invalid JSON -> IllegalStateException
        when(jdbc.query(contains("FROM question_corrections"), ArgumentMatchers.<RowMapper<String>>any(), eq("Q-BAD")))
                .thenReturn(List.of("not-json"));
        assertThatThrownBy(() -> service.findQuestionCorrection("Q-BAD"))
                .isInstanceOf(IllegalStateException.class);

        when(jdbc.query(contains("FROM question_corrections"), ArgumentMatchers.<RowMapper<String>>any(), eq("Q-OK")))
                .thenReturn(List.of("{\"correctAnswer\":\"A\"}"));
        assertThat(service.findQuestionCorrection("Q-OK")).containsEntry("correctAnswer", "A");

        // deleteForUser: forbidden for non-owner, succeeds for owner
        assertThatThrownBy(() -> service.deleteForUser(id, UUID.randomUUID()))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("403");
        service.deleteForUser(id, reporterId);
    }
}


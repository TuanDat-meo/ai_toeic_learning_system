package com.toeic.ai.toeic_api.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@Transactional
class SupportReportServiceIntegrationTest {
    @Autowired private SupportReportService service;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void createsListsCorrectsUpdatesAndDeletesQuestionErrorReport() {
        UUID reporter = createUser("support-student");
        UUID admin = createUser("support-admin");
        var request = new CreateSupportReportRequest("QUESTION_ERROR", "Wrong answer", "The accepted answer is incorrect.",
                "QUESTION_BANK", "COV-Q-1", Map.of("questionText", "Original question"), "Part 5");
        var created = service.create(reporter, request);

        assertThat(created.ticketCode()).startsWith("TK-");
        assertThat(created.status()).isEqualTo("PENDING");
        assertThat(service.listForUser(reporter)).extracting(report -> Objects.requireNonNull(report).id())
                .contains(created.id());
        assertThat(service.listForAdmin()).extracting(report -> Objects.requireNonNull(report).id())
                .contains(created.id());

        Map<String, Object> correction = Map.of(
                "questionText", "Corrected question", "correctAnswer", "B",
                "options", Map.of("A", "First", "B", "Second"));
        var updated = service.update(created.id(), admin,
                new UpdateSupportReportRequest("RESOLVED", "Fixed", correction, "HIGH"));
        assertThat(updated.status()).isEqualTo("RESOLVED");
        assertThat(updated.priority()).isEqualTo("HIGH");
        assertThat(service.findQuestionCorrection("COV-Q-1")).containsEntry("correctAnswer", "B");

        service.delete(created.id());
        assertThat(service.findQuestionCorrection("COV-Q-1")).isNull();
        assertThatThrownBy(() -> service.update(created.id(), admin,
                new UpdateSupportReportRequest("RESOLVED", "again", null)))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void rejectsCorrectionWhenReportIsNotLinkedToAQuestionAndInvalidAnswerShape() {
        UUID reporter = createUser("support-reporter");
        UUID admin = createUser("support-reviewer");
        var report = service.create(reporter, new CreateSupportReportRequest(
                "SYSTEM_BUG", "Page failure", "The page fails to load consistently.", "OTHER", null, null, null));
        assertThatThrownBy(() -> service.update(report.id(), admin,
                new UpdateSupportReportRequest("IN_PROGRESS", "Checking", Map.of("questionText", "Q"))))
                .isInstanceOf(ResponseStatusException.class);

        var questionReport = service.create(reporter, new CreateSupportReportRequest(
                "QUESTION_ERROR", "Bad answer", "The selected answer does not match the explanation.", "READING", "COV-Q-2", null, null));
        assertThatThrownBy(() -> service.update(questionReport.id(), admin,
                new UpdateSupportReportRequest("RESOLVED", null,
                        Map.of("questionText", "Q", "correctAnswer", "Z", "options", Map.of("A", "one", "B", "two")))))
                .isInstanceOf(ResponseStatusException.class);
    }

    private UUID createUser(String suffix) {
        return jdbc.queryForObject("""
                INSERT INTO users (email, password_hash, full_name, role, status)
                VALUES (?, 'unused', ?, 'STUDENT', 'ACTIVE') RETURNING id
                """, UUID.class, UUID.randomUUID() + "-" + suffix + "@example.test", suffix);
    }
}

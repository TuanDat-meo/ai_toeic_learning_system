package com.toeic.ai.toeic_api.mocktest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.toeic.ai.toeic_api.audit.AuditLogService;
import com.toeic.ai.toeic_api.vocabulary.VocabularyExtractionService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class MockTestComposeServiceTest {
    private JdbcTemplate jdbc;
    private AuditLogService auditLogService;
    private ApplicationEventPublisher eventPublisher;
    private VocabularyExtractionService extractionService;
    private MockTestComposeService service;
    private final UUID adminId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        auditLogService = mock(AuditLogService.class);
        eventPublisher = mock(ApplicationEventPublisher.class);
        extractionService = mock(VocabularyExtractionService.class);
        service = new MockTestComposeService(jdbc, auditLogService, eventPublisher, extractionService);
    }

    @Test
    void rejectsInvalidUpgradeVersionStates() {
        when(jdbc.queryForList(contains("FROM mock_test_items"), eq(10))).thenReturn(List.of(metaRow(10, "Test 10", "PUBLISHED", 1, 0)));
        assertThatThrownBy(() -> service.upgradeQuestionToLatestVersion(10, 5L, 1, adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        when(jdbc.queryForList(contains("FROM mock_test_items"), eq(11))).thenReturn(List.of(metaRow(11, "Test 11", "DRAFT", 2, 0)));
        assertThatThrownBy(() -> service.upgradeQuestionToLatestVersion(11, 5L, null, adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThatThrownBy(() -> service.upgradeQuestionToLatestVersion(11, 5L, 1, adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        when(jdbc.queryForObject(contains("FROM mock_test_question_links WHERE test_id = ? AND question_id = ?"),
                eq(Integer.class), eq(11), eq(5L))).thenReturn(0);
        assertThatThrownBy(() -> service.upgradeQuestionToLatestVersion(11, 5L, 2, adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void validatesComposeEntriesDuplicatesAndTitleConflicts() {
        when(jdbc.queryForObject(contains("SELECT count(*) FROM mock_test_items WHERE lower(title)"), eq(Integer.class), anyString()))
                .thenReturn(1);
        assertThatThrownBy(() -> service.createDraft(
                new MockTestComposeService.ComposeDraftRequest("Existing Title", "vol-1", "EASY", null, 120, null, null, null), adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        when(jdbc.queryForObject(contains("SELECT count(*) FROM mock_test_items WHERE lower(title)"), eq(Integer.class), anyString()))
                .thenReturn(0);
        when(jdbc.queryForList(contains("FROM mock_test_items"), eq(12))).thenReturn(List.of(metaRow(12, "Draft 12", "DRAFT", 1, 0)));

        List<MockTestComposeService.ComposeQuestionEntry> tooMany = java.util.stream.IntStream.range(0, 501)
                .mapToObj(i -> new MockTestComposeService.ComposeQuestionEntry((long) i + 1, null))
                .toList();
        assertThatThrownBy(() -> service.updateDraft(
                12, new MockTestComposeService.ComposeDraftRequest("Draft 12", "vol-1", "MEDIUM", null, 120, 1, null, tooMany), adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        // Missing stimulus group
        when(jdbc.queryForList(contains("WHERE stimulus_id = ?"), eq(Long.class), eq(77L))).thenReturn(List.of());
        assertThatThrownBy(() -> service.updateDraft(
                12, new MockTestComposeService.ComposeDraftRequest("Draft 12", "vol-1", "MEDIUM", null, 120, 1, null,
                        List.of(new MockTestComposeService.ComposeQuestionEntry(null, 77L))), adminId))
                .isInstanceOf(ResponseStatusException.class);

        // Deleted or non-approved single question
        when(jdbc.queryForList(contains("FROM toeic_question_bank WHERE id = ?"), eq(88L)))
                .thenReturn(List.of());
        assertThatThrownBy(() -> service.updateDraft(
                12, new MockTestComposeService.ComposeDraftRequest("Draft 12", "vol-1", "MEDIUM", null, 120, 1, null,
                        List.of(new MockTestComposeService.ComposeQuestionEntry(88L, null))), adminId))
                .isInstanceOf(ResponseStatusException.class);

        // unpublishComposedTest requires PUBLISHED
        assertThatThrownBy(() -> service.unpublishComposedTest(12, 1, adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
    }

    private static Map<String, Object> metaRow(int id, String title, String status, int version, int attempts) {
        Map<String, Object> m = new java.util.HashMap<>();
        m.put("id", id);
        m.put("vol_id", "vol-1");
        m.put("title", title);
        m.put("difficulty", "MEDIUM");
        m.put("description", "");
        m.put("duration_minutes", 120);
        m.put("status", status);
        m.put("version", version);
        m.put("creation_source", "COMPOSE");
        m.put("target_structure_json", "{}");
        m.put("attempt_count", attempts);
        return m;
    }
}


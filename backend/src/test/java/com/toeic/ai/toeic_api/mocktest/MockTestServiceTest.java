package com.toeic.ai.toeic_api.mocktest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.sql.ResultSet;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class MockTestServiceTest {

        @Mock
        private JdbcTemplate jdbc;

        @Mock
        private com.toeic.ai.toeic_api.learning.StudyPlanService studyPlanService;

        private MockTestService service;

        @BeforeEach
        void setUp() {
                service = new MockTestService(jdbc, studyPlanService);
        }

        @Test
        void createTestPersistsCatalogFieldsAndReturnsCreatedItem() {
                MockTestItem expected = new MockTestItem(42, "vol2", "Practice 1", "Trung bình",
                                "Instructions", 90, 0, null, null, null, "DRAFT", null, List.of(), List.of());
                when(jdbc.queryForObject(anyString(), eq(Integer.class), eq("vol2"), eq("Practice 1"),
                                eq("MEDIUM"), eq("Instructions"), eq(90), eq("DRAFT"), eq("[]"))).thenReturn(42);
                when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<MockTestItem>>any(),
                                isNull())).thenReturn(List.of(expected));

                MockTestItem created = service.createTest(request("DRAFT"));

                assertEquals(expected, created);
                verify(jdbc).queryForObject(startsWith("INSERT INTO mock_test_items"), eq(Integer.class),
                                eq("vol2"), eq("Practice 1"), eq("MEDIUM"), eq("Instructions"), eq(90), eq("DRAFT"),
                                eq("[]"));
        }

        @Test
        void updateTestPersistsChangesAndReturnsUpdatedItem() {
                MockTestItem expected = new MockTestItem(42, "vol2", "Practice 1", "Trung bình",
                                "Instructions", 90, 0, null, null, null, "PUBLISHED", null, List.of(), List.of());
                when(jdbc.update(startsWith("UPDATE mock_test_items"), eq("vol2"), eq("Practice 1"),
                                eq("MEDIUM"), eq("Instructions"), eq(90), eq("PUBLISHED"), eq("[]"), eq(42)))
                                .thenReturn(1);
                when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<MockTestItem>>any(),
                                isNull())).thenReturn(List.of(expected));

                MockTestItem updated = service.updateTest(42, request("PUBLISHED"));

                assertEquals(expected, updated);
                verify(jdbc).update(startsWith("UPDATE mock_test_items"), eq("vol2"), eq("Practice 1"),
                                eq("MEDIUM"), eq("Instructions"), eq(90), eq("PUBLISHED"), eq("[]"), eq(42));
        }

        @Test
        void deleteTestRemovesPersistedCatalogItem() {
                when(jdbc.update("DELETE FROM mock_test_items WHERE id = ?", 42)).thenReturn(1);

                service.deleteTest(42);

                verify(jdbc).update("DELETE FROM mock_test_items WHERE id = ?", 42);
        }

        @Test
        void submitAttemptRejectsMissingUserInsteadOfSelectingAnExistingAccount() {
                SubmitMockTestRequest request = new SubmitMockTestRequest(42, 500, 250, 250, 100, 100, 3600);

                assertThrows(ResponseStatusException.class, () -> service.submitAttempt(null, request));
                verifyNoInteractions(jdbc);
        }

        @Test
        void createTestRejectsInvalidDurationWithoutWriting() {
                MockTestUpsertRequest invalid = new MockTestUpsertRequest(
                                "vol1", "Practice 1", "Trung bình", "Instructions", 0, "DRAFT",
                                List.<Map<String, Object>>of());

                assertThrows(ResponseStatusException.class, () -> service.createTest(invalid));
                verifyNoInteractions(jdbc);
        }

        @Test
        void rejectsMissingFieldsUnsupportedDifficultyAndInvalidStatusWithoutWriting() {
                assertThrows(ResponseStatusException.class, () -> service.createTest(null));
                assertThrows(ResponseStatusException.class, () -> service.createTest(
                                new MockTestUpsertRequest(" ", "Title", "MEDIUM", null, 60, "DRAFT", List.of())));
                assertThrows(ResponseStatusException.class, () -> service.createTest(
                                new MockTestUpsertRequest("vol1", "Title", "UNKNOWN", null, 60, "DRAFT", List.of())));
                assertThrows(ResponseStatusException.class, () -> service.createTest(
                                new MockTestUpsertRequest("vol1", "Title", "EASY", null, 601, "DRAFT", List.of())));
                assertThrows(ResponseStatusException.class, () -> service.createTest(
                                new MockTestUpsertRequest("vol1", "Title", "EASY", null, 60, "PENDING", List.of())));
                verifyNoInteractions(jdbc);
        }

        @Test
        void returnsNotFoundWhenUpdatingOrDeletingMissingTests() {
                when(jdbc.update(startsWith("UPDATE mock_test_items"), anyString(), anyString(), anyString(),
                                any(), any(), anyString(), anyString(), eq(99))).thenReturn(0);
                when(jdbc.update("DELETE FROM mock_test_items WHERE id = ?", 99)).thenReturn(0);

                assertThrows(ResponseStatusException.class, () -> service.updateTest(99, request("DRAFT")));
                assertThrows(ResponseStatusException.class, () -> service.deleteTest(99));
        }

        @Test
        void persistsAttemptAndKeepsResultWhenStudyPlanRefreshFails() {
                UUID userId = UUID.randomUUID();
                SubmitMockTestRequest request = new SubmitMockTestRequest(42, 650, 330, 320, 130, 200, 7200);
                org.mockito.Mockito.doThrow(new IllegalStateException("plan unavailable"))
                                .when(studyPlanService).generateOrRefreshStudyPlan(userId);

                MockTestAttempt result = service.submitAttempt(userId, request);

                assertEquals(42, result.testId());
                assertEquals(650, result.score());
                verify(jdbc).update(startsWith("INSERT INTO user_mock_test_attempts"), any(Object[].class));
                verify(studyPlanService).generateOrRefreshStudyPlan(userId);
        }

        @Test
        void appliesOptionalCatalogAndSubmissionFiltersAndReturnsEmptyGuestHistory() {
                when(jdbc.query(startsWith("SELECT t.id"), ArgumentMatchers.<RowMapper<MockTestItem>>any(),
                                isNull(), eq("vol-2"))).thenReturn(List.of());
                when(jdbc.query(startsWith("SELECT t.id"), ArgumentMatchers.<RowMapper<MockTestItem>>any(),
                                isNull())).thenReturn(List.of());
                when(jdbc.query(startsWith("SELECT a.id"), ArgumentMatchers.<RowMapper<MockTestSubmissionDto>>any(),
                                eq(42))).thenReturn(List.of());

                assertTrue(service.listTests("vol-2", null).isEmpty());
                assertTrue(service.listTests("all", null).isEmpty());
                assertTrue(service.listAllSubmissions(42).isEmpty());
                assertTrue(service.getHistoryAttempts(42, null).isEmpty());
                verify(jdbc).query(startsWith("SELECT t.id"), ArgumentMatchers.<RowMapper<MockTestItem>>any(),
                                isNull(), eq("vol-2"));
        }

        @Test
        void parsesQuestionJsonAndFallsBackToEmptyCollectionsForMalformedValues() throws Exception {
                when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<MockTestQuestion>>any(), eq(42)))
                                .thenAnswer(invocation -> {
                                        RowMapper<MockTestQuestion> mapper = invocation.getArgument(1);
                                        ResultSet valid = mock(ResultSet.class);
                                        org.mockito.Mockito.lenient().when(valid.getString("options_json"))
                                                        .thenReturn("{\"A\":\"one\"}");
                                        org.mockito.Mockito.lenient().when(valid.getString("vocab_json"))
                                                        .thenReturn("[{\"word\":\"test\"}]");
                                        ResultSet malformed = mock(ResultSet.class);
                                        org.mockito.Mockito.lenient().when(malformed.getString("options_json"))
                                                        .thenReturn("not-json");
                                        org.mockito.Mockito.lenient().when(malformed.getString("vocab_json"))
                                                        .thenReturn("not-json");
                                        return List.of(mapper.mapRow(valid, 0), mapper.mapRow(malformed, 1));
                                });

                List<MockTestQuestion> questions = service.getTestQuestions(42);

                assertEquals("one", questions.getFirst().options().get("A"));
                assertEquals(1, questions.getFirst().vocabList().size());
                assertTrue(questions.get(1).options().isEmpty());
                assertTrue(questions.get(1).vocabList().isEmpty());
        }

        @Test
        void rejectsNullDifficultyAndMapsHardDifficulty() {
                assertThrows(ResponseStatusException.class, () -> service.createTest(
                                new MockTestUpsertRequest("vol1", "Title", null, null, 60, "DRAFT", List.of())));

                MockTestItem expected = new MockTestItem(43, "vol1", "Hard Test", "Khó",
                                "Desc", 120, 0, null, null, null, "DRAFT", null, List.of(), List.of());
                when(jdbc.queryForObject(anyString(), eq(Integer.class), eq("vol1"), eq("Hard Test"),
                                eq("HARD"), eq("Desc"), eq(120), eq("DRAFT"), eq("[]"))).thenReturn(43);
                when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<MockTestItem>>any(), isNull()))
                                .thenReturn(List.of(expected));

                assertEquals(expected, service.createTest(
                                new MockTestUpsertRequest("vol1", "Hard Test", "Khó", "Desc", 120, "DRAFT",
                                                List.of())));
        }

        @Test
        void mapsAllSubmissionsHistoryAttemptsAndTestSummaries() throws Exception {
                UUID attemptId = UUID.randomUUID();
                UUID userId = UUID.randomUUID();
                java.time.Instant completedAt = java.time.Instant.parse("2026-05-01T10:00:00Z");

                when(jdbc.query(startsWith("SELECT a.id"), ArgumentMatchers.<RowMapper<MockTestSubmissionDto>>any()))
                                .thenAnswer(inv -> {
                                        RowMapper<MockTestSubmissionDto> mapper = inv.getArgument(1);
                                        ResultSet rs = mock(ResultSet.class);
                                        when(rs.getObject("id", UUID.class)).thenReturn(attemptId);
                                        when(rs.getInt("test_id")).thenReturn(42);
                                        when(rs.getString("test_title")).thenReturn("ETS Test 1");
                                        when(rs.getString("vol_id")).thenReturn("vol1");
                                        when(rs.getObject("user_id", UUID.class)).thenReturn(userId);
                                        when(rs.getString("student_name")).thenReturn("Student");
                                        when(rs.getString("student_email")).thenReturn("student@test.com");
                                        when(rs.getInt("score")).thenReturn(850);
                                        when(rs.getInt("listening_score")).thenReturn(450);
                                        when(rs.getInt("reading_score")).thenReturn(400);
                                        when(rs.getInt("correct_count")).thenReturn(170);
                                        when(rs.getInt("total_count")).thenReturn(200);
                                        when(rs.getInt("duration_seconds")).thenReturn(6500);
                                        when(rs.getTimestamp("completed_at"))
                                                        .thenReturn(java.sql.Timestamp.from(completedAt));
                                        return List.of(mapper.mapRow(rs, 0));
                                });

                List<MockTestSubmissionDto> submissions = service.listAllSubmissions(null);
                assertEquals(1, submissions.size());
                assertEquals(850, submissions.getFirst().score());

                when(jdbc.query(startsWith("SELECT id, test_id, score"),
                                ArgumentMatchers.<RowMapper<MockTestAttempt>>any(), eq(42), eq(userId)))
                                .thenAnswer(inv -> {
                                        RowMapper<MockTestAttempt> mapper = inv.getArgument(1);
                                        ResultSet rs = mock(ResultSet.class);
                                        when(rs.getObject("id", UUID.class)).thenReturn(attemptId);
                                        when(rs.getInt("test_id")).thenReturn(42);
                                        when(rs.getInt("score")).thenReturn(850);
                                        when(rs.getInt("listening_score")).thenReturn(450);
                                        when(rs.getInt("reading_score")).thenReturn(400);
                                        when(rs.getInt("correct_count")).thenReturn(170);
                                        when(rs.getInt("total_count")).thenReturn(200);
                                        when(rs.getInt("duration_seconds")).thenReturn(6500);
                                        when(rs.getTimestamp("completed_at"))
                                                        .thenReturn(java.sql.Timestamp.from(completedAt));
                                        return List.of(mapper.mapRow(rs, 0));
                                });

                when(jdbc.query(startsWith("SELECT t.id"), ArgumentMatchers.<RowMapper<MockTestItem>>any(), eq(userId)))
                                .thenAnswer(inv -> {
                                        RowMapper<MockTestItem> mapper = inv.getArgument(1);
                                        ResultSet easy = mock(ResultSet.class);
                                        when(easy.getInt("id")).thenReturn(42);
                                        when(easy.getObject("score")).thenReturn(850);
                                        when(easy.getInt("score")).thenReturn(850);
                                        when(easy.getObject("listening_score")).thenReturn(450);
                                        when(easy.getInt("listening_score")).thenReturn(450);
                                        when(easy.getObject("reading_score")).thenReturn(400);
                                        when(easy.getInt("reading_score")).thenReturn(400);
                                        when(easy.getObject("avg_score")).thenReturn(850.0);
                                        when(easy.getDouble("avg_score")).thenReturn(850.0);
                                        when(easy.getInt("attempt_count")).thenReturn(1);
                                        when(easy.getString("vol_id")).thenReturn("vol1");
                                        when(easy.getString("title")).thenReturn("Easy Test");
                                        when(easy.getString("difficulty")).thenReturn("EASY");
                                        when(easy.getString("description")).thenReturn("Desc");
                                        when(easy.getInt("duration_minutes")).thenReturn(120);
                                        when(easy.getInt("total_questions")).thenReturn(200);
                                        when(easy.getString("status")).thenReturn("PUBLISHED");
                                        when(easy.getString("completed_at")).thenReturn("2026-05-01");
                                        when(easy.getString("key_vocab")).thenReturn("[{\"word\":\"agenda\"}]");

                                        ResultSet hard = mock(ResultSet.class);
                                        org.mockito.Mockito.lenient().when(hard.getInt("id")).thenReturn(43);
                                        org.mockito.Mockito.lenient().when(hard.getString("difficulty"))
                                                        .thenReturn("HARD");
                                        org.mockito.Mockito.lenient().when(hard.getString("key_vocab")).thenReturn("");
                                        return List.of(mapper.mapRow(easy, 0), mapper.mapRow(hard, 1));
                                });

                List<MockTestItem> items = service.listTests(null, userId);
                assertEquals(2, items.size());
                assertEquals("Dễ", items.getFirst().difficulty());
                assertEquals(1, items.getFirst().historyAttempts().size());
                assertEquals("Khó", items.get(1).difficulty());
        }

        private MockTestUpsertRequest request(String status) {
                return new MockTestUpsertRequest(
                                "vol2", "Practice 1", "Trung bình", "Instructions", 90, status, List.of());
        }
    @Mock
    private JdbcTemplate jdbc;

    @Mock
    private com.toeic.ai.toeic_api.learning.StudyPlanService studyPlanService;

    private MockTestService service;

    @BeforeEach
    void setUp() {
        service = new MockTestService(jdbc, studyPlanService);
    }

    @Test
    void createTestPersistsCatalogFieldsAndReturnsCreatedItem() {
        MockTestItem expected = new MockTestItem(42, "vol2", "Practice 1", "Trung bình",
                "Instructions", 90, 0, null, null, null, "DRAFT", null, List.of(), List.of());
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq("vol2"), eq("Practice 1"),
                eq("MEDIUM"), eq("Instructions"), eq(90), eq("DRAFT"), eq("[]"))).thenReturn(42);
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<MockTestItem>>any(),
                isNull())).thenReturn(List.of(expected));

        MockTestItem created = service.createTest(request("DRAFT"));

        assertEquals(expected, created);
        verify(jdbc).queryForObject(startsWith("INSERT INTO mock_test_items"), eq(Integer.class),
                eq("vol2"), eq("Practice 1"), eq("MEDIUM"), eq("Instructions"), eq(90), eq("DRAFT"), eq("[]"));
    }

    @Test
    void updateTestPersistsChangesAndReturnsUpdatedItem() {
        MockTestItem expected = new MockTestItem(42, "vol2", "Practice 1", "Trung bình",
                "Instructions", 90, 0, null, null, null, "PUBLISHED", null, List.of(), List.of());
        when(jdbc.query(startsWith("SELECT creation_source"), ArgumentMatchers.<RowMapper<String>>any(), eq(42)))
                .thenReturn(List.of("MANUAL"));
        when(jdbc.queryForObject("SELECT COUNT(*) FROM mock_test_question_links WHERE test_id = ?",
                Integer.class, 42)).thenReturn(200);
        when(jdbc.update(startsWith("UPDATE mock_test_items"), eq("vol2"), eq("Practice 1"),
                eq("MEDIUM"), eq("Instructions"), eq(90), eq("PUBLISHED"), eq("[]"), eq(42))).thenReturn(1);
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<MockTestItem>>any(),
                isNull())).thenReturn(List.of(expected));

        MockTestItem updated = service.updateTest(42, request("PUBLISHED"));

        assertEquals(expected, updated);
        verify(jdbc).update(startsWith("UPDATE mock_test_items"), eq("vol2"), eq("Practice 1"),
                eq("MEDIUM"), eq("Instructions"), eq(90), eq("PUBLISHED"), eq("[]"), eq(42));
    }

    @Test
    void updateTestRejectsPublishingWhenNoQuestionsLinked() {
        when(jdbc.query(startsWith("SELECT creation_source"), ArgumentMatchers.<RowMapper<String>>any(), eq(42)))
                .thenReturn(List.of("MANUAL"));
        when(jdbc.queryForObject("SELECT COUNT(*) FROM mock_test_question_links WHERE test_id = ?",
                Integer.class, 42)).thenReturn(0);

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> service.updateTest(42, request("PUBLISHED")));
        assertEquals(400, ex.getStatusCode().value());
    }

    @Test
    void deleteTestRemovesPersistedCatalogItem() {
        when(jdbc.update("DELETE FROM mock_test_items WHERE id = ?", 42)).thenReturn(1);

        service.deleteTest(42);

        verify(jdbc).update("DELETE FROM mock_test_items WHERE id = ?", 42);
    }

    @Test
    void submitAttemptRejectsMissingUserInsteadOfSelectingAnExistingAccount() {
        SubmitMockTestRequest request = new SubmitMockTestRequest(42, 500, 250, 250, 100, 100, 3600);

        assertThrows(ResponseStatusException.class, () -> service.submitAttempt(null, request));
        verifyNoInteractions(jdbc);
    }

    @Test
    void createTestRejectsInvalidDurationWithoutWriting() {
        MockTestUpsertRequest invalid = new MockTestUpsertRequest(
                "vol1", "Practice 1", "Trung bình", "Instructions", 0, "DRAFT", List.<Map<String, Object>>of());

        assertThrows(ResponseStatusException.class, () -> service.createTest(invalid));
        verifyNoInteractions(jdbc);
    }

    @Test
    void rejectsMissingFieldsUnsupportedDifficultyAndInvalidStatusWithoutWriting() {
        assertThrows(ResponseStatusException.class, () -> service.createTest(null));
        assertThrows(ResponseStatusException.class, () -> service.createTest(
                new MockTestUpsertRequest(" ", "Title", "MEDIUM", null, 60, "DRAFT", List.of())));
        assertThrows(ResponseStatusException.class, () -> service.createTest(
                new MockTestUpsertRequest("vol1", "Title", "UNKNOWN", null, 60, "DRAFT", List.of())));
        assertThrows(ResponseStatusException.class, () -> service.createTest(
                new MockTestUpsertRequest("vol1", "Title", "EASY", null, 601, "DRAFT", List.of())));
        assertThrows(ResponseStatusException.class, () -> service.createTest(
                new MockTestUpsertRequest("vol1", "Title", "EASY", null, 60, "PENDING", List.of())));
        verifyNoInteractions(jdbc);
    }

    @Test
    void returnsNotFoundWhenUpdatingOrDeletingMissingTests() {
        when(jdbc.query(startsWith("SELECT creation_source"), ArgumentMatchers.<RowMapper<String>>any(), eq(99)))
                .thenReturn(List.of());
        when(jdbc.update("DELETE FROM mock_test_items WHERE id = ?", 99)).thenReturn(0);

        assertThrows(ResponseStatusException.class, () -> service.updateTest(99, request("DRAFT")));
        assertThrows(ResponseStatusException.class, () -> service.deleteTest(99));
    }

    @Test
    void legacyUpdateRejectsQuestionBankTestsWithConflict() {
        when(jdbc.query(startsWith("SELECT creation_source"), ArgumentMatchers.<RowMapper<String>>any(), eq(42)))
                .thenReturn(List.of("QUESTION_BANK"));

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.updateTest(42, request("DRAFT")));

        assertEquals(org.springframework.http.HttpStatus.CONFLICT, error.getStatusCode());
        verify(jdbc, org.mockito.Mockito.never()).update(startsWith("UPDATE mock_test_items"),
                any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void persistsAttemptAndKeepsResultWhenStudyPlanRefreshFails() {
        UUID userId = UUID.randomUUID();
        SubmitMockTestRequest request = new SubmitMockTestRequest(42, 650, 330, 320, 130, 200, 7200);
        org.mockito.Mockito.doThrow(new IllegalStateException("plan unavailable"))
                .when(studyPlanService).generateOrRefreshStudyPlan(userId);

        MockTestAttempt result = service.submitAttempt(userId, request);

        assertEquals(42, result.testId());
        assertEquals(650, result.score());
        verify(jdbc).update(startsWith("INSERT INTO user_mock_test_attempts"), any(Object[].class));
        verify(studyPlanService).generateOrRefreshStudyPlan(userId);
    }

    @Test
    void appliesOptionalCatalogAndSubmissionFiltersAndReturnsEmptyGuestHistory() {
        when(jdbc.query(startsWith("SELECT t.id"), ArgumentMatchers.<RowMapper<MockTestItem>>any(),
                isNull(), eq("vol-2"))).thenReturn(List.of());
        when(jdbc.query(startsWith("SELECT t.id"), ArgumentMatchers.<RowMapper<MockTestItem>>any(),
                isNull())).thenReturn(List.of());
        when(jdbc.query(startsWith("SELECT a.id"), ArgumentMatchers.<RowMapper<MockTestSubmissionDto>>any(),
                eq(42))).thenReturn(List.of());

        assertTrue(service.listTests("vol-2", null).isEmpty());
        assertTrue(service.listTests("all", null).isEmpty());
        assertTrue(service.listAllSubmissions(42).isEmpty());
        assertTrue(service.getHistoryAttempts(42, null).isEmpty());
        verify(jdbc).query(startsWith("SELECT t.id"), ArgumentMatchers.<RowMapper<MockTestItem>>any(),
                isNull(), eq("vol-2"));
    }

    @Test
    void parsesQuestionJsonAndFallsBackToEmptyCollectionsForMalformedValues() throws Exception {
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<MockTestQuestion>>any(), eq(42)))
                .thenAnswer(invocation -> {
                    RowMapper<MockTestQuestion> mapper = invocation.getArgument(1);
                    ResultSet valid = mock(ResultSet.class);
                    org.mockito.Mockito.lenient().when(valid.getString("options_json")).thenReturn("{\"A\":\"one\"}");
                    org.mockito.Mockito.lenient().when(valid.getString("vocab_json")).thenReturn("[{\"word\":\"test\"}]");
                    ResultSet malformed = mock(ResultSet.class);
                    org.mockito.Mockito.lenient().when(malformed.getString("options_json")).thenReturn("not-json");
                    org.mockito.Mockito.lenient().when(malformed.getString("vocab_json")).thenReturn("not-json");
                    return List.of(mapper.mapRow(valid, 0), mapper.mapRow(malformed, 1));
                });

        List<MockTestQuestion> questions = service.getTestQuestions(42);

        assertEquals("one", questions.getFirst().options().get("A"));
        assertEquals(1, questions.getFirst().vocabList().size());
        assertTrue(questions.get(1).options().isEmpty());
        assertTrue(questions.get(1).vocabList().isEmpty());
    }

    @Test
    void deleteCollectionMovesTestsWhenTargetSpecifiedAndRejectsWithoutTarget() {
        when(jdbc.queryForObject("SELECT COUNT(*) FROM mock_test_items WHERE vol_id = ?", Integer.class, "vol3"))
                .thenReturn(2);
        assertThrows(ResponseStatusException.class, () -> service.deleteCollection("vol3", null));

        when(jdbc.queryForObject("SELECT COUNT(*) FROM mock_test_collections WHERE id = ?", Integer.class, "vol1"))
                .thenReturn(1);
        when(jdbc.update("UPDATE mock_test_items SET vol_id = ?, version = version + 1, updated_at = now() WHERE vol_id = ?", "vol1", "vol3"))
                .thenReturn(2);
        when(jdbc.update("DELETE FROM mock_test_collections WHERE id = ?", "vol3")).thenReturn(1);

        service.deleteCollection("vol3", "vol1");
        verify(jdbc).update("UPDATE mock_test_items SET vol_id = ?, version = version + 1, updated_at = now() WHERE vol_id = ?", "vol1", "vol3");
        verify(jdbc).update("DELETE FROM mock_test_collections WHERE id = ?", "vol3");
    }

    @Test
    void deleteSubmissionRemovesRecordOrThrowsWhenMissing() {
        UUID id = UUID.randomUUID();
        when(jdbc.update("DELETE FROM user_mock_test_attempts WHERE id = ?", id)).thenReturn(1);
        service.deleteSubmission(id);
        verify(jdbc).update("DELETE FROM user_mock_test_attempts WHERE id = ?", id);

        UUID missing = UUID.randomUUID();
        when(jdbc.update("DELETE FROM user_mock_test_attempts WHERE id = ?", missing)).thenReturn(0);
        assertThrows(ResponseStatusException.class, () -> service.deleteSubmission(missing));
    }

    @Test
    void clearUserAttemptsDeletesOnlyOwnedAttemptsAndRequiresUser() {
        UUID userId = UUID.randomUUID();
        when(jdbc.update("DELETE FROM user_mock_test_attempts WHERE test_id = ? AND user_id = ?", 42, userId))
                .thenReturn(2);
        service.clearUserAttempts(42, userId);
        verify(jdbc).update("DELETE FROM user_mock_test_attempts WHERE test_id = ? AND user_id = ?", 42, userId);

        assertThrows(ResponseStatusException.class, () -> service.clearUserAttempts(42, null));
    }

    private MockTestUpsertRequest request(String status) {
        return new MockTestUpsertRequest(
                "vol2", "Practice 1", "Trung bình", "Instructions", 90, status, List.of());
    }
}

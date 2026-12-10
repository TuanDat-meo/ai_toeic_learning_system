package com.toeic.ai.toeic_api.mocktest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyList;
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
    void importsSevenPartsAndNormalizesQuestionNumbersOptionsAndDefaults() {
        var aggregation = mock(com.toeic.ai.toeic_api.questionbank.QuestionBankAggregationService.class);
        var gateway = mock(com.toeic.ai.toeic_api.questionbank.QuestionSourceChangeGateway.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "questionBankAggregationService", aggregation);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "questionSourceChangeGateway", gateway);
        when(aggregation.areSourceQuestionsUnchanged(anyString(), anyString(), anyList())).thenReturn(true);

        List<MockTestImportRequest.MockTestImportQuestionItem> questions = List.of(
                importItem(1, "PART_1", " ", null),
                importItem(7, "PART_2", "Question 2", Map.of("D", "ignored")),
                importItem(32, "PART_3", "Question 3", Map.of("a", "first")),
                importItem(71, "PART_4", "Question 4", null),
                importItem(101, "PART_5", "Question 5", null),
                importItem(131, "PART_6", "Question 6", null),
                importItem(147, "PART_7", "Question 7", null),
                importItem(1, "PART_1", "Duplicate number", null),
                importItem(null, "PART_7", "Fallback number", null));
        MockTestImportRequest request = new MockTestImportRequest(
                " New Collection ", "  Sample   Test 2022  ", null, " ", 900, null,
                false, false, questions, List.of());
        when(jdbc.queryForList(anyString(), any(Object.class))).thenReturn(List.of());
        when(jdbc.queryForObject(startsWith("SELECT COUNT(*) FROM mock_test_collections"),
                eq(Integer.class), anyString())).thenReturn(0);
        when(jdbc.queryForObject(startsWith("INSERT INTO mock_test_items"), eq(Integer.class), any(Object[].class)))
                .thenReturn(72);
        java.util.concurrent.atomic.AtomicLong questionId = new java.util.concurrent.atomic.AtomicLong(900);
        when(jdbc.queryForObject(startsWith("SELECT question_id FROM question_bank_sources"),
                eq(Long.class), any(Object[].class))).thenAnswer(invocation -> questionId.incrementAndGet());
        MockTestItem expected = new MockTestItem(72, "New Collection", "Sample Test 2022", "Trung bình",
                "Description", 120, 0, null, null, null, "DRAFT", null, List.of(), List.of());
        when(jdbc.query(startsWith("SELECT t.id"), ArgumentMatchers.<RowMapper<MockTestItem>>any(), isNull()))
                .thenReturn(List.of(expected));

        MockTestImportResult result = service.importMockTest(request);

        assertEquals(9, result.importedQuestions());
        assertEquals(9, result.questionOutcomes().size());
        assertEquals(2, result.questionOutcomes().get(7).questionNum());
        assertEquals(148, result.questionOutcomes().get(8).questionNum());
        assertEquals("CREATED", result.questionOutcomes().getFirst().action());
        verify(jdbc).update(startsWith("INSERT INTO mock_test_collections"), any(Object[].class));
        verify(jdbc, org.mockito.Mockito.times(9)).update(startsWith("INSERT INTO mock_test_question_links"),
                any(Object[].class));
        verify(gateway, org.mockito.Mockito.never()).publishAndSync(anyString(), anyString(), anyString(), anyList(),
                org.mockito.ArgumentMatchers.anyBoolean());
    }

    @Test
    void suppliesDefaultEtsTablesWhenNoScoringConfigExists() {
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<MockTestScoringConfigDto>>any()))
                .thenReturn(List.of());

        MockTestScoringConfigDto config = service.getScoringConfig();

        assertEquals("FIXED_5_PT", config.scoringMode());
        assertEquals(101, config.listeningConversion().size());
        assertEquals(101, config.readingConversion().size());
        assertEquals(5, config.listeningConversion().getFirst());
        assertEquals(495, config.listeningConversion().getLast());
    }

    @Test
    void clampsScoringLimitsAndFallsBackFromMalformedPersistedTables() throws Exception {
        ResultSet row = mock(ResultSet.class);
        org.mockito.Mockito.lenient().when(row.getString("scoring_mode")).thenReturn("ETS_CONVERSION_TABLE");
        org.mockito.Mockito.lenient().when(row.getInt("points_per_correct")).thenReturn(5);
        org.mockito.Mockito.lenient().when(row.getInt("listening_max_score")).thenReturn(500);
        org.mockito.Mockito.lenient().when(row.getInt("reading_max_score")).thenReturn(100);
        org.mockito.Mockito.lenient().when(row.getInt("total_max_score")).thenReturn(1000);
        org.mockito.Mockito.lenient().when(row.getString("lc_json")).thenReturn("not-json");
        org.mockito.Mockito.lenient().when(row.getString("rc_json")).thenReturn("[null,1,1000]");
        org.mockito.Mockito.lenient().when(row.getTimestamp("updated_at")).thenReturn(null);
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<MockTestScoringConfigDto>>any()))
                .thenAnswer(invocation -> List.of(((RowMapper<MockTestScoringConfigDto>) invocation.getArgument(1))
                        .mapRow(row, 0)));

        MockTestScoringConfigDto request = new MockTestScoringConfigDto(
                "unknown-mode", 0, 900, 20, 5000, List.of(-20, 999), null, null);
        MockTestScoringConfigDto saved = service.updateScoringConfig(request);

        assertEquals("ETS_CONVERSION_TABLE", saved.scoringMode());
        assertEquals(101, saved.listeningConversion().size());
        assertEquals(101, saved.readingConversion().size());
        assertEquals(495, saved.listeningConversion().getLast());
        verify(jdbc).update(startsWith("INSERT INTO mock_test_scoring_config"), eq("FIXED_5_PT"),
                eq(5), eq(500), eq(100), eq(1000), anyString(), anyString());
    }

    @Test
    void createsAndUpdatesCollectionsWithNormalizedDefaultsAndValidatesConflicts() {
        when(jdbc.queryForObject("SELECT COUNT(*) FROM mock_test_collections WHERE id = ?", Integer.class,
                "custom_set")).thenReturn(0);
        when(jdbc.update(startsWith("INSERT INTO mock_test_collections"), any(Object[].class))).thenReturn(1);
        when(jdbc.update(startsWith("UPDATE mock_test_collections"), any(Object[].class))).thenReturn(1);
        MockTestCollectionDto collection = new MockTestCollectionDto(
                "custom_set", "Custom Set", "description", 2026, "blue", 10, true, 0, 0, 0, 0);
        MockTestCollectionDto changed = new MockTestCollectionDto(
                "custom_set", "Updated Name", "", null, "emerald", 3, false, 0, 0, 0, 0);
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<MockTestCollectionDto>>any()))
                .thenReturn(List.of(collection), List.of(changed));

        MockTestCollectionDto created = service.createCollection(
                new MockTestCollectionUpsertRequest(" Custom Set! ", "  Custom   Set ", " description ",
                        2026, "invalid-color", null, null));
        MockTestCollectionDto updated = service.updateCollection(" custom_set ",
                new MockTestCollectionUpsertRequest(null, " Updated  Name ", null,
                        null, "emerald", 3, false));

        assertEquals("custom_set", created.id());
        assertEquals("Updated Name", updated.name());
        verify(jdbc).update(startsWith("INSERT INTO mock_test_collections"),
                eq("custom_set"), eq("Custom Set"), eq("description"), eq(2026), eq("blue"), eq(10), eq(true));
        verify(jdbc).update(startsWith("UPDATE mock_test_collections"),
                eq("Updated Name"), eq(""), isNull(), eq("emerald"), eq(3), eq(false), eq("custom_set"));

        when(jdbc.queryForObject("SELECT COUNT(*) FROM mock_test_collections WHERE id = ?", Integer.class,
                "already_exists")).thenReturn(1);
        assertThrows(ResponseStatusException.class, () -> service.createCollection(
                new MockTestCollectionUpsertRequest("already_exists", "duplicate", null, null, null, null, null)));
        when(jdbc.update(startsWith("UPDATE mock_test_collections"), any(Object[].class))).thenReturn(0);
        assertThrows(ResponseStatusException.class, () -> service.updateCollection("missing",
                new MockTestCollectionUpsertRequest(null, "name", null, null, null, null, null)));
    }

    private MockTestImportRequest.MockTestImportQuestionItem importItem(
            Integer number, String part, String text, Map<String, String> options) {
        return new MockTestImportRequest.MockTestImportQuestionItem(
                number, part, text, null, null, null, null, options, null,
                "not-an-option", "Explanation", null, null, null, null);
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
    void mapsCatalogRowsWithNullScoresMalformedVocabularyAndOptionalSource() throws Exception {
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<MockTestItem>>any(), isNull(), eq("vol-2")))
                .thenAnswer(invocation -> {
                    RowMapper<MockTestItem> mapper = invocation.getArgument(1);
                    ResultSet withVocab = mock(ResultSet.class);
                    org.mockito.Mockito.lenient().when(withVocab.getInt("id")).thenReturn(42);
                    org.mockito.Mockito.lenient().when(withVocab.getString("vol_id")).thenReturn("vol-2");
                    org.mockito.Mockito.lenient().when(withVocab.getString("title")).thenReturn("Test 1");
                    org.mockito.Mockito.lenient().when(withVocab.getString("difficulty")).thenReturn("HARD");
                    org.mockito.Mockito.lenient().when(withVocab.getString("status")).thenReturn("PUBLISHED");
                    org.mockito.Mockito.lenient().when(withVocab.getString("key_vocab"))
                            .thenReturn("[{\"word\":\"abundant\"}]");
                    org.mockito.Mockito.lenient().when(withVocab.getString("creation_source")).thenReturn("IMPORT");
                    org.mockito.Mockito.lenient().when(withVocab.getInt("duration_minutes")).thenReturn(120);
                    org.mockito.Mockito.lenient().when(withVocab.getInt("total_questions")).thenReturn(200);
                    org.mockito.Mockito.lenient().when(withVocab.getObject("score")).thenReturn(null);
                    org.mockito.Mockito.lenient().when(withVocab.getObject("listening_score")).thenReturn(null);
                    org.mockito.Mockito.lenient().when(withVocab.getObject("reading_score")).thenReturn(null);
                    org.mockito.Mockito.lenient().when(withVocab.getObject("avg_score")).thenReturn(null);
                    org.mockito.Mockito.lenient().when(withVocab.getString("description")).thenReturn("Description");
                    org.mockito.Mockito.lenient().when(withVocab.getString("completed_at")).thenReturn(null);

                    ResultSet malformedVocab = mock(ResultSet.class);
                    org.mockito.Mockito.lenient().when(malformedVocab.getInt("id")).thenReturn(43);
                    org.mockito.Mockito.lenient().when(malformedVocab.getString("vol_id")).thenReturn("vol-2");
                    org.mockito.Mockito.lenient().when(malformedVocab.getString("title")).thenReturn("Test 2");
                    org.mockito.Mockito.lenient().when(malformedVocab.getString("difficulty")).thenReturn("EASY");
                    org.mockito.Mockito.lenient().when(malformedVocab.getString("status")).thenReturn("DRAFT");
                    org.mockito.Mockito.lenient().when(malformedVocab.getString("key_vocab")).thenReturn("not-json");
                    org.mockito.Mockito.lenient().when(malformedVocab.getString("creation_source"))
                            .thenThrow(new java.sql.SQLException("legacy schema"));
                    org.mockito.Mockito.lenient().when(malformedVocab.getInt("duration_minutes")).thenReturn(60);
                    org.mockito.Mockito.lenient().when(malformedVocab.getInt("total_questions")).thenReturn(0);
                    org.mockito.Mockito.lenient().when(malformedVocab.getObject("score")).thenReturn(700);
                    org.mockito.Mockito.lenient().when(malformedVocab.getObject("listening_score")).thenReturn(350);
                    org.mockito.Mockito.lenient().when(malformedVocab.getObject("reading_score")).thenReturn(350);
                    org.mockito.Mockito.lenient().when(malformedVocab.getObject("avg_score")).thenReturn(710.0);
                    org.mockito.Mockito.lenient().when(malformedVocab.getInt("score")).thenReturn(700);
                    org.mockito.Mockito.lenient().when(malformedVocab.getInt("attempt_count")).thenReturn(2);
                    return List.of(mapper.mapRow(withVocab, 0), mapper.mapRow(malformedVocab, 1));
                });

        List<MockTestItem> tests = service.listTests("vol-2", null);

        assertEquals(2, tests.size());
        assertEquals("Khó", tests.get(0).difficulty());
        assertEquals(1, tests.get(0).keyVocab().size());
        assertEquals("IMPORT", tests.get(0).creationSource());
        assertEquals(List.of(), tests.get(1).keyVocab());
        assertEquals("MANUAL", tests.get(1).creationSource());
        assertEquals(700, tests.get(1).score());
    }

    @Test
    void mapsAdminSubmissionsAndStudentAttemptHistory() throws Exception {
        UUID submissionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        java.sql.Timestamp completedAt = java.sql.Timestamp.from(java.time.Instant.parse("2026-12-01T10:00:00Z"));
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<MockTestSubmissionDto>>any()))
                .thenAnswer(invocation -> {
                    ResultSet row = mock(ResultSet.class);
                    org.mockito.Mockito.lenient().when(row.getObject("id", UUID.class)).thenReturn(submissionId);
                    org.mockito.Mockito.lenient().when(row.getInt("test_id")).thenReturn(42);
                    org.mockito.Mockito.lenient().when(row.getString("test_title")).thenReturn("Practice Test");
                    org.mockito.Mockito.lenient().when(row.getString("vol_id")).thenReturn("vol-1");
                    org.mockito.Mockito.lenient().when(row.getObject("user_id", UUID.class)).thenReturn(userId);
                    org.mockito.Mockito.lenient().when(row.getString("student_name")).thenReturn("Student");
                    org.mockito.Mockito.lenient().when(row.getString("student_email")).thenReturn("student@test.local");
                    org.mockito.Mockito.lenient().when(row.getInt("score")).thenReturn(800);
                    org.mockito.Mockito.lenient().when(row.getInt("listening_score")).thenReturn(400);
                    org.mockito.Mockito.lenient().when(row.getInt("reading_score")).thenReturn(400);
                    org.mockito.Mockito.lenient().when(row.getInt("correct_count")).thenReturn(160);
                    org.mockito.Mockito.lenient().when(row.getInt("total_count")).thenReturn(200);
                    org.mockito.Mockito.lenient().when(row.getInt("duration_seconds")).thenReturn(3600);
                    org.mockito.Mockito.lenient().when(row.getTimestamp("completed_at")).thenReturn(completedAt);
                    return List.of(((RowMapper<MockTestSubmissionDto>) invocation.getArgument(1)).mapRow(row, 0));
                });
        when(jdbc.query(startsWith("SELECT id, test_id"), ArgumentMatchers.<RowMapper<MockTestAttempt>>any(),
                eq(42), eq(userId))).thenAnswer(invocation -> {
                    ResultSet row = mock(ResultSet.class);
                    org.mockito.Mockito.lenient().when(row.getObject("id", UUID.class)).thenReturn(submissionId);
                    org.mockito.Mockito.lenient().when(row.getInt("test_id")).thenReturn(42);
                    org.mockito.Mockito.lenient().when(row.getInt("score")).thenReturn(800);
                    org.mockito.Mockito.lenient().when(row.getInt("listening_score")).thenReturn(400);
                    org.mockito.Mockito.lenient().when(row.getInt("reading_score")).thenReturn(400);
                    org.mockito.Mockito.lenient().when(row.getInt("correct_count")).thenReturn(160);
                    org.mockito.Mockito.lenient().when(row.getInt("total_count")).thenReturn(200);
                    org.mockito.Mockito.lenient().when(row.getInt("duration_seconds")).thenReturn(3600);
                    org.mockito.Mockito.lenient().when(row.getTimestamp("completed_at")).thenReturn(completedAt);
                    return List.of(((RowMapper<MockTestAttempt>) invocation.getArgument(1)).mapRow(row, 0));
                });

        MockTestSubmissionDto submission = service.listAllSubmissions(null).getFirst();
        MockTestAttempt attempt = service.getHistoryAttempts(42, userId).getFirst();

        assertEquals("Practice Test", submission.testTitle());
        assertEquals("student@test.local", submission.studentEmail());
        assertEquals("Đã chấm điểm", submission.status());
        assertEquals(submissionId, attempt.id());
        assertEquals(800, attempt.score());
        assertEquals(completedAt.toInstant(), attempt.completedAt());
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

    @Test
    void collectionCreateAndDeleteValidateConflictsAndMissingRows() {
        assertThrows(ResponseStatusException.class, () -> service.createCollection(null));
        assertThrows(ResponseStatusException.class, () -> service.createCollection(
                new MockTestCollectionUpsertRequest("c1", " ", "d", 2024, "blue", 1, true)));

        when(jdbc.queryForObject("SELECT COUNT(*) FROM mock_test_collections WHERE id = ?", Integer.class, "ets_2025"))
                .thenReturn(1);
        assertThrows(ResponseStatusException.class, () -> service.createCollection(
                new MockTestCollectionUpsertRequest(null, "ETS 2025", "d", 2025, "blue", 1, true)));

        when(jdbc.queryForObject("SELECT COUNT(*) FROM mock_test_items WHERE vol_id = ?", Integer.class, "vol3"))
                .thenReturn(2, 2, 2, 0);
        assertThrows(ResponseStatusException.class, () -> service.deleteCollection("vol3", null));
        assertThrows(ResponseStatusException.class, () -> service.deleteCollection("vol3", "vol3"));

        when(jdbc.queryForObject("SELECT COUNT(*) FROM mock_test_collections WHERE id = ?", Integer.class, "missing"))
                .thenReturn(0);
        assertThrows(ResponseStatusException.class, () -> service.deleteCollection("vol3", "missing"));

        when(jdbc.update("DELETE FROM mock_test_collections WHERE id = ?", "vol3")).thenReturn(0);
        assertThrows(ResponseStatusException.class, () -> service.deleteCollection("vol3", null));
    }

    private MockTestUpsertRequest request(String status) {
        return new MockTestUpsertRequest(
                "vol2", "Practice 1", "Trung bình", "Instructions", 90, status, List.of());
    }
}

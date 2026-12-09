package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.toeic.ai.toeic_api.mocktest.MockTestImportRequest;
import com.toeic.ai.toeic_api.mocktest.MockTestImportResult;
import com.toeic.ai.toeic_api.mocktest.MockTestService;
import com.toeic.ai.toeic_api.reading.ReadingService;
import com.toeic.ai.toeic_api.vocabulary.VocabularyAdminService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@RecordApplicationEvents
class QuestionBankAggregationIntegrationTest {

    private MockMvc mockMvc;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private QuestionBankAggregationService aggregationService;

    @Autowired
    private QuestionBankVocabularyService qbVocabService;

    @Autowired
    private QuestionBankService questionBankService;

    @Autowired
    private MockTestService mockTestService;

    @Autowired
    private ReadingService readingService;

    @Autowired
    private VocabularyAdminService vocabularyAdminService;

    @Autowired
    private QuestionBankConflictService conflictService;

    @Autowired
    private com.toeic.ai.toeic_api.billing.EntitlementService entitlementService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ApplicationEvents applicationEvents;

    private String adminEmail;
    private String studentEmail;
    private String teacherEmail;
    private UUID adminId;
    private Integer nonTransactionalTestId;
    private String nonTransactionalVocabSetId;
    private UUID nonTransactionalVocabSessionId;
    private Integer nonTransactionalVocabMockTestId;
    private String nonTransactionalReadingCardId;
    private String nonTransactionalGrammarSourceId;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
        adminId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID teacherId = UUID.randomUUID();
        adminEmail = "agg-admin-" + adminId + "@test.local";
        studentEmail = "agg-student-" + studentId + "@test.local";
        teacherEmail = "qb-aggregation-teacher-" + teacherId + "@test.local";
        jdbc.update("""
                INSERT INTO users (id, email, password_hash, full_name, role, status)
                VALUES (?, ?, 'unused', 'Agg Admin', 'ADMIN', 'ACTIVE'),
                       (?, ?, 'unused', 'Agg Student', 'STUDENT', 'ACTIVE'),
                       (?, ?, 'unused', 'Agg Teacher', 'TEACHER', 'ACTIVE')
                """, adminId, adminEmail, studentId, studentEmail, teacherId, teacherEmail);
    }

    @AfterEach
    void cleanUpNonTransactionalMockTest() {
        if (nonTransactionalReadingCardId != null) {
            jdbc.update("DELETE FROM question_bank_sources WHERE source_type = 'READING_CARD' AND source_id = ?",
                    nonTransactionalReadingCardId);
            jdbc.update("DELETE FROM question_bank_sources WHERE source_type = 'GRAMMAR_TOPIC' AND source_id = ?",
                    nonTransactionalGrammarSourceId);
            jdbc.update("DELETE FROM toeic_question_bank WHERE source_type = 'GRAMMAR_TOPIC' AND source_id = ?",
                    nonTransactionalGrammarSourceId);
            jdbc.update("DELETE FROM reading_exercise_cards WHERE id = ?", nonTransactionalReadingCardId);
            nonTransactionalReadingCardId = null;
            nonTransactionalGrammarSourceId = null;
        }
        if (nonTransactionalVocabSetId != null) {
            jdbc.update("DELETE FROM question_bank_sources WHERE source_id IN (?, ?)",
                    nonTransactionalVocabSetId,
                    nonTransactionalVocabSessionId == null ? "" : nonTransactionalVocabSessionId.toString());
            if (nonTransactionalVocabMockTestId != null) {
                jdbc.update("DELETE FROM mock_test_question_links WHERE test_id = ?", nonTransactionalVocabMockTestId);
                jdbc.update("DELETE FROM mock_test_items WHERE id = ?", nonTransactionalVocabMockTestId);
            }
            if (nonTransactionalVocabSessionId != null) {
                jdbc.update("DELETE FROM vocabulary_game_sessions WHERE id = ?", nonTransactionalVocabSessionId);
            }
            jdbc.update("""
                    DELETE FROM toeic_question_bank q
                    WHERE q.source_type IN ('VOCAB_WORD_QUIZ', 'VOCAB_GAME')
                      AND q.source_id IN (?, ?)
                    """, nonTransactionalVocabSetId,
                    nonTransactionalVocabSessionId == null ? "" : nonTransactionalVocabSessionId.toString());
            jdbc.update("DELETE FROM vocabulary_test_sets WHERE id = ?", nonTransactionalVocabSetId);
            nonTransactionalVocabSetId = null;
            nonTransactionalVocabSessionId = null;
            nonTransactionalVocabMockTestId = null;
        }
        if (nonTransactionalTestId != null) {
            String testId = String.valueOf(nonTransactionalTestId);
            jdbc.update("""
                    DELETE FROM question_bank_sources
                    WHERE (source_type = 'MOCK_TEST' AND source_id = ?)
                       OR (source_type = 'READING_CARD' AND source_id IN (
                            SELECT id FROM reading_exercise_cards WHERE origin_test_id = ?))
                       OR (source_type = 'LISTENING_DICTATION_CARD' AND source_id IN (
                            SELECT id FROM listening_dictation_cards WHERE origin_test_id = ?))
                    """, testId, nonTransactionalTestId, nonTransactionalTestId);
            jdbc.update("DELETE FROM mock_test_question_links WHERE test_id = ?", nonTransactionalTestId);
            jdbc.update("DELETE FROM listening_dictation_cards WHERE origin_test_id = ?", nonTransactionalTestId);
            jdbc.update("DELETE FROM reading_exercise_cards WHERE origin_test_id = ?", nonTransactionalTestId);
            jdbc.update("""
                    DELETE FROM toeic_question_bank q
                    WHERE q.source_type = 'MOCK_TEST' AND q.source_id = ?
                      AND NOT EXISTS (
                          SELECT 1 FROM question_bank_sources s WHERE s.question_id = q.id AND s.deleted_at IS NULL)
                    """, testId);
            jdbc.update("DELETE FROM mock_test_items WHERE id = ?", nonTransactionalTestId);
            nonTransactionalTestId = null;
        }
        if (adminEmail != null) {
            jdbc.update("DELETE FROM users WHERE email IN (?, ?, ?)", adminEmail, studentEmail, teacherEmail);
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void mockTestImportAndSubmoduleSyncReuseCanonicalQuestionsWithoutRecursiveCopies() {
        List<MockTestImportRequest.MockTestImportQuestionItem> items = sevenPartItems("Loop check Q5");
        MockTestImportRequest firstRequest = new MockTestImportRequest(
                "vol1", "QB Loop " + UUID.randomUUID(), "Trung bình", null, 120, "DRAFT",
                false, true, items, List.of(), false);
        MockTestImportResult first = mockTestService.importMockTest(firstRequest);
        nonTransactionalTestId = first.test().id();
        String mockSourceId = String.valueOf(first.test().id());
        List<Long> mockQuestionIds = jdbc.query("""
                SELECT question_id FROM mock_test_question_links
                WHERE test_id = ? ORDER BY question_num
                """, (rs, rowNum) -> rs.getLong(1), first.test().id());
        assertThat(mockQuestionIds).hasSize(7);
        assertThat(first.readingSyncedCards()).isPositive();
        assertThat(first.listeningSyncedCards()).isPositive();

        List<String> readingCardIds = jdbc.query("""
                SELECT id FROM reading_exercise_cards WHERE origin_test_id = ?
                """, (rs, rowNum) -> rs.getString(1), first.test().id());
        List<String> listeningCardIds = jdbc.query("""
                SELECT id FROM listening_dictation_cards WHERE origin_test_id = ?
                """, (rs, rowNum) -> rs.getString(1), first.test().id());
        assertThat(readingCardIds).isNotEmpty();
        assertThat(listeningCardIds).isNotEmpty();
        long sourceChangedEventsAfterFirst = applicationEvents.stream(QuestionSourceChangedEvent.class).count();
        long aggregationEventsAfterFirst = applicationEvents.stream(QuestionBankAggregationRequestedEvent.class).count();
        assertThat(sourceChangedEventsAfterFirst).isEqualTo(1);
        assertThat(aggregationEventsAfterFirst).isEqualTo(readingCardIds.size() + listeningCardIds.size());

        for (String cardId : readingCardIds) {
            List<Long> linkedQuestions = jdbc.query("""
                    SELECT question_id FROM question_bank_sources
                    WHERE source_type = 'READING_CARD' AND source_id = ? AND deleted_at IS NULL
                    """, (rs, rowNum) -> rs.getLong(1), cardId);
            assertThat(linkedQuestions).isNotEmpty().allMatch(mockQuestionIds::contains);
        }
        for (String cardId : listeningCardIds) {
            List<Long> linkedQuestions = jdbc.query("""
                    SELECT question_id FROM question_bank_sources
                    WHERE source_type = 'LISTENING_DICTATION_CARD' AND source_id = ? AND deleted_at IS NULL
                    """, (rs, rowNum) -> rs.getLong(1), cardId);
            assertThat(linkedQuestions).isNotEmpty().allMatch(mockQuestionIds::contains);
        }

        Integer sourceLinkCount = jdbc.queryForObject("""
                SELECT count(*) FROM question_bank_sources
                WHERE deleted_at IS NULL AND (
                    (source_type = 'MOCK_TEST' AND source_id = ?)
                    OR (source_type = 'READING_CARD' AND source_id = ANY (?))
                    OR (source_type = 'LISTENING_DICTATION_CARD' AND source_id = ANY (?)))
                """, Integer.class, mockSourceId, readingCardIds.toArray(String[]::new),
                listeningCardIds.toArray(String[]::new));
        Integer currentCount = jdbc.queryForObject("""
                SELECT count(*) FROM toeic_question_bank
                WHERE source_type = 'MOCK_TEST' AND source_id = ? AND is_current = TRUE AND deleted_at IS NULL
                """, Integer.class, mockSourceId);

        MockTestImportResult repeated = mockTestService.importMockTest(new MockTestImportRequest(
                firstRequest.volId(), firstRequest.title(), firstRequest.difficulty(), firstRequest.description(),
                firstRequest.durationMinutes(), firstRequest.status(), true, true, items, List.of(), false));
        assertThat(repeated.test().id()).isEqualTo(first.test().id());
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM question_bank_sources
                WHERE deleted_at IS NULL AND (
                    (source_type = 'MOCK_TEST' AND source_id = ?)
                    OR (source_type = 'READING_CARD' AND source_id = ANY (?))
                    OR (source_type = 'LISTENING_DICTATION_CARD' AND source_id = ANY (?)))
                """, Integer.class, mockSourceId, readingCardIds.toArray(String[]::new),
                listeningCardIds.toArray(String[]::new))).isEqualTo(sourceLinkCount);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM toeic_question_bank
                WHERE source_type = 'MOCK_TEST' AND source_id = ? AND is_current = TRUE AND deleted_at IS NULL
                """, Integer.class, mockSourceId)).isEqualTo(currentCount);
        assertThat(applicationEvents.stream(QuestionSourceChangedEvent.class).count())
                .isEqualTo(sourceChangedEventsAfterFirst);
        List<QuestionBankAggregationRequestedEvent> aggregationEvents =
                applicationEvents.stream(QuestionBankAggregationRequestedEvent.class).toList();
        assertThat(aggregationEvents).hasSize((int) aggregationEventsAfterFirst + 1);
        QuestionBankAggregationRequestedEvent recheckedConflict = aggregationEvents.getLast();
        assertThat(recheckedConflict.sourceType()).isEqualTo("READING_CARD");
        assertThat(readingCardIds).contains(recheckedConflict.sourceId());
    }

    @Test
    void importMockTestRejectsPublishedOrAttemptedWith409AndReportsPerQuestionOutcomes() {
        List<MockTestImportRequest.MockTestImportQuestionItem> items = sevenPartItems("Draft Q5");
        MockTestImportRequest initialRequest = new MockTestImportRequest(
                "vol1", "Agg Mock Outcomes", "Trung bình", null, 120, "DRAFT",
                false, false, items, List.of(), false);
        MockTestImportResult created = mockTestService.importMockTest(initialRequest);
        int testId = created.test().id();

        assertThat(created.questionOutcomes()).hasSize(7);
        assertThat(created.questionOutcomes()).allMatch(o -> "CREATED".equals(o.action()));
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM question_bank_sources
                WHERE source_type = 'MOCK_TEST' AND source_id = ? AND deleted_at IS NULL
                """, Integer.class, String.valueOf(testId))).isEqualTo(7);

        MockTestImportResult repeated = mockTestService.importMockTest(new MockTestImportRequest(
                "vol1", "Agg Mock Outcomes", "Trung bình", null, 120, "DRAFT",
                true, false, items, List.of(), false));
        assertThat(repeated.questionOutcomes()).allMatch(o -> "UPDATED_IN_PLACE".equals(o.action()));
        assertThat(repeated.questionOutcomes().stream()
                .map(outcome -> java.util.Objects.requireNonNull(outcome).questionId()))
                .containsExactlyElementsOf(created.questionOutcomes().stream()
                        .map(outcome -> java.util.Objects.requireNonNull(outcome).questionId()).toList());
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM toeic_question_bank
                WHERE source_type = 'MOCK_TEST' AND source_id = ? AND is_current = TRUE AND deleted_at IS NULL
                """, Integer.class, String.valueOf(testId))).isEqualTo(7);

        Long q101Id = created.questionOutcomes().stream()
                .filter(o -> o.questionNum() == 101).findFirst().orElseThrow().questionId();
        jdbc.update("UPDATE toeic_question_bank SET edited_by_admin = TRUE WHERE id = ?", q101Id);

        // Overwrite DRAFT without overrideEdited -> q101 SKIPPED_EDITED, others UPDATED_IN_PLACE
        MockTestImportResult updated = mockTestService.importMockTest(new MockTestImportRequest(
                "vol1", "Agg Mock Outcomes", "Trung bình", null, 120, "DRAFT",
                true, false, sevenPartItems("Attempt overwrite Q5"), List.of(), false));
        var outcome101Skip = updated.questionOutcomes().stream().filter(o -> o.questionNum() == 101).findFirst().orElseThrow();
        assertThat(outcome101Skip.action()).isEqualTo("SKIPPED_EDITED");
        assertThat(outcome101Skip.questionId()).isEqualTo(q101Id);

        // Overwrite with overrideEdited=true -> NEW_VERSION_OVERRIDE
        MockTestImportResult overridden = mockTestService.importMockTest(new MockTestImportRequest(
                "vol1", "Agg Mock Outcomes", "Trung bình", null, 120, "DRAFT",
                true, false, sevenPartItems("Overridden Q5"), List.of(), true));
        var outcome101Override = overridden.questionOutcomes().stream().filter(o -> o.questionNum() == 101).findFirst().orElseThrow();
        assertThat(outcome101Override.action()).isEqualTo("NEW_VERSION_OVERRIDE");
        assertThat(outcome101Override.questionId()).isNotEqualTo(q101Id);

        // Mark test PUBLISHED -> overwrite must fail with 409
        jdbc.update("UPDATE mock_test_items SET status = 'PUBLISHED' WHERE id = ?", testId);
        assertThatThrownBy(() -> mockTestService.importMockTest(new MockTestImportRequest(
                "vol1", "Agg Mock Outcomes", "Trung bình", null, 120, "DRAFT",
                true, false, sevenPartItems("Blocked"), List.of(), false)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void aggregationSyncRespectsIdempotencyEditedLockedOrphanedSoftDeleteAndOriginGuards() {
        String cardId = "agg-rd-" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("""
                INSERT INTO reading_exercise_cards (id, title, category, sub_category, status, total_questions, sample_questions)
                VALUES (?, 'Agg Reading Card', 'part5', 'word_types', 'published', 2, '[]'::jsonb)
                """, cardId);

        var q1 = new QuestionBankAggregationService.SourceQuestion(
                "rq-1", "PART_5", "She ____ the report yesterday.", null, null, null, null,
                Map.of("A", "finish", "B", "finished", "C", "finishing", "D", "finishes"),
                Map.of(), "B", "Past simple", null, null, null, List.of(), "EASY", null, null, null);
        var q2 = new QuestionBankAggregationService.SourceQuestion(
                "rq-2", "PART_5", "He ____ to Hanoi tomorrow.", null, null, null, null,
                Map.of("A", "go", "B", "goes", "C", "will go", "D", "went"),
                Map.of(), "C", "Future", null, null, null, List.of(), "UNKNOWN_DIFF", null, null, null);
        var invalidQ = new QuestionBankAggregationService.SourceQuestion(
                "rq-bad", "PART_5", "", null, null, null, null,
                Map.of("A", "onlyA"), Map.of(), "Z", null, null, null, null, List.of(), null, null, null, null);

        var out1 = aggregationService.sync(
                QuestionBankAggregationService.SOURCE_READING_CARD, cardId, "Agg Reading Card", List.of(q1, q2, invalidQ));
        assertThat(out1.createdCount()).isEqualTo(2);
        assertThat(out1.invalidSkippedCount()).isEqualTo(1);
        assertThat(out1.rejectedTotal()).isEqualTo(1);
        assertThat(out1.rejectedQuestions()).singleElement()
                .satisfies(rejected -> {
                    assertThat(rejected.sourceType()).isEqualTo(QuestionBankAggregationService.SOURCE_READING_CARD);
                    assertThat(rejected.sourceId()).isEqualTo(cardId);
                    assertThat(rejected.sourceQuestionKey()).isEqualTo("rq-bad");
                    assertThat(rejected.reason()).isNotBlank();
                });

        // Idempotent second run
        var out2 = aggregationService.sync(
                QuestionBankAggregationService.SOURCE_READING_CARD, cardId, "Agg Reading Card", List.of(q1, q2));
        assertThat(out2.createdCount()).isEqualTo(0);

        long id1 = out1.syncedQuestionIds().get(0);
        long id2 = out1.syncedQuestionIds().get(1);

        // Remove q2 from source -> ORPHANED; re-add -> ACTIVE
        var outRemoved = aggregationService.sync(
                QuestionBankAggregationService.SOURCE_READING_CARD, cardId, "Agg Reading Card", List.of(q1));
        assertThat(outRemoved.orphanedCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT source_status FROM toeic_question_bank WHERE id = ?", String.class, id2))
                .isEqualTo("ORPHANED");
        aggregationService.sync(
                QuestionBankAggregationService.SOURCE_READING_CARD, cardId, "Agg Reading Card", List.of(q1, q2));
        assertThat(jdbc.queryForObject("SELECT source_status FROM toeic_question_bank WHERE id = ?", String.class, id2))
                .isEqualTo("ACTIVE");

        // Soft delete q2 -> re-sync does NOT resurrect it
        questionBankService.deleteQuestion(id2, adminId);
        var outAfterDelete = aggregationService.sync(
                QuestionBankAggregationService.SOURCE_READING_CARD, cardId, "Agg Reading Card", List.of(q1, q2));
        assertThat(outAfterDelete.skippedSoftDeletedCount()).isEqualTo(1);

        // Mark q1 edited_by_admin = true -> sync does NOT overwrite
        jdbc.update("UPDATE toeic_question_bank SET edited_by_admin = TRUE WHERE id = ?", id1);
        var q1Changed = new QuestionBankAggregationService.SourceQuestion(
                "rq-1", "PART_5", "Changed text should not overwrite", null, null, null, null,
                q1.options(), Map.of(), "B", "Past simple", null, null, null, List.of(), "MEDIUM", null, null, null);
        var outEdited = aggregationService.sync(
                QuestionBankAggregationService.SOURCE_READING_CARD, cardId, "Agg Reading Card", List.of(q1Changed));
        assertThat(outEdited.skippedEditedCount()).isEqualTo(1);

        // Mock-synced cards must still reconcile their source link without creating a copy.
        String syncedCardId = "agg-rd-sync-" + UUID.randomUUID().toString().substring(0, 6);
        jdbc.update("""
                INSERT INTO reading_exercise_cards (id, title, category, sub_category, status, total_questions, sample_questions, origin_test_id)
                VALUES (?, 'Synced Card', 'part5', 'word_types', 'published', 1, '[]'::jsonb, 123)
                """, syncedCardId);
        var outSkippedOrigin = aggregationService.sync(
                QuestionBankAggregationService.SOURCE_READING_CARD, syncedCardId, "Synced Card", List.of(q1));
        assertThat(outSkippedOrigin.skippedByOriginTest()).isFalse();
        assertThat(outSkippedOrigin.skippedByReason())
                .containsEntry("LINKED_EXISTING_CONTENT", 1);

        // deleteCard marks remaining active questions ORPHANED in same transaction
        readingService.deleteCard(cardId);
        assertThat(jdbc.queryForObject("SELECT source_status FROM toeic_question_bank WHERE id = ?", String.class, id1))
                .isEqualTo("ACTIVE");
    }

    @Test
    void syncPreservesManualDecisionsAndDifficultyAndPropagatesStimulusStatus() {
        String sourceId = "status-" + UUID.randomUUID().toString().substring(0, 8);
        Map<String, String> options = Map.of("A", "A", "B", "B", "C", "C", "D", "D");
        var q1 = new QuestionBankAggregationService.SourceQuestion(
                "status-1", "PART_7", "Which item is mentioned?", "Shared passage", null, null, null,
                options, Map.of(), "A", null, null, null, null, List.of(), "650-750", null,
                null, null, true, null);
        var q2 = new QuestionBankAggregationService.SourceQuestion(
                "status-2", "PART_7", "What is the purpose?", "Shared passage", null, null, null,
                options, Map.of(), "B", null, null, null, null, List.of(), "650-750", null,
                null, null, true, null);

        var firstSync = aggregationService.sync(
                QuestionBankAggregationService.SOURCE_READING_CARD, sourceId, "Status test", List.of(q1, q2));
        long q1Id = firstSync.syncedQuestionIds().get(0);
        long q2Id = firstSync.syncedQuestionIds().get(1);
        Long stimulusId = jdbc.queryForObject(
                "SELECT stimulus_id FROM toeic_question_bank WHERE id = ?", Long.class, q1Id);
        assertThat(stimulusId).isNotNull();
        assertThat(jdbc.queryForObject(
                "SELECT stimulus_id FROM toeic_question_bank WHERE id = ?", Long.class, q2Id)).isEqualTo(stimulusId);
        assertThat(jdbc.queryForObject(
                "SELECT approval_status FROM toeic_question_bank WHERE id = ?", String.class, q1Id))
                .isEqualTo("APPROVED");

        jdbc.update("""
                UPDATE toeic_question_bank
                SET difficulty = '550-650', difficulty_source = 'MANUAL',
                    approval_status = 'REJECTED', status_set_by_admin = TRUE
                WHERE id = ?
                """, q1Id);
        var changedDifficulty = new QuestionBankAggregationService.SourceQuestion(
                "status-1", "PART_7", "Which item is mentioned?", "Shared passage", null, null, null,
                options, Map.of(), "A", null, null, null, null, List.of(), "850-900+", null,
                null, null, true, null);
        aggregationService.sync(
                QuestionBankAggregationService.SOURCE_READING_CARD, sourceId, "Status test",
                List.of(changedDifficulty, q2));

        assertThat(jdbc.queryForObject(
                "SELECT approval_status FROM toeic_question_bank WHERE id = ?", String.class, q1Id))
                .isEqualTo("REJECTED");
        assertThat(jdbc.queryForObject(
                "SELECT difficulty FROM toeic_question_bank WHERE id = ?", String.class, q1Id))
                .isEqualTo("550-650");
        assertThat(jdbc.queryForObject(
                "SELECT difficulty_source FROM toeic_question_bank WHERE id = ?", String.class, q1Id))
                .isEqualTo("MANUAL");
        assertThat(jdbc.queryForObject(
                "SELECT approval_status FROM toeic_question_bank WHERE id = ?", String.class, q2Id))
                .isEqualTo("REJECTED");
    }

    @Test
    void unpublishingSourceDemotesUnlockedQuestionButPreservesLockedApprovalWithWarning() {
        String sourceId = "unpublish-" + UUID.randomUUID().toString().substring(0, 8);
        Map<String, String> options = Map.of("A", "A", "B", "B", "C", "C", "D", "D");
        var publishedQuestion = new QuestionBankAggregationService.SourceQuestion(
                "unpublish-1", "PART_5", "Published source question?", null, null, null, null,
                options, Map.of(), "A", null, null, null, null, List.of(), "650-750", null,
                null, null, true, null);
        var lockedQuestion = new QuestionBankAggregationService.SourceQuestion(
                "unpublish-2", "PART_5", "Another published source question?", null, null, null, null,
                options, Map.of(), "A", null, null, null, null, List.of(), "650-750", null,
                null, null, true, null);
        var initialSync = aggregationService.sync(
                QuestionBankAggregationService.SOURCE_READING_CARD, sourceId, "Unpublish test",
                List.of(publishedQuestion, lockedQuestion));
        long unlockedId = initialSync.syncedQuestionIds().get(0);
        long lockedId = initialSync.syncedQuestionIds().get(1);
        int publishedTestId = jdbc.queryForObject("""
                INSERT INTO mock_test_items (vol_id, title, difficulty, status)
                VALUES ('vol1', 'Locked unpublish test', 'MEDIUM', 'PUBLISHED')
                RETURNING id
                """, Integer.class);
        jdbc.update("INSERT INTO mock_test_question_links (test_id, question_id, question_num) VALUES (?, ?, 102)",
                publishedTestId, lockedId);

        var unpublishedQuestion = new QuestionBankAggregationService.SourceQuestion(
                "unpublish-1", "PART_5", "Published source question?", null, null, null, null,
                options, Map.of(), "A", null, null, null, null, List.of(), "650-750", null,
                null, null, false, "Source unpublished");
        var unpublishedLockedQuestion = new QuestionBankAggregationService.SourceQuestion(
                "unpublish-2", "PART_5", "Another published source question?", null, null, null, null,
                options, Map.of(), "A", null, null, null, null, List.of(), "650-750", null,
                null, null, false, "Source unpublished");
        aggregationService.sync(
                QuestionBankAggregationService.SOURCE_READING_CARD, sourceId, "Unpublish test",
                List.of(unpublishedQuestion, unpublishedLockedQuestion));
        assertThat(jdbc.queryForObject(
                "SELECT approval_status FROM toeic_question_bank WHERE id = ?", String.class, unlockedId))
                .isEqualTo("DRAFT");
        assertThat(jdbc.queryForObject(
                "SELECT approval_status FROM toeic_question_bank WHERE id = ?", String.class, lockedId))
                .isEqualTo("APPROVED");
        assertThat(jdbc.queryForObject(
                "SELECT status_reason FROM toeic_question_bank WHERE id = ?", String.class, lockedId))
                .contains("khóa");
    }

    @Test
    void originBackfillDryRunProcessesOnlyRequestedSourceFamily() {
        String readingId = "origin-read-" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("""
                INSERT INTO reading_exercise_cards (id, title, category, sub_category, status, total_questions, sample_questions)
                VALUES (?, 'Origin backfill Reading', 'part5', 'word_types', 'draft', 1,
                        '[{"id":"invalid-row","question":"","options":["only-one"],"correctIndex":4}]'::jsonb)
                """, readingId);
        jdbc.update("""
                INSERT INTO grammar_topics (id, code, title, status, difficulty, part, questions)
                VALUES (?, ?, 'Origin backfill Grammar', 'DRAFT', 'MEDIUM', 'Part 5', '[]'::jsonb)
                """, "origin-grammar-" + UUID.randomUUID(), "OG-" + UUID.randomUUID().toString().substring(0, 8));

        int readingSources = jdbc.queryForObject("""
                SELECT count(*) FROM reading_exercise_cards WHERE origin_test_id IS NULL
                """, Integer.class);
        var report = aggregationService.backfillOrigin("READING", true, 500, 0, adminId);

        assertThat(report.dryRun()).isTrue();
        assertThat(report.totalSourcesScanned()).isEqualTo(readingSources);
        assertThat(report.errors()).allMatch(error ->
                QuestionBankAggregationService.SOURCE_READING_CARD.equals(error.sourceType()));
        assertThat(report.rejectedTotal()).isEqualTo(1);
        assertThat(report.rejectedQuestions()).singleElement()
                .satisfies(rejected -> {
                    assertThat(rejected.sourceType()).isEqualTo(QuestionBankAggregationService.SOURCE_READING_CARD);
                    assertThat(rejected.sourceId()).isEqualTo(readingId);
                    assertThat(rejected.sourceQuestionKey()).isEqualTo("invalid-row");
                    assertThat(rejected.reason()).isNotBlank();
                });
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM toeic_question_bank WHERE source_id = ?", Integer.class, readingId))
                .isZero();
    }

    @Test
    void reconcilesLegacyListeningNumericKeysAsMatchedAndUnmatchedWithoutMutation() {
        String cardId = "legacy-reconcile-" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("""
                INSERT INTO listening_dictation_cards
                    (id, title, test_number, part, year, total_questions, status, publication_status)
                VALUES (?, 'Legacy reconcile', 1, 'Part 2', '2026', 1, 'NOT_STARTED', 'DRAFT')
                """, cardId);
        jdbc.update("""
                INSERT INTO listening_dictation_questions
                    (card_id, question_index, part, question_text, audio_url, full_transcript, options, correct_answer)
                VALUES (?, 0, 'Part 2', 'Where is the meeting?', '/reconcile.mp3', 'It is upstairs.',
                        '{"A":"Upstairs","B":"Tomorrow"}'::jsonb, 'A')
                """, cardId);
        var source = aggregationService.extractListeningQuestions(cardId).getFirst();
        var synced = aggregationService.sync(
                QuestionBankAggregationService.SOURCE_LISTENING_DICTATION_CARD,
                cardId, "Legacy reconcile", List.of(source));
        long bankId = synced.syncedQuestionIds().getFirst();
        jdbc.update("UPDATE toeic_question_bank SET source_item_key = '0' WHERE id = ?", bankId);

        var report = aggregationService.reconcileListeningLegacyKeysDryRun();

        assertThat(report.dryRun()).isTrue();
        assertThat(report.matchedCount()).isGreaterThanOrEqualTo(1);
        assertThat(report.items()).anySatisfy(item -> {
            assertThat(item.bankQuestionId()).isEqualTo(bankId);
            assertThat(item.legacySourceItemKey()).isEqualTo("0");
            assertThat(item.matchStatus()).isEqualTo("MATCHED");
            assertThat(item.matchedStableKey()).isEqualTo(source.sourceItemKey());
        });
        assertThat(jdbc.queryForObject("SELECT source_item_key FROM toeic_question_bank WHERE id = ?",
                String.class, bankId)).isEqualTo("0");
    }

    @Test
    void backfillReportsDroppedRowsFromReadingListeningGrammarAndVocabularyAdapters() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String readingId = "adapter-read-" + suffix;
        jdbc.update("""
                INSERT INTO reading_exercise_cards
                    (id, title, category, status, total_questions, sample_questions)
                VALUES (?, 'Adapter rejection Reading', 'part5', 'draft', 1,
                        '[{"id":"bad-reading","question":"Choose an answer.","options":["one"],"correctIndex":0}]'::jsonb)
                """, readingId);

        String listeningId = "adapter-listen-" + suffix;
        jdbc.update("""
                INSERT INTO listening_dictation_cards
                    (id, title, test_number, part, year, total_questions, status, publication_status)
                VALUES (?, 'Adapter rejection Listening', 1, 'Part 2', '2025', 1, 'NOT_STARTED', 'DRAFT')
                """, listeningId);
        jdbc.update("""
                INSERT INTO listening_dictation_questions
                    (card_id, question_index, part, question_text, audio_url, full_transcript, options, correct_answer)
                VALUES (?, 0, 'Part 2', 'Where is the office?', '/adapter-test.mp3', 'It is downtown.',
                        '{"A":"Downtown"}'::jsonb, 'A')
                """, listeningId);
        String listeningSourceKey = jdbc.queryForObject(
                "SELECT stable_key FROM listening_dictation_questions WHERE card_id = ?", String.class, listeningId);

        String grammarId = "adapter-grammar-" + suffix;
        jdbc.update("""
                INSERT INTO grammar_topics (id, code, title, status, difficulty, part, questions)
                VALUES (?, ?, 'Adapter rejection Grammar', 'DRAFT', 'MEDIUM', 'Part 5',
                        '[{"id":"bad-grammar","questionText":"Choose the correct form."}]'::jsonb)
                """, grammarId, "AG-" + suffix);

        String quizSetId = "adapter-quiz-" + suffix;
        jdbc.update("""
                INSERT INTO vocabulary_test_sets (id, title, year, category, status, origin)
                VALUES (?, 'Adapter rejection Vocabulary Quiz', '2025', 'TOEIC', 'PUBLISHED', 'MANUAL')
                """, quizSetId);
        String quizWordId = "adapter-quiz-word-" + suffix;
        jdbc.update("""
                INSERT INTO vocabulary_items (id, set_id, word, meaning, level, order_index)
                VALUES (?, ?, 'adapter-word', 'adapter meaning', 'A1', 0)
                """, quizWordId, quizSetId);

        String gameSetId = "adapter-game-" + suffix;
        jdbc.update("""
                INSERT INTO vocabulary_test_sets (id, title, year, category, status, origin)
                VALUES (?, 'Adapter rejection Vocabulary Game', '2025', 'TOEIC', 'PUBLISHED', 'MANUAL')
                """, gameSetId);
        String[] gameWordIds = new String[4];
        for (int i = 0; i < gameWordIds.length; i++) {
            gameWordIds[i] = "adapter-game-word-" + i + "-" + suffix;
            jdbc.update("""
                    INSERT INTO vocabulary_items (id, set_id, word, meaning, example, level, order_index)
                    VALUES (?, ?, ?, ?, 'Choose the suitable word.', 'B1', ?)
                    """, gameWordIds[i], gameSetId, "gameword" + i, "game meaning " + i, i);
        }
        UUID sessionId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO vocabulary_game_sessions (id, user_id, set_id, game_type, total_questions)
                VALUES (?, ?, ?, 'SENTENCE', 1)
                """, sessionId, adminId, gameSetId);
        jdbc.update("""
                INSERT INTO vocabulary_game_session_questions
                    (session_id, question_index, word_id, option_word_ids)
                VALUES (?, 0, ?, ARRAY[?, ?, ?, ?]::text[])
                """, sessionId, gameWordIds[0], gameWordIds[1], gameWordIds[1],
                gameWordIds[2], gameWordIds[3]);

        assertRejected(
                aggregationService.backfillOrigin("READING", true, 500, 0, adminId),
                QuestionBankAggregationService.SOURCE_READING_CARD, readingId, "bad-reading");
        assertRejected(
                aggregationService.backfillOrigin("LISTENING", true, 500, 0, adminId),
                QuestionBankAggregationService.SOURCE_LISTENING_DICTATION_CARD, listeningId,
                listeningSourceKey);
        assertRejected(
                aggregationService.backfillOrigin("GRAMMAR", true, 500, 0, adminId),
                QuestionBankAggregationService.SOURCE_GRAMMAR_TOPIC, grammarId,
                "GRAMMAR-" + grammarId + "-1");
        var vocabReport = aggregationService.backfillOrigin("VOCABULARY", true, 500, 0, adminId);
        assertThat(vocabReport.rejectedQuestions()).anySatisfy(rejected -> {
            assertThat(rejected.sourceType()).isEqualTo(QuestionBankAggregationService.SOURCE_VOCAB_WORD_QUIZ);
            assertThat(rejected.sourceId()).isEqualTo(quizSetId);
            assertThat(rejected.sourceQuestionKey()).isEqualTo("VOCAB-WORD-QUIZ-" + quizWordId);
            assertThat(rejected.reason()).isEqualTo("INSUFFICIENT_DISTRACTORS");
        });
        assertThat(vocabReport.rejectedQuestions()).anySatisfy(rejected -> {
            assertThat(rejected.sourceType()).isEqualTo(QuestionBankAggregationService.SOURCE_VOCAB_GAME);
            assertThat(rejected.sourceId()).isEqualTo(sessionId.toString());
            assertThat(rejected.sourceQuestionKey()).contains(sessionId.toString());
            assertThat(rejected.reason()).isEqualTo("ANSWER_NOT_IN_OPTIONS");
        });
    }

    @Test
    void backfillsValidGrammarQuestionsOnCommitAndHonorsPagingBounds() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String topicId = "backfill-valid-" + suffix;
        String code = "BV-" + suffix;
        jdbc.update("""
                INSERT INTO grammar_topics (id, code, title, status, difficulty, part, questions)
                VALUES (?, ?, 'Valid backfill topic', 'PUBLISHED', 'MEDIUM', 'Part 5',
                        '[{"id":"q1","questionText":"A valid grammar backfill question %s?",
                          "options":{"A":"Yes","B":"No","C":"Maybe","D":"Never"},
                          "correctAnswer":"A","explanation":"Test"}]'::jsonb)
                """.formatted(suffix), topicId, code);

        var dryRun = aggregationService.backfillOrigin("GRAMMAR", true, 0, -5, adminId);
        assertThat(dryRun.dryRun()).isTrue();
        assertThat(dryRun.totalSourcesScanned()).isEqualTo(1);
        assertThat(dryRun.validQuestionsCount()).as("Backfill report: %s", dryRun).isEqualTo(1);
        assertThat(dryRun.createdCount()).as("Backfill report: %s", dryRun).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM toeic_question_bank WHERE source_id = ?",
                Integer.class, topicId)).isZero();

        var committed = aggregationService.backfillOrigin("GRAMMAR", false, 1, 0, adminId);
        assertThat(committed.createdCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM toeic_question_bank WHERE source_id = ?",
                Integer.class, topicId)).isEqualTo(1);
        assertThat(aggregationService.backfillOrigin("GRAMMAR", true, 10, 5000, adminId)
                .totalSourcesScanned()).isZero();
    }

    private void assertRejected(
            QuestionBankAggregationService.BackfillReport report,
            String sourceType,
            String sourceId,
            String sourceQuestionKey) {
        assertThat(report.rejectedQuestions()).anySatisfy(rejected -> {
            assertThat(rejected.sourceType()).isEqualTo(sourceType);
            assertThat(rejected.sourceId()).isEqualTo(sourceId);
            assertThat(rejected.sourceQuestionKey()).isEqualTo(sourceQuestionKey);
            assertThat(rejected.reason()).isNotBlank();
        });
    }

    @Test
    void listeningDictationGroupingAndBankQuestionIdRuleWork() {
        String lCardId = "agg-ls-" + UUID.randomUUID().toString().substring(0, 8);
        String questionSuffix = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO listening_dictation_cards (id, title, test_number, part, year, total_questions, status, publication_status)
                VALUES (?, 'Agg Listening P3', 1, 'Part 3', '2024', 2, 'NOT_STARTED', 'PUBLISHED')
                """, lCardId);
        Long dq1 = jdbc.queryForObject("""
                INSERT INTO listening_dictation_questions (card_id, question_index, part, question_text, audio_url, full_transcript, options, correct_answer)
                VALUES (?, 0, 'Part 3', ?, '/p3_conv.mp3', 'T1', '{"A":"Office","B":"Cafe"}'::jsonb, 'A')
                RETURNING id
                """, Long.class, lCardId, "Where are the speakers? " + questionSuffix);
        Long dq2 = jdbc.queryForObject("""
                INSERT INTO listening_dictation_questions (card_id, question_index, part, question_text, audio_url, full_transcript, options, correct_answer)
                VALUES (?, 1, 'Part 3', ?, '/p3_conv.mp3', 'T1', '{"A":"Call","B":"Email"}'::jsonb, 'B')
                RETURNING id
                """, Long.class, lCardId, "What will they do? " + questionSuffix);

        var items = aggregationService.extractListeningQuestions(lCardId);
        var out1 = aggregationService.sync(
                QuestionBankAggregationService.SOURCE_LISTENING_DICTATION_CARD, lCardId, "Agg Listening P3", items);
        assertThat(out1.createdCount()).isEqualTo(2);

        Long bank1 = jdbc.queryForObject("SELECT bank_question_id FROM listening_dictation_questions WHERE id = ?", Long.class, dq1);
        Long bank2 = jdbc.queryForObject("SELECT bank_question_id FROM listening_dictation_questions WHERE id = ?", Long.class, dq2);
        assertThat(bank1).isNotNull();
        assertThat(bank2).isNotNull();

        Long stim1 = jdbc.queryForObject("SELECT stimulus_id FROM toeic_question_bank WHERE id = ?", Long.class, bank1);
        Long stim2 = jdbc.queryForObject("SELECT stimulus_id FROM toeic_question_bank WHERE id = ?", Long.class, bank2);
        assertThat(stim1).isNotNull().isEqualTo(stim2);

        // Update transcript -> since origin=LISTENING, subsequent sync still updates bank question
        String updatedQuestion = "Where do they work? " + questionSuffix;
        jdbc.update("UPDATE listening_dictation_questions SET question_text = ? WHERE id = ?", updatedQuestion, dq1);
        var out2 = aggregationService.sync(
                QuestionBankAggregationService.SOURCE_LISTENING_DICTATION_CARD,
                lCardId,
                "Agg Listening P3",
                aggregationService.extractListeningQuestions(lCardId));
        assertThat(out2.updatedCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT question_text FROM toeic_question_bank WHERE id = ?", String.class, bank1))
                .isEqualTo(updatedQuestion);
    }

    @Test
    void duplicateListeningQuestionKeepsAndRepairsTheQuestionBankLink() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String firstCardId = "dup-ls-a-" + suffix;
        String secondCardId = "dup-ls-b-" + suffix;
        String questionText = "Where is the office " + suffix + "?";
        String options = "{\"A\":\"Downtown\",\"B\":\"At home\",\"C\":\"At the station\",\"D\":\"At the hotel\"}";

        for (String cardId : List.of(firstCardId, secondCardId)) {
            jdbc.update("""
                    INSERT INTO listening_dictation_cards
                        (id, title, test_number, part, year, total_questions, status, publication_status)
                    VALUES (?, ?, 1, 'PART_3', '2026', 1, 'NOT_STARTED', 'PUBLISHED')
                    """, cardId, "Duplicate listening " + suffix);
            jdbc.update("""
                    INSERT INTO listening_dictation_questions
                        (card_id, question_index, part, question_text, audio_url, full_transcript, options, correct_answer)
                    VALUES (?, 0, 'PART_3', ?, '/shared-audio.mp3', 'The office is downtown.',
                            ?::jsonb, 'A')
                    """, cardId, questionText, options);
        }

        var firstQuestions = aggregationService.extractListeningQuestions(firstCardId);
        var firstOutcome = aggregationService.sync(
                QuestionBankAggregationService.SOURCE_LISTENING_DICTATION_CARD,
                firstCardId, "Duplicate listening " + suffix, firstQuestions);
        assertThat(firstOutcome.createdCount()).isEqualTo(1);
        Long canonicalQuestionId = jdbc.queryForObject(
                "SELECT bank_question_id FROM listening_dictation_questions WHERE card_id = ?",
                Long.class, firstCardId);

        var secondQuestions = aggregationService.extractListeningQuestions(secondCardId);
        var duplicateOutcome = aggregationService.sync(
                QuestionBankAggregationService.SOURCE_LISTENING_DICTATION_CARD,
                secondCardId, "Duplicate listening " + suffix, secondQuestions);
        assertThat(duplicateOutcome.skippedByReason()).containsEntry("LINKED_EXISTING_CONTENT", 1);
        assertThat(jdbc.queryForObject(
                "SELECT bank_question_id FROM listening_dictation_questions WHERE card_id = ?",
                Long.class, secondCardId)).isEqualTo(canonicalQuestionId);

        Long secondListeningQuestionId = jdbc.queryForObject(
                "SELECT id FROM listening_dictation_questions WHERE card_id = ?",
                Long.class, secondCardId);
        jdbc.update("UPDATE listening_dictation_questions SET bank_question_id = NULL WHERE id = ?",
                secondListeningQuestionId);
        secondQuestions = aggregationService.extractListeningQuestions(secondCardId);
        assertThat(aggregationService.areSourceQuestionsUnchanged(
                QuestionBankAggregationService.SOURCE_LISTENING_DICTATION_CARD, secondCardId, secondQuestions))
                .isFalse();

        aggregationService.sync(
                QuestionBankAggregationService.SOURCE_LISTENING_DICTATION_CARD,
                secondCardId, "Duplicate listening " + suffix, secondQuestions);
        assertThat(jdbc.queryForObject(
                "SELECT bank_question_id FROM listening_dictation_questions WHERE id = ?",
                Long.class, secondListeningQuestionId)).isEqualTo(canonicalQuestionId);
    }

    @Test
    void partSevenPassageMarkersAreStoredAsSeparateStimulusPassages() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String cardId = "p7-multi-" + suffix;
        String firstParagraph = "The office will close for maintenance.";
        String secondParagraph = "Employees may work from home on Friday.";
        String passage = "=== Văn bản 1 ===\n" + firstParagraph
                + "\n\n=== Văn bản 2 ===\n" + secondParagraph;
        jdbc.update("""
                INSERT INTO reading_exercise_cards (
                    id, title, category, sub_category, status, total_questions, passage_text,
                    passages, theory, sample_questions, order_index
                ) VALUES (?, 'Part 7 multi passage', 'part7', 'Double passage', 'published', 1, ?,
                          '[]'::jsonb, '{}'::jsonb, ?::jsonb, 0)
                """, cardId, passage, """
                [{"id":"q-%s","question":"When will the office close?","options":["Monday","Thursday","Friday","Sunday"],"correctIndex":2}]
                """.formatted(suffix));

        var questions = aggregationService.extractReadingQuestionsFromCard(cardId);
        assertThat(questions).hasSize(1);
        assertThat(questions.getFirst().passages())
                .extracting(item -> item.get("content"))
                .containsExactly(firstParagraph, secondParagraph);

        var outcome = aggregationService.sync(
                QuestionBankAggregationService.SOURCE_READING_CARD, cardId, "Part 7 multi passage", questions);
        Long stimulusId = jdbc.queryForObject(
                "SELECT stimulus_id FROM toeic_question_bank WHERE id = ?",
                Long.class, outcome.syncedQuestionIds().getFirst());
        String storedPassages = jdbc.queryForObject(
                "SELECT passages::text FROM question_bank_stimuli WHERE id = ?",
                String.class, stimulusId);
        assertThat(storedPassages).contains(firstParagraph, secondParagraph);
    }

    @Test
    void parallelSyncSameSourceDoesNotDuplicate() throws Exception {
        String srcId = "par-" + UUID.randomUUID().toString().substring(0, 8);
        var q = new QuestionBankAggregationService.SourceQuestion(
                "par-1", "PART_5", "Parallel check question", null, null, null, null,
                Map.of("A", "A", "B", "B", "C", "C", "D", "D"), Map.of(), "A", null, null, null, null,
                List.of(), "650-750", null, null, null);
        try {
            var pool = Executors.newFixedThreadPool(2);
            Callable<QuestionBankAggregationService.SyncOutcome> task = () ->
                    aggregationService.syncInNewTx("READING_CARD", srcId, "Parallel", List.of(q));
            Future<QuestionBankAggregationService.SyncOutcome> f1 = pool.submit(task);
            Future<QuestionBankAggregationService.SyncOutcome> f2 = pool.submit(task);
            f1.get();
            f2.get();
            pool.shutdown();

            Integer count = jdbc.queryForObject("""
                    SELECT count(*) FROM question_bank_sources
                    WHERE source_type = 'READING_CARD' AND source_id = ? AND source_question_key = 'par-1'
                      AND deleted_at IS NULL
                    """, Integer.class, srcId);
            assertThat(count).isEqualTo(1);
        } finally {
            jdbc.update("""
                    UPDATE question_bank_sources SET deleted_at = now()
                    WHERE source_type = 'READING_CARD' AND source_id = ?
                    """, srcId);
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void vocabularyWordQuizAndGameInheritSetStatusDifficultyAndNativeLinks() {
            String setId = "qbv-adapter-" + UUID.randomUUID().toString().substring(0, 8);
            nonTransactionalVocabSetId = setId;
            UUID sessionId = UUID.randomUUID();
            nonTransactionalVocabSessionId = sessionId;
            List<String> wordIds = List.of("adp-a-", "adp-b-", "adp-c-", "adp-d-").stream()
                    .map(prefix -> prefix + UUID.randomUUID().toString().substring(0, 8))
                    .toList();
            jdbc.update("""
                    INSERT INTO vocabulary_test_sets (id, title, year, category, status, origin)
                    VALUES (?, 'Question Bank Adapter Test', '2025', 'TOEIC', 'PUBLISHED', 'MANUAL')
                    """, setId);
            for (int i = 0; i < wordIds.size(); i++) {
                jdbc.update("""
                        INSERT INTO vocabulary_items
                            (id, set_id, word, lemma, part_of_speech, pos_norm, meaning, example, level, order_index, approval_status)
                        VALUES (?, ?, ?, ?, 'Noun', 'noun', ?, ?, ?, ?, 'APPROVED')
                        """, wordIds.get(i), setId, "adapterword" + i, "adapterword" + i,
                        "meaning-" + i, "Use ___ in the sentence.", i == 0 ? "A1" : "B1", i);
            }
            jdbc.update("""
                    INSERT INTO vocabulary_game_sessions (id, user_id, set_id, game_type, total_questions)
                    VALUES (?, ?, ?, 'SENTENCE', 1)
                    """, sessionId, adminId, setId);
            jdbc.update("""
                    INSERT INTO vocabulary_game_session_questions (session_id, question_index, word_id, option_word_ids)
                    VALUES (?, 0, ?, ARRAY[?, ?, ?, ?]::text[])
                    """, sessionId, wordIds.getFirst(), wordIds.get(0), wordIds.get(1), wordIds.get(2), wordIds.get(3));

            aggregationService.backfillOrigin("VOCABULARY", false, 100, 0, adminId);
            List<Long> quizQuestionIds = jdbc.query("""
                    SELECT question_id FROM question_bank_sources
                    WHERE source_type = 'VOCAB_WORD_QUIZ' AND source_id = ? AND deleted_at IS NULL
                    ORDER BY source_question_key
                    """, (rs, rowNum) -> rs.getLong(1), setId);
            List<Long> gameQuestionIds = jdbc.query("""
                    SELECT question_id FROM question_bank_sources
                    WHERE source_type = 'VOCAB_GAME' AND source_id = ? AND deleted_at IS NULL
                    """, (rs, rowNum) -> rs.getLong(1), sessionId.toString());
            assertThat(quizQuestionIds).hasSize(4);
            assertThat(gameQuestionIds).hasSize(1);
            long gameQuestionId = gameQuestionIds.getFirst();
            assertThat(jdbc.queryForObject(
                    "SELECT difficulty FROM toeic_question_bank WHERE id = ?", String.class, gameQuestionId))
                    .isEqualTo("450-550");
            assertThat(jdbc.queryForObject("""
                    SELECT link_type FROM question_bank_vocabulary
                    WHERE question_id = ? AND vocabulary_id = ?
                    """, String.class, gameQuestionId, wordIds.getFirst())).isEqualTo("SOURCE_NATIVE");
            assertThat(jdbc.queryForObject(
                    "SELECT approval_status FROM toeic_question_bank WHERE id = ?", String.class, gameQuestionId))
                    .isEqualTo("APPROVED");

            Integer mockTestId = 700000 + Math.abs(UUID.randomUUID().hashCode() % 100000);
            nonTransactionalVocabMockTestId = mockTestId;
            jdbc.update("""
                    INSERT INTO mock_test_items (id, vol_id, title, difficulty, status)
                    VALUES (?, 'vol1', 'Vocab lock check', 'MEDIUM', 'PUBLISHED')
                    """, mockTestId);
            jdbc.update("""
                    INSERT INTO mock_test_question_links (test_id, question_id, question_num)
                    VALUES (?, ?, 1)
                    """, mockTestId, gameQuestionId);
            jdbc.update("UPDATE vocabulary_test_sets SET status = 'DRAFT' WHERE id = ?", setId);
            aggregationService.backfillOrigin("VOCABULARY", false, 100, 0, adminId);
            assertThat(jdbc.queryForObject(
                    "SELECT approval_status FROM toeic_question_bank WHERE id = ?", String.class, gameQuestionId))
                    .isEqualTo("APPROVED");
            assertThat(jdbc.queryForObject(
                    "SELECT status_reason FROM toeic_question_bank WHERE id = ?", String.class, gameQuestionId))
                    .contains("đang khóa");
            assertThat(jdbc.queryForObject(
                    "SELECT approval_status FROM toeic_question_bank WHERE id = ?", String.class, quizQuestionIds.getFirst()))
                    .isEqualTo("DRAFT");
    }

    @Test
    void vocabularyLinkingReconcileManualSoftDeleteMergeAndEndpointsWork() throws Exception {
        String setId = "qbv-set-" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("""
                INSERT INTO vocabulary_test_sets (id, title, year, category, status, origin)
                VALUES (?, 'QB Vocab Set', '2024', 'TOEIC', 'PUBLISHED', 'MANUAL')
                """, setId);
        String wordKeep = "qbv-keep-" + UUID.randomUUID().toString().substring(0, 6);
        String wordMerge = "qbv-merge-" + UUID.randomUUID().toString().substring(0, 6);
        String wordAmb1 = "qbv-amb1-" + UUID.randomUUID().toString().substring(0, 6);
        String wordAmb2 = "qbv-amb2-" + UUID.randomUUID().toString().substring(0, 6);

        jdbc.update("""
                INSERT INTO vocabulary_items (id, set_id, word, lemma, part_of_speech, pos_norm, meaning, approval_status)
                VALUES (?, ?, 'inspect', 'inspect', 'Verb', 'verb', 'kiểm tra', 'APPROVED'),
                       (?, ?, 'inspect', 'inspect', 'v.', 'verb', 'xem xét', 'APPROVED'),
                       (?, ?, 'ambigword', 'ambigword', 'Noun', 'noun', 'nghĩa 1', 'APPROVED'),
                       (?, ?, 'ambigword', 'ambigword', 'Verb', 'verb', 'nghĩa 2', 'APPROVED')
                """, wordKeep, setId, wordMerge, setId, wordAmb1, setId, wordAmb2, setId);

        QuestionBankQuestion q = questionBankService.createQuestion(new QuestionBankQuestionRequest(
                null, "Part 5", "Inspect the shipment.", null, null, null,
                List.of(new QuestionBankOption("A", "Inspect", true), new QuestionBankOption("B", "Ignore", false)),
                "A", "Reading", "650-750", null, "DRAFT"), adminId);
        long qId = Long.parseLong(q.id());
        jdbc.update("""
                UPDATE toeic_question_bank
                SET vocab_list = '[{"word":"inspect","pos":"v"},{"word":"ambigword","pos":""}]'::jsonb
                WHERE id = ?
                """, qId);

        // Dry-run reconcile does not write
        var dryRes = qbVocabService.reconcileLinks(true, List.of(qId), adminId);
        assertThat(dryRes.matchedCount()).isEqualTo(1);
        assertThat(dryRes.skippedAmbiguous()).isEqualTo(1);
        assertThat(qbVocabService.getQuestionVocabulary(qId)).isEmpty();

        // Apply reconcile
        var applyRes = qbVocabService.reconcileLinks(false, List.of(qId), adminId);
        assertThat(applyRes.linksCreated()).isEqualTo(1);
        assertThat(qbVocabService.getQuestionVocabulary(qId)).hasSize(1);
        String linkedWordId = qbVocabService.getQuestionVocabulary(qId).getFirst().vocabularyId();

        // Soft delete link -> reconcile must NOT resurrect it
        qbVocabService.removeLinks(qId, List.of(linkedWordId), adminId);
        assertThat(qbVocabService.getQuestionVocabulary(qId)).isEmpty();
        qbVocabService.reconcileLinks(false, List.of(qId), adminId);
        assertThat(qbVocabService.getQuestionVocabulary(qId)).isEmpty();

        // Merging otherWordId into soft-deleted linkedWordId does NOT resurrect soft-deleted link
        String otherWordId = linkedWordId.equals(wordKeep) ? wordMerge : wordKeep;
        qbVocabService.addManualLinks(qId, List.of(otherWordId), adminId);
        var previewNoResurrect = vocabularyAdminService.previewMerge(linkedWordId, List.of(otherWordId));
        assertThat(previewNoResurrect.questionLinksToMove()).isEqualTo(1);
        var mergedNoResurrect = vocabularyAdminService.mergeWords(linkedWordId, List.of(otherWordId), adminId);
        assertThat(mergedNoResurrect.questionLinksMoved()).isEqualTo(0);
        assertThat(qbVocabService.getQuestionVocabulary(qId)).isEmpty();

        // Fresh keep word receives transferred MANUAL link on merge
        String freshKeepId = "qbv-fresh-" + UUID.randomUUID().toString().substring(0, 6);
        String freshMergeId = "qbv-fmerge-" + UUID.randomUUID().toString().substring(0, 6);
        jdbc.update("""
                INSERT INTO vocabulary_items (id, set_id, word, lemma, part_of_speech, pos_norm, meaning, approval_status)
                VALUES (?, ?, 'deliver', 'deliver', 'Verb', 'verb', 'giao hàng', 'APPROVED'),
                       (?, ?, 'deliver', 'deliver', 'v.', 'verb', 'chuyển phát', 'APPROVED')
                """, freshKeepId, setId, freshMergeId, setId);
        qbVocabService.addManualLinks(qId, List.of(freshMergeId), adminId);
        var mergedTransfer = vocabularyAdminService.mergeWords(freshKeepId, List.of(freshMergeId), adminId);
        assertThat(mergedTransfer.questionLinksMoved()).isEqualTo(1);
        assertThat(qbVocabService.getQuestionVocabulary(qId))
                .anySatisfy(lv -> {
                    assertThat(lv.vocabularyId()).isEqualTo(freshKeepId);
                    assertThat(lv.linkSource()).isEqualTo("MANUAL");
                });

        // Security 401/403 & 200 on new 3b endpoints
        mockMvc.perform(post("/api/admin/question-bank/aggregation/backfill?dryRun=true").with(csrf()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/admin/question-bank/aggregation/backfill?dryRun=true")
                        .with(user(studentEmail).roles("STUDENT")).with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/question-bank/aggregation/backfill?dryRun=true")
                        .with(user(teacherEmail).roles("TEACHER")).with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/question-bank/vocabulary-links/reconcile?dryRun=true")
                        .with(user(studentEmail).roles("STUDENT")).with(csrf()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/question-bank/questions/" + qId + "/vocabulary")
                        .with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].vocabularyId").value(freshKeepId));

        mockMvc.perform(get("/api/admin/vocabulary/words/" + freshKeepId + "/questions")
                        .with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].questionId").value(String.valueOf(qId)));

        mockMvc.perform(post("/api/admin/question-bank/questions/" + qId + "/vocabulary")
                        .with(user(adminEmail).roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vocabularyIds\":[\"" + wordAmb1 + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.successCount").value(1));

        mockMvc.perform(delete("/api/admin/question-bank/questions/" + qId + "/vocabulary")
                        .with(user(adminEmail).roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vocabularyIds\":[\"" + wordAmb1 + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.successCount").value(1));
    }

    @Test
    void stimulusUpdateAndLegacyGroupPreviewCoverMutableAndLegacyRows() {
        long stimulusId = jdbc.queryForObject("""
                INSERT INTO question_bank_stimuli (part, passage, passages)
                VALUES ('PART_7', 'Old passage', '[{"title":"Old"}]'::jsonb)
                RETURNING id
                """, Long.class);

        var updated = questionBankService.updateStimulus(stimulusId,
                new QuestionBankService.StimulusUpdateRequest(
                        " New passage ", " Bilingual text ", " https://audio.test/a.mp3 ",
                        " https://image.test/a.png ", " Transcript ", " Translation ",
                        List.of(Map.of("title", "Updated", "text", "New passage"))), adminId);
        assertThat(updated.passage()).isEqualTo("New passage");
        assertThat(updated.bilingualPassage()).isEqualTo("Bilingual text");
        assertThat(updated.passages()).containsExactly(Map.of("title", "Updated", "text", "New passage"));
        assertThat(updated.audioUrl()).isEqualTo("https://audio.test/a.mp3");

        assertThatThrownBy(() -> questionBankService.updateStimulus(-1,
                new QuestionBankService.StimulusUpdateRequest(null, null, null, null, null, null), adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        int testId = Math.abs(UUID.randomUUID().hashCode());
        jdbc.update("INSERT INTO mock_test_items (id, vol_id, title) VALUES (?, ?, ?)",
                testId, "legacy-" + testId, "Legacy preview fixture");
        long[] contiguous = {
                insertLegacyQuestion("PART_3", "Same passage", "https://audio.test/shared.mp3"),
                insertLegacyQuestion("PART_3", "Same passage", "https://audio.test/shared.mp3")
        };
        jdbc.update("INSERT INTO mock_test_question_links (test_id, question_id, question_num) VALUES (?, ?, 5), (?, ?, 6)",
                testId, contiguous[0], testId, contiguous[1]);

        long[] gapped = {
                insertLegacyQuestion("PART_4", "Gapped passage", "https://audio.test/gap.mp3"),
                insertLegacyQuestion("PART_4", "Gapped passage", "https://audio.test/gap.mp3")
        };
        jdbc.update("INSERT INTO mock_test_question_links (test_id, question_id, question_num) VALUES (?, ?, 10), (?, ?, 12)",
                testId, gapped[0], testId, gapped[1]);

        long[] noTest = {
                insertLegacyQuestion("PART_6", "Unlinked passage", null),
                insertLegacyQuestion("PART_6", "Unlinked passage", null)
        };
        var preview = questionBankService.previewLegacyGroupBackfill();
        assertThat(preview.ungroupedQuestions()).isGreaterThanOrEqualTo(6);
        assertThat(preview.certainGroups()).anySatisfy(group -> {
            assertThat(group.questionIds()).containsExactly(contiguous[0], contiguous[1]);
            assertThat(group.startNum()).isEqualTo(5);
            assertThat(group.endNum()).isEqualTo(6);
        });
        assertThat(preview.uncertainGroups()).anySatisfy(group -> {
            assertThat(group.questionIds()).containsExactly(gapped[0], gapped[1]);
            assertThat(group.reason()).contains("liên tiếp");
        });
        assertThat(preview.uncertainGroups()).anySatisfy(group -> {
            assertThat(group.questionIds()).containsExactly(noTest[0], noTest[1]);
            assertThat(group.testId()).isNull();
        });
    }

    private long insertLegacyQuestion(String part, String passage, String audioUrl) {
        return jdbc.queryForObject("""
                INSERT INTO toeic_question_bank
                    (external_code, part, question_text, passage, audio_url, options, correct_answer)
                VALUES (?, ?, 'Legacy preview question', ?, ?, '{}'::jsonb, 'A')
                RETURNING id
                """, Long.class, "legacy-preview-" + UUID.randomUUID(), part, passage, audioUrl);
    }

    @Test
    void doesNotCreateFalsePositiveConflictForDifferentPassagesInPart3AndPart6() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String p3Stem = "What will the listeners do next (" + suffix + ")?";
        String p2Stem = "Where did you leave the keys (" + suffix + ")?";

        var p3A = new QuestionBankAggregationService.SourceQuestion(
                "p3-a-" + suffix, "PART_3", p3Stem, null, null, "/a1.mp3", null,
                Map.of("A", "View presentation", "B", "Review budget", "C", "Call client", "D", "Sign form"),
                Map.of(), "A", "Exp", "Transcript A: let's view the presentation.", null, null, List.of(), "650-750", null, null, null);
        var p3B = new QuestionBankAggregationService.SourceQuestion(
                "p3-b-" + suffix, "PART_3", p3Stem, null, null, "/a2.mp3", null,
                Map.of("A", "Watch video", "B", "Mail packet", "C", "Book room", "D", "Visit site"),
                Map.of(), "B", "Exp", "Transcript B: please mail the packet.", null, null, List.of(), "650-750", null, null, null);
        var p2A = new QuestionBankAggregationService.SourceQuestion(
                "p2-a-" + suffix, "PART_2", p2Stem, null, null, "/ets_2022/test_1/q7.mp3", null,
                Map.of("A", "On the desk.", "B", "At noon.", "C", "Yes, I did."),
                Map.of(), "A", "Exp", null, null, null, List.of(), "550-650", null, null, null);
        var p2DiffAudio = new QuestionBankAggregationService.SourceQuestion(
                "p2-diff-" + suffix, "PART_2", p2Stem, null, null, "/ets_2022/test_4/q7.mp3", null,
                Map.of("A", "On the desk.", "B", "At noon.", "C", "Yes, I did."),
                Map.of(), "B", "Exp", null, null, null, List.of(), "550-650", null, null, null);
        var p2SameAudioCdn = new QuestionBankAggregationService.SourceQuestion(
                "p2-same-" + suffix, "PART_2", p2Stem, null, null, "https://cdn.example.com/toeic-media/ets_2022/test_1/q7.mp3", null,
                Map.of("A", "On the desk.", "B", "At noon.", "C", "Yes, I did."),
                Map.of(), "B", "Exp", null, null, null, List.of(), "550-650", null, null, null);

        var resA = aggregationService.sync("READING_CARD", "rc-fp-a-" + suffix, "A", List.of(p3A, p2A));
        var resB = aggregationService.sync("READING_CARD", "rc-fp-b-" + suffix, "B", List.of(p3B, p2DiffAudio));
        var resC = aggregationService.sync("READING_CARD", "rc-fp-c-" + suffix, "C", List.of(p2SameAudioCdn));

        Long p3IdA = resA.syncedQuestionIds().get(0);
        Long p3IdB = resB.syncedQuestionIds().get(0);
        Long p2IdA = resA.syncedQuestionIds().get(1);
        Long p2IdDiff = resB.syncedQuestionIds().get(1);
        Long p2IdSame = resC.syncedQuestionIds().get(0);

        Integer p3Conflicts = jdbc.queryForObject("""
                SELECT count(*) FROM question_bank_conflicts
                WHERE question_id_a = LEAST(?, ?) AND question_id_b = GREATEST(?, ?)
                """, Integer.class, p3IdA, p3IdB, p3IdA, p3IdB);
        Integer p2DiffConflicts = jdbc.queryForObject("""
                SELECT count(*) FROM question_bank_conflicts
                WHERE question_id_a = LEAST(?, ?) AND question_id_b = GREATEST(?, ?)
                """, Integer.class, p2IdA, p2IdDiff, p2IdA, p2IdDiff);
        Integer p2SameConflicts = jdbc.queryForObject("""
                SELECT count(*) FROM question_bank_conflicts
                WHERE question_id_a = LEAST(?, ?) AND question_id_b = GREATEST(?, ?)
                """, Integer.class, p2IdA, p2IdSame, p2IdA, p2IdSame);

        assertThat(p3Conflicts).isZero();
        assertThat(p2DiffConflicts).isZero();
        assertThat(p2SameConflicts).isEqualTo(1);
        assertThat(QuestionBankHashUtil.extractMediaIdentity("https://cdn.example.com/toeic-media/ets_2022/test_1/q7.mp3"))
                .isEqualTo(QuestionBankHashUtil.extractMediaIdentity("/ets_2022/test_1/q7.mp3"));
    }

    @Test
    void reevaluateConflictsClosesFalsePositivesKeepsRealAndRollsBack() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        UUID adminId = jdbc.queryForObject("SELECT id FROM users LIMIT 1", UUID.class);

        // False positive pair: PART_6 with different passages
        var p6A = new QuestionBankAggregationService.SourceQuestion(
                "fp6a-" + suffix, "PART_6", "Choose the best word (" + suffix + ").", "Passage A " + suffix, null, null, null,
                Map.of("A", "go", "B", "went", "C", "gone", "D", "going"), Map.of(), "A", "Exp", null, null, null, List.of(), "650-750", null, null, null);
        var p6B = new QuestionBankAggregationService.SourceQuestion(
                "fp6b-" + suffix, "PART_6", "Choose the best word (" + suffix + ").", "Passage B " + suffix, null, null, null,
                Map.of("A", "buy", "B", "bought", "C", "buys", "D", "buying"), Map.of(), "B", "Exp", null, null, null, List.of(), "650-750", null, null, null);
        // Real conflict pair: PART_5 same stem, different answer
        var p5A = new QuestionBankAggregationService.SourceQuestion(
                "rc5a-" + suffix, "PART_5", "Real conflict (" + suffix + ") ___ now.", null, null, null, null,
                Map.of("A", "start", "B", "starts", "C", "started", "D", "starting"), Map.of(), "A", "Exp", null, null, null, List.of(), "650-750", null, null, null);
        var p5B = new QuestionBankAggregationService.SourceQuestion(
                "rc5b-" + suffix, "PART_5", "Real conflict (" + suffix + ") ___ now.", null, null, null, null,
                Map.of("A", "start", "B", "starts", "C", "started", "D", "starting"), Map.of(), "B", "Exp", null, null, null, List.of(), "650-750", null, null, null);

        var rA = aggregationService.sync("READING_CARD", "reev-a-" + suffix, "A", List.of(p6A, p5A));
        var rB = aggregationService.sync("READING_CARD", "reev-b-" + suffix, "B", List.of(p6B, p5B));
        long p6IdA = rA.syncedQuestionIds().get(0);
        long p6IdB = rB.syncedQuestionIds().get(0);
        long p5IdA = rA.syncedQuestionIds().get(1);
        long p5IdB = rB.syncedQuestionIds().get(1);

        // Simulate legacy false-positive conflict row for Part 6
        jdbc.update("""
                INSERT INTO question_bank_conflicts (question_id_a, question_id_b, normalized_stem, status)
                VALUES (LEAST(?, ?), GREATEST(?, ?), ?, 'OPEN')
                ON CONFLICT DO NOTHING
                """, p6IdA, p6IdB, p6IdA, p6IdB, "choose the best word (" + suffix + ").");

        var dry = conflictService.reevaluateOpenConflicts(true, adminId);
        assertThat(dry.candidates()).anyMatch(c -> c.questionIdA() == Math.min(p6IdA, p6IdB) && "DIFFERENT_CONTEXT".equals(c.reason()));
        assertThat(dry.candidates()).noneMatch(c -> c.questionIdA() == Math.min(p5IdA, p5IdB));

        var commit = conflictService.reevaluateOpenConflicts(false, adminId);
        assertThat(commit.batchId()).isNotBlank();
        String p6Status = jdbc.queryForObject(
                "SELECT status FROM question_bank_conflicts WHERE question_id_a = LEAST(?, ?) AND question_id_b = GREATEST(?, ?)",
                String.class, p6IdA, p6IdB, p6IdA, p6IdB);
        String p5Status = jdbc.queryForObject(
                "SELECT status FROM question_bank_conflicts WHERE question_id_a = LEAST(?, ?) AND question_id_b = GREATEST(?, ?)",
                String.class, p5IdA, p5IdB, p5IdA, p5IdB);
        assertThat(p6Status).isEqualTo("AUTO_DISMISSED");
        assertThat(p5Status).isEqualTo("OPEN");

        var rollback = conflictService.rollbackReevaluation(commit.batchId(), adminId);
        assertThat(rollback.reopenedCount()).isGreaterThanOrEqualTo(1);
        String p6Reopened = jdbc.queryForObject(
                "SELECT status FROM question_bank_conflicts WHERE question_id_a = LEAST(?, ?) AND question_id_b = GREATEST(?, ?)",
                String.class, p6IdA, p6IdB, p6IdA, p6IdB);
        assertThat(p6Reopened).isEqualTo("OPEN");
    }

    @Test
    void listUsageSupportsUnlimitedMeteredFeatureWithoutPeriod() {
        String email = "unlimited-pro-" + UUID.randomUUID().toString().substring(0, 8) + "@test.local";
        UUID userId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO users (id, email, password_hash, full_name, role, status, created_at, updated_at, session_version)
                VALUES (?, ?, 'hash', 'Unlimited Pro', 'STUDENT', 'ACTIVE', now(), now(), 1)
                """, userId, email);
        UUID planId = jdbc.queryForObject("SELECT id FROM subscription_plans WHERE code = 'PRO' LIMIT 1", UUID.class);
        String snapshot = """
                {"LISTENING":{"enabled":true,"limit":null,"period":null,"unit":null,"config":{}}}
                """;
        jdbc.update("""
                INSERT INTO user_subscriptions (
                    id, user_id, plan_id, plan_code, plan_name, plan_features, entitlements_snapshot,
                    capability_keys_snapshot, status, start_at, end_at, auto_renew, payment_method,
                    ai_access_mode, max_ai_queries_per_day, created_at, updated_at
                ) VALUES (?, ?, ?, 'PRO', 'Pro', '[]'::jsonb, ?::jsonb, '[]'::jsonb,
                    'ACTIVE', now() - interval '1 day', now() + interval '30 days', false, 'MOCK',
                    'DISABLED', 0, now(), now())
                """, UUID.randomUUID(), userId, planId, snapshot);

        var usage = entitlementService.listUsage(userId);
        assertThat(usage).anyMatch(u -> "LISTENING".equals(u.featureKey()) && u.limit() == null && u.period() == null);
    }

    @Test
    void backfillContentHashesIsIdempotentAfterHashRuleUpgrade() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        var p1 = new QuestionBankAggregationService.SourceQuestion(
                "p1-bf-" + suffix, "PART_1", "Look at the picture (" + suffix + ")", null, null,
                "/ets_2024_lc/test_1/q1.mp3", "/ets_2024_lc/test_1/q1.jpg",
                Map.of("A", "A", "B", "B", "C", "C", "D", "D"),
                Map.of(), "A", "Exp", null, null, null, List.of(), "550-650", null, null, null);
        String sourceKey = "rc-bf-" + suffix;
        var synced = aggregationService.sync("LISTENING_TEST", sourceKey, "Backfill Test", List.of(p1));
        Long qId = synced.syncedQuestionIds().get(0);

        // Simulate legacy row hashed with old rule
        jdbc.update("UPDATE toeic_question_bank SET content_hash = 'legacy-hash-before-v128' WHERE id = ?", qId);

        var dryRun = questionBankService.backfillContentHashes(true, adminId);
        assertThat(dryRun.missingOrChanged()).isGreaterThanOrEqualTo(1);
        assertThat(dryRun.updated()).isZero();

        var applied = questionBankService.backfillContentHashes(false, adminId);
        assertThat(applied.updated()).isGreaterThanOrEqualTo(1);

        var secondRun = questionBankService.backfillContentHashes(false, adminId);
        assertThat(secondRun.missingOrChanged()).isZero();
        assertThat(secondRun.updated()).isZero();

        // Subsequent sync must not create a new question or a new version
        var resync = aggregationService.sync("LISTENING_TEST", sourceKey, "Backfill Test", List.of(p1));
        assertThat(resync.createdCount()).isZero();
        assertThat(resync.versionedCount()).isZero();
        Integer version = jdbc.queryForObject("SELECT version FROM toeic_question_bank WHERE id = ?", Integer.class, qId);
        assertThat(version).isEqualTo(1);
    }

    @Test
    void auditMediaDemotesMissingAndMismatchedApprovedQuestions() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        var listeningQ = new QuestionBankAggregationService.SourceQuestion(
                "lq-aud-" + suffix, "PART_2", "How old is this building? (" + suffix + ")", null, null,
                "/ets_2024_lc/test_99/q7.mp3", null,
                Map.of("A", "A", "B", "B", "C", "C"), Map.of(), "B", "Exp",
                null, null, null, List.of(), "550-650", null, null, null);
        aggregationService.sync(QuestionBankAggregationService.SOURCE_LISTENING_DICTATION_CARD, "lt-aud-" + suffix, "Listening Audit", List.of(listeningQ));

        var mockMismatch = new QuestionBankAggregationService.SourceQuestion(
                "mt-aud-" + suffix, "PART_2", "Why was the meeting canceled? (" + suffix + ")", null, null,
                "/ets_2024_lc/test_99/q7.mp3", null,
                Map.of("A", "A", "B", "B", "C", "C"), Map.of(), "A", "Exp",
                null, null, null, List.of(), "550-650", null, null, null);
        var mtRes = aggregationService.sync("MOCK_TEST", "mt-aud-" + suffix, "ETS 2022 Test", List.of(mockMismatch));
        Long mockQId = mtRes.syncedQuestionIds().get(0);
        jdbc.update("UPDATE toeic_question_bank SET approval_status = 'APPROVED' WHERE id = ?", mockQId);

        var dry = questionBankService.auditMedia(true, "MOCK_TEST", null, false, adminId);
        assertThat(dry.mismatchCount()).isGreaterThanOrEqualTo(1);
        assertThat(dry.demotedCount()).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT approval_status FROM toeic_question_bank WHERE id = ?", String.class, mockQId))
                .isEqualTo("APPROVED");

        var applied = questionBankService.auditMedia(false, "MOCK_TEST", null, false, adminId);
        assertThat(applied.demotedCount()).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT approval_status FROM toeic_question_bank WHERE id = ?", String.class, mockQId))
                .isEqualTo("DRAFT");
        assertThat(jdbc.queryForObject("SELECT status_reason FROM toeic_question_bank WHERE id = ?", String.class, mockQId))
                .contains("nghi gán nhầm");
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void dryRunBackfillMatchesCommitCountsAndSecondRunIsZero() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String cardId = "read-dry-" + suffix;
        String grammarSourceId = "dry-run-shared-" + suffix;
        nonTransactionalReadingCardId = cardId;
        nonTransactionalGrammarSourceId = grammarSourceId;
        Map<String, String> options = Map.of("A", "A", "B", "B", "C", "C", "D", "D");
        var sharedQuestion = new QuestionBankAggregationService.SourceQuestion(
                "shared", "PART_5", "Shared dry-run question " + suffix, null, null, null, null,
                options, Map.of(), "A", "Exp", null, null, null, List.of(),
                "650-750", "Reading (Đọc hiểu)", null, null, true, null);
        aggregationService.syncInNewTx("GRAMMAR_TOPIC", grammarSourceId, "Shared dry-run source", List.of(sharedQuestion));

        jdbc.update("""
                INSERT INTO reading_exercise_cards (id, title, category, sub_category, tag, status, total_questions, sample_questions)
                VALUES (?, 'DryRun Match Card', 'part5', 'word_types', 'Business', 'published', 1,
                        ?::jsonb)
                """, cardId, """
                [
                  {"id":"q1","question":"DryRun match test %s","options":["A","B","C","D"],"correctIndex":0,"explanation":"Exp"},
                  {"id":"shared","question":"Shared dry-run question %s","options":["A","B","C","D"],"correctIndex":0,"explanation":"Exp"}
                ]
                """.formatted(suffix, suffix));
        List<QuestionBankAggregationService.SourceQuestion> sourceQuestions =
                aggregationService.extractReadingQuestionsFromCard(cardId);
        aggregationService.syncInNewTx(
                QuestionBankAggregationService.SOURCE_READING_CARD,
                cardId,
                "DryRun Match Card",
                List.of(sourceQuestions.get(1)));

        List<String> changedSourcesBeforeRun = jdbc.query(
                        "SELECT id FROM reading_exercise_cards WHERE origin_test_id IS NULL ORDER BY id",
                        (rs, rowNum) -> rs.getString(1))
                .stream()
                .filter(sourceId -> !aggregationService.areSourceQuestionsUnchanged(
                        QuestionBankAggregationService.SOURCE_READING_CARD,
                        sourceId,
                        aggregationService.extractReadingQuestionsFromCard(sourceId)))
                .toList();
        var dry1 = aggregationService.backfillOrigin("READING", true, 500, 0, adminId);
        var commit1 = aggregationService.backfillOrigin("READING", false, 500, 0, adminId);
        String decisionDetails = "changedSourcesBeforeRun=" + changedSourcesBeforeRun
                + ", dryRun=" + dry1 + ", commit=" + commit1;
        assertThat(dry1.createdCount()).as(decisionDetails).isEqualTo(commit1.createdCount());
        assertThat(dry1.updatedCount()).as(decisionDetails).isEqualTo(commit1.updatedCount());
        assertThat(dry1.versionedCount()).as(decisionDetails).isEqualTo(commit1.versionedCount());
        assertThat(dry1.skippedByReason()).as(decisionDetails).isEqualTo(commit1.skippedByReason());
        assertThat(dry1.errors()).as(decisionDetails).isEmpty();
        assertThat(commit1.errors()).as(decisionDetails).isEmpty();
        assertThat(commit1.createdCount()).as(decisionDetails).isEqualTo(1);
        assertThat(commit1.updatedCount()).isZero();

        var dry2 = aggregationService.backfillOrigin("READING", true, 500, 0, adminId);
        var commit2 = aggregationService.backfillOrigin("READING", false, 500, 0, adminId);
        assertThat(dry2.createdCount()).isEqualTo(commit2.createdCount());
        assertThat(dry2.updatedCount()).isEqualTo(commit2.updatedCount());
        assertThat(dry2.versionedCount()).isEqualTo(commit2.versionedCount());
        assertThat(dry2.skippedByReason()).isEqualTo(commit2.skippedByReason());
        assertThat(dry2.errors()).isEqualTo(commit2.errors());
        assertThat(dry2.createdCount()).isZero();
        assertThat(dry2.updatedCount()).isZero();
        assertThat(dry2.versionedCount()).isZero();
        assertThat(commit2.createdCount()).isZero();
        assertThat(commit2.updatedCount()).isZero();
        assertThat(commit2.versionedCount()).isZero();
        assertThat(dry2.errors()).isEmpty();
        assertThat(commit2.errors()).isEmpty();
    }

    private List<MockTestImportRequest.MockTestImportQuestionItem> sevenPartItems(String p5Text) {
        Map<String, String> opts = Map.of("A", "Opt A", "B", "Opt B", "C", "Opt C", "D", "Opt D");
        return List.of(
                new MockTestImportRequest.MockTestImportQuestionItem(1, "PART_1", "P1", null, null, "/p1.mp3", "/p1.jpg", opts, null, "A", null, null, null, null, List.of()),
                new MockTestImportRequest.MockTestImportQuestionItem(7, "PART_2", "P2", null, null, "/p2.mp3", null, Map.of("A", "A", "B", "B", "C", "C"), null, "B", null, null, null, null, List.of()),
                new MockTestImportRequest.MockTestImportQuestionItem(32, "PART_3", "P3", null, null, "/p3.mp3", null, opts, null, "A", null, "T", null, null, List.of()),
                new MockTestImportRequest.MockTestImportQuestionItem(71, "PART_4", "P4", null, null, "/p4.mp3", null, opts, null, "D", null, "T", null, null, List.of()),
                new MockTestImportRequest.MockTestImportQuestionItem(101, "PART_5", p5Text, null, null, null, null, opts, null, "A", null, null, null, null, List.of()),
                new MockTestImportRequest.MockTestImportQuestionItem(131, "PART_6", "P6", "Passage 6", null, null, null, opts, null, "B", null, null, null, null, List.of()),
                new MockTestImportRequest.MockTestImportQuestionItem(147, "PART_7", "P7", "Passage 7", null, null, null, opts, null, "C", null, null, null, null, List.of())
        );
    }
}

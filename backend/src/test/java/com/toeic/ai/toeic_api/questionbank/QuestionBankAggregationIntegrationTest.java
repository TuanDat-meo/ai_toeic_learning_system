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

import com.toeic.ai.toeic_api.listening.ListeningService;
import com.toeic.ai.toeic_api.mocktest.MockTestImportRequest;
import com.toeic.ai.toeic_api.mocktest.MockTestImportResult;
import com.toeic.ai.toeic_api.mocktest.MockTestService;
import com.toeic.ai.toeic_api.reading.ReadingService;
import com.toeic.ai.toeic_api.vocabulary.VocabularyAdminService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@Transactional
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
    private ListeningService listeningService;

    @Autowired
    private VocabularyAdminService vocabularyAdminService;

    @Autowired
    private JdbcTemplate jdbc;

    private String adminEmail;
    private String studentEmail;
    private String teacherEmail;
    private UUID adminId;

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

    @Test
    void importMockTestRejectsPublishedOrAttemptedWith409AndReportsPerQuestionOutcomes() {
        List<MockTestImportRequest.MockTestImportQuestionItem> items = sevenPartItems("Draft Q5");
        MockTestImportResult created = mockTestService.importMockTest(new MockTestImportRequest(
                "vol1", "Agg Mock Outcomes", "Trung bình", null, 120, "DRAFT",
                false, false, items, List.of(), false));
        int testId = created.test().id();

        assertThat(created.questionOutcomes()).hasSize(7);
        assertThat(created.questionOutcomes()).allMatch(o -> "CREATED".equals(o.action()));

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

        // Origin_test_id guard skips mock-synced card
        String syncedCardId = "agg-rd-sync-" + UUID.randomUUID().toString().substring(0, 6);
        jdbc.update("""
                INSERT INTO reading_exercise_cards (id, title, category, sub_category, status, total_questions, sample_questions, origin_test_id)
                VALUES (?, 'Synced Card', 'part5', 'word_types', 'published', 1, '[]'::jsonb, 123)
                """, syncedCardId);
        var outSkippedOrigin = aggregationService.sync(
                QuestionBankAggregationService.SOURCE_READING_CARD, syncedCardId, "Synced Card", List.of(q1));
        assertThat(outSkippedOrigin.skippedByOriginTest()).isTrue();

        // deleteCard marks remaining active questions ORPHANED in same transaction
        readingService.deleteCard(cardId);
        assertThat(jdbc.queryForObject("SELECT source_status FROM toeic_question_bank WHERE id = ?", String.class, id1))
                .isEqualTo("ORPHANED");
    }

    @Test
    void listeningDictationGroupingAndBankQuestionIdRuleWork() {
        String lCardId = "agg-ls-" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("""
                INSERT INTO listening_dictation_cards (id, title, test_number, part, year, total_questions, status, publication_status)
                VALUES (?, 'Agg Listening P3', 1, 'Part 3', '2024', 2, 'NOT_STARTED', 'PUBLISHED')
                """, lCardId);
        Long dq1 = jdbc.queryForObject("""
                INSERT INTO listening_dictation_questions (card_id, question_index, part, question_text, audio_url, full_transcript, options, correct_answer)
                VALUES (?, 0, 'Part 3', 'Where are the speakers?', '/p3_conv.mp3', 'T1', '{"A":"Office","B":"Cafe"}'::jsonb, 'A')
                RETURNING id
                """, Long.class, lCardId);
        Long dq2 = jdbc.queryForObject("""
                INSERT INTO listening_dictation_questions (card_id, question_index, part, question_text, audio_url, full_transcript, options, correct_answer)
                VALUES (?, 1, 'Part 3', 'What will they do?', '/p3_conv.mp3', 'T1', '{"A":"Call","B":"Email"}'::jsonb, 'B')
                RETURNING id
                """, Long.class, lCardId);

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
        jdbc.update("UPDATE listening_dictation_questions SET question_text = 'Where do they work?' WHERE id = ?", dq1);
        var out2 = aggregationService.sync(
                QuestionBankAggregationService.SOURCE_LISTENING_DICTATION_CARD,
                lCardId,
                "Agg Listening P3",
                aggregationService.extractListeningQuestions(lCardId));
        assertThat(out2.updatedCount()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT question_text FROM toeic_question_bank WHERE id = ?", String.class, bank1))
                .isEqualTo("Where do they work?");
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
                    SELECT count(*) FROM toeic_question_bank
                    WHERE source_type = 'READING_CARD' AND source_id = ? AND source_item_key = 'par-1'
                    """, Integer.class, srcId);
            assertThat(count).isEqualTo(1);
        } finally {
            jdbc.update("DELETE FROM toeic_question_bank WHERE source_type = 'READING_CARD' AND source_id = ?", srcId);
        }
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

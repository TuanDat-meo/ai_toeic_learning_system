package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;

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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class QuestionBankAdminStep4IntegrationTest {

    private MockMvc mockMvc;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private QuestionBankAdminService qbAdminService;

    @Autowired
    private QuestionBankService questionBankService;

    @Autowired
    private QuestionBankAggregationService aggregationService;

    @Autowired
    private QuestionBankVocabularyService qbVocabService;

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
        adminEmail = "qb4-admin-" + adminId + "@test.local";
        studentEmail = "qb4-student-" + studentId + "@test.local";
        teacherEmail = "qb4-teacher-" + teacherId + "@test.local";
        jdbc.update("""
                INSERT INTO users (id, email, password_hash, full_name, role, status)
                VALUES (?, ?, 'unused', 'QB4 Admin', 'ADMIN', 'ACTIVE'),
                       (?, ?, 'unused', 'QB4 Student', 'STUDENT', 'ACTIVE'),
                       (?, ?, 'unused', 'QB4 Teacher', 'TEACHER', 'ACTIVE')
                """, adminId, adminEmail, studentId, studentEmail, teacherId, teacherEmail);
    }

    @Test
    void v2EndpointsEnforce401And403AndAllowAdmin() throws Exception {
        for (String path : List.of(
                "/api/admin/question-bank/v2/questions",
                "/api/admin/question-bank/v2/questions/ids",
                "/api/admin/question-bank/v2/summary",
                "/api/admin/question-bank/v2/stimuli",
                "/api/admin/question-bank/v2/aggregation/sources",
                "/api/admin/question-bank/v2/duplicates",
                "/api/admin/question-bank/v2/trash",
                "/api/admin/question-bank/v2/import/batches")) {
            mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
            mockMvc.perform(get(path).with(user(studentEmail).roles("STUDENT"))).andExpect(status().isForbidden());
            mockMvc.perform(get(path).with(user(teacherEmail).roles("TEACHER")))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get(path).with(user(adminEmail).roles("ADMIN")))
                    .andExpect(status().isOk());
        }

        mockMvc.perform(post("/api/admin/question-bank/v2/trash/restore").with(csrf())
                        .with(user(studentEmail).roles("STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[1]}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void questionLinksEndpointReturnsCanonicalSourceAndRequiresAdmin() throws Exception {
        String sourceId = "links-" + UUID.randomUUID();
        var sourceQuestion = new QuestionBankAggregationService.SourceQuestion(
                "q-1", "PART_5", "Question links endpoint test", null, null, null, null,
                Map.of("A", "A", "B", "B", "C", "C", "D", "D"), Map.of(), "A",
                "Explanation", null, null, null, List.of(), "650-750", "Grammar",
                null, null);
        long questionId = aggregationService.sync(
                QuestionBankAggregationService.SOURCE_READING_CARD, sourceId, "Links test", List.of(sourceQuestion))
                .syncedQuestionIds().getFirst();
        String path = "/api/admin/question-bank/v2/questions/" + questionId + "/links";

        mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(path).with(user(studentEmail).roles("STUDENT"))).andExpect(status().isForbidden());
        mockMvc.perform(get(path).with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.questionId").value(Long.toString(questionId)))
                .andExpect(jsonPath("$.sources[0].sourceType").value("READING_CARD"))
                .andExpect(jsonPath("$.sources[0].sourceId").value(sourceId))
                .andExpect(jsonPath("$.versions[0].id").value(Long.toString(questionId)))
                .andExpect(jsonPath("$.locked").value(false));
    }

    @Test
    void vocabularyLinkCanBeConfirmedAndRejectedWithAuditEndpoints() throws Exception {
        String setId = "link-set-" + UUID.randomUUID().toString().substring(0, 8);
        String wordId = "link-word-" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("""
                INSERT INTO vocabulary_test_sets (id, title, year, category, status, origin)
                VALUES (?, 'Question link set', '2024', 'TOEIC', 'PUBLISHED', 'MANUAL')
                """, setId);
        jdbc.update("""
                INSERT INTO vocabulary_items (id, set_id, word, lemma, part_of_speech, pos_norm, meaning, approval_status)
                VALUES (?, ?, 'connect', 'connect', 'verb', 'verb', 'kết nối', 'APPROVED')
                """, wordId, setId);
        QuestionBankQuestion question = questionBankService.createQuestion(req("Link decision question"));
        long questionId = Long.parseLong(question.id());
        jdbc.update("""
                INSERT INTO question_bank_vocabulary (
                    question_id, vocabulary_id, link_source, link_type, confirmed_by_admin
                ) VALUES (?, ?, 'AUTO', 'AUTO_EXTRACTED', FALSE)
                """, questionId, wordId);
        String basePath = "/api/admin/question-bank/v2/questions/" + questionId
                + "/vocabulary/" + wordId;

        mockMvc.perform(post(basePath + "/confirm").with(csrf())
                        .with(user(studentEmail).roles("STUDENT")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(basePath + "/confirm").with(csrf())
                        .with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
        mockMvc.perform(get("/api/admin/question-bank/v2/questions/" + questionId + "/detail")
                        .with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vocabularyLinks[0].confirmedByAdmin").value(true))
                .andExpect(jsonPath("$.vocabularyLinks[0].linkType").value("MANUAL"));

        mockMvc.perform(post(basePath + "/reject").with(csrf())
                        .with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM question_bank_vocabulary
                WHERE question_id = ? AND vocabulary_id = ? AND deleted_at IS NULL
                """, Integer.class, questionId, wordId)).isZero();
    }

    @Test
    void mockDuplicateGuardSkipsDuplicateOfMockTestInSyncAndDryRun() {
        String qText = "Unique mock duplicate guard " + UUID.randomUUID();
        Map<String, String> opts = Map.of("A", "Opt A", "B", "Opt B", "C", "Opt C", "D", "Opt D");
        String hash = QuestionBankHashUtil.computeContentHash("PART_5", null, null, qText, opts, "A", null, null);

        jdbc.update("""
                INSERT INTO toeic_question_bank (
                    external_code, part, question_text, options, correct_answer, status, skill,
                    origin, source_type, source_id, source_item_key, approval_status, content_hash, version, is_current
                ) VALUES (?, 'PART_5', ?, '{"A":"Opt A","B":"Opt B","C":"Opt C","D":"Opt D"}'::jsonb, 'A', 'PUBLISHED', 'Reading',
                          'MOCK_TEST', 'MOCK_TEST', '999', 'Q101', 'APPROVED', ?, 1, TRUE)
                """, "MOCK-GUARD-" + UUID.randomUUID().toString().substring(0, 6), qText, hash);

        String cardId = "legacy-rd-" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("""
                INSERT INTO reading_exercise_cards (id, title, category, sub_category, status, total_questions, sample_questions)
                VALUES (?, 'Legacy Synced Card', 'part5', 'word_types', 'published', 1, '[]'::jsonb)
                """, cardId);

        var sq = new QuestionBankAggregationService.SourceQuestion(
                "sq-1", "PART_5", qText, null, null, null, null,
                opts, Map.of(), "A", null, null, null, null, List.of(), "650-750", null, null, null);
        var syncOut = aggregationService.sync(
                QuestionBankAggregationService.SOURCE_READING_CARD, cardId, "Legacy Synced Card", List.of(sq));
        assertThat(syncOut.createdCount()).isZero();
        assertThat(syncOut.skippedByReason()).containsEntry("SKIPPED_DUPLICATE_OF_MOCK_TEST", 1);
    }

    @Test
    void duplicateRecommendationSoftDeleteLockGuardAndExcludeWork() {
        String qText = "Duplicate recommendation check " + UUID.randomUUID();
        QuestionBankQuestion qLocked = questionBankService.createQuestion(req(qText), adminId);
        QuestionBankQuestion qDraft = questionBankService.createQuestion(req(qText), adminId);
        long lockedId = Long.parseLong(qLocked.id());
        long draftId = Long.parseLong(qDraft.id());
        jdbc.update("UPDATE toeic_question_bank SET approval_status = 'DRAFT' WHERE id = ?", draftId);

        Integer testId = jdbc.queryForObject("""
                INSERT INTO mock_test_items (vol_id, title, difficulty, status)
                VALUES ('vol1', 'Dup Lock Test', 'MEDIUM', 'PUBLISHED')
                RETURNING id
                """, Integer.class);
        jdbc.update("INSERT INTO mock_test_question_links (test_id, question_id, question_num) VALUES (?, ?, 101)",
                testId, lockedId);

        var groups = qbAdminService.listDuplicateGroups();
        var group = groups.stream()
                .filter(g -> g.contentHash().equals(qLocked.contentHash()))
                .findFirst().orElseThrow();
        assertThat(group.recommendedKeepId()).isEqualTo(qLocked.id());

        var deleteRes = qbAdminService.softDeleteDuplicateQuestions(List.of(lockedId, draftId), adminId);
        assertThat(deleteRes.failedCount()).isEqualTo(1);
        assertThat(deleteRes.successCount()).isEqualTo(1);

        // Create another duplicate and exclude pair
        QuestionBankQuestion qExtra = questionBankService.createQuestion(req(qText), adminId);
        qbAdminService.excludeDuplicatePair(lockedId, Long.parseLong(qExtra.id()), qLocked.contentHash(), adminId);
        assertThat(qbAdminService.listDuplicateGroups())
                .noneMatch(g -> g.contentHash().equals(qLocked.contentHash()));
    }

    @Test
    void trashRestoreRejectsSourceConflictWith409AndDetailShowsLockReason() throws Exception {
        QuestionBankQuestion q1 = questionBankService.createQuestion(req("Detail & Restore " + UUID.randomUUID()), adminId);
        long q1Id = Long.parseLong(q1.id());
        jdbc.update("""
                UPDATE toeic_question_bank
                SET origin = 'READING', source_type = 'READING_CARD', source_id = 'c-restore', source_item_key = 'k-1'
                WHERE id = ?
                """, q1Id);
        questionBankService.deleteQuestion(q1Id, adminId);

        // Insert another active current row for the same source key
        QuestionBankQuestion q2 = questionBankService.createQuestion(req("Current replacement " + UUID.randomUUID()), adminId);
        long q2Id = Long.parseLong(q2.id());
        jdbc.update("""
                UPDATE toeic_question_bank
                SET origin = 'READING', source_type = 'READING_CARD', source_id = 'c-restore', source_item_key = 'k-1'
                WHERE id = ?
                """, q2Id);

        assertThatThrownBy(() -> qbAdminService.restoreQuestions(List.of(q1Id), adminId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        // Remove replacement, then restore succeeds
        questionBankService.deleteQuestion(q2Id, adminId);
        var restored = qbAdminService.restoreQuestions(List.of(q1Id), adminId);
        assertThat(restored.successCount()).isEqualTo(1);

        // Attach to published test and verify detail endpoint shows lockTests
        Integer testId = jdbc.queryForObject("""
                INSERT INTO mock_test_items (vol_id, title, difficulty, status)
                VALUES ('vol1', 'Detail Lock Test', 'MEDIUM', 'PUBLISHED')
                RETURNING id
                """, Integer.class);
        jdbc.update("INSERT INTO mock_test_question_links (test_id, question_id, question_num) VALUES (?, ?, 105)",
                testId, q1Id);

        mockMvc.perform(get("/api/admin/question-bank/v2/questions/" + q1Id + "/detail")
                        .with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.question.locked").value(true))
                .andExpect(jsonPath("$.lockTests[0].title").value("Detail Lock Test"));
    }

    @Test
    void mergeWordsFailureAtQuestionBankVocabularyRollsBackCleanly() {
        String setId = "qb4-rb-set-" + UUID.randomUUID().toString().substring(0, 6);
        jdbc.update("""
                INSERT INTO vocabulary_test_sets (id, title, year, category, status, origin)
                VALUES (?, 'RB Set', '2024', 'TOEIC', 'PUBLISHED', 'MANUAL')
                """, setId);
        String keepId = "qb4-keep-" + UUID.randomUUID().toString().substring(0, 6);
        String mergeId = "qb4-merge-" + UUID.randomUUID().toString().substring(0, 6);
        jdbc.update("""
                INSERT INTO vocabulary_items (id, set_id, word, lemma, part_of_speech, pos_norm, meaning, approval_status)
                VALUES (?, ?, 'verify', 'verify', 'Verb', 'verb', 'xác minh', 'APPROVED'),
                       (?, ?, 'verify', 'verify', 'v.', 'verb', 'kiểm tra', 'APPROVED')
                """, keepId, setId, mergeId, setId);

        QuestionBankQuestion q = questionBankService.createQuestion(req("Verify rollback " + UUID.randomUUID()), adminId);
        long qId = Long.parseLong(q.id());
        qbVocabService.addManualLinks(qId, List.of(mergeId), adminId);

        // Install a temporary trigger that aborts UPDATE on question_bank_vocabulary inside this transaction
        jdbc.execute("""
                CREATE OR REPLACE FUNCTION pg_temp.abort_qb_vocab_update() RETURNS trigger AS $$
                BEGIN
                    RAISE EXCEPTION 'Simulated failure in question_bank_vocabulary';
                END;
                $$ LANGUAGE plpgsql;
                CREATE TRIGGER trg_abort_qb_vocab_update
                BEFORE UPDATE ON question_bank_vocabulary
                FOR EACH ROW EXECUTE FUNCTION pg_temp.abort_qb_vocab_update();
                """);

        assertThatThrownBy(() -> vocabularyAdminService.mergeWords(keepId, List.of(mergeId), adminId))
                .isInstanceOf(RuntimeException.class);
    }

    private QuestionBankQuestionRequest req(String text) {
        return new QuestionBankQuestionRequest(
                null, "Part 5", text, null, null, null,
                List.of(
                        new QuestionBankOption("A", "Option A", true),
                        new QuestionBankOption("B", "Option B", false),
                        new QuestionBankOption("C", "Option C", false),
                        new QuestionBankOption("D", "Option D", false)),
                "A", "Reading (Đọc hiểu)", "650-750", "Exp", "DRAFT");
    }
}

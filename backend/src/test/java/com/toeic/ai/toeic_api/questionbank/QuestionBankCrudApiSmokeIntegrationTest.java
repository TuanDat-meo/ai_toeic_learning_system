package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.toeic.ai.toeic_api.questionbank.QuestionBankAggregationService.SourceQuestion;
import org.springframework.boot.test.context.SpringBootTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

@Transactional
@SpringBootTest
@ActiveProfiles("test")
class QuestionBankCrudApiSmokeIntegrationTest {
    @Autowired private JdbcTemplate jdbc;
    private final ObjectMapper objectMapper = new ObjectMapper();
    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private RequestMappingHandlerMapping handlerMapping;
    @Autowired private QuestionBankAggregationService aggregationService;

    private MockMvc mockMvc;
    private UUID adminId;
    private UUID studentId;
    private String adminEmail;
    private String studentEmail;
    private String vocabSetId;
    private String vocabWordId;

    @BeforeEach
    void setUp() {
        cleanupQuestionBankApiFixtures();
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
        adminId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        adminEmail = "qb-api-admin-" + adminId + "@test.local";
        studentEmail = "qb-api-student-" + studentId + "@test.local";
        vocabSetId = "qb-api-set-" + adminId;
        vocabWordId = "qb-api-word-" + adminId;
        jdbc.update("""
                INSERT INTO users (id, email, password_hash, full_name, role, status)
                VALUES (?, ?, 'unused', 'QB API Admin', 'ADMIN', 'ACTIVE'),
                       (?, ?, 'unused', 'QB API Student', 'STUDENT', 'ACTIVE')
                """, adminId, adminEmail, studentId, studentEmail);
        jdbc.update("""
                INSERT INTO vocabulary_test_sets (id, title, year, category, status, origin)
                VALUES (?, 'Question Bank API smoke', '2026', 'TEST', 'PUBLISHED', 'MANUAL')
                """, vocabSetId);
        jdbc.update("""
                INSERT INTO vocabulary_items
                    (id, set_id, word, lemma, part_of_speech, pos_norm, meaning, approval_status)
                VALUES (?, ?, 'smokeword', 'smokeword', 'Noun', 'noun', 'smoke meaning', 'APPROVED')
                """, vocabWordId, vocabSetId);
    }

    @AfterEach
    void cleanQuestionBankApiFixtures() {
        cleanupQuestionBankApiFixtures();
    }

    @Test
    void sequentialQuestionBankCrudWorkflowPersistsExpectedState() throws Exception {
        long startCount = jdbc.queryForObject("SELECT count(*) FROM toeic_question_bank", Long.class);

        JsonNode created = postQuestion(question("CRUD smoke original"), 201);
        long questionId = created.path("id").asLong();
        assertThat(jdbc.queryForMap("""
                SELECT approval_status, difficulty, difficulty_source
                FROM toeic_question_bank WHERE id = ?
                """, questionId))
                .containsEntry("approval_status", "DRAFT")
                .containsEntry("difficulty", "650-750")
                .containsEntry("difficulty_source", "MANUAL");

        assertFilter("origin", "MANUAL", questionId);
        assertFilter("sourceType", "MANUAL", questionId);
        assertFilter("status", "DRAFT", questionId);
        assertFilter("part", "PART_5", questionId);
        assertFilter("difficulty", "650-750", questionId);
        assertFilter("hasConflict", "false", questionId);
        assertThat(listQuestions("?page=0&size=1").path("items").size()).isEqualTo(1);

        mockMvc.perform(post("/api/admin/question-bank/questions/" + questionId + "/vocabulary")
                        .with(user(adminEmail).roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new QuestionBankAggregationController.VocabIdsRequest(List.of(vocabWordId)))))
                .andExpect(status().isOk());
        assertFilter("vocabWordId", vocabWordId, questionId);

        for (String filters : List.of(
                "?hasVocabularyLinks=true", "?hasVocabularyLinks=false", "?locked=true", "?locked=false",
                "?usage=USED", "?usage=UNUSED", "?approvalStatus=DRAFT", "?sourceStatus=ACTIVE",
                "?autoGenerated=false", "?duplicatesOnly=true", "?difficultySource=MANUAL",
                "?hasConflict=true", "?hasConflict=false", "?keyword=CRUD", "?includeDeleted=true&includeAllVersions=true",
                "?linkedVocabularyId=" + vocabWordId, "?stimulusId=999")) {
            assertThat(listQuestions(filters).path("items").isArray()).isTrue();
        }

        mockMvc.perform(get("/api/admin/question-bank/v2/questions/" + questionId + "/links")
                        .with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isOk());

        JsonNode updated = putQuestion(questionId, question("CRUD smoke updated"), 200);
        assertThat(updated.path("id").asLong()).isEqualTo(questionId);
        assertThat(jdbc.queryForObject(
                "SELECT question_text FROM toeic_question_bank WHERE id = ?", String.class, questionId))
                .isEqualTo("CRUD smoke updated");

        mockMvc.perform(post("/api/admin/question-bank/questions/" + questionId + "/approve")
                        .with(user(adminEmail).roles("ADMIN")).with(csrf()))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/admin/question-bank/questions/" + questionId + "/reject")
                        .with(user(adminEmail).roles("ADMIN")).with(csrf()))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject(
                "SELECT approval_status FROM toeic_question_bank WHERE id = ?", String.class, questionId))
                .isEqualTo("REJECTED");
        mockMvc.perform(post("/api/admin/question-bank/questions/" + questionId + "/unapprove")
                        .with(user(adminEmail).roles("ADMIN")).with(csrf()))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject(
                "SELECT approval_status FROM toeic_question_bank WHERE id = ?", String.class, questionId))
                .isEqualTo("DRAFT");

        JsonNode bulkA = postJson("/api/admin/question-bank/questions/approve",
                "{\"ids\":[" + questionId + "]}", 200);
        assertThat(bulkA.path("successCount").asInt()).isEqualTo(1);
        JsonNode bulkR = postJson("/api/admin/question-bank/questions/reject",
                "{\"ids\":[" + questionId + "]}", 200);
        assertThat(bulkR.path("successCount").asInt()).isEqualTo(1);
        JsonNode bulkU = postJson("/api/admin/question-bank/questions/unapprove",
                "{\"ids\":[" + questionId + "]}", 200);
        assertThat(bulkU.path("successCount").asInt()).isEqualTo(1);

        String sourceId = "qb-api-reject-" + adminId;
        SourceQuestion sourceQuestion = sourceQuestion("source-key", "Preserve rejected source status", true, "A");
        aggregationService.sync("READING_CARD", sourceId, "API reject source", List.of(sourceQuestion));
        long sourceQuestionId = jdbc.queryForObject("""
                SELECT id FROM toeic_question_bank WHERE source_type = 'READING_CARD'
                  AND source_id = ? AND is_current
                """, Long.class, sourceId);
        mockMvc.perform(post("/api/admin/question-bank/questions/" + sourceQuestionId + "/reject")
                        .with(user(adminEmail).roles("ADMIN")).with(csrf()))
                .andExpect(status().isOk());
        aggregationService.sync("READING_CARD", sourceId, "API reject source",
                List.of(sourceQuestion("source-key", "Preserve rejected source status", true, "A")));
        assertThat(jdbc.queryForObject(
                "SELECT approval_status FROM toeic_question_bank WHERE id = ?", String.class, sourceQuestionId))
                .isEqualTo("REJECTED");

        String approveSourceId = "qb-api-approve-source-" + adminId;
        aggregationService.sync("READING_CARD", approveSourceId, "API approve source",
                List.of(sourceQuestion("approve-key", "Approve source smoke question " + adminId, false, "A")));
        long approveSourceQuestionId = jdbc.queryForObject("""
                SELECT id FROM toeic_question_bank WHERE source_type = 'READING_CARD'
                  AND source_id = ? AND is_current
                """, Long.class, approveSourceId);
        JsonNode sourceApproval = postJson("/api/admin/question-bank/questions/approve-by-source",
                "{\"sourceType\":\"READING_CARD\",\"sourceId\":\"" + approveSourceId + "\"}", 200);
        assertThat(sourceApproval.path("successCount").asInt()).isEqualTo(1);
        assertThat(sourceApproval.path("failedCount").asInt()).isZero();
        assertThat(sourceApproval.path("items").get(0).path("id").asLong()).isEqualTo(approveSourceQuestionId);
        assertThat(jdbc.queryForObject(
                "SELECT approval_status FROM toeic_question_bank WHERE id = ?",
                String.class, approveSourceQuestionId)).isEqualTo("APPROVED");

        long secondId = postQuestion(question("CRUD smoke batch"), 201).path("id").asLong();
        assertThat(postJson("/api/admin/question-bank/questions/approve",
                "{\"ids\":[" + questionId + "," + secondId + "]}", 200)
                .path("successCount").asInt()).isEqualTo(2);
        assertThat(postJson("/api/admin/question-bank/questions/reject",
                "{\"ids\":[" + questionId + "," + secondId + "]}", 200)
                .path("successCount").asInt()).isEqualTo(2);
        assertThat(postJson("/api/admin/question-bank/questions/unapprove",
                "{\"ids\":[" + questionId + "," + secondId + "]}", 200)
                .path("successCount").asInt()).isEqualTo(2);

        mockMvc.perform(post("/api/admin/question-bank/v2/questions/" + questionId + "/vocabulary/"
                        + vocabWordId + "/confirm")
                        .with(user(adminEmail).roles("ADMIN")).with(csrf()))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/admin/question-bank/questions/" + questionId + "/vocabulary")
                        .with(user(adminEmail).roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new QuestionBankAggregationController.VocabIdsRequest(List.of(vocabWordId)))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/admin/question-bank/questions/" + questionId + "/vocabulary")
                        .with(user(adminEmail).roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new QuestionBankAggregationController.VocabIdsRequest(List.of(vocabWordId)))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/admin/question-bank/v2/questions/" + questionId + "/vocabulary/"
                        + vocabWordId + "/reject")
                        .with(user(adminEmail).roles("ADMIN")).with(csrf()))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("""
                SELECT deleted_at IS NOT NULL FROM question_bank_vocabulary
                WHERE question_id = ? AND vocabulary_id = ?
                """, Boolean.class, questionId, vocabWordId)).isTrue();

        long lockedId = postQuestion(question("CRUD smoke locked"), 201).path("id").asLong();
        int publishedTestId = jdbc.queryForObject("""
                INSERT INTO mock_test_items (vol_id, title, difficulty, status)
                VALUES ('vol1', 'CRUD smoke published', 'MEDIUM', 'PUBLISHED')
                RETURNING id
                """, Integer.class);
        jdbc.update("INSERT INTO mock_test_question_links (test_id, question_id, question_num) VALUES (?, ?, 1)",
                publishedTestId, lockedId);
        JsonNode version = putQuestion(lockedId, question("CRUD smoke version 2"), 200);
        long versionId = version.path("id").asLong();
        assertThat(versionId).isNotEqualTo(lockedId);
        assertThat(jdbc.queryForMap("""
                SELECT version, parent_question_id, is_current
                FROM toeic_question_bank WHERE id = ?
                """, versionId))
                .containsEntry("version", 2)
                .containsEntry("parent_question_id", lockedId)
                .containsEntry("is_current", true);
        assertThat(jdbc.queryForObject(
                "SELECT is_current FROM toeic_question_bank WHERE id = ?", Boolean.class, lockedId)).isFalse();
        mockMvc.perform(delete("/api/admin/question-bank/questions/" + lockedId)
                        .with(user(adminEmail).roles("ADMIN")).with(csrf()))
                .andExpect(status().isConflict());

        mockMvc.perform(delete("/api/admin/question-bank/questions/" + secondId)
                        .with(user(adminEmail).roles("ADMIN")).with(csrf()))
                .andExpect(status().isNoContent());
        JsonNode trash = performJson(get("/api/admin/question-bank/v2/trash")
                .with(user(adminEmail).roles("ADMIN")), 200);
        assertThat(trash.path("items").toString()).contains(String.valueOf(secondId));
        assertThat(postJson("/api/admin/question-bank/v2/trash/restore",
                "{\"ids\":[" + secondId + "]}", 200).path("successCount").asInt()).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT deleted_at IS NULL FROM toeic_question_bank WHERE id = ?", Boolean.class, secondId)).isTrue();

        long duplicateId = postQuestion(question("CRUD smoke updated"), 201).path("id").asLong();
        assertThat(duplicateId).isNotEqualTo(questionId);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM toeic_question_bank
                WHERE content_hash = (SELECT content_hash FROM toeic_question_bank WHERE id = ?)
                  AND is_current = TRUE AND deleted_at IS NULL
                """, Integer.class, questionId)).isGreaterThanOrEqualTo(2);
        mockMvc.perform(get("/api/admin/question-bank/v2/duplicates")
                        .with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isOk());

        long mergedConflictId = createConflictPair("Smoke MERGE " + adminId, "merge-");
        JsonNode conflictPage = performJson(get("/api/admin/question-bank/v2/conflicts?status=OPEN&page=0&size=100")
                .with(user(adminEmail).roles("ADMIN")), 200);
        assertThat(conflictPage.path("totalItems").asLong()).isGreaterThanOrEqualTo(1);
        JsonNode detail = performJson(get("/api/admin/question-bank/v2/conflicts/" + mergedConflictId)
                .with(user(adminEmail).roles("ADMIN")), 200);
        long canonicalId = detail.path("questionA").path("id").asLong();
        assertThat(detail.path("questionB").path("id").asLong()).isPositive();
        JsonNode merged = postJson("/api/admin/question-bank/v2/conflicts/" + mergedConflictId + "/resolve",
                "{\"action\":\"MERGE\",\"canonicalQuestionId\":" + canonicalId
                        + ",\"note\":\"Confirmed canonical answer\",\"confirmedCorrectAnswer\":\"A\"}", 200);
        assertThat(merged.path("status").asText()).isEqualTo("MERGED");

        long keptConflictId = createConflictPair("Smoke KEEP " + adminId, "keep-");
        assertThat(postJson("/api/admin/question-bank/v2/conflicts/" + keptConflictId + "/resolve",
                "{\"action\":\"KEEP_BOTH\",\"note\":\"Keep both meanings\"}", 200)
                .path("status").asText()).isEqualTo("KEEP_BOTH");
        long ignoredConflictId = createConflictPair("Smoke IGNORE " + adminId, "ignore-");
        assertThat(postJson("/api/admin/question-bank/v2/conflicts/" + ignoredConflictId + "/resolve",
                "{\"action\":\"IGNORE\",\"note\":\"Reviewed as unrelated\"}", 200)
                .path("status").asText()).isEqualTo("IGNORED");

        assertBadPayload(new QuestionBankQuestionRequest(null, "Part 5", "missing options", null, null, null,
                List.of(new QuestionBankOption("A", "A", true)), "A", "Grammar", "650-750", null, "DRAFT"));
        assertBadPayload(new QuestionBankQuestionRequest(null, "Part 5", "answer outside options", null, null, null,
                fourOptions(), "Z", "Grammar", "650-750", null, "DRAFT"));
        assertBadPayload(new QuestionBankQuestionRequest(null, "Part 5", "bad difficulty", null, null, null,
                fourOptions(), "A", "Grammar", "not-a-difficulty", null, "DRAFT"));
        assertBadPayload(new QuestionBankQuestionRequest(null, "Part 9", "bad part", null, null, null,
                fourOptions(), "A", "Grammar", "650-750", null, "DRAFT"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM toeic_question_bank", Long.class))
                .isGreaterThan(startCount);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM audit_logs
                WHERE user_id = ? AND action IN ('QB_QUESTION_APPROVE','QB_QUESTION_REJECT',
                    'QB_QUESTION_UNAPPROVE','QB_QUESTIONS_BULK_APPROVE',
                    'QB_QUESTIONS_BULK_REJECT','QB_QUESTIONS_BULK_UNAPPROVE')
                """, Integer.class, adminId)).isGreaterThanOrEqualTo(9);
    }

    @Test
    void allRegisteredQuestionBankAdminEndpointsRejectAnonymousAndRegularUsers() throws Exception {
        List<String> checked = new ArrayList<>();
        for (var entry : handlerMapping.getHandlerMethods().entrySet()) {
            RequestMappingInfo info = entry.getKey();
            HandlerMethod handler = entry.getValue();
            Set<String> patterns = info.getPatternValues();
            for (String pattern : patterns) {
                if (!pattern.startsWith("/api/admin/question-bank/")
                        && !pattern.startsWith("/api/admin/vocabulary/words/")) continue;
                Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
                if (methods.isEmpty()) methods = Set.of(RequestMethod.GET);
                for (RequestMethod method : methods) {
                    if (method == RequestMethod.HEAD || method == RequestMethod.OPTIONS) continue;
                    String path = resolvePathVariables(pattern, handler.getMethod());
                    AbstractMockHttpServletRequestBuilder<?> anonymous =
                            request(method, path, handler.getMethod()).with(csrf());
                    mockMvc.perform(anonymous).andExpect(status().isUnauthorized());
                    AbstractMockHttpServletRequestBuilder<?> regular = request(method, path, handler.getMethod())
                            .with(user(studentEmail).roles("STUDENT")).with(csrf());
                    mockMvc.perform(regular).andExpect(status().isForbidden());
                    checked.add(method + " " + path);
                }
            }
        }
        assertThat(checked).isNotEmpty();
    }

    @Test
    void mediaRootImportEndpointRequiresAdminAndAuditsCommit() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "api-import.json", MediaType.APPLICATION_JSON_VALUE,
                """
                {"questions":[{"part":"5","questionText":"API audited import question %s",
                  "options":{"A":"one","B":"two","C":"three","D":"four"},"correctAnswer":"A"}]}
                """.formatted(UUID.randomUUID()).getBytes(java.nio.charset.StandardCharsets.UTF_8));

        mockMvc.perform(multipart("/api/admin/question-bank/v2/import")
                        .file(file)
                        .param("dryRun", "false")
                        .with(user(studentEmail).roles("STUDENT"))
                        .with(csrf()))
                .andExpect(status().isForbidden());

        JsonNode committed = performJson(multipart("/api/admin/question-bank/v2/import")
                .file(file)
                .param("dryRun", "false")
                .with(user(adminEmail).roles("ADMIN"))
                .with(csrf()), 200);
        assertThat(committed.path("importedCount").asInt()).isEqualTo(1);
        UUID batchId = UUID.fromString(committed.path("batchId").asText());
        assertThat(jdbc.queryForObject("""
                SELECT created_by FROM question_bank_import_batches WHERE id = ?
                """, UUID.class, batchId)).isEqualTo(adminId);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM audit_logs
                WHERE user_id = ? AND action = 'QB_IMPORT_COMMIT' AND entity_id = ?
                """, Integer.class, adminId, batchId)).isEqualTo(1);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void optionallyDryRunsAConfiguredReadOnlyQuestionBankSample() throws Exception {
        String configuredPath = System.getProperty("qb.sample.path");
        Assumptions.assumeTrue(configuredPath != null && !configuredPath.isBlank(),
                "Set -Dqb.sample.path to a reviewed copy outside the repository.");
        Path sample = Path.of(configuredPath);
        assertThat(Files.isRegularFile(sample)).isTrue();
        long before = jdbc.queryForObject("SELECT count(*) FROM toeic_question_bank", Long.class);
        byte[] content = Files.readAllBytes(sample);
        MockMultipartFile file = new MockMultipartFile(
                "file", sample.getFileName().toString(), MediaType.APPLICATION_JSON_VALUE, content);
        JsonNode report = performJson(multipart("/api/admin/question-bank/v2/import")
                .file(file)
                .param("dryRun", "true")
                .with(user(adminEmail).roles("ADMIN"))
                .with(csrf()), 200);
        long after = jdbc.queryForObject("SELECT count(*) FROM toeic_question_bank", Long.class);
        assertThat(report.path("dryRun").asBoolean()).isTrue();
        assertThat(report.path("totalRows").asInt()).isPositive();
        assertThat(after).isEqualTo(before);
        System.out.printf("Real-data dry-run: rows=%d new=%d duplicate=%d conflict=%d errors=%d dbRowsUnchanged=%s%n",
                report.path("totalRows").asInt(),
                report.path("newCount").asInt(),
                report.path("duplicateCount").asInt(),
                report.path("conflictCount").asInt(),
                report.path("errorCount").asInt(),
                after == before);
        Map<String, Integer> errorReasons = new TreeMap<>();
        JsonNode errors = report.path("errors");
        for (JsonNode error : errors) {
            String reason = error.path("reason").asText().toLowerCase(java.util.Locale.ROOT);
            String category = reason.contains("imageurl") ? "MISSING_IMAGE_URL"
                    : reason.contains("audiourl") ? "MISSING_AUDIO_URL"
                    : reason.contains("options") ? "INVALID_OPTIONS"
                    : reason.contains("đáp án") || reason.contains("dap an") ? "INVALID_ANSWER"
                    : "OTHER_VALIDATION";
            errorReasons.merge(category, 1, (existing, increment) ->
                    Math.addExact(java.util.Objects.requireNonNull(existing),
                            java.util.Objects.requireNonNull(increment)));
        }
        System.out.printf("Import error reasons: %s%n", errorReasons);

        if (Boolean.parseBoolean(System.getProperty("qb.sample.commit", "false"))) {
            JsonNode committed = performJson(multipart("/api/admin/question-bank/v2/import")
                    .file(file)
                    .param("dryRun", "false")
                    .with(user(adminEmail).roles("ADMIN"))
                    .with(csrf()), 200);
            assertThat(committed.path("importedCount").asInt()).isEqualTo(report.path("newCount").asInt());
            String batchId = committed.path("batchId").asText();
            int batchRows = jdbc.queryForObject("""
                    SELECT count(*) FROM toeic_question_bank
                    WHERE import_batch_id = ?::uuid AND deleted_at IS NULL
                    """, Integer.class, batchId);
            assertThat(batchRows).isEqualTo(committed.path("importedCount").asInt());
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM audit_logs
                    WHERE user_id = ? AND action = 'QB_IMPORT_COMMIT'
                    """, Integer.class, adminId)).isGreaterThan(0);
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM toeic_question_bank q
                    WHERE q.import_batch_id = ?::uuid AND q.deleted_at IS NULL
                      AND q.approval_status = 'DRAFT'
                      AND q.origin = 'IMPORT_FILE' AND q.source_type = 'IMPORT_FILE'
                      AND q.difficulty IS NOT NULL AND q.content_hash IS NOT NULL
                      AND q.question_text NOT LIKE '%�%'
                    """, Integer.class, batchId)).isEqualTo(batchRows);
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM question_bank_sources s
                    JOIN toeic_question_bank q ON q.id = s.question_id
                    WHERE q.import_batch_id = ?::uuid AND s.deleted_at IS NULL
                    """, Integer.class, batchId)).isEqualTo(batchRows);

            JsonNode repeated = performJson(multipart("/api/admin/question-bank/v2/import")
                    .file(file)
                    .param("dryRun", "false")
                    .with(user(adminEmail).roles("ADMIN"))
                    .with(csrf()), 200);
            assertThat(repeated.path("importedCount").asInt()).isZero();
            assertThat(repeated.path("newCount").asInt()).isZero();
            assertThat(repeated.path("duplicateCount").asInt())
                    .isEqualTo(committed.path("importedCount").asInt());

            JsonNode rollback = postJson("/api/admin/question-bank/v2/import/batches/" + batchId + "/rollback",
                    "{}", 200);
            assertThat(rollback.path("deletedCount").asInt()).isEqualTo(batchRows);
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM toeic_question_bank
                    WHERE import_batch_id = ?::uuid AND deleted_at IS NOT NULL
                    """, Integer.class, batchId)).isEqualTo(batchRows);
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM audit_logs
                    WHERE user_id = ? AND action = 'QB_IMPORT_ROLLBACK'
                    """, Integer.class, adminId)).isGreaterThan(0);
            System.out.printf("Real-data sample commit/reimport/rollback: committed=%d repeatCreated=%d "
                            + "repeatDuplicates=%d rollbackDeleted=%d%n",
                    batchRows, repeated.path("importedCount").asInt(),
                    repeated.path("duplicateCount").asInt(), rollback.path("deletedCount").asInt());
        }
    }

    private JsonNode postQuestion(QuestionBankQuestionRequest request, int expectedStatus) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/admin/question-bank/questions")
                        .with(user(adminEmail).roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().is(expectedStatus)).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode putQuestion(long id, QuestionBankQuestionRequest request, int expectedStatus) throws Exception {
        MvcResult result = mockMvc.perform(put("/api/admin/question-bank/questions/" + id)
                        .with(user(adminEmail).roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().is(expectedStatus)).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode postJson(String path, String json, int expectedStatus) throws Exception {
        MvcResult result = mockMvc.perform(post(path)
                        .with(user(adminEmail).roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().is(expectedStatus)).andReturn();
        String body = result.getResponse().getContentAsString();
        return body.isBlank() ? objectMapper.createObjectNode() : objectMapper.readTree(body);
    }

    private JsonNode listQuestions(String query) throws Exception {
        return performJson(get("/api/admin/question-bank/v2/questions" + query)
                .with(user(adminEmail).roles("ADMIN")), 200);
    }

    private JsonNode performJson(
            AbstractMockHttpServletRequestBuilder<?> request,
            int expectedStatus) throws Exception {
        MvcResult result = mockMvc.perform(request).andExpect(status().is(expectedStatus)).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private void assertFilter(String key, String value, long questionId) throws Exception {
        JsonNode response = listQuestions("?" + key + "=" + value + "&page=0&size=1");
        assertThat(response.path("items").size()).isEqualTo(1);
        assertThat(response.path("items").get(0).path("id").asLong()).isEqualTo(questionId);
    }

    private QuestionBankQuestionRequest question(String text) {
        return new QuestionBankQuestionRequest(null, "Part 5", text, null, null, null,
                fourOptions(), "A", "Grammar (Ngữ pháp)", "650-750", null, "DRAFT");
    }

    private List<QuestionBankOption> fourOptions() {
        return List.of(
                new QuestionBankOption("A", "Option A", true),
                new QuestionBankOption("B", "Option B", false),
                new QuestionBankOption("C", "Option C", false),
                new QuestionBankOption("D", "Option D", false));
    }

    private void assertBadPayload(QuestionBankQuestionRequest request) throws Exception {
        long before = jdbc.queryForObject("SELECT count(*) FROM toeic_question_bank", Long.class);
        MvcResult result = mockMvc.perform(post("/api/admin/question-bank/questions")
                        .with(user(adminEmail).roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest()).andReturn();
        assertThat(result.getResponse().getContentAsString()).isNotBlank();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM toeic_question_bank", Long.class)).isEqualTo(before);
    }

    private long createConflictPair(String stem, String keyPrefix) {
        String sourceA = keyPrefix + "a-" + UUID.randomUUID();
        String sourceB = keyPrefix + "b-" + UUID.randomUUID();
        aggregationService.sync("READING_CARD", sourceA, "Conflict A",
                List.of(sourceQuestion(keyPrefix + "a", stem, true, "A")));
        aggregationService.sync("READING_CARD", sourceB, "Conflict B",
                List.of(sourceQuestion(keyPrefix + "b", stem, true, "B")));
        return jdbc.queryForObject("""
                SELECT id FROM question_bank_conflicts
                WHERE normalized_stem = lower(?) AND status = 'OPEN'
                ORDER BY id DESC LIMIT 1
                """, Long.class, stem);
    }

    private SourceQuestion sourceQuestion(String key, String stem, boolean published, String answer) {
        return new SourceQuestion(key, "PART_5", stem, null, null, null, null,
                "B".equals(answer)
                        ? java.util.Map.of("A", "Different answer", "B", "Two", "C", "Three", "D", "Four")
                        : java.util.Map.of("A", "One", "B", "Two", "C", "Three", "D", "Four"),
                java.util.Map.of(), answer, null, null, null, null, List.of(),
                "650-750", "Reading", null, null, published, null, java.util.Map.of());
    }

    private void cleanupQuestionBankApiFixtures() {
        String testAdmins = "SELECT id FROM users WHERE email LIKE 'qb-api-admin-%@test.local'";
        String testBatches = "SELECT id FROM question_bank_import_batches WHERE created_by IN (" + testAdmins + ")";
        String testQuestions = "SELECT id FROM toeic_question_bank WHERE import_batch_id IN (" + testBatches + ")";
        jdbc.update("DELETE FROM question_bank_conflicts WHERE question_id_a IN (" + testQuestions
                + ") OR question_id_b IN (" + testQuestions + ")");
        jdbc.update("DELETE FROM question_bank_vocabulary WHERE question_id IN (" + testQuestions + ")");
        jdbc.update("DELETE FROM question_bank_sources WHERE question_id IN (" + testQuestions + ")");
        jdbc.update("DELETE FROM toeic_question_bank WHERE id IN (" + testQuestions + ")");
        jdbc.update("DELETE FROM question_bank_import_batches WHERE id IN (" + testBatches + ")");
        jdbc.update("DELETE FROM audit_logs WHERE user_id IN (" + testAdmins + ")");
        jdbc.update("DELETE FROM vocabulary_items WHERE id LIKE 'qb-api-word-%'");
        jdbc.update("DELETE FROM vocabulary_test_sets WHERE id LIKE 'qb-api-set-%'");
        jdbc.update("DELETE FROM users WHERE email LIKE 'qb-api-admin-%@test.local' "
                + "OR email LIKE 'qb-api-student-%@test.local'");
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM users WHERE email LIKE 'qb-api-admin-%@test.local' "
                        + "OR email LIKE 'qb-api-student-%@test.local'", Integer.class)).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM question_bank_import_batches WHERE created_by IN (" + testAdmins + ")",
                Integer.class)).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM toeic_question_bank WHERE import_batch_id IN (" + testBatches + ")",
                Integer.class)).isZero();
    }

    private String resolvePathVariables(String pattern, Method method) {
        String resolved = pattern;
        for (var parameter : method.getParameters()) {
            PathVariable variable = parameter.getAnnotation(PathVariable.class);
            if (variable == null) continue;
            String name = variable.name().isBlank() ? variable.value() : variable.name();
            if (name.isBlank()) name = parameter.getName();
            String value = UUID.class.equals(parameter.getType())
                    ? "00000000-0000-0000-0000-000000000001"
                    : parameter.getType() == long.class || parameter.getType() == Long.class
                            || parameter.getType() == int.class || parameter.getType() == Integer.class
                            ? "1"
                            : "origin".equalsIgnoreCase(name) ? "READING"
                            : "sourceType".equalsIgnoreCase(name) ? "READING_CARD"
                            : "smoke-word";
            resolved = resolved.replace("{" + name + "}", value);
        }
        return resolved.replaceAll("\\{[^/]+}", "1");
    }

    private AbstractMockHttpServletRequestBuilder<?> request(
            RequestMethod method, String path, Method handlerMethod) {
        boolean multipartRequest = java.util.Arrays.stream(handlerMethod.getParameters())
                .anyMatch(parameter -> org.springframework.web.multipart.MultipartFile.class
                        .isAssignableFrom(parameter.getType()));
        if (multipartRequest) {
            return multipart(path).file(new MockMultipartFile("file", "smoke.json",
                            "application/json", "{}".getBytes()))
                    .param("dryRun", "true");
        }
        AbstractMockHttpServletRequestBuilder<?> builder = switch (method) {
            case GET -> get(path);
            case POST -> post(path);
            case PUT -> put(path);
            case DELETE -> delete(path);
            case PATCH -> org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(path);
            default -> throw new IllegalArgumentException("Unsupported admin endpoint method: " + method);
        };
        if (method != RequestMethod.GET) {
            builder.contentType(MediaType.APPLICATION_JSON).content("{}");
        }
        for (var parameter : handlerMethod.getParameters()) {
            RequestParam requestParam = parameter.getAnnotation(RequestParam.class);
            if (requestParam == null || requestParam.required() == false) continue;
            String name = requestParam.name().isBlank() ? requestParam.value() : requestParam.name();
            if (!name.isBlank()) builder.param(name, "1");
        }
        return builder;
    }
}

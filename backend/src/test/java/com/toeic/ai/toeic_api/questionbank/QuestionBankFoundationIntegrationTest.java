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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.toeic.ai.toeic_api.mocktest.MockTestImportRequest;
import com.toeic.ai.toeic_api.mocktest.MockTestImportResult;
import com.toeic.ai.toeic_api.mocktest.MockTestQuestion;
import com.toeic.ai.toeic_api.mocktest.MockTestService;
import com.toeic.ai.toeic_api.reading.ReadingExerciseCard;
import com.toeic.ai.toeic_api.reading.ReadingService;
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
class QuestionBankFoundationIntegrationTest {

    private MockMvc mockMvc;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private QuestionBankService questionBankService;

    @Autowired
    private MockTestService mockTestService;

    @Autowired
    private ReadingService readingService;

    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper objectMapper = new ObjectMapper();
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
        adminEmail = "qb-admin-" + adminId + "@test.local";
        studentEmail = "qb-student-" + studentId + "@test.local";
        teacherEmail = "qb-teacher-" + teacherId + "@test.local";
        jdbc.update("""
                INSERT INTO users (id, email, password_hash, full_name, role, status)
                VALUES (?, ?, 'unused', 'QB Admin', 'ADMIN', 'ACTIVE'),
                       (?, ?, 'unused', 'QB Student', 'STUDENT', 'ACTIVE'),
                       (?, ?, 'unused', 'QB Teacher', 'TEACHER', 'ACTIVE')
                """, adminId, adminEmail, studentId, studentEmail, teacherId, teacherEmail);
    }

    @Test
    void adminEndpointsEnforce401And403AndAllowAdmin() throws Exception {
        mockMvc.perform(get("/api/admin/question-bank/questions"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/admin/question-bank/questions")
                        .with(user(studentEmail).roles("STUDENT")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/question-bank/questions/groups/backfill-preview")
                        .with(user(studentEmail).roles("STUDENT")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/question-bank/v2/questions"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin/question-bank/v2/questions")
                        .with(user(studentEmail).roles("STUDENT")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/question-bank/v2/questions")
                        .with(user(teacherEmail).roles("TEACHER")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/question-bank/questions")
                        .with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/admin/question-bank/questions")
                        .with(user(teacherEmail).roles("TEACHER")))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/admin/question-bank/questions/hash-backfill?dryRun=true")
                        .with(user(adminEmail).roles("ADMIN"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dryRun").value(true));
    }

    @Test
    void lockedQuestionCoreEditCreatesNewVersionAndPreservesOldTest() throws Exception {
        QuestionBankQuestion created = questionBankService.createQuestion(baseRequest("Core question v1", "A", "Exp v1"));
        created = questionBankService.approveQuestion(Long.parseLong(created.id()), adminId);
        long oldId = Long.parseLong(created.id());
        assertThat(created.approvalStatus()).isEqualTo("APPROVED");
        assertThat(created.origin()).isEqualTo("MANUAL");
        assertThat(created.contentHash()).isNotBlank();

        Integer testId = jdbc.queryForObject("""
                INSERT INTO mock_test_items (vol_id, title, difficulty, status)
                VALUES ('vol1', 'Published Lock Test', 'MEDIUM', 'PUBLISHED')
                RETURNING id
                """, Integer.class);
        jdbc.update("INSERT INTO mock_test_question_links (test_id, question_id, question_num) VALUES (?, ?, 101)",
                testId, oldId);

        assertThat(questionBankService.isQuestionLocked(oldId)).isTrue();

        QuestionBankQuestion editedVersion = questionBankService.updateQuestion(
                oldId, baseRequest("Mutated core", "B", "Exp v2"), adminId);
        long editedVersionId = Long.parseLong(editedVersion.id());
        assertThat(editedVersionId).isNotEqualTo(oldId);
        assertThat(editedVersion.version()).isEqualTo(2);
        assertThat(editedVersion.parentQuestionId()).isEqualTo(String.valueOf(oldId));
        assertThat(editedVersion.isCurrent()).isTrue();
        assertThat(editedVersion.questionText()).isEqualTo("Mutated core");
        assertThat(jdbc.queryForObject(
                "SELECT is_current FROM toeic_question_bank WHERE id = ?", Boolean.class, oldId)).isFalse();

        // Metadata-only update succeeds even when locked
        QuestionBankQuestion metaUpdated = questionBankService.updateQuestion(
                oldId, baseRequest("Core question v1", "A", "Updated metadata explanation"));
        assertThat(metaUpdated.explanation()).isEqualTo("Updated metadata explanation");

        // Create new version via endpoint
        String body = objectMapper.writeValueAsString(baseRequest("Core question v3", "C", "Exp v3"));
        mockMvc.perform(post("/api/admin/question-bank/questions/" + editedVersionId + "/new-version")
                        .with(user(adminEmail).roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.version").value(3))
                .andExpect(jsonPath("$.parentQuestionId").value(editedVersionId))
                .andExpect(jsonPath("$.isCurrent").value(true))
                .andExpect(jsonPath("$.code").value(created.code() + "~v3"));

        Boolean oldIsCurrent = jdbc.queryForObject(
                "SELECT is_current FROM toeic_question_bank WHERE id = ?", Boolean.class, oldId);
        assertThat(oldIsCurrent).isFalse();

        // Published test still reads the old version (does not filter is_current)
        List<MockTestQuestion> testQuestions = mockTestService.getTestQuestions(testId);
        assertThat(testQuestions).hasSize(1);
        assertThat(testQuestions.getFirst().id()).isEqualTo(oldId);
        assertThat(testQuestions.getFirst().questionText()).isEqualTo("Core question v1");
        assertThat(testQuestions.getFirst().correctAnswer()).isEqualTo("A");
    }

    @Test
    void importMockTestGroupsStimuliAndVersionsLockedOrEditedQuestions() {
        List<MockTestImportRequest.MockTestImportQuestionItem> items = buildMinimalSevenPartItems(
                "https://cdn.example.com/audio/p3_conv1.mp3",
                "Dear Ms. Lin, please review the attached invoice.",
                "Initial Part 5 text");

        MockTestImportRequest req1 = new MockTestImportRequest(
                "vol1", "QB Import Test 01", "Trung bình", null, 120, "DRAFT",
                false, false, items, List.of());
        MockTestImportResult res1 = mockTestService.importMockTest(req1);
        int testId = res1.test().id();

        List<Map<String, Object>> bankRows1 = jdbc.queryForList("""
                SELECT q.id, q.part, q.stimulus_id, q.group_order, q.source_item_key, q.approval_status, q.version
                FROM mock_test_question_links l
                JOIN toeic_question_bank q ON q.id = l.question_id
                WHERE l.test_id = ?
                ORDER BY l.question_num
                """, testId);
        assertThat(bankRows1).hasSize(9);

        // Two Part 3 questions share the same stimulus_id; Part 5 has null stimulus_id
        List<Map<String, Object>> part3Rows = bankRows1.stream()
                .filter(r -> "PART_3".equals(r.get("part"))).toList();
        assertThat(part3Rows).hasSize(2);
        assertThat(part3Rows.get(0).get("stimulus_id")).isNotNull();
        assertThat(part3Rows.get(0).get("stimulus_id")).isEqualTo(part3Rows.get(1).get("stimulus_id"));
        assertThat(part3Rows.get(0).get("group_order")).isEqualTo(1);
        assertThat(part3Rows.get(1).get("group_order")).isEqualTo(2);

        Map<String, Object> part5Row = bankRows1.stream()
                .filter(r -> "PART_5".equals(r.get("part"))).findFirst().orElseThrow();
        assertThat(part5Row.get("stimulus_id")).isNull();
        assertThat(part5Row.get("approval_status")).isEqualTo("DRAFT");
        long part5OldId = ((Number) part5Row.get("id")).longValue();

        // Mark Part 5 question as edited_by_admin = true, then re-import with overwriteExisting=true
        jdbc.update("UPDATE toeic_question_bank SET edited_by_admin = TRUE WHERE id = ?", part5OldId);
        List<MockTestImportRequest.MockTestImportQuestionItem> items2 = buildMinimalSevenPartItems(
                "https://cdn.example.com/audio/p3_conv1.mp3",
                "Dear Ms. Lin, please review the attached invoice.",
                "Updated Part 5 text");
        MockTestImportRequest req2 = new MockTestImportRequest(
                "vol1", "QB Import Test 01", "Trung bình", null, 120, "DRAFT",
                true, false, items2, List.of(), true);
        mockTestService.importMockTest(req2);

        // Must have created v2 and pointed mock_test_question_links to v2
        Long part5LinkedIdAfter = jdbc.queryForObject(
                "SELECT question_id FROM mock_test_question_links WHERE test_id = ? AND question_num = 101",
                Long.class, testId);
        assertThat(part5LinkedIdAfter).isNotNull().isNotEqualTo(part5OldId);
        Map<String, Object> v2Row = jdbc.queryForMap(
                "SELECT version, parent_question_id, is_current, external_code FROM toeic_question_bank WHERE id = ?",
                part5LinkedIdAfter);
        assertThat(v2Row.get("version")).isEqualTo(2);
        assertThat(((Number) v2Row.get("parent_question_id")).longValue()).isEqualTo(part5OldId);
        assertThat(v2Row.get("is_current")).isEqualTo(true);
        assertThat(String.valueOf(v2Row.get("external_code"))).endsWith("~v2");
    }

    @Test
    void bulkApproveRejectLimitAndSoftDeleteWork() {
        List<Long> overLimit = new ArrayList<>();
        for (long i = 1; i <= 501; i++) overLimit.add(i);
        assertThatThrownBy(() -> questionBankService.bulkApprove(overLimit, null))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        QuestionBankQuestion q = questionBankService.createQuestion(baseRequest("Bulk approval test", "A", null));
        long id = Long.parseLong(q.id());

        var rejectRes = questionBankService.bulkReject(List.of(id, 99999999L), adminId);
        assertThat(rejectRes.successCount()).isEqualTo(1);
        assertThat(rejectRes.failedCount()).isEqualTo(1);
        assertThat(questionBankService.getQuestion(id).approvalStatus()).isEqualTo("REJECTED");

        var approveRes = questionBankService.bulkApprove(List.of(id), adminId);
        assertThat(approveRes.successCount()).isEqualTo(1);
        assertThat(questionBankService.getQuestion(id).approvalStatus()).isEqualTo("APPROVED");

        questionBankService.deleteQuestion(id);
        assertThat(questionBankService.getQuestion(id)).isNull();
    }

    @Test
    void inactiveAccountsAreUnauthenticatedAndActiveStudentAndTeacherAreForbidden() throws Exception {
        String disabledEmail = "qb-disabled-" + UUID.randomUUID() + "@test.local";
        jdbc.update("""
                INSERT INTO users (id, email, password_hash, full_name, role, status)
                VALUES (?, ?, 'unused', 'Disabled Student', 'STUDENT', 'DISABLED')
                """, UUID.randomUUID(), disabledEmail);

        mockMvc.perform(get("/api/admin/question-bank/v2/questions")
                        .with(user(disabledEmail).roles("STUDENT")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin/question-bank/v2/questions")
                        .with(user(studentEmail).roles("STUDENT")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/question-bank/v2/questions")
                        .with(user(teacherEmail).roles("TEACHER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/question-bank/v2/questions")
                        .with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isOk());
    }

    @Test
    void readingCardPreservesStableQuestionIdsAcrossReorderInsertDelete() {
        Map<String, Object> q1 = new LinkedHashMap<>(Map.of(
                "questionNum", "101", "question", "Q1 text",
                "options", List.of("A1", "B1", "C1", "D1"), "correctIndex", 0));
        Map<String, Object> q2 = new LinkedHashMap<>(Map.of(
                "questionNum", "102", "question", "Q2 text",
                "options", List.of("A2", "B2", "C2", "D2"), "correctIndex", 1));
        Map<String, Object> q3 = new LinkedHashMap<>(Map.of(
                "questionNum", "103", "question", "Q3 text",
                "options", List.of("A3", "B3", "C3", "D3"), "correctIndex", 2));

        ReadingExerciseCard created = readingService.createCard(Map.of(
                "title", "Stable ID Reading Card",
                "category", "part5",
                "status", "draft",
                "sampleQuestions", List.of(q1, q2, q3)), null);

        List<Map<String, Object>> saved1 = created.sampleQuestions();
        assertThat(saved1).hasSize(3);
        String id1 = String.valueOf(saved1.get(0).get("id"));
        String id3 = String.valueOf(saved1.get(2).get("id"));
        assertThat(id1).isNotBlank();
        assertThat(id3).isNotBlank();

        // Reorder (q3 first, q1 last), delete q2, insert new q4 without id
        Map<String, Object> q3Copy = new LinkedHashMap<>(saved1.get(2));
        Map<String, Object> q1Copy = new LinkedHashMap<>(saved1.get(0));
        Map<String, Object> q4New = new LinkedHashMap<>(Map.of(
                "questionNum", "104", "question", "Q4 new",
                "options", List.of("A4", "B4", "C4", "D4"), "correctIndex", 3));

        ReadingExerciseCard updated = readingService.updateCard(created.id(), Map.of(
                "title", "Stable ID Reading Card",
                "category", "part5",
                "status", "draft",
                "sampleQuestions", List.of(q3Copy, q4New, q1Copy)), null);

        List<Map<String, Object>> saved2 = updated.sampleQuestions();
        assertThat(saved2).hasSize(3);
        assertThat(saved2.get(0).get("id")).isEqualTo(id3);
        assertThat(saved2.get(1).get("id")).isNotNull().isNotEqualTo(id1).isNotEqualTo(id3);
        assertThat(saved2.get(2).get("id")).isEqualTo(id1);
    }

    private QuestionBankQuestionRequest baseRequest(String text, String correctAnswer, String explanation) {
        return new QuestionBankQuestionRequest(
                null,
                "Part 5",
                text,
                null,
                null,
                null,
                List.of(
                        new QuestionBankOption("A", "Option A", "A".equals(correctAnswer)),
                        new QuestionBankOption("B", "Option B", "B".equals(correctAnswer)),
                        new QuestionBankOption("C", "Option C", "C".equals(correctAnswer)),
                        new QuestionBankOption("D", "Option D", "D".equals(correctAnswer))),
                correctAnswer,
                "Reading (Đọc hiểu)",
                "650-750",
                explanation,
                "DRAFT");
    }

    private List<MockTestImportRequest.MockTestImportQuestionItem> buildMinimalSevenPartItems(
            String part3Audio,
            String part6Passage,
            String part5Text) {
        Map<String, String> opts = Map.of("A", "Opt A", "B", "Opt B", "C", "Opt C", "D", "Opt D");
        return List.of(
                new MockTestImportRequest.MockTestImportQuestionItem(1, "PART_1", "P1", null, null, "/p1.mp3", "/p1.jpg", opts, null, "A", null, null, null, null, List.of()),
                new MockTestImportRequest.MockTestImportQuestionItem(7, "PART_2", "P2", null, null, "/p2.mp3", null, Map.of("A", "A", "B", "B", "C", "C"), null, "B", null, null, null, null, List.of()),
                new MockTestImportRequest.MockTestImportQuestionItem(32, "PART_3", "P3 Q1", null, null, part3Audio, null, opts, null, "A", null, "Transcript 1", null, null, List.of()),
                new MockTestImportRequest.MockTestImportQuestionItem(33, "PART_3", "P3 Q2", null, null, part3Audio, null, opts, null, "C", null, "Transcript 1", null, null, List.of()),
                new MockTestImportRequest.MockTestImportQuestionItem(71, "PART_4", "P4 Q1", null, null, "/p4.mp3", null, opts, null, "D", null, "Talk 1", null, null, List.of()),
                new MockTestImportRequest.MockTestImportQuestionItem(101, "PART_5", part5Text, null, null, null, null, opts, null, "A", null, null, null, null, List.of()),
                new MockTestImportRequest.MockTestImportQuestionItem(131, "PART_6", "P6 Q1", part6Passage, null, null, null, opts, null, "B", null, null, null, null, List.of()),
                new MockTestImportRequest.MockTestImportQuestionItem(132, "PART_6", "P6 Q2", part6Passage, null, null, null, opts, null, "C", null, null, null, null, List.of()),
                new MockTestImportRequest.MockTestImportQuestionItem(147, "PART_7", "P7 Q1", "Part 7 passage", null, null, null, opts, null, "D", null, null, null, null, List.of())
        );
    }
}

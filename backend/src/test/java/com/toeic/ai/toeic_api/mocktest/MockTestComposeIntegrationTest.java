package com.toeic.ai.toeic_api.mocktest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MockTestComposeIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockTestComposeService composeService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private String adminEmail;
    private String studentEmail;
    private String teacherEmail;

    @BeforeEach
    void setUp() {
        adminEmail = "compose-admin-" + UUID.randomUUID() + "@test.local";
        studentEmail = "compose-student-" + UUID.randomUUID() + "@test.local";
        teacherEmail = "compose-teacher-" + UUID.randomUUID() + "@test.local";
        jdbc.update("INSERT INTO users (id, email, full_name, password_hash, role, status) VALUES (?, ?, 'Compose Admin', 'x', 'ADMIN', 'ACTIVE')",
                UUID.randomUUID(), adminEmail);
        jdbc.update("INSERT INTO users (id, email, full_name, password_hash, role, status) VALUES (?, ?, 'Compose Student', 'x', 'STUDENT', 'ACTIVE')",
                UUID.randomUUID(), studentEmail);
        jdbc.update("INSERT INTO users (id, email, full_name, password_hash, role, status) VALUES (?, ?, 'Compose Teacher', 'x', 'TEACHER', 'ACTIVE')",
                UUID.randomUUID(), teacherEmail);
    }

    @Test
    void composeEndpointsEnforce401And403() throws Exception {
        mockMvc.perform(get("/api/admin/mock-tests/compose/candidates"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin/mock-tests/compose/candidates").with(user(studentEmail).roles("STUDENT")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/mock-tests/compose/candidates").with(user(teacherEmail).roles("TEACHER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/question-bank/v2/questions").with(user(teacherEmail).roles("TEACHER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/mock-tests/compose/candidates").with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/admin/mock-tests/compose/draft").with(csrf())
                        .with(user(studentEmail).roles("STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"x\",\"volId\":\"vol1\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void bulkQuestionBankEndpointsEnforce500IdLimit() throws Exception {
        StringBuilder sb = new StringBuilder("{\"ids\":[");
        for (int i = 1; i <= 501; i++) {
            if (i > 1) sb.append(",");
            sb.append(i);
        }
        sb.append("]}");
        String body501 = sb.toString();

        for (String path : List.of(
                "/api/admin/question-bank/questions/approve",
                "/api/admin/question-bank/questions/reject",
                "/api/admin/question-bank/v2/duplicates/soft-delete",
                "/api/admin/question-bank/v2/trash/restore")) {
            mockMvc.perform(post(path).with(csrf()).with(user(adminEmail).roles("ADMIN"))
                            .contentType(MediaType.APPLICATION_JSON).content(body501))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void candidateSearchAppliesOptionalFiltersAndClampsPagingInBothLayouts() {
        UUID batchId = UUID.randomUUID();

        var flat = composeService.searchCandidates(
                " part 5 ", "650-750", " grammar ", " manual ", UUID.randomUUID().toString(),
                "used", " invoice ", " source-1 ", batchId, false, -2, 500);
        assertThat(flat.groupByStimulus()).isFalse();
        assertThat(flat.page()).isZero();
        assertThat(flat.size()).isEqualTo(100);
        assertThat(flat.totalPages()).isEqualTo(1);

        var grouped = composeService.searchCandidates(
                "PART_7", "ALL", "", "ALL", null, "unused", "meeting", null,
                null, true, 2, 0);
        assertThat(grouped.groupByStimulus()).isTrue();
        assertThat(grouped.page()).isEqualTo(2);
        assertThat(grouped.size()).isEqualTo(1);
        assertThat(grouped.totalPages()).isEqualTo(1);
        assertThat(grouped.groups()).isEmpty();
    }

    @Test
    void full200QuestionComposeLifecycleValidationPublishCloneUpgradeAndVocabHook() throws Exception {
        // Seed 200 APPROVED current questions + 1 DRAFT question + 1 existing vocab word
        String existingVocabWord = "composeuniq" + UUID.randomUUID().toString().substring(0, 6);
        String vocabSetId = "cmp-vset-" + UUID.randomUUID().toString().substring(0, 6);
        jdbc.update("INSERT INTO vocabulary_test_sets (id, title, year, category, status, origin) VALUES (?, 'Compose Vocab Set', '2024', 'TOEIC', 'PUBLISHED', 'MANUAL')",
                vocabSetId);
        jdbc.update("""
                INSERT INTO vocabulary_items (id, set_id, word, lemma, part_of_speech, pos_norm, meaning, approval_status)
                VALUES (?, ?, ?, ?, 'Noun', 'noun', 'meaning', 'APPROVED')
                """, UUID.randomUUID(), vocabSetId, existingVocabWord, existingVocabWord);

        List<Long> all200Ids = seed200ApprovedQuestions(existingVocabWord);
        Long draftOnlyId = jdbc.queryForObject("""
                INSERT INTO toeic_question_bank (external_code, part, question_text, options, correct_answer, status, approval_status, is_current, origin)
                VALUES (?, 'PART_5', 'Draft only question', '[{"id":"A","text":"a","isCorrect":true},{"id":"B","text":"b","isCorrect":false}]'::jsonb, 'A', 'DRAFT', 'DRAFT', TRUE, 'MANUAL')
                RETURNING id
                """, Long.class, "CMP-DRAFT-" + UUID.randomUUID());

        // Candidate search must exclude DRAFT questions
        mockMvc.perform(get("/api/admin/mock-tests/compose/candidates?keyword=" + "Draft only question")
                        .with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(0));

        // 1. Create incomplete draft (only 1 question) -> validate shows blocking errors, publish fails 400
        String draftBody = """
                {
                  "title": "Composed Full Test %s",
                  "volId": "vol1",
                  "difficulty": "Trung bình",
                  "durationMinutes": 120,
                  "items": [{"questionId": %d}]
                }
                """.formatted(UUID.randomUUID().toString().substring(0, 6), all200Ids.getFirst());

        MvcResult createRes = mockMvc.perform(post("/api/admin/mock-tests/compose/draft").with(csrf())
                        .with(user(adminEmail).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(draftBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.test.version").value(1))
                .andExpect(jsonPath("$.test.creationSource").value("QUESTION_BANK"))
                .andExpect(jsonPath("$.validation.canPublish").value(false))
                .andReturn();

        JsonNode created = objectMapper.readTree(createRes.getResponse().getContentAsString());
        int testId = created.path("test").path("id").asInt();

        mockMvc.perform(post("/api/admin/mock-tests/compose/" + testId + "/publish").with(csrf())
                        .with(user(adminEmail).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":1,\"confirmCustomStructure\":false}"))
                .andExpect(status().isBadRequest());

        // 2. Reject DRAFT question in compose PUT -> 400
        mockMvc.perform(put("/api/admin/mock-tests/compose/" + testId).with(csrf())
                        .with(user(adminEmail).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":1,\"items\":[{\"questionId\":" + draftOnlyId + "}]}"))
                .andExpect(status().isBadRequest());

        // 3. Stale expectedVersion -> 409 Conflict
        mockMvc.perform(put("/api/admin/mock-tests/compose/" + testId).with(csrf())
                        .with(user(adminEmail).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"questionId\":" + all200Ids.getFirst() + "]}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(put("/api/admin/mock-tests/compose/" + testId).with(csrf())
                        .with(user(adminEmail).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":99,\"items\":[{\"questionId\":" + all200Ids.getFirst() + "}]}"))
                .andExpect(status().isConflict());

        // 4. Update draft with all 200 questions -> version becomes 2, canPublish = true
        String itemsJson = all200Ids.stream().map(id -> "{\"questionId\":" + id + "}").collect(Collectors.joining(","));
        mockMvc.perform(put("/api/admin/mock-tests/compose/" + testId).with(csrf())
                        .with(user(adminEmail).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":1,\"items\":[" + itemsJson + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.test.version").value(2))
                .andExpect(jsonPath("$.validation.canPublish").value(true))
                .andExpect(jsonPath("$.validation.totalQuestions").value(200));

        // 5. Publish test -> status=PUBLISHED, version=3
        mockMvc.perform(post("/api/admin/mock-tests/compose/" + testId + "/publish").with(csrf())
                        .with(user(adminEmail).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":2,\"confirmCustomStructure\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.test.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.test.version").value(3));

        // 6. Published test blocks editing (409) & blocks unapproving its questions (409 / FAILED)
        mockMvc.perform(put("/api/admin/mock-tests/compose/" + testId).with(csrf())
                        .with(user(adminEmail).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":3,\"items\":[]}"))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/admin/question-bank/questions/" + all200Ids.getFirst() + "/reject").with(csrf())
                        .with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/admin/question-bank/questions/reject").with(csrf())
                        .with(user(adminEmail).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\":[" + all200Ids.getFirst() + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.failedCount").value(1));

        // 7. Student room compatibility: getTestQuestions returns 200 questions
        MvcResult roomRes = mockMvc.perform(get("/api/mock-tests/" + testId + "/questions")
                        .with(user(studentEmail).roles("STUDENT")))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(objectMapper.readTree(roomRes.getResponse().getContentAsString()).size()).isEqualTo(200);

        // 8. Vocab extraction hook ran without duplicating existingVocabWord
        Integer vocabDupCount = jdbc.queryForObject(
                "SELECT count(*) FROM vocabulary_items WHERE lower(word) = lower(?) AND deleted_at IS NULL",
                Integer.class, existingVocabWord);
        assertThat(vocabDupCount).isEqualTo(1);
        Integer mockSetCount = jdbc.queryForObject(
                "SELECT count(*) FROM vocabulary_test_sets WHERE source_type = 'MOCK_TEST' AND source_id = ? AND status = 'DRAFT'",
                Integer.class, String.valueOf(testId));
        assertThat(mockSetCount).isEqualTo(1);

        // 9. Create new version of first question -> published test still points to old version; clone & upgrade in draft
        MvcResult verRes = mockMvc.perform(post("/api/admin/question-bank/questions/" + all200Ids.getFirst() + "/new-version").with(csrf())
                        .with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode versionResponse = objectMapper.readTree(verRes.getResponse().getContentAsString());
        long newVersionId = versionResponse.path("id").asLong();
        assertThat(versionResponse.path("options").size()).isEqualTo(2);
        mockMvc.perform(post("/api/admin/question-bank/questions/" + newVersionId + "/approve").with(csrf())
                        .with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isOk());

        MvcResult cloneRes = mockMvc.perform(post("/api/admin/mock-tests/compose/" + testId + "/clone").with(csrf())
                        .with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.test.status").value("DRAFT"))
                .andExpect(jsonPath("$.items[0].questionId").value(String.valueOf(all200Ids.getFirst())))
                .andExpect(jsonPath("$.items[0].hasNewerVersion").value(true))
                .andReturn();
        int clonedId = objectMapper.readTree(cloneRes.getResponse().getContentAsString()).path("test").path("id").asInt();
        int clonedVersion = objectMapper.readTree(cloneRes.getResponse().getContentAsString())
                .path("test").path("version").asInt();

        mockMvc.perform(post("/api/admin/mock-tests/compose/" + clonedId + "/questions/" + all200Ids.getFirst()
                        + "/upgrade-version?expectedVersion=" + clonedVersion)
                        .with(csrf()).with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].questionId").value(String.valueOf(newVersionId)))
                .andExpect(jsonPath("$.items[0].hasNewerVersion").value(false));

        // 10. Optimistic locking conflict on stale expectedVersion
        mockMvc.perform(put("/api/admin/mock-tests/compose/" + clonedId).with(csrf())
                        .with(user(adminEmail).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":0,\"items\":[{\"questionId\":" + newVersionId + "}]}"))
                .andExpect(status().isConflict());
    }

    @Test
    void validateFlagsMissingAudioOrphanedSourceAndDuplicateContentHash() throws Exception {
        String opts = "{\"A\":\"A\",\"B\":\"B\",\"C\":\"C\",\"D\":\"D\"}";
        String dupHash = "dup-" + UUID.randomUUID();
        Long p1NoAudio = jdbc.queryForObject("""
                INSERT INTO toeic_question_bank
                    (external_code, part, question_text, audio_url, image_url, options, correct_answer,
                     status, approval_status, is_current, origin, source_status, content_hash)
                VALUES (?, 'PART_1', 'No audio', NULL, '/img.png', ?::jsonb, 'A',
                        'PUBLISHED', 'APPROVED', TRUE, 'MANUAL', 'ORPHANED', ?)
                RETURNING id
                """, Long.class, "VAL-1-" + UUID.randomUUID(), opts, dupHash);
        Long p5Dup = jdbc.queryForObject("""
                INSERT INTO toeic_question_bank
                    (external_code, part, question_text, options, correct_answer,
                     status, approval_status, is_current, origin, source_status, content_hash)
                VALUES (?, 'PART_5', 'Dup hash', ?::jsonb, 'A',
                        'PUBLISHED', 'APPROVED', TRUE, 'MANUAL', 'ACTIVE', ?)
                RETURNING id
                """, Long.class, "VAL-2-" + UUID.randomUUID(), opts, dupHash);

        String body = """
                {
                  "title": "Validate Checks %s",
                  "volId": "vol1",
                  "targetStructure": {"PART_1":1,"PART_2":0,"PART_3":0,"PART_4":0,"PART_5":1,"PART_6":0,"PART_7":0},
                  "items": [{"questionId": %d}, {"questionId": %d}]
                }
                """.formatted(UUID.randomUUID(), p1NoAudio, p5Dup);
        MvcResult createRes = mockMvc.perform(post("/api/admin/mock-tests/compose/draft").with(csrf())
                        .with(user(adminEmail).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        int testId = objectMapper.readTree(createRes.getResponse().getContentAsString()).path("test").path("id").asInt();

        mockMvc.perform(post("/api/admin/mock-tests/compose/" + testId + "/validate").with(csrf())
                        .with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canPublish").value(false))
                .andExpect(jsonPath("$.blockingErrors[?(@.code == 'MISSING_AUDIO')]").isNotEmpty())
                .andExpect(jsonPath("$.warnings[?(@.code == 'ORPHANED_SOURCE')]").isNotEmpty())
                .andExpect(jsonPath("$.warnings[?(@.code == 'DUPLICATE_CONTENT_HASH')]").isNotEmpty());
    }

    @Test
    void customStructureRequiresConfirmAndAutoSuggestUsesGroupDpPreviewOnly() throws Exception {
        String customBody = """
                {
                  "title": "Mini Custom Test %s",
                  "volId": "vol1",
                  "targetStructure": {"PART_1":0,"PART_2":0,"PART_3":0,"PART_4":0,"PART_5":1,"PART_6":0,"PART_7":0},
                  "items": []
                }
                """.formatted(UUID.randomUUID().toString().substring(0, 6));

        Long p5Id = jdbc.queryForObject("""
                INSERT INTO toeic_question_bank (external_code, part, question_text, options, correct_answer, status, approval_status, is_current, origin)
                VALUES (?, 'PART_5', 'Mini P5 question', '[{"id":"A","text":"a","isCorrect":true},{"id":"B","text":"b","isCorrect":false}]'::jsonb, 'A', 'PUBLISHED', 'APPROVED', TRUE, 'MANUAL')
                RETURNING id
                """, Long.class, "CMP-MINI-" + UUID.randomUUID());

        MvcResult res = mockMvc.perform(post("/api/admin/mock-tests/compose/draft").with(csrf())
                        .with(user(adminEmail).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(customBody))
                .andExpect(status().isCreated())
                .andReturn();
        int testId = objectMapper.readTree(res.getResponse().getContentAsString()).path("test").path("id").asInt();

        mockMvc.perform(put("/api/admin/mock-tests/compose/" + testId).with(csrf())
                        .with(user(adminEmail).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":1,\"items\":[{\"questionId\":" + p5Id + "}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.validation.customStructure").value(true))
                .andExpect(jsonPath("$.validation.canPublish").value(true));

        // Without confirmCustomStructure -> 400
        mockMvc.perform(post("/api/admin/mock-tests/compose/" + testId + "/publish").with(csrf())
                        .with(user(adminEmail).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":2,\"confirmCustomStructure\":false}"))
                .andExpect(status().isBadRequest());

        // With confirmCustomStructure=true -> 200 PUBLISHED
        mockMvc.perform(post("/api/admin/mock-tests/compose/" + testId + "/publish").with(csrf())
                        .with(user(adminEmail).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":2,\"confirmCustomStructure\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.test.status").value("PUBLISHED"));

        // Auto-suggest preview only
        mockMvc.perform(post("/api/admin/mock-tests/compose/auto-suggest").with(csrf())
                        .with(user(adminEmail).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetStructure\":{\"PART_5\":1},\"seed\":123,\"preferUnused\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.previewOnly").value(true));
    }

    @Test
    void autoSuggestUsesStimulusGroupsExclusionsAndBestPartialSubsetThenAllowsUnpublish() throws Exception {
        List<Long> preExistingPart3 = jdbc.queryForList(
                "SELECT id FROM toeic_question_bank WHERE part = 'PART_3' AND approval_status = 'APPROVED' AND deleted_at IS NULL",
                Long.class);
        if (!preExistingPart3.isEmpty()) {
            String marks = String.join(",", Collections.nCopies(preExistingPart3.size(), "?"));
            jdbc.update("UPDATE toeic_question_bank SET approval_status = 'DRAFT' WHERE id IN (" + marks + ")",
                    preExistingPart3.toArray());
        }
        try {
            List<Long> questionIds = seed200ApprovedQuestions("suggest-word-" + UUID.randomUUID());
            var exact = composeService.autoSuggest(new MockTestComposeService.AutoSuggestRequest(
                    Map.of("PART_3", 6, "PART_5", 2), List.of(), "MEDIUM", true, 123L));
            assertThat(exact.suggestedQuestions()).hasSize(8);
            assertThat(exact.partSummaries()).filteredOn(summary -> summary.part().equals("PART_3"))
                    .singleElement().satisfies(summary -> {
                        assertThat(summary.suggested()).isEqualTo(6);
                        assertThat(summary.exactMatch()).isTrue();
                    });

            Long excludedGroupMember = questionIds.stream().filter(id -> jdbc.queryForObject(
                    "SELECT part = 'PART_3' FROM toeic_question_bank WHERE id = ?", Boolean.class, id)).findFirst().orElseThrow();
            var partial = composeService.autoSuggest(new MockTestComposeService.AutoSuggestRequest(
                    Map.of("PART_3", 2), List.of(excludedGroupMember), null, false, 7L));
            assertThat(partial.suggestedQuestions()).isEmpty();
            assertThat(partial.partSummaries()).filteredOn(summary -> summary.part().equals("PART_3"))
                    .singleElement().satisfies(summary -> assertThat(summary.exactMatch()).isFalse());

            MvcResult draft = mockMvc.perform(post("/api/admin/mock-tests/compose/draft").with(csrf())
                            .with(user(adminEmail).roles("ADMIN"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"title":"Unpublish test %s","volId":"vol1","durationMinutes":15,
                                     "targetStructure":{"PART_1":0,"PART_2":0,"PART_3":0,"PART_4":0,"PART_5":1,"PART_6":0,"PART_7":0},
                                     "items":[{"questionId":%d}]}
                                    """.formatted(UUID.randomUUID(), questionIds.get(100))))
                    .andExpect(status().isCreated()).andReturn();
            int testId = objectMapper.readTree(draft.getResponse().getContentAsString()).path("test").path("id").asInt();
            mockMvc.perform(post("/api/admin/mock-tests/compose/" + testId + "/unpublish?expectedVersion=1")
                            .with(csrf()).with(user(adminEmail).roles("ADMIN")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.test.status").value("DRAFT"));
        } finally {
            if (!preExistingPart3.isEmpty()) {
                String marks = String.join(",", Collections.nCopies(preExistingPart3.size(), "?"));
                jdbc.update("UPDATE toeic_question_bank SET approval_status = 'APPROVED' WHERE id IN (" + marks + ")",
                        preExistingPart3.toArray());
            }
        }
    }

    private List<Long> seed200ApprovedQuestions(String vocabWord) {
        List<Long> ids = new ArrayList<>();
        String prefix = "CMP-" + UUID.randomUUID().toString().substring(0, 6);
        String opts = "[{\"id\":\"A\",\"text\":\"optA\",\"isCorrect\":true},{\"id\":\"B\",\"text\":\"optB\",\"isCorrect\":false}]";
        String vocabJson = "[{\"word\":\"" + vocabWord + "\",\"meaning\":\"nghia\"}]";

        for (int i = 0; i < 6; i++) {
            ids.add(insertStandalone(prefix + "-P1-" + i, "PART_1", "/a.mp3", "/img.png", opts, i == 0 ? vocabJson : "[]"));
        }
        for (int i = 0; i < 25; i++) {
            ids.add(insertStandalone(prefix + "-P2-" + i, "PART_2", "/a.mp3", null, opts, "[]"));
        }
        ids.addAll(insertStimulusGroups(prefix + "-P3", "PART_3", 13, 3, "/a.mp3", null, opts));
        ids.addAll(insertStimulusGroups(prefix + "-P4", "PART_4", 10, 3, "/a.mp3", null, opts));
        for (int i = 0; i < 30; i++) {
            ids.add(insertStandalone(prefix + "-P5-" + i, "PART_5", null, null, opts, "[]"));
        }
        ids.addAll(insertStimulusGroups(prefix + "-P6", "PART_6", 4, 4, null, "Passage P6", opts));
        ids.addAll(insertStimulusGroups(prefix + "-P7", "PART_7", 18, 3, null, "Passage P7", opts));
        return ids;
    }

    private Long insertStandalone(String code, String part, String audio, String image, String opts, String vocabJson) {
        return jdbc.queryForObject("""
                INSERT INTO toeic_question_bank
                    (external_code, part, question_text, audio_url, image_url, options, correct_answer,
                     vocab_list, status, approval_status, is_current, origin)
                VALUES (?, ?, ?, ?, ?, ?::jsonb, 'A', ?::jsonb, 'PUBLISHED', 'APPROVED', TRUE, 'MANUAL')
                RETURNING id
                """, Long.class, code, part, "Question " + code, audio, image, opts, vocabJson);
    }

    private List<Long> insertStimulusGroups(
            String prefix, String part, int numGroups, int groupSize, String audio, String passage, String opts) {
        List<Long> out = new ArrayList<>();
        for (int g = 0; g < numGroups; g++) {
            Long stimId = jdbc.queryForObject("""
                    INSERT INTO question_bank_stimuli (part, passage, audio_url, stimulus_hash)
                    VALUES (?, ?, ?, ?)
                    RETURNING id
                    """, Long.class, part, passage, audio, UUID.randomUUID().toString());
            for (int k = 0; k < groupSize; k++) {
                String code = prefix + "-G" + g + "-Q" + k;
                Long qId = jdbc.queryForObject("""
                        INSERT INTO toeic_question_bank
                            (external_code, part, question_text, passage, audio_url, options, correct_answer,
                             status, approval_status, is_current, origin, stimulus_id, group_order)
                        VALUES (?, ?, ?, ?, ?, ?::jsonb, 'A', 'PUBLISHED', 'APPROVED', TRUE, 'MANUAL', ?, ?)
                        RETURNING id
                        """, Long.class, code, part, "Question " + code, passage, audio, opts, stimId, k + 1);
                out.add(qId);
            }
        }
        return out;
    }

    @Test
    void objectMapOptionsAndImportBatchFilterWorkEndToEndWithStudentFlow() throws Exception {
        UUID batchId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO question_bank_import_batches (id, file_name, origin, dry_run, status, total_rows, created_count, duplicate_count, conflict_count, error_count)
                VALUES (?, 'batch-compose-test.json', 'IMPORT_FILE', FALSE, 'COMMITTED', 1, 1, 0, 0, 0)
                """, batchId);

        Long qObjId = jdbc.queryForObject("""
                INSERT INTO toeic_question_bank
                    (external_code, part, question_text, options, correct_answer, status, approval_status, is_current, origin, import_batch_id)
                VALUES (?, 'PART_5', 'Sample object options question',
                        '{"A":"Option A","B":"Option B","C":"Option C","D":"Option D"}'::jsonb,
                        'B', 'PUBLISHED', 'APPROVED', TRUE, 'IMPORT_FILE', ?)
                RETURNING id
                """, Long.class, "OBJ-" + UUID.randomUUID(), batchId);

        Long qArrId = jdbc.queryForObject("""
                INSERT INTO toeic_question_bank
                    (external_code, part, question_text, options, correct_answer, status, approval_status, is_current, origin)
                VALUES (?, 'PART_5', 'Sample array options question',
                        '[{"id":"A","text":"Arr A"},{"id":"B","text":"Arr B"},{"id":"C","text":"Arr C"},{"id":"D","text":"Arr D"}]'::jsonb,
                        'C', 'PUBLISHED', 'APPROVED', TRUE, 'MANUAL')
                RETURNING id
                """, Long.class, "ARR-" + UUID.randomUUID());

        // Candidate search filtered by importBatchId must find qObjId and return parsed options
        mockMvc.perform(get("/api/admin/mock-tests/compose/candidates?origin=IMPORT_FILE&importBatchId=" + batchId)
                        .with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(1))
                .andExpect(jsonPath("$.items[0].id").value(String.valueOf(qObjId)))
                .andExpect(jsonPath("$.items[0].options.length()").value(4))
                .andExpect(jsonPath("$.items[0].options[1].id").value("B"))
                .andExpect(jsonPath("$.items[0].options[1].isCorrect").value(true));

        // Create custom mini-test with both object & array option formats -> validate must pass with 0 blockingErrors
        String draftBody = """
                {
                  "title": "Object Format Test %s",
                  "volId": "vol1",
                  "difficulty": "Trung bình",
                  "durationMinutes": 15,
                  "targetStructure": {"PART_1":0,"PART_2":0,"PART_3":0,"PART_4":0,"PART_5":2,"PART_6":0,"PART_7":0},
                  "items": [{"questionId": %d}, {"questionId": %d}]
                }
                """.formatted(UUID.randomUUID().toString().substring(0, 6), qObjId, qArrId);

        MvcResult createRes = mockMvc.perform(post("/api/admin/mock-tests/compose/draft").with(csrf())
                        .with(user(adminEmail).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(draftBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.validation.canPublish").value(true))
                .andExpect(jsonPath("$.items[0].options.length()").value(4))
                .andExpect(jsonPath("$.items[1].options.length()").value(4))
                .andReturn();

        int testId = objectMapper.readTree(createRes.getResponse().getContentAsString()).path("test").path("id").asInt();

        mockMvc.perform(post("/api/admin/mock-tests/compose/" + testId + "/publish").with(csrf())
                        .with(user(adminEmail).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":1,\"confirmCustomStructure\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.test.status").value("PUBLISHED"));

        // Student endpoint must load both object and array options as Map {A,B,C,D}
        mockMvc.perform(get("/api/mock-tests/" + testId + "/questions")
                        .with(user(studentEmail).roles("STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].options.B").value("Option B"))
                .andExpect(jsonPath("$[1].options.C").value("Arr C"));

        // Student submit must succeed even if student has not completed onboarding yet
        mockMvc.perform(post("/api/mock-tests/submit").with(csrf())
                        .with(user(studentEmail).roles("STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"testId\":" + testId + ",\"score\":10,\"listeningScore\":5,\"readingScore\":5,\"correctCount\":2,\"totalCount\":2,\"durationSeconds\":45}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.score").value(10));
    }
}

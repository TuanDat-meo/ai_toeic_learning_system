package com.toeic.ai.toeic_api.questionbank;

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
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
class QuestionBankStep4BacklogIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private String adminEmail;

    @BeforeEach
    void setUp() {
        adminEmail = "qb4-backlog-" + UUID.randomUUID() + "@test.local";
        UUID adminId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO users (id, email, full_name, password_hash, role, status)
                VALUES (?, ?, 'QB4 Backlog Admin', 'x', 'ADMIN', 'ACTIVE')
                """, adminId, adminEmail);
    }

    @Test
    void listeningCardUpdatesAndReordersKeepStableKeysAndPreventOrphans() throws Exception {
        String createPayload = """
                {
                  "title": "Listening Stable Key Card",
                  "testNumber": 1,
                  "part": "Part 2",
                  "year": "2024",
                  "totalQuestions": 2,
                  "audioUrl": "/audio/sample.mp3",
                  "fullTranscript": "Where is the meeting?",
                  "vietnameseTranslation": "Cuộc họp ở đâu?",
                  "contentStatus": "PUBLISHED",
                  "questions": [
                    {
                      "part": "Part 2",
                      "question": "Where is the meeting?",
                      "audioUrl": "/audio/q1.mp3",
                      "options": {"A": "In Room 201", "B": "At 3 PM", "C": "Yes, I did"},
                      "correctAnswer": "A"
                    },
                    {
                      "part": "Part 2",
                      "question": "Who called earlier?",
                      "audioUrl": "/audio/q2.mp3",
                      "options": {"A": "Ms. Lee", "B": "Yesterday", "C": "In the lobby"},
                      "correctAnswer": "A"
                    }
                  ]
                }
                """;

        MvcResult createRes = mockMvc.perform(post("/api/admin/listening/cards").with(csrf())
                        .with(user(adminEmail).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(createPayload))
                .andExpect(status().isCreated())
                .andReturn();
        String cardId = objectMapper.readTree(createRes.getResponse().getContentAsString()).path("id").asText();

        // Trigger initial sync to Question Bank
        mockMvc.perform(post("/api/admin/question-bank/aggregation/backfill?dryRun=false&limit=500&offset=0")
                        .with(csrf()).with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isOk());

        List<Map<String, Object>> rows1 = jdbc.queryForList("""
                SELECT id, stable_key, question_text FROM listening_dictation_questions
                WHERE card_id = ? ORDER BY question_index ASC
                """, cardId);
        assertThat(rows1).hasSize(2);
        long id1 = ((Number) rows1.get(0).get("id")).longValue();
        long id2 = ((Number) rows1.get(1).get("id")).longValue();
        String sk1 = (String) rows1.get(0).get("stable_key");
        String sk2 = (String) rows1.get(1).get("stable_key");
        assertThat(sk1).isNotBlank();
        assertThat(sk2).isNotBlank();

        // Save twice via PUT (even without stableKey in payload), swapping order and inserting a 3rd question
        String reorderAndInsertPayload = """
                {
                  "title": "Listening Stable Key Card",
                  "testNumber": 1,
                  "part": "Part 2",
                  "year": "2024",
                  "totalQuestions": 3,
                  "audioUrl": "/audio/sample.mp3",
                  "fullTranscript": "Where is the meeting?",
                  "vietnameseTranslation": "Cuộc họp ở đâu?",
                  "contentStatus": "PUBLISHED",
                  "questions": [
                    {
                      "part": "Part 2",
                      "question": "Who called earlier?",
                      "audioUrl": "/audio/q2.mp3",
                      "options": {"A": "Ms. Lee", "B": "Yesterday", "C": "In the lobby"},
                      "correctAnswer": "A"
                    },
                    {
                      "part": "Part 2",
                      "question": "When is the deadline?",
                      "audioUrl": "/audio/q3.mp3",
                      "options": {"A": "Next Friday", "B": "At the desk", "C": "By train"},
                      "correctAnswer": "A"
                    },
                    {
                      "part": "Part 2",
                      "question": "Where is the meeting?",
                      "audioUrl": "/audio/q1.mp3",
                      "options": {"A": "In Room 201", "B": "At 3 PM", "C": "Yes, I did"},
                      "correctAnswer": "A"
                    }
                  ]
                }
                """;

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(put("/api/admin/listening/cards/" + cardId).with(csrf())
                            .with(user(adminEmail).roles("ADMIN"))
                            .contentType(MediaType.APPLICATION_JSON).content(reorderAndInsertPayload))
                    .andExpect(status().isOk());
        }

        List<Map<String, Object>> rows2 = jdbc.queryForList("""
                SELECT id, stable_key, question_text FROM listening_dictation_questions
                WHERE card_id = ? ORDER BY question_index ASC
                """, cardId);
        assertThat(rows2).hasSize(3);
        assertThat(((Number) rows2.get(0).get("id")).longValue()).isEqualTo(id2);
        assertThat(rows2.get(0).get("stable_key")).isEqualTo(sk2);
        assertThat(((Number) rows2.get(2).get("id")).longValue()).isEqualTo(id1);
        assertThat(rows2.get(2).get("stable_key")).isEqualTo(sk1);

        // Re-sync bank and verify NO orphaned rows and NO duplicates for this card
        mockMvc.perform(post("/api/admin/question-bank/aggregation/backfill?dryRun=false&limit=500&offset=0")
                        .with(csrf()).with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isOk());

        Integer activeBankRows = jdbc.queryForObject("""
                SELECT count(*) FROM question_bank_sources
                WHERE source_type = 'LISTENING_DICTATION_CARD' AND source_id = ?
                  AND source_status = 'ACTIVE' AND deleted_at IS NULL
                """, Integer.class, cardId);
        Integer orphanedBankRows = jdbc.queryForObject("""
                SELECT count(*) FROM question_bank_sources
                WHERE source_type = 'LISTENING_DICTATION_CARD' AND source_id = ?
                  AND source_status = 'ORPHANED' AND deleted_at IS NULL
                """, Integer.class, cardId);
        assertThat(activeBankRows).isEqualTo(3);
        assertThat(orphanedBankRows).isZero();

        // Dry-run legacy key reconcile endpoint works and returns 200
        mockMvc.perform(post("/api/admin/question-bank/aggregation/reconcile-listening-keys")
                        .with(csrf()).with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dryRun").value(true));
    }

    @Test
    void dryRunBackfillAndReconcileDoNotMutateDatabase() throws Exception {
        String beforeBankChecksum = jdbc.queryForObject("""
                SELECT count(*) || ':' || COALESCE(md5(string_agg(id || ':' || COALESCE(content_hash,'') || ':' || approval_status, ',' ORDER BY id)), '')
                FROM toeic_question_bank
                """, String.class);
        String beforeStimuliChecksum = jdbc.queryForObject("""
                SELECT count(*) || ':' || COALESCE(md5(string_agg(id || ':' || stimulus_hash, ',' ORDER BY id)), '')
                FROM question_bank_stimuli
                """, String.class);
        String beforeVocabLinkChecksum = jdbc.queryForObject("""
                SELECT count(*) || ':' || COALESCE(md5(string_agg(question_id || ':' || vocabulary_id::text || ':' || link_source, ',' ORDER BY question_id, vocabulary_id)), '')
                FROM question_bank_vocabulary
                """, String.class);

        mockMvc.perform(post("/api/admin/question-bank/aggregation/backfill?dryRun=true&limit=500&offset=0")
                        .with(csrf()).with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dryRun").value(true));

        mockMvc.perform(post("/api/admin/question-bank/vocabulary-links/reconcile?dryRun=true")
                        .with(csrf()).with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dryRun").value(true));

        String afterBankChecksum = jdbc.queryForObject("""
                SELECT count(*) || ':' || COALESCE(md5(string_agg(id || ':' || COALESCE(content_hash,'') || ':' || approval_status, ',' ORDER BY id)), '')
                FROM toeic_question_bank
                """, String.class);
        String afterStimuliChecksum = jdbc.queryForObject("""
                SELECT count(*) || ':' || COALESCE(md5(string_agg(id || ':' || stimulus_hash, ',' ORDER BY id)), '')
                FROM question_bank_stimuli
                """, String.class);
        String afterVocabLinkChecksum = jdbc.queryForObject("""
                SELECT count(*) || ':' || COALESCE(md5(string_agg(question_id || ':' || vocabulary_id::text || ':' || link_source, ',' ORDER BY question_id, vocabulary_id)), '')
                FROM question_bank_vocabulary
                """, String.class);

        assertThat(afterBankChecksum).isEqualTo(beforeBankChecksum);
        assertThat(afterStimuliChecksum).isEqualTo(beforeStimuliChecksum);
        assertThat(afterVocabLinkChecksum).isEqualTo(beforeVocabLinkChecksum);
    }

    @Test
    void readingCardGetPutRoundtripAndReorderPreservesRemainingIds() throws Exception {
        String createBody = """
                {
                  "title": "Reading Roundtrip Card",
                  "category": "part5",
                  "subCategory": "Ngữ pháp",
                  "status": "published",
                  "totalQuestions": 2,
                  "sampleQuestions": [
                    {
                      "questionNum": "101",
                      "question": "The manager ____ the report yesterday.",
                      "options": ["signed", "signing", "signs", "signature"],
                      "correctIndex": 0,
                      "explanation": "Past tense."
                    },
                    {
                      "questionNum": "102",
                      "question": "All employees must ____ the safety training.",
                      "options": ["attend", "attending", "attended", "attendance"],
                      "correctIndex": 0,
                      "explanation": "Base verb after must."
                    }
                  ]
                }
                """;

        MvcResult createReadingRes = mockMvc.perform(post("/api/admin/reading/cards").with(csrf())
                        .with(user(adminEmail).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(createBody))
                .andExpect(status().isCreated())
                .andReturn();
        String actualCardId = objectMapper.readTree(createReadingRes.getResponse().getContentAsString()).path("id").asText();

        MvcResult getRes = mockMvc.perform(get("/api/admin/reading/cards/" + actualCardId)
                        .with(user(adminEmail).roles("ADMIN")))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode cardJson = objectMapper.readTree(getRes.getResponse().getContentAsString());
        ArrayNode sqs = (ArrayNode) cardJson.path("sampleQuestions");
        assertThat(sqs).hasSize(2);
        String id1 = sqs.get(0).path("id").asText();
        String id2 = sqs.get(1).path("id").asText();
        assertThat(id1).isNotBlank();
        assertThat(id2).isNotBlank();

        // PUT exact body back: IDs must remain identical
        MvcResult putRes1 = mockMvc.perform(put("/api/admin/reading/cards/" + actualCardId).with(csrf())
                        .with(user(adminEmail).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(cardJson.toString()))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode afterPut1 = objectMapper.readTree(putRes1.getResponse().getContentAsString());
        assertThat(afterPut1.path("sampleQuestions").get(0).path("id").asText()).isEqualTo(id1);
        assertThat(afterPut1.path("sampleQuestions").get(1).path("id").asText()).isEqualTo(id2);

        // Delete q1, insert new q3 at top, keep q2 at index 1 -> q2 keeps id2!
        ObjectNode mutable = (ObjectNode) cardJson.deepCopy();
        ArrayNode nextList = objectMapper.createArrayNode();
        ObjectNode newQ = objectMapper.createObjectNode();
        newQ.put("questionNum", "101");
        newQ.put("question", "Please submit the form ____ Friday.");
        newQ.putArray("options").add("by").add("at").add("in").add("on");
        newQ.put("correctIndex", 0);
        newQ.put("explanation", "Deadline preposition.");
        nextList.add(newQ);
        nextList.add(sqs.get(1));
        mutable.set("sampleQuestions", nextList);

        MvcResult putRes2 = mockMvc.perform(put("/api/admin/reading/cards/" + actualCardId).with(csrf())
                        .with(user(adminEmail).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(mutable.toString()))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode afterPut2 = objectMapper.readTree(putRes2.getResponse().getContentAsString());
        assertThat(afterPut2.path("sampleQuestions")).hasSize(2);
        assertThat(afterPut2.path("sampleQuestions").get(0).path("id").asText()).isNotBlank().isNotEqualTo(id1);
        assertThat(afterPut2.path("sampleQuestions").get(1).path("id").asText()).isEqualTo(id2);
    }
}

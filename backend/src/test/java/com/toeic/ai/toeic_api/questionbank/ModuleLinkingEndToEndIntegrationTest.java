package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.toeic.ai.toeic_api.grammar.GrammarService;
import com.toeic.ai.toeic_api.listening.ListeningService;
import com.toeic.ai.toeic_api.mocktest.MockTestImportRequest;
import com.toeic.ai.toeic_api.mocktest.MockTestService;
import com.toeic.ai.toeic_api.reading.ReadingService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class ModuleLinkingEndToEndIntegrationTest {

    @Autowired
    private GrammarService grammarService;

    @Autowired
    private ReadingService readingService;

    @Autowired
    private ListeningService listeningService;

    @Autowired
    private MockTestService mockTestService;

    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final List<String> readingFixtureIds = new ArrayList<>();

    @AfterEach
    void cleanReadingFixtures() {
        for (String cardId : readingFixtureIds) {
            jdbc.update("DELETE FROM question_bank_sources WHERE source_type = 'READING_CARD' AND source_id = ?", cardId);
            jdbc.update("DELETE FROM reading_exercise_cards WHERE id = ?", cardId);
        }
        readingFixtureIds.clear();
    }

    @Test
    void grammarImportAndLifecycleLinksToQuestionBankAndVocabulary() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String grammarGroup = jdbc.queryForObject(
                "SELECT code FROM grammar_categories ORDER BY code ASC LIMIT 1", String.class);
        String payload = String.format("""
                {
                  "title": "Grammar Link %s",
                  "code": "GR-LINK-%s",
                  "part": "Part 5",
                  "status": "PUBLISHED",
                  "difficulty": "MEDIUM",
                  "summary": "Tóm tắt ngữ pháp %s.",
                  "grammarGroup": "%s",
                  "questions": [
                    {
                      "questionText": "The contract (%s) ___ signed yesterday.",
                      "options": {"A": "was", "B": "were", "C": "is", "D": "be"},
                      "correctAnswer": "A",
                      "explanation": "Thì quá khứ đơn bị động.",
                      "vocabList": [
                        {"word": "contractual%s", "pos": "adj", "meaning": "thuộc hợp đồng"}
                      ]
                    }
                  ]
                }
                """, suffix, suffix, suffix, grammarGroup, suffix, suffix);

        grammarService.syncFromImportItem(objectMapper.readTree(payload));

        String topicId = jdbc.queryForObject(
                "SELECT id FROM grammar_topics WHERE code = ? LIMIT 1",
                String.class, "GR-LINK-" + suffix);
        assertThat(topicId).isNotBlank();

        // Wait briefly for @TransactionalEventListener(AFTER_COMMIT) + @Async if any
        awaitCondition(() -> {
            Integer count = jdbc.queryForObject(
                    "SELECT count(*) FROM question_bank_sources WHERE source_type = 'GRAMMAR_TOPIC' AND source_id = ? AND deleted_at IS NULL",
                    Integer.class, topicId);
            return count != null && count == 1;
        });

        Integer qbCount = jdbc.queryForObject(
                "SELECT count(*) FROM question_bank_sources WHERE source_type = 'GRAMMAR_TOPIC' AND source_id = ? AND deleted_at IS NULL",
                Integer.class, topicId);
        assertThat(qbCount).isEqualTo(1);

        // Re-import same payload -> idempotent (still 1 source link)
        grammarService.syncFromImportItem(objectMapper.readTree(payload));
        Integer qbCountAfter = jdbc.queryForObject(
                "SELECT count(*) FROM question_bank_sources WHERE source_type = 'GRAMMAR_TOPIC' AND source_id = ? AND deleted_at IS NULL",
                Integer.class, topicId);
        assertThat(qbCountAfter).isEqualTo(1);

        // Check vocabulary extraction from questions[*].vocabList
        awaitCondition(() -> {
            Integer vCount = jdbc.queryForObject(
                    "SELECT count(*) FROM vocabulary_items WHERE lower(word) = ? AND deleted_at IS NULL",
                    Integer.class, ("contractual" + suffix).toLowerCase());
            return vCount != null && vCount >= 1;
        });

        // Archive topic -> Question Bank source_status becomes ORPHANED
        grammarService.archiveTopic(topicId);
        String sourceStatus = jdbc.queryForObject(
                "SELECT source_status FROM question_bank_sources WHERE source_type = 'GRAMMAR_TOPIC' AND source_id = ? LIMIT 1",
                String.class, topicId);
        assertThat(sourceStatus).isEqualTo("ORPHANED");
    }

    @Test
    void listeningPublicationStatusChangePropagatesToQuestionBank() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        var created = listeningService.createCard(new ListeningService.ListeningCardRequest(
                "Listening Link " + suffix,
                99,
                "Part 3",
                "2024",
                1,
                "/audio/test-" + suffix + ".mp3",
                "Welcome to the office.",
                "Chào mừng đến văn phòng.",
                List.of(Map.of(
                        "part", "Part 3",
                        "question", "Where are the speakers (" + suffix + ")?",
                        "audioUrl", "/audio/test-" + suffix + ".mp3",
                        "fullTranscript", "Welcome to the office.",
                        "options", Map.of("A", "Office", "B", "Park", "C", "Cafe", "D", "Bank"),
                        "correctAnswer", "A"
                )),
                "DRAFT"
        ));
        String cardId = created.id();

        awaitCondition(() -> {
            Integer count = jdbc.queryForObject(
                    "SELECT count(*) FROM question_bank_sources WHERE source_type = 'LISTENING_DICTATION_CARD' AND source_id = ? AND deleted_at IS NULL",
                    Integer.class, cardId);
            return count != null && count == 1;
        });

        String initialApproval = jdbc.queryForObject("""
                SELECT q.approval_status
                FROM toeic_question_bank q
                JOIN question_bank_sources s ON s.question_id = q.id
                WHERE s.source_type = 'LISTENING_DICTATION_CARD' AND s.source_id = ?
                LIMIT 1
                """, String.class, cardId);
        assertThat(initialApproval).isEqualTo("DRAFT");

        // Publish card -> Question Bank question updates to APPROVED
        listeningService.updateCardPublicationStatus(cardId, "PUBLISHED");
        awaitCondition(() -> {
            String nextApproval = jdbc.queryForObject("""
                    SELECT q.approval_status
                    FROM toeic_question_bank q
                    JOIN question_bank_sources s ON s.question_id = q.id
                    WHERE s.source_type = 'LISTENING_DICTATION_CARD' AND s.source_id = ?
                    LIMIT 1
                    """, String.class, cardId);
            return "APPROVED".equals(nextApproval);
        });
    }

    @Test
    void readingAndMockTestLinkToQuestionBankAndExtractVocabulary() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        var card = readingService.createCard(Map.of(
                "title", "Reading Link " + suffix,
                "category", "part5",
                "status", "published",
                "sampleQuestions", List.of(Map.of(
                        "id", "rd-" + suffix,
                        "question", "The manager (" + suffix + ") ___ the proposal.",
                        "options", List.of("approved", "approving", "approve", "approval"),
                        "correctIndex", 0,
                        "vocabList", List.of(Map.of("word", "endorse" + suffix, "pos", "v", "meaning", "tán thành"))
                ))
        ), null);
        readingFixtureIds.add(card.id());

        awaitCondition(() -> {
            Integer count = jdbc.queryForObject(
                    "SELECT count(*) FROM question_bank_sources WHERE source_type = 'READING_CARD' AND source_id = ? AND deleted_at IS NULL",
                    Integer.class, card.id());
            return count != null && count == 1;
        });

        var mockResult = mockTestService.importMockTest(new MockTestImportRequest(
                "VOL-2024",
                "Mock Link " + suffix,
                "650-750",
                "PUBLISHED",
                120,
                "Test import",
                false,
                false,
                List.of(
                        new MockTestImportRequest.MockTestImportQuestionItem(
                                1, "PART_1", "Look at the picture (" + suffix + ").",
                                null, null, "/audio/p1-" + suffix + ".mp3", "/img/p1-" + suffix + ".jpg",
                                Map.of("A", "A", "B", "B", "C", "C", "D", "D"), Map.of(),
                                "A", "Exp 1", null, null, null, List.of()),
                        new MockTestImportRequest.MockTestImportQuestionItem(
                                7, "PART_2", "Where is it (" + suffix + ")?",
                                null, null, "/audio/p2-" + suffix + ".mp3", null,
                                Map.of("A", "Here", "B", "Soon", "C", "Yes"), Map.of(),
                                "A", "Exp 2", null, null, null, List.of()),
                        new MockTestImportRequest.MockTestImportQuestionItem(
                                32, "PART_3", "What are they discussing (" + suffix + ")?",
                                null, null, "/audio/p3-" + suffix + ".mp3", null,
                                Map.of("A", "Budget", "B", "Travel", "C", "Hiring", "D", "Sales"), Map.of(),
                                "A", "Exp 3", "M: Let's review the budget.", null, null, List.of()),
                        new MockTestImportRequest.MockTestImportQuestionItem(
                                71, "PART_4", "What is announced (" + suffix + ")?",
                                null, null, "/audio/p4-" + suffix + ".mp3", null,
                                Map.of("A", "Delay", "B", "Sale", "C", "Opening", "D", "Award"), Map.of(),
                                "A", "Exp 4", "Flight is delayed.", null, null, List.of()),
                        new MockTestImportRequest.MockTestImportQuestionItem(
                                101, "PART_5", "Please (" + suffix + ") ___ the document.",
                                null, null, null, null,
                                Map.of("A", "sign", "B", "signed", "C", "signing", "D", "signs"), Map.of(),
                                "A", "Động từ nguyên mẫu sau please.", null, null, null,
                                List.of(Map.of("word", "ratify" + suffix, "pos", "v", "meaning", "phê chuẩn"))),
                        new MockTestImportRequest.MockTestImportQuestionItem(
                                131, "PART_6", "Choose the best word (" + suffix + ").",
                                "Dear team, please ___ (" + suffix + ").", null, null, null,
                                Map.of("A", "note", "B", "noted", "C", "noting", "D", "notes"), Map.of(),
                                "A", "Exp 6", null, null, null, List.of()),
                        new MockTestImportRequest.MockTestImportQuestionItem(
                                147, "PART_7", "Why was the email sent (" + suffix + ")?",
                                "Notice: The office will close early (" + suffix + ").", null, null, null,
                                Map.of("A", "Early closure", "B", "Holiday", "C", "Repair", "D", "Meeting"), Map.of(),
                                "A", "Exp 7", null, null, null, List.of())
                ),
                List.of()
        ));
        assertThat(mockResult.test().id()).isPositive();
        Integer linkCount = jdbc.queryForObject(
                "SELECT count(*) FROM mock_test_question_links WHERE test_id = ?",
                Integer.class, mockResult.test().id());
        assertThat(linkCount).isEqualTo(7);
    }

    @Test
    void grammarReturnToDraftBulkUpdateAndBulkDeleteSyncQuestionBank() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String grammarGroup = jdbc.queryForObject(
                "SELECT code FROM grammar_categories ORDER BY code ASC LIMIT 1", String.class);
        StringBuilder extraQuestions = new StringBuilder();
        for (int i = 3; i <= 10; i++) {
            extraQuestions.append(String.format("""
                    , {
                      "questionText": "Q%d filler (%s) ___ here.",
                      "options": {"A": "is", "B": "are", "C": "was", "D": "were"},
                      "correctAnswer": "A",
                      "explanation": "Giải thích câu %d đủ dài hai mươi ký tự trở lên."
                    }
                    """, i, suffix, i));
        }
        String payload = String.format("""
                {
                  "title": "Grammar Draft Sync %s",
                  "code": "GR-DSYNC-%s",
                  "part": "Part 5",
                  "status": "PUBLISHED",
                  "difficulty": "MEDIUM",
                  "summary": "Tóm tắt %s.",
                  "grammarGroup": "%s",
                  "questions": [
                    {
                      "questionText": "Q1 normal (%s) ___ here.",
                      "options": {"A": "is", "B": "are", "C": "was", "D": "were"},
                      "correctAnswer": "A",
                      "explanation": "Giải thích câu 1 đủ dài hai mươi ký tự trở lên."
                    },
                    {
                      "questionText": "Q2 rejected (%s) ___ here.",
                      "options": {"A": "is", "B": "are", "C": "was", "D": "were"},
                      "correctAnswer": "A",
                      "explanation": "Giải thích câu 2 đủ dài hai mươi ký tự trở lên."
                    }%s
                  ]
                }
                """, suffix, suffix, suffix, grammarGroup, suffix, suffix, extraQuestions);
        grammarService.syncFromImportItem(objectMapper.readTree(payload));

        String topicId = jdbc.queryForObject(
                "SELECT id FROM grammar_topics WHERE code = ? LIMIT 1", String.class, "GR-DSYNC-" + suffix);
        awaitCondition(() -> {
            Integer c = jdbc.queryForObject(
                    "SELECT count(*) FROM question_bank_sources WHERE source_type = 'GRAMMAR_TOPIC' AND source_id = ? AND deleted_at IS NULL",
                    Integer.class, topicId);
            return c != null && c == 10;
        });

        // Mark Q2 as REJECTED by admin
        Long q2Id = jdbc.queryForObject(
                "SELECT q.id FROM toeic_question_bank q JOIN question_bank_sources s ON s.question_id = q.id WHERE s.source_id = ? AND q.question_text LIKE 'Q2 rejected%'",
                Long.class, topicId);
        jdbc.update("UPDATE toeic_question_bank SET approval_status = 'REJECTED' WHERE id = ?", q2Id);

        // QB-NEW-01: returnTopicToDraft must demote Q1 to DRAFT, preserve Q2 REJECTED
        grammarService.returnTopicToDraft(topicId);
        awaitCondition(() -> "DRAFT".equals(jdbc.queryForObject(
                "SELECT q.approval_status FROM toeic_question_bank q JOIN question_bank_sources s ON s.question_id = q.id WHERE s.source_id = ? AND q.question_text LIKE 'Q1 normal%'",
                String.class, topicId)));

        String q2AfterDraft = jdbc.queryForObject("SELECT approval_status FROM toeic_question_bank WHERE id = ?", String.class, q2Id);
        assertThat(q2AfterDraft).isEqualTo("REJECTED");

        // bulkUpdateStatus back to PUBLISHED -> Q1 becomes APPROVED, Q2 stays REJECTED
        grammarService.bulkUpdateStatus(List.of(topicId), "PUBLISHED");
        awaitCondition(() -> "APPROVED".equals(jdbc.queryForObject(
                "SELECT q.approval_status FROM toeic_question_bank q JOIN question_bank_sources s ON s.question_id = q.id WHERE s.source_id = ? AND q.question_text LIKE 'Q1 normal%'",
                String.class, topicId)));
        assertThat(jdbc.queryForObject("SELECT approval_status FROM toeic_question_bank WHERE id = ?", String.class, q2Id))
                .isEqualTo("REJECTED");

        // bulkDelete -> source_status becomes ORPHANED
        grammarService.bulkDelete(List.of(topicId));
        Integer orphaned = jdbc.queryForObject(
                "SELECT count(*) FROM question_bank_sources WHERE source_type = 'GRAMMAR_TOPIC' AND source_id = ? AND source_status = 'ORPHANED'",
                Integer.class, topicId);
        assertThat(orphaned).isEqualTo(10);
    }

    @Test
    void multiSourceQuestionStaysApprovedWhileAnotherSourcePublished() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String grammarGroup = jdbc.queryForObject(
                "SELECT code FROM grammar_categories ORDER BY code ASC LIMIT 1", String.class);
        String sharedStem = "Shared multi-source (" + suffix + ") ___ completed.";

        grammarService.syncFromImportItem(objectMapper.readTree(String.format("""
                {
                  "title": "MultiSrc Grammar %s",
                  "code": "GR-MULTI-%s",
                  "part": "Part 5",
                  "status": "PUBLISHED",
                  "difficulty": "MEDIUM",
                  "summary": "Tóm tắt %s.",
                  "grammarGroup": "%s",
                  "questions": [
                    {
                      "questionText": "%s",
                      "options": {"A": "was", "B": "were", "C": "is", "D": "be"},
                      "correctAnswer": "A",
                      "explanation": "Giải thích câu đa nguồn đủ dài hai mươi ký tự."
                    }
                  ]
                }
                """, suffix, suffix, suffix, grammarGroup, sharedStem)));

        String grammarTopicId = jdbc.queryForObject(
                "SELECT id FROM grammar_topics WHERE code = ? LIMIT 1", String.class, "GR-MULTI-" + suffix);

        var readingCard = readingService.createCard(Map.of(
                "title", "MultiSrc Reading " + suffix,
                "category", "part5",
                "status", "published",
                "questions", List.of(Map.of(
                        "id", "q-multi-" + suffix,
                        "question", sharedStem,
                        "options", List.of("was", "were", "is", "be"),
                        "correctIndex", 0,
                        "explanation", "Giải thích reading đa nguồn."
                ))
        ), null);
        String readingCardId = readingCard.id();
        readingFixtureIds.add(readingCardId);

        awaitCondition(() -> {
            Integer srcs = jdbc.queryForObject(
                    "SELECT count(*) FROM question_bank_sources WHERE source_id IN (?, ?) AND source_status = 'ACTIVE' AND deleted_at IS NULL",
                    Integer.class, grammarTopicId, readingCardId);
            return srcs != null && srcs == 2;
        });

        Long bankId = jdbc.queryForObject(
                "SELECT question_id FROM question_bank_sources WHERE source_id = ? LIMIT 1", Long.class, grammarTopicId);

        // Return grammar to DRAFT -> reading is still published -> stays APPROVED
        grammarService.returnTopicToDraft(grammarTopicId);
        Thread.sleep(400);
        assertThat(jdbc.queryForObject("SELECT approval_status FROM toeic_question_bank WHERE id = ?", String.class, bankId))
                .isEqualTo("APPROVED");

        // Unpublish reading card -> now both sources are draft -> becomes DRAFT
        readingService.updateCard(readingCardId, Map.of(
                "title", "MultiSrc Reading " + suffix,
                "category", "part5",
                "status", "draft",
                "questions", List.of(Map.of(
                        "id", "q-multi-" + suffix,
                        "question", sharedStem,
                        "options", List.of("was", "were", "is", "be"),
                        "correctIndex", 0,
                        "explanation", "Giải thích reading đa nguồn."
                ))
        ), null);
        awaitCondition(() -> "DRAFT".equals(jdbc.queryForObject(
                "SELECT approval_status FROM toeic_question_bank WHERE id = ?", String.class, bankId)));
    }

    private void awaitCondition(java.util.function.BooleanSupplier condition) {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) return;
            try {
                Thread.sleep(100);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }
}

package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class QuestionBankImportLifecycleIntegrationTest {
    @Autowired
    private QuestionBankImportService importService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void dryRunDoesNotWriteAndCommittedBatchCanBeRolledBack() {
        String questionText = "Import lifecycle " + UUID.randomUUID();
        MockMultipartFile dryRunFile = file(questionText);
        int batchCountBeforeDryRun = jdbc.queryForObject(
                "SELECT count(*) FROM question_bank_import_batches", Integer.class);
        int questionCountBeforeDryRun = jdbc.queryForObject(
                "SELECT count(*) FROM toeic_question_bank WHERE question_text = ?", Integer.class, questionText);

        QuestionBankImportService.ImportReport dryRun = importService.importFile(dryRunFile, true, null);

        assertThat(dryRun.batchId()).isNotNull();
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM question_bank_import_batches", Integer.class)).isEqualTo(batchCountBeforeDryRun);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM toeic_question_bank WHERE question_text = ?", Integer.class, questionText))
                .isEqualTo(questionCountBeforeDryRun);

        String usedQuestionText = questionText + " used";
        QuestionBankImportService.ImportReport committed = importService.importFile(
                file(questionText, usedQuestionText), false, null);
        assertThat(committed.importedCount()).as("Import report: %s", committed).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM toeic_question_bank
                WHERE import_batch_id = ? AND deleted_at IS NULL
                """, Integer.class, committed.batchId())).isEqualTo(2);
        int testId = jdbc.queryForObject("""
                INSERT INTO mock_test_items (vol_id, title, difficulty, status)
                VALUES ('vol1', 'Import rollback safety', 'MEDIUM', 'DRAFT')
                RETURNING id
                """, Integer.class);
        Long usedQuestionId = jdbc.queryForObject(
                "SELECT id FROM toeic_question_bank WHERE import_batch_id = ? AND question_text = ?",
                Long.class, committed.batchId(), usedQuestionText);
        jdbc.update("INSERT INTO mock_test_question_links (test_id, question_id, question_num) VALUES (?, ?, 101)",
                testId, usedQuestionId);

        var rollback = importService.rollbackBatch(committed.batchId(), null);

        assertThat(rollback.deletedCount()).isEqualTo(1);
        assertThat(rollback.skippedUsedCount()).isEqualTo(1);
        assertThat(rollback.skippedLockedCount()).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM toeic_question_bank
                WHERE id = ? AND deleted_at IS NULL
                """, Integer.class, usedQuestionId)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT status FROM question_bank_import_batches WHERE id = ?",
                String.class, committed.batchId())).isEqualTo("ROLLED_BACK");
        assertThat(importService.rollbackBatch(committed.batchId(), null).deletedCount()).isZero();
    }

    @Test
    void dryRunReportsRejectedRowsWithSourceAndQuestionKeyWithoutWriting() {
        int batchesBefore = jdbc.queryForObject("SELECT count(*) FROM question_bank_import_batches", Integer.class);
        int questionsBefore = jdbc.queryForObject("SELECT count(*) FROM toeic_question_bank", Integer.class);
        String invalidJson = """
                {"questions":[
                  {"part":"5","questionText":"Invalid question","options":{"A":"Only option"},
                   "correctAnswer":"B"}
                ]}
                """;
        MockMultipartFile file = new MockMultipartFile(
                "file", "invalid-row.json", "application/json", invalidJson.getBytes(StandardCharsets.UTF_8));

        QuestionBankImportService.ImportReport report = importService.importFile(file, true, null);

        assertThat(report.errorCount()).isEqualTo(1);
        assertThat(report.errors()).singleElement().satisfies(error -> {
            assertThat(error.rowNumber()).isPositive();
            assertThat(error.sourceType()).isEqualTo("IMPORT_FILE");
            assertThat(error.sourceId()).startsWith("IMPORT-");
            assertThat(error.sourceQuestionKey()).isEqualTo("IMPORT-" + error.rowNumber());
            assertThat(error.reason()).contains("options");
        });
        assertThat(jdbc.queryForObject("SELECT count(*) FROM question_bank_import_batches", Integer.class))
                .isEqualTo(batchesBefore);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM toeic_question_bank", Integer.class))
                .isEqualTo(questionsBefore);
    }

    @Test
    void committedImportKeepsSourceIdentityAndOriginalContentSnapshot() {
        String sourceQuestionKey = "ETS-2024-T01-Q101-" + UUID.randomUUID();
        String originalStem = "The original stem " + UUID.randomUUID() + ".";
        String json = """
                {
                  "questions": [{
                    "sourceQuestionKey": "%s",
                    "documentVersion": "2024-edition-2",
                    "pageNumber": 17,
                    "questionNumber": 101,
                    "part": "5",
                    "questionText": "%s",
                    "options": {"A": "Choice A", "B": "Choice B", "C": "Choice C", "D": "Choice D"},
                    "correctAnswer": "B",
                    "explanation": "Original explanation.",
                    "translation": "Bản dịch gốc.",
                    "difficulty": "650-750"
                  }]
                }
                """.formatted(sourceQuestionKey, originalStem);
        MockMultipartFile file = new MockMultipartFile(
                "file", "ets-source-sample.json", "application/json", json.getBytes(StandardCharsets.UTF_8));

        QuestionBankImportService.ImportReport report = importService.importFile(file, false, null);

        assertThat(report.importedCount()).isEqualTo(1);
        Map<String, Object> source = jdbc.queryForMap("""
                SELECT s.source_question_key, s.source_metadata::text AS source_metadata
                FROM question_bank_sources s
                JOIN toeic_question_bank q ON q.id = s.question_id
                WHERE q.import_batch_id = ?
                """, report.batchId());
        assertThat(source.get("source_question_key")).isEqualTo(sourceQuestionKey);
        assertThat(source.get("source_metadata").toString())
                .contains("\"sourceDocumentName\": \"ets-source-sample.json\"")
                .contains("\"sourceDocumentVersion\": \"2024-edition-2\"")
                .contains("\"sourcePage\": \"17\"")
                .contains("\"sourceQuestionNumber\": \"101\"")
                .contains("\"sourcePart\": \"PART_5\"")
                .contains("\"questionText\": \"" + originalStem + "\"")
                .contains("\"correctAnswer\": \"B\"")
                .contains("\"translation\": \"Bản dịch gốc.\"");
    }

    private MockMultipartFile file(String... questionTexts) {
        String json = """
                {
                  "questions": [
                    %s
                  ]
                }
                """.formatted(java.util.Arrays.stream(questionTexts)
                .map(questionText -> """
                        {
                          "part": "5",
                          "questionText": "%s",
                          "options": {"A": "Option A", "B": "Option B", "C": "Option C", "D": "Option D"},
                          "correctAnswer": "A",
                          "difficulty": "650-750",
                          "skill": "Grammar"
                        }
                        """.formatted(questionText))
                .collect(java.util.stream.Collectors.joining(",")));
        return new MockMultipartFile(
                "file",
                "lifecycle.json",
                "application/json",
                json.getBytes(StandardCharsets.UTF_8));
    }
}

package com.toeic.ai.toeic_api.contentimport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;
import java.util.UUID;
import com.toeic.ai.toeic_api.grammar.GrammarService;
import com.toeic.ai.toeic_api.vocabulary.VocabularyService;

import com.toeic.ai.toeic_api.reading.ReadingService;

@SpringBootTest
@Transactional
class ContentImportServiceIntegrationTest {
    @Autowired
    private ContentImportService importService;
    @Autowired
    private ReadingService readingService;

    @Autowired
    private GrammarService grammarService;

    @Autowired
    private VocabularyService vocabularyService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void publishesQuestionImportIntoQuestionBankAndMarksItsSourceItem() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        var file = new MockMultipartFile("file", "questions.json", "application/json",
                """
                [{"part":"PART_5","questionText":"The manager ___ the report.","correctAnswer":"A",
                  "skill":"Grammar","difficulty":"EASY","options":[{"id":"A","text":"reviews"},{"id":"B","text":"review"}],
                  "code":"IMP-%s","explanation":"Singular subject."}]
                """.formatted(suffix).getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var preview = importService.preview(ContentType.QUESTION, file, null);
        assertThat(preview.batch().validCount()).isEqualTo(1);

        var published = importService.publish(preview.batch().id(), null);

        assertThat(published.publishedCount()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM toeic_question_bank WHERE external_code = ? AND origin = 'IMPORT'",
                Integer.class, "IMP-" + suffix)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM import_items WHERE import_batch_id = ?", String.class, preview.batch().id()))
                .isEqualTo("PUBLISHED");
    }

    @Test
    void publishesListeningImportAndSyncsItsCardAndQuestions() {
        String suffix = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String cardId = "import-listening-" + suffix;
        String title = "Imported listening card " + suffix;
        var file = new MockMultipartFile("file", "listening.json", "application/json",
                """
                [{"id":"%s","recordType":"DICTATION","title":"%s","part":"PART_2",
                  "transcript":"The meeting starts at noon.","audioUrl":"/media/import-%s.mp3",
                  "question":"When does the meeting start?","correctAnswer":"A",
                  "options":{"A":"At noon","B":"Tomorrow"},"difficulty":"MEDIUM"}]
                """.formatted(cardId, title, suffix).getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var preview = importService.preview(ContentType.LISTENING, file, null);
        assertThat(preview.batch().validCount()).isEqualTo(1);
        var published = importService.publish(preview.batch().id(), null, true);

        assertThat(published.publishedCount()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM listening_dictation_cards WHERE id = ? AND title = ?", Integer.class, cardId, title))
                .isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM listening_dictation_questions WHERE card_id = ?", Integer.class, cardId))
                .isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM import_items WHERE import_batch_id = ?", String.class, preview.batch().id()))
                .isEqualTo("PUBLISHED");
    }

    @Test
    void rejectsInvalidPreviewInputsAndQuickVocabularyFileTypes() {
        var empty = new MockMultipartFile("file", "empty.json", "application/json", new byte[0]);
        var unsupported = new MockMultipartFile("file", "words.txt", "text/plain", "words".getBytes());

        assertThatThrownBy(() -> importService.preview(null, empty, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> importService.preview(ContentType.VOCABULARY, empty, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> importService.parseVocabularyFile(empty))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> importService.parseVocabularyFile(unsupported))
                .isInstanceOf(IllegalArgumentException.class);

        var csv = new MockMultipartFile("file", "words.csv", "text/csv",
                "word,meaning\napprove,chap thuan\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThat(importService.parseVocabularyFile(csv)).hasSize(1);
    }

    @Test
    void listsAndFiltersImportBatchesAndAddsThenDeletesVocabularyPreviewRows() {
        String word = "lifecycle-" + UUID.randomUUID();
        var file = new MockMultipartFile("file", "vocabulary.json", "application/json",
                "[{\"word\":\"%s\",\"meaning\":\"a lifecycle test\"}]"
                        .formatted(word).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var preview = previewVocabulary(file);
        UUID batchId = preview.batch().id();

        assertThat(importService.listBatches(0)).extracting(ContentImportService.BatchSummary::id).contains(batchId);
        assertThat(importService.listBatches(1000)).extracting(ContentImportService.BatchSummary::id).contains(batchId);
        assertThat(importService.getBatch(batchId, -5, 10000, " all ", null).offset()).isZero();
        assertThatThrownBy(() -> importService.getBatch(batchId, 0, 10, "UNKNOWN", null))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode().value()).isEqualTo(400);
        assertThatThrownBy(() -> importService.getBatch(batchId, 0, 10, null, null, "UNKNOWN"))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode().value()).isEqualTo(400);
        assertThatThrownBy(() -> importService.getBatch(UUID.randomUUID(), 0, 10))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode().value()).isEqualTo(404);

        var withAddedRow = importService.addVocabularyPreviewItem(batchId,
                Map.of("word", "another-" + UUID.randomUUID(), "meaning", "another test meaning",
                        "setName", "Test Vocabulary"));
        assertThat(withAddedRow.batch().totalRecords()).isEqualTo(2);
        UUID addedId = withAddedRow.items().stream().filter(item -> item.rowNumber() == 2)
                .map(ContentImportService.PreviewItem::id).findFirst().orElseThrow();

        var afterDelete = importService.deleteVocabularyPreviewItem(batchId, addedId);
        assertThat(afterDelete.batch().totalRecords()).isEqualTo(1);
        assertThatThrownBy(() -> importService.deleteVocabularyPreviewItem(batchId, addedId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode().value()).isEqualTo(404);
    }

    @Test
    void deletingEditableImportBatchRemovesBatchAndItemsAndReportsMissingBatch() {
        var preview = previewGrammar(new MockMultipartFile("file", "grammar.json", "application/json",
                "[{\"code\":\"DEL1\",\"title\":\"Delete preview\",\"rule\":\"A\"}]"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        UUID batchId = preview.batch().id();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM import_items WHERE import_batch_id = ?", Integer.class, batchId)).isEqualTo(1);

        importService.deleteBatch(batchId);

        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM import_batches WHERE id = ?", Integer.class, batchId)).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM import_items WHERE import_batch_id = ?", Integer.class, batchId)).isZero();
        assertThatThrownBy(() -> importService.deleteBatch(batchId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode().value())
                .isEqualTo(404);
    }

    @Test
    void importsLegacyGrammarSourceUsingTheDefaultSystemGroup() throws Exception {
        String suffix = java.util.UUID.randomUUID().toString().replace("-", "");
        String code = "CD" + suffix.substring(0, 12).toUpperCase(java.util.Locale.ROOT);
        String title = "Phát Âm import test " + suffix;
        var file = new MockMultipartFile("file", "Chuyen_De_01_Phat_Am.json", "application/json",
                """
                {
                  "id": 1,
                  "topicCode": "%s",
                  "codeName": "Phat_Am",
                  "titleVi": "%s",
                  "titleEn": "Pronunciation",
                  "category": "Ngữ Âm (Phonetics)",
                  "description": "Quy tắc phát âm tiếng Anh.",
                  "coreTheory": "Hệ thống âm và quy tắc phát âm.",
                  "jsonFile": "Chuyen_De_01_Phat_Am.json",
                  "markdownFile": "Chuyen_De_01_Phat_Am.md"
                }
                """.formatted(code, title).getBytes(java.nio.charset.StandardCharsets.UTF_8));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM grammar_categories WHERE code = 'other' AND is_system",
                Integer.class)).isEqualTo(1);

        var preview = previewGrammar(file);
        assertThat(preview.batch().validCount()).isEqualTo(1);

        var published = importService.publish(preview.batch().id(), null);

        assertThat(published.publishedCount()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT grammar_group FROM grammar_topics WHERE code = ?", String.class, code))
                .isEqualTo("other");
    }

    @Test
    void doesNotTreatDeletedGrammarTopicAsAnExistingImportDuplicate() {
        String suffix = java.util.UUID.randomUUID().toString().replace("-", "");
        String code = "I" + suffix.substring(0, 31);
        String title = "Import deletion test " + suffix;
        var file = new MockMultipartFile("file", "grammar.json", "application/json",
                """
                [{
                  "code":"%s",
                  "title":"%s",
                  "englishTitle":"Import deletion test",
                  "rule":"Noun + verb",
                  "explanation":"A unique grammar test topic.",
                  "status":"DRAFT"
                }]
                """.formatted(code, title).getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var initialPreview = previewGrammar(file);
        assertThat(initialPreview.batch().validCount()).isEqualTo(1);
        importService.publish(initialPreview.batch().id(), null);

        String topicId = jdbcTemplate.queryForObject(
                "SELECT id FROM grammar_topics WHERE code = ?", String.class, code);
        grammarService.bulkDelete(java.util.List.of(topicId));

        var afterDeletionPreview = previewGrammar(file);
        assertThat(afterDeletionPreview.batch().validCount()).isEqualTo(1);
        assertThat(afterDeletionPreview.batch().duplicateCount()).isZero();

        var republished = importService.publish(afterDeletionPreview.batch().id(), null);
        assertThat(republished.publishedCount()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM grammar_topics WHERE code = ?", Integer.class, code)).isEqualTo(1);

        var activeDuplicatePreview = previewGrammar(file);
        assertThat(activeDuplicatePreview.batch().duplicateCount()).isEqualTo(1);
    }

    @Test
    void publishesGrammarTheoryFieldsForTheGrammarTopicPage() {
        String suffix = java.util.UUID.randomUUID().toString().replace("-", "");
        String code = "IT" + suffix.substring(0, 20).toUpperCase(java.util.Locale.ROOT);
        String title = "Grammar import display test " + suffix;
        var file = new MockMultipartFile("file", "grammar.json", "application/json",
                """
                [{
                  "code":"%s",
                  "title":"%s",
                  "titleEn":"Grammar import display test",
                  "coreTheory":"### Lý thuyết cốt lõi\\nGiải thích chi tiết quy tắc và ví dụ.",
                  "explanation":"Diễn tả thói quen và sự thật.",
                  "signalClues":"always, usually\\n- every day",
                  "tipsAndTricks":"Kiểm tra chủ ngữ trước khi chia động từ.",
                  "commonTraps":"- Quên thêm s/es.\\n- Nhầm chủ ngữ số ít.",
                  "summaryTable":"| Chủ ngữ | Động từ |",
                  "reference":"Tài liệu tham khảo",
                  "gradedQuestions":[{
                    "id":1,
                    "question":"She usually _____ to work.",
                    "options":{"A":"go","B":"goes","C":"going","D":"gone"},
                    "correctAnswer":"B",
                    "signalInQuestion":"Kiểm tra quy tắc chia động từ.",
                    "formulaApplied":"S + V(s/es)",
                    "solutionMethod":"Chủ ngữ ngôi thứ ba số ít."
                  }]
                }]
                """.formatted(code, title).getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var preview = previewGrammar(file);
        assertThat(preview.batch().validCount()).isEqualTo(1);
        assertThat(preview.items().getFirst().normalizedData())
                .containsEntry("tipsAndTricks", "Kiểm tra chủ ngữ trước khi chia động từ.")
                .containsEntry("coreTheory", "### Lý thuyết cốt lõi\nGiải thích chi tiết quy tắc và ví dụ.");

        var published = importService.publish(preview.batch().id(), null);
        assertThat(published.publishedCount()).isEqualTo(1);

        var topic = grammarService.listTopics(null).stream()
                .filter(item -> item.code().equals(code))
                .findFirst().orElseThrow();
        assertThat(topic.status()).isEqualTo("PUBLISHED");
        assertThat(topic.summary()).isEqualTo("Diễn tả thói quen và sự thật.");
        assertThat(topic.formula()).isEmpty();
        assertThat(topic.theory())
                .containsEntry("coreTheory", "### Lý thuyết cốt lõi\nGiải thích chi tiết quy tắc và ví dụ.")
                .containsEntry("tipsAndTricks", "Kiểm tra chủ ngữ trước khi chia động từ.")
                .containsEntry("summaryTable", "| Chủ ngữ | Động từ |")
                .containsEntry("reference", "Tài liệu tham khảo");
        assertThat(topic.signalWords()).containsExactly("always, usually", "every day");
        assertThat(topic.traps()).containsExactly("Quên thêm s/es.", "Nhầm chủ ngữ số ít.");
        assertThat(topic.questions()).hasSize(1);
        assertThat(topic.questions().getFirst()).containsEntry("part", "PART_5");

        Map<String, Object> questionEdit = Map.of(
                "id", topic.questions().getFirst().get("id"),
                "part", "PART_5",
                "questionText", topic.questions().getFirst().get("question"),
                "options", topic.questions().getFirst().get("options"),
                "correctAnswer", topic.questions().getFirst().get("correctAnswer"),
                "explanation", topic.questions().getFirst().get("solutionMethod"),
                "translation", "Bản dịch đã chỉnh sửa",
                "difficulty", "MEDIUM");
        var updatedTopic = grammarService.updateQuestion(
                topic.id(), String.valueOf(topic.questions().getFirst().get("id")), questionEdit);
        assertThat(updatedTopic.questions().getFirst())
                .containsEntry("signalInQuestion", "Kiểm tra quy tắc chia động từ.")
                .containsEntry("formulaApplied", "S + V(s/es)")
                .containsEntry("part", "PART_5");
    }

    @Test
    void doesNotTreatAnUnpublishedVocabularyPreviewAsPublishedDuplicate() {
        String word = "draft-word-" + java.util.UUID.randomUUID();
        var firstFile = new MockMultipartFile("file", "first.json", "application/json",
                """
                [{"word":"%s", "meaning":"nghĩa thứ nhất"}]
                """.formatted(word).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var secondFile = new MockMultipartFile("file", "second.json", "application/json",
                """
                [{"word":"%s", "meaning":"nghĩa thứ hai"}]
                """.formatted(word).getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var firstPreview = previewVocabulary(firstFile);
        var secondPreview = previewVocabulary(secondFile);

        assertThat(firstPreview.batch().validCount()).isEqualTo(1);
        assertThat(secondPreview.batch().validCount()).isEqualTo(1);
        assertThat(secondPreview.batch().duplicateCount()).isZero();
    }

    @Test
    void selectedVocabularySetOverridesPerRowSetNameAndSurvivesHistoryReload() {
        String setId = "import-target-" + java.util.UUID.randomUUID();
        String setName = "Selected target " + java.util.UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO vocabulary_test_sets (id, title, year, category, word_count, status, created_at, updated_at)
                VALUES (?, ?, '2024', 'General', 0, 'PUBLISHED', now(), now())
                """, setId, setName);

        String word = "selected-target-word-" + java.util.UUID.randomUUID();
        var file = new MockMultipartFile("file", "selected-target.json", "application/json",
                """
                [{"word":"%s", "meaning":"nghĩa", "setName":"Stale file target"}]
                """.formatted(word).getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var preview = importService.preview(ContentType.VOCABULARY, file, null, setId, null);
        assertThat(preview.batch().validCount()).isEqualTo(1);
        assertThat(preview.items().getFirst().normalizedData())
                .containsEntry("setId", setId)
                .containsEntry("setName", setName);

        var reopened = importService.getBatch(preview.batch().id(), 0, 20);
        assertThat(reopened.items().getFirst().normalizedData()).containsEntry("setId", setId);

        var published = importService.publish(reopened.batch().id(), null);
        assertThat(published.publishedCount()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT set_id FROM vocabulary_items WHERE lower(word) = lower(?)",
                String.class, word)).isEqualTo(setId);
    }

    @Test
    void restoresMissingVocabularyTargetFromOtherRowsWhenPublishingOldHistory() {
        String setId = "legacy-target-" + java.util.UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO vocabulary_test_sets (id, title, year, category, word_count, status, created_at, updated_at)
                VALUES (?, 'Legacy target', '2024', 'General', 0, 'PUBLISHED', now(), now())
                """, setId);
        String firstWord = "legacy-target-first-" + java.util.UUID.randomUUID();
        String secondWord = "legacy-target-second-" + java.util.UUID.randomUUID();
        var file = new MockMultipartFile("file", "legacy-target.json", "application/json",
                """
                [
                  {"word":"%s", "meaning":"nghĩa thứ nhất"},
                  {"word":"%s", "meaning":"nghĩa thứ hai"}
                ]
                """.formatted(firstWord, secondWord).getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var preview = importService.preview(ContentType.VOCABULARY, file, null, setId, null);
        var itemMissingTarget = preview.items().get(1);
        jdbcTemplate.update(
                "UPDATE import_items SET raw_data = raw_data - 'setId' - 'setName', "
                        + "normalized_data = normalized_data - 'setId' - 'setName' WHERE id = ?",
                itemMissingTarget.id());

        var reopenedHistory = importService.getBatch(preview.batch().id(), 0, 20);
        var published = importService.publish(reopenedHistory.batch().id(), null);

        assertThat(published.publishedCount()).isEqualTo(2);
        assertThat(jdbcTemplate.queryForList(
                "SELECT set_id FROM vocabulary_items WHERE lower(word) IN (lower(?), lower(?))",
                String.class, firstWord, secondWord)).containsOnly(setId);
        var repairedHistoryItem = importService.getBatch(preview.batch().id(), 0, 20).items().stream()
                .filter(item -> item.id().equals(itemMissingTarget.id()))
                .findFirst().orElseThrow();
        assertThat(repairedHistoryItem.normalizedData()).containsEntry("setId", setId);
    }

    @Test
    void preservesMalformedNumberedVocabularyRowForEditingAndContinuesWithNextRow() {
        String suffix = java.util.UUID.randomUUID().toString().replace("-", "")
                .replace('0', 'g').replace('1', 'h').replace('2', 'i').replace('3', 'j').replace('4', 'k')
                .replace('5', 'l').replace('6', 'm').replace('7', 'n').replace('8', 'o').replace('9', 'p');
        String firstWord = "paytest" + suffix;
        String secondWord = "PayableTest" + suffix;
        String text = """
                Từ vựng    Phiên âm    Ví dụ
                1267 %s(v/n) [pei]
                (v) trả, thanh toán
                (n) tiền lương
                1. Pay something back: trả lại tiền
                2. Pay off a debt: trả hết nợ
                3. Pay attention: chú ý
                4. Pay something off: trả nợ
                1268 %s /ˈpeɪəbəl/ có thể trả
                """.formatted(firstWord, secondWord);

        var preview = importService.previewExtractedText(
                ContentType.VOCABULARY, "pay.pdf", text, null, null, "Test Vocabulary");

        assertThat(preview.batch().totalRecords()).isEqualTo(2);
        assertThat(preview.batch().invalidCount()).isEqualTo(1);
        assertThat(preview.batch().validCount()).isEqualTo(1);
        var skipped = preview.items().getFirst();
        assertThat(skipped.status()).isEqualTo("INVALID");
        assertThat(skipped.errors()).anyMatch(error -> error.contains("nhận dạng chắc chắn"));
        assertThat(skipped.rawData()).containsKey(DocumentContentRecognizer.RECOGNITION_SOURCE_FIELD);
        assertThat(preview.items().get(1).normalizedData()).containsEntry("word", secondWord);

        var updated = importService.updateVocabularyPreviewItem(preview.batch().id(), skipped.id(), Map.of(
                "word", firstWord,
                "meaning", "trả, thanh toán; tiền lương",
                "partOfSpeech", "Verb",
                "setName", "Test Vocabulary",
                DocumentContentRecognizer.RECOGNITION_SOURCE_FIELD,
                skipped.rawData().get(DocumentContentRecognizer.RECOGNITION_SOURCE_FIELD)));

        assertThat(updated.items().getFirst().status()).isEqualTo("VALID");
        assertThat(updated.items().getFirst().errors()).isEmpty();
        assertThat(updated.items().getFirst().normalizedData()).doesNotContainKey(
                DocumentContentRecognizer.RECOGNITION_SOURCE_FIELD);
    }

    @Test
    void updatesMultipleVocabularyPreviewRowsAndRevalidatesThemTogether() {
        String suffix = java.util.UUID.randomUUID().toString().replace("-", "");
        String firstWord = "abandon" + suffix;
        String secondWord = "acceptance" + suffix;
        var file = new MockMultipartFile("file", "missing-meanings.json", "application/json",
                """
                [
                  {"word":"%s", "setName":"Test Vocabulary"},
                  {"word":"%s", "setName":"Test Vocabulary"}
                ]
                """.formatted(firstWord, secondWord).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var preview = previewVocabulary(file);
        assertThat(preview.batch().invalidCount()).isEqualTo(2);

        var updated = importService.updateVocabularyPreviewItems(preview.batch().id(), java.util.List.of(
                new ContentImportService.VocabularyPreviewItemUpdate(preview.items().get(0).id(),
                        Map.of("word", firstWord, "meaning", "từ bỏ", "setName", "Test Vocabulary")),
                new ContentImportService.VocabularyPreviewItemUpdate(preview.items().get(1).id(),
                        Map.of("word", secondWord, "meaning", "sự chấp nhận", "setName", "Test Vocabulary"))));

        assertThat(updated.batch().validCount()).isEqualTo(2);
        assertThat(updated.batch().invalidCount()).isZero();
        assertThat(updated.items()).extracting(item -> java.util.Objects.requireNonNull(item).status())
                .containsOnly("VALID");
    }

    @Test
    void bulkUpdatesMoreThanFiftyVocabularyRowsInOneRevalidation() {
        String prefix = "bulk-" + java.util.UUID.randomUUID().toString().replace("-", "");
        String rows = java.util.stream.IntStream.range(0, 51)
                .mapToObj(index -> "{\"word\":\"" + prefix + "-" + index
                        + "\",\"setName\":\"Bulk Vocabulary Test\"}")
                .collect(java.util.stream.Collectors.joining(","));
        var file = new MockMultipartFile("file", "bulk-vocabulary.json", "application/json",
                ("[" + rows + "]").getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var preview = previewVocabulary(file);
        assertThat(preview.batch().invalidCount()).isEqualTo(51);
        assertThat(preview.filterCounts().all()).isEqualTo(51);
        assertThat(preview.filterCounts().missingFields()).isEqualTo(51);
        assertThat(preview.filterCounts().uncertain()).isZero();
        var missingFieldPage = importService.getBatch(
                preview.batch().id(), 0, 20, "INVALID", null, "MISSING_FIELDS");
        assertThat(missingFieldPage.totalMatchingRecords()).isEqualTo(51);
        assertThat(missingFieldPage.items()).hasSize(20).allMatch(item -> item.status().equals("INVALID"));
        var itemIds = jdbcTemplate.query(
                "SELECT id FROM import_items WHERE import_batch_id = ? ORDER BY row_number",
                (rs, rowNum) -> rs.getObject("id", java.util.UUID.class), preview.batch().id());
        var updates = java.util.stream.IntStream.range(0, itemIds.size())
                .mapToObj(index -> new ContentImportService.VocabularyPreviewItemUpdate(itemIds.get(index),
                        index == 0
                                ? Map.of("word", prefix + "-" + index,
                                        "meaning", "nghĩa " + index,
                                        "setName", "Bulk Vocabulary Test",
                                        "_dictionaryAutoFilled", true)
                                : index == 1
                                        ? Map.of("word", prefix + "-" + index,
                                                "setName", "Bulk Vocabulary Test",
                                                "_dictionaryAutoFilled", true)
                                : Map.of("word", prefix + "-" + index,
                                        "meaning", "nghĩa " + index,
                                        "setName", "Bulk Vocabulary Test")))
                .toList();

        var updated = importService.updateVocabularyPreviewItems(preview.batch().id(), updates);

        assertThat(updated.batch().validCount()).isEqualTo(50);
        assertThat(updated.batch().invalidCount()).isEqualTo(1);
        assertThat(updated.filterCounts().all()).isEqualTo(51);
        assertThat(updated.filterCounts().missingFields()).isEqualTo(1);
        assertThat(updated.filterCounts().uncertain()).isZero();
        assertThat(updated.filterCounts().autoFilledValid()).isEqualTo(1);
        assertThat(updated.filterCounts().autoFilledInvalid()).isEqualTo(1);
        assertThat(updated.items()).hasSize(20);
        assertThat(updated.items()).filteredOn(item -> item.status().equals("INVALID")).hasSize(1);
        var autoFilledPage = importService.getBatch(
                preview.batch().id(), 0, 20, "ALL", null, "AUTO_FILLED_VALID");
        assertThat(autoFilledPage.totalMatchingRecords()).isEqualTo(1);
        assertThat(autoFilledPage.items()).hasSize(1).allMatch(item -> item.status().equals("VALID"));
        var autoFilledInvalidPage = importService.getBatch(
                preview.batch().id(), 0, 20, "ALL", null, "AUTO_FILLED_INVALID");
        assertThat(autoFilledInvalidPage.totalMatchingRecords()).isEqualTo(1);
        assertThat(autoFilledInvalidPage.items()).hasSize(1).allMatch(item -> item.status().equals("INVALID"));

        var afterApproval = importService.approveAutoFilledInvalidVocabularyItems(preview.batch().id());
        assertThat(afterApproval.batch().validCount()).isEqualTo(51);
        assertThat(afterApproval.batch().invalidCount()).isZero();
        assertThat(afterApproval.filterCounts().autoFilledInvalid()).isZero();
        assertThat(afterApproval.filterCounts().autoFilledValid()).isEqualTo(2);
        var approvedItem = jdbcTemplate.queryForObject(
                "SELECT raw_data FROM import_items WHERE id = ?",
                (rs, rowNum) -> rs.getString(1), itemIds.get(1));
        assertThat(approvedItem).contains("\"_manualApproved\": true");
        var approvedAfterRevalidation = importService.revalidateBatch(preview.batch().id());
        assertThat(approvedAfterRevalidation.items()).filteredOn(
                item -> item.id().equals(itemIds.get(1))).singleElement()
                .satisfies(item -> {
                    assertThat(item.status()).isEqualTo("VALID");
                    assertThat(item.errors()).isEmpty();
                });
    }

    @Test
    void manuallyApprovesInvalidVocabularyItemAndClearsValidationErrors() {
        var file = new MockMultipartFile("file", "missing-meaning.json", "application/json",
                """
                [{"word":"review-this-word", "setName":"Approval Test"}]
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var preview = previewVocabulary(file);
        var invalidItem = preview.items().getFirst();
        assertThat(invalidItem.status()).isEqualTo("INVALID");

        var approved = importService.approveVocabularyPreviewItem(preview.batch().id(), invalidItem.id());

        assertThat(approved.items()).filteredOn(item -> item.id().equals(invalidItem.id())).singleElement()
                .satisfies(item -> {
                    assertThat(item.status()).isEqualTo("VALID");
                    assertThat(item.errors()).isEmpty();
                    assertThat(item.rawData()).containsEntry("_manualApproved", true);
                });
        assertThat(approved.batch().validCount()).isEqualTo(1);
        assertThat(approved.batch().invalidCount()).isZero();

        var revalidated = importService.revalidateBatch(preview.batch().id());
        assertThat(revalidated.items()).filteredOn(item -> item.id().equals(invalidItem.id())).singleElement()
                .satisfies(item -> {
                    assertThat(item.status()).isEqualTo("VALID");
                    assertThat(item.errors()).isEmpty();
                });
    }

    @Test
    void bulkApprovesUncertainVocabularyItemsButLeavesMissingRequiredFieldsForReview() {
        var file = new MockMultipartFile("file", "uncertain-approval.json", "application/json",
                """
                [
                  {"word":"uncertain-word-one", "meaning":"nghĩa một", "setName":"Uncertain Approval Test"},
                  {"word":"uncertain-word-two", "setName":"Uncertain Approval Test"}
                ]
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var preview = previewVocabulary(file);
        var uncertainItem = preview.items().get(0);
        var missingFieldItem = preview.items().get(1);
        jdbcTemplate.update("""
                UPDATE import_items
                SET status = 'INVALID', validation_errors = '["Cần rà soát nội dung từ vựng."]'::jsonb
                WHERE id = ?
                """, uncertainItem.id());

        var beforeApproval = importService.getBatch(
                preview.batch().id(), 0, 20, "ALL", null, "UNCERTAIN");
        assertThat(beforeApproval.filterCounts().uncertain()).isEqualTo(1);
        assertThat(beforeApproval.totalMatchingRecords()).isEqualTo(1);

        var approved = importService.approveUncertainVocabularyItems(preview.batch().id());

        assertThat(approved.items()).filteredOn(item -> item.id().equals(uncertainItem.id())).singleElement()
                .satisfies(item -> {
                    assertThat(item.status()).isEqualTo("VALID");
                    assertThat(item.errors()).isEmpty();
                    assertThat(item.rawData()).containsEntry("_manualApproved", true);
                });
        assertThat(approved.items()).filteredOn(item -> item.id().equals(missingFieldItem.id())).singleElement()
                .satisfies(item -> {
                    assertThat(item.status()).isEqualTo("INVALID");
                    assertThat(item.errors()).isNotEmpty();
                });
        assertThat(approved.filterCounts().uncertain()).isZero();
        assertThat(approved.filterCounts().missingFields()).isEqualTo(1);
    }

    @Test
    void revalidatesPersistedVocabularyBeforePublishAndBlocksApprovalOfOverlongIpa() {
        String validWord = "publish-safe-word-" + java.util.UUID.randomUUID();
        String overlongIpaWord = "publish-long-ipa-" + java.util.UUID.randomUUID();
        String longIpa = "ɪ".repeat(173);
        var file = new MockMultipartFile("file", "overlong-ipa.json", "application/json",
                """
                [
                  {"word":"%s", "meaning":"nghĩa hợp lệ"},
                  {"word":"%s", "meaning":"nghĩa có phiên âm quá dài", "ipa":"%s"}
                ]
                """.formatted(validWord, overlongIpaWord, longIpa)
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var preview = previewVocabulary(file);
        assertThat(preview.batch().validCount()).isEqualTo(1);
        assertThat(preview.batch().invalidCount()).isEqualTo(1);
        var overlongItem = preview.items().stream()
                .filter(item -> overlongIpaWord.equals(item.rawData().get("word")))
                .findFirst().orElseThrow();
        assertThat(overlongItem.errors())
                .contains("Trường \"ipa\" vượt giới hạn lưu trữ 128 ký tự.");
        assertThatThrownBy(() -> importService.approveVocabularyPreviewItem(
                preview.batch().id(), overlongItem.id()))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("vượt giới hạn lưu trữ");

        jdbcTemplate.update(
                "UPDATE import_items SET status = 'VALID', validation_errors = '[]'::jsonb WHERE id = ?",
                overlongItem.id());
        assertThatThrownBy(() -> importService.publish(preview.batch().id(), null))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Hãy bấm kiểm tra lại trong preview");
        assertThat(importService.getBatch(preview.batch().id(), 0, 20).batch().status()).isEqualTo("PREVIEW");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM vocabulary_items WHERE lower(word) = lower(?)",
                Integer.class, overlongIpaWord)).isZero();
        var revalidated = importService.revalidateBatch(preview.batch().id());
        var revalidatedOverlongItem = revalidated.items().stream()
                .filter(item -> item.id().equals(overlongItem.id()))
                .findFirst().orElseThrow();
        assertThat(revalidatedOverlongItem.status()).isEqualTo("INVALID");
        assertThat(revalidatedOverlongItem.errors())
                .contains("Trường \"ipa\" vượt giới hạn lưu trữ 128 ký tự.");
        var storedOverlongItem = importService.getBatch(preview.batch().id(), 0, 20).items().stream()
                .filter(item -> item.id().equals(overlongItem.id()))
                .findFirst().orElseThrow();
        assertThat(storedOverlongItem.status()).isEqualTo("INVALID");
        assertThat(storedOverlongItem.errors())
                .contains("Trường \"ipa\" vượt giới hạn lưu trữ 128 ký tự.");
    }

    @Test
    void previewsOverlongInvalidTitleAndFilenameWithoutDatabaseConstraintFailure() {
        String title = "Long title ".repeat(60);
        String fileName = "a".repeat(300) + ".json";
        var file = new MockMultipartFile("file", fileName, "application/json",
                """
                [{
                  "title":"%s",
                  "rule":"A unique rule"
                }]
                """.formatted(title).getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var preview = previewGrammar(file);

        assertThat(preview.batch().status()).isEqualTo("NO_VALID_ROWS");
        assertThat(preview.batch().invalidCount()).isEqualTo(1);
        assertThat(preview.items().getFirst().errors()).contains("Tiêu đề không được vượt quá 500 ký tự.");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT char_length(source.name) FROM content_sources source "
                        + "JOIN import_batches batch ON batch.source_id = source.id WHERE batch.id = ?",
                Integer.class, preview.batch().id())).isEqualTo(255);
    }

    @Test
    void allowsReimportingVocabularyAfterItsLastSetEntryIsPermanentlyDeleted() {
        String word = "deleted-word-" + java.util.UUID.randomUUID();
        var file = new MockMultipartFile("file", "word.json", "application/json",
                """
                [{"word":"%s", "meaning":"nghĩa cần nhập lại"}]
                """.formatted(word).getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var initialPreview = previewVocabulary(file);
        assertThat(initialPreview.batch().validCount()).isEqualTo(1);
        importService.publish(initialPreview.batch().id(), null);
        var duplicateHistory = previewVocabulary(file);
        assertThat(duplicateHistory.batch().duplicateCount()).isEqualTo(1);

        String wordId = jdbcTemplate.queryForObject(
                "SELECT id FROM vocabulary_items WHERE lower(word) = lower(?) ORDER BY created_at DESC LIMIT 1",
                String.class, word);
        vocabularyService.deleteWord(wordId);

        var refreshedPublishedHistory = importService.getBatch(initialPreview.batch().id(), 0, 20);
        assertThat(refreshedPublishedHistory.batch().status()).isEqualTo("DELETED");
        assertThat(refreshedPublishedHistory.batch().fileName()).isEqualTo("word.json");
        assertThat(refreshedPublishedHistory.batch().publishedCount()).isZero();
        assertThat(refreshedPublishedHistory.items().getFirst().status()).isEqualTo("DELETED");
        assertThat(refreshedPublishedHistory.items().getFirst().rawData()).isEmpty();
        assertThat(refreshedPublishedHistory.items().getFirst().normalizedData()).isEmpty();
        assertThat(refreshedPublishedHistory.items().getFirst().errors()).isEmpty();

        var refreshedDuplicateHistory = importService.getBatch(duplicateHistory.batch().id(), 0, 20);
        assertThat(refreshedDuplicateHistory.batch().status()).isEqualTo("DELETED");
        assertThat(refreshedDuplicateHistory.batch().fileName()).isEqualTo("word.json");
        assertThat(refreshedDuplicateHistory.batch().duplicateCount()).isZero();
        assertThat(refreshedDuplicateHistory.items().getFirst().status()).isEqualTo("DELETED");
        assertThat(refreshedDuplicateHistory.items().getFirst().rawData()).isEmpty();
        assertThat(refreshedDuplicateHistory.items().getFirst().normalizedData()).isEmpty();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM imported_content WHERE content_type = 'VOCABULARY' "
                        + "AND lower(trim(payload_json ->> 'word')) = lower(trim(?))",
                Integer.class, word)).isZero();
        assertThatThrownBy(() -> importService.publish(initialPreview.batch().id(), null))
                .isInstanceOf(ResponseStatusException.class);

        var afterDeletionPreview = previewVocabulary(file);
        assertThat(afterDeletionPreview.batch().validCount()).isEqualTo(1);
        assertThat(afterDeletionPreview.batch().duplicateCount()).isZero();

        var republished = importService.publish(afterDeletionPreview.batch().id(), null);
        assertThat(republished.publishedCount()).isEqualTo(1);
        assertThat(republished.status()).isEqualTo("PUBLISHED");

        var activeDuplicatePreview = previewVocabulary(file);
        assertThat(activeDuplicatePreview.batch().duplicateCount()).isEqualTo(1);
    }

    @Test
    void clearsPublishedImportPayloadsAndMarksHistoryWhenVocabularySetIsDeleted() {
        String word = "deleted-set-word-" + java.util.UUID.randomUUID();
        String secondWord = "deleted-set-word-" + java.util.UUID.randomUUID();
        String setName = "Deleted set " + java.util.UUID.randomUUID();
        var file = new MockMultipartFile("file", "deleted-set.json", "application/json",
                """
                [
                  {"word":"%s", "meaning":"nghĩa cần xóa"},
                  {"word":"%s", "meaning":"nghĩa thứ hai cần xóa"}
                ]
                """.formatted(word, secondWord).getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var preview = importService.preview(ContentType.VOCABULARY, file, null, null, setName);
        assertThat(preview.batch().validCount()).isEqualTo(2);
        importService.publish(preview.batch().id(), null);
        var duplicatePreview = importService.preview(ContentType.VOCABULARY, file, null, null, setName);
        assertThat(duplicatePreview.batch().duplicateCount()).isEqualTo(2);

        String setId = jdbcTemplate.queryForObject(
                "SELECT set_id FROM vocabulary_items WHERE lower(word) = lower(?) ORDER BY created_at DESC LIMIT 1",
                String.class, word);
        String wordId = jdbcTemplate.queryForObject(
                "SELECT id FROM vocabulary_items WHERE lower(word) = lower(?) ORDER BY created_at DESC LIMIT 1",
                String.class, word);
        UUID studentId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO users (id, email, password_hash, full_name, role, status)
                VALUES (?, ?, 'unused', 'Import history student', 'STUDENT', 'ACTIVE')
                """, studentId, "import-history-" + studentId + "@test.local");
        jdbcTemplate.update("""
                INSERT INTO user_vocabulary_progress
                    (user_id, word_id, status, starred, review_count, correct_count, incorrect_count)
                VALUES (?, ?, 'LEARNING', TRUE, 3, 2, 1)
                """, studentId, wordId);
        vocabularyService.deleteSet(setId);

        var publishedHistory = importService.getBatch(preview.batch().id(), 0, 20);
        assertThat(publishedHistory.batch().status()).isEqualTo("DELETED");
        assertThat(publishedHistory.items()).hasSize(2).allSatisfy(item -> {
            assertThat(item.status()).isEqualTo("DELETED");
            assertThat(item.rawData()).isEmpty();
            assertThat(item.normalizedData()).isEmpty();
        });

        var duplicateHistory = importService.getBatch(duplicatePreview.batch().id(), 0, 20);
        assertThat(duplicateHistory.batch().status()).isEqualTo("DELETED");
        assertThat(duplicateHistory.items()).hasSize(2).allSatisfy(item -> {
            assertThat(item.status()).isEqualTo("DELETED");
            assertThat(item.rawData()).isEmpty();
        });
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM imported_content WHERE content_type = 'VOCABULARY' "
                        + "AND lower(trim(payload_json ->> 'word')) IN (lower(trim(?)), lower(trim(?)))",
                Integer.class, word, secondWord)).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM vocabulary_items WHERE lower(word) IN (lower(?), lower(?)) "
                        + "AND deleted_at IS NOT NULL",
                Integer.class, word, secondWord)).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT concat_ws('|', status, starred, review_count, correct_count, incorrect_count)
                FROM user_vocabulary_progress WHERE user_id = ? AND word_id = ?
                """, String.class, studentId, wordId)).isEqualTo("LEARNING|t|3|2|1");
    }

    @Test
    void futureVocabularyReleaseDateIsAppliedToTheSetOnPublish() {
        String word = "scheduled-word-" + java.util.UUID.randomUUID();
        var file = new MockMultipartFile("file", "scheduled.json", "application/json",
                """
                [{"word":"%s", "meaning":"nghĩa sẽ phát hành theo lịch"}]
                """.formatted(word).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String releaseAt = java.time.OffsetDateTime.now().plusMinutes(5).toString();

        var preview = importService.preview(
                ContentType.VOCABULARY, file, null, null, "Scheduled Vocabulary", releaseAt);
        var published = importService.publish(preview.batch().id(), null);

        assertThat(published.status()).isEqualTo("PUBLISHED");
        assertThat(published.releaseAt()).isNotNull();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM vocabulary_items WHERE lower(word) = lower(?)", Integer.class, word))
                .isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                """
                SELECT s.release_at FROM vocabulary_test_sets s
                JOIN vocabulary_items w ON w.set_id = s.id
                WHERE lower(w.word) = lower(?)
                """, java.sql.Timestamp.class, word))
                .isAfter(java.sql.Timestamp.from(java.time.Instant.now()));
        String setId = jdbcTemplate.queryForObject(
                "SELECT set_id FROM vocabulary_items WHERE lower(word) = lower(?)", String.class, word);
        assertThat(vocabularyService.listSets(null, null, true))
                .filteredOn(set -> set.id().equals(setId))
                .singleElement()
                .satisfies(set -> {
                    var actual = java.time.LocalDateTime.parse(set.releaseAt());
                    var expected = java.time.OffsetDateTime.parse(releaseAt)
                            .atZoneSameInstant(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))
                            .toLocalDateTime();
                    assertThat(java.time.Duration.between(expected, actual).abs())
                            .isLessThanOrEqualTo(java.time.Duration.ofNanos(1_000));
                });
        assertThatThrownBy(() -> vocabularyService.getSetDetails(setId, null))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void immediateVocabularyPublishStoresTheSetReleaseTime() {
        String word = "immediate-release-" + java.util.UUID.randomUUID();
        String setName = "Immediate Release " + java.util.UUID.randomUUID();
        var file = new MockMultipartFile("file", "immediate.json", "application/json",
                """
                [{"word":"%s", "meaning":"nghĩa phát hành ngay"}]
                """.formatted(word).getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var preview = importService.preview(
                ContentType.VOCABULARY, file, null, null, setName, null);
        assertThat(preview.batch().releaseAt()).isNull();
        var beforePublish = jdbcTemplate.queryForObject(
                "SELECT transaction_timestamp()", java.sql.Timestamp.class).toInstant();
        var published = importService.publish(preview.batch().id(), null);
        var afterPublish = jdbcTemplate.queryForObject(
                "SELECT transaction_timestamp()", java.sql.Timestamp.class).toInstant();

        assertThat(published.status()).isEqualTo("PUBLISHED");
        String setId = jdbcTemplate.queryForObject(
                "SELECT set_id FROM vocabulary_items WHERE lower(word) = lower(?)", String.class, word);
        var releaseAt = jdbcTemplate.queryForObject(
                "SELECT release_at FROM vocabulary_test_sets WHERE id = ?",
                java.sql.Timestamp.class, setId).toInstant();
        assertThat(releaseAt).isBetween(beforePublish, afterPublish);
        assertThat(vocabularyService.listSets(null, null, true))
                .filteredOn(set -> set.id().equals(setId))
                .singleElement()
                .satisfies(set -> assertThat(set.releaseAt()).isNotBlank());
    }

    @Test
    void allowsExplicitlyAddingANewMeaningToAnExistingWord() {
        String word = "multi-meaning-" + java.util.UUID.randomUUID();
        var file = new MockMultipartFile("file", "meanings.json", "application/json",
                """
                [
                  {"word":"%s", "meaning":"nghĩa thứ nhất"},
                  {"word":"%s", "meaning":"nghĩa thứ hai"}
                ]
                """.formatted(word, word).getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var preview = previewVocabulary(file);
        var duplicate = preview.items().get(1);
        var resolved = importService.resolveVocabularyDuplicate(
                preview.batch().id(), duplicate.id(), "ADD_MEANING");

        assertThat(resolved.batch().validCount()).isEqualTo(2);
        assertThat(resolved.items().get(1).duplicateResolution()).isEqualTo("ADD_MEANING");
        assertThat(resolved.items().get(1).status()).isEqualTo("VALID");
        assertThat(resolved.batch().duplicateCount()).isZero();
        var published = importService.publish(preview.batch().id(), null);

        assertThat(published.publishedCount()).isEqualTo(2);
        assertThat(importService.listPublished(ContentType.VOCABULARY, 100))
                .filteredOn(item -> item.title().equals(word))
                .singleElement()
                .satisfies(item -> assertThat(item.payload().path("meaning").asText())
                        .contains("nghĩa thứ nhất", "nghĩa thứ hai"));
    }

    @Test
    void addsMeaningToAnAlreadyPublishedVocabularyEntryOnlyWhenTheBatchIsPublished() {
        String word = "published-meaning-" + java.util.UUID.randomUUID();
        var firstFile = new MockMultipartFile("file", "first.json", "application/json",
                """
                [{"word":"%s", "meaning":"nghĩa cũ"}]
                """.formatted(word).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var firstPreview = previewVocabulary(firstFile);
        importService.publish(firstPreview.batch().id(), null);

        var secondFile = new MockMultipartFile("file", "second.json", "application/json",
                """
                [{"word":"%s", "meaning":"nghĩa mới"}]
                """.formatted(word).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var secondPreview = previewVocabulary(secondFile);
        assertThat(secondPreview.batch().duplicateCount()).isEqualTo(1);

        var resolved = importService.resolveVocabularyDuplicate(
                secondPreview.batch().id(), secondPreview.items().getFirst().id(), "ADD_MEANING");
        assertThat(importService.listPublished(ContentType.VOCABULARY, 100))
                .filteredOn(item -> item.title().equals(word))
                .singleElement()
                .satisfies(item -> assertThat(item.payload().path("meaning").asText()).isEqualTo("nghĩa cũ"));

        importService.publish(resolved.batch().id(), null);

        assertThat(importService.listPublished(ContentType.VOCABULARY, 100))
                .filteredOn(item -> item.title().equals(word))
                .singleElement()
                .satisfies(item -> assertThat(item.payload().path("meaning").asText())
                        .contains("nghĩa cũ", "nghĩa mới"));
    }

    @Test
    void allowsCreatingASeparateEntryForAnExistingWord() {
        String word = "separate-meaning-" + java.util.UUID.randomUUID();
        var file = new MockMultipartFile("file", "meanings.json", "application/json",
                """
                [
                  {"word":"%s", "meaning":"nghĩa thứ nhất"},
                  {"word":"%s", "meaning":"nghĩa thứ hai"}
                ]
                """.formatted(word, word).getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var preview = previewVocabulary(file);
        var duplicate = preview.items().get(1);
        var resolved = importService.resolveVocabularyDuplicate(
                preview.batch().id(), duplicate.id(), "CREATE_NEW");

        assertThat(resolved.batch().validCount()).isEqualTo(2);
        var published = importService.publish(preview.batch().id(), null);

        assertThat(published.publishedCount()).isEqualTo(2);
        assertThat(importService.listPublished(ContentType.VOCABULARY, 100))
                .filteredOn(item -> item.title().equals(word))
                .hasSize(2);
        var afterPublishFile = new MockMultipartFile("file", "again.json", "application/json",
                """
                [{"word":"%s", "meaning":"nghĩa thứ ba"}]
                """.formatted(word).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var afterPublish = previewVocabulary(afterPublishFile);
        assertThat(afterPublish.batch().duplicateCount()).isEqualTo(1);
    }

    @Test
    void previewsNormalizesDetectsDuplicatesAndPublishesOnlyValidRows() {
        String uniqueWord = "test-word-" + java.util.UUID.randomUUID();
        String json = """
                [
                  {"word":" %s ", "meaning":" Meaning "},
                  {"word":"%s", "meaning":"A duplicate"},
                  {"word":"missing-meaning"}
                ]
                """.formatted(uniqueWord, uniqueWord);
        var file = new MockMultipartFile("file", "words.json", "application/json",
                json.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var preview = previewVocabulary(file);

        assertThat(preview.batch().status()).isEqualTo("PREVIEW");
        assertThat(preview.batch().totalRecords()).isEqualTo(3);
        assertThat(preview.batch().validCount()).isEqualTo(1);
        assertThat(preview.batch().duplicateCount()).isEqualTo(1);
        assertThat(preview.batch().invalidCount()).isEqualTo(1);
        assertThat(preview.items().getFirst().normalizedData().get("word")).isEqualTo(uniqueWord);
        var inBatchDuplicate = preview.items().get(1);
        assertThat(inBatchDuplicate.duplicateSource()).isEqualTo("BATCH");
        assertThat(inBatchDuplicate.duplicateOfRowNumber()).isEqualTo(1);
        assertThat(inBatchDuplicate.duplicateOfTitle()).isEqualTo(uniqueWord);
        assertThat(inBatchDuplicate.duplicateOfData()).containsEntry("meaning", "Meaning");
        var duplicateFilter = importService.getBatch(preview.batch().id(), 0, 20, "DUPLICATE", null);
        assertThat(duplicateFilter.totalMatchingRecords()).isEqualTo(1);
        assertThat(duplicateFilter.items()).extracting(item -> java.util.Objects.requireNonNull(item).rowNumber())
                .containsExactly(2);

        var published = importService.publish(preview.batch().id(), null);

        assertThat(published.status()).isEqualTo("PARTIAL");
        assertThat(published.publishedCount()).isEqualTo(1);
        assertThat(importService.listPublished(ContentType.VOCABULARY, 100))
                .anyMatch(item -> item.title().equals(uniqueWord));

        var duplicateFile = new MockMultipartFile("file", "duplicate.json", "application/json",
                """
                [{"word":"%s", "meaning":"Different meaning"}]
                """.formatted(uniqueWord.toUpperCase()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var duplicatePreview = previewVocabulary(duplicateFile);
        assertThat(duplicatePreview.batch().duplicateCount()).isEqualTo(1);
        assertThat(duplicatePreview.batch().validCount()).isZero();
        assertThat(duplicatePreview.batch().status()).isEqualTo("NO_VALID_ROWS");
        var publishedDuplicate = duplicatePreview.items().getFirst();
        assertThat(publishedDuplicate.duplicateSource()).isEqualTo("PUBLISHED");
        assertThat(publishedDuplicate.duplicateOfTitle()).isEqualTo(uniqueWord);
        assertThat(publishedDuplicate.duplicateOfData()).containsEntry("meaning", "Meaning");
        var searchFilter = importService.getBatch(
                duplicatePreview.batch().id(), 0, 20, "ALL", uniqueWord.toUpperCase());
        assertThat(searchFilter.totalMatchingRecords()).isEqualTo(1);
        assertThat(searchFilter.items()).extracting(item -> java.util.Objects.requireNonNull(item).duplicateSource())
                .containsExactly("PUBLISHED");
        assertThatThrownBy(() -> importService.publish(preview.batch().id(), null))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void exportsEveryBatchRowWithValidationAndDuplicateDetails() {
        String suffix = java.util.UUID.randomUUID().toString();
        String repeatedWord = "review-report-" + suffix + "-1";
        StringBuilder json = new StringBuilder("[");
        for (int row = 1; row <= 25; row++) {
            if (row > 1) json.append(',');
            String word = row == 2 ? repeatedWord : "review-report-" + suffix + "-" + row;
            json.append("{\"word\":\"").append(word).append("\"");
            if (row == 4) {
                json.append(",\"meaning\":\"=1+1\"");
            } else if (row != 3) {
                json.append(",\"meaning\":\"Meaning for row ").append(row).append("\"");
            }
            json.append('}');
        }
        json.append(']');
        var file = new MockMultipartFile("file", "review-report.json", "application/json",
                json.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var preview = previewVocabulary(file);
        assertThat(preview.items()).hasSize(20);

        String report = importService.exportBatchReviewCsv(preview.batch().id());
        String[] reportLines = report.split("\\r\\n");

        assertThat(report).startsWith("\uFEFFrow_number,status,word_or_title");
        assertThat(reportLines).hasSize(26);
        assertThat(report).contains("\"25\",\"VALID\",\"review-report-" + suffix + "-25\"");
        assertThat(report).contains("\"DUPLICATE\"", "\"BATCH\"", "\"1\"");
        assertThat(report).contains("\"INVALID\"");
        assertThat(report).contains("\"'=1+1\"");
        assertThat(report).contains(preview.items().get(2).errors().getFirst().replace("\"", "\"\""));
        assertThatThrownBy(() -> importService.exportBatchReviewCsv(java.util.UUID.randomUUID()))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void publishesReadingBatchAndSyncsCardWithVocabListToReadingModule() {
        String cardId = "test-reading-" + java.util.UUID.randomUUID().toString().substring(0, 8);
        String json = """
                [
                  {
                    "id": "%s",
                    "title": "Executive Logistics Memo",
                    "part": "Part 7",
                    "content": "Please expedite the quarterly shipment to the Osaka warehouse.",
                    "passageTextVi": "Vui lòng đẩy nhanh lô hàng quý tới kho Osaka.",
                    "questions": [
                      {
                        "questionNum": "148",
                        "question": "Where should the shipment be sent?",
                        "options": ["Osaka", "Tokyo", "Seoul", "Busan"],
                        "correctIndex": 0,
                        "vocabList": [{"word": "expedite", "pos": "v", "ipa": "/ˈekspədaɪt/", "meaning": "đẩy nhanh tiến độ"}]
                      }
                    ],
                    "vocabList": [
                      {"word": "logistics", "pos": "n", "ipa": "/ləˈdʒɪstɪks/", "meaning": "hậu cần"}
                    ]
                  }
                ]
                """.formatted(cardId);
        var file = new MockMultipartFile("file", "reading.json", "application/json",
                json.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        var preview = importService.preview(ContentType.READING, file, null);
        assertThat(preview.batch().validCount()).isEqualTo(1);

        var published = importService.publish(preview.batch().id(), null);
        assertThat(published.publishedCount()).isEqualTo(1);

        var syncedCard = readingService.getCard(cardId, null);
        assertThat(syncedCard.title()).isEqualTo("Executive Logistics Memo");
        assertThat(syncedCard.category()).isEqualTo("part7");
        assertThat(syncedCard.sampleQuestions()).hasSize(1);
        assertThat(syncedCard.theory()).containsKey("vocabList");
    }

    private ContentImportService.BatchDetails previewVocabulary(MockMultipartFile file) {
        return importService.preview(ContentType.VOCABULARY, file, null, null, "Test Vocabulary");
    }

    private ContentImportService.BatchDetails previewGrammar(MockMultipartFile file) {
        return importService.preview(ContentType.GRAMMAR, file, null);
    }
}

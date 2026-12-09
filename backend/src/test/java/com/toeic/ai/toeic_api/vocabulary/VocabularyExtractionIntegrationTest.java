package com.toeic.ai.toeic_api.vocabulary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.toeic.ai.toeic_api.mocktest.MockTestImportRequest;
import com.toeic.ai.toeic_api.mocktest.MockTestService;
import com.toeic.ai.toeic_api.mocktest.MockTestUpsertRequest;
import com.toeic.ai.toeic_api.reading.ReadingService;
import com.toeic.ai.toeic_api.listening.ListeningService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
class VocabularyExtractionIntegrationTest {

    @Autowired
    private VocabularyExtractionService extractionService;

    @Autowired
    private VocabularyExtractionEventListener extractionEventListener;

    @Autowired
    private VocabularyService vocabularyService;

    @Autowired
    private ReadingService readingService;

    @Autowired
    private ListeningService listeningService;

    @Autowired
    private MockTestService mockTestService;

    @Autowired
    private JdbcTemplate jdbc;

    private final List<String> createdReadingIds = new ArrayList<>();
    private final List<String> createdListeningCardIds = new ArrayList<>();
    private final List<String> createdListeningUnitIds = new ArrayList<>();
    private final List<Integer> createdMockTestIds = new ArrayList<>();
    private final List<String> createdVocabSetIds = new ArrayList<>();
    private final List<String> createdWordIds = new ArrayList<>();

    @AfterEach
    void cleanup() {
        for (String rId : createdReadingIds) {
            jdbc.update("DELETE FROM reading_exercise_cards WHERE id = ?", rId);
        }
        for (String lId : createdListeningCardIds) {
            jdbc.update("DELETE FROM listening_dictation_cards WHERE id = ?", lId);
        }
        for (String unitId : createdListeningUnitIds) {
            jdbc.update("DELETE FROM listening_part_units WHERE id = ?", unitId);
        }
        for (Integer mId : createdMockTestIds) {
            jdbc.update("DELETE FROM mock_test_question_links WHERE test_id = ?", mId);
            jdbc.update("DELETE FROM mock_test_items WHERE id = ?", mId);
        }
        for (String sId : createdVocabSetIds) {
            jdbc.update("DELETE FROM vocabulary_set_words WHERE set_id = ?", sId);
            jdbc.update("DELETE FROM vocabulary_items WHERE set_id = ?", sId);
            jdbc.update("DELETE FROM vocabulary_test_sets WHERE id = ?", sId);
        }
        for (String wId : createdWordIds) {
            jdbc.update("DELETE FROM vocabulary_set_words WHERE word_id = ?", wId);
            jdbc.update("DELETE FROM vocabulary_items WHERE id = ?", wId);
        }
    }

    @Test
    void reExtractionIsIdempotentAndDoesNotOverwriteEditedOrRemovedWords() {
        String sourceId = "src-ext-" + UUID.randomUUID().toString().substring(0, 8);
        String testPrefix = "qbtest" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String negotiateLemma = testPrefix + "negotiate";
        String agendaLemma = testPrefix + "agenda";
        String deadlineLemma = testPrefix + "deadline";
        var first = extractionService.extract(
                VocabularyExtractionService.SOURCE_READING_CARD,
                sourceId,
                "Reading Lesson 1",
                List.of(
                        new VocabularyExtractionService.ExtractedWord(negotiateLemma, "/nɪˈɡəʊʃieɪt/", "Verb", "đàm phán", "We negotiate terms.", null, "Context 1"),
                        new VocabularyExtractionService.ExtractedWord(agendaLemma, "/əˈdʒendə/", "Noun", "chương trình nghị sự", null, null, "Context 2")
                ));
        assertThat(first.setId()).isNotNull();
        createdVocabSetIds.add(first.setId());
        assertThat(first.createdSet()).isTrue();
        assertThat(first.createdWords()).isEqualTo(2);

        String negotiateId = jdbc.queryForObject(
                "SELECT w.id FROM vocabulary_set_words sw JOIN vocabulary_items w ON w.id = sw.word_id WHERE sw.set_id = ? AND w.lemma = ?",
                String.class, first.setId(), negotiateLemma);
        String agendaId = jdbc.queryForObject(
                "SELECT w.id FROM vocabulary_set_words sw JOIN vocabulary_items w ON w.id = sw.word_id WHERE sw.set_id = ? AND w.lemma = ?",
                String.class, first.setId(), agendaLemma);
        createdWordIds.add(negotiateId);
        createdWordIds.add(agendaId);

        // Admin edits negotiate & removes agenda from the set (soft delete link)
        vocabularyService.updateWord(negotiateId, new VocabularyService.UpdateWordRequest(
                negotiateLemma, "/nɪˈɡəʊʃieɪt/", "Verb", "thương lượng (admin sửa)", "EDITOR", true,
                "Admin example.", "", "B2", null, null, null, null, null, null, null, null));
        jdbc.update("UPDATE vocabulary_set_words SET deleted_at = now() WHERE set_id = ? AND word_id = ?", first.setId(), agendaId);

        // Re-extract with modified meaning for negotiate + agenda + 1 new word
        var second = extractionService.extract(
                VocabularyExtractionService.SOURCE_READING_CARD,
                sourceId,
                "Reading Lesson 1 Renamed",
                List.of(
                        new VocabularyExtractionService.ExtractedWord(negotiateLemma, "/nɪˈɡəʊʃieɪt/", "Verb", "nghĩa tự động ghi đè", null, null, null),
                        new VocabularyExtractionService.ExtractedWord(agendaLemma, "/əˈdʒendə/", "Noun", "chương trình", null, null, null),
                        new VocabularyExtractionService.ExtractedWord(deadlineLemma, "/ˈdedlaɪn/", "Noun", "hạn chót", null, null, "Before deadline.")
                ));

        assertThat(second.createdSet()).isFalse();
        assertThat(second.createdWords()).isEqualTo(1);
        assertThat(second.skippedSoftDeletedLinks()).isEqualTo(1);

        // Meaning edited by admin was NOT overwritten
        String currentMeaning = jdbc.queryForObject(
                "SELECT meaning FROM vocabulary_items WHERE id = ?", String.class, negotiateId);
        assertThat(currentMeaning).isEqualTo("thương lượng (admin sửa)");

        // Removed word (agenda) was NOT resurrected in the set
        Integer agendaActiveCount = jdbc.queryForObject(
                "SELECT count(*) FROM vocabulary_set_words WHERE set_id = ? AND word_id = ? AND deleted_at IS NULL",
                Integer.class, first.setId(), agendaId);
        assertThat(agendaActiveCount).isZero();

        // Title updated when name_locked=false, word_count = 2 (negotiate + deadline)
        Map<String, Object> setRow = jdbc.queryForMap(
                "SELECT title, word_count, status, auto_generated FROM vocabulary_test_sets WHERE id = ?", first.setId());
        assertThat(setRow.get("title")).isEqualTo("[Reading] Reading Lesson 1 Renamed");
        assertThat(setRow.get("word_count")).isEqualTo(2);
        assertThat(setRow.get("status")).isEqualTo("DRAFT");
        assertThat(setRow.get("auto_generated")).isEqualTo(true);

        // Auto-generated DRAFT set is hidden from students
        assertThat(vocabularyService.listSetSummaries(null))
                .extracting(set -> java.util.Objects.requireNonNull(set).id())
                .doesNotContain(first.setId());
    }

    @Test
    void reExtractsReadingSourcesAndRejectsMissingManualOrOrphanedSets() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        var card = readingService.createCard(Map.of(
                "title", "Re-extract reading " + suffix,
                "category", "part7",
                "status", "draft",
                "totalQuestions", 1,
                "theory", Map.of("summary", "A short passage", "vocabList", List.of(
                        Map.of("word", "reextract" + suffix, "pos", "v", "meaning", "extract again")))
        ), null);
        createdReadingIds.add(card.id());

        String setId = jdbc.queryForObject(
                "SELECT id FROM vocabulary_test_sets WHERE source_type = ? AND source_id = ?",
                String.class, VocabularyExtractionService.SOURCE_READING_CARD, card.id());
        createdVocabSetIds.add(setId);
        var refreshed = extractionService.reExtractSourceSet(setId);
        assertThat(refreshed.setId()).isEqualTo(setId);
        assertThat(refreshed.createdWords()).isZero();
        assertThat(refreshed.reusedWords()).isGreaterThanOrEqualTo(1);

        assertThatThrownBy(() -> extractionService.reExtractSourceSet("missing-" + suffix))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .extracting(error -> ((org.springframework.web.server.ResponseStatusException) error).getStatusCode().value())
                .isEqualTo(404);

        jdbc.update("UPDATE vocabulary_test_sets SET auto_generated = FALSE WHERE id = ?", setId);
        assertThatThrownBy(() -> extractionService.reExtractSourceSet(setId))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .extracting(error -> ((org.springframework.web.server.ResponseStatusException) error).getStatusCode().value())
                .isEqualTo(400);
        jdbc.update("UPDATE vocabulary_test_sets SET auto_generated = TRUE, source_status = 'ORPHANED' WHERE id = ?", setId);
        assertThatThrownBy(() -> extractionService.reExtractSourceSet(setId))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .extracting(error -> ((org.springframework.web.server.ResponseStatusException) error).getStatusCode().value())
                .isEqualTo(400);
    }

    @Test
    void reExtractsVocabularyFromListeningUnitSources() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String lemma = "relisten" + suffix;
        var unit = listeningService.createUnit(new ListeningService.ListeningUnitRequest(
                "Part 2", "level", "Re-extract listening " + suffix, "550-650", 1,
                "Listen for the key detail.", List.of("Listen for the key detail."),
                List.of(Map.of("word", lemma, "pos", "noun", "meaning", "a repeated listening source")),
                List.of(), "PUBLISHED"));
        createdListeningUnitIds.add(unit.id());

        String setId = jdbc.queryForObject(
                "SELECT id FROM vocabulary_test_sets WHERE source_type = ? AND source_id = ?",
                String.class, VocabularyExtractionService.SOURCE_LISTENING_UNIT, unit.id());
        createdVocabSetIds.add(setId);
        var refreshed = extractionService.reExtractSourceSet(setId);

        assertThat(refreshed.setId()).isEqualTo(setId);
        assertThat(refreshed.createdWords()).isZero();
        assertThat(refreshed.reusedWords()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void reExtractsVocabularyFromListeningDictationCardQuestions() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String lemma = "redictate" + suffix;
        var card = listeningService.createCard(new ListeningService.ListeningCardRequest(
                "Re-extract dictation " + suffix, 1, "Part 2", "2026", 1,
                "/audio/re-extract-" + suffix + ".mp3", "The shipment arrives tomorrow.", null,
                List.of(Map.of("question", "When does it arrive?", "vocabList",
                        List.of(Map.of("word", lemma, "pos", "verb", "meaning", "to arrive again")))), "PUBLISHED"));
        createdListeningCardIds.add(card.id());

        String setId = jdbc.queryForObject(
                "SELECT id FROM vocabulary_test_sets WHERE source_type = ? AND source_id = ?",
                String.class, VocabularyExtractionService.SOURCE_LISTENING_CARD, card.id());
        createdVocabSetIds.add(setId);
        var refreshed = extractionService.reExtractSourceSet(setId);

        assertThat(refreshed.setId()).isEqualTo(setId);
        assertThat(refreshed.createdWords()).isZero();
        assertThat(refreshed.reusedWords()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void deletingSourceMarksSetOrphanedAndReSavingReattachesAndSharesWordsAcrossSources() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        // 1. Create Reading card -> triggers AFTER_COMMIT extraction
        var card = readingService.createCard(Map.of(
                "title", "Reading Shared " + suffix,
                "category", "part7",
                "status", "draft",
                "totalQuestions", 1,
                "theory", Map.of(
                        "summary", "Summary",
                        "vocabList", List.of(Map.of("word", "reimburse", "pos", "v", "meaning", "hoàn trả"))
                )
        ), null);
        createdReadingIds.add(card.id());

        List<String> readingSetIds = jdbc.queryForList(
                "SELECT id FROM vocabulary_test_sets WHERE source_type = ? AND source_id = ?",
                String.class, VocabularyExtractionService.SOURCE_READING_CARD, card.id());
        assertThat(readingSetIds).hasSize(1);
        String readingSetId = readingSetIds.getFirst();
        createdVocabSetIds.add(readingSetId);

        // 2. Delete Reading card -> set becomes ORPHANED, set & word remain
        readingService.deleteCard(card.id());
        createdReadingIds.remove(card.id());
        String sourceStatusAfterDelete = jdbc.queryForObject(
                "SELECT source_status FROM vocabulary_test_sets WHERE id = ?", String.class, readingSetId);
        assertThat(sourceStatusAfterDelete).isEqualTo("ORPHANED");

        // 3. Re-extract same sourceId -> reattaches set to ACTIVE
        extractionService.extract(
                VocabularyExtractionService.SOURCE_READING_CARD,
                card.id(),
                "Reading Shared " + suffix,
                List.of(new VocabularyExtractionService.ExtractedWord("reimburse", null, "Verb", "hoàn trả", null, null, null)));
        String sourceStatusAfterReattach = jdbc.queryForObject(
                "SELECT source_status FROM vocabulary_test_sets WHERE id = ?", String.class, readingSetId);
        assertThat(sourceStatusAfterReattach).isEqualTo("ACTIVE");

        // 4. Another source (Listening) extracts same word ("reimburse") -> single vocabulary_items row, 2 links
        String listeningSourceId = "l-shared-" + suffix;
        var listeningRes = extractionService.extract(
                VocabularyExtractionService.SOURCE_LISTENING_UNIT,
                listeningSourceId,
                "Listening Shared " + suffix,
                List.of(new VocabularyExtractionService.ExtractedWord("reimburse", null, "Verb", "hoàn tiền", null, null, "Reimburse travel.")));
        createdVocabSetIds.add(listeningRes.setId());
        assertThat(listeningRes.reusedWords()).isEqualTo(1);
        assertThat(listeningRes.createdWords()).isZero();

        Integer linkCount = jdbc.queryForObject("""
                SELECT count(*)
                FROM vocabulary_set_words sw
                JOIN vocabulary_items w ON w.id = sw.word_id
                WHERE w.lemma = 'reimburse' AND sw.set_id IN (?, ?) AND sw.deleted_at IS NULL
                """, Integer.class, readingSetId, listeningRes.setId());
        assertThat(linkCount).isEqualTo(2);
    }

    @Test
    void mockImportWithSyncSubModulesDoesNotCreateDuplicateReadingOrListeningVocabSets() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String title = "Mock Vocab Sync Test " + suffix;
        var result = mockTestService.importMockTest(new MockTestImportRequest(
                "vol1",
                title,
                "MEDIUM",
                "Desc",
                120,
                "DRAFT",
                true,
                true,
                List.of(
                        new MockTestImportRequest.MockTestImportQuestionItem(
                                1, "PART_1", "Look at the picture.", null, null, "https://example.com/p1.mp3", null,
                                Map.of("A", "A", "B", "B", "C", "C", "D", "D"), null, "A",
                                null, "The technician is inspecting.", null, null,
                                List.of(Map.of("word", "inspect", "pos", "v", "meaning", "kiểm tra"))),
                        new MockTestImportRequest.MockTestImportQuestionItem(
                                7, "PART_2", "Where is the meeting?", null, null, "https://example.com/p2.mp3", null,
                                Map.of("A", "Room A", "B", "At 2pm", "C", "Yes"), null, "A",
                                null, "Where is the meeting?", null, null, List.of()),
                        new MockTestImportRequest.MockTestImportQuestionItem(
                                32, "PART_3", "What are they discussing?", null, null, "https://example.com/p3.mp3", null,
                                Map.of("A", "Budget", "B", "Travel", "C", "Hiring", "D", "Sales"), null, "A",
                                null, "Let's review the budget.", null, null, List.of()),
                        new MockTestImportRequest.MockTestImportQuestionItem(
                                71, "PART_4", "Who is the speaker?", null, null, "https://example.com/p4.mp3", null,
                                Map.of("A", "Manager", "B", "Client", "C", "Driver", "D", "Chef"), null, "A",
                                null, "Welcome to the annual conference.", null, null, List.of()),
                        new MockTestImportRequest.MockTestImportQuestionItem(
                                101, "PART_5", "We must ___ the contract.", null, null, null, null,
                                Map.of("A", "finalize", "B", "final", "C", "finally", "D", "finality"), null, "A",
                                null, null, null, null,
                                List.of(Map.of("word", "finalize", "pos", "v", "meaning", "hoàn tất"))),
                        new MockTestImportRequest.MockTestImportQuestionItem(
                                131, "PART_6", "Choose the best word.", "Dear team, please ___ attached.", null, null, null,
                                Map.of("A", "find", "B", "found", "C", "finding", "D", "finds"), null, "A",
                                null, null, null, null, List.of()),
                        new MockTestImportRequest.MockTestImportQuestionItem(
                                147, "PART_7", "What is the notice about?", "Office renovation starts Monday.", null, null, null,
                                Map.of("A", "Renovation", "B", "Holiday", "C", "Hiring", "D", "Merger"), null, "A",
                                null, null, null, null, List.of())
                ),
                List.of(Map.of("word", "budget", "pos", "n", "meaning", "ngân sách"))));
        int testId = result.test().id();
        createdMockTestIds.add(testId);

        List<String> mockSets = jdbc.queryForList(
                "SELECT id FROM vocabulary_test_sets WHERE source_type = ? AND source_id = ?",
                String.class, VocabularyExtractionService.SOURCE_MOCK_TEST, String.valueOf(testId));
        assertThat(mockSets).hasSize(1);
        createdVocabSetIds.addAll(mockSets);

        // No duplicate sets created for the synced Reading/Listening cards
        Integer syncedReadingVocabSets = jdbc.queryForObject(
                "SELECT count(*) FROM vocabulary_test_sets WHERE origin IN ('READING', 'LISTENING') AND title LIKE ?",
                Integer.class, "%" + title + "%");
        assertThat(syncedReadingVocabSets).isZero();

        // Clean up synced reading/listening cards created by importMockTest
        jdbc.update("DELETE FROM reading_exercise_cards WHERE title LIKE ?", title + "%");
        jdbc.update("DELETE FROM listening_dictation_cards WHERE title LIKE ?", title + "%");
    }

    @Test
    void listenerSwallowsExtractionErrorsWithoutThrowingAndDryRunDoesNotWrite() {
        // Malformed/blank sourceType event should never throw out of listener
        extractionEventListener.onVocabularyExtractionRequested(
                new VocabularyExtractionRequestedEvent(null, null, null, List.of(
                        new VocabularyExtractionService.ExtractedWord("harmless", null, "Adj", "vô hại", null, null, null))));

        int beforeSets = jdbc.queryForObject("SELECT count(*) FROM vocabulary_test_sets", Integer.class);
        var report = extractionService.backfillExistingSources(true);
        int afterSets = jdbc.queryForObject("SELECT count(*) FROM vocabulary_test_sets", Integer.class);
        assertThat(report.dryRun()).isTrue();
        assertThat(afterSets).isEqualTo(beforeSets);
    }

    @Test
    void linksExistingWordsToAnotherSourceAndIgnoresBlankDuplicateAndMissingIds() {
        var original = extractionService.extract(
                VocabularyExtractionService.SOURCE_READING_CARD,
                "existing-word-" + UUID.randomUUID().toString().substring(0, 8), "Original source",
                List.of(new VocabularyExtractionService.ExtractedWord("reusableword", null, "Noun",
                        "a reusable item", null, null, null)));
        createdVocabSetIds.add(original.setId());
        String wordId = jdbc.queryForObject(
                "SELECT word_id FROM vocabulary_set_words WHERE set_id = ?", String.class, original.setId());
        String secondSource = "existing-link-" + UUID.randomUUID().toString().substring(0, 8);

        var linked = extractionService.extractExistingWords(
                VocabularyExtractionService.SOURCE_LISTENING_CARD,
                secondSource,
                "Second source",
                java.util.Arrays.asList(wordId, " ", null, wordId, "missing-word"));

        createdVocabSetIds.add(linked.setId());
        assertThat(linked.createdSet()).isTrue();
        assertThat(linked.reusedWords()).isEqualTo(1);
        assertThat(linked.createdWords()).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM vocabulary_set_words WHERE set_id = ? AND word_id = ? AND deleted_at IS NULL",
                Integer.class, linked.setId(), wordId)).isEqualTo(1);
    }

    @Test
    void mockUpdateTitleUpdatesLinkedVocabSetUnlessNameLockedAndPosAliasesMatchSameWord() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        var created = mockTestService.createTest(new MockTestUpsertRequest(
                "vol1", "Mock Rename " + suffix, "MEDIUM", "Desc", 120, "DRAFT",
                List.of(Map.of("word", "auditor", "pos", "n.", "meaning", "kiểm toán viên"))));
        createdMockTestIds.add(created.id());

        String setId = jdbc.queryForObject(
                "SELECT id FROM vocabulary_test_sets WHERE source_type = ? AND source_id = ?",
                String.class, VocabularyExtractionService.SOURCE_MOCK_TEST, String.valueOf(created.id()));
        createdVocabSetIds.add(setId);

        // Update mock test title WITHOUT passing keyVocab
        mockTestService.updateTest(created.id(), new MockTestUpsertRequest(
                "vol1", "Mock Renamed V2 " + suffix, "MEDIUM", "Desc", 120, "DRAFT", List.of()));
        String updatedTitle = jdbc.queryForObject(
                "SELECT title FROM vocabulary_test_sets WHERE id = ?", String.class, setId);
        assertThat(updatedTitle).isEqualTo("[Mock] Mock Renamed V2 " + suffix);

        // Lock name -> subsequent rename does NOT overwrite title
        jdbc.update("UPDATE vocabulary_test_sets SET name_locked = TRUE WHERE id = ?", setId);
        mockTestService.updateTest(created.id(), new MockTestUpsertRequest(
                "vol1", "Mock Renamed V3 " + suffix, "MEDIUM", "Desc", 120, "DRAFT", List.of()));
        String lockedTitle = jdbc.queryForObject(
                "SELECT title FROM vocabulary_test_sets WHERE id = ?", String.class, setId);
        assertThat(lockedTitle).isEqualTo("[Mock] Mock Renamed V2 " + suffix);

        // POS alias ("Noun", "danh từ") matches existing "n." word via pos_norm
        var secondRes = extractionService.extract(
                VocabularyExtractionService.SOURCE_READING_CARD,
                "r-pos-" + suffix,
                "Reading POS Alias",
                List.of(new VocabularyExtractionService.ExtractedWord("auditor", null, "danh từ", "kiểm toán", null, null, null)));
        createdVocabSetIds.add(secondRes.setId());
        assertThat(secondRes.reusedWords()).isEqualTo(1);
        assertThat(secondRes.createdWords()).isZero();
    }

    @Test
    void concurrentExtractForSameSourceCreatesSingleVocabSet() throws Exception {
        String sourceId = "concurrent-" + UUID.randomUUID().toString().substring(0, 8);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<VocabularyExtractionService.ExtractionResult> task = () -> extractionService.extract(
                    VocabularyExtractionService.SOURCE_READING_CARD,
                    sourceId,
                    "Concurrent Reading",
                    List.of(new VocabularyExtractionService.ExtractedWord("synergy", null, "Noun", "hợp lực", null, null, null)));
            Future<VocabularyExtractionService.ExtractionResult> f1 = pool.submit(task);
            Future<VocabularyExtractionService.ExtractionResult> f2 = pool.submit(task);
            var r1 = f1.get();
            var r2 = f2.get();
            assertThat(r1.setId()).isEqualTo(r2.setId());
            createdVocabSetIds.add(r1.setId());
        }
        Integer setCount = jdbc.queryForObject(
                "SELECT count(*) FROM vocabulary_test_sets WHERE source_type = ? AND source_id = ? AND deleted_at IS NULL",
                Integer.class, VocabularyExtractionService.SOURCE_READING_CARD, sourceId);
        assertThat(setCount).isEqualTo(1);
    }
}

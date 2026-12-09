package com.toeic.ai.toeic_api.vocabulary;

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
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@Transactional
class VocabularyAdminIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private VocabularyAdminService adminService;

    @Autowired
    private VocabularyService vocabularyService;

    @Autowired
    private VocabularyExtractionService extractionService;

    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mockMvc;
    private UUID adminId;
    private UUID studentId;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
        adminId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO users (id, email, password_hash, full_name, role, status)
                VALUES (?, ?, 'unused', 'Admin User', 'ADMIN', 'ACTIVE'),
                       (?, ?, 'unused', 'Student User', 'STUDENT', 'ACTIVE')
                """, adminId, "admin-" + adminId + "@test.local", studentId, "student-" + studentId + "@test.local");
    }

    @Test
    void adminVocabularyEndpointsEnforce401And403AndAllowAdmin() throws Exception {
        mockMvc.perform(get("/api/admin/vocabulary/v2/sets")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin/vocabulary/words")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin/vocabulary/words/duplicates")).andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/admin/vocabulary/v2/sets")
                .with(user("student-" + studentId + "@test.local").roles("STUDENT")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/vocabulary/words/approve")
                .with(csrf())
                .with(user("student-" + studentId + "@test.local").roles("STUDENT"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"wordIds\":[\"w1\"]}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/vocabulary/extraction/backfill")
                .with(csrf())
                .with(user("student-" + studentId + "@test.local").roles("STUDENT")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/vocabulary/v2/sets")
                .with(user("admin-" + adminId + "@test.local").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());
    }

    @Test
    void approveSetWithExcludeAndPublishControlsStudentVisibility() {
        var ext = extractionService.extract(
                VocabularyExtractionService.SOURCE_READING_CARD,
                "r-app-" + UUID.randomUUID().toString().substring(0, 8),
                "Approve Flow",
                List.of(
                        new VocabularyExtractionService.ExtractedWord("alpha", null, "Noun", "an pha", null, null, null),
                        new VocabularyExtractionService.ExtractedWord("beta", null, "Noun", "be ta", null, null, null)
                ));
        List<String> wordIds = jdbc.queryForList(
                "SELECT word_id FROM vocabulary_set_words WHERE set_id = ? ORDER BY order_index",
                String.class, ext.setId());
        String w1 = wordIds.get(0);
        String w2 = wordIds.get(1);

        // Before approval: hidden from student
        assertThatThrownBy(() -> vocabularyService.getSetDetails(ext.setId(), studentId))
                .isInstanceOf(ResponseStatusException.class);

        // Approve set excluding w2, and publish
        var approveRes = adminService.approveSet(
                ext.setId(),
                new VocabularyAdminService.ApproveSetRequest(List.of(w2), true),
                adminId);
        assertThat(approveRes.approvedWordsCount()).isEqualTo(1);
        assertThat(approveRes.remainingDraftWordsCount()).isEqualTo(1);
        assertThat(approveRes.warning()).isNotBlank();

        // Student now sees set and w1, still does NOT see w2
        var details = vocabularyService.getSetDetails(ext.setId(), studentId);
        assertThat(details.words())
                .extracting(word -> java.util.Objects.requireNonNull(word).id()).containsExactly(w1);

        // Bulk approve w2 -> student now sees both
        var bulkRes = adminService.approveWords(List.of(w2), adminId);
        assertThat(bulkRes.successCount()).isEqualTo(1);
        assertThat(vocabularyService.getSetDetails(ext.setId(), studentId).words())
                .extracting(word -> java.util.Objects.requireNonNull(word).id())
                .containsExactlyInAnyOrder(w1, w2);
    }

    @Test
    void patchAutoSetLocksNameAndRejectsOriginMutationAndPatchWordConflictReturns409() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        var ext = extractionService.extract(
                VocabularyExtractionService.SOURCE_READING_CARD,
                "r-lock-" + suffix,
                "Original Reading",
                List.of(
                        new VocabularyExtractionService.ExtractedWord("gamma", null, "Noun", "ga ma", null, null, null),
                        new VocabularyExtractionService.ExtractedWord("delta", null, "Noun", "den ta", null, null, null)
                ));

        // Renaming auto set sets name_locked = true
        var patched = adminService.patchSet(
                ext.setId(),
                new VocabularyAdminService.PatchSetRequest("Custom Locked Name", null, null, null, null, null, null, null),
                adminId);
        assertThat(patched.nameLocked()).isTrue();
        assertThat(patched.title()).isEqualTo("Custom Locked Name");

        // Re-extract does NOT overwrite locked title
        extractionService.extract(
                VocabularyExtractionService.SOURCE_READING_CARD,
                "r-lock-" + suffix,
                "Changed Source Title",
                List.of(new VocabularyExtractionService.ExtractedWord("gamma", null, "Noun", "ga ma", null, null, null)));
        String titleAfterReExtract = jdbc.queryForObject(
                "SELECT title FROM vocabulary_test_sets WHERE id = ?", String.class, ext.setId());
        assertThat(titleAfterReExtract).isEqualTo("Custom Locked Name");

        // Changing origin on auto_generated set returns 400
        assertThatThrownBy(() -> adminService.patchSet(
                ext.setId(),
                new VocabularyAdminService.PatchSetRequest(null, null, null, "MANUAL", null, null, null, null),
                adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode().value())
                .isEqualTo(400);

        // Patching word to collide (lemma, pos_norm) returns 409
        List<String> wordIds = jdbc.queryForList(
                "SELECT word_id FROM vocabulary_set_words WHERE set_id = ? ORDER BY order_index",
                String.class, ext.setId());
        assertThatThrownBy(() -> adminService.patchWord(
                wordIds.get(1),
                new VocabularyAdminService.PatchWordRequest(null, null, "gamma", null, "n.", null, null, null, null, null, null, null),
                adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode().value())
                .isEqualTo(409);
    }

    @Test
    void mergeWordsResolvesProgressConflictsMovesAllReferencesAndUpdatesWordCounts() {
        String set1 = "mset1-" + UUID.randomUUID().toString().substring(0, 8);
        String set2 = "mset2-" + UUID.randomUUID().toString().substring(0, 8);
        vocabularyService.createSet(new VocabularyService.CreateSetRequest(set1, "Merge Set 1", "2026", "TEST", "PUBLISHED", null));
        vocabularyService.createSet(new VocabularyService.CreateSetRequest(set2, "Merge Set 2", "2026", "TEST", "PUBLISHED", null));

        String keepId = "w-keep-" + UUID.randomUUID().toString().substring(0, 8);
        String mergeId = "w-mrg-" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("""
                INSERT INTO vocabulary_items (id, set_id, word, lemma, part_of_speech, pos_norm, meaning, ipa, approval_status, edited_by_admin)
                VALUES (?, ?, 'mergeword', 'mergeword', 'Noun', 'noun', 'nghĩa giữ', '', 'APPROVED', false),
                       (?, ?, 'mergeword', 'mergeword', 'n.', 'noun', 'nghĩa bị gộp', '/mɜːdʒ/', 'DRAFT', true)
                """, keepId, set1, mergeId, set2);
        jdbc.update("INSERT INTO vocabulary_set_words (set_id, word_id, order_index) VALUES (?, ?, 0), (?, ?, 0)",
                set1, keepId, set2, mergeId);

        // Same student has progress on both words (mergeId has higher status MASTERED vs LEARNING)
        jdbc.update("""
                INSERT INTO user_vocabulary_progress (user_id, word_id, status, starred, review_count, srs_repetitions, correct_count, incorrect_count)
                VALUES (?, ?, 'LEARNING', false, 2, 1, 2, 1),
                       (?, ?, 'MASTERED', true, 5, 4, 5, 0)
                """, studentId, keepId, studentId, mergeId);

        // Learning events (both word_id and second_word_id)
        jdbc.update("""
                INSERT INTO vocabulary_learning_events (id, user_id, word_id, second_word_id, request_id, activity_type, question_type, student_answer, correct_answer, is_correct, response_time_ms)
                VALUES (gen_random_uuid(), ?, ?, ?, gen_random_uuid(), 'GAME', 'ENGLISH_TO_VIETNAMESE', 'a', 'a', true, 400)
                """, studentId, mergeId, mergeId);

        // Preview must NOT modify DB
        var preview = adminService.previewMerge(keepId, List.of(mergeId));
        assertThat(preview.progressConflicts()).isEqualTo(1);
        assertThat(preview.learningEventsToMove()).isEqualTo(1);
        assertThat(preview.secondWordEventsToMove()).isEqualTo(1);
        assertThat(preview.fieldsToFill()).containsEntry("ipa", "/mɜːdʒ/");
        assertThat(jdbc.queryForObject("SELECT deleted_at FROM vocabulary_items WHERE id = ?", java.sql.Timestamp.class, mergeId))
                .isNull();

        // Execute merge
        var result = adminService.mergeWords(keepId, List.of(mergeId), adminId);
        assertThat(result.progressConflictsResolved()).isEqualTo(1);

        // Progress merged: status = MASTERED, starred = true, counts summed (review=7, correct=7, incorrect=1)
        var mergedProg = jdbc.queryForMap(
                "SELECT status, starred, review_count, correct_count, incorrect_count FROM user_vocabulary_progress WHERE user_id = ? AND word_id = ?",
                studentId, keepId);
        assertThat(mergedProg.get("status")).isEqualTo("MASTERED");
        assertThat(mergedProg.get("starred")).isEqualTo(true);
        assertThat(mergedProg.get("review_count")).isEqualTo(7);
        assertThat(mergedProg.get("correct_count")).isEqualTo(7);
        assertThat(mergedProg.get("incorrect_count")).isEqualTo(1);

        // No rows left pointing to mergeId in progress or events
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_vocabulary_progress WHERE word_id = ?", Integer.class, mergeId)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM vocabulary_learning_events WHERE word_id = ? OR second_word_id = ?", Integer.class, mergeId, mergeId)).isZero();

        // keepId filled empty ipa and inherited edited_by_admin = true, and kept non-empty meaning
        var keepRow = jdbc.queryForMap("SELECT meaning, ipa, edited_by_admin FROM vocabulary_items WHERE id = ?", keepId);
        assertThat(keepRow.get("meaning")).isEqualTo("nghĩa giữ");
        assertThat(keepRow.get("ipa")).isEqualTo("/mɜːdʒ/");
        assertThat(keepRow.get("edited_by_admin")).isEqualTo(true);

        // mergeId soft-deleted with merged_into_id = keepId
        var mergeRow = jdbc.queryForMap("SELECT deleted_at, merged_into_id FROM vocabulary_items WHERE id = ?", mergeId);
        assertThat(mergeRow.get("deleted_at")).isNotNull();
        assertThat(mergeRow.get("merged_into_id")).isEqualTo(keepId);

        // word_count in set2 is still 1 (now pointing to keepId)
        assertThat(jdbc.queryForObject("SELECT word_count FROM vocabulary_test_sets WHERE id = ?", Integer.class, set2)).isEqualTo(1);
    }

    @Test
    void removeWordFromLastSetMakesItUnassignedAndBulkLimitOver500Returns400AndAdoptWorks() {
        var ext = extractionService.extract(
                VocabularyExtractionService.SOURCE_READING_CARD,
                "r-orp-" + UUID.randomUUID().toString().substring(0, 8),
                "Orphaned Adopt",
                List.of(new VocabularyExtractionService.ExtractedWord("orphanword", null, "Noun", "mồ côi", null, null, null)));
        String wordId = jdbc.queryForObject(
                "SELECT word_id FROM vocabulary_set_words WHERE set_id = ?", String.class, ext.setId());

        // Remove word from its only set -> set_id becomes NULL, word not deleted
        var removeRes = adminService.removeWordsFromSet(ext.setId(), List.of(wordId), adminId);
        assertThat(removeRes.successCount()).isEqualTo(1);
        var wRow = jdbc.queryForMap("SELECT set_id, deleted_at FROM vocabulary_items WHERE id = ?", wordId);
        assertThat(wRow.get("set_id")).isNull();
        assertThat(wRow.get("deleted_at")).isNull();

        // Mark orphaned & adopt -> becomes MANUAL, auto_generated = false, name_locked = true
        extractionService.markSourceOrphaned(VocabularyExtractionService.SOURCE_READING_CARD,
                jdbc.queryForObject("SELECT source_id FROM vocabulary_test_sets WHERE id = ?", String.class, ext.setId()));
        var adopted = adminService.adoptOrphanedSet(ext.setId(), adminId);
        assertThat(adopted.origin()).isEqualTo("MANUAL");
        assertThat(adopted.autoGenerated()).isFalse();
        assertThat(adopted.nameLocked()).isTrue();
        assertThat(adopted.sourceType()).isNull();

        // Bulk > 500 ids returns 400
        List<String> tooMany = new ArrayList<>();
        for (int i = 0; i < 501; i++) tooMany.add("id-" + i);
        assertThatThrownBy(() -> adminService.approveWords(tooMany, adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode().value())
                .isEqualTo(400);
    }

    @Test
    void listsWordsWithCombinedFiltersAndClampsPageParameters() {
        var result = adminService.listWords(" draft ", true, true, true,
                " set-filter ", " reading_card ", true, true, " keyword ", -4, 500);

        assertThat(result.page()).isZero();
        assertThat(result.size()).isEqualTo(100);
        assertThat(result.totalPages()).isEqualTo(1);
        assertThat(result.items()).isEmpty();
    }

    @Test
    void listWordIdsCombinesFiltersAndPatchWordNormalizesEditableFields() {
        var extracted = extractionService.extract(
                VocabularyExtractionService.SOURCE_READING_CARD,
                "ids-patch-" + UUID.randomUUID().toString().substring(0, 8), "IDs and patch",
                List.of(
                        new VocabularyExtractionService.ExtractedWord("adaptable", null, "Adjective", "able to adapt", null, null, null),
                        new VocabularyExtractionService.ExtractedWord("adaptation", null, "Noun", "a change", null, null, null)));
        List<String> ids = jdbc.queryForList(
                "SELECT word_id FROM vocabulary_set_words WHERE set_id = ? ORDER BY order_index",
                String.class, extracted.setId());

        var all = adminService.listWordIds(null, null, null, null, null, null, null, null, null);
        assertThat(all.wordIds()).containsAll(ids);
        var filtered = adminService.listWordIds(" draft ", true, true, true, extracted.setId(), " reading ",
                false, false, " ADAPT ");
        assertThat(filtered.wordIds()).containsExactlyInAnyOrderElementsOf(ids);
        assertThat(filtered.totalMatched()).isEqualTo(2);
        assertThat(filtered.truncated()).isFalse();

        var patched = adminService.patchWord(ids.get(0), new VocabularyAdminService.PatchWordRequest(
                null, null, "  Adaptable Pro  ", "  /ə/ ", " adjective ", "  able to change  ",
                "  This is adaptable. ", "  Điều chỉnh được.  ", " b2 ", " https://audio.test/a.mp3 ",
                " us ", "  adapt; adapts  "), adminId);
        assertThat(patched.word()).isEqualTo("Adaptable Pro");
        assertThat(patched.meaning()).isEqualTo("able to change");
        assertThat(jdbc.queryForMap("SELECT lemma, pos_norm, level, audio_region FROM vocabulary_items WHERE id = ?", ids.get(0)))
                .containsEntry("lemma", "adaptable pro")
                .containsEntry("pos_norm", "adjective")
                .containsEntry("level", "B2")
                .containsEntry("audio_region", "US");
    }

    @Test
    void patchWordRejectsInvalidRequestIdStatusAndMissingWords() {
        var valid = new VocabularyAdminService.PatchWordRequest(null, null, null, null, null, null, null, null, null, null, null, null);
        assertThatThrownBy(() -> adminService.patchWord("absent", valid, adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode().value()).isEqualTo(404);
        assertThatThrownBy(() -> adminService.patchWord("some-id", null, adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode().value()).isEqualTo(400);
        assertThatThrownBy(() -> adminService.patchWord("some-id", new VocabularyAdminService.PatchWordRequest(
                "different-id", null, null, null, null, null, null, null, null, null, null, null), adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode().value()).isEqualTo(400);
    }

    @Test
    void patchSetNormalizesAllowedStatusesAndRejectsUnknownStatus() {
        String setId = "status-" + UUID.randomUUID().toString().substring(0, 8);
        vocabularyService.createSet(new VocabularyService.CreateSetRequest(
                setId, "Status set", "2026", "MANUAL", "DRAFT", null));

        assertThat(adminService.patchSet(setId,
                new VocabularyAdminService.PatchSetRequest(null, " published ", null, null, null, null, null, null), adminId)
                .status()).isEqualTo("PUBLISHED");
        assertThat(adminService.patchSet(setId,
                new VocabularyAdminService.PatchSetRequest(null, "archived", null, null, null, null, null, null), adminId)
                .status()).isEqualTo("ARCHIVED");
        assertThatThrownBy(() -> adminService.patchSet(setId,
                new VocabularyAdminService.PatchSetRequest(null, "paused", null, null, null, null, null, null), adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode().value()).isEqualTo(400);
    }

    @Test
    void listsSetsWithNormalizedAndIgnoredOriginFilters() {
        var result = adminService.listSets(java.util.Arrays.asList(null, "ALL", "  ", " IMPORT "),
                " draft ", " active ", false, " example ", false, -2, 500);

        assertThat(result.page()).isZero();
        assertThat(result.size()).isEqualTo(100);
        assertThat(result.totalPages()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void addsWordsToSetAndReportsSkippedAndMissingWords() {
        var extraction = extractionService.extract(
                VocabularyExtractionService.SOURCE_READING_CARD,
                "r-add-" + UUID.randomUUID().toString().substring(0, 8), "Add words",
                List.of(new VocabularyExtractionService.ExtractedWord("transferable", null, "Adjective",
                        "can be transferred", null, null, null)));
        String wordId = jdbc.queryForObject(
                "SELECT word_id FROM vocabulary_set_words WHERE set_id = ?", String.class, extraction.setId());
        String targetSet = "add-" + UUID.randomUUID().toString().substring(0, 8);
        vocabularyService.createSet(new VocabularyService.CreateSetRequest(
                targetSet, "Target Set", "2026", "TEST", "PUBLISHED", null));

        var first = adminService.addWordsToSet(targetSet, List.of(wordId, "missing-word"), adminId);
        var second = adminService.addWordsToSet(targetSet, List.of(wordId), adminId);

        assertThat(first.successCount()).isEqualTo(1);
        assertThat(first.failedCount()).isEqualTo(1);
        assertThat(second.skippedCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT word_count FROM vocabulary_test_sets WHERE id = ?", Integer.class, targetSet)).isEqualTo(1);
    }

    @Test
    void rejectsDraftWordsAndReportsUnknownIds() {
        var extraction = extractionService.extract(
                VocabularyExtractionService.SOURCE_READING_CARD,
                "r-reject-" + UUID.randomUUID().toString().substring(0, 8), "Reject words",
                List.of(new VocabularyExtractionService.ExtractedWord("rejectable", null, "Noun",
                        "a test item", null, null, null)));
        String wordId = jdbc.queryForObject(
                "SELECT word_id FROM vocabulary_set_words WHERE set_id = ?", String.class, extraction.setId());

        var result = adminService.rejectWords(List.of(wordId, "missing-word"), adminId);

        assertThat(result.successCount()).isEqualTo(1);
        assertThat(result.failedCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT deleted_at FROM vocabulary_items WHERE id = ?", java.sql.Timestamp.class, wordId)).isNotNull();
    }

    @Test
    void mergedWordIdResolvesToKeepIdForStudentAndAdminAndRestoreReturns409() {
        String setId = "mres-" + UUID.randomUUID().toString().substring(0, 8);
        vocabularyService.createSet(new VocabularyService.CreateSetRequest(setId, "Resolve Set", "2026", "TEST", "PUBLISHED", null));
        String keepId = "w-rk-" + UUID.randomUUID().toString().substring(0, 8);
        String mergeId = "w-rm-" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("""
                INSERT INTO vocabulary_items (id, set_id, word, lemma, part_of_speech, pos_norm, meaning, approval_status)
                VALUES (?, ?, 'comply', 'comply', 'Verb', 'verb', 'tuân thủ', 'APPROVED'),
                       (?, ?, 'comply', 'comply', 'v.', 'verb', 'tuân theo', 'DRAFT')
                """, keepId, setId, mergeId, setId);
        jdbc.update("INSERT INTO vocabulary_set_words (set_id, word_id, order_index) VALUES (?, ?, 0), (?, ?, 1)",
                setId, keepId, setId, mergeId);

        // Seed a game session & question containing mergeId in word_id and option_word_ids
        UUID sessionId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO vocabulary_game_sessions (id, user_id, set_id, game_type, total_questions)
                VALUES (?, ?, ?, 'SENTENCE', 1)
                """, sessionId, studentId, setId);
        jdbc.update("""
                INSERT INTO vocabulary_game_session_questions (session_id, question_index, word_id, option_word_ids)
                VALUES (?, 0, ?, ARRAY[?, ?, 'opt-a', 'opt-b'])
                """, sessionId, mergeId, keepId, mergeId);

        adminService.mergeWords(keepId, List.of(mergeId), adminId);

        // Verify option_word_ids and word_id in vocabulary_game_session_questions replaced mergeId -> keepId
        String qWordId = jdbc.queryForObject(
                "SELECT word_id FROM vocabulary_game_session_questions WHERE session_id = ? AND question_index = 0",
                String.class, sessionId);
        assertThat(qWordId).isEqualTo(keepId);
        Integer remainingMergeInOptions = jdbc.queryForObject(
                "SELECT count(*) FROM vocabulary_game_session_questions WHERE session_id = ? AND ? = ANY(option_word_ids)",
                Integer.class, sessionId, mergeId);
        assertThat(remainingMergeInOptions).isZero();

        // Student star, status, and recordAnswer using old mergeId resolve to keepId
        vocabularyService.toggleStar(mergeId, studentId);
        vocabularyService.updateWordStatus(mergeId, "MASTERED", studentId);
        var answerRes = vocabularyService.recordAnswer(studentId, new VocabularyService.RecordVocabularyAnswerRequest(
                UUID.randomUUID(), mergeId, "PRACTICE", "ENGLISH_TO_VIETNAMESE",
                "tuân thủ", null, 500, null, null));
        assertThat(answerRes.correct()).isTrue();

        Integer keepProgressCount = jdbc.queryForObject(
                "SELECT count(*) FROM user_vocabulary_progress WHERE user_id = ? AND word_id = ? AND starred = true",
                Integer.class, studentId, keepId);
        assertThat(keepProgressCount).isEqualTo(1);

        // Admin getWordDetail(mergeId) resolves to keepId
        assertThat(adminService.getWordDetail(mergeId).word().id()).isEqualTo(keepId);

        // Restoring merged word returns 409 Conflict
        assertThatThrownBy(() -> adminService.restoreWord(mergeId, adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode().value())
                .isEqualTo(409);
    }

    @Test
    void trashAndRestoreSetPreservesIndividuallyRemovedLinksAndSyncsWordCount() throws Exception {
        String setId = "tr-" + UUID.randomUUID().toString().substring(0, 8);
        vocabularyService.createSet(new VocabularyService.CreateSetRequest(setId, "Trash Set", "2026", "TEST", "PUBLISHED", null));
        var w1 = vocabularyService.addWord(setId, new VocabularyService.CreateWordRequest(
                null, "invoice", null, "Noun", "hóa đơn", "EDITOR", false, "", "", "B1",
                null, null, null, null, null, null, null, null));
        vocabularyService.addWord(setId, new VocabularyService.CreateWordRequest(
                null, "receipt", null, "Noun", "biên nhận", "EDITOR", false, "", "", "B1",
                null, null, null, null, null, null, null, null));

        // Remove w1 individually immediately before deleting set (no timestamp manipulation)
        adminService.removeWordsFromSet(setId, List.of(w1.id()), adminId);

        vocabularyService.deleteSet(setId);
        assertThat(adminService.listTrashSets("Trash Set", 0, 20).items())
                .extracting(set -> java.util.Objects.requireNonNull(set).id())
                .contains(setId);

        var restoreRes = adminService.restoreSet(setId, adminId);
        assertThat(restoreRes.restoredLinksCount()).isEqualTo(1);
        assertThat(restoreRes.wordCount()).isEqualTo(1);

        // Soft delete w1 and restore it from word trash
        vocabularyService.deleteWord(w1.id());
        assertThat(adminService.listTrashWords("invoice", 0, 20).items())
                .extracting(word -> java.util.Objects.requireNonNull(word).id())
                .contains(w1.id());
        adminService.restoreWord(w1.id(), adminId);
        assertThat(jdbc.queryForObject("SELECT deleted_at FROM vocabulary_items WHERE id = ?", java.sql.Timestamp.class, w1.id()))
                .isNull();

        // Audit log recorded admin actions
        Integer auditCount = jdbc.queryForObject(
                "SELECT count(*) FROM audit_logs WHERE user_id = ? AND entity_type = 'VOCABULARY'",
                Integer.class, adminId);
        assertThat(auditCount).isGreaterThanOrEqualTo(2);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void mergeFailureMidTransactionRollsBackCleanly() {
        UUID txStudentId = UUID.randomUUID();
        String setId = "rb-" + UUID.randomUUID().toString().substring(0, 8);
        String keepId = "w-rbk-" + UUID.randomUUID().toString().substring(0, 8);
        String mergeId = "w-rbm-" + UUID.randomUUID().toString().substring(0, 8);
        try {
            jdbc.update("""
                    INSERT INTO users (id, email, password_hash, full_name, role, status)
                    VALUES (?, ?, 'unused', 'Rollback Student', 'STUDENT', 'ACTIVE')
                    """, txStudentId, "rb-" + txStudentId + "@test.local");
            vocabularyService.createSet(new VocabularyService.CreateSetRequest(setId, "Rollback Set", "2026", "TEST", "PUBLISHED", null));
            jdbc.update("""
                    INSERT INTO vocabulary_items (id, set_id, word, lemma, part_of_speech, pos_norm, meaning, approval_status, edited_by_admin)
                    VALUES (?, ?, 'refund', 'refund', 'Noun', 'noun', 'hoàn tiền', 'APPROVED', true),
                           (?, ?, 'refund', 'refund', 'n.', 'noun', 'trả lại', 'DRAFT', false)
                    """, keepId, setId, mergeId, setId);
            jdbc.update("INSERT INTO vocabulary_set_words (set_id, word_id, order_index) VALUES (?, ?, 0), (?, ?, 1)",
                    setId, keepId, setId, mergeId);
            jdbc.update("""
                    INSERT INTO user_vocabulary_progress (user_id, word_id, status, review_count, correct_count, incorrect_count)
                    VALUES (?, ?, 'LEARNING', 3, 2, 1)
                    """, txStudentId, mergeId);

            // Verify duplicate scan picks keepId (edited_by_admin + APPROVED)
            var dupScan = adminService.findDuplicates();
            var refundGroup = dupScan.exactDuplicates().stream()
                    .filter(g -> g.groupKey().equals("refund|noun"))
                    .findFirst()
                    .orElseThrow();
            assertThat(refundGroup.recommendedKeepId()).isEqualTo(keepId);

            // Force failure mid-transaction during merge
            jdbc.execute("""
                    CREATE OR REPLACE FUNCTION fail_on_merge_update_test() RETURNS trigger AS $$
                    BEGIN
                        IF NEW.merged_into_id IS NOT NULL THEN
                            RAISE EXCEPTION 'Simulated mid-merge failure';
                        END IF;
                        RETURN NEW;
                    END;
                    $$ LANGUAGE plpgsql;
                    """);
            jdbc.execute("""
                    CREATE TRIGGER trg_fail_merge_test
                    BEFORE UPDATE ON vocabulary_items
                    FOR EACH ROW EXECUTE FUNCTION fail_on_merge_update_test();
                    """);

            assertThatThrownBy(() -> adminService.mergeWords(keepId, List.of(mergeId), null))
                    .isInstanceOf(Exception.class);

            // Verify progress was NOT moved because mergeWords transaction rolled back
            Integer progressStillOnMergeId = jdbc.queryForObject(
                    "SELECT count(*) FROM user_vocabulary_progress WHERE user_id = ? AND word_id = ?",
                    Integer.class, txStudentId, mergeId);
            assertThat(progressStillOnMergeId).isEqualTo(1);
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS trg_fail_merge_test ON vocabulary_items");
            jdbc.execute("DROP FUNCTION IF EXISTS fail_on_merge_update_test()");
            jdbc.update("DELETE FROM user_vocabulary_progress WHERE user_id = ?", txStudentId);
            jdbc.update("DELETE FROM vocabulary_set_words WHERE set_id = ?", setId);
            jdbc.update("DELETE FROM vocabulary_items WHERE id IN (?, ?)", keepId, mergeId);
            jdbc.update("DELETE FROM vocabulary_test_sets WHERE id = ?", setId);
            jdbc.update("DELETE FROM users WHERE id = ?", txStudentId);
        }
    }

    @Test
    void backfillApplyIsIdempotentAcrossTwoRuns() {
        extractionService.backfillExistingSources(false, 50, 0);
        int setsAfterRun1 = jdbc.queryForObject("SELECT count(*) FROM vocabulary_test_sets", Integer.class);
        int wordsAfterRun1 = jdbc.queryForObject("SELECT count(*) FROM vocabulary_items", Integer.class);
        var r2 = extractionService.backfillExistingSources(false, 50, 0);
        int setsAfterRun2 = jdbc.queryForObject("SELECT count(*) FROM vocabulary_test_sets", Integer.class);
        int wordsAfterRun2 = jdbc.queryForObject("SELECT count(*) FROM vocabulary_items", Integer.class);
        assertThat(r2.newWordsCount()).isZero();
        assertThat(setsAfterRun2).isEqualTo(setsAfterRun1);
        assertThat(wordsAfterRun2).isEqualTo(wordsAfterRun1);
    }
}

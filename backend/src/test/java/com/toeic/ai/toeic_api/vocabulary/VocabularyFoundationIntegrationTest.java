package com.toeic.ai.toeic_api.vocabulary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.toeic.ai.toeic_api.grammar.GrammarService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@Transactional
class VocabularyFoundationIntegrationTest {

    @Autowired
    private VocabularyService vocabularyService;

    @Autowired
    private GrammarService grammarService;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID studentId;

    @BeforeEach
    void setUp() {
        studentId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO users (id, email, password_hash, full_name, role, status)
                VALUES (?, ?, 'unused', 'Foundation test student', 'STUDENT', 'ACTIVE')
                """, studentId, studentId + "@example.test");
    }

    @Test
    void draftWordAndFutureReleaseSetAreHiddenFromStudents() {
        String publishedSetId = "test-pub-" + UUID.randomUUID().toString().substring(0, 8);
        String futureSetId = "test-fut-" + UUID.randomUUID().toString().substring(0, 8);
        String approvedWordId = "w-app-" + UUID.randomUUID().toString().substring(0, 8);
        String draftWordId = "w-dft-" + UUID.randomUUID().toString().substring(0, 8);

        jdbc.update("""
                INSERT INTO vocabulary_test_sets (id, title, year, category, word_count, status, release_at)
                VALUES (?, 'Published Set', '2026', 'TEST', 2, 'PUBLISHED', now() - interval '1 hour')
                """, publishedSetId);
        jdbc.update("""
                INSERT INTO vocabulary_test_sets (id, title, year, category, word_count, status, release_at)
                VALUES (?, 'Future Set', '2026', 'TEST', 0, 'PUBLISHED', now() + interval '2 days')
                """, futureSetId);

        jdbc.update("""
                INSERT INTO vocabulary_items (id, set_id, word, lemma, part_of_speech, meaning, approval_status)
                VALUES (?, ?, 'revenue', 'revenue', 'Noun', 'doanh thu', 'APPROVED')
                """, approvedWordId, publishedSetId);
        jdbc.update("""
                INSERT INTO vocabulary_items (id, set_id, word, lemma, part_of_speech, meaning, approval_status)
                VALUES (?, ?, 'quarterly', 'quarterly', 'Adverb', 'hàng quý', 'DRAFT')
                """, draftWordId, publishedSetId);
        jdbc.update("""
                INSERT INTO vocabulary_set_words (set_id, word_id, order_index)
                VALUES (?, ?, 0), (?, ?, 1)
                """, publishedSetId, approvedWordId, publishedSetId, draftWordId);

        // Student sees only PUBLISHED & released set, and only APPROVED word
        List<VocabularyService.VocabularyTestSet> studentSummaries = vocabularyService.listSetSummaries("TEST");
        assertThat(studentSummaries).extracting(set -> java.util.Objects.requireNonNull(set).id())
                .contains(publishedSetId)
                .doesNotContain(futureSetId);

        VocabularyService.VocabularyTestSet pubSummary = studentSummaries.stream()
                .filter(s -> s.id().equals(publishedSetId))
                .findFirst()
                .orElseThrow();
        assertThat(pubSummary.wordCount()).isEqualTo(1);

        VocabularyService.VocabularyTestSet studentDetails = vocabularyService.getSetDetails(publishedSetId, studentId);
        assertThat(studentDetails.words()).extracting(word -> java.util.Objects.requireNonNull(word).id())
                .containsExactly(approvedWordId);

        assertThatThrownBy(() -> vocabularyService.getSetDetails(futureSetId, studentId))
                .isInstanceOf(ResponseStatusException.class);

        // Record answer on DRAFT word must fail for student
        assertThatThrownBy(() -> vocabularyService.recordAnswer(
                studentId,
                new VocabularyService.RecordVocabularyAnswerRequest(
                        UUID.randomUUID(), draftWordId, "PRACTICE", "ENGLISH_TO_VIETNAMESE",
                        "hàng quý", null, 500, null, null)))
                .isInstanceOf(ResponseStatusException.class);

        // Admin sees both sets and both words
        VocabularyService.VocabularyTestSet adminDetails = vocabularyService.getSetDetails(publishedSetId, studentId, true);
        assertThat(adminDetails.words()).extracting(word -> java.util.Objects.requireNonNull(word).id())
                .containsExactlyInAnyOrder(approvedWordId, draftWordId);
    }

    @Test
    void deletingSetsPreservesSharedWordAndMovesToUnassignedWhenLastSetDeleted() {
        String set1 = "test-s1-" + UUID.randomUUID().toString().substring(0, 8);
        String set2 = "test-s2-" + UUID.randomUUID().toString().substring(0, 8);
        vocabularyService.createSet(new VocabularyService.CreateSetRequest(set1, "Set 1", "2026", "TEST", "PUBLISHED", null));
        vocabularyService.createSet(new VocabularyService.CreateSetRequest(set2, "Set 2", "2026", "TEST", "PUBLISHED", null));

        VocabularyService.VocabularyWord created = vocabularyService.addWord(set1, new VocabularyService.CreateWordRequest(
                null, "allocate", "/ˈæləkeɪt/", "Verb", "phân bổ", "EDITOR", false,
                "We allocate funds.", "Chúng tôi phân bổ quỹ.", "B2", null, null, null, null, null, null, null, null));

        // Adding same (lemma, pos) to set2 reuses the same wordId instead of creating duplicate
        VocabularyService.VocabularyWord reused = vocabularyService.addWord(set2, new VocabularyService.CreateWordRequest(
                null, "  Allocate ", "/ˈæləkeɪt/", "verb", "phân bổ", "EDITOR", false,
                "Allocate budget.", "", "B2", null, null, null, null, null, null, null, null));
        assertThat(reused.id()).isEqualTo(created.id());

        // Student records progress on this word
        VocabularyService.VocabularyAnswerResult answer = vocabularyService.recordAnswer(
                studentId,
                new VocabularyService.RecordVocabularyAnswerRequest(
                        UUID.randomUUID(), created.id(), "PRACTICE", "ENGLISH_TO_VIETNAMESE",
                        "sai", null, 800, null, null));
        assertThat(answer.correct()).isFalse();
        assertThat(vocabularyService.getWeakVocabularyWords(studentId, 50))
                .extracting(word -> java.util.Objects.requireNonNull(word).wordId())
                .contains(created.id());

        // Delete set1 -> word stays alive in set2, set_id moves to set2, word_count in set2 is 1
        vocabularyService.deleteSet(set1);
        String primarySetAfterFirstDelete = jdbc.queryForObject(
                "SELECT set_id FROM vocabulary_items WHERE id = ?", String.class, created.id());
        assertThat(primarySetAfterFirstDelete).isEqualTo(set2);
        assertThat(vocabularyService.getSetDetails(set2, studentId).wordCount()).isEqualTo(1);

        // Delete last set (set2) -> word becomes unassigned (set_id IS NULL, deleted_at IS NULL), progress intact
        vocabularyService.deleteSet(set2);
        Map<String, Object> wordRow = jdbc.queryForMap(
                "SELECT set_id, deleted_at FROM vocabulary_items WHERE id = ?", created.id());
        assertThat(wordRow.get("set_id")).isNull();
        assertThat(wordRow.get("deleted_at")).isNull();

        Integer progressCount = jdbc.queryForObject(
                "SELECT count(*) FROM user_vocabulary_progress WHERE user_id = ? AND word_id = ?",
                Integer.class, studentId, created.id());
        assertThat(progressCount).isEqualTo(1);
    }

    @Test
    void moveAndDeleteWordUpdatesWordCountCorrectly() {
        String set1 = "test-m1-" + UUID.randomUUID().toString().substring(0, 8);
        String set2 = "test-m2-" + UUID.randomUUID().toString().substring(0, 8);
        vocabularyService.createSet(new VocabularyService.CreateSetRequest(set1, "Move 1", "2026", "TEST", "PUBLISHED", null));
        vocabularyService.createSet(new VocabularyService.CreateSetRequest(set2, "Move 2", "2026", "TEST", "PUBLISHED", null));

        VocabularyService.VocabularyWord word = vocabularyService.addWord(set1, new VocabularyService.CreateWordRequest(
                null, "comply", "/kəmˈplaɪ/", "Verb", "tuân thủ", "EDITOR", false,
                "Comply with rules.", "", "B2", null, null, null, null, null, null, null, null));

        assertThat(vocabularyService.getSetDetails(set1, studentId, true).wordCount()).isEqualTo(1);
        assertThat(vocabularyService.getSetDetails(set2, studentId, true).wordCount()).isEqualTo(0);

        vocabularyService.moveWordToSet(word.id(), set1, set2);
        assertThat(vocabularyService.getSetDetails(set1, studentId, true).wordCount()).isEqualTo(0);
        assertThat(vocabularyService.getSetDetails(set2, studentId, true).wordCount()).isEqualTo(1);

        vocabularyService.deleteWord(word.id());
        assertThat(vocabularyService.getSetDetails(set2, studentId, true).wordCount()).isEqualTo(0);
        assertThat(jdbc.queryForObject("SELECT deleted_at FROM vocabulary_items WHERE id = ?", java.sql.Timestamp.class, word.id()))
                .isNotNull();
    }

    @Test
    void reusePriorityPrefersEditedByAdminThenApprovedThenOldest() {
        String baseSet = "test-prio-base-" + UUID.randomUUID().toString().substring(0, 8);
        String targetSet = "test-prio-tgt-" + UUID.randomUUID().toString().substring(0, 8);
        vocabularyService.createSet(new VocabularyService.CreateSetRequest(baseSet, "Base", "2026", "TEST", "PUBLISHED", null));
        vocabularyService.createSet(new VocabularyService.CreateSetRequest(targetSet, "Target", "2026", "TEST", "PUBLISHED", null));

        String draftOldId = "w-draft-old-" + UUID.randomUUID().toString().substring(0, 6);
        String approvedId = "w-app-mid-" + UUID.randomUUID().toString().substring(0, 6);
        String editedId = "w-edt-new-" + UUID.randomUUID().toString().substring(0, 6);

        jdbc.update("""
                INSERT INTO vocabulary_items (id, set_id, word, lemma, part_of_speech, pos_norm, meaning, approval_status, edited_by_admin, created_at)
                VALUES (?, ?, 'shipment', 'shipment', 'Noun', 'noun', 'lô hàng draft', 'DRAFT', false, now() - interval '3 days'),
                       (?, ?, 'shipment', 'shipment', 'Noun', 'noun', 'lô hàng approved', 'APPROVED', false, now() - interval '2 days'),
                       (?, ?, 'shipment', 'shipment', 'Noun', 'noun', 'lô hàng edited', 'DRAFT', true, now() - interval '1 day')
                """, draftOldId, baseSet, approvedId, baseSet, editedId, baseSet);

        VocabularyService.VocabularyWord picked = vocabularyService.addWord(targetSet, new VocabularyService.CreateWordRequest(
                null, "Shipment", "", "Noun", "lô hàng mới", "EDITOR", false,
                "", "", "B1", null, null, null, null, null, null, null, null));
        assertThat(picked.id()).isEqualTo(editedId);
    }

    @Test
    void orphanedPublishedSetRemainsVisibleToStudents() {
        String orphanSet = "test-orp-" + UUID.randomUUID().toString().substring(0, 8);
        String wordId = "w-orp-" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("""
                INSERT INTO vocabulary_test_sets (id, title, year, category, word_count, status, origin, source_type, source_id, source_status, auto_generated)
                VALUES (?, '[Reading] Orphaned', '2026', 'TEST', 1, 'PUBLISHED', 'READING', 'READING_CARD', 'r-missing', 'ORPHANED', true)
                """, orphanSet);
        jdbc.update("""
                INSERT INTO vocabulary_items (id, set_id, word, lemma, part_of_speech, meaning, approval_status)
                VALUES (?, ?, 'itinerary', 'itinerary', 'Noun', 'lịch trình', 'APPROVED')
                """, wordId, orphanSet);
        jdbc.update("INSERT INTO vocabulary_set_words (set_id, word_id, order_index) VALUES (?, ?, 0)", orphanSet, wordId);

        assertThat(vocabularyService.listSetSummaries("TEST"))
                .extracting(set -> java.util.Objects.requireNonNull(set).id())
                .contains(orphanSet);
        assertThat(vocabularyService.getSetDetails(orphanSet, studentId).words())
                .extracting(word -> java.util.Objects.requireNonNull(word).id())
                .containsExactly(wordId);
    }

    @Test
    void draftWordDoesNotLeakThroughGrammarForStudents() {
        String setId = "test-gset-" + UUID.randomUUID().toString().substring(0, 8);
        String draftSetId = "test-gdraft-" + UUID.randomUUID().toString().substring(0, 8);
        String topicId = "test-gtop-" + UUID.randomUUID().toString().substring(0, 8);
        String approvedWordId = "w-gapp-" + UUID.randomUUID().toString().substring(0, 8);
        String draftWordId = "w-gdft-" + UUID.randomUUID().toString().substring(0, 8);
        String unpublishedSetWordId = "w-gset-" + UUID.randomUUID().toString().substring(0, 8);

        jdbc.update("INSERT INTO vocabulary_test_sets (id, title, year, category, word_count, status) VALUES (?, 'G Set', '2026', 'TEST', 2, 'PUBLISHED')", setId);
        jdbc.update("INSERT INTO vocabulary_test_sets (id, title, year, category, word_count, status) VALUES (?, 'G Draft Set', '2026', 'TEST', 1, 'DRAFT')", draftSetId);
        jdbc.update("""
                INSERT INTO vocabulary_items (id, set_id, word, lemma, part_of_speech, meaning, approval_status)
                VALUES (?, ?, 'authorize', 'authorize', 'Verb', 'ủy quyền', 'APPROVED'),
                       (?, ?, 'authorization', 'authorization', 'Noun', 'sự ủy quyền', 'DRAFT'),
                       (?, ?, 'authoritative', 'authoritative', 'Adjective', 'có thẩm quyền', 'APPROVED')
                """, approvedWordId, setId, draftWordId, setId, unpublishedSetWordId, draftSetId);
        jdbc.update("""
                INSERT INTO grammar_topics (id, code, title, status, order_index)
                VALUES (?, 'G-TEST', 'Grammar Vocab Leak Check', 'PUBLISHED', 0)
                """, topicId);
        jdbc.update("""
                INSERT INTO grammar_topic_vocabulary_words (topic_id, vocabulary_item_id, part_of_speech, order_index)
                VALUES (?, ?, 'Verb', 0), (?, ?, 'Noun', 1), (?, ?, 'Adjective', 2)
                """, topicId, approvedWordId, topicId, draftWordId, topicId, unpublishedSetWordId);

        var studentTopic = grammarService.getTopic(topicId, studentId);
        assertThat(studentTopic.wordFamilyWords())
                .extracting(item -> String.valueOf(item.get("vocabularyItemId")))
                .containsExactly(approvedWordId);

        var adminTopic = grammarService.getTopic(topicId, studentId, true);
        assertThat(adminTopic.wordFamilyWords())
                .extracting(item -> String.valueOf(item.get("vocabularyItemId")))
                .containsExactlyInAnyOrder(approvedWordId, draftWordId, unpublishedSetWordId);
    }
}

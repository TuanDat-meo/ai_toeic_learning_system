package com.toeic.ai.toeic_api.vocabulary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.toeic.ai.toeic_api.audit.AuditLogService;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

class VocabularyAdminServiceTest {
    private JdbcTemplate jdbc;
    private VocabularyService vocabularyService;
    private VocabularyExtractionService extractionService;
    private VocabularyAdminService service;
    private final UUID adminId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        vocabularyService = mock(VocabularyService.class);
        extractionService = mock(VocabularyExtractionService.class);
        service = new VocabularyAdminService(jdbc, vocabularyService, extractionService);
        ReflectionTestUtils.setField(service, "auditLogService", mock(AuditLogService.class));
    }

    @Test
    void validatesMergeInputsAndComputesFieldsAndProgressInMergePreview() {
        assertThatThrownBy(() -> service.previewMerge(" ", List.of("w2")))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThatThrownBy(() -> service.previewMerge("w1", List.of("w1")))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        when(jdbc.queryForList(contains("FROM vocabulary_items WHERE id = ?"), eq("w-missing"))).thenReturn(List.of());
        assertThatThrownBy(() -> service.previewMerge("w-missing", List.of("w2")))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        Map<String, Object> keepRow = new HashMap<>();
        keepRow.put("id", "w1");
        keepRow.put("word", "invoice");
        keepRow.put("meaning", null);
        keepRow.put("ipa", "");
        keepRow.put("audio_url", null);
        keepRow.put("example", null);
        keepRow.put("example_meaning", null);
        keepRow.put("set_id", "s1");

        Map<String, Object> mergeRow = new HashMap<>();
        mergeRow.put("id", "w2");
        mergeRow.put("word", "invoice");
        mergeRow.put("meaning", "hoa don");
        mergeRow.put("ipa", "/ˈɪnvɔɪs/");
        mergeRow.put("audio_url", "https://cdn.example.com/a.mp3");
        mergeRow.put("example", "Send the invoice.");
        mergeRow.put("example_meaning", "Gui hoa don.");
        mergeRow.put("set_id", "s2");

        when(jdbc.queryForList(contains("FROM vocabulary_items WHERE id = ?"), eq("w1"))).thenReturn(List.of(keepRow));
        when(jdbc.queryForList(contains("FROM vocabulary_items WHERE id IN (?)"), eq("w2"))).thenReturn(List.of());
        assertThatThrownBy(() -> service.previewMerge("w1", List.of("w2")))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        when(jdbc.queryForList(contains("FROM vocabulary_items WHERE id IN (?)"), eq("w2"))).thenReturn(List.of(mergeRow));
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(1);
        when(jdbc.queryForList(contains("FROM user_vocabulary_progress"), any(Object[].class))).thenReturn(List.of());
        when(jdbc.queryForList(contains("FROM vocabulary_set_words"), any(Object[].class))).thenReturn(List.of());

        var preview = service.previewMerge("w1", List.of("w2"));
        assertThat(preview.fieldsToFill())
                .containsEntry("meaning", "hoa don")
                .containsEntry("ipa", "/ˈɪnvɔɪs/")
                .containsEntry("audioUrl", "https://cdn.example.com/a.mp3");
    }

    @Test
    void mergeWordsHandlesSensesRelationsGrammarLinksAndHigherProgress() {
        Map<String, Object> keepRow = Map.of("id", "w1", "word", "budget", "set_id", "s1");
        Map<String, Object> mergeRow = Map.of("id", "w2", "word", "budget", "meaning", "ngan sach", "set_id", "s2");

        when(jdbc.queryForList(contains("FROM vocabulary_items WHERE id = ?"), eq("w1"))).thenReturn(List.of(keepRow));
        when(jdbc.queryForList(contains("FROM vocabulary_items WHERE id IN (?)"), eq("w2"))).thenReturn(List.of(mergeRow));

        UUID userId = UUID.randomUUID();
        Map<String, Object> keepProg = new HashMap<>();
        keepProg.put("user_id", userId);
        keepProg.put("status", "LEARNING");
        keepProg.put("srs_repetitions", 1);
        keepProg.put("correct_count", 1);
        keepProg.put("last_reviewed_at", Timestamp.from(Instant.now().minusSeconds(100)));

        Map<String, Object> mergeProg = new HashMap<>();
        mergeProg.put("user_id", userId);
        mergeProg.put("status", "MASTERED");
        mergeProg.put("srs_repetitions", 5);
        mergeProg.put("correct_count", 5);
        mergeProg.put("last_reviewed_at", Timestamp.from(Instant.now()));

        when(jdbc.queryForList(contains("FROM user_vocabulary_progress"), eq("w1"))).thenReturn(List.of(keepProg));
        when(jdbc.queryForList(contains("FROM user_vocabulary_progress"), eq("w2"))).thenReturn(List.of(mergeProg));

        when(jdbc.queryForList(contains("FROM vocabulary_item_senses"), eq("w2")))
                .thenReturn(List.of(
                        Map.of("id", UUID.randomUUID(), "part_of_speech", "noun", "meaning", "ngan sach"),
                        Map.of("id", UUID.randomUUID(), "part_of_speech", "verb", "meaning", "du tru")));
        when(jdbc.queryForObject(contains("FROM vocabulary_item_senses"), eq(Integer.class),
                eq("w1"), eq("noun"), eq("ngan sach"))).thenReturn(1);
        when(jdbc.queryForObject(contains("FROM vocabulary_item_senses"), eq(Integer.class),
                eq("w1"), eq("verb"), eq("du tru"))).thenReturn(0);

        when(jdbc.queryForList(contains("FROM vocabulary_item_relations"), eq("w2"), eq("w2")))
                .thenReturn(List.of(
                        Map.of("source_word_id", "w2", "related_word_id", "w1", "relation_type", "SYNONYM"),
                        Map.of("source_word_id", "w2", "related_word_id", "w3", "relation_type", "SYNONYM")));

        when(jdbc.queryForList(contains("FROM grammar_topic_vocabulary_words"), eq("w2")))
                .thenReturn(List.of(Map.of("topic_id", "g1", "part_of_speech", "noun", "order_index", 1)));

        when(jdbc.queryForList(contains("FROM vocabulary_set_words"), eq("w2")))
                .thenReturn(List.of(Map.of("set_id", "s2", "order_index", 1, "context_sentence", "ctx")));

        var result = service.mergeWords("w1", List.of("w2"), adminId);
        assertThat(result.keepId()).isEqualTo("w1");
        assertThat(result.sensesMoved()).isEqualTo(1);
    }

    @Test
    void restoreAndAdoptRejectMissingRows() {
        when(jdbc.queryForList(contains("FROM vocabulary_test_sets"), eq("missing"))).thenReturn(List.of());
        assertThatThrownBy(() -> service.adoptOrphanedSet("missing", adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        when(jdbc.update(contains("UPDATE vocabulary_test_sets SET deleted_at = NULL"), eq("missing"))).thenReturn(0);
        assertThatThrownBy(() -> service.restoreSet("missing", adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        when(jdbc.update(contains("UPDATE vocabulary_items SET deleted_at = NULL"), eq("missing"))).thenReturn(0);
        assertThatThrownBy(() -> service.restoreWord("missing", adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        // patchWord guards: null req, id mismatch, not found, approvalStatus change, lemma+pos conflict
        assertThatThrownBy(() -> service.patchWord("w1", null, adminId)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.patchWord("w1",
                new VocabularyAdminService.PatchWordRequest("w2", null, null, null, null, null, null, null, null, null, null, null), adminId))
                .isInstanceOf(ResponseStatusException.class);
        when(jdbc.queryForList(contains("FROM vocabulary_items"), eq("w-nf"))).thenReturn(List.of());
        assertThatThrownBy(() -> service.patchWord("w-nf",
                new VocabularyAdminService.PatchWordRequest(null, "word", null, null, null, null, null, null, null, null, null, null), adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        Map<String, Object> curWord = new HashMap<>();
        curWord.put("id", "w1");
        curWord.put("word", "invoice");
        curWord.put("part_of_speech", "noun");
        curWord.put("meaning", "hoa don");
        curWord.put("approval_status", "DRAFT");
        when(jdbc.queryForList(contains("FROM vocabulary_items"), eq("w1"))).thenReturn(List.of(curWord));
        assertThatThrownBy(() -> service.patchWord("w1",
                new VocabularyAdminService.PatchWordRequest(null, null, null, null, null, null, null, null, null, null, null, "APPROVED"), adminId))
                .isInstanceOf(ResponseStatusException.class);
        when(jdbc.queryForList(contains("WHERE deleted_at IS NULL AND id <> ?"), eq(String.class), eq("w1"), eq("invoice"), anyString()))
                .thenReturn(List.of("w-dup"));
        assertThatThrownBy(() -> service.patchWord("w1",
                new VocabularyAdminService.PatchWordRequest(null, "invoice", null, null, null, null, null, null, null, null, null, null), adminId))
                .isInstanceOf(ResponseStatusException.class);
    }
}


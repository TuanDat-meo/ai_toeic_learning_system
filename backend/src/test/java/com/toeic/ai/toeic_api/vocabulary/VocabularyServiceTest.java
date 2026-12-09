package com.toeic.ai.toeic_api.vocabulary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;

class VocabularyServiceTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void createsAudioUrlForVocabularyWithOptionalParentheticalText() {
        assertThat(VocabularyService.vocabularyAudioUrl("", "according (to)"))
                .isEqualTo("/api/dictionary/audio?word=according+to");
    }

    @Test
    void doesNotCreateAudioUrlForUnsupportedPunctuation() {
        assertThat(VocabularyService.vocabularyAudioUrl("", "word/example")).isEmpty();
    }

    @Test
    void requiresAnExplicitVocabularySetInsteadOfUsingTheOldSampleSet() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        VocabularyService service = new VocabularyService(jdbc);

        assertThatThrownBy(() -> service.syncFromImportItem(mapper.valueToTree(Map.of(
                "word", "abundance",
                "meaning", "sự dồi dào"))))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Cần chọn bộ từ vựng đích");

        verifyNoInteractions(jdbc);
    }

    @Test
    void validatesQuickImportInputsAndSyncsValidRows() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        VocabularyService service = new VocabularyService(jdbc);

        assertThatThrownBy(() -> service.addWordsFromQuickImport(" ", List.of(Map.of("word", "a", "meaning", "b"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.addWordsFromQuickImport("set-01", List.of()))
                .isInstanceOf(IllegalArgumentException.class);

        List<Map<String, Object>> tooMany = new ArrayList<>();
        for (int i = 0; i < 5001; i++) tooMany.add(Map.of("word", "w" + i, "meaning", "m" + i));
        assertThatThrownBy(() -> service.addWordsFromQuickImport("set-01", tooMany))
                .isInstanceOf(IllegalArgumentException.class);

        when(jdbc.queryForObject(contains("FROM vocabulary_test_sets"), eq(Integer.class), eq("missing")))
                .thenReturn(0);
        assertThatThrownBy(() -> service.addWordsFromQuickImport("missing", List.of(Map.of("word", "a", "meaning", "b"))))
                .isInstanceOf(ResponseStatusException.class);

        when(jdbc.queryForObject(contains("FROM vocabulary_test_sets"), eq(Integer.class), eq("set-01")))
                .thenReturn(1);
        assertThatThrownBy(() -> service.addWordsFromQuickImport("set-01", List.of(Map.of("word", " ", "meaning", "b"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.addWordsFromQuickImport("set-01", List.of(Map.of("word", "a", "meaning", " "))))
                .isInstanceOf(IllegalArgumentException.class);

        when(jdbc.query(contains("FROM vocabulary_items"), ArgumentMatchers.<RowMapper<String>>any(), eq("set-01"), eq("agenda")))
                .thenReturn(List.of());
        service.addWordsFromQuickImport("set-01", List.of(Map.of("word", "agenda", "meaning", "chương trình nghị sự")));
        verify(jdbc).update(contains("INSERT INTO vocabulary_items"), any(Object[].class));
    }

    @Test
    void fillsMissingAudioUrlsForAllSetsOrSingleSet() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        VocabularyService service = new VocabularyService(jdbc);

        when(jdbc.query(contains("WHERE audio_url IS NULL"), ArgumentMatchers.<RowMapper<Object>>any()))
                .thenReturn(List.of());
        assertThat(service.fillMissingAudioUrls(null)).isZero();

        when(jdbc.query(contains("WHERE set_id = ?"), ArgumentMatchers.<RowMapper<Object>>any(), eq("set-01")))
                .thenAnswer(inv -> {
                    RowMapper<?> rm = inv.getArgument(1);
                    ResultSet rs1 = mock(ResultSet.class);
                    when(rs1.getString("id")).thenReturn("w-1");
                    when(rs1.getString("word")).thenReturn("contract");
                    ResultSet rs2 = mock(ResultSet.class);
                    when(rs2.getString("id")).thenReturn("w-2");
                    when(rs2.getString("word")).thenReturn("bad/word");
                    return List.of(rm.mapRow(rs1, 0), rm.mapRow(rs2, 1));
                });

        int updated = service.fillMissingAudioUrls("set-01");
        assertThat(updated).isEqualTo(1);
        verify(jdbc).batchUpdate(contains("UPDATE vocabulary_items SET audio_url = ?"), anyList());
    }

    @Test
    void togglesStarAndUpdatesWordStatusOnlyWhenUserPresent() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        VocabularyService service = new VocabularyService(jdbc);

        service.toggleStar("w-1", null);
        service.updateWordStatus("w-1", "MASTERED", null);
        verifyNoInteractions(jdbc);

        UUID userId = UUID.randomUUID();
        service.toggleStar("w-1", userId);
        service.updateWordStatus("w-1", "MASTERED", userId);
        verify(jdbc).update(contains("starred = NOT user_vocabulary_progress.starred"), eq(userId), eq("w-1"));
        verify(jdbc).update(contains("review_count = user_vocabulary_progress.review_count + 1"), eq(userId), eq("w-1"), eq("MASTERED"));
    }

    @Test
    void syncsImportedItemsAcrossSetIdFormatsTopicsAndSenses() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        VocabularyService service = new VocabularyService(jdbc);

        // null & blank -> no-op
        service.syncFromImportItem(null);
        service.syncFromImportItem(mapper.valueToTree(Map.of("word", " ", "meaning", "x")));

        // invalid senses array element -> 400
        assertThatThrownBy(() -> service.syncFromImportItem(mapper.valueToTree(Map.of(
                "word", "budget", "setId", "1", "senses", List.of("not-an-object")))))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.syncFromImportItem(mapper.valueToTree(Map.of(
                "word", "budget", "setId", "1", "senses", List.of(Map.of("partOfSpeech", "Noun", "meaning", ""))))))
                .isInstanceOf(ResponseStatusException.class);

        // Numeric setId, SET_ prefix, and ranges for category inference + senses array + existing word update
        when(jdbc.query(contains("FROM vocabulary_items"), ArgumentMatchers.<RowMapper<String>>any(), anyString(), anyString()))
                .thenReturn(List.of("existing-w"), List.of(), List.of(), List.of(), List.of());

        service.syncFromImportItem(mapper.valueToTree(Map.of(
                "word", "budget",
                "setId", "1",
                "category", "Corporate",
                "senses", List.of(Map.of("partOfSpeech", "Noun", "meaning", "ngân sách", "example", "Set a budget.")))));
        service.syncFromImportItem(mapper.valueToTree(Map.of("word", "audit", "meaning", "kiểm toán", "setId", "SET_05")));
        service.syncFromImportItem(mapper.valueToTree(Map.of("word", "shipment", "meaning", "lô hàng", "setId", "8")));
        service.syncFromImportItem(mapper.valueToTree(Map.of("word", "itinerary", "meaning", "lịch trình", "setId", "12")));
        service.syncFromImportItem(mapper.valueToTree(Map.of("word", "software", "meaning", "phần mềm", "setId", "18")));

        // Topic resolution: found set vs creating new set
        when(jdbc.query(contains("FROM vocabulary_test_sets"), ArgumentMatchers.<RowMapper<String>>any(),
                anyString(), anyString(), anyString(), anyString()))
                .thenReturn(List.of("set-existing"), List.of());
        service.syncFromImportItem(mapper.valueToTree(Map.of("word", "invoice", "meaning", "hóa đơn", "topic", "Finance")));
        service.syncFromImportItem(mapper.valueToTree(Map.of("word", "warranty", "meaning", "bảo hành", "topic", "New Topic")));

        verify(jdbc).update(contains("UPDATE vocabulary_items SET"), any(Object[].class));
        verify(jdbc).update(contains("ON CONFLICT (id) DO NOTHING"), eq("set-new-topic"), eq("Từ vựng: New Topic"), eq("New Topic"));
    }

    @Test
    void updatesWordWithDuplicateSenseMergingRelatedFormsAndValidationErrors() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        VocabularyService service = new VocabularyService(jdbc);

        // Invalid sense -> 400
        assertThatThrownBy(() -> service.updateWord("w-1", new VocabularyService.UpdateWordRequest(
                "budget", "", "", "", null, null, "", "", "", "", "", "", "", List.of(), null, null, null)))
                .isInstanceOf(ResponseStatusException.class);

        // Missing word -> 404
        when(jdbc.update(contains("UPDATE vocabulary_items SET"), any(Object[].class))).thenReturn(0);
        assertThatThrownBy(() -> service.updateWord("missing", new VocabularyService.UpdateWordRequest(
                "budget", "/b/", "Noun", "ngân sách", null, null, "ex", "vd", "B1", "", "US", "", "",
                List.of(), null, "WORD", "")))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");

        // Related forms validation errors (blank id, self-link, missing target, invalid relationType)
        when(jdbc.update(contains("UPDATE vocabulary_items SET"), any(Object[].class))).thenReturn(1);
        assertThatThrownBy(() -> service.updateWord("w-1", new VocabularyService.UpdateWordRequest(
                "budget", "/b/", "Noun", "ngân sách", null, null, "ex", "vd", "B1", "", "US", "", "",
                List.of(), List.of(new VocabularyService.VocabularyRelatedFormInput(" ", "WORD_FAMILY")), "WORD", "")))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.updateWord("w-1", new VocabularyService.UpdateWordRequest(
                "budget", "/b/", "Noun", "ngân sách", null, null, "ex", "vd", "B1", "", "US", "", "",
                List.of(), List.of(new VocabularyService.VocabularyRelatedFormInput("w-1", "WORD_FAMILY")), "WORD", "")))
                .isInstanceOf(ResponseStatusException.class);
        when(jdbc.queryForObject(contains("SELECT count(*) FROM vocabulary_items"), eq(Integer.class), eq("w-missing")))
                .thenReturn(0);
        assertThatThrownBy(() -> service.updateWord("w-1", new VocabularyService.UpdateWordRequest(
                "budget", "/b/", "Noun", "ngân sách", null, null, "ex", "vd", "B1", "", "US", "", "",
                List.of(), List.of(new VocabularyService.VocabularyRelatedFormInput("w-missing", "WORD_FAMILY")), "WORD", "")))
                .isInstanceOf(ResponseStatusException.class);
        when(jdbc.queryForObject(contains("SELECT count(*) FROM vocabulary_items"), eq(Integer.class), eq("w-2")))
                .thenReturn(1);
        assertThatThrownBy(() -> service.updateWord("w-1", new VocabularyService.UpdateWordRequest(
                "budget", "/b/", "Noun", "ngân sách", null, null, "ex", "vd", "B1", "", "US", "", "",
                List.of(), List.of(new VocabularyService.VocabularyRelatedFormInput("w-2", "INVALID_TYPE")), "WORD", "")))
                .isInstanceOf(ResponseStatusException.class);

        // Happy path: duplicate senses merged + related forms loaded + sense records deduplicated
        VocabularyService.VocabularyWord baseWord = new VocabularyService.VocabularyWord("w-1", "set-01", "budget", "/b/", "Noun", "ngân sách",
                "EDITOR", false, "ex", "vd", "B1", "/audio", "US", "", "WORD", "", false, "NEW", List.of(), List.of());
        when(jdbc.query(contains("FROM vocabulary_items WHERE id = ?"), ArgumentMatchers.<RowMapper<VocabularyService.VocabularyWord>>any(), eq("w-1")))
                .thenReturn(List.of(baseWord));
        doAnswer(inv -> {
            RowCallbackHandler handler = inv.getArgument(1);
            ResultSet rs = mock(ResultSet.class);
            when(rs.getString("vocabulary_item_id")).thenReturn("w-1");
            when(rs.getString("id")).thenReturn("s-1", "s-2");
            when(rs.getString("part_of_speech")).thenReturn("Noun");
            when(rs.getString("sub_category")).thenReturn("", "Finance");
            when(rs.getString("meaning")).thenReturn("ngân sách");
            when(rs.getString("example")).thenReturn("", "Plan a budget");
            when(rs.getString("example_meaning")).thenReturn("", "Lập ngân sách");
            when(rs.getString("synonyms")).thenReturn("fund", "fund, allowance");
            when(rs.getString("antonyms")).thenReturn("", "debt");
            when(rs.getString("definition_en")).thenReturn("", "financial plan");
            handler.processRow(rs);
            handler.processRow(rs);
            return null;
        }).when(jdbc).query(contains("FROM vocabulary_item_senses"), any(RowCallbackHandler.class), any(Object[].class));
        doAnswer(inv -> {
            RowCallbackHandler handler = inv.getArgument(1);
            ResultSet rs = mock(ResultSet.class);
            when(rs.getString("owner_id")).thenReturn("w-1");
            when(rs.getString("id")).thenReturn("w-2");
            when(rs.getString("word")).thenReturn("budgetary");
            when(rs.getString("part_of_speech")).thenReturn("Adjective");
            when(rs.getString("relation_type")).thenReturn("WORD_FAMILY");
            handler.processRow(rs);
            return null;
        }).when(jdbc).query(contains("FROM vocabulary_item_relations"), any(RowCallbackHandler.class), any(Object[].class));

        List<VocabularyService.VocabularySenseInput> duplicateSenses = List.of(
                new VocabularyService.VocabularySenseInput("Noun", "", "ngân sách", "", "", "fund", "", ""),
                new VocabularyService.VocabularySenseInput("Noun", "Finance", "ngân sách", "Plan a budget", "Lập ngân sách", "allowance", "debt", "financial plan"));
        VocabularyService.VocabularyWord updated = service.updateWord("w-1", new VocabularyService.UpdateWordRequest(
                "budget", "/b/", "Noun", "ngân sách", "EDITOR", true, "ex", "vd", "B1", "", "US", "", "",
                duplicateSenses, List.of(new VocabularyService.VocabularyRelatedFormInput("w-2", "")), "WORD", ""));

        assertThat(updated.senses()).hasSize(1);
        assertThat(updated.senses().getFirst().synonyms()).contains("fund", "allowance");
        assertThat(updated.relatedForms()).hasSize(1);
        assertThat(updated.relatedForms().getFirst().word()).isEqualTo("budgetary");
    }
}

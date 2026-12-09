package com.toeic.ai.toeic_api.vocabulary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;

import java.sql.ResultSet;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;

class VocabularyServiceTest {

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

        assertThatThrownBy(() -> service.syncFromImportItem(new ObjectMapper().valueToTree(Map.of(
                "word", "abundance",
                "meaning", "sự dồi dào"))))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Cần chọn bộ từ vựng đích");

        verifyNoInteractions(jdbc);
    }

    @Test
    void fillsOnlyMissingAudioUrlsThatCanBeBuiltFromAWord() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ResultSet valid = mock(ResultSet.class);
        ResultSet unsupported = mock(ResultSet.class);
        when(valid.getString("id")).thenReturn("word-1");
        when(valid.getString("word")).thenReturn("abundance");
        when(unsupported.getString("id")).thenReturn("word-2");
        when(unsupported.getString("word")).thenReturn("word/example");
        when(jdbc.query(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.<RowMapper<Object>>any())).thenAnswer(invocation -> {
                    RowMapper<Object> mapper = invocation.getArgument(1);
                    return java.util.List.of(mapper.mapRow(valid, 0), mapper.mapRow(unsupported, 1));
                });
        VocabularyService service = new VocabularyService(jdbc);

        int updated = service.fillMissingAudioUrls(null, "ALL");

        assertThat(updated).isEqualTo(1);
        verify(jdbc).batchUpdate(org.mockito.ArgumentMatchers.contains("UPDATE vocabulary_items"),
                org.mockito.ArgumentMatchers.<java.util.List<Object[]>>any());
    }

    @Test
    void filtersAudioBackfillBySetAndOriginAndSkipsUnsupportedTargets() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ResultSet unsupported = mock(ResultSet.class);
        when(unsupported.getString("id")).thenReturn("word-filtered");
        when(unsupported.getString("word")).thenReturn("word/example");
        when(jdbc.query(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.<RowMapper<Object>>any(), org.mockito.ArgumentMatchers.any(Object[].class)))
                .thenAnswer(invocation -> {
                    RowMapper<Object> mapper = invocation.getArgument(1);
                    return java.util.List.of(mapper.mapRow(unsupported, 0));
                });
        VocabularyService service = new VocabularyService(jdbc);

        int updated = service.fillMissingAudioUrls(" set-1 ", " import ");

        assertThat(updated).isZero();
        org.mockito.ArgumentCaptor<String> sql = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.ArgumentCaptor<Object[]> args = org.mockito.ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).query(sql.capture(), org.mockito.ArgumentMatchers.<RowMapper<Object>>any(), args.capture());
        assertThat(sql.getValue()).contains("sw.set_id = ?", "s.origin = ?");
        assertThat(args.getValue()).containsExactly("set-1", "IMPORT");
        verify(jdbc, org.mockito.Mockito.never()).batchUpdate(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.<java.util.List<Object[]>>any());
    }

    @Test
    void rejectsInvalidQuickImportBeforeDatabaseAccess() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        VocabularyService service = new VocabularyService(jdbc);

        assertThatThrownBy(() -> service.addWordsFromQuickImport(" ", java.util.List.of(Map.of())))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.addWordsFromQuickImport("set-1", java.util.List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(jdbc);
    }

    @Test
    void rejectsUnauthenticatedOrMalformedGameStartBeforeDatabaseAccess() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        VocabularyService service = new VocabularyService(jdbc);

        assertThatThrownBy(() -> service.startGameSession(null,
                new VocabularyService.StartVocabularyGameRequest("set-1", "FLASHCARD")))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode())
                .isEqualTo(org.springframework.http.HttpStatus.UNAUTHORIZED);
        assertThatThrownBy(() -> service.startGameSession(java.util.UUID.randomUUID(), null))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode())
                .isEqualTo(org.springframework.http.HttpStatus.BAD_REQUEST);
        assertThatThrownBy(() -> service.startGameSession(java.util.UUID.randomUUID(),
                new VocabularyService.StartVocabularyGameRequest("set-1", "SENTENCE", null,
                        "TIME_ATTACK", 45, 10)))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode())
                .isEqualTo(org.springframework.http.HttpStatus.BAD_REQUEST);
        assertThatThrownBy(() -> service.startGameSession(java.util.UUID.randomUUID(),
                new VocabularyService.StartVocabularyGameRequest("set-1", "FLASHCARD", null,
                        "CLASSIC", 60, 10)))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode())
                .isEqualTo(org.springframework.http.HttpStatus.BAD_REQUEST);
        assertThatThrownBy(() -> service.startGameSession(java.util.UUID.randomUUID(),
                new VocabularyService.StartVocabularyGameRequest("set-1", "FLASHCARD", null,
                        null, null, 0)))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode())
                .isEqualTo(org.springframework.http.HttpStatus.BAD_REQUEST);

        verifyNoInteractions(jdbc);
    }

    @Test
    void rejectsInvalidRequestedVocabularyDecksAndMissingMainDeck() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(org.mockito.ArgumentMatchers.contains("SELECT count(*)"),
                org.mockito.ArgumentMatchers.eq(Integer.class), org.mockito.ArgumentMatchers.eq("set-1")))
                .thenReturn(1);
        VocabularyService service = new VocabularyService(jdbc);
        var userId = java.util.UUID.randomUUID();

        assertThatThrownBy(() -> service.startGameSession(userId,
                new VocabularyService.StartVocabularyGameRequest("set-1", "FLASHCARD",
                        java.util.List.of("set-1", " "))))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode())
                .isEqualTo(org.springframework.http.HttpStatus.BAD_REQUEST);
        assertThatThrownBy(() -> service.startGameSession(userId,
                new VocabularyService.StartVocabularyGameRequest("set-1", "FLASHCARD",
                        java.util.List.of("set-2"))))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode())
                .isEqualTo(org.springframework.http.HttpStatus.BAD_REQUEST);
        assertThatThrownBy(() -> service.startGameSession(userId,
                new VocabularyService.StartVocabularyGameRequest("set-1", "FLASHCARD",
                        java.util.List.of("set-2", "set-1"))))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode())
                .isEqualTo(org.springframework.http.HttpStatus.BAD_REQUEST);

        verify(jdbc, org.mockito.Mockito.times(5)).queryForObject(
                org.mockito.ArgumentMatchers.contains("SELECT count(*)"),
                org.mockito.ArgumentMatchers.eq(Integer.class), org.mockito.ArgumentMatchers.anyString());
    }
}

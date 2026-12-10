package com.toeic.ai.toeic_api.vocabulary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class VocabularyExtractionServiceTest {
    private JdbcTemplate jdbc;
    private VocabularyExtractionService service;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        service = new VocabularyExtractionService(jdbc);
    }

    @Test
    void reExtractSourceSetMarksOrphanedWhenMissingAndRejectsInvalidStates() {
        service.markSourceOrphaned(null, "id-1");
        service.markSourceOrphaned("READING_CARD", " ");
        verify(jdbc, never()).update(anyString(), anyString(), anyString());

        when(jdbc.queryForList(contains("FROM vocabulary_test_sets"), eq("missing"))).thenReturn(List.of());
        assertThatThrownBy(() -> service.reExtractSourceSet("missing"))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        when(jdbc.queryForList(contains("FROM vocabulary_test_sets"), eq("manual")))
                .thenReturn(List.of(Map.of("id", "manual", "auto_generated", false)));
        assertThatThrownBy(() -> service.reExtractSourceSet("manual"))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        when(jdbc.queryForList(contains("FROM vocabulary_test_sets"), eq("orphaned")))
                .thenReturn(List.of(Map.of("id", "orphaned", "auto_generated", true,
                        "source_type", "READING_CARD", "source_id", "r-1", "source_status", "ORPHANED")));
        assertThatThrownBy(() -> service.reExtractSourceSet("orphaned"))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        stubSet("s-read", VocabularyExtractionService.SOURCE_READING_CARD, "r-1");
        when(jdbc.queryForList(contains("FROM reading_exercise_cards"), eq("r-1"))).thenReturn(List.of());
        assertThatThrownBy(() -> service.reExtractSourceSet("s-read"))
                .isInstanceOf(ResponseStatusException.class);
        verify(jdbc).update(contains("SET source_status = 'ORPHANED'"), eq("READING_CARD"), eq("r-1"));

        stubSet("s-lunit", VocabularyExtractionService.SOURCE_LISTENING_UNIT, "u-1");
        when(jdbc.queryForList(contains("FROM listening_part_units"), eq("u-1"))).thenReturn(List.of());
        assertThatThrownBy(() -> service.reExtractSourceSet("s-lunit"))
                .isInstanceOf(ResponseStatusException.class);
        verify(jdbc).update(contains("SET source_status = 'ORPHANED'"), eq("LISTENING_UNIT"), eq("u-1"));

        stubSet("s-lcard", VocabularyExtractionService.SOURCE_LISTENING_CARD, "c-1");
        when(jdbc.queryForList(contains("FROM listening_dictation_cards"), eq("c-1"))).thenReturn(List.of());
        assertThatThrownBy(() -> service.reExtractSourceSet("s-lcard"))
                .isInstanceOf(ResponseStatusException.class);

        stubSet("s-mock", VocabularyExtractionService.SOURCE_MOCK_TEST, "99");
        when(jdbc.queryForList(contains("FROM mock_test_items"), eq(99))).thenReturn(List.of());
        assertThatThrownBy(() -> service.reExtractSourceSet("s-mock"))
                .isInstanceOf(ResponseStatusException.class);

        stubSet("s-gram", VocabularyExtractionService.SOURCE_GRAMMAR_TOPIC, "g-1");
        when(jdbc.queryForList(contains("FROM grammar_topics"), eq("g-1"))).thenReturn(List.of());
        assertThatThrownBy(() -> service.reExtractSourceSet("s-gram"))
                .isInstanceOf(ResponseStatusException.class);

        stubSet("s-unk", "UNKNOWN_SOURCE", "x-1");
        assertThatThrownBy(() -> service.reExtractSourceSet("s-unk"))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    private void stubSet(String setId, String sourceType, String sourceId) {
        when(jdbc.queryForList(contains("FROM vocabulary_test_sets"), eq(setId)))
                .thenReturn(List.of(Map.of(
                        "id", setId,
                        "auto_generated", true,
                        "source_type", sourceType,
                        "source_id", sourceId,
                        "source_status", "ACTIVE")));
    }

    @Test
    void extractsReadingListeningUnitAndMapListJsonWithFallbacksAndMalformedInput() {
        String theoryJson = "{\"vocabList\":[\"invoice\", {\"word\":\"budget\",\"meaning\":\"ngan sach\"}]}";
        String sampleQuestionsJson = "[{\"question\":\"Pay the invoice\",\"vocabList\":[{\"term\":\"approve\",\"contextSentence\":\""
                + "x".repeat(1200) + "\"}]}]";
        var readingWords = service.extractFromReadingJson(theoryJson, sampleQuestionsJson);
        assertThat(readingWords).hasSize(3);
        assertThat(readingWords.stream().filter(w -> "approve".equals(w.word())).findFirst().orElseThrow().contextSentence())
                .hasSize(1000);

        // Malformed JSON logs warning and returns empty/partial without throwing
        assertThat(service.extractFromReadingJson("{bad-json", "{bad-json")).isEmpty();

        String vocabBagJson = "[{\"word\":\"schedule\"}]";
        String listeningQuestionsJson = "[{\"fullTranscript\":\"Check the schedule\",\"vocabList\":[\"confirm\", {\"word\":\"\"}]}]";
        var listeningWords = service.extractFromListeningUnitJson(vocabBagJson, listeningQuestionsJson);
        assertThat(listeningWords).hasSize(2);
        assertThat(service.extractFromListeningUnitJson("{bad", "{bad")).isEmpty();

        List<Map<String, Object>> mapList = new java.util.ArrayList<>();
        mapList.add(null);
        mapList.add(Map.of("word", "deadline", "meaningVi", "han chot"));
        mapList.add(Map.of("term", "vendor", "definition", "nha cung cap"));
        var mapped = service.extractFromMapList(mapList, "Default ctx");
        assertThat(mapped).hasSize(2);
        assertThat(service.extractFromMapList(null, "ctx")).isEmpty();
    }
}

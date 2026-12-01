package com.toeic.ai.toeic_api.vocabulary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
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
}

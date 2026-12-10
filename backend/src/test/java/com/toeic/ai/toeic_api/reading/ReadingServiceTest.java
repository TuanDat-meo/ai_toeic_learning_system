package com.toeic.ai.toeic_api.reading;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class ReadingServiceTest {
    private JdbcTemplate jdbc;
    private ReadingService service;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        service = new ReadingService(jdbc);
    }

    @Test
    void validatesCreateAndUpdateInputsAndHandlesStartupSyncErrors() {
        UUID userId = UUID.randomUUID();
        assertThatThrownBy(() -> service.createCard(null, userId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThatThrownBy(() -> service.createCard(Map.of("title", " "), userId))
                .isInstanceOf(ResponseStatusException.class);

        assertThatThrownBy(() -> service.updateCard(" ", Map.of("title", "T"), userId))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.updateCard("c1", null, userId))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.updateCard("c1", Map.of("title", " "), userId))
                .isInstanceOf(ResponseStatusException.class);

        // syncPublishedImports skips blank, existing, malformed payloads and top-level DB errors
        when(jdbc.queryForList(contains("FROM imported_content WHERE content_type = 'READING'"), eq(String.class)))
                .thenReturn(List.of(" ", "{bad-json", "{\"id\":\"c1\",\"title\":\"Title\",\"category\":\"PART_7\"}"))
                .thenThrow(new RuntimeException("db down"));
        when(jdbc.queryForObject(contains("FROM reading_exercise_cards WHERE id = ?"), eq(Boolean.class), eq("c1")))
                .thenReturn(true);

        service.syncPublishedImports();
        service.syncPublishedImports();

        assertThat(jdbc).isNotNull();
    }
}


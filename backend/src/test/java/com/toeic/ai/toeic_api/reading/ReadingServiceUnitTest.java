package com.toeic.ai.toeic_api.reading;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class ReadingServiceUnitTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final ReadingService service = new ReadingService(jdbc);
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void syncsReadingImportAcrossCategoriesPassagesAndOptionFormats() throws Exception {
        // part6 with passages array (joined into content), object options, correctAnswer letter, and vocabulary
        var part6 = mapper.readTree("""
                {
                  "title": "Part 6 Memo",
                  "part": "PART_6",
                  "status": "draft",
                  "passages": [{"text": "Paragraph one."}, {"content": "Paragraph two."}],
                  "vocabulary": [{"word": "memo", "meaning": "thông báo"}],
                  "sampleQuestions": [
                    {
                      "question": "Choose best word",
                      "translation": {"questionVi": "Chọn từ đúng"},
                      "options": {"A": "one", "B": "two", "C": "three", "D": "four"},
                      "correctAnswer": "C"
                    },
                    {
                      "question": "Second question",
                      "options": [
                        {"id": "A", "text": "alpha", "isCorrect": false},
                        {"id": "B", "text": "beta", "isCorrect": true}
                      ]
                    }
                  ],
                  "totalQuestions": 0
                }
                """);
        service.syncFromImportItem(part6);

        // grammar category & part5
        service.syncFromImportItem(mapper.readTree("""
                {"title": "Grammar Reading", "category": "grammar", "content": "Short text"}
                """));
        service.syncFromImportItem(mapper.readTree("""
                {"title": "Part 5 Drills", "part": "PART_5", "content": "Short text"}
                """));

        // Invalid status -> IllegalArgumentException
        assertThatThrownBy(() -> service.syncFromImportItem(mapper.readTree("""
                {"title": "Bad", "part": "PART_7", "status": "archived"}
                """))).isInstanceOf(IllegalArgumentException.class);

        verify(jdbc, org.mockito.Mockito.times(3)).update(contains("INSERT INTO reading_exercise_cards"), any(Object[].class));
    }

    @Test
    void listsCardsWithAndWithoutCategoryFilterForStudentAndAdmin() {
        UUID userId = UUID.randomUUID();
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<ReadingExerciseCard>>any(), any(Object[].class)))
                .thenReturn(List.of());
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<ReadingExerciseCard>>any()))
                .thenReturn(List.of());

        assertThat(service.listCards(null, userId)).isEmpty();
        assertThat(service.listCards("part7", userId)).isEmpty();
        assertThat(service.listAdminCards("all", userId)).isEmpty();
        assertThat(service.listAdminCards("part6", userId)).isEmpty();
    }
}


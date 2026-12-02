package com.toeic.ai.toeic_api.mocktest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.toeic.ai.toeic_api.learning.StudyPlanService;

class MockTestServiceValidationTest {

    private final MockTestService service = new MockTestService(
            mock(JdbcTemplate.class),
            mock(StudyPlanService.class));

    @Test
    void rejectsMockTestImportMissingAnyOfSevenParts() {
        var partialQuestions = List.of(
                new MockTestImportRequest.MockTestImportQuestionItem(
                        1, "PART_1", "Photo question", null, null, "/a.mp3", "/i.jpg",
                        Map.of("A", "a", "B", "b", "C", "c", "D", "d"),
                        null, "A", "", null, null, null, null),
                new MockTestImportRequest.MockTestImportQuestionItem(
                        101, "PART_5", "Grammar question", null, null, null, null,
                        Map.of("A", "a", "B", "b", "C", "c", "D", "d"),
                        null, "B", "", null, null, null, null));

        var request = new MockTestImportRequest(
                "vol1", "Incomplete Test", "Trung bình", null, 120, "DRAFT",
                false, false, partialQuestions, List.of());

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> service.importMockTest(request));

        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertTrue(ex.getReason() != null && ex.getReason().contains("7 Part"));
        assertTrue(ex.getReason().contains("Part 2"));
        assertTrue(ex.getReason().contains("Part 7"));
    }
}

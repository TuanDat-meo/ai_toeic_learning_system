package com.toeic.ai.toeic_api.mocktest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;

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

    @Test
    void duplicateCheckSkipsSubmodulesWhenSyncDisabledAndReportsExistingExam() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), any(Object.class))).thenReturn(List.of(
                Map.of("id", 19, "title", "TOEIC Test 1", "status", "PUBLISHED")));
        MockTestService duplicateService = new MockTestService(jdbc, mock(StudyPlanService.class));
        var request = new MockTestImportRequest("vol1", "TOEIC Test 1", "MEDIUM", null, 120, "DRAFT",
                false, false, List.of(), List.of());

        var result = duplicateService.checkImportDuplicates(request);

        assertEquals(true, result.hasDuplicate());
        assertEquals(19, result.existingTestId());
        assertTrue(result.message().contains("TOEIC Test 1"));
    }

    @Test
    void duplicateCheckChecksAllSubmodulesWhenQuestionsAreOmitted() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), any(Object.class))).thenReturn(List.of());
        com.toeic.ai.toeic_api.listening.ListeningService listening =
                mock(com.toeic.ai.toeic_api.listening.ListeningService.class);
        com.toeic.ai.toeic_api.reading.ReadingService reading =
                mock(com.toeic.ai.toeic_api.reading.ReadingService.class);
        when(listening.findDictationCardIdByTitleAndPart(anyString(), anyString())).thenReturn("card-1");
        when(reading.findExistingCardIdByTitleAndCategory(anyString(), anyString())).thenReturn("reading-1");
        MockTestService duplicateService = new MockTestService(
                jdbc, mock(StudyPlanService.class), reading, listening);
        var request = new MockTestImportRequest("vol2", "ETS Test 02 - Full Test", "MEDIUM", null,
                120, "DRAFT", false, null, null, List.of());

        var result = duplicateService.checkImportDuplicates(request);

        assertEquals(false, result.hasDuplicate());
        assertEquals(4, result.duplicateListeningTitles().size());
        assertEquals(3, result.duplicateReadingTitles().size());
        assertTrue(result.message().contains("Listening"));
        assertTrue(result.message().contains("Reading"));
    }

    @Test
    void duplicateCheckLimitsSubmoduleLookupsToPartsPresentInImportedQuestions() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), any(Object.class))).thenReturn(List.of());
        com.toeic.ai.toeic_api.listening.ListeningService listening =
                mock(com.toeic.ai.toeic_api.listening.ListeningService.class);
        com.toeic.ai.toeic_api.reading.ReadingService reading =
                mock(com.toeic.ai.toeic_api.reading.ReadingService.class);
        var p1 = new MockTestImportRequest.MockTestImportQuestionItem(
                1, "1", "Photo", null, null, null, null, Map.of(), null, "A", null, null, null, null, null);
        var p6 = new MockTestImportRequest.MockTestImportQuestionItem(
                131, null, "Text completion", null, null, null, null, Map.of(), null, "A", null, null, null, null, null);
        var request = new MockTestImportRequest("vol1", "Practice Test 8 - Part 6", "MEDIUM", null,
                120, "DRAFT", false, null, List.of(p1, p6), List.of());
        MockTestService duplicateService = new MockTestService(
                jdbc, mock(StudyPlanService.class), reading, listening);

        var result = duplicateService.checkImportDuplicates(request);

        assertTrue(result.duplicateListeningTitles().isEmpty());
        assertTrue(result.duplicateReadingTitles().isEmpty());
        org.mockito.Mockito.verify(listening).findDictationCardIdByTitleAndPart("Practice Test 8 - Part 1", "Part 1");
        org.mockito.Mockito.verify(reading).findExistingCardIdByTitleAndCategory(
                "Practice Test 8 - Part 6 (Câu 131 - 146)", "part6");
        org.mockito.Mockito.verifyNoMoreInteractions(listening, reading);
    }
}

package com.toeic.ai.toeic_api.listening;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;

class ListeningServiceTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final ListeningService listeningService = new ListeningService(jdbc);
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void returnsEmptyCardsWhenListeningTablesContainNoCards() {
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<ListeningDictationCard>>any(),
                any(Object[].class))).thenReturn(List.of());

        assertThat(listeningService.listCards(null)).isEmpty();
    }

    @Test
    void returnsEmptyUnitsWhenNoPartContentHasBeenCreated() {
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<ListeningService.ListeningUnit>>any()))
                .thenReturn(List.of());

        assertThat(listeningService.listUnits()).isEmpty();
    }

    @Test
    void normalizesPartLabelsAcrossFormats() {
        assertThat(ListeningService.canonicalPartLabel("PART_1")).isEqualTo("Part 1");
        assertThat(ListeningService.canonicalPartLabel("part 2")).isEqualTo("Part 2");
        assertThat(ListeningService.canonicalPartLabel("3")).isEqualTo("Part 3");
        assertThat(ListeningService.canonicalPartLabel("Part 4")).isEqualTo("Part 4");
    }

    @Test
    void syncsListeningUnitFromImportPayload() throws Exception {
        when(jdbc.queryForList(anyString(), eq(String.class), any(), any(), any())).thenReturn(List.of());

        var node = objectMapper.readTree("""
                {
                  "recordType": "UNIT",
                  "unitType": "level",
                  "part": "PART_2",
                  "title": "Level 2 – Cơ bản (450–600+)",
                  "targetLevel": "450-600+",
                  "theorySummary": "Nắm chắc từ để hỏi Wh-.",
                  "rules": ["Nghe kỹ từ đầu tiên."],
                  "audioUrl": "https://cdn.example.com/q7.mp3",
                  "transcript": "How old is this building?"
                }
                """);

        listeningService.syncFromImportItem(node);

        verify(jdbc).update(
                anyString(),
                anyString(),
                eq("Part 2"),
                eq("level"),
                eq("Level 2 – Cơ bản (450–600+)"),
                eq("450-600+"),
                eq(1),
                eq("Nắm chắc từ để hỏi Wh-."),
                anyString(),
                anyString(),
                anyString()
        );
    }

    @Test
    void savesListeningUnitProgressForAuthenticatedUser() {
        UUID userId = UUID.randomUUID();
        var req = new ListeningService.SaveListeningUnitProgressRequest(
                "p1-l1", 5, 10, 4, 1, List.of(102), List.of(101, 102, 103, 104, 105),
                List.of(103), java.util.Map.of("101", "Chú ý thì hiện tại tiếp diễn"), "IN_PROGRESS", 4);

        listeningService.saveUnitProgress(userId, req);

        verify(jdbc).update(
                anyString(),
                eq(userId),
                eq("p1-l1"),
                eq(5),
                eq(10),
                eq(4),
                eq(1),
                eq("[102]"),
                eq("[101,102,103,104,105]"),
                eq("[103]"),
                anyString(),
                eq("IN_PROGRESS"),
                eq(4),
                eq("[103]"),
                anyString()
        );
    }

    @Test
    void buildsDefaultTimestampedSegmentsFromTranscriptAndTranslation() {
        var segments = ListeningService.buildDefaultSegments(
                "Man: Could you send me the quarterly report?\nWoman: Sure, I will email it right away.",
                "Nam: Bạn có thể gửi tôi báo cáo quý không?\nNữ: Chắc chắn rồi, tôi sẽ gửi email ngay."
        );

        assertThat(segments).hasSize(2);
        assertThat(segments.get(0).get("speaker")).isEqualTo("Man");
        assertThat(segments.get(0).get("startTime")).isEqualTo(0.0);
        assertThat((Double) segments.get(0).get("endTime")).isGreaterThan(0.0);
        assertThat(segments.get(1).get("speaker")).isEqualTo("Woman");
        assertThat(segments.get(1).get("startTime")).isEqualTo(segments.get(0).get("endTime"));
    }

    @Test
    void normalizesPublicationStatusForDraftAndPublished() {
        assertThat(ListeningService.normalizePublicationStatus("DRAFT")).isEqualTo("DRAFT");
        assertThat(ListeningService.normalizePublicationStatus("draft")).isEqualTo("DRAFT");
        assertThat(ListeningService.normalizePublicationStatus("Bản nháp")).isEqualTo("DRAFT");
        assertThat(ListeningService.normalizePublicationStatus("PUBLISHED")).isEqualTo("PUBLISHED");
        assertThat(ListeningService.normalizePublicationStatus(null)).isEqualTo("PUBLISHED");
    }

    @Test
    void computesBktMasteryAndEstimatedScoreAccurately() {
        double highMastery = ListeningService.computeBktMastery(9, 1);
        double lowMastery = ListeningService.computeBktMastery(2, 8);

        assertThat(highMastery).isGreaterThan(75.0);
        assertThat(lowMastery).isLessThan(45.0);
        assertThat(ListeningService.estimateToeicListeningScore(85, 40)).isBetween(250, 495);
    }

    @Test
    void rejectsInvalidPublishedCardFieldsAndMissingRequiredAudio() {
        assertThatThrownBy(() -> listeningService.createCard(null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> listeningService.createCard(new ListeningService.ListeningCardRequest(
                "Title", 0, "Part 1", "2024", 1, "audio.mp3", "transcript", "translation")))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> listeningService.createCard(new ListeningService.ListeningCardRequest(
                "Title", 1, "Part 5", "2024", 1, "audio.mp3", "transcript", "translation")))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> listeningService.createCard(new ListeningService.ListeningCardRequest(
                "Title", 1, "Part 1", "2024", 1, "", "", "")))
                .isInstanceOf(ResponseStatusException.class);
        org.mockito.Mockito.verifyNoInteractions(jdbc);
    }

    @Test
    void rejectsInvalidUnitFieldsBeforeDatabaseAccess() {
        assertThatThrownBy(() -> listeningService.createUnit(null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> listeningService.createUnit(new ListeningService.ListeningUnitRequest(
                "Part 5", "level", "Title", "450", 1, "", List.of(), List.of(), List.of())))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> listeningService.createUnit(new ListeningService.ListeningUnitRequest(
                "Part 2", "unknown", "Title", "450", 1, "", List.of(), List.of(), List.of())))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> listeningService.createUnit(new ListeningService.ListeningUnitRequest(
                "Part 2", "level", "", "450", 1, "", List.of(), List.of(), List.of())))
                .isInstanceOf(ResponseStatusException.class);
        org.mockito.Mockito.verifyNoInteractions(jdbc);
    }

    @Test
    void coversTranscriptSegmentFallbacksAndUnrecognizedPartLabels() {
        assertThat(ListeningService.buildDefaultSegments(null, null)).isEmpty();
        var segments = ListeningService.buildDefaultSegments("A single sentence.", "translation line one\nline two");
        assertThat(segments).hasSize(1);
        assertThat(segments.getFirst()).doesNotContainKey("speaker");
        assertThat(segments.getFirst().get("translation")).isEqualTo("translation line one");
        assertThat(ListeningService.canonicalPartLabel(null)).isEqualTo("Part 1");
        assertThat(ListeningService.canonicalPartLabel("unknown")).isEqualTo("unknown");
        assertThat(ListeningService.normalizePublicationStatus("pending")).isEqualTo("PUBLISHED");
    }

    @Test
    void ignoresProgressUpdatesWithoutRequiredIdentityAndReturnsNoAttemptsForGuest() {
        listeningService.saveProgress(null, null);
        listeningService.saveProgress(UUID.randomUUID(), null);
        listeningService.saveUnitProgress(null, null);
        assertThat(listeningService.listAttempts(null, "unit-1", 10)).isEmpty();
        verifyNoInteractions(jdbc);
    }

    @Test
    void recordsAttemptWithNormalizedCountsDefaultsAndDerivedXp() {
        UUID userId = UUID.randomUUID();
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(7L);
        var req = new ListeningService.SaveListeningAttemptRequest(
                "unit", " unit-9 ", " Drill ", "2", null, 20, 0, 8, 2, -5, 0, null);

        var result = listeningService.recordAttempt(userId, req);

        assertThat(result.id()).isEqualTo(7L);
        assertThat(result.targetType()).isEqualTo("UNIT");
        assertThat(result.targetId()).isEqualTo("unit-9");
        assertThat(result.targetTitle()).isEqualTo("Drill");
        assertThat(result.part()).isEqualTo("Part 2");
        assertThat(result.mode()).isEqualTo("PRACTICE");
        assertThat(result.accuracyPercent()).isEqualTo(80);
        assertThat(result.durationSeconds()).isZero();
        assertThat(result.xpEarned()).isEqualTo(80);
        verify(jdbc).queryForObject(anyString(), eq(Long.class), any(Object[].class));
    }

    @Test
    void rejectsAttemptWithoutUserOrTarget() {
        assertThatThrownBy(() -> listeningService.recordAttempt(null,
                new ListeningService.SaveListeningAttemptRequest("UNIT", "x", "", "1", "PRACTICE", 1, 1, 1, 0, 1, 0, null)))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> listeningService.recordAttempt(UUID.randomUUID(),
                new ListeningService.SaveListeningAttemptRequest("UNIT", " ", "", "1", "PRACTICE", 1, 1, 1, 0, 1, 0, null)))
                .isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(jdbc);
    }

    @Test
    void syncsPublishedImportsMergesExistingUnitQuestionsAndInfersDictationMetadata() throws Exception {
        // syncPublishedImports handles blank, malformed, and valid payloads
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("FROM imported_content"), eq(String.class)))
                .thenReturn(List.of(" ", "not-json", "{\"recordType\":\"DICTATION\",\"part\":\"PART_1\",\"source\":\"ETS 2022\",\"title\":\"ETS Test 03\",\"transcript\":\"Hello\"}"));
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("FROM listening_dictation_cards"), eq(String.class), any(), any(), any()))
                .thenReturn(List.of());
        listeningService.syncPublishedImports();

        // Dictation year 2023 + blank title fallback
        listeningService.syncFromImportItem(objectMapper.readTree("""
                {"recordType":"DICTATION","part":"PART_2","source":"ETS 2023","transcript":"Where is the lobby?"}
                """));

        // Existing unit matched by id + single question merge
        when(jdbc.queryForList("SELECT id FROM listening_part_units WHERE id = ?", String.class, "u-1"))
                .thenReturn(List.of("u-1"));
        ListeningService.ListeningUnit existingUnit = new ListeningService.ListeningUnit(
                "u-1", "Part 2", "level", "Unit 1", "450+", 1, 0, 0, 0, "NOT_STARTED", "Theory", List.of(), List.of(),
                List.of(java.util.Map.of("id", 1, "question", "Old Q", "fullTranscript", "Old T")), "PUBLISHED");
        when(jdbc.query(org.mockito.ArgumentMatchers.contains("FROM listening_part_units WHERE id = ?"),
                org.mockito.ArgumentMatchers.<RowMapper<ListeningService.ListeningUnit>>any(), eq("u-1")))
                .thenReturn(List.of(existingUnit));

        listeningService.syncFromImportItem(objectMapper.readTree("""
                {
                  "id": "u-1",
                  "recordType": "UNIT",
                  "part": "PART_2",
                  "title": "Unit 1",
                  "targetLevel": "450+",
                  "vocabList": [{"word": "lobby", "meaning": "sảnh"}],
                  "question": "New Q",
                  "transcript": "New T"
                }
                """));

        verify(jdbc).update(org.mockito.ArgumentMatchers.contains("UPDATE listening_part_units"), any(Object[].class));
    }
}

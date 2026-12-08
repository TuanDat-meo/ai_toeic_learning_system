package com.toeic.ai.toeic_api.reading;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.UUID;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@Transactional
class ReadingPublicationStatusIntegrationTest {

    @Autowired
    private ReadingService readingService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void draftsArePersistedButOnlyListedForAdmins() {
        UUID userId = UUID.randomUUID();
        ReadingExerciseCard draft = readingService.createCard(
                Map.of(
                        "title", "Reading draft " + UUID.randomUUID(),
                        "category", "part5",
                        "status", "draft",
                        "totalQuestions", 1),
                userId);

        assertThat(draft.status()).isEqualTo("draft");
        assertThat(readingService.listCards("part5", userId))
                .extracting(card -> card.id())
                .doesNotContain(draft.id());
        assertThat(readingService.listAdminCards("part5", userId))
                .extracting(card -> card.id())
                .contains(draft.id());
        assertThatThrownBy(() -> readingService.getCard(draft.id(), userId))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(readingService.getAdminCard(draft.id(), userId).status()).isEqualTo("draft");

        readingService.updateCard(
                draft.id(),
                Map.of(
                        "title", draft.title(),
                        "category", "part5",
                        "status", "published",
                        "totalQuestions", 1),
                userId);

        assertThat(readingService.listCards("part5", userId))
                .extracting(card -> card.id())
                .contains(draft.id());
    }

    @Test
    void readingProgressUpsertsAndNullBookmarkKeepsPreviousValue() {
        UUID userId = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, email, password_hash, full_name, role, status) VALUES (?, ?, 'test', 'Test User', 'STUDENT', 'ACTIVE')",
                userId, "reading-progress-" + userId + "@example.test");
        String id = "it-reading-progress-" + UUID.randomUUID();
        readingService.createCard(Map.of("id", id, "title", "Progress card", "category", "part5"), userId);

        readingService.saveProgress(userId, id, 3, 2, 1, true);
        readingService.saveProgress(userId, id, 5, 4, 1, null);

        var progress = jdbc.queryForMap("""
                SELECT studied_questions, correct_answers, wrong_answers, bookmarked
                FROM user_reading_progress WHERE user_id = ? AND exercise_id = ?
                """, userId, id);
        assertThat(progress.get("studied_questions")).isEqualTo(5);
        assertThat(progress.get("correct_answers")).isEqualTo(4);
        assertThat(progress.get("wrong_answers")).isEqualTo(1);
        assertThat(progress.get("bookmarked")).isEqualTo(true);
        assertThat(readingService.getCard(id, userId).studiedQuestions()).isEqualTo(5);
    }

    @Test
    void syncsReadingImportAndPreviewNormalizesQuestionsAndTheory() throws Exception {
        var mapper = new ObjectMapper();
        var payload = mapper.readTree("""
                {"id":"it-reading-import","title":"Imported reading","part":"PART_7",
                 "content":"A passage","theory":{"signalClues":" clue one | clue two "},
                 "questions":[{"question":"What?","options":["A","B"]}],
                 "examples":["Example sentence"]}
                """);

        readingService.syncFromImportItem(payload);
        var preview = readingService.normalizeCardForPreview(payload);
        var card = readingService.getAdminCard("it-reading-import", UUID.randomUUID());

        assertThat(card.category()).isEqualTo("part7");
        assertThat(card.passageText()).isEqualTo("A passage");
        assertThat(preview).containsEntry("category", "part7");
        assertThat(preview.get("totalQuestions")).isEqualTo(1);
        assertThat(preview.get("theory").toString()).contains("signalClues");
        assertThat(preview.get("sampleQuestions").toString()).contains("What?");
    }

    @Test
    void rejectsInvalidReadingCrudAndPreviewPayloads() throws Exception {
        UUID userId = UUID.randomUUID();
        assertThatThrownBy(() -> readingService.createCard(null, userId))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> readingService.createCard(Map.of("category", "part5"), userId))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> readingService.updateCard(" ", Map.of("title", "x"), userId))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> readingService.deleteCard("missing-" + UUID.randomUUID()))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> readingService.normalizeCardForPreview(new ObjectMapper().readTree("{}")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

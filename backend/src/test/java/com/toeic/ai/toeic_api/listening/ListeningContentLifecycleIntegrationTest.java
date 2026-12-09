package com.toeic.ai.toeic_api.listening;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Objects;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
class ListeningContentLifecycleIntegrationTest {
    private static final String TITLE_PREFIX = "COV-LISTENING-";
    private String testUserEmail;

    @Autowired private ListeningService service;
    @Autowired private JdbcTemplate jdbc;

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM listening_dictation_cards WHERE title LIKE ?", TITLE_PREFIX + "%");
        jdbc.update("DELETE FROM listening_part_units WHERE title LIKE ?", TITLE_PREFIX + "%");
        if (testUserEmail != null) {
            jdbc.update("DELETE FROM users WHERE email = ?", testUserEmail);
            testUserEmail = null;
        }
    }

    @Test
    void createsReadsUpdatesPublishesAndDeletesCardWithPrimaryQuestion() {
        String title = TITLE_PREFIX + java.util.UUID.randomUUID();
        var created = service.createCard(request(title, "DRAFT", "Part_2", "Could you send the report?"));

        assertThat(created.id()).isNotBlank();
        assertThat(created.part()).isEqualTo("Part 2");
        assertThat(created.totalQuestions()).isEqualTo(1);
        assertThat(created.contentStatus()).isEqualTo("DRAFT");
        assertThat(created.questions()).hasSize(1);
        assertThat(created.questions().getFirst().fullTranscript()).isEqualTo("Could you send the report?");
        assertThat(service.listAdminCards()).extracting(card -> Objects.requireNonNull(card).id())
                .contains(created.id());
        assertThat(service.listCards(null)).extracting(card -> Objects.requireNonNull(card).id())
                .doesNotContain(created.id());

        var updated = service.updateCard(created.id(), request(title + " updated", "PUBLISHED", "Part 3", "The meeting begins at noon."));
        assertThat(updated.title()).isEqualTo(title + " updated");
        assertThat(updated.part()).isEqualTo("Part 3");
        assertThat(updated.contentStatus()).isEqualTo("PUBLISHED");
        assertThat(service.getCard(created.id(), null).questions()).hasSize(1);

        var draft = service.updateCardPublicationStatus(created.id(), "draft");
        assertThat(draft.contentStatus()).isEqualTo("DRAFT");
        service.deleteCard(created.id());
        assertThatThrownBy(() -> service.getCard(created.id(), null)).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void rejectsUpdatesAndDeletesForMissingCard() {
        var request = request(TITLE_PREFIX + "missing", "DRAFT", "Part 1", "");
        assertThatThrownBy(() -> service.updateCard("missing-id", request)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.updateCardPublicationStatus("missing-id", "PUBLISHED"))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.deleteCard("missing-id")).isInstanceOf(ResponseStatusException.class);
    }



    @Test
    void persistsStudentCardAndUnitProgressAndBuildsAttemptsAnalytics() {
        String title = TITLE_PREFIX + java.util.UUID.randomUUID();
        var card = service.createCard(request(title, "PUBLISHED", "Part 1", "A person is opening a door."));
        var unit = service.createUnit(unitRequest(title + " unit", "PUBLISHED", "Part 1", java.util.List.of("Listen for the main action.")));
        java.util.UUID userId = createStudent();

        service.saveProgress(userId, new SaveListeningProgressRequest(card.id(), 3, 4, 2, 1,
                java.util.List.of(1, 2, 3), java.util.List.of(3), java.util.List.of(2),
                java.util.Map.of("3", "Review the verb"), java.util.Map.of("1", "HARD"), "IN_PROGRESS", 3));
        service.saveUnitProgress(userId, new ListeningService.SaveListeningUnitProgressRequest(
                unit.id(), 2, 4, 1, 1, java.util.List.of(2), java.util.List.of(1, 2),
                java.util.List.of(2), java.util.Map.of("2", "Listen again"), "IN_PROGRESS", 2));
        var attempt = service.recordAttempt(userId, new ListeningService.SaveListeningAttemptRequest(
                "DICTATION", card.id(), title, "Part 1", "REAL_EXAM", 4, 3, 2, 1, 120, 15, java.util.Map.of("source", "test")));

        assertThat(attempt.accuracyPercent()).isEqualTo(67);
        assertThat(service.getCard(card.id(), userId).completedQuestions()).isEqualTo(3);
        assertThat(service.listUnits(userId)).anySatisfy(saved -> {
            if (saved.id().equals(unit.id())) {
                assertThat(saved.completedQuestions()).isEqualTo(2);
                assertThat(saved.wrongQuestionIds()).contains(2);
                assertThat(saved.userNotes()).containsEntry("2", "Listen again");
            }
        });
        assertThat(service.listAttempts(userId, card.id(), 0)).singleElement()
                .satisfies(saved -> assertThat(saved.targetType()).isEqualTo("DICTATION"));

        var analytics = service.getStudentAnalyticsAndRecommendations(userId);
        assertThat(analytics.totalAttempts()).isEqualTo(1);
        assertThat(analytics.realExamAttempts()).isEqualTo(1);
        assertThat(analytics.totalQuestionsAnswered()).isEqualTo(3);
        assertThat(analytics.totalCorrect()).isEqualTo(2);
        assertThat(analytics.totalWrong()).isEqualTo(1);
        assertThat(analytics.overallAccuracyPercent()).isEqualTo(67);
        assertThat(analytics.totalXpEarned()).isEqualTo(15);
    }

    private java.util.UUID createStudent() {
        testUserEmail = java.util.UUID.randomUUID() + "@example.test";
        return jdbc.queryForObject("""
                INSERT INTO users (email, password_hash, full_name, role, status)
                VALUES (?, 'unused', 'Listening test student', 'STUDENT', 'ACTIVE') RETURNING id
                """, java.util.UUID.class, testUserEmail);
    }

    private ListeningService.ListeningCardRequest request(String title, String status, String part, String transcript) {
        return new ListeningService.ListeningCardRequest(title, 9301, part, "2026", 1,
                "https://example.test/audio.mp3", transcript, "Bản dịch", null, status);
    }


    @Test
    void createsUpdatesPublishesAndDeletesListeningUnit() {
        String title = TITLE_PREFIX + java.util.UUID.randomUUID();
        var request = unitRequest(title, "DRAFT", "Part 4", java.util.List.of("Listen for the reason."));
        var created = service.createUnit(request);

        assertThat(created.id()).isNotBlank();
        assertThat(created.part()).isEqualTo("Part 4");
        assertThat(created.contentStatus()).isEqualTo("DRAFT");
        assertThat(created.rules()).containsExactly("Listen for the reason.");
        assertThat(service.listAdminUnits()).extracting(unit -> Objects.requireNonNull(unit).id())
                .contains(created.id());
        assertThat(service.listUnits()).extracting(unit -> Objects.requireNonNull(unit).id())
                .doesNotContain(created.id());

        var updated = service.updateUnit(created.id(), unitRequest(title + " edited", "DRAFT", "4", java.util.List.of("Track key details.")));
        assertThat(updated.title()).isEqualTo(title + " edited");
        assertThat(updated.rules()).containsExactly("Track key details.");
        assertThat(service.updateUnitPublicationStatus(created.id(), "PUBLISHED").contentStatus()).isEqualTo("PUBLISHED");
        assertThat(service.listUnits()).extracting(unit -> Objects.requireNonNull(unit).id())
                .contains(created.id());

        service.deleteUnit(created.id());
        assertThatThrownBy(() -> service.updateUnit(created.id(), request)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.updateUnitPublicationStatus(created.id(), "DRAFT"))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.deleteUnit(created.id())).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void syncsMultiQuestionImportedDictationCardAndAppendsFlatQuestion() throws Exception {
        String title = TITLE_PREFIX + java.util.UUID.randomUUID();
        String cardId = "sync-" + java.util.UUID.randomUUID();
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var payload = mapper.readTree("""
                {
                  "id": "%s", "title": "%s", "part": "PART_3", "year": "2026",
                  "testNumber": 9302, "audioUrl": "https://example.test/meeting.mp3",
                  "questions": [
                    {"questionIndex": 1, "question": "Where are the speakers?", "fullTranscript": "We are in the office.", "options": {"A":"Office","B":"Airport"}, "correctAnswer":"A"},
                    {"questionIndex": 2, "question": "What will the man do?", "fullTranscript": "I will send the report.", "options": ["Send report", "Book a room"], "correctAnswer":"A"}
                  ]
                }
                """.formatted(cardId, title));

        service.syncFromImportItem(payload);
        var imported = service.getCard(cardId, null);
        assertThat(imported.part()).isEqualTo("Part 3");
        assertThat(imported.questions()).hasSize(2);
        assertThat(imported.totalQuestions()).isEqualTo(2);

        var flatQuestion = mapper.readTree("""
                {"title":"%s", "part":"Part 3", "year":"2026", "testNumber":9302,
                 "question":"Who sends the report?", "fullTranscript":"The assistant sends it.",
                 "options":{"A":"Assistant","B":"Manager"}, "correctAnswer":"A"}
                """.formatted(title));
        service.syncFromImportItem(flatQuestion);

        var merged = service.getCard(cardId, null);
        assertThat(merged.questions()).hasSize(3);
        assertThat(merged.questions()).anySatisfy(question ->
                assertThat(question.fullTranscript()).isEqualTo("The assistant sends it."));
    }

    @Test
    void syncsListeningUnitAliasesMergesFlatQuestionsAndAvoidsDuplicateQuestions() throws Exception {
        String suffix = java.util.UUID.randomUUID().toString();
        String unitId = "sync-unit-" + suffix;
        String title = TITLE_PREFIX + "unit-sync-" + suffix;
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        service.syncFromImportItem(mapper.readTree("""
                {"id":"%s","mode":"UNIT","type":"level","title":"%s","part":"3",
                 "targetLevel":"550-650","totalQuestions":1,"explanation":"Listen for details.",
                 "rules":[" First rule ","", "Second rule"],
                 "vocabBag":[{"word":"meeting","meaning":"cuộc họp"}],
                 "questions":[{"question":"Where?","fullTranscript":"The meeting is upstairs."},
                              {"question":"When?","transcript":"At noon."}]}
                """.formatted(unitId, title)));

        var initial = service.listAdminUnits().stream().filter(unit -> unit.id().equals(unitId)).findFirst().orElseThrow();
        assertThat(initial.part()).isEqualTo("Part 3");
        assertThat(initial.type()).isEqualTo("level");
        assertThat(initial.totalQuestions()).isEqualTo(2);
        assertThat(initial.rules()).containsExactly("First rule", "Second rule");
        assertThat(initial.questions()).hasSize(2);
        assertThat(initial.vocabBag()).hasSize(1);

        var flat = mapper.readTree("""
                {"id":"%s","title":"%s","part":"Part 3","type":"level",
                 "question":"Who is speaking?","fullTranscript":"An assistant is speaking."}
                """.formatted(unitId, title));
        service.syncFromImportItem(flat);
        service.syncFromImportItem(flat);

        var merged = service.listAdminUnits().stream().filter(unit -> unit.id().equals(unitId)).findFirst().orElseThrow();
        assertThat(merged.questions()).hasSize(3);
        assertThat(merged.totalQuestions()).isEqualTo(3);
        assertThat(merged.questions()).anySatisfy(question ->
                assertThat(question.get("fullTranscript")).isEqualTo("An assistant is speaking."));
    }

    @Test
    void returnsAdminAnalyticsForEmptyAndWeakListeningPerformance() {
        var empty = service.getAdminAnalyticsAndRecommendations();
        assertThat(empty.partBreakdown()).hasSize(4);
        assertThat(empty.bktRecommendations()).anySatisfy(item ->
                assertThat(item.id()).isEqualTo("admin-bkt-ready"));

        String title = TITLE_PREFIX + java.util.UUID.randomUUID();
        var card = service.createCard(request(title, "PUBLISHED", "Part 1", "A person opens a door."));
        java.util.UUID userId = createStudent();
        service.recordAttempt(userId, new ListeningService.SaveListeningAttemptRequest(
                "DICTATION", card.id(), title, "Part 1", "PRACTICE", 10, 1, 2, 8, 120, 3, java.util.Map.of()));

        var populated = service.getAdminAnalyticsAndRecommendations();
        assertThat(populated.totalAttempts()).isGreaterThanOrEqualTo(1);
        assertThat(populated.partBreakdown()).anySatisfy(part -> {
            if (part.part().equals("Part 1")) assertThat(part.accuracyPercent()).isLessThan(70);
        });
        assertThat(populated.bktRecommendations()).anySatisfy(item ->
                assertThat(item.id()).isEqualTo("admin-bkt-Part 1"));
    }

    private ListeningService.ListeningUnitRequest unitRequest(String title, String status, String part, java.util.List<String> rules) {
        return new ListeningService.ListeningUnitRequest(part, "level", title, "450-600", 1,
                "Listening foundations", rules, java.util.List.of(), java.util.List.of(), status);
    }
}

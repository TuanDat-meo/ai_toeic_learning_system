package com.toeic.ai.toeic_api.grammar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
class GrammarTopicLifecycleIntegrationTest {

    @Autowired
    private GrammarService grammarService;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void cleanUpFixtures() {
        jdbc.update("DELETE FROM grammar_topics WHERE code LIKE 'COV-IMPORT-%'");
        jdbc.update("DELETE FROM grammar_categories WHERE code LIKE 'cov_category_%'");
        jdbc.update("DELETE FROM grammar_attempt WHERE topic_id LIKE 'lifecycle-%'");
        jdbc.update("DELETE FROM user_grammar_progress WHERE topic_id LIKE 'lifecycle-%'");
        jdbc.update("DELETE FROM grammar_learning_event WHERE topic_id LIKE 'lifecycle-%'");
        jdbc.update("""
                DELETE FROM grammar_review_schedule
                WHERE question_id IN (
                    SELECT DISTINCT question.value->>'id'
                    FROM grammar_topics topic
                    CROSS JOIN LATERAL jsonb_array_elements(COALESCE(topic.questions, '[]'::jsonb)) question(value)
                    WHERE topic.id LIKE 'lifecycle-%'
                )
                """);
        jdbc.update("DELETE FROM grammar_learning_config WHERE topic_id LIKE 'lifecycle-%'");
        jdbc.update("DELETE FROM grammar_topics WHERE code LIKE 'FOPT-%'");
        jdbc.update("""
                DELETE FROM grammar_topic_questions
                WHERE topic_id LIKE 'lifecycle-%'
                """);
        jdbc.update("UPDATE grammar_topics SET parent_topic_id = NULL WHERE id LIKE 'lifecycle-%'");
        jdbc.update("DELETE FROM grammar_topic_vocabulary_words WHERE topic_id LIKE 'lifecycle-%'");
        jdbc.update("DELETE FROM grammar_topics WHERE id LIKE 'lifecycle-%'");
        jdbc.update("""
                DELETE FROM toeic_question_bank bank
                WHERE bank.question_text = 'A linked question'
                  AND NOT EXISTS (SELECT 1 FROM grammar_topic_questions link WHERE link.question_id = bank.id)
                """);
    }

    @Test
    void deletesTopicWithoutChildrenAfterConfirmation() {
        String topicId = createTopic("Delete empty");

        grammarService.deleteTopic(topicId, new GrammarService.DeleteTopicRequest("NONE", null));

        assertThat(topicExists(topicId)).isFalse();
    }

    @Test
    void refusesToPublishLeafTopicWithoutQuestions() {
        String topicId = createTopic("Incomplete topic");
        jdbc.update("UPDATE grammar_topics SET status = 'DRAFT', questions = '[]'::jsonb WHERE id = ?", topicId);

        assertThatThrownBy(() -> grammarService.bulkUpdateStatus(List.of(topicId), "PUBLISHED"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));

        assertThat(statusOf(topicId)).isEqualTo("DRAFT");
    }

    @Test
    void allowsPublishingLeafTopicWithCompleteQuestionsWithoutSeparateRuleRecord() {
        String topicId = createTopic("Complete topic without separate rule");
        jdbc.update("""
                UPDATE grammar_topics
                SET status = 'DRAFT',
                    questions = (
                        SELECT jsonb_agg(jsonb_build_object(
                            'id', 'publish-question-' || question_number,
                            'part', 'Part 5',
                            'questionText', 'Choose the correct answer for question ' || question_number || '.',
                            'options', jsonb_build_object(
                                'A', 'answer A', 'B', 'answer B', 'C', 'answer C', 'D', 'answer D'),
                            'correctAnswer', 'A',
                            'explanation', 'This explanation contains enough detail to explain the correct answer.'
                        ) ORDER BY question_number)
                        FROM generate_series(1, 10) AS questions(question_number)
                    )
                WHERE id = ?
                """, topicId);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM grammar_rule WHERE topic_id = ?",
                Integer.class, topicId)).isZero();

        grammarService.bulkUpdateStatus(List.of(topicId), "PUBLISHED");

        assertThat(statusOf(topicId)).isEqualTo("PUBLISHED");
    }

    @Test
    void allowsBulkReturningTopicToDraftEvenWhenQuestionContentIsInvalid() {
        String topicId = createTopic("Draft with invalid question");
        jdbc.update("""
                UPDATE grammar_topics
                SET questions = '[{"questionText":"   "}]'::jsonb
                WHERE id = ?
                """, topicId);

        grammarService.bulkUpdateStatus(List.of(topicId), "DRAFT");

        assertThat(statusOf(topicId)).isEqualTo("DRAFT");
    }

    @Test
    void allowsReturningTopicToDraftThroughDedicatedOperationWhenQuestionContentIsInvalid() {
        String topicId = createTopic("Dedicated draft with invalid question");
        jdbc.update("""
                UPDATE grammar_topics
                SET questions = '[{"questionText":"   "}]'::jsonb
                WHERE id = ?
                """, topicId);

        grammarService.returnTopicToDraft(topicId);

        assertThat(statusOf(topicId)).isEqualTo("DRAFT");
    }

    @Test
    void acceptsLegacyQuestionAndSolutionMethodFieldsWhenPublishing() {
        String parentId = createTopic("Legacy question parent");
        createTopic("Legacy question child", parentId);
        jdbc.update("""
                UPDATE grammar_topics
                SET status = 'DRAFT',
                    questions = '[{
                        "question":"Choose the correct verb form.",
                        "part":"Part 5",
                        "options":{"A":"works","B":"work","C":"working","D":"worked"},
                        "correctAnswer":"A",
                        "solutionMethod":"The singular subject requires the present tense verb."
                    }]'::jsonb
                WHERE id = ?
                """, parentId);

        grammarService.bulkUpdateStatus(List.of(parentId), "PUBLISHED");

        assertThat(statusOf(parentId)).isEqualTo("PUBLISHED");
    }

    @Test
    void allowsCreatingTopicWithoutFormula() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        GrammarService.GrammarTopic topic = grammarService.createTopic(
                new GrammarService.CreateGrammarTopicRequest(
                        "FOPT-" + suffix.substring(0, 20),
                        "Chủ điểm không cần công thức " + suffix,
                        "Grammar topic without formula",
                        null,
                        null,
                        "Part 5",
                        "ALL",
                        "DRAFT",
                        "Tóm tắt chủ điểm.",
                        "",
                        null,
                        null,
                        "other",
                        null,
                        List.of("Part 5"),
                        "MEDIUM",
                        Map.of(),
                        Map.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        null));

        assertThat(topic.formula()).isEmpty();
    }

    @Test
    void lifecycleImpactCountsContentAcrossAllDescendants() {
        String parentId = createTopic("Parent");
        String childId = createTopic("Child", parentId);
        String grandchildId = createTopic("Grandchild", childId);
        jdbc.update("""
                UPDATE grammar_topics
                SET questions = '[{"questionText":"one"},{"questionText":"two"}]'::jsonb,
                    examples = '[]'::jsonb,
                    theory = '{"rule":"one","usage":"two"}'::jsonb,
                    metadata = '{"groupValues":{"other":{"pattern":"one"}}}'::jsonb
                WHERE id = ?
                """, childId);
        jdbc.update("""
                UPDATE grammar_topics
                SET questions = '[]'::jsonb,
                    examples = '[{"sentence":"one"},{"sentence":"two"}]'::jsonb,
                    theory = '{}'::jsonb
                WHERE id = ?
                """, grandchildId);

        GrammarService.TopicLifecycleImpact impact = grammarService.getTopicLifecycleImpact(parentId);

        assertThat(impact.childCount()).isEqualTo(1);
        assertThat(impact.questionCount()).isEqualTo(1);
        assertThat(impact.exampleCount()).isEqualTo(1);
        assertThat(impact.theoryFieldCount()).isEqualTo(1);
        assertThat(impact.subtreeQuestionCount()).isEqualTo(3);
        assertThat(impact.subtreeExampleCount()).isEqualTo(3);
        assertThat(impact.subtreeTheoryFieldCount()).isEqualTo(4);
    }

    @Test
    void refusesToDeleteParentUntilChildHandlingIsSelected() {
        String parentId = createTopic("Parent");
        String childId = createTopic("Child", parentId);

        assertThatThrownBy(() -> grammarService.deleteTopic(
                parentId, new GrammarService.DeleteTopicRequest("NONE", null)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));

        assertThat(topicExists(parentId)).isTrue();
        assertThat(parentOf(childId)).isEqualTo(parentId);
    }

    @Test
    void promotesDirectChildrenAndPreservesNestedContentWhenDeletingParent() {
        String parentId = createTopic("Parent");
        String childId = createTopic("Child", parentId);
        String grandchildId = createTopic("Grandchild", childId);

        grammarService.deleteTopic(parentId, new GrammarService.DeleteTopicRequest("ROOTS", null));

        assertThat(topicExists(parentId)).isFalse();
        assertThat(parentOf(childId)).isNull();
        assertThat(parentOf(grandchildId)).isEqualTo(childId);
        assertThat(jdbc.queryForObject("SELECT questions::text FROM grammar_topics WHERE id = ?",
                String.class, childId)).contains("preserved question");
        assertThat(jdbc.queryForObject("SELECT examples::text FROM grammar_topics WHERE id = ?",
                String.class, childId)).contains("preserved example");
        assertThat(jdbc.queryForObject("SELECT theory::text FROM grammar_topics WHERE id = ?",
                String.class, childId)).contains("preserved theory");
    }

    @Test
    void movesChildrenToAnotherParentAndRejectsMoveIntoSelfOrDescendant() {
        String parentId = createTopic("Parent");
        String targetId = createTopic("Target");
        String childId = createTopic("Child", parentId);
        String grandchildId = createTopic("Grandchild", childId);

        assertThatThrownBy(() -> grammarService.deleteTopic(
                parentId, new GrammarService.DeleteTopicRequest("MOVE", grandchildId)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> grammarService.deleteTopic(
                parentId, new GrammarService.DeleteTopicRequest("MOVE", parentId)))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(parentOf(childId)).isEqualTo(parentId);

        grammarService.deleteTopic(parentId, new GrammarService.DeleteTopicRequest("MOVE", targetId));

        assertThat(topicExists(parentId)).isFalse();
        assertThat(parentOf(childId)).isEqualTo(targetId);
        assertThat(parentOf(grandchildId)).isEqualTo(childId);
        assertThat(jdbc.queryForObject("SELECT questions::text FROM grammar_topics WHERE id = ?",
                String.class, childId)).contains("preserved question");
    }

    @Test
    void archiveKeepsPublishedChildrenAccessibleAndRestoreReturnsOriginalStatus() {
        String parentId = createTopic("Published parent");
        String childId = createTopic("Published child", parentId);
        String grandchildId = createTopic("Nested child", childId);

        grammarService.archiveTopic(parentId);

        assertThat(statusOf(parentId)).isEqualTo("ARCHIVED");
        assertThat(parentOf(childId)).isNull();
        assertThat(statusOf(childId)).isEqualTo("PUBLISHED");
        assertThat(parentOf(grandchildId)).isEqualTo(childId);
        List<GrammarService.GrammarTopic> activeTopics = grammarService.listTopics(null);
        assertThat(containsTopic(activeTopics, parentId)).isFalse();
        assertThat(containsTopic(activeTopics, childId)).isTrue();
        assertThat(containsTopicWithStatus(grammarService.listAdminTopics(null), parentId, "ARCHIVED")).isTrue();
        assertThat(jdbc.queryForObject("SELECT archived_at IS NOT NULL FROM grammar_topics WHERE id = ?",
                Boolean.class, parentId)).isTrue();
        assertThat(jdbc.queryForObject("SELECT questions::text FROM grammar_topics WHERE id = ?",
                String.class, childId)).contains("preserved question");

        GrammarService.GrammarTopic restored = grammarService.restoreTopic(parentId);

        assertThat(restored.status()).isEqualTo("PUBLISHED");
        assertThat(restored.archivedAt()).isNull();
    }

    @Test
    void archivingChildPromotesItsChildrenWithoutDeletingContent() {
        String parentId = createTopic("Parent");
        String childId = createTopic("Child", parentId);
        String grandchildId = createTopic("Grandchild", childId);

        grammarService.archiveTopic(childId);

        assertThat(statusOf(childId)).isEqualTo("ARCHIVED");
        assertThat(parentOf(childId)).isEqualTo(parentId);
        assertThat(parentOf(grandchildId)).isNull();
        assertThat(topicExists(grandchildId)).isTrue();

        GrammarService.GrammarTopic restored = grammarService.restoreTopic(childId);
        assertThat(restored.status()).isEqualTo("PUBLISHED");
        assertThat(parentOf(grandchildId)).isNull();
    }

    @Test
    void refusesDeletionWhenToeicQuestionLinksExistAndPreservesTheQuestion() {
        String topicId = createTopic("Linked question");
        Long questionId = jdbc.queryForObject("""
                INSERT INTO toeic_question_bank (part, question_text, correct_answer)
                VALUES ('PART_5', 'A linked question', 'A')
                RETURNING id
                """, Long.class);
        jdbc.update("""
                INSERT INTO grammar_topic_questions (topic_id, question_id, order_index)
                VALUES (?, ?, 0)
                """, topicId, questionId);

        assertThatThrownBy(() -> grammarService.deleteTopic(
                topicId, new GrammarService.DeleteTopicRequest("NONE", null)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));

        assertThat(topicExists(topicId)).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM grammar_topic_questions WHERE topic_id = ?",
                Integer.class, topicId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM toeic_question_bank WHERE id = ?",
                Integer.class, questionId)).isEqualTo(1);
    }

    @Test
    void grammarForeignKeysRestrictDeletesInsteadOfCascading() {
        assertThat(foreignKeyDeleteAction("fk_grammar_topics_parent")).isEqualTo("r");
        assertThat(foreignKeyDeleteAction("fk_user_grammar_progress_topic")).isEqualTo("r");
        assertThat(foreignKeyDeleteAction("fk_grammar_topic_questions_topic")).isEqualTo("r");
        assertThat(foreignKeyDeleteAction("fk_grammar_topic_vocabulary_words_topic")).isEqualTo("r");
    }

    @Test
    void addsUpdatesAndDeletesQuestionWithValidationAndPublishedLastQuestionGuard() {
        String topicId = createTopic("Question CRUD");
        jdbc.update("UPDATE grammar_topics SET status = 'DRAFT' WHERE id = ?", topicId);
        assertThatThrownBy(() -> grammarService.addQuestion(topicId, Map.of("questionText", "Incomplete")))
                .isInstanceOf(ResponseStatusException.class);

        Map<String, Object> question = validQuestion("new-question", "New question");
        var added = grammarService.addQuestion(topicId, question);
        assertThat(added.questions()).hasSize(2);
        assertThat(added.questions().getLast()).containsEntry("id", "new-question");

        var updated = grammarService.updateQuestion(topicId, "new-question", validQuestion("ignored", "Updated question"));
        assertThat(updated.questions().getLast()).containsEntry("id", "new-question").containsEntry("questionText", "Updated question");
        assertThatThrownBy(() -> grammarService.updateQuestion(topicId, "missing", validQuestion("x", "x")))
                .isInstanceOf(ResponseStatusException.class);

        var deleted = grammarService.deleteQuestion(topicId, "new-question");
        assertThat(deleted.questions()).hasSize(1);
        assertThatThrownBy(() -> grammarService.deleteQuestion(topicId, "missing"))
                .isInstanceOf(ResponseStatusException.class);
        jdbc.update("UPDATE grammar_topics SET status = 'PUBLISHED' WHERE id = ?", topicId);
        assertThatThrownBy(() -> grammarService.deleteQuestion(topicId, "preserved-question"))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void savesGrammarAttemptIdempotentlyAndReturnsResumePosition() {
        String topicId = createTopic("Attempt and resume");
        UUID userId = jdbc.queryForObject("""
                INSERT INTO users (email, password_hash, full_name, role, status)
                VALUES (?, 'unused', 'Grammar learner', 'STUDENT', 'ACTIVE') RETURNING id
                """, UUID.class, UUID.randomUUID() + "@example.test");
        var request = new GrammarService.SaveGrammarAttemptRequest(
                topicId, "preserved-question", "A", "practice", 1200, "event-once");

        var result = grammarService.saveAttempt(userId, request);
        assertThat(result.isCorrect()).isTrue();
        assertThat(result.totalQuestions()).isEqualTo(1);
        grammarService.saveAttempt(userId, new GrammarService.SaveGrammarAttemptRequest(
                topicId, "preserved-question", "B", "practice", 800, "event-once"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM grammar_attempt WHERE user_id = ? AND client_event_id = ?",
                Integer.class, userId, "event-once")).isEqualTo(1);
        assertThat(grammarService.getResumeIndex(userId, topicId))
                .containsEntry("startIndex", 0).containsEntry("answeredQuestions", 1);
    }

    @Test
    void savesAndReadsTopicLearningConfigurationAndRejectsMissingTopic() {
        String topicId = createTopic("Learning config");
        var config = new GrammarService.GrammarLearningConfig(75, 5, false, true, false, true,
                8, 4, 3, 0.55, 5, 180);
        assertThatThrownBy(() -> grammarService.putLearningConfig(topicId, null, null))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> grammarService.putLearningConfig("missing-topic", config, null))
                .isInstanceOf(ResponseStatusException.class);

        assertThat(grammarService.putLearningConfig(topicId, config, null)).isEqualTo(config);
        assertThat(grammarService.getLearningConfig(topicId)).isEqualTo(config);
    }

    @Test
    void createsUpdatesListsAndDeletesCustomGrammarCategory() {
        String code = "cov_category_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        List<Map<String, Object>> fields = List.of(Map.of(
                "key", "tenseHint", "label", "Tense hint", "options", List.of("past", "present")));
        assertThatThrownBy(() -> grammarService.createCategory(new GrammarService.GrammarCategoryRequest(
                "Invalid-Code", "Invalid", List.of())))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> grammarService.createCategory(new GrammarService.GrammarCategoryRequest(
                code, "Invalid duplicate fields", List.of(
                        Map.of("key", "same", "label", "First"), Map.of("key", "same", "label", "Second")))))
                .isInstanceOf(ResponseStatusException.class);

        var created = grammarService.createCategory(new GrammarService.GrammarCategoryRequest(code, "Coverage category", fields));
        assertThat(created.code()).isEqualTo(code);
        assertThat(grammarService.listCategories())
                .extracting(category -> Objects.requireNonNull(category).code()).contains(code);
        var updated = grammarService.updateCategory(code,
                new GrammarService.GrammarCategoryRequest(code, "Updated category", fields));
        assertThat(updated.name()).isEqualTo("Updated category");
        assertThatThrownBy(() -> grammarService.createCategory(new GrammarService.GrammarCategoryRequest(code, "Duplicate", List.of())))
                .isInstanceOf(ResponseStatusException.class);

        assertThatThrownBy(() -> grammarService.deleteCategory("missing-category"))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> grammarService.deleteCategory("other"))
                .isInstanceOf(ResponseStatusException.class);
        grammarService.deleteCategory(code);
        assertThat(grammarService.listCategories())
                .extracting(category -> Objects.requireNonNull(category).code()).doesNotContain(code);
    }

    @Test
    void updatesOnlySuppliedTopicFieldsAndRejectsEditingArchivedTopic() {
        String topicId = createTopic("Partial update");
        jdbc.update("""
                UPDATE grammar_topics SET english_title = 'Original English title', summary = 'Original summary',
                    target_score = 'ALL', grammar_group = 'other', difficulty = 'MEDIUM',
                    examples = '[{"sentence":"The office opens early.","translation":"Văn phòng mở cửa sớm."}]'::jsonb
                WHERE id = ?
                """, topicId);
        var before = grammarService.getTopic(topicId, null);
        var updated = grammarService.updateTopic(topicId, new GrammarService.UpdateGrammarTopicRequest(
                null, "Updated title", null, null, null, null, null, "DRAFT", null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null));

        assertThat(updated.title()).isEqualTo("Updated title");
        assertThat(updated.code()).isEqualTo(before.code());
        assertThat(updated.englishTitle()).isEqualTo("Original English title");
        assertThat(updated.questions()).isEqualTo(before.questions());

        grammarService.archiveTopic(topicId);
        assertThatThrownBy(() -> grammarService.updateTopic(topicId, new GrammarService.UpdateGrammarTopicRequest(
                null, "Cannot edit archived", null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                        .isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void returnsNotFoundForMissingGrammarTopicReadsAndUpdates() {
        String missingId = "lifecycle-missing-" + UUID.randomUUID();
        assertThatThrownBy(() -> grammarService.getTopic(missingId, null))
                .isInstanceOf(ResponseStatusException.class);
        var request = new GrammarService.UpdateGrammarTopicRequest(
                null, "Missing", null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null);
        assertThatThrownBy(() -> grammarService.updateTopic(missingId, request))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                        .isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void createsGrammarTopicHierarchyWithNewParent() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        var child = new GrammarService.CreateGrammarTopicRequest(
                "COV-CHILD-" + suffix, "Child Vietnamese " + suffix, "Child English " + suffix,
                null, null, "Part 5", "ALL", "DRAFT", "A valid summary for this topic.", "",
                null, null, "other", null, List.of("Part 5"), "MEDIUM", Map.of(), Map.of(),
                List.of(), List.of(), List.of(), List.of(), List.of(), null);

        var hierarchy = grammarService.createTopicWithNewParent(new GrammarService.CreateGrammarTopicWithParentRequest(
                "Parent Vietnamese " + suffix, "Parent English " + suffix, child));

        assertThat(hierarchy.parent().id()).isNotBlank();
        assertThat(hierarchy.child().parentTopicId()).isEqualTo(hierarchy.parent().id());
        assertThat(hierarchy.child().title()).isEqualTo("Child Vietnamese " + suffix);
        jdbc.update("DELETE FROM grammar_topics WHERE id = ?", hierarchy.child().id());
        jdbc.update("DELETE FROM grammar_topics WHERE id = ?", hierarchy.parent().id());
    }

    @Test
    void importsStructuredGrammarTopicAndUpdatesMatchingCode() throws Exception {
        String code = "COV-IMPORT-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var first = mapper.readTree("""
                {"code":"%s","title":"Imported grammar","englishTitle":"Imported Grammar",
                 "part":"PART_5","targetScore":"ALL","status":"DRAFT","summary":"Summary",
                 "grammarGroup":"other","difficulty":"MEDIUM","toeicParts":["Part 5"],
                 "theory":{"rule":"Subject and verb agree"},"metadata":{},"examples":[],"wordFamilyWords":[]}
                """.formatted(code));
        grammarService.syncFromImportItem(first);
        var second = mapper.readTree("""
                {"code":"%s","title":"Updated imported grammar","englishTitle":"Updated Grammar",
                 "part":"PART_6","targetScore":"ALL","status":"DRAFT","summary":"Updated summary",
                 "grammarGroup":"other","difficulty":"MEDIUM","toeicParts":["Part 6"],
                 "theory":{"rule":"Updated rule"},"metadata":{},"examples":[],"wordFamilyWords":[]}
                """.formatted(code));
        grammarService.syncFromImportItem(second);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM grammar_topics WHERE code = ?", Integer.class, code)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT title FROM grammar_topics WHERE code = ?", String.class, code))
                .isEqualTo("Updated imported grammar");
        assertThat(jdbc.queryForObject("SELECT part FROM grammar_topics WHERE code = ?", String.class, code))
                .isEqualTo("Part 6");
    }

    private Map<String, Object> validQuestion(String id, String text) {
        return Map.of("id", id, "questionText", text, "part", "Part 5",
                "options", Map.of("A", "one", "B", "two", "C", "three", "D", "four"),
                "correctAnswer", "A", "explanation", "Because A is correct.");
    }

    private String createTopic(String label) {
        return createTopic(label, null);
    }

    private String createTopic(String label, String parentId) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 24);
        String id = "lifecycle-" + suffix;
        jdbc.update("""
                INSERT INTO grammar_topics
                    (id, code, title, status, questions, examples, theory, parent_topic_id)
                VALUES (?, ?, ?, 'PUBLISHED',
                        '[{"id":"preserved-question","part":"Part 5","questionText":"preserved question","options":{"A":"one","B":"two","C":"three","D":"four"},"correctAnswer":"A","explanation":"preserved explanation"}]'::jsonb,
                        '[{"sentence":"preserved example"}]'::jsonb,
                        '{"rule":"preserved theory"}'::jsonb,
                        ?)
                """, id, "LIFE-" + suffix, label + " " + suffix, parentId);
        return id;
    }

    private boolean topicExists(String id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM grammar_topics WHERE id = ?)",
                Boolean.class, id));
    }

    private String parentOf(String id) {
        return jdbc.queryForObject("SELECT parent_topic_id FROM grammar_topics WHERE id = ?", String.class, id);
    }

    private String statusOf(String id) {
        return jdbc.queryForObject("SELECT status FROM grammar_topics WHERE id = ?", String.class, id);
    }

    private boolean containsTopic(List<GrammarService.GrammarTopic> topics, String topicId) {
        for (GrammarService.GrammarTopic topic : topics) {
            if (topic != null && topicId.equals(topic.id())) {
                return true;
            }
        }
        return false;
    }

    private boolean containsTopicWithStatus(
            List<GrammarService.GrammarTopic> topics, String topicId, String expectedStatus) {
        for (GrammarService.GrammarTopic topic : topics) {
            if (topic != null && topicId.equals(topic.id()) && expectedStatus.equals(topic.status())) {
                return true;
            }
        }
        return false;
    }

    private String foreignKeyDeleteAction(String constraintName) {
        return jdbc.queryForObject(
                "SELECT confdeltype::text FROM pg_constraint WHERE conname = ?",
                String.class, constraintName);
    }
}

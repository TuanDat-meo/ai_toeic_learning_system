package com.toeic.ai.toeic_api.grammar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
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

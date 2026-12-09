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

    @Test
    void persistsWordFamilyLinksAndRejectsInvalidOrDuplicateLinks() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        String wordId = "word-family-" + suffix;
        jdbc.update("""
                INSERT INTO vocabulary_items (id, word, part_of_speech, meaning, approval_status)
                VALUES (?, 'rapid', 'Adjective', 'Fast', 'APPROVED')
                """, wordId);
        var links = List.of(Map.<String, Object>of("vocabularyItemId", wordId, "partOfSpeech", "Adjective"));
        var req = new GrammarService.CreateGrammarTopicRequest(
                "WF-" + suffix, "Word family test", "Word family test", null, null,
                "Part 5", "ALL", "DRAFT", "Word family topic", "", null, null,
                "parts_of_speech", null, List.of("Part 5"), "MEDIUM", Map.of(), Map.of(),
                links, List.of(), List.of(), List.of(), List.of(), null);

        var topic = grammarService.createTopic(req);

        assertThat(jdbc.queryForObject("SELECT part_of_speech FROM grammar_topic_vocabulary_words WHERE topic_id = ?",
                String.class, topic.id())).isEqualTo("Adjective");
        assertThatThrownBy(() -> grammarService.createTopic(new GrammarService.CreateGrammarTopicRequest(
                "WF-DUP-" + suffix, "Duplicate word family", "Duplicate word family", null, null,
                "Part 5", "ALL", "DRAFT", "Word family topic", "", null, null,
                "parts_of_speech", null, List.of("Part 5"), "MEDIUM", Map.of(), Map.of(),
                List.of(links.getFirst(), links.getFirst()), List.of(), List.of(), List.of(), List.of(), null)))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> grammarService.createTopic(new GrammarService.CreateGrammarTopicRequest(
                "WF-BAD-" + suffix, "Bad word family", "Bad word family", null, null,
                "Part 5", "ALL", "DRAFT", "Word family topic", "", null, null,
                "other", null, List.of("Part 5"), "MEDIUM", Map.of(), Map.of(),
                links, List.of(), List.of(), List.of(), List.of(), null)))
                .isInstanceOf(ResponseStatusException.class);
    }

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
    void blocksPublishingImportedAndLicensedQuestionsUntilReviewMetadataIsPresent() {
        String topicId = createTopic("Review metadata");
        for (String sourceType : List.of("AI_ASSISTED", "IMPORTED", "LICENSED")) {
            jdbc.update("UPDATE grammar_topics SET status = 'DRAFT', questions = (" +
                    "SELECT jsonb_agg(jsonb_build_object(" +
                    "'id', 'review-' || ? || '-' || qn, 'part', 'Part 5', " +
                    "'questionText', 'Select the correct answer for reviewed question ' || qn || '.', " +
                    "'options', jsonb_build_object('A','one','B','two','C','three','D','four'), " +
                    "'correctAnswer','A', 'explanation','This explanation is long enough to publish this question.', " +
                    "'sourceType', ?, 'reviewerId', ?, 'licenseNote', ?)) " +
                    "FROM generate_series(1, 10) qn) WHERE id = ?",
                    sourceType.toLowerCase(), sourceType,
                    "LICENSED".equals(sourceType) ? "reviewer-1" : "",
                    "LICENSED".equals(sourceType) ? "" : "source note", topicId);

            assertThatThrownBy(() -> grammarService.bulkUpdateStatus(List.of(topicId), "PUBLISHED"))
                    .isInstanceOf(ResponseStatusException.class)
                    .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                            .isEqualTo(HttpStatus.BAD_REQUEST));
            assertThat(statusOf(topicId)).isEqualTo("DRAFT");
        }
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
    void rejectsGrammarTopicsWithInvalidMetadataPartsAndExamples() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        var base = validCreateRequest("VALIDATION-" + suffix);

        assertInvalidTopic(copyTopic(base, base.titleVi(), base.titleEn(), base.part(), base.targetScore(), base.status(),
                " ", base.formula(), base.grammarGroup(), null, base.toeicParts(), base.difficulty(),
                base.theory(), base.metadata(), base.wordFamilyWords(), base.examples()));
        assertInvalidTopic(copyTopic(base, base.titleVi(), base.titleEn(), base.part(), "invalid", base.status(),
                base.summary(), base.formula(), base.grammarGroup(), null, base.toeicParts(), base.difficulty(),
                base.theory(), base.metadata(), base.wordFamilyWords(), base.examples()));
        assertInvalidTopic(copyTopic(base, base.titleVi(), base.titleEn(), base.part(), base.targetScore(), "LIVE",
                base.summary(), base.formula(), base.grammarGroup(), null, base.toeicParts(), base.difficulty(),
                base.theory(), base.metadata(), base.wordFamilyWords(), base.examples()));
        assertInvalidTopic(copyTopic(base, base.titleVi(), base.titleEn(), base.part(), base.targetScore(), base.status(),
                base.summary(), base.formula(), base.grammarGroup(), null, base.toeicParts(), "EXTREME",
                base.theory(), base.metadata(), base.wordFamilyWords(), base.examples()));
        assertInvalidTopic(copyTopic(base, base.titleVi(), base.titleEn(), "Part 9", base.targetScore(), base.status(),
                base.summary(), base.formula(), base.grammarGroup(), null, base.toeicParts(), base.difficulty(),
                base.theory(), base.metadata(), base.wordFamilyWords(), base.examples()));
        assertInvalidTopic(copyTopic(base, base.titleVi(), base.titleEn(), base.part(), base.targetScore(), base.status(),
                base.summary(), base.formula(), base.grammarGroup(), null, List.of("Part 5", "Part 5"), base.difficulty(),
                base.theory(), base.metadata(), base.wordFamilyWords(), base.examples()));
        assertInvalidTopic(copyTopic(base, base.titleVi(), base.titleEn(), base.part(), base.targetScore(), base.status(),
                base.summary(), "x".repeat(5001), base.grammarGroup(), null, base.toeicParts(), base.difficulty(),
                base.theory(), base.metadata(), base.wordFamilyWords(), base.examples()));

        Map<String, String> oversizedTheory = new java.util.HashMap<>();
        for (int i = 0; i < 31; i++) oversizedTheory.put("key" + i, "value");
        assertInvalidTopic(copyTopic(base, base.titleVi(), base.titleEn(), base.part(), base.targetScore(), base.status(),
                base.summary(), base.formula(), base.grammarGroup(), null, base.toeicParts(), base.difficulty(),
                oversizedTheory, base.metadata(), base.wordFamilyWords(), base.examples()));

        Map<String, Object> oversizedMetadata = new java.util.HashMap<>();
        for (int i = 0; i < 31; i++) oversizedMetadata.put("key" + i, "value");
        assertInvalidTopic(copyTopic(base, base.titleVi(), base.titleEn(), base.part(), base.targetScore(), base.status(),
                base.summary(), base.formula(), base.grammarGroup(), null, base.toeicParts(), base.difficulty(),
                base.theory(), oversizedMetadata, base.wordFamilyWords(), base.examples()));
        assertInvalidTopic(copyTopic(base, base.titleVi(), base.titleEn(), base.part(), base.targetScore(), base.status(),
                base.summary(), base.formula(), base.grammarGroup(), null, base.toeicParts(), base.difficulty(),
                base.theory(), base.metadata(), base.wordFamilyWords(), List.of(Map.of("sentence", "English only"))));
        assertInvalidTopic(copyTopic(base, base.titleVi(), base.titleEn(), base.part(), base.targetScore(), base.status(),
                base.summary(), base.formula(), "other", null, base.toeicParts(), base.difficulty(),
                base.theory(), base.metadata(), List.of(Map.of("vocabularyItemId", "unknown", "partOfSpeech", "Noun")),
                base.examples()));
        assertInvalidTopic(copyTopic(base, base.titleVi(), base.titleEn(), base.part(), base.targetScore(), base.status(),
                base.summary(), base.formula(), base.grammarGroup(), "missing-parent-" + suffix, base.toeicParts(),
                base.difficulty(), base.theory(), base.metadata(), base.wordFamilyWords(), base.examples()));
    }

    private GrammarService.CreateGrammarTopicRequest validCreateRequest(String code) {
        return new GrammarService.CreateGrammarTopicRequest(code, "Validation topic", "Validation topic", null, null,
                "Part 5", "ALL", "DRAFT", "A valid summary", "", null, null, "other", null,
                List.of("Part 5"), "MEDIUM", Map.of(), Map.of(), List.of(), List.of(), List.of(), List.of(), List.of(), null);
    }

    private GrammarService.CreateGrammarTopicRequest copyTopic(
            GrammarService.CreateGrammarTopicRequest base, String title, String titleEn, String part, String target,
            String status, String summary, String formula, String group, String parent, List<String> toeicParts,
            String difficulty, Map<String, String> theory, Map<String, Object> metadata,
            List<Map<String, Object>> wordFamily, List<Map<String, Object>> examples) {
        return new GrammarService.CreateGrammarTopicRequest(base.code() + "-" + UUID.randomUUID().toString().substring(0, 6),
                title, titleEn, null, null, part, target, status, summary, formula, null, null, group, parent,
                toeicParts, difficulty, theory, metadata, wordFamily, base.signalWords(), base.traps(), examples,
                base.questions(), null);
    }

    private void assertInvalidTopic(GrammarService.CreateGrammarTopicRequest request) {
        assertThatThrownBy(() -> grammarService.createTopic(request))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void validatesAndPersistsGrammarExampleAnnotationsAndGroupMetadata() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        Map<String, Object> annotation = Map.of(
                "start", 4, "end", 11, "selectedText", "studies", "kind", "grammar",
                "label", "Verb", "color", "blue", "explanation", "Third-person verb.");
        var examples = List.of(Map.<String, Object>of(
                "sentence", "She studies English.", "translation", "She studies English.",
                "analysis", "Subject and verb agreement.", "annotations", List.of(annotation)));
        var metadata = Map.<String, Object>of("groupValues", Map.of("other", Map.of("pattern", "S + V")));
        var request = new GrammarService.CreateGrammarTopicRequest(
                "FOPT-ANNOTATION-" + suffix, "Annotation topic", "Annotation topic", null, null,
                "Part 5", "ALL", "DRAFT", "Example annotations", "",
                "https://learnenglish.britishcouncil.org/grammar", null, "other", null,
                List.of("Part 5"), "MEDIUM", Map.of(), metadata, List.of(), List.of(), List.of(),
                examples, List.of(), null);

        var created = grammarService.createTopic(request);

        assertThat(created.sourceUrl()).isEqualTo("https://learnenglish.britishcouncil.org/grammar");
        assertThat(created.examples()).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT metadata->'groupValues'->'other'->>'pattern' FROM grammar_topics WHERE id = ?",
                String.class, created.id())).isEqualTo("S + V");
        assertThatThrownBy(() -> grammarService.createTopic(new GrammarService.CreateGrammarTopicRequest(
                "FOPT-BAD-ANNOTATION-" + suffix, "Bad annotation", null, null, null,
                "Part 5", "ALL", "DRAFT", "Bad example", "", null, null, "other", null,
                List.of("Part 5"), "MEDIUM", Map.of(), Map.of(), List.of(), List.of(), List.of(),
                List.of(Map.of("sentence", "She studies.", "translation", "She learns.",
                        "annotations", List.of(Map.of("start", 0, "end", 9, "selectedText", "wrong",
                                "kind", "grammar", "label", "Verb", "color", "blue")))), List.of(), null)))
                .isInstanceOf(ResponseStatusException.class);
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
    void softDeletesTopicWhenStudentProgressMustBePreservedAndRejectsArchivedDeletion() {
        String topicId = createTopic("Progress protected delete");
        UUID userId = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, email, password_hash, full_name, role, status) " +
                "VALUES (?, ?, 'unused', 'Lifecycle Student', 'STUDENT', 'ACTIVE')",
                userId, "lifecycle-" + userId + "@test.local");
        jdbc.update("INSERT INTO user_grammar_progress " +
                "(user_id, topic_id, completed_questions, total_questions, status, updated_at) " +
                "VALUES (?, ?, 1, 1, 'COMPLETED', now())", userId, topicId);

        grammarService.deleteTopic(topicId, new GrammarService.DeleteTopicRequest("NONE", null));
        assertThat(topicExists(topicId)).isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM grammar_topics WHERE id = ?", String.class, topicId))
                .isEqualTo("ARCHIVED");
        assertThat(jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM grammar_topics WHERE id = ?",
                Boolean.class, topicId)).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_grammar_progress WHERE topic_id = ?",
                Integer.class, topicId)).isEqualTo(1);

        assertThatThrownBy(() -> grammarService.deleteTopic(topicId, new GrammarService.DeleteTopicRequest("NONE", null)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));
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

    @Test
    void importsGrammarChildByParentIdAndNormalizesScalarExamples() throws Exception {
        String parentId = createTopic("Import parent");
        String parentTitle = jdbc.queryForObject("SELECT title FROM grammar_topics WHERE id = ?", String.class, parentId);
        String code = "COV-IMPORT-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        var payload = new com.fasterxml.jackson.databind.ObjectMapper().readTree("""
                {
                  "code":"%s", "title":"Imported child", "part":"PART_5", "targetScore":"ALL",
                  "status":"DRAFT", "summary":"Imported child summary", "grammarGroup":"other",
                  "difficulty":"MEDIUM", "toeicParts":["Part 5"], "theory":{}, "metadata":{},
                  "examples":[{"sentence":"She works.","translation":"She is employed."}],
                  "wordFamilyWords":[], "parentTopicId":"%s", "parentTitleVi":"%s"
                }
                """.formatted(code, parentId, parentTitle));

        grammarService.syncFromImportItem(payload);

        String importedId = jdbc.queryForObject("SELECT id FROM grammar_topics WHERE code = ?", String.class, code);
        var imported = grammarService.getTopic(importedId, null, true);
        assertThat(imported.parentTopicId()).isEqualTo(parentId);
        assertThat(imported.examples()).hasSize(1);
        assertThat(imported.examples().getFirst()).containsEntry("sentence", "She works.");

        var scalarPayload = payload.deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode) scalarPayload).withArray("examples").add("They work.");
        ((com.fasterxml.jackson.databind.node.ObjectNode) scalarPayload).put("code", code + "-SCALAR");
        assertThatThrownBy(() -> grammarService.syncFromImportItem(scalarPayload))
                .isInstanceOf(ResponseStatusException.class);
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

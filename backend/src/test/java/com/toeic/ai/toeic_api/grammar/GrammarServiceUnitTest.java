package com.toeic.ai.toeic_api.grammar;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;

class GrammarServiceUnitTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final GrammarService service = new GrammarService(jdbc);
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void validatesTopicFieldsMetadataAnnotationsAndWordFamilyBoundaries() {
        // Blank title / englishTitle
        assertBadRequest(topicReq(" ", "Eng", "Sum", "", "500+", "DRAFT", "BASIC", "Part 5", "tenses", List.of("Part 5"), null, null, null, null, null));
        // Blank summary
        assertBadRequest(topicReq("Tiêu đề", "Eng", " ", "", "500+", "DRAFT", "BASIC", "Part 5", "tenses", List.of("Part 5"), null, null, null, null, null));
        // Formula > 5000
        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "a".repeat(5001), "500+", "DRAFT", "BASIC", "Part 5", "tenses", List.of("Part 5"), null, null, null, null, null));
        // Invalid targetScore / status / difficulty / part
        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "", "999+", "DRAFT", "BASIC", "Part 5", "tenses", List.of("Part 5"), null, null, null, null, null));
        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "", "500+", "INVALID", "BASIC", "Part 5", "tenses", List.of("Part 5"), null, null, null, null, null));
        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "", "500+", "DRAFT", "HARDCORE", "Part 5", "tenses", List.of("Part 5"), null, null, null, null, null));
        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "", "500+", "DRAFT", "BASIC", "Part 9", "tenses", List.of("Part 5"), null, null, null, null, null));

        // Missing grammar category in DB
        when(jdbc.query(contains("FROM grammar_categories"), ArgumentMatchers.<ResultSetExtractor<Boolean>>any(), eq("missing")))
                .thenReturn(false);
        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "", "500+", "DRAFT", "BASIC", "Part 5", "missing", List.of("Part 5"), null, null, null, null, null));

        // Valid category for remaining checks
        when(jdbc.query(contains("FROM grammar_categories"), ArgumentMatchers.<ResultSetExtractor<Boolean>>any(), anyString()))
                .thenReturn(true);

        // Duplicate / invalid toeicParts
        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "", "500+", "DRAFT", "BASIC", "Part 5", "tenses", List.of("Part 5", "Part 5"), null, null, null, null, null));

        // Missing parentTopicId
        when(jdbc.query(contains("FROM grammar_topics WHERE id = ?"), ArgumentMatchers.<ResultSetExtractor<Boolean>>any(), eq("p-missing")))
                .thenReturn(false);
        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "", "500+", "DRAFT", "BASIC", "Part 5", "tenses", List.of("Part 5"), "p-missing", null, null, null, null));

        // Theory value > 5000
        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "", "500+", "DRAFT", "BASIC", "Part 5", "tenses", List.of("Part 5"), null,
                Map.of("k", "x".repeat(5001)), null, null, null));

        // Metadata > 30 keys or invalid groupValues key
        Map<String, Object> bigMeta = new HashMap<>();
        for (int i = 0; i < 31; i++) bigMeta.put("k" + i, "v");
        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "", "500+", "DRAFT", "BASIC", "Part 5", "tenses", List.of("Part 5"), null,
                null, bigMeta, null, null));
        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "", "500+", "DRAFT", "BASIC", "Part 5", "tenses", List.of("Part 5"), null,
                null, Map.of("groupValues", Map.of("tenses", Map.of("1invalid", "v"))), null, null));

        // Examples validation & annotations validation
        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "", "500+", "DRAFT", "BASIC", "Part 5", "tenses", List.of("Part 5"), null,
                null, null, List.of(Map.of("sentence", "", "translation", "Dịch")), null));
        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "", "500+", "DRAFT", "BASIC", "Part 5", "tenses", List.of("Part 5"), null,
                null, null, List.of(Map.of("sentence", "She works.", "translation", "Cô ấy làm việc.", "annotations", "not-a-list")), null));
        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "", "500+", "DRAFT", "BASIC", "Part 5", "tenses", List.of("Part 5"), null,
                null, null, List.of(Map.of("sentence", "She works.", "translation", "Cô ấy làm việc.",
                        "annotations", List.of(Map.of("start", 0, "end", 3, "selectedText", "Wrong", "kind", "grammar", "label", "S", "color", "blue")))), null));

        // Word family only allowed for parts_of_speech, max 100
        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "", "500+", "DRAFT", "BASIC", "Part 5", "tenses", List.of("Part 5"), null,
                null, null, null, List.of(Map.of("vocabularyItemId", "w-1", "partOfSpeech", "Noun"))));
        List<Map<String, Object>> tooManyWords = new ArrayList<>();
        for (int i = 0; i < 101; i++) tooManyWords.add(Map.of("vocabularyItemId", "w-" + i, "partOfSpeech", "Noun"));
        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "", "500+", "DRAFT", "BASIC", "Part 5", "parts_of_speech", List.of("Part 5"), null,
                null, null, null, tooManyWords));
    }

    @Test
    void validatesResolveImportParentErrorPathsAndSyncPublishedImports() {
        // Parent not found by ID
        when(jdbc.query(contains("SELECT id FROM grammar_topics WHERE id = ?"), ArgumentMatchers.<RowMapper<String>>any(), eq("p-404")))
                .thenReturn(List.of());
        assertThatThrownBy(() -> service.syncFromImportItem(mapper.valueToTree(Map.of(
                "title", "Child", "englishTitle", "Child", "summary", "Sum", "grammarGroup", "tenses",
                "parentTopicId", "p-404"))))
                .isInstanceOf(ResponseStatusException.class);

        // Duplicate parent by title
        when(jdbc.query(contains("LOWER(TRIM(title))"), ArgumentMatchers.<RowMapper<String>>any(), eq("Dup Parent")))
                .thenReturn(List.of("p-1", "p-2"));
        assertThatThrownBy(() -> service.syncFromImportItem(mapper.valueToTree(Map.of(
                "title", "Child", "englishTitle", "Child", "summary", "Sum", "grammarGroup", "tenses",
                "parentTitleVi", "Dup Parent"))))
                .isInstanceOf(ResponseStatusException.class);

        // Archived parent
        when(jdbc.query(contains("SELECT id FROM grammar_topics WHERE id = ?"), ArgumentMatchers.<RowMapper<String>>any(), eq("p-arch")))
                .thenReturn(List.of("p-arch"));
        when(jdbc.query(contains("SELECT status FROM grammar_topics"), ArgumentMatchers.<RowMapper<String>>any(), eq("p-arch")))
                .thenReturn(List.of("ARCHIVED"));
        assertThatThrownBy(() -> service.syncFromImportItem(mapper.valueToTree(Map.of(
                "title", "Child", "englishTitle", "Child", "summary", "Sum", "grammarGroup", "tenses",
                "parentTopicId", "p-arch"))))
                .isInstanceOf(ResponseStatusException.class);

        // Mismatched parentTopicId and parentTitleVi
        when(jdbc.query(contains("SELECT id FROM grammar_topics WHERE id = ?"), ArgumentMatchers.<RowMapper<String>>any(), eq("p-ok")))
                .thenReturn(List.of("p-ok"));
        when(jdbc.query(contains("SELECT status FROM grammar_topics"), ArgumentMatchers.<RowMapper<String>>any(), eq("p-ok")))
                .thenReturn(List.of("PUBLISHED"));
        when(jdbc.query(contains("AND LOWER(TRIM(title)) = LOWER(TRIM(?))"), ArgumentMatchers.<ResultSetExtractor<Boolean>>any(), eq("p-ok"), eq("Wrong Title")))
                .thenReturn(false);
        assertThatThrownBy(() -> service.syncFromImportItem(mapper.valueToTree(Map.of(
                "title", "Child", "englishTitle", "Child", "summary", "Sum", "grammarGroup", "tenses",
                "parentTopicId", "p-ok", "parentTitleVi", "Wrong Title"))))
                .isInstanceOf(ResponseStatusException.class);

        // syncPublishedImports ignores malformed JSON gracefully
        when(jdbc.query(contains("FROM imported_content WHERE content_type = 'GRAMMAR'"), ArgumentMatchers.<RowMapper<String>>any()))
                .thenReturn(List.of("not-valid-json", "{}"));
        service.syncPublishedImports();
        verify(jdbc).query(contains("FROM imported_content WHERE content_type = 'GRAMMAR'"), ArgumentMatchers.<RowMapper<String>>any());
    }

    @Test
    void validatesDetailedExampleAnnotationsAndWordFamilySyncErrorPaths() {
        when(jdbc.query(contains("FROM grammar_categories"), ArgumentMatchers.<ResultSetExtractor<Boolean>>any(), anyString()))
                .thenReturn(true);

        // Non-map annotation, missing start/end, float start, invalid kind, blank label, invalid color
        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "", "500+", "DRAFT", "BASIC", "Part 5", "tenses", List.of("Part 5"), null,
                null, null, List.of(Map.of("sentence", "She works.", "translation", "Dịch", "annotations", List.of("not-map"))), null));
        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "", "500+", "DRAFT", "BASIC", "Part 5", "tenses", List.of("Part 5"), null,
                null, null, List.of(Map.of("sentence", "She works.", "translation", "Dịch",
                        "annotations", List.of(Map.of("start", "0", "end", 3)))), null));
        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "", "500+", "DRAFT", "BASIC", "Part 5", "tenses", List.of("Part 5"), null,
                null, null, List.of(Map.of("sentence", "She works.", "translation", "Dịch",
                        "annotations", List.of(Map.of("start", 0.5, "end", 3, "selectedText", "She", "kind", "grammar", "label", "S", "color", "blue")))), null));
        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "", "500+", "DRAFT", "BASIC", "Part 5", "tenses", List.of("Part 5"), null,
                null, null, List.of(Map.of("sentence", "She works.", "translation", "Dịch",
                        "annotations", List.of(Map.of("start", 0, "end", 3, "selectedText", "She", "kind", "bad", "label", "S", "color", "blue")))), null));
        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "", "500+", "DRAFT", "BASIC", "Part 5", "tenses", List.of("Part 5"), null,
                null, null, List.of(Map.of("sentence", "She works.", "translation", "Dịch",
                        "annotations", List.of(Map.of("start", 0, "end", 3, "selectedText", "She", "kind", "grammar", "label", "S", "color", "pink")))), null));

        // Valid annotation + syncWordFamilyWords error paths (null entry, duplicate id, missing vocab item)
        List<Map<String, Object>> validExample = List.of(Map.of("sentence", "She works.", "translation", "Dịch",
                "annotations", List.of(Map.of("start", 0, "end", 3, "selectedText", "She", "kind", "grammar", "label", "Subject", "color", "blue"))));

        List<Map<String, Object>> withNull = new ArrayList<>();
        withNull.add(null);
        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "", "500+", "DRAFT", "BASIC", "Part 5", "parts_of_speech", List.of("Part 5"), null,
                null, Map.of("groupValues", Map.of("parts_of_speech", Map.of("validKey", "val"))), validExample, withNull));

        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "", "500+", "DRAFT", "BASIC", "Part 5", "parts_of_speech", List.of("Part 5"), null,
                null, null, validExample, List.of(
                        Map.of("vocabularyItemId", "w-1", "partOfSpeech", "Noun"),
                        Map.of("vocabularyItemId", "w-1", "partOfSpeech", "Verb"))));

        when(jdbc.query(contains("FROM vocabulary_items WHERE id = ?"), ArgumentMatchers.<ResultSetExtractor<Boolean>>any(), eq("w-missing")))
                .thenReturn(false);
        assertBadRequest(topicReq("Tiêu đề", "Eng", "Sum", "", "500+", "DRAFT", "BASIC", "Part 5", "parts_of_speech", List.of("Part 5"), null,
                null, null, validExample, List.of(Map.of("vocabularyItemId", "w-missing", "partOfSpeech", "Noun"))));
    }

    @Test
    void validatesPublishRulesBulkStatusReturnToDraftSaveAttemptAndBritishCouncilUrl() {
        // bulkUpdateStatus: empty list no-op, invalid status -> 400, missing topic -> 404
        service.bulkUpdateStatus(List.of(), "DRAFT");
        assertThatThrownBy(() -> service.bulkUpdateStatus(List.of("t-1"), "ARCHIVED"))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
        when(jdbc.query(contains("SELECT status FROM grammar_topics"), ArgumentMatchers.<RowMapper<String>>any(), eq("t-404")))
                .thenReturn(List.of());
        assertThatThrownBy(() -> service.bulkUpdateStatus(List.of("t-404"), "PUBLISHED"))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");

        // returnTopicToDraft on ARCHIVED -> 409
        when(jdbc.query(contains("SELECT status FROM grammar_topics"), ArgumentMatchers.<RowMapper<String>>any(), eq("t-arch")))
                .thenReturn(List.of("ARCHIVED"));
        assertThatThrownBy(() -> service.returnTopicToDraft("t-arch"))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");

        // saveAttempt: null user -> 401, blank fields -> 400, missing topic -> 404
        assertThatThrownBy(() -> service.saveAttempt(null, new GrammarService.SaveGrammarAttemptRequest("t", "q", "A", "PRACTICE", 100, "e1")))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("401");
        assertThatThrownBy(() -> service.saveAttempt(java.util.UUID.randomUUID(), new GrammarService.SaveGrammarAttemptRequest(" ", "q", "A", "PRACTICE", 100, "e1")))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
        when(jdbc.queryForObject("SELECT count(*) FROM grammar_topics WHERE id = ?", Integer.class, "t-missing")).thenReturn(0);
        assertThatThrownBy(() -> service.saveAttempt(java.util.UUID.randomUUID(), new GrammarService.SaveGrammarAttemptRequest("t-missing", "q", "A", "PRACTICE", 100, "e1")))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");

        // British Council URL validation on createTopic
        when(jdbc.query(contains("FROM grammar_categories"), ArgumentMatchers.<ResultSetExtractor<Boolean>>any(), anyString()))
                .thenReturn(true);
        assertThatThrownBy(() -> service.createTopic(new GrammarService.CreateGrammarTopicRequest(
                null, "Tiêu đề", "Title", "Tiêu đề", "Title", "Part 5", "500+", "DRAFT", "Summary", "",
                "http://evil.example.com/grammar", null, "tenses", null, List.of("Part 5"), "BASIC",
                null, null, null, List.of(), List.of(), List.of(), List.of(), 0)))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("britishcouncil");

        // Publish validation via createTopic(status=PUBLISHED): minQuestions, invalid question fields, AI_ASSISTED without reviewer, LICENSED without licenseNote
        when(jdbc.query(contains("SELECT EXISTS(SELECT 1 FROM grammar_topics WHERE parent_topic_id"), ArgumentMatchers.<ResultSetExtractor<Boolean>>any(), any()))
                .thenReturn(false);
        when(jdbc.query(contains("SELECT EXISTS(SELECT 1 FROM grammar_topic_questions"), ArgumentMatchers.<ResultSetExtractor<Boolean>>any(), any()))
                .thenReturn(false);
        when(jdbc.queryForObject(contains("min_questions_to_publish"), eq(Integer.class), any()))
                .thenReturn(1);

        Map<String, String> opts = Map.of("A", "1", "B", "2", "C", "3", "D", "4");
        List<Map<String, Object>> badQuestions = List.of(
                Map.of("options", opts, "correctAnswer", "A", "explanation", "Long enough explanation text here.", "part", "Part 5"),
                Map.of("stem", "Choose", "options", Map.of("A", "1"), "correctAnswer", "A", "explanation", "Long enough explanation text here.", "part", "Part 5"),
                Map.of("stem", "Choose", "options", opts, "correctAnswer", "Z", "explanation", "Long enough explanation text here.", "part", "Part 5"),
                Map.of("stem", "Choose", "options", opts, "correctAnswer", "A", "explanation", "", "part", "Part 5"),
                Map.of("stem", "Choose", "options", opts, "correctAnswer", "A", "explanation", "Long enough explanation text here.", "part", "Part 9"),
                Map.of("stem", "Choose", "options", opts, "correctAnswer", "A", "explanation", "Short", "part", "Part 5"),
                Map.of("stem", "Choose", "options", opts, "correctAnswer", "A", "explanation", "Long enough explanation text here.", "part", "Part 5", "sourceType", "AI_ASSISTED"),
                Map.of("stem", "Choose", "options", opts, "correctAnswer", "A", "explanation", "Long enough explanation text here.", "part", "Part 5", "sourceType", "LICENSED"));
        for (Map<String, Object> q : badQuestions) {
            assertThatThrownBy(() -> service.createTopic(new GrammarService.CreateGrammarTopicRequest(
                    null, "Tiêu đề", "Title", "Tiêu đề", "Title", "Part 5", "500+", "PUBLISHED", "Summary", "",
                    "https://learnenglish.britishcouncil.org/grammar", null, "tenses", null, List.of("Part 5"), "BASIC",
                    null, null, null, List.of(), List.of(), List.of(), List.of(q), 0)))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
        }
    }

    private void assertBadRequest(GrammarService.CreateGrammarTopicRequest req) {
        assertThatThrownBy(() -> service.createTopic(req))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("400");
    }

    private GrammarService.CreateGrammarTopicRequest topicReq(
            String title, String englishTitle, String summary, String formula, String targetScore,
            String status, String difficulty, String part, String grammarGroup, List<String> toeicParts,
            String parentTopicId, Map<String, String> theory, Map<String, Object> metadata,
            List<Map<String, Object>> examples, List<Map<String, Object>> wordFamilyWords) {
        return new GrammarService.CreateGrammarTopicRequest(
                null, title, englishTitle, title, englishTitle, part, targetScore, status, summary, formula,
                null, null, grammarGroup, parentTopicId, toeicParts, difficulty, theory, metadata,
                wordFamilyWords, List.of(), List.of(), examples, List.of(), 0);
    }
}

package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.toeic.ai.toeic_api.aireview.AiContentGenerationService;
import com.toeic.ai.toeic_api.audit.AuditLogService;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.TaskExecutor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;

class QuestionBankVocabularyAiJobServiceTest {
    private JdbcTemplate jdbc;
    private AiContentGenerationService aiService;
    private QuestionSourceChangeGateway sourceChangeGateway;
    private AuditLogService auditLogService;
    private TaskExecutor executor;
    private QuestionBankVocabularyAiJobService service;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final UUID adminId = UUID.randomUUID();
    private final UUID jobId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        aiService = mock(AiContentGenerationService.class);
        sourceChangeGateway = mock(QuestionSourceChangeGateway.class);
        auditLogService = mock(AuditLogService.class);
        executor = Runnable::run;
        service = new QuestionBankVocabularyAiJobService(
                jdbc, aiService, sourceChangeGateway, auditLogService, executor);
    }

    @Test
    void startRejectsUnauthorizedOrInvalidRequests() {
        assertThatThrownBy(() -> service.start(new QuestionBankVocabularyAiJobService.StartRequest("set-1", null, 5), null))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        assertThatThrownBy(() -> service.start(new QuestionBankVocabularyAiJobService.StartRequest(null, null, 0), adminId))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.start(new QuestionBankVocabularyAiJobService.StartRequest(null, null, 21), adminId))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.start(new QuestionBankVocabularyAiJobService.StartRequest(" ", List.of(), 5), adminId))
                .isInstanceOf(ResponseStatusException.class);

        List<String> twentyOne = java.util.stream.IntStream.range(0, 21).mapToObj(i -> "w-" + i).toList();
        assertThatThrownBy(() -> service.start(new QuestionBankVocabularyAiJobService.StartRequest(null, twentyOne, 5), adminId))
                .isInstanceOf(ResponseStatusException.class);

        when(jdbc.queryForList(contains("FROM vocabulary_items"), any(Object[].class))).thenReturn(List.of());
        assertThatThrownBy(() -> service.start(new QuestionBankVocabularyAiJobService.StartRequest(null, List.of("w1"), 5), adminId))
                .isInstanceOf(ResponseStatusException.class);

        when(jdbc.queryForList(contains("WHERE w.set_id = ?"), eq("set-empty"), eq(5))).thenReturn(List.of());
        assertThatThrownBy(() -> service.start(new QuestionBankVocabularyAiJobService.StartRequest("set-empty", null, 5), adminId))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void processJobHandlesAcceptedRejectedSkippedAndFailedStates() throws Exception {
        when(jdbc.queryForObject(contains("requested_word_ids::text"), eq(String.class), eq(jobId)))
                .thenReturn("[\"w-skip\",\"w-few\",\"w-bad-ai\",\"w-null-sync\",\"w-ok\"]");
        when(jdbc.queryForObject(contains("requested_by"), eq(UUID.class), eq(jobId)))
                .thenReturn(adminId);

        // w-skip already generated
        when(jdbc.queryForObject(contains("SELECT EXISTS"), eq(Boolean.class), eq("VOCAB-WORD:w-skip"))).thenReturn(true);
        when(jdbc.queryForObject(contains("SELECT EXISTS"), eq(Boolean.class), eq("VOCAB-WORD:w-few"))).thenReturn(false);
        when(jdbc.queryForObject(contains("SELECT EXISTS"), eq(Boolean.class), eq("VOCAB-WORD:w-bad-ai"))).thenReturn(false);
        when(jdbc.queryForObject(contains("SELECT EXISTS"), eq(Boolean.class), eq("VOCAB-WORD:w-null-sync"))).thenReturn(false);
        when(jdbc.queryForObject(contains("SELECT EXISTS"), eq(Boolean.class), eq("VOCAB-WORD:w-ok"))).thenReturn(false);

        stubFindWord("w-few", "set-1", "budget", "A1");
        stubFindWord("w-bad-ai", "set-1", "deadline", "A2");
        stubFindWord("w-null-sync", "set-1", "invoice", "C1");
        stubFindWord("w-ok", "set-1", "approve", "C2");

        // Distractors: w-few gets 2 (<3), others get 3
        stubDistractors("w-few", "budget", List.of(
                wordRow("d1", "set-1", "d1", "B1"), wordRow("d2", "set-1", "d2", "B1")));
        List<Map<String, Object>> threeDistractors = List.of(
                wordRow("d1", "set-1", "alpha", "B1"),
                wordRow("d2", "set-1", "beta", "B1"),
                wordRow("d3", "set-1", "gamma", "B1"));
        stubDistractors("w-bad-ai", "deadline", threeDistractors);
        stubDistractors("w-null-sync", "invoice", threeDistractors);
        stubDistractors("w-ok", "approve", threeDistractors);

        // AI responses
        var invalidPayload = objectMapper.readTree("{\"question\":\"Choose\",\"options\":{\"A\":\"x\",\"B\":\"y\"}}");
        when(aiService.generateRawVocabularyQuestion(eq("deadline"), any(), any(), any()))
                .thenReturn(new AiContentGenerationService.RawVocabularyQuestion(invalidPayload, "gemini", "v1"));

        var arrayPayload = objectMapper.readTree("""
                {"question":"Please ___ the report today.","options":[
                  {"id":"A","text":"sign","isCorrect":true},
                  {"id":"B","text":"run","isCorrect":false},
                  {"id":"C","text":"walk","isCorrect":false},
                  {"id":"D","text":"sleep","isCorrect":false}
                ],"correctAnswer":"A","explanation":"Ok"}
                """);
        when(aiService.generateRawVocabularyQuestion(eq("invoice"), any(), any(), any()))
                .thenReturn(new AiContentGenerationService.RawVocabularyQuestion(arrayPayload, "gemini", "v1"));
        when(aiService.generateRawVocabularyQuestion(eq("approve"), any(), any(), any()))
                .thenReturn(new AiContentGenerationService.RawVocabularyQuestion(arrayPayload, "gemini", "v1"));

        var emptyOutcome = mock(QuestionBankAggregationService.SyncOutcome.class);
        when(emptyOutcome.syncedQuestionIds()).thenReturn(List.of());
        var okOutcome = mock(QuestionBankAggregationService.SyncOutcome.class);
        when(okOutcome.syncedQuestionIds()).thenReturn(List.of(99L));
        when(sourceChangeGateway.publishAndSync(eq("VOCAB_AI_GENERATED"), eq("VOCAB-WORD:w-null-sync"), any(), any()))
                .thenReturn(emptyOutcome);
        when(sourceChangeGateway.publishAndSync(eq("VOCAB_AI_GENERATED"), eq("VOCAB-WORD:w-ok"), any(), any()))
                .thenReturn(okOutcome);

        service.processJob(jobId);

        verify(jdbc).update(contains("SET status = 'COMPLETED'"), eq(3), eq(1), eq(3), anyString(), eq(jobId));
        verify(auditLogService).record(eq(adminId), eq("QB_VOCAB_AI_JOB_COMPLETED"),
                eq("QUESTION_BANK_VOCABULARY_AI_JOB"), eq(jobId), contains("accepted=1"), eq(null));

        // Failure path when job query throws
        when(jdbc.queryForObject(contains("requested_word_ids::text"), eq(String.class), eq(jobId)))
                .thenThrow(new RuntimeException("db error"));
        service.processJob(jobId);
        verify(jdbc).update(contains("SET status = 'FAILED'"), eq(jobId));
    }

    private void stubFindWord(String id, String setId, String word, String level) {
        when(jdbc.queryForObject(contains("WHERE w.id = ?"), org.mockito.ArgumentMatchers.<RowMapper<Object>>any(), eq(id)))
                .thenAnswer(inv -> {
                    RowMapper<?> mapper = inv.getArgument(1);
                    return mapper.mapRow(mockWordRs(wordRow(id, setId, word, level)), 0);
                });
    }

    private void stubDistractors(String targetId, String targetWord, List<Map<String, Object>> rows) {
        when(jdbc.query(contains("AND w.id <> ?"), org.mockito.ArgumentMatchers.<RowMapper<Object>>any(),
                eq("set-1"), eq(targetId), eq(targetWord)))
                .thenAnswer(inv -> {
                    RowMapper<?> mapper = inv.getArgument(1);
                    List<Object> out = new java.util.ArrayList<>();
                    for (int i = 0; i < rows.size(); i++) {
                        out.add(mapper.mapRow(mockWordRs(rows.get(i)), i));
                    }
                    return out;
                });
    }

    private static ResultSet mockWordRs(Map<String, Object> row) throws SQLException {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("id")).thenReturn((String) row.get("id"));
        when(rs.getString("set_id")).thenReturn((String) row.get("set_id"));
        when(rs.getString("set_status")).thenReturn((String) row.get("set_status"));
        when(rs.getString("word")).thenReturn((String) row.get("word"));
        when(rs.getString("meaning")).thenReturn((String) row.get("meaning"));
        when(rs.getString("example")).thenReturn((String) row.get("example"));
        when(rs.getString("level")).thenReturn((String) row.get("level"));
        return rs;
    }

    private static Map<String, Object> wordRow(String id, String setId, String word, String level) {
        return Map.of(
                "id", id,
                "set_id", setId,
                "set_status", "PUBLISHED",
                "word", word,
                "meaning", "meaning of " + word,
                "example", "example of " + word,
                "level", level);
    }
}


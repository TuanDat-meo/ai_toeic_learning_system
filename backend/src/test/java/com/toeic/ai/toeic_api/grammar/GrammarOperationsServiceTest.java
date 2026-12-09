package com.toeic.ai.toeic_api.grammar;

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
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class GrammarOperationsServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final GrammarOperationsService service = new GrammarOperationsService(jdbc);

    @Test
    void rejectsInvalidReportAndBookmarkInputsBeforeDatabaseAccess() {
        assertThatThrownBy(() -> service.createReport(UUID.randomUUID(), null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.createReport(UUID.randomUUID(), new GrammarOperationsService.QuestionReportRequest(" ", "OTHER", "text")))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.handleReport(1L, UUID.randomUUID(), new GrammarOperationsService.UpdateReportRequest("CLOSED")))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.setBookmark(UUID.randomUUID(), null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.setBookmark(UUID.randomUUID(), new GrammarOperationsService.BookmarkRequest("QUESTION", " ", null)))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.setBookmark(UUID.randomUUID(), new GrammarOperationsService.BookmarkRequest("OTHER", "id", null)))
                .isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(jdbc);
    }

    @Test
    void handlesEmptySearchAndTrapAnalysis() {
        assertThat(service.search(UUID.randomUUID(), "  ")).containsKeys("topics", "rules", "questions");
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());
        var traps = service.trapAnalysis(UUID.randomUUID());
        assertThat(traps).containsEntry("hasData", false).containsEntry("questions", List.of());
        verify(jdbc).queryForList(anyString(), any(Object[].class));
    }

    @Test
    void providesDefaultUserSettingsAndClampsSavedValues() {
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());
        UUID userId = UUID.randomUUID();
        assertThat(service.getUserSettings(userId)).containsEntry("dailyTargetMinutes", 20)
                .containsEntry("fontScale", 100).containsEntry("timezone", "Asia/Ho_Chi_Minh");

        var result = service.putUserSettings(userId,
                new GrammarOperationsService.UserSettingsRequest(500, true, null, "UTC", false, 10));
        assertThat(result).containsEntry("dailyTargetMinutes", 20);
        org.mockito.ArgumentCaptor<Object[]> args = org.mockito.ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(anyString(), args.capture());
        assertThat(args.getValue()).contains(240, 90);
    }

    @Test
    void usesEmptyStateForTodayAndClampsAdminPaginationAndSort() {
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(0);
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());
        UUID userId = UUID.randomUUID();
        var today = service.today(userId);
        assertThat(today).containsEntry("newLearner", true);
        assertThat(today.get("resume")).isEqualTo(Map.of());

        var page = service.pagedAdminTopics(-3, 500, "all", " SQL ", "unsafe-column");
        assertThat(page).containsEntry("page", 0).containsEntry("size", 100).containsEntry("total", 0);
        verify(jdbc).queryForList(org.mockito.ArgumentMatchers.contains("ORDER BY order_index DESC"), any(Object[].class));
    }

    @Test
    void rejectsInvalidPassageAndRulePayloads() {
        assertThatThrownBy(() -> service.createPassage(UUID.randomUUID(), null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.createPassage(UUID.randomUUID(), new GrammarOperationsService.PassageRequest("PART5", "text", null)))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.createPassage(UUID.randomUUID(), new GrammarOperationsService.PassageRequest("PART6", " ", null)))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.createRule(UUID.randomUUID(), null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.createRule(UUID.randomUUID(), new GrammarOperationsService.RuleRequest(" ", "x", "name", null, null)))
                .isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(jdbc);
    }

    @Test
    void rejectsMissingPassageOrRuleDuringLinkOperations() {
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(0);
        assertThatThrownBy(() -> service.linkPassage("missing", List.of("q1"))).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.linkRule("missing", List.of("q1"))).isInstanceOf(ResponseStatusException.class);
        verify(jdbc, org.mockito.Mockito.times(2)).queryForObject(anyString(), eq(Integer.class), any(Object[].class));
    }

    @Test
    void rejectsDuplicateQuestionReportsAndPersistsBookmarkLifecycle() {
        UUID userId = UUID.randomUUID();
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(userId), eq("q-1"))).thenReturn(1);
        assertThatThrownBy(() -> service.createReport(userId,
                new GrammarOperationsService.QuestionReportRequest("q-1", "TYPO", "A typo")))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");
        verify(jdbc, org.mockito.Mockito.never()).update(anyString(), any(Object[].class));

        service.setBookmark(userId, new GrammarOperationsService.BookmarkRequest("QUESTION", "q-1", "Review later"));
        service.removeBookmark(userId, "QUESTION", "q-1");
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<org.springframework.jdbc.core.RowMapper<GrammarOperationsService.BookmarkView>>any(), eq(userId)))
                .thenReturn(List.of());
        assertThat(service.bookmarks(userId)).isEmpty();
        verify(jdbc).update(org.mockito.ArgumentMatchers.contains("ON CONFLICT (user_id, target_type, target_id)"),
                eq(userId), eq("QUESTION"), eq("q-1"), eq("Review later"));
        verify(jdbc).update("DELETE FROM grammar_bookmark WHERE user_id = ? AND target_type = ? AND target_id = ?",
                userId, "QUESTION", "q-1");
    }

    @Test
    void recommendsTheCurrentTopicWhenAResumeAndWeakRuleSignalsExist() {
        UUID userId = UUID.randomUUID();
        UUID topicId = UUID.randomUUID();
        Map<String, Object> resume = Map.of("id", topicId, "title", "Verb Tenses", "completed_questions", 4);
        when(jdbc.queryForObject(org.mockito.ArgumentMatchers.contains("grammar_review_schedule"), eq(Integer.class), eq(userId)))
                .thenReturn(2);
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("LEFT JOIN user_grammar_progress"), eq(userId)))
                .thenReturn(List.of(resume));
        when(jdbc.queryForObject(org.mockito.ArgumentMatchers.contains("count(DISTINCT r.id)"), eq(Integer.class), eq(userId)))
                .thenReturn(1);
        when(jdbc.queryForObject(org.mockito.ArgumentMatchers.contains("FROM grammar_attempt WHERE user_id"), eq(Integer.class), eq(userId)))
                .thenReturn(5);

        Map<String, Object> result = service.today(userId);

        assertThat(result).containsEntry("newLearner", false);
        assertThat(result.get("resume")).isEqualTo(Map.of("topicId", topicId, "title", "Verb Tenses", "completedQuestions", 4));
        assertThat(result.get("suggestion").toString()).contains(topicId.toString());
    }

    @Test
    void searchesAcrossTopicsRulesAndQuestionsUsingNormalizedPattern() {
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("FROM grammar_topics"), eq("%rare term%"), eq("%rare term%"), eq("%rare term%")))
                .thenReturn(List.of(Map.of("id", "t1")));
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("FROM grammar_rule"), eq("%rare term%"), eq("%rare term%")))
                .thenReturn(List.of(Map.of("id", "r1")));
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("CROSS JOIN LATERAL"), eq("%rare term%")))
                .thenReturn(List.of(Map.of("question_id", "q1")));

        var result = service.search(UUID.randomUUID(), "  Rare Term  ");

        assertThat(result.get("topics")).isEqualTo(List.of(Map.of("id", "t1")));
        assertThat(result.get("rules")).isEqualTo(List.of(Map.of("id", "r1")));
        assertThat(result.get("questions")).isEqualTo(List.of(Map.of("question_id", "q1")));
    }

    @Test
    void validatesCachesAndCollectsFeedbackForAiExplanations() {
        UUID actorId = UUID.randomUUID();
        assertThatThrownBy(() -> service.cacheAiExplanation(actorId, null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.cacheAiExplanation(actorId,
                new GrammarOperationsService.AiExplanationRequest("", "A", "model", "v2", "content", 12, 0.01)))
                .isInstanceOf(ResponseStatusException.class);

        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(42L);
        var cached = service.cacheAiExplanation(actorId,
                new GrammarOperationsService.AiExplanationRequest("q-1", "A", " ", " ", "Explanation", 12, 0.01));
        assertThat(cached.id()).isEqualTo(42L);
        assertThat(cached.model()).isEqualTo("UNKNOWN");
        assertThat(cached.promptVersion()).isEqualTo("v1");
        assertThat(cached.tokenCount()).isEqualTo(12);
        verify(jdbc).update(org.mockito.ArgumentMatchers.contains("ON CONFLICT(question_id, selected_option, prompt_version)"),
                eq("q-1"), eq("A"), eq("UNKNOWN"), eq("v1"), eq("Explanation"), eq(12), eq(0.01));

        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(99L))).thenReturn(0);
        assertThatThrownBy(() -> service.feedbackAiExplanation(99L, actorId,
                new GrammarOperationsService.AiFeedbackRequest(true, false))).isInstanceOf(ResponseStatusException.class);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(42L))).thenReturn(1);
        assertThatThrownBy(() -> service.feedbackAiExplanation(42L, actorId, null)).isInstanceOf(ResponseStatusException.class);
        service.feedbackAiExplanation(42L, actorId, new GrammarOperationsService.AiFeedbackRequest(true, true));
        verify(jdbc).update(org.mockito.ArgumentMatchers.contains("ON CONFLICT(explanation_id, user_id)"),
                eq(42L), eq(actorId), eq(true), eq(true));
    }
}

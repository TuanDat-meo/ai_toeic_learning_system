package com.toeic.ai.toeic_api.grammar;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.toeic.ai.toeic_api.billing.ContentEntitlementGuard;
import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;

class GrammarControllerTest {
    private final GrammarService grammar = mock(GrammarService.class);
    private final GrammarSuggestionService suggestions = mock(GrammarSuggestionService.class);
    private final UserAccountService users = mock(UserAccountService.class);
    private final GrammarOperationsService operations = mock(GrammarOperationsService.class);
    private final GrammarController controller = new GrammarController(grammar, suggestions, users, operations);
    private final ContentEntitlementGuard guard = mock(ContentEntitlementGuard.class);
    private final UUID userId = UUID.randomUUID();
    private Authentication student;
    private Authentication reviewer;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(controller, "contentEntitlementGuard", guard);
        when(users.findManagedUser("student@example.test"))
                .thenReturn(new ManagedUser(userId, "student@example.test", "Student", "STUDENT", "ACTIVE", Instant.now()));
        student = UsernamePasswordAuthenticationToken.authenticated("student@example.test", "",
                List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));
        reviewer = UsernamePasswordAuthenticationToken.authenticated("student@example.test", "",
                List.of(new SimpleGrantedAuthority("ROLE_REVIEWER")));
    }

    @Test
    void delegatesTopicCategoryConfigAndLifecycleEndpoints() {
        controller.listTopics(null);
        controller.getTopic("topic-1", null);
        controller.getLearningConfig(null);
        controller.getAdminLearningConfig("topic-1");
        controller.putLearningConfig("topic-1", null, student);
        controller.listCategories();
        controller.createCategory(null);
        controller.updateCategory("custom", null);
        controller.deleteCategory("custom");
        controller.adminListTopics(null);
        controller.createTopic(draftTopic(), student);
        controller.createTopicWithNewParent(null);
        controller.suggestGrammarContent(null);
        controller.updateTopic("topic-1", draftUpdate(), student);
        controller.deleteTopic("topic-1");
        controller.getTopicLifecycleImpact("topic-1");
        controller.deleteTopic("topic-1", null);
        controller.archiveTopic("topic-1");
        controller.restoreTopic("topic-1");
        controller.addQuestion("topic-1", Map.of());
        controller.updateQuestion("topic-1", "q1", Map.of());
        controller.deleteQuestion("topic-1", "q1");
        controller.returnTopicToDraft("topic-1");
        controller.bulkUpdateStatus(null, student);
        controller.bulkDelete(null);

        verify(grammar).listTopics(null);
        verify(grammar).listAdminTopics(null);
        verify(grammar).createTopic(org.mockito.ArgumentMatchers.any());
        verify(grammar).archiveTopic("topic-1");
        verify(grammar).deleteQuestion("topic-1", "q1");
    }

    @Test
    void enforcesAuthenticationAndPublishingRoles() {
        assertUnauthorized(() -> controller.getResumeIndex("topic-1", null));
        assertUnauthorized(() -> controller.saveProgress(null, null));
        assertUnauthorized(() -> controller.createQuestionReport(null, null));
        assertUnauthorized(() -> controller.mineQuestionReports(null));
        assertUnauthorized(() -> controller.setBookmark(null, null));
        assertUnauthorized(() -> controller.bookmarks(null));
        assertUnauthorized(() -> controller.dueReviews(null));
        assertUnauthorized(() -> controller.analytics(null));
        assertUnauthorized(() -> controller.today(null));
        assertUnauthorized(() -> controller.pathSummary(null));
        assertUnauthorized(() -> controller.getGrammarSettings(null));
        assertUnauthorized(() -> controller.startExam(null, null));
        assertUnauthorized(() -> controller.getExam("exam-1", null));
        assertUnauthorized(() -> controller.submitExam("exam-1", null, null));

        assertThatThrownBy(() -> controller.createTopic(publishedTopic(), student))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> org.assertj.core.api.Assertions.assertThat(((ResponseStatusException) e).getStatusCode())
                        .isEqualTo(HttpStatus.FORBIDDEN));
        assertThatThrownBy(() -> controller.updateTopic("topic-1", publishedUpdate(), student))
                .isInstanceOf(ResponseStatusException.class);
        var publish = new GrammarService.BulkStatusRequest(List.of("topic-1"), "PUBLISHED");
        assertThatThrownBy(() -> controller.bulkUpdateStatus(publish, student))
                .isInstanceOf(ResponseStatusException.class);
        controller.createTopic(publishedTopic(), reviewer);
        controller.updateTopic("topic-1", publishedUpdate(), reviewer);
        controller.bulkUpdateStatus(publish, reviewer);
        verifyNoInteractions(operations);
    }

    @Test
    void routesAuthenticatedLearningAnalyticsAndAdminOperations() {
        controller.getResumeIndex("topic-1", student);
        controller.saveProgress(new GrammarService.SaveGrammarAttemptRequest("topic-1", "q1", "A", "PRACTICE", 5, "evt-1"), student);
        controller.createQuestionReport(null, student);
        controller.mineQuestionReports(student);
        controller.adminQuestionReports();
        controller.handleQuestionReport(1L, null, student);
        controller.setBookmark(null, student);
        controller.removeBookmark("topic", "topic-1", student);
        controller.bookmarks(student);
        controller.dueReviews(student);
        controller.analytics(student);
        controller.adminCoverage();
        controller.trapAnalysis(null);
        controller.today(student);
        controller.search("tense", student);
        controller.pathSummary(student);
        controller.getGrammarSettings(student);
        controller.putGrammarSettings(null, student);
        controller.pagedAdminTopics(2, 10, "DRAFT", "verb", "title");
        controller.createPassage(null, student);
        controller.passages();
        controller.rules(null);
        assertThatThrownBy(() -> controller.linkPassage("p1", Map.of())).isInstanceOf(ResponseStatusException.class);
        controller.linkPassage("p1", Map.of("questionIds", List.of(1, "q2")));
        controller.createRule(null, student);
        assertThatThrownBy(() -> controller.linkRule("r1", Map.of())).isInstanceOf(ResponseStatusException.class);
        controller.linkRule("r1", Map.of("questionIds", List.of("q1")));
        controller.cacheAiExplanation(null, student);
        controller.getAiExplanation("q1", "A", student);
        controller.feedbackAiExplanation(1L, null, student);
        controller.createRevision(null, student);
        controller.revisions("TOPIC", "topic-1");
        controller.restoreRevision("TOPIC", "topic-1", 1, student);
        controller.createImportBatch(null, student);
        controller.commitImportBatch("batch-1", student);
        controller.undoImportBatch("batch-1", student);

        verify(operations).removeBookmark(userId, "TOPIC", "topic-1");
        verify(operations).linkPassage("p1", List.of("1", "q2"));
        verify(operations).linkRule("r1", List.of("q1"));
        verify(operations).pagedAdminTopics(2, 10, "DRAFT", "verb", "title");
    }

    @Test
    void guardsGrammarTopicSearchAndExplanationContent() {
        controller.listTopics(student);
        controller.search("tense", student);
        controller.getAiExplanation("q1", "A", student);

        verify(guard, org.mockito.Mockito.times(3)).check(student, "GRAMMAR");
    }

    private void assertUnauthorized(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> org.assertj.core.api.Assertions.assertThat(((ResponseStatusException) e).getStatusCode())
                        .isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    private GrammarService.CreateGrammarTopicRequest draftTopic() {
        return new GrammarService.CreateGrammarTopicRequest(null, "Tiêu đề", "Title", null, null,
                "Part 5", "ALL", "DRAFT", "Summary", "", null, null, "other", null,
                List.of("Part 5"), "MEDIUM", Map.of(), Map.of(), List.of(), List.of(), List.of(), List.of(), List.of(), null);
    }

    private GrammarService.CreateGrammarTopicRequest publishedTopic() {
        var draft = draftTopic();
        return new GrammarService.CreateGrammarTopicRequest(draft.code(), draft.titleVi(), draft.titleEn(), draft.title(),
                draft.englishTitle(), draft.part(), draft.targetScore(), "PUBLISHED", draft.summary(), draft.formula(),
                draft.sourceUrl(), draft.sourceNotes(), draft.grammarGroup(), draft.parentTopicId(), draft.toeicParts(),
                draft.difficulty(), draft.theory(), draft.metadata(), draft.wordFamilyWords(), draft.signalWords(),
                draft.traps(), draft.examples(), draft.questions(), draft.orderIndex());
    }

    private GrammarService.UpdateGrammarTopicRequest draftUpdate() {
        return new GrammarService.UpdateGrammarTopicRequest(null, null, null, null, null, null, null, "DRAFT",
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    private GrammarService.UpdateGrammarTopicRequest publishedUpdate() {
        return new GrammarService.UpdateGrammarTopicRequest(null, null, null, null, null, null, null, "PUBLISHED",
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }
}

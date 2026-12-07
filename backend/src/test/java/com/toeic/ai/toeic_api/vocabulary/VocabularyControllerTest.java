package com.toeic.ai.toeic_api.vocabulary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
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

class VocabularyControllerTest {
    private final VocabularyService vocabulary = mock(VocabularyService.class);
    private final UserAccountService users = mock(UserAccountService.class);
    private final VocabularyController controller = new VocabularyController(vocabulary, users);
    private final ContentEntitlementGuard guard = mock(ContentEntitlementGuard.class);
    private final UUID userId = UUID.randomUUID();
    private Authentication student;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(controller, "contentEntitlementGuard", guard);
        when(users.findManagedUser("student@example.test"))
                .thenReturn(new ManagedUser(userId, "student@example.test", "Student", "STUDENT", "ACTIVE", Instant.now()));
        student = UsernamePasswordAuthenticationToken.authenticated("student@example.test", "",
                List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));
    }

    @Test
    void routesPublicAndAdminSetAndWordManagementEndpoints() {
        controller.listSets("TOEIC", null);
        controller.listSetSummaries("TOEIC");
        controller.getSetDetails("set-1", null);
        controller.adminListSets("TOEIC", student);
        controller.adminListSetSummaries("TOEIC");
        controller.adminGetSetDetails("set-1", student);
        controller.createSet(null, null);
        controller.updateSet("set-1", null, null);
        controller.deleteSet("set-1", null);
        controller.addWord("set-1", null, null);
        controller.addWordsBulk("set-1", List.of(), null);
        controller.updateWord("word-1", null, null);
        controller.deleteWord("word-1", null);

        verify(vocabulary).listSets("TOEIC", null);
        verify(vocabulary).listSets("TOEIC", userId, true);
        verify(vocabulary).getSetDetails("set-1", userId, true);
        verify(vocabulary).addWordsFromQuickImport("set-1", List.of());
    }

    @Test
    void guestBrowseAndStarAreAllowedWhileLearnerFeaturesRequireAuthentication() {
        controller.listSets(null, null);
        controller.toggleStar("word-1", null);
        controller.updateWordStatus("word-1", "LEARNING", null);
        verify(vocabulary).listSets(null, null);

        assertUnauthorized(() -> controller.getDashboard(null));
        assertUnauthorized(() -> controller.getDailyGoal(null));
        assertUnauthorized(() -> controller.upsertDailyGoal(new VocabularyService.UpdateDailyGoalRequest(5, 10), null));
        assertUnauthorized(() -> controller.recordAnswer(null, null));
        assertUnauthorized(() -> controller.listDueReviewWords(null, 50, null));
        assertUnauthorized(() -> controller.startGameSession(null, null));
        UUID sessionId = UUID.randomUUID();
        assertUnauthorized(() -> controller.getGameSession(sessionId, null));
        assertUnauthorized(() -> controller.getBattleSessionState(sessionId, null));
        assertUnauthorized(() -> controller.completeGameSession(sessionId, null));
        assertUnauthorized(() -> controller.getGameScores(null, null));
        assertUnauthorized(() -> controller.getWeakVocabularyWords(10, null));
        assertUnauthorized(() -> controller.getDailyVocabularyStats(null));
        assertUnauthorized(() -> controller.getLearningHistory(50, null, null));
        org.mockito.Mockito.verifyNoMoreInteractions(vocabulary);
    }

    @Test
    void delegatesAuthenticatedLearningAndGameFlowsAndReturnsAudioCount() {
        controller.toggleStar("word-1", student);
        controller.updateWordStatus("word-1", "MASTERED", student);
        controller.getDashboard(student);
        controller.getDailyGoal(student);
        controller.upsertDailyGoal(new VocabularyService.UpdateDailyGoalRequest(5, 10), student);
        controller.recordAnswer(new VocabularyService.RecordVocabularyAnswerRequest(
                UUID.randomUUID(), "word-1", "FLASHCARD", "MEANING", "answer", "GOOD", 20, null, null), student);
        controller.listDueReviewWords("set-1", 25, student);
        controller.startGameSession(null, student);
        UUID sessionId = UUID.randomUUID();
        controller.getGameSession(sessionId, student);
        controller.getBattleSessionState(sessionId, student);
        controller.completeGameSession(sessionId, student);
        controller.getGameScores("set-1", student);
        controller.getWeakVocabularyWords(7, student);
        controller.getDailyVocabularyStats(student);
        controller.getLearningHistory(12, "REVIEW", student);
        when(vocabulary.fillMissingAudioUrls("set-1", null)).thenReturn(3);
        assertThat(controller.fillMissingAudioUrls("set-1", null, null).updatedCount()).isEqualTo(3);

        verify(vocabulary).toggleStar("word-1", userId);
        verify(vocabulary).updateWordStatus("word-1", "MASTERED", userId);
        verify(vocabulary).getDueReviewWords(userId, "set-1", 25);
        verify(vocabulary).getGameScores(userId, "set-1");
        verify(vocabulary).getLearningHistory(userId, 12, "REVIEW");
    }

    @Test
    void guardsWeakWordContentWithVocabularyFeature() {
        controller.getWeakVocabularyWords(10, student);

        verify(guard).check(student, "VOCABULARY");
    }

    private void assertUnauthorized(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }
}

package com.toeic.ai.toeic_api.listening;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.util.ReflectionTestUtils;

import com.toeic.ai.toeic_api.billing.ContentEntitlementGuard;
import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;

class ListeningControllerTest {
    private final ListeningService listening = mock(ListeningService.class);
    private final UserAccountService users = mock(UserAccountService.class);
    private final ListeningController controller = new ListeningController(listening, users);
    private final UUID userId = UUID.randomUUID();
    private final Authentication student = UsernamePasswordAuthenticationToken.authenticated(
            "student@example.test", "", List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));

    @Test
    void guardsStudentCardAndUnitContentWithListeningPracticeFeature() {
        ContentEntitlementGuard guard = mock(ContentEntitlementGuard.class);
        ReflectionTestUtils.setField(controller, "contentEntitlementGuard", guard);

        controller.listCards(student);
        controller.listUnits(student);

        verify(guard, times(2)).check(student, "LISTENING_PART_PRACTICE");
    }

    @Test
    void routesStudentReadsProgressAttemptsAndAnalyticsWithResolvedOrAnonymousIdentity() {
        when(users.findManagedUser("student@example.test"))
                .thenReturn(new ManagedUser(userId, "student@example.test", "Student", "STUDENT", "ACTIVE", Instant.now()));

        controller.listCards(null);
        controller.listUnits(student);
        controller.getCard("card-1", student);
        controller.saveProgress(null, student);
        controller.saveUnitProgress(null, student);
        controller.recordAttempt(null, student);
        controller.listAttempts("unit-1", 12, student);
        controller.getStudentAnalytics(student);
        controller.listCards(UsernamePasswordAuthenticationToken.authenticated(
                "anonymousUser", "", List.of()));

        verify(listening, times(2)).listCards(null);
        verify(listening).listUnits(userId);
        verify(listening).getCard("card-1", userId);
        verify(listening).saveProgress(userId, null);
        verify(listening).saveUnitProgress(userId, null);
        verify(listening).recordAttempt(userId, null);
        verify(listening).listAttempts(userId, "unit-1", 12);
        verify(listening).getStudentAnalyticsAndRecommendations(userId);
    }

    @Test
    void delegatesAdminCardUnitLifecycleAndAnalyticsEndpoints() {
        controller.adminListCards();
        controller.createCard(null);
        controller.updateCard("card-1", null);
        controller.updateCardStatus("card-1", Map.of("contentStatus", "PUBLISHED"));
        controller.deleteCard("card-1");
        controller.adminListUnits();
        controller.createUnit(null);
        controller.updateUnit("unit-1", null);
        controller.updateUnitStatus("unit-1", Map.of("contentStatus", "DRAFT"));
        controller.deleteUnit("unit-1");
        controller.getAdminAnalytics();

        verify(listening).listAdminCards();
        verify(listening).createCard(null);
        verify(listening).updateCard("card-1", null);
        verify(listening).updateCardPublicationStatus("card-1", "PUBLISHED");
        verify(listening).deleteCard("card-1");
        verify(listening).listAdminUnits();
        verify(listening).createUnit(null);
        verify(listening).updateUnit("unit-1", null);
        verify(listening).updateUnitPublicationStatus("unit-1", "DRAFT");
        verify(listening).deleteUnit("unit-1");
        verify(listening).getAdminAnalyticsAndRecommendations();
    }
}

package com.toeic.ai.toeic_api.billing;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import com.toeic.ai.toeic_api.audit.AuditLogService;
import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;

class SubscriptionAdminControllerTest {
    private final SubscriptionService service = mock(SubscriptionService.class);
    private final AuditLogService audit = mock(AuditLogService.class);
    private final UserAccountService users = mock(UserAccountService.class);
    private final SubscriptionAdminController controller = new SubscriptionAdminController(service, audit, users);
    private final UUID adminId = UUID.randomUUID();
    private final UUID planId = UUID.randomUUID();
    private final UUID subscriptionId = UUID.randomUUID();
    private final Authentication admin = UsernamePasswordAuthenticationToken.authenticated(
            "admin@example.test", "", List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
    private final HttpServletRequest request = mock(HttpServletRequest.class);
    private final PlanRequest planRequest = new PlanRequest("PRO", "Pro", 1000, 800, "MONTHLY", 30,
            null, false, List.of("Reading"), 10, "LIMITED", "ACTIVE", "PRO", List.of(), null, null, Map.of());
    private final SubscriptionPlan plan = new SubscriptionPlan(planId, "PRO", "Pro", 1000, 800,
            "MONTHLY", 30, null, false, List.of("Reading"), 10, "LIMITED", "ACTIVE", 1,
            Instant.now(), Instant.now(), "PRO", List.of(), null, null, Map.of());

    @Test
    void delegatesPlanAndSubscriptionActionsAndAuditsWrites() {
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        when(users.findManagedUser("admin@example.test"))
                .thenReturn(new ManagedUser(adminId, "admin@example.test", "Admin", "ADMIN", "ACTIVE", Instant.now()));
        when(service.create(planRequest)).thenReturn(plan);
        when(service.createReplacingActive(planRequest)).thenReturn(plan);
        when(service.update(planId, planRequest)).thenReturn(plan);
        when(service.updateReplacingActive(planId, planRequest)).thenReturn(plan);

        controller.plans();
        controller.features();
        controller.create(planRequest, admin, request);
        controller.createReplacingActive(planRequest, admin, request);
        controller.update(planId, planRequest, admin, request);
        controller.updateReplacingActive(planId, planRequest, admin, request);
        controller.delete(planId, admin, request);
        controller.subscriptions();
        controller.cancel(subscriptionId, admin, request);
        controller.extend(subscriptionId, admin, request);

        verify(service).listPlans();
        verify(service).listFeatureCatalog();
        verify(service).create(planRequest);
        verify(service).createReplacingActive(planRequest);
        verify(service).update(planId, planRequest);
        verify(service).updateReplacingActive(planId, planRequest);
        verify(service).delete(planId);
        verify(service).listSubscriptions();
        verify(service).cancelSubscription(subscriptionId);
        verify(service).extendSubscription(subscriptionId);
        verify(audit, org.mockito.Mockito.times(2)).record(eq(adminId), eq("CREATE"), eq("SUBSCRIPTION_PLAN"), eq(planId), any(String.class), eq("127.0.0.1"));
        verify(audit, org.mockito.Mockito.times(2)).record(eq(adminId), eq("UPDATE"), eq("SUBSCRIPTION_PLAN"), eq(planId), any(String.class), eq("127.0.0.1"));
        verify(audit).record(eq(adminId), eq("DELETE"), eq("LEARNING_PLAN"), eq(planId), any(String.class), eq("127.0.0.1"));
        verify(audit).record(eq(adminId), eq("REVOKE_LEARNING_ACCESS"), eq("LEARNING_PLAN_PURCHASE"), eq(subscriptionId), any(String.class), eq("127.0.0.1"));
        verify(audit).record(eq(adminId), eq("EXTEND_LEARNING_ACCESS"), eq("LEARNING_PLAN_PURCHASE"), eq(subscriptionId), any(String.class), eq("127.0.0.1"));
    }
}

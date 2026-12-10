package com.toeic.ai.toeic_api.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@Transactional
class SubscriptionServiceIntegrationTest {
    @Autowired private SubscriptionService service;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void createsListsUpdatesAndDeletesDraftPlan() {
        String code = "COV_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        PlanRequest request = plan(code, "Coverage plan");

        var created = service.create(request);
        assertThat(created.id()).isNotNull();
        assertThat(created.code()).isEqualTo(code);
        assertThat(created.status()).isEqualTo("DRAFT");
        assertThat(service.listPlans())
                .extracting(plan -> java.util.Objects.requireNonNull(plan).id()).contains(created.id());

        var updated = service.update(created.id(), plan(code, "Coverage plan updated"));
        assertThat(updated.name()).isEqualTo("Coverage plan updated");
        assertThat(updated.status()).isEqualTo("DRAFT");

        service.delete(created.id());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM subscription_plans WHERE id = ?", Integer.class, created.id())).isZero();
    }

    @Test
    void deletingMissingPlanReturnsNotFound() {
        assertThatThrownBy(() -> service.delete(UUID.randomUUID())).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void listsFeatureCatalogAndAvailableFeatures() {
        var all = service.listFeatureCatalog();
        var available = service.listAvailableFeatureCatalog();

        assertThat(all).isNotEmpty();
        assertThat(available).isNotEmpty();
        assertThat(all).extracting(LearningFeature::key).contains("AI_ASSISTANT");
        assertThat(available).allMatch(feature -> "AVAILABLE".equals(feature.lifecycleStatus()));
    }

    @Test
    void rejectsPlanEntitlementsForUnknownFeatureKeys() {
        var request = new PlanRequest("UNKNOWN_FEATURE", "Unknown feature", 100, 50, "MONTHLY", 30,
                null, false, List.of(), 0, "DISABLED", "DRAFT", "PRO", List.of(), null, null,
                Map.of("NO_SUCH_FEATURE", new PlanEntitlement(true, null, null, null, Map.of())));

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("NO_SUCH_FEATURE");
    }

    @Test
    void rejectsInvalidMeteredAndConfigurableEntitlements() {
        var catalog = service.listFeatureCatalog();
        var metered = catalog.stream().filter(feature -> "METERED".equals(feature.controlType())).findFirst().orElseThrow();
        assertThatThrownBy(() -> service.create(planWithEntitlements(Map.of(metered.key(),
                new PlanEntitlement(true, 0L, metered.allowedUnits().getFirst(), metered.allowedPeriods().getFirst(), Map.of())))))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.create(planWithEntitlements(Map.of(metered.key(),
                new PlanEntitlement(true, 5L, "invalid-unit", metered.allowedPeriods().getFirst(), Map.of())))))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.create(planWithEntitlements(Map.of(metered.key(),
                new PlanEntitlement(true, 5L, metered.allowedUnits().getFirst(), "INVALID_PERIOD", Map.of())))))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.create(planWithEntitlements(Map.of(metered.key(),
                new PlanEntitlement(true, null, null, null, Map.of())))))
                .isInstanceOf(ResponseStatusException.class);

        var noLimits = catalog.stream().filter(feature -> "TOGGLE".equals(feature.controlType())).findFirst().orElseThrow();
        assertThatThrownBy(() -> service.create(planWithEntitlements(Map.of(noLimits.key(),
                new PlanEntitlement(false, null, null, null, Map.of("unsupported", true))))))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.create(planWithEntitlements(Map.of(noLimits.key(),
                new PlanEntitlement(true, 1L, null, null, Map.of())))))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void derivesLegacyEntitlementsForDisabledLimitedAndUnlimitedAiPlans() {
        var limited = service.create(legacyPlan("LIMITED", 7));
        var unlimited = service.create(legacyPlan("UNLIMITED", 0));
        var disabled = service.create(legacyPlan("DISABLED", 0));

        assertThat(limited.entitlements().get("AI_ASSISTANT").enabled()).isTrue();
        assertThat(limited.entitlements().get("AI_ASSISTANT").limit()).isEqualTo(7L);
        assertThat(limited.entitlements().get("AI_ASSISTANT").unit()).isEqualTo("requests");
        assertThat(limited.entitlements().get("AI_ASSISTANT").period()).isEqualTo("DAY");
        assertThat(unlimited.entitlements().get("AI_ASSISTANT").enabled()).isTrue();
        assertThat(unlimited.entitlements().get("AI_ASSISTANT").limit()).isNull();
        assertThat(disabled.entitlements().get("AI_ASSISTANT").enabled()).isFalse();
    }

    @Test
        void updatesActiveAndScheduledPurchaseSnapshotsWhenPlanIsEditedButPreservesExpiredSnapshots() {
        UUID userId = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, email, password_hash, full_name, role, status) " +
                "VALUES (?, ?, 'unused', 'Entitlement Student', 'STUDENT', 'ACTIVE')",
                userId, "entitlement-" + userId + "@test.local");
        var plan = service.create(legacyPlan("LIMITED", 1));

        UUID activeId = UUID.randomUUID();
        UUID scheduledId = UUID.randomUUID();
        UUID expiredId = UUID.randomUUID();
        insertSubscription(activeId, userId, plan.id(), "ACTIVE", "now() - interval '1 day'", "now() + interval '29 days'");
        insertSubscription(scheduledId, userId, plan.id(), "SCHEDULED", "now() + interval '30 days'", "now() + interval '60 days'");
        insertSubscription(expiredId, userId, plan.id(), "EXPIRED", "now() - interval '31 days'", "now() - interval '1 day'");

        var updatedPlan = service.update(plan.id(),
                legacyPlanWithCode(plan.code(), "LIMITED", 5, "Edited plan name"));

        assertThat(updatedPlan.name()).isEqualTo("Edited plan name");
        assertThat(updatedPlan.entitlements().get("AI_ASSISTANT").limit()).isEqualTo(5L);
        assertThat(jdbc.queryForObject("SELECT plan_name FROM user_subscriptions WHERE id = ?",
                String.class, activeId)).isEqualTo("Edited plan name");
        assertThat(jdbc.queryForObject("SELECT plan_name FROM user_subscriptions WHERE id = ?",
                String.class, scheduledId)).isEqualTo("Edited plan name");
        assertThat(jdbc.queryForObject("""
                SELECT entitlements_snapshot -> 'AI_ASSISTANT' ->> 'limit'
                FROM user_subscriptions WHERE id = ?
                """, String.class, activeId)).isEqualTo("5");
        assertThat(jdbc.queryForObject("SELECT max_ai_queries_per_day FROM user_subscriptions WHERE id = ?",
                Integer.class, activeId)).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT max_ai_queries_per_day FROM user_subscriptions WHERE id = ?",
                Integer.class, scheduledId)).isEqualTo(5);
        assertThat(jdbc.queryForObject("""
                SELECT entitlements_snapshot -> 'AI_ASSISTANT' ->> 'limit'
                FROM user_subscriptions WHERE id = ?
                """, String.class, scheduledId)).isEqualTo("5");
        assertThat(jdbc.queryForObject("SELECT max_ai_queries_per_day FROM user_subscriptions WHERE id = ?",
                Integer.class, expiredId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT entitlements_snapshot -> 'AI_ASSISTANT' ->> 'limit'
                FROM user_subscriptions WHERE id = ?
                """, String.class, expiredId)).isEqualTo("1");
    }

    @Test
    void listsCurrentAndUpcomingSubscriptionsAndSupportsCancelAndExtension() {
        UUID userId = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, email, password_hash, full_name, role, status) " +
                "VALUES (?, ?, 'unused', 'Subscription Student', 'STUDENT', 'ACTIVE')",
                userId, "subscription-" + userId + "@test.local");
        var plan = service.create(plan("SUB_TEST_" + UUID.randomUUID().toString().substring(0, 8), "Subscription test"));

        UUID activeId = UUID.randomUUID();
        UUID scheduledId = UUID.randomUUID();
        UUID expiredId = UUID.randomUUID();
        insertSubscription(activeId, userId, plan.id(), "ACTIVE", "now()", "now() + interval '30 days'");
        insertSubscription(scheduledId, userId, plan.id(), "SCHEDULED", "now() + interval '30 days'", "now() + interval '60 days'");
        insertSubscription(expiredId, userId, plan.id(), "EXPIRED", "now() - interval '31 days'", "now() - interval '1 day'");

        assertThat(service.listSubscriptions()).extracting(UserSubscription::id)
                .contains(activeId, scheduledId, expiredId);
        assertThat(service.findCurrentSubscription(userId).id()).isEqualTo(activeId);
        assertThat(service.listUpcomingSubscriptions(userId)).extracting(StudentSubscription::id)
                .containsExactly(scheduledId);
        assertThat(service.findCurrentSubscription(UUID.randomUUID())).isNull();
        assertThat(service.listUpcomingSubscriptions(UUID.randomUUID())).isEmpty();

        service.extendSubscription(expiredId);
        assertThat(jdbc.queryForObject("SELECT status FROM user_subscriptions WHERE id = ?", String.class, expiredId))
                .isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT end_at > now() FROM user_subscriptions WHERE id = ?", Boolean.class, expiredId))
                .isTrue();
        assertThatThrownBy(() -> service.extendSubscription(scheduledId)).isInstanceOf(ResponseStatusException.class);

        service.cancelSubscription(activeId);
        assertThat(jdbc.queryForObject("SELECT status FROM user_subscriptions WHERE id = ?", String.class, activeId))
                .isEqualTo("CANCELLED");
        assertThat(service.findCurrentSubscription(userId).id()).isEqualTo(expiredId);
        assertThatThrownBy(() -> service.cancelSubscription(activeId)).isInstanceOf(ResponseStatusException.class);
    }

    private void insertSubscription(UUID id, UUID userId, UUID planId, String status,
            String startAtExpression, String endAtExpression) {
        jdbc.update("INSERT INTO user_subscriptions (id, user_id, plan_id, plan_code, plan_name, plan_features, " +
                "max_ai_queries_per_day, start_at, end_at, auto_renew, status, payment_method, " +
                "capability_keys_snapshot, ai_access_mode, entitlements_snapshot) " +
                "SELECT ?, ?, p.id, p.code, p.name, p.features, p.max_ai_queries_per_day, " +
                startAtExpression + ", " + endAtExpression + ", false, ?, 'TEST', " +
                "p.capability_keys, p.ai_access_mode, p.entitlements FROM subscription_plans p WHERE p.id = ?",
                id, userId, status, planId);
    }

    @Test
    void revokesRefundedPaidSubscriptionAndIgnoresUnknownTransaction() {
        UUID userId = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, email, password_hash, full_name, role, status) " +
                "VALUES (?, ?, 'unused', 'Refund Student', 'STUDENT', 'ACTIVE')",
                userId, "refund-" + userId + "@test.local");
        var plan = service.create(plan("REFUND_TEST_" + UUID.randomUUID().toString().substring(0, 8), "Refund test"));
        UUID subscriptionId = UUID.randomUUID();
        UUID transactionId = UUID.randomUUID();
        insertSubscription(subscriptionId, userId, plan.id(), "ACTIVE", "now() - interval '1 day'", "now() + interval '29 days'");
        jdbc.update("INSERT INTO payment_transactions (id, transaction_code, order_code, user_id, plan_id, " +
                "user_name, user_email, plan_name, amount, payment_method, status, activated_subscription_id) " +
                "VALUES (?, ?, ?, ?, ?, 'Refund Student', ?, 'Refund test', 100000, 'BANK_TRANSFER', 'REFUNDED', ?)",
                transactionId, "REFUND-" + transactionId, "ORDER-" + transactionId, userId, plan.id(),
                "refund-" + userId + "@test.local", subscriptionId);

        service.revokePaidSubscription(UUID.randomUUID());
        assertThat(jdbc.queryForObject("SELECT status FROM user_subscriptions WHERE id = ?", String.class, subscriptionId))
                .isEqualTo("ACTIVE");
        service.revokePaidSubscription(transactionId);
        assertThat(jdbc.queryForObject("SELECT status FROM user_subscriptions WHERE id = ?", String.class, subscriptionId))
                .isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT auto_renew FROM user_subscriptions WHERE id = ?", Boolean.class, subscriptionId))
                .isFalse();
    }

    private PlanRequest legacyPlan(String aiMode, int aiLimit) {
        String code = "LEGACY_" + aiMode + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        return legacyPlanWithCode(code, aiMode, aiLimit);
    }

    private PlanRequest legacyPlanWithCode(String code, String aiMode, int aiLimit) {
        return legacyPlanWithCode(code, aiMode, aiLimit, "Legacy " + aiMode);
    }

    private PlanRequest legacyPlanWithCode(String code, String aiMode, int aiLimit, String name) {
        return new PlanRequest(code, name, 100_000, 80_000, "MONTHLY", 30,
                null, false, List.of(), aiLimit, aiMode, "DRAFT", "PRO", List.of(), null, null, null);
    }

    private PlanRequest plan(String code, String name) {
        return new PlanRequest(code, name, 100_000, 80_000, "MONTHLY", 30,
                null, false, List.of("Feature A"), 0, "DISABLED", "DRAFT", "PRO",
                List.of(), null, null, Map.of());
    }

    private PlanRequest planWithEntitlements(Map<String, PlanEntitlement> entitlements) {
        String code = "ENT_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        return new PlanRequest(code, "Entitlement validation", 100_000, 80_000, "MONTHLY", 30,
                null, false, List.of(), 10, "LIMITED", "DRAFT", "PRO", List.of(), null, null,
                entitlements);
    }
}

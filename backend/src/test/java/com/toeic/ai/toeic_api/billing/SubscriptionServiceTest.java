package com.toeic.ai.toeic_api.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;

class SubscriptionServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final SubscriptionService service = new SubscriptionService(jdbc);

    @Test
    void rejectsInvalidPriceAndDurationRulesBeforeDatabaseAccess() {
        assertBadRequest(plan(1, 2, "MONTHLY", 30, "PRO", null, null));
        assertBadRequest(plan(100, 50, "LIFETIME", 30, "PRO", null, null));
        assertBadRequest(plan(100, 50, "MONTHLY", 0, "PRO", null, null));
        verifyNoInteractions(jdbc);
    }

    @Test
    void requiresValidOfferWindowOnlyForPromotionPlans() {
        assertBadRequest(plan(100, 50, "MONTHLY", 30, "PROMOTION", null, null));
        assertBadRequest(plan(100, 50, "MONTHLY", 30, "PROMOTION", Instant.parse("2026-03-02T00:00:00Z"), Instant.parse("2026-03-01T00:00:00Z")));
        assertBadRequest(plan(100, 50, "MONTHLY", 30, "PRO", Instant.parse("2026-03-01T00:00:00Z"), Instant.parse("2026-03-02T00:00:00Z")));
        verifyNoInteractions(jdbc);
    }

    @Test
    void mapsFeatureCatalogSubscriptionsAndStudentQueries() throws Exception {
        UUID subId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        Instant start = Instant.parse("2026-05-01T00:00:00Z");
        Instant end = Instant.parse("2026-06-01T00:00:00Z");

        when(jdbc.query(contains("WHERE lifecycle_status='AVAILABLE'"), ArgumentMatchers.<RowMapper<LearningFeature>>any()))
                .thenAnswer(inv -> {
                    RowMapper<LearningFeature> mapper = inv.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getString("feature_key")).thenReturn("AI_ASSISTANT");
                    when(rs.getString("name")).thenReturn("AI Assistant");
                    when(rs.getString("category")).thenReturn("AI");
                    when(rs.getString("description")).thenReturn("AI chat");
                    when(rs.getString("lifecycle_status")).thenReturn("AVAILABLE");
                    when(rs.getString("control_type")).thenReturn("METERED");
                    when(rs.getString("allowed_units")).thenReturn("[\"requests\"]");
                    when(rs.getString("allowed_periods")).thenReturn("[\"DAY\"]");
                    when(rs.getString("config_fields")).thenReturn("[]");
                    when(rs.getString("parent_feature_key")).thenReturn(null);
                    return List.of(mapper.mapRow(rs, 0));
                });

        List<LearningFeature> features = service.listAvailableFeatureCatalog();
        assertThat(features).hasSize(1);
        assertThat(features.getFirst().key()).isEqualTo("AI_ASSISTANT");

        when(jdbc.query(contains("FROM user_subscriptions s JOIN users u"), ArgumentMatchers.<RowMapper<UserSubscription>>any()))
                .thenAnswer(inv -> {
                    RowMapper<UserSubscription> mapper = inv.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(subId);
                    when(rs.getObject("user_id", UUID.class)).thenReturn(userId);
                    when(rs.getString("full_name")).thenReturn("Student A");
                    when(rs.getString("email")).thenReturn("a@test.com");
                    when(rs.getObject("plan_id", UUID.class)).thenReturn(planId);
                    when(rs.getString("plan_name")).thenReturn("Pro");
                    when(rs.getTimestamp("start_at")).thenReturn(Timestamp.from(start));
                    when(rs.getTimestamp("end_at")).thenReturn(Timestamp.from(end));
                    when(rs.getBoolean("auto_renew")).thenReturn(false);
                    when(rs.getString("status")).thenReturn("ACTIVE");
                    when(rs.getString("payment_method")).thenReturn("BANK_TRANSFER");
                    return List.of(mapper.mapRow(rs, 0));
                });
        assertThat(service.listSubscriptions()).hasSize(1);

        when(jdbc.query(contains("WHERE s.user_id = ? AND s.status IN ('ACTIVE', 'SCHEDULED')"),
                ArgumentMatchers.<RowMapper<StudentSubscription>>any(), eq(userId)))
                .thenAnswer(inv -> {
                    RowMapper<StudentSubscription> mapper = inv.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(subId);
                    when(rs.getObject("plan_id", UUID.class)).thenReturn(planId);
                    when(rs.getString("plan_name")).thenReturn("Pro");
                    when(rs.getTimestamp("start_at")).thenReturn(Timestamp.from(start));
                    when(rs.getTimestamp("end_at")).thenReturn(null);
                    when(rs.getBoolean("auto_renew")).thenReturn(false);
                    when(rs.getString("payment_method")).thenReturn("BANK_TRANSFER");
                    when(rs.getString("plan_category")).thenReturn("PRO");
                    when(rs.getString("ai_access_mode")).thenReturn("LIMITED");
                    when(rs.getInt("max_ai_queries_per_day")).thenReturn(20);
                    return List.of(mapper.mapRow(rs, 0));
                });
        StudentSubscription current = service.findCurrentSubscription(userId);
        assertThat(current).isNotNull();
        assertThat(current.endDate()).isNull();

        when(jdbc.query(contains("WHERE s.user_id = ? AND s.status = 'SCHEDULED'"),
                ArgumentMatchers.<RowMapper<StudentSubscription>>any(), eq(userId)))
                .thenAnswer(inv -> {
                    RowMapper<StudentSubscription> mapper = inv.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(subId);
                    when(rs.getObject("plan_id", UUID.class)).thenReturn(planId);
                    when(rs.getString("plan_name")).thenReturn("Premium");
                    when(rs.getTimestamp("start_at")).thenReturn(Timestamp.from(start));
                    when(rs.getTimestamp("end_at")).thenReturn(Timestamp.from(end));
                    when(rs.getBoolean("auto_renew")).thenReturn(true);
                    when(rs.getString("payment_method")).thenReturn("BANK_TRANSFER");
                    when(rs.getString("plan_category")).thenReturn("PREMIUM");
                    when(rs.getString("ai_access_mode")).thenReturn("UNLIMITED");
                    when(rs.getInt("max_ai_queries_per_day")).thenReturn(0);
                    return List.of(mapper.mapRow(rs, 0));
                });
        List<StudentSubscription> upcoming = service.listUpcomingSubscriptions(userId);
        assertThat(upcoming).hasSize(1);
        assertThat(upcoming.getFirst().status()).isEqualTo("SCHEDULED");
    }

    @Test
    void wrapsInvalidJsonWhenMappingPlansAndFeatures() throws Exception {
        when(jdbc.query(contains("FROM subscription_plans p ORDER BY"), ArgumentMatchers.<RowMapper<SubscriptionPlan>>any()))
                .thenAnswer(inv -> {
                    RowMapper<SubscriptionPlan> mapper = inv.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(UUID.randomUUID());
                    when(rs.getString("features")).thenReturn("not-json");
                    return List.of(mapper.mapRow(rs, 0));
                });
        assertThatThrownBy(() -> service.listPlans()).isInstanceOf(SQLException.class);

        when(jdbc.query(contains("FROM learning_feature_catalog"), ArgumentMatchers.<RowMapper<LearningFeature>>any()))
                .thenAnswer(inv -> {
                    RowMapper<LearningFeature> mapper = inv.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getString("allowed_units")).thenReturn("not-json");
                    return List.of(mapper.mapRow(rs, 0));
                });
        assertThatThrownBy(() -> service.listFeatureCatalog()).isInstanceOf(SQLException.class);
    }

    @Test
    void routesActivationToManualReviewWhenUserHasActiveLifetimePlan() {
        UUID txId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        when(jdbc.queryForObject(contains("FROM payment_transactions t"), ArgumentMatchers.<RowMapper<Object>>any(), eq(txId)))
                .thenAnswer(inv -> {
                    RowMapper<?> mapper = inv.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getObject("user_id", UUID.class)).thenReturn(userId);
                    when(rs.getObject("plan_id", UUID.class)).thenReturn(planId);
                    when(rs.getObject("activated_subscription_id", UUID.class)).thenReturn(null);
                    return mapper.mapRow(rs, 0);
                });
        when(jdbc.queryForObject(contains("SELECT id FROM users"), eq(UUID.class), eq(userId))).thenReturn(userId);
        when(jdbc.queryForObject(contains("p.billing_cycle = 'LIFETIME'"), eq(Boolean.class), eq(userId))).thenReturn(true);

        service.activatePaidSubscription(txId);

        verify(jdbc).update(contains("SET status = 'REVIEW_REQUIRED'"), eq(txId));
    }

    @Test
    void rejectsActivationWhenStartTimeOrInsertFailsAndCancelsFreePlanWhenImmediate() {
        UUID txId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        when(jdbc.queryForObject(contains("FROM payment_transactions t"), ArgumentMatchers.<RowMapper<Object>>any(), eq(txId)))
                .thenAnswer(inv -> {
                    RowMapper<?> mapper = inv.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getObject("user_id", UUID.class)).thenReturn(userId);
                    when(rs.getObject("plan_id", UUID.class)).thenReturn(planId);
                    when(rs.getObject("activated_subscription_id", UUID.class)).thenReturn(null);
                    return mapper.mapRow(rs, 0);
                });
        when(jdbc.queryForObject(contains("SELECT id FROM users"), eq(UUID.class), eq(userId))).thenReturn(userId);
        when(jdbc.queryForObject(contains("p.billing_cycle = 'LIFETIME'"), eq(Boolean.class), eq(userId))).thenReturn(false);

        when(jdbc.queryForObject(contains("COALESCE(MAX(s.end_at), now())"), ArgumentMatchers.<RowMapper<Object>>any(), eq(userId)))
                .thenReturn(null);
        assertThatThrownBy(() -> service.activatePaidSubscription(txId))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");

        when(jdbc.queryForObject(contains("COALESCE(MAX(s.end_at), now())"), ArgumentMatchers.<RowMapper<Object>>any(), eq(userId)))
                .thenAnswer(inv -> {
                    RowMapper<?> mapper = inv.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getTimestamp("start_at")).thenReturn(Timestamp.from(Instant.now()));
                    when(rs.getBoolean("scheduled")).thenReturn(false);
                    return mapper.mapRow(rs, 0);
                });
        when(jdbc.update(contains("INSERT INTO user_subscriptions"), any(Object[].class))).thenReturn(0);
        assertThatThrownBy(() -> service.activatePaidSubscription(txId))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");

        verify(jdbc).update(contains("WHERE plan_category = 'FREE'"), eq(userId));
    }

    @Test
    void handlesRevokeCancelAndExtendSubscriptionsIncludingReflowAndConflicts() {
        UUID txId = UUID.randomUUID();
        UUID subId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        // revoke: missing refunded tx -> no-op
        when(jdbc.query(contains("WHERE id = ? AND status = 'REFUNDED'"), ArgumentMatchers.<RowMapper<UUID>>any(), eq(txId)))
                .thenReturn(List.of());
        service.revokePaidSubscription(txId);
        verify(jdbc, never()).update(contains("SET status = 'CANCELLED'"), eq(txId));

        // revoke: found -> cancels and reflows (with active lifetime plan skipping reflow update)
        when(jdbc.query(contains("WHERE id = ? AND status = 'REFUNDED'"), ArgumentMatchers.<RowMapper<UUID>>any(), eq(txId)))
                .thenReturn(List.of(userId));
        when(jdbc.queryForObject(contains("SELECT id FROM users"), eq(UUID.class), eq(userId))).thenReturn(userId);
        when(jdbc.queryForObject(contains("p.billing_cycle = 'LIFETIME'"), eq(Boolean.class), eq(userId))).thenReturn(true, false);
        service.revokePaidSubscription(txId);
        verify(jdbc).update(contains("activated_subscription_id"), eq(txId));

        // cancel: not found, updated==0, and happy path with reflow
        when(jdbc.query(contains("WHERE id = ? AND status IN ('ACTIVE', 'SCHEDULED')"), ArgumentMatchers.<RowMapper<UUID>>any(), eq(subId)))
                .thenReturn(List.of(), List.of(userId), List.of(userId));
        assertThatThrownBy(() -> service.cancelSubscription(subId)).isInstanceOf(ResponseStatusException.class);
        when(jdbc.update(contains("SET status='CANCELLED'"), eq(subId))).thenReturn(0, 1);
        assertThatThrownBy(() -> service.cancelSubscription(subId)).isInstanceOf(ResponseStatusException.class);
        service.cancelSubscription(subId);
        verify(jdbc).update(contains("WITH queue AS"), eq(userId), eq(userId));

        // extend: not found, updated==0, and happy path
        when(jdbc.query(contains("WHERE id = ? AND status IN ('ACTIVE', 'EXPIRED')"), ArgumentMatchers.<RowMapper<UUID>>any(), eq(subId)))
                .thenReturn(List.of(), List.of(userId), List.of(userId));
        assertThatThrownBy(() -> service.extendSubscription(subId)).isInstanceOf(ResponseStatusException.class);
        when(jdbc.update(contains("interval '30 days'"), eq(subId))).thenReturn(0, 1);
        assertThatThrownBy(() -> service.extendSubscription(subId)).isInstanceOf(ResponseStatusException.class);
        when(jdbc.queryForObject(contains("p.billing_cycle = 'LIFETIME'"), eq(Boolean.class), eq(userId))).thenReturn(false);
        service.extendSubscription(subId);
    }

    @Test
    void handlesCreateUpdateReplacingActiveDuplicateConflictsAndDeleteIntegrityError() {
        UUID planId = UUID.randomUUID();
        when(jdbc.query(contains("FROM learning_feature_catalog"), ArgumentMatchers.<RowMapper<LearningFeature>>any()))
                .thenReturn(List.of(
                        new LearningFeature("AI_ASSISTANT", "AI", "AI", "desc", "AVAILABLE", "METERED",
                                List.of("requests"), List.of("DAY"), List.of(), null),
                        new LearningFeature("GRAMMAR", "Grammar", "STUDY", "desc", "AVAILABLE", "TOGGLE",
                                List.of(), List.of(), List.of(), null)));

        // Replace active FREE plan + backfill students + duplicate key error
        PlanRequest activeFree = new PlanRequest("FREE_NEW", "Free", 0, 0, "LIFETIME", 0,
                "FREE", false, List.of("f1"), 5, "LIMITED", "ACTIVE", "FREE",
                List.of("GRAMMAR"), null, null, null);
        when(jdbc.queryForObject(contains("SELECT EXISTS"), eq(Boolean.class), eq("FREE"), any(), any())).thenReturn(true);
        when(jdbc.update(contains("INSERT INTO subscription_plans"), any(Object[].class))).thenReturn(1);
        SubscriptionPlan mapped = new SubscriptionPlan(planId, "FREE_NEW", "Free", 0, 0, "LIFETIME", 0,
                "FREE", false, List.of("f1"), 5, "LIMITED", "ACTIVE", 0, Instant.now(), Instant.now(),
                "FREE", List.of("GRAMMAR"), null, null, Map.of());
        when(jdbc.queryForObject(contains("WHERE p.id=?"), ArgumentMatchers.<RowMapper<SubscriptionPlan>>any(), any(UUID.class)))
                .thenReturn(mapped);

        assertThat(service.createReplacingActive(activeFree)).isEqualTo(mapped);
        verify(jdbc).update(contains("SET status = 'DRAFT'"), eq("FREE"), any(), any());
        verify(jdbc).update(contains("CROSS JOIN subscription_plans p"), any(UUID.class));

        // DuplicateKeyException for ACTIVE vs DRAFT on create and update
        when(jdbc.queryForObject(contains("SELECT EXISTS"), eq(Boolean.class), anyString(), any(), any())).thenReturn(false);
        when(jdbc.update(contains("INSERT INTO subscription_plans"), any(Object[].class)))
                .thenThrow(new DuplicateKeyException("dup"));
        assertThatThrownBy(() -> service.create(new PlanRequest("P", "P", 100, 50, "MONTHLY", 30,
                null, false, List.of(), 0, "UNLIMITED", "ACTIVE", "PREMIUM", List.of(), null, null, null)))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("Premium");
        assertThatThrownBy(() -> service.create(new PlanRequest("P", "P", 100, 50, "MONTHLY", 30,
                null, false, List.of(), 0, "DISABLED", "DRAFT", "PRO", List.of(), null, null, Map.of())))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("Mã gói học đã tồn tại");

        when(jdbc.update(contains("UPDATE subscription_plans SET code=?"), any(Object[].class)))
                .thenThrow(new DuplicateKeyException("dup"));
        assertThatThrownBy(() -> service.updateReplacingActive(planId, new PlanRequest("P", "P", 100, 50, "MONTHLY", 30,
                null, false, List.of(), 0, "DISABLED", "ACTIVE", "PROMOTION", List.of(),
                Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-02-01T00:00:00Z"), Map.of())))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("Ưu đãi");
        assertThatThrownBy(() -> service.update(planId, new PlanRequest("P", "P", 100, 50, "MONTHLY", 30,
                null, false, List.of(), 0, "DISABLED", "DRAFT", "CUSTOM", List.of(), null, null, Map.of())))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("Mã gói học đã tồn tại");

        // Delete integrity violation -> 409
        when(jdbc.update("DELETE FROM subscription_plans WHERE id=?", planId))
                .thenThrow(new DataIntegrityViolationException("fk"));
        assertThatThrownBy(() -> service.delete(planId))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");
    }

    @Test
    void validatesEntitlementRulesAndConfigFieldTypes() {
        List<FeatureConfigField> configFields = List.of(
                new FeatureConfigField("str", "Str", "STRING", true, List.of()),
                new FeatureConfigField("int", "Int", "INTEGER", false, List.of()),
                new FeatureConfigField("num", "Num", "NUMBER", false, List.of()),
                new FeatureConfigField("bool", "Bool", "BOOLEAN", false, List.of()),
                new FeatureConfigField("sel", "Sel", "SELECT", false, List.of("A", "B")),
                new FeatureConfigField("unk", "Unk", "OTHER", false, List.of()));
        when(jdbc.query(contains("FROM learning_feature_catalog"), ArgumentMatchers.<RowMapper<LearningFeature>>any()))
                .thenReturn(List.of(
                        new LearningFeature("AI_ASSISTANT", "AI", "AI", "desc", "AVAILABLE", "METERED",
                                List.of("requests"), List.of("DAY", "MONTH"), configFields, null),
                        new LearningFeature("GRAMMAR", "Grammar", "STUDY", "desc", "AVAILABLE", "TOGGLE",
                                List.of(), List.of(), List.of(), null)));

        // Unknown feature
        assertBadRequest(planWithEntitlements(Map.of("UNKNOWN", new PlanEntitlement(true, null, null, null, Map.of()))));
        // METERED invalid limit, unit, period, missing unit/period
        assertBadRequest(planWithEntitlements(Map.of("AI_ASSISTANT", new PlanEntitlement(true, 0L, "requests", "DAY", Map.of("str", "ok")))));
        assertBadRequest(planWithEntitlements(Map.of("AI_ASSISTANT", new PlanEntitlement(true, 5L, "bad", "DAY", Map.of("str", "ok")))));
        assertBadRequest(planWithEntitlements(Map.of("AI_ASSISTANT", new PlanEntitlement(true, 5L, "requests", "YEAR", Map.of("str", "ok")))));
        assertBadRequest(planWithEntitlements(Map.of("AI_ASSISTANT", new PlanEntitlement(true, 5L, null, "DAY", Map.of("str", "ok")))));
        // TOGGLE with limit/unit/period
        assertBadRequest(planWithEntitlements(Map.of("GRAMMAR", new PlanEntitlement(true, 5L, null, null, Map.of()))));
        // Unknown config key & missing required config field
        assertBadRequest(planWithEntitlements(Map.of("AI_ASSISTANT", new PlanEntitlement(true, 5L, "requests", "DAY", Map.of("str", "ok", "extra", 1)))));
        assertBadRequest(planWithEntitlements(Map.of("AI_ASSISTANT", new PlanEntitlement(true, 5L, "requests", "DAY", Map.of()))));
        // Invalid config field types
        assertBadRequest(planWithEntitlements(Map.of("AI_ASSISTANT", new PlanEntitlement(true, 5L, "requests", "DAY", Map.of("str", 123)))));
        assertBadRequest(planWithEntitlements(Map.of("AI_ASSISTANT", new PlanEntitlement(true, 5L, "requests", "DAY", Map.of("str", "ok", "int", 1.5)))));
        assertBadRequest(planWithEntitlements(Map.of("AI_ASSISTANT", new PlanEntitlement(true, 5L, "requests", "DAY", Map.of("str", "ok", "num", "bad")))));
        assertBadRequest(planWithEntitlements(Map.of("AI_ASSISTANT", new PlanEntitlement(true, 5L, "requests", "DAY", Map.of("str", "ok", "bool", "yes")))));
        assertBadRequest(planWithEntitlements(Map.of("AI_ASSISTANT", new PlanEntitlement(true, 5L, "requests", "DAY", Map.of("str", "ok", "sel", "Z")))));
        assertBadRequest(planWithEntitlements(Map.of("AI_ASSISTANT", new PlanEntitlement(true, 5L, "requests", "DAY", Map.of("str", "ok", "unk", "x")))));

        // Valid config fields + non-DAY AI period -> legacy UNLIMITED
        when(jdbc.update(contains("INSERT INTO subscription_plans"), any(Object[].class))).thenReturn(1);
        SubscriptionPlan okPlan = new SubscriptionPlan(UUID.randomUUID(), "OK", "OK", 100, 50, "MONTHLY", 30,
                null, false, List.of(), 0, "UNLIMITED", "DRAFT", 0, Instant.now(), Instant.now(),
                "PRO", List.of("GRAMMAR"), null, null, Map.of());
        when(jdbc.queryForObject(contains("WHERE p.id=?"), ArgumentMatchers.<RowMapper<SubscriptionPlan>>any(), any(UUID.class)))
                .thenReturn(okPlan);

        PlanRequest validReq = planWithEntitlements(Map.of(
                "AI_ASSISTANT", new PlanEntitlement(true, 100L, "requests", "MONTH",
                        Map.of("str", "ok", "int", 2, "num", 2.5, "bool", true, "sel", "A")),
                "GRAMMAR", new PlanEntitlement(true, null, null, null, Map.of())));
        assertThat(service.create(validReq)).isEqualTo(okPlan);
    }

    private void assertBadRequest(PlanRequest request) {
        assertThatThrownBy(() -> service.create(request)).isInstanceOf(ResponseStatusException.class);
    }

    private PlanRequest plan(long original, long promotional, String cycle, int duration, String category,
            Instant starts, Instant ends) {
        return new PlanRequest("TEST_PLAN", "Test plan", original, promotional, cycle, duration,
                null, false, List.of(), 0, "DISABLED", "DRAFT", category,
                List.of(), starts, ends, Map.of());
    }

    private PlanRequest planWithEntitlements(Map<String, PlanEntitlement> entitlements) {
        return new PlanRequest("TEST_PLAN", "Test plan", 100, 50, "MONTHLY", 30,
                null, false, List.of(), 0, "DISABLED", "DRAFT", "PRO",
                List.of(), null, null, entitlements);
    }
}

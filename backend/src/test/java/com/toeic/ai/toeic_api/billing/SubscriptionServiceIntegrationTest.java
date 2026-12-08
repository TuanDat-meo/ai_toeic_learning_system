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

    private PlanRequest plan(String code, String name) {
        return new PlanRequest(code, name, 100_000, 80_000, "MONTHLY", 30,
                null, false, List.of("Feature A"), 0, "DISABLED", "DRAFT", "PRO",
                List.of(), null, null, Map.of());
    }
}

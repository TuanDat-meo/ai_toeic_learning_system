package com.toeic.ai.toeic_api.billing;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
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

    private void assertBadRequest(PlanRequest request) {
        assertThatThrownBy(() -> service.create(request)).isInstanceOf(ResponseStatusException.class);
    }

    private PlanRequest plan(long original, long promotional, String cycle, int duration, String category,
            Instant starts, Instant ends) {
        return new PlanRequest("TEST_PLAN", "Test plan", original, promotional, cycle, duration,
                null, false, List.of(), 0, "DISABLED", "DRAFT", category,
                List.of(), starts, ends, Map.of());
    }
}

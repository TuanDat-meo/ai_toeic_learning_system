package com.toeic.ai.toeic_api.billing;

import java.time.Instant;
import java.util.UUID;

public record StudentSubscription(
        UUID id,
        UUID planId,
        String planName,
        Instant startDate,
        Instant endDate,
        boolean autoRenew,
        String status,
        String paymentMethod,
        String planCategory,
        String aiAccessMode,
        int maxAiQueriesPerDay) {
    public StudentSubscription(
            UUID id,
            UUID planId,
            String planName,
            Instant startDate,
            Instant endDate,
            boolean autoRenew,
            String status,
            String paymentMethod) {
        this(id, planId, planName, startDate, endDate, autoRenew, status, paymentMethod, null, null, 0);
    }
}

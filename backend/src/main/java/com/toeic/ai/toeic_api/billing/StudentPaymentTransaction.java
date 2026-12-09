package com.toeic.ai.toeic_api.billing;

import java.time.Instant;
import java.util.UUID;

public record StudentPaymentTransaction(
        UUID id,
        UUID planId,
        String transactionCode,
        String orderCode,
        String planName,
        long amount,
        String paymentMethod,
        String status,
        Instant paidAt,
        Instant createdAt,
        String paymentContent) {
    public StudentPaymentTransaction(
            UUID id,
            UUID planId,
            String transactionCode,
            String orderCode,
            String planName,
            long amount,
            String paymentMethod,
            String status,
            Instant paidAt,
            Instant createdAt) {
        this(id, planId, transactionCode, orderCode, planName, amount, paymentMethod, status, paidAt, createdAt, null);
    }
}

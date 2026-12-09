package com.toeic.ai.toeic_api.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;

import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;

class StudentCheckoutControllerTest {
    @Test
    void neverReportsPaymentConfirmedTrueUnlessCurrentOrderIsActuallySuccess() {
        PaymentTransactionService transactions = mock(PaymentTransactionService.class);
        UserAccountService users = mock(UserAccountService.class);
        SubscriptionService subscriptions = mock(SubscriptionService.class);
        SePayTransactionSyncService sePaySync = mock(SePayTransactionSyncService.class);

        UUID userId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        when(users.findManagedUser("student@example.com")).thenReturn(
                new ManagedUser(userId, "Student", "student@example.com", "STUDENT", "ACTIVE", Instant.now()));

        // Simulate SePay matching another order or routing an underpaid transfer to REVIEW_REQUIRED (matched = 1)
        when(sePaySync.syncPendingNow()).thenReturn(new SePayTransactionSyncService.SePaySyncResult(
                true, true, 5, 1, "Đã kiểm tra", Instant.now()));

        StudentPaymentTransaction pendingTx = new StudentPaymentTransaction(
                orderId, UUID.randomUUID(), "VQR-1", "TOEIC-1", "Premium", 4990,
                "BANK_TRANSFER", "PENDING", null, Instant.now(), "TOEICREF1");
        StudentPaymentTransaction reviewTx = new StudentPaymentTransaction(
                orderId, UUID.randomUUID(), "VQR-1", "TOEIC-1", "Premium", 4990,
                "BANK_TRANSFER", "REVIEW_REQUIRED", null, Instant.now(), "TOEICREF1");

        when(transactions.findStudentTransaction(orderId, userId)).thenReturn(pendingTx, reviewTx);

        Authentication auth = mock(Authentication.class);
        when(auth.getName()).thenReturn("student@example.com");

        StudentCheckoutController controller = new StudentCheckoutController(
                transactions, users, subscriptions, sePaySync);

        var response = controller.checkStatus(orderId, auth);

        assertThat(response.paymentConfirmed()).isFalse();
        assertThat(response.transaction().status()).isEqualTo("REVIEW_REQUIRED");
        verify(transactions).requestManualReview(orderId, userId);
    }
}

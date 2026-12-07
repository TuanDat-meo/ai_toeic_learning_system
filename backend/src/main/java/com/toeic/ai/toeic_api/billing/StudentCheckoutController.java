package com.toeic.ai.toeic_api.billing;

import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.toeic.ai.toeic_api.user.UserAccountService;

@RestController
@RequestMapping("/api/billing/orders")
public class StudentCheckoutController {
    private final PaymentTransactionService transactions;
    private final UserAccountService users;
    private final SubscriptionService subscriptions;
    private final SePayTransactionSyncService sePaySync;

    public StudentCheckoutController(
            PaymentTransactionService transactions,
            UserAccountService users) {
        this(transactions, users, null, null);
    }

    @Autowired
    public StudentCheckoutController(
            PaymentTransactionService transactions,
            UserAccountService users,
            SubscriptionService subscriptions,
            SePayTransactionSyncService sePaySync) {
        this.transactions = transactions;
        this.users = users;
        this.subscriptions = subscriptions;
        this.sePaySync = sePaySync;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public StudentCheckoutResponse create(
            @Valid @RequestBody CreateStudentOrderRequest body,
            Authentication authentication) {
        var student = users.findManagedUser(authentication.getName());
        return transactions.createStudentCheckoutOrder(student.id(), body.planId());
    }

    @PostMapping("/{id}/qr")
    public StudentCheckoutResponse refreshQr(@PathVariable UUID id, Authentication authentication) {
        var student = users.findManagedUser(authentication.getName());
        return transactions.refreshStudentCheckoutQr(id, student.id());
    }

    @PostMapping("/{id}/check")
    public StudentOrderCheckResponse checkStatus(@PathVariable UUID id, Authentication authentication) {
        var student = users.findManagedUser(authentication.getName());
        SePayTransactionSyncService.SePaySyncResult syncResult = sePaySync == null
                ? new SePayTransactionSyncService.SePaySyncResult(false, false, 0, 0,
                        "Hệ thống đang chờ webhook xác nhận hoặc Admin đối soát.", java.time.Instant.now())
                : sePaySync.syncPendingNow();
        StudentPaymentTransaction tx = transactions.findStudentTransaction(id, student.id());
        StudentSubscription activeSub = subscriptions == null ? null : subscriptions.findCurrentSubscription(student.id());
        return new StudentOrderCheckResponse(
                tx,
                activeSub,
                syncResult.apiSyncConfigured(),
                syncResult.matched() > 0 || "SUCCESS".equals(tx.status()),
                syncResult.message());
    }

    public record CreateStudentOrderRequest(@NotNull UUID planId) { }

    public record StudentOrderCheckResponse(
            StudentPaymentTransaction transaction,
            StudentSubscription currentSubscription,
            boolean apiSyncConfigured,
            boolean paymentConfirmed,
            String message) { }
}

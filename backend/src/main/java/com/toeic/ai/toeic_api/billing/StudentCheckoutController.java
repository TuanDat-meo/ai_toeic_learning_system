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
        return transactions.createStudentCheckoutOrder(student.id(), body.planId(), body.paymentMethod());
    }

    @PostMapping("/{id}/qr")
    public StudentCheckoutResponse refreshQr(@PathVariable UUID id, Authentication authentication) {
        var student = users.findManagedUser(authentication.getName());
        return transactions.refreshStudentCheckoutQr(id, student.id());
    }

    @PostMapping("/{id}/check")
    public StudentOrderCheckResponse checkStatus(@PathVariable UUID id, Authentication authentication) {
        var student = users.findManagedUser(authentication.getName());
        StudentPaymentTransaction tx = transactions.findStudentTransaction(id, student.id());
        boolean cashPayment = "CASH".equals(tx.paymentMethod());
        SePayTransactionSyncService.SePaySyncResult syncResult = cashPayment
                ? new SePayTransactionSyncService.SePaySyncResult(false, false, 0, 0,
                        "Đơn tiền mặt đang chờ Admin xác nhận sau khi nhận tiền.", java.time.Instant.now())
                : transactions.isPayOsEnabled()
                ? new SePayTransactionSyncService.SePaySyncResult(false, true, 0, 0,
                        "Đang chờ xác nhận webhook PayOS.", java.time.Instant.now())
                : sePaySync == null
                ? new SePayTransactionSyncService.SePaySyncResult(false, false, 0, 0,
                        "Hệ thống đang chờ webhook xác nhận hoặc Admin đối soát.", java.time.Instant.now())
                : sePaySync.syncPendingNow();
        if (!"SUCCESS".equals(tx.status())
                && "BANK_TRANSFER".equals(tx.paymentMethod())
                && ("PENDING".equals(tx.status()) || "EXPIRED".equals(tx.status()) || "REVIEW_REQUIRED".equals(tx.status()))) {
            transactions.requestManualReview(id, student.id());
            tx = transactions.findStudentTransaction(id, student.id());
        }
        boolean paymentConfirmed = "SUCCESS".equals(tx.status());
        StudentSubscription activeSub = subscriptions == null ? null : subscriptions.findCurrentSubscription(student.id());
        String responseMessage = paymentConfirmed
                ? "Đã xác nhận thanh toán thành công và kích hoạt gói học."
                : cashPayment
                        ? "Đơn tiền mặt đang chờ Admin xác nhận sau khi nhận tiền."
                : syncResult.apiSyncConfigured()
                        ? "Chưa thấy giao dịch khớp từ SePay cho đơn này. Đơn đã chuyển sang Cần kiểm tra thanh toán để Admin đối soát hoặc bạn đợi thêm giây lát nếu vừa chuyển khoản."
                        : "Chưa nhận được tín hiệu thanh toán tự động. Yêu cầu kiểm tra giao dịch đã được gửi tới Admin để đối soát hoặc hệ thống sẽ tự kích hoạt khi nhà cung cấp thanh toán xác nhận.";
        return new StudentOrderCheckResponse(
                tx,
                activeSub,
                syncResult.apiSyncConfigured(),
                paymentConfirmed,
                responseMessage);
    }

        public record CreateStudentOrderRequest(@NotNull UUID planId, String paymentMethod) {
                public CreateStudentOrderRequest(UUID planId) {
                        this(planId, null);
                }
        }

    public record StudentOrderCheckResponse(
            StudentPaymentTransaction transaction,
            StudentSubscription currentSubscription,
            boolean apiSyncConfigured,
            boolean paymentConfirmed,
            String message) { }
}

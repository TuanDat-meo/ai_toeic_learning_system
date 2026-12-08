package com.toeic.ai.toeic_api.billing;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import com.toeic.ai.toeic_api.audit.AuditLogService;
import com.toeic.ai.toeic_api.user.UserAccountService;

@RestController
@RequestMapping("/api/admin/billing/transactions")
public class PaymentTransactionAdminController {
    private final PaymentTransactionService service;
    private final AuditLogService audit;
    private final UserAccountService users;
    private final SePayTransactionSyncService sePaySync;

    public PaymentTransactionAdminController(
            PaymentTransactionService service,
            AuditLogService audit,
            UserAccountService users) {
        this(service, audit, users, null);
    }

    @Autowired
    public PaymentTransactionAdminController(
            PaymentTransactionService service,
            AuditLogService audit,
            UserAccountService users,
            SePayTransactionSyncService sePaySync) {
        this.service = service;
        this.audit = audit;
        this.users = users;
        this.sePaySync = sePaySync;
    }

    @GetMapping
    public List<PaymentTransaction> list() {
        if (sePaySync != null) {
            sePaySync.syncPendingIfThrottled();
        }
        return service.listTransactions();
    }

    @GetMapping("/sepay-status")
    public SePayTransactionSyncService.SePayIntegrationStatus sePayStatus() {
        if (sePaySync == null) {
            return new SePayTransactionSyncService.SePayIntegrationStatus(
                    false, false, "/api/webhooks/sepay", null, "Chưa cấu hình đồng bộ SePay API.");
        }
        return sePaySync.getStatus();
    }

    @PostMapping("/sync-sepay")
    public AdminSePaySyncResponse syncWithSePay(Authentication authentication, HttpServletRequest request) {
        SePayTransactionSyncService.SePaySyncResult sync = sePaySync == null
                ? new SePayTransactionSyncService.SePaySyncResult(
                        false, false, 0, 0, "Chưa cấu hình đồng bộ SePay API.", java.time.Instant.now())
                : sePaySync.syncPendingNow();
        List<PaymentTransaction> list = service.listTransactions();
        if (sync.matched() > 0 && authentication != null) {
            audit.record(
                    users.findManagedUser(authentication.getName()).id(),
                    "SYNC_SEPAY_TRANSACTIONS",
                    "PAYMENT_TRANSACTION",
                    null,
                    "Đối soát SePay API: khớp " + sync.matched() + " giao dịch.",
                    request.getRemoteAddr());
        }
        return new AdminSePaySyncResponse(list, sync);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PaymentTransaction create(
            @Valid @RequestBody PaymentTransactionRequest body,
            Authentication authentication,
            HttpServletRequest request) {
        PaymentTransaction transaction = service.create(body);
        record(authentication, request, "RECORD_PAYMENT_TRANSACTION", transaction,
                "Ghi nhận giao dịch " + transaction.transactionCode());
        return transaction;
    }

    @PatchMapping("/{id}/confirm")
    public PaymentTransaction confirm(
            @PathVariable UUID id,
            Authentication authentication,
            HttpServletRequest request) {
        PaymentTransaction transaction = service.confirm(id);
        record(authentication, request, "CONFIRM_PAYMENT_TRANSACTION", transaction,
                "Xác nhận giao dịch " + transaction.transactionCode());
        return transaction;
    }

    @PatchMapping("/{id}/fail")
    public PaymentTransaction fail(
            @PathVariable UUID id,
            @RequestBody(required = false) Map<String, String> body,
            Authentication authentication,
            HttpServletRequest request) {
        String reason = body == null ? null : body.get("reason");
        PaymentTransaction transaction = service.fail(id, reason);
        record(authentication, request, "FAIL_PAYMENT_TRANSACTION", transaction,
                "Đánh dấu thất bại giao dịch " + transaction.transactionCode());
        return transaction;
    }

    @PatchMapping("/{id}/refund")
    public PaymentTransaction refund(
            @PathVariable UUID id,
            Authentication authentication,
            HttpServletRequest request) {
        PaymentTransaction transaction = service.refund(id);
        record(authentication, request, "RECORD_PAYMENT_REFUND", transaction,
                "Ghi nhận hoàn tiền giao dịch " + transaction.transactionCode());
        return transaction;
    }

    private void record(
            Authentication authentication,
            HttpServletRequest request,
            String action,
            PaymentTransaction transaction,
            String summary) {
        audit.record(
                users.findManagedUser(authentication.getName()).id(),
                action,
                "PAYMENT_TRANSACTION",
                transaction.id(),
                summary,
                request.getRemoteAddr());
    }

    public record AdminSePaySyncResponse(
            List<PaymentTransaction> transactions,
            SePayTransactionSyncService.SePaySyncResult sync) { }
}

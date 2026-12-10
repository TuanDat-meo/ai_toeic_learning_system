package com.toeic.ai.toeic_api.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.toeic.ai.toeic_api.audit.AuditLogService;
import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;

class PaymentTransactionAdminControllerTest {
    private PaymentTransactionService service;
    private AuditLogService audit;
    private UserAccountService users;
    private SePayTransactionSyncService sePaySync;
    private Authentication auth;
    private HttpServletRequest request;
    private final UUID adminId = UUID.randomUUID();
    private final UUID txId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = mock(PaymentTransactionService.class);
        audit = mock(AuditLogService.class);
        users = mock(UserAccountService.class);
        sePaySync = mock(SePayTransactionSyncService.class);
        auth = mock(Authentication.class);
        request = mock(HttpServletRequest.class);

        when(auth.getName()).thenReturn("admin@toeic.local");
        ManagedUser admin = mock(ManagedUser.class);
        when(admin.id()).thenReturn(adminId);
        when(users.findManagedUser("admin@toeic.local")).thenReturn(admin);
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
    }

    @Test
    void handlesListSePayStatusAndSyncWithAndWithoutSePayService() {
        PaymentTransactionAdminController withoutSePay = new PaymentTransactionAdminController(service, audit, users);
        PaymentTransaction tx = new PaymentTransaction(
                txId, "TX-1", "ORD-1", UUID.randomUUID().toString(), "U", "u@test.com",
                UUID.randomUUID().toString(), "Pro", 50000L, "SEPAY", "PENDING", null, "", Instant.now());
        when(service.listTransactions()).thenReturn(List.of(tx));

        assertThat(withoutSePay.list()).containsExactly(tx);
        assertThat(withoutSePay.sePayStatus()).isNotNull();
        assertThat(withoutSePay.syncWithSePay(auth, request).sync().matched()).isZero();
        verify(audit, never()).record(any(), eq("SYNC_SEPAY_TRANSACTIONS"), any(), any(), any(), any());

        PaymentTransactionAdminController withSePay = new PaymentTransactionAdminController(service, audit, users, sePaySync);
        var status = new SePayTransactionSyncService.SePayIntegrationStatus(true, true, "/api/webhooks/sepay", Instant.now(), "OK");
        var syncResult = new SePayTransactionSyncService.SePaySyncResult(true, false, 3, 2, "Synced", Instant.now());
        when(sePaySync.getStatus()).thenReturn(status);
        when(sePaySync.syncPendingNow()).thenReturn(syncResult);

        withSePay.list();
        verify(sePaySync).syncPendingIfThrottled();
        assertThat(withSePay.sePayStatus()).isEqualTo(status);

        var syncResp = withSePay.syncWithSePay(auth, request);
        assertThat(syncResp.transactions()).containsExactly(tx);
        assertThat(syncResp.sync().matched()).isEqualTo(2);
        verify(audit).record(eq(adminId), eq("SYNC_SEPAY_TRANSACTIONS"), eq("PAYMENT_TRANSACTION"), eq(null), any(), eq("127.0.0.1"));
    }

    @Test
    void delegatesCreateConfirmFailAndRefundWithAudit() {
        PaymentTransactionAdminController controller = new PaymentTransactionAdminController(service, audit, users, sePaySync);
        PaymentTransaction tx = new PaymentTransaction(
                txId, "TX-2", "ORD-2", UUID.randomUUID().toString(), "U", "u@test.com",
                UUID.randomUUID().toString(), "Pro", 50000L, "SEPAY", "FAILED", null, "reason", Instant.now());

        when(service.fail(txId, null)).thenReturn(tx);
        when(service.fail(txId, "Invalid")).thenReturn(tx);
        assertThat(controller.fail(txId, null, auth, request)).isEqualTo(tx);
        assertThat(controller.fail(txId, Map.of("reason", "Invalid"), auth, request)).isEqualTo(tx);

        when(service.confirm(txId)).thenReturn(tx);
        when(service.refund(txId)).thenReturn(tx);
        controller.confirm(txId, auth, request);
        controller.refund(txId, auth, request);

        verify(audit).record(eq(adminId), eq("CONFIRM_PAYMENT_TRANSACTION"), eq("PAYMENT_TRANSACTION"), eq(txId), any(), eq("127.0.0.1"));
        verify(audit).record(eq(adminId), eq("RECORD_PAYMENT_REFUND"), eq("PAYMENT_TRANSACTION"), eq(txId), any(), eq("127.0.0.1"));
    }
}

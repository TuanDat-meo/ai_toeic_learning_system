package com.toeic.ai.toeic_api.billing;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import com.toeic.ai.toeic_api.audit.AuditLogService;
import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;

class PaymentTransactionAdminControllerTest {
    private final PaymentTransactionService service = mock(PaymentTransactionService.class);
    private final AuditLogService audit = mock(AuditLogService.class);
    private final UserAccountService users = mock(UserAccountService.class);
    private final PaymentTransactionAdminController controller = new PaymentTransactionAdminController(service, audit, users);
    private final UUID adminId = UUID.randomUUID();
    private final UUID transactionId = UUID.randomUUID();
    private final Authentication admin = UsernamePasswordAuthenticationToken.authenticated(
            "admin@example.test", "", List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
    private final HttpServletRequest request = mock(HttpServletRequest.class);
    private final PaymentTransaction transaction = new PaymentTransaction(transactionId, "TX-1", "ORDER-1",
            UUID.randomUUID().toString(), "Student", "student@example.test", UUID.randomUUID().toString(),
            "Pro", 50000, "VIETQR", "PAID", Instant.now(), null, Instant.now());

    @Test
    void delegatesTransactionActionsAndAuditsActorAndTarget() {
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        when(users.findManagedUser("admin@example.test"))
                .thenReturn(new ManagedUser(adminId, "admin@example.test", "Admin", "ADMIN", "ACTIVE", Instant.now()));
        PaymentTransactionRequest body = new PaymentTransactionRequest("TX-1", "ORDER-1", UUID.randomUUID(), UUID.randomUUID(),
                50000, "VIETQR", "PAID", Instant.now(), null);
        when(service.create(body)).thenReturn(transaction);
        when(service.confirm(transactionId)).thenReturn(transaction);
        when(service.refund(transactionId)).thenReturn(transaction);

        controller.list();
        controller.create(body, admin, request);
        controller.confirm(transactionId, admin, request);
        controller.refund(transactionId, admin, request);

        verify(service).listTransactions();
        verify(service).create(body);
        verify(service).confirm(transactionId);
        verify(service).refund(transactionId);
        verify(audit).record(eq(adminId), eq("RECORD_PAYMENT_TRANSACTION"), eq("PAYMENT_TRANSACTION"),
                eq(transactionId), any(String.class), eq("127.0.0.1"));
        verify(audit).record(eq(adminId), eq("CONFIRM_PAYMENT_TRANSACTION"), eq("PAYMENT_TRANSACTION"),
                eq(transactionId), any(String.class), eq("127.0.0.1"));
        verify(audit).record(eq(adminId), eq("RECORD_PAYMENT_REFUND"), eq("PAYMENT_TRANSACTION"),
                eq(transactionId), any(String.class), eq("127.0.0.1"));
    }
}

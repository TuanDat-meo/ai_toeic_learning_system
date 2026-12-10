package com.toeic.ai.toeic_api.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class PayOsWebhookControllerTest {

    @Test
    void handlesInvalidSignatureNonSuccessConflictAndMatchedPayments() {
        PayOsPaymentService payOs = mock(PayOsPaymentService.class);
        PaymentTransactionService transactions = mock(PaymentTransactionService.class);
        PayOsWebhookController controller = new PayOsWebhookController(payOs, transactions);

        Map<String, Object> payload = Map.of(
                "code", "00",
                "success", true,
                "data", Map.of("code", "00", "orderCode", 123L, "amount", 50000L));

        when(payOs.verifyWebhook(any())).thenReturn(false);
        assertThatThrownBy(() -> controller.receive(payload))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        when(payOs.verifyWebhook(any())).thenReturn(true);
        var ignored = controller.receive(Map.of("code", "00", "success", false, "data", Map.of("code", "00")));
        assertThat(ignored.getStatusCode()).isEqualTo(HttpStatus.OK);

        when(payOs.confirmWebhookPayment(any(), eq(transactions))).thenReturn(false);
        var conflict = controller.receive(payload);
        assertThat(conflict.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        when(payOs.confirmWebhookPayment(any(), eq(transactions))).thenReturn(true);
        var ok = controller.receive(payload);
        assertThat(ok.getStatusCode()).isEqualTo(HttpStatus.OK);
    }
}

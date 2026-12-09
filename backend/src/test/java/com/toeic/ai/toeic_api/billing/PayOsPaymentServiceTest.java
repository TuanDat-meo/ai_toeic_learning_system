package com.toeic.ai.toeic_api.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class PayOsPaymentServiceTest {
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void verifiesSignedWebhookAndRejectsTamperedData() throws Exception {
        PayOsPaymentService service = new PayOsPaymentService(
                mock(JdbcTemplate.class),
                "client-id",
                "api-key",
                "test-checksum-key",
                "https://api-merchant.payos.vn",
                "https://example.com/billing?payos=return",
                "https://example.com/billing?payos=cancel",
                "PAYOS",
                "https://example.com");
        var webhook = objectMapper.readTree("""
                {
                  "code": "00",
                  "desc": "success",
                  "success": true,
                  "data": {
                    "amount": 3000,
                    "code": "00",
                    "desc": "success",
                    "description": "VQR IO123",
                    "orderCode": 123
                  },
                  "signature": "afac8bc57978c3746bebd93c6e21b55a2ec3a6560041cf7f6299edbcf440bb50"
                }
                """);

        assertThat(service.verifyWebhook(webhook)).isTrue();

        ((com.fasterxml.jackson.databind.node.ObjectNode) webhook.get("data")).put("amount", 3001);
        assertThat(service.verifyWebhook(webhook)).isFalse();
    }

    @Test
    void reportsPayOsDisabledUnlessExplicitlySelected() {
        PayOsPaymentService service = new PayOsPaymentService(
                mock(JdbcTemplate.class), "", "", "", "https://api-merchant.payos.vn",
                "", "", "SEPAY", "https://example.com");

        assertThat(service.isEnabled()).isFalse();
    }
}

package com.toeic.ai.toeic_api.billing;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class PayOsWebhookControllerTest {
    @Test
    void acceptsJsonWebhookPayloadAndRejectsInvalidSignature() throws Exception {
        PayOsPaymentService payOs = mock(PayOsPaymentService.class);
        when(payOs.verifyWebhook(any(JsonNode.class))).thenReturn(false);
        PayOsWebhookController controller = new PayOsWebhookController(
                payOs, mock(PaymentTransactionService.class));
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();

        mockMvc.perform(post("/api/webhooks/payos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "00",
                                  "success": true,
                                  "data": {"orderCode": 123, "amount": 10000},
                                  "signature": "invalid"
                                }
                                """))
                .andExpect(status().isUnauthorized());
    }
}

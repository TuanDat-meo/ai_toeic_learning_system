package com.toeic.ai.toeic_api.billing;

import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/webhooks/payos")
public class PayOsWebhookController {
    private static final Logger log = LoggerFactory.getLogger(PayOsWebhookController.class);

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final PayOsPaymentService payOs;
    private final PaymentTransactionService transactions;

    public PayOsWebhookController(PayOsPaymentService payOs, PaymentTransactionService transactions) {
        this.payOs = payOs;
        this.transactions = transactions;
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> receive(@RequestBody Map<String, Object> payload) {
        JsonNode webhook = objectMapper.valueToTree(payload);
        if (!payOs.verifyWebhook(webhook)) {
            log.warn("PayOS webhook rejected because its signature is invalid");
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Webhook PayOS không hợp lệ.");
        }
        if (!webhook.path("success").asBoolean(false)
                || !"00".equals(webhook.path("code").asText())
                || !"00".equals(webhook.path("data").path("code").asText())) {
            return ResponseEntity.ok(Map.of("code", "00", "desc", "Webhook hợp lệ, không có thanh toán thành công."));
        }
        boolean matched = payOs.confirmWebhookPayment(webhook, transactions);
        if (!matched) {
            long orderCode = webhook.path("data").path("orderCode").asLong(-1);
            log.warn("PayOS payment could not be matched to an order (orderCode={})", orderCode);
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                    "code", "01", "desc", "Không tìm thấy đơn thanh toán PayOS khớp."));
        }
        log.info("PayOS payment matched and processed (orderCode={}, amount={})",
                webhook.path("data").path("orderCode").asLong(),
                webhook.path("data").path("amount").asLong());
        return ResponseEntity.ok(Map.of("code", "00", "desc", "Webhook thanh toán đã được xử lý."));
    }
}

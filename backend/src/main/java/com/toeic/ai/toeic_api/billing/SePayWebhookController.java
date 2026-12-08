package com.toeic.ai.toeic_api.billing;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/webhooks/sepay")
public class SePayWebhookController {
    private static final Logger log = LoggerFactory.getLogger(SePayWebhookController.class);
    private static final ZoneId SEPAY_LOCAL_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter SEPAY_LOCAL_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final PaymentTransactionService transactions;
    private final String webhookToken;

    public SePayWebhookController(
            PaymentTransactionService transactions,
            @Value("${app.payment.sepay.webhook-token:}") String webhookToken) {
        this.transactions = transactions;
        this.webhookToken = webhookToken;
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> receive(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestBody SePayWebhookRequest event) {
        log.info("SePay webhook received (eventId={}, transferType={}, amount={})",
                event == null ? null : event.id(),
                event == null ? null : event.transferType(),
                event == null ? null : event.transferAmount());
        if (webhookToken.isBlank()) {
            log.error("SePay webhook rejected because its token is not configured");
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Webhook SePay chưa được cấu hình.");
        }
        if (!isAuthorized(authorization)) {
            log.warn("SePay webhook rejected due to invalid Authorization (eventId={})",
                    event == null ? null : event.id());
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Webhook SePay không hợp lệ.");
        }
        if (event == null || !"in".equalsIgnoreCase(event.transferType())
                || event.transferAmount() == null || event.transferAmount() <= 0) {
            log.warn("SePay webhook rejected due to invalid transfer data (eventId={})",
                    event == null ? null : event.id());
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thông tin giao dịch SePay không hợp lệ.");
        }

        String description = java.util.stream.Stream.of(
                        event.content(), event.description(), event.code(), event.referenceCode())
                .filter(part -> part != null && !part.isBlank())
                .map(value -> value.trim())
                .collect(java.util.stream.Collectors.joining(" "));
        if (description.isEmpty()) {
            log.warn("SePay webhook rejected because transfer description is empty (eventId={})", event.id());
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Giao dịch SePay không có nội dung chuyển khoản.");
        }
        boolean matched = transactions.confirmSePayPayment(
                description, event.transferAmount(), parseTransferTime(event.transactionDate()));
        if (!matched) {
            log.warn("SePay transfer could not be matched to a pending order (eventId={}, amount={})",
                    event.id(), event.transferAmount());
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                    "success", false,
                    "message", "Không tìm thấy duy nhất một hóa đơn khớp mã thanh toán."));
        }
        log.info("SePay transfer matched and processed (eventId={}, amount={})",
                event.id(), event.transferAmount());
        return ResponseEntity.ok(Map.of("success", true, "message", "Đã tiếp nhận giao dịch để xử lý."));
    }

    private boolean isAuthorized(String authorization) {
        if (authorization == null) return false;
        String trimmed = authorization.trim();
        String providedToken = trimmed;
        if (trimmed.regionMatches(true, 0, "Apikey ", 0, 7)) {
            providedToken = trimmed.substring(7).trim();
        } else if (trimmed.regionMatches(true, 0, "Bearer ", 0, 7)) {
            providedToken = trimmed.substring(7).trim();
        } else {
            return false;
        }
        return MessageDigest.isEqual(
                webhookToken.getBytes(StandardCharsets.UTF_8),
                providedToken.getBytes(StandardCharsets.UTF_8));
    }

    private Instant parseTransferTime(String transactionDate) {
        if (transactionDate == null || transactionDate.isBlank()) return null;
        try {
            return OffsetDateTime.parse(transactionDate).toInstant();
        } catch (DateTimeParseException offsetParseError) {
            try {
                return LocalDateTime.parse(transactionDate, SEPAY_LOCAL_TIME)
                        .atZone(SEPAY_LOCAL_ZONE)
                        .toInstant();
            } catch (DateTimeParseException localParseError) {
                log.warn("SePay webhook has an unparseable transaction date; matching transfer requires manual review");
                return null;
            }
        }
    }
}

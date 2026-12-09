package com.toeic.ai.toeic_api.billing;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PayOsPaymentService {
    private static final Duration PAYMENT_LIFETIME = Duration.ofMinutes(30);
    private static final ZoneId PAYOS_LOCAL_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter PAYOS_LOCAL_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final JdbcTemplate jdbc;
    private final RestClient client;
    private final String clientId;
    private final String apiKey;
    private final String checksumKey;
    private final String returnUrl;
    private final String cancelUrl;
    private final boolean enabled;

    public PayOsPaymentService(
            JdbcTemplate jdbc,
            @Value("${app.payment.payos.client-id:}") String clientId,
            @Value("${app.payment.payos.api-key:}") String apiKey,
            @Value("${app.payment.payos.checksum-key:}") String checksumKey,
            @Value("${app.payment.payos.api-base-url:https://api-merchant.payos.vn}") String apiBaseUrl,
            @Value("${app.payment.payos.return-url:}") String returnUrl,
            @Value("${app.payment.payos.cancel-url:}") String cancelUrl,
            @Value("${app.payment.provider:SEPAY}") String provider,
            @Value("${app.frontend-url:http://localhost:3000}") String frontendUrl) {
        this.jdbc = jdbc;
        this.clientId = clean(clientId);
        this.apiKey = clean(apiKey);
        this.checksumKey = clean(checksumKey);
        String selectedProvider = clean(provider);
        if (!selectedProvider.isBlank()
                && !"PAYOS".equalsIgnoreCase(selectedProvider)
                && !"SEPAY".equalsIgnoreCase(selectedProvider)) {
            throw new IllegalArgumentException("PAYMENT_PROVIDER must be SEPAY or PAYOS.");
        }
        this.enabled = "PAYOS".equalsIgnoreCase(selectedProvider);
        String baseUrl = clean(apiBaseUrl).isBlank() ? "https://api-merchant.payos.vn" : clean(apiBaseUrl);
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
        String appUrl = clean(frontendUrl).replaceAll("/+$", "");
        this.returnUrl = clean(returnUrl).isBlank() ? appUrl + "/billing?payos=return" : clean(returnUrl);
        this.cancelUrl = clean(cancelUrl).isBlank() ? appUrl + "/billing?payos=cancel" : clean(cancelUrl);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void requireConfigured() {
        if (!enabled || clientId.isBlank() || apiKey.isBlank() || checksumKey.isBlank()
                || returnUrl.isBlank() || cancelUrl.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Thanh toán PayOS chưa được cấu hình đầy đủ.");
        }
    }

    public StudentCheckoutResponse createOrResumeCheckout(PaymentTransaction transaction) {
        requireConfigured();
        PayOsStoredLink stored = jdbc.query("""
                SELECT payos_order_code, payos_checkout_url
                FROM payment_transactions
                WHERE id = ?
                FOR UPDATE
                """, (rs, row) -> {
                    long orderCode = rs.getLong("payos_order_code");
                    return new PayOsStoredLink(
                            rs.wasNull() ? null : orderCode, rs.getString("payos_checkout_url"));
                },
                transaction.id()).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy đơn thanh toán."));

        long orderCode = stored.orderCode() == null
                ? jdbc.queryForObject("SELECT nextval('payos_order_code_seq')", Long.class)
                : stored.orderCode();
        String description = payOsDescription(orderCode);
        if (stored.checkoutUrl() != null && !stored.checkoutUrl().isBlank()) {
            return response(transaction, orderCode, description, stored.checkoutUrl());
        }

        if (stored.orderCode() == null) {
            jdbc.update("UPDATE payment_transactions SET payos_order_code = ? WHERE id = ?",
                    orderCode, transaction.id());
        }
        long expiredAt = transaction.createdAt().plus(PAYMENT_LIFETIME).getEpochSecond();
        String signature = createPaymentSignature(
                transaction.amount(), cancelUrl, description, orderCode, returnUrl);
        PayOsCreateRequest request = new PayOsCreateRequest(
                orderCode, transaction.amount(), description, cancelUrl, returnUrl, expiredAt, signature);
        PayOsApiResponse payload;
        try {
            payload = client.post()
                    .uri("/v2/payment-requests")
                    .header("x-client-id", clientId)
                    .header("x-api-key", apiKey)
                    .body(request)
                    .retrieve()
                    .body(PayOsApiResponse.class);
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Không thể tạo liên kết thanh toán PayOS. Vui lòng thử lại hoặc liên hệ quản trị viên.", ex);
        }
        if (payload == null || !"00".equals(payload.code()) || payload.data() == null
                || payload.data().checkoutUrl() == null || payload.data().checkoutUrl().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "PayOS không trả về liên kết thanh toán hợp lệ.");
        }
        jdbc.update("""
                UPDATE payment_transactions
                SET payos_order_code = ?, payos_checkout_url = ?,
                    note = CONCAT_WS(E'\\n', NULLIF(note, ''), 'Thanh toán PayOS')
                WHERE id = ?
                """, orderCode, payload.data().checkoutUrl(), transaction.id());
        return response(transaction, orderCode, description, payload.data().checkoutUrl());
    }

    public boolean verifyWebhook(JsonNode webhook) {
        if (webhook == null || !webhook.hasNonNull("data")
                || !webhook.hasNonNull("signature") || checksumKey.isBlank()) return false;
        String expected = createWebhookSignature(webhook.get("data"));
        String supplied = webhook.get("signature").asText("");
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.US_ASCII),
                supplied.toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.US_ASCII));
    }

    public boolean confirmWebhookPayment(JsonNode webhook, PaymentTransactionService transactions) {
        JsonNode data = webhook.get("data");
        if (!webhook.path("success").asBoolean(false)
                || !"00".equals(webhook.path("code").asText())
                || !"00".equals(data.path("code").asText())
                || !data.hasNonNull("orderCode") || !data.hasNonNull("amount")) {
            return false;
        }
        long orderCode = data.path("orderCode").asLong(-1);
        long amount = data.path("amount").asLong(-1);
        if (orderCode <= 0 || amount <= 0) return false;
        return transactions.confirmPayOsPayment(
                orderCode, amount, parseTransferTime(data.path("transactionDateTime").asText(null)));
    }

    private StudentCheckoutResponse response(
            PaymentTransaction transaction, long orderCode, String description, String checkoutUrl) {
        return new StudentCheckoutResponse(
                transaction.id().toString(), transaction.orderCode(), transaction.planName(),
                transaction.amount(), transaction.status(), "", "", "", description, "",
                transaction.createdAt().plus(PAYMENT_LIFETIME), checkoutUrl, "PAYOS");
    }

    private String createPaymentSignature(long amount, String cancel, String description, long orderCode, String returned) {
        String data = "amount=" + amount
                + "&cancelUrl=" + cancel
                + "&description=" + description
                + "&orderCode=" + orderCode
                + "&returnUrl=" + returned;
        return hmacSha256(checksumKey, data);
    }

    private String createWebhookSignature(JsonNode data) {
        Map<String, String> fields = new TreeMap<>();
        data.fields().forEachRemaining(entry -> fields.put(entry.getKey(), canonicalValue(entry.getValue())));
        String query = fields.entrySet().stream()
                .map(entry -> encode(entry.getKey()) + "=" + encode(entry.getValue()))
                .collect(java.util.stream.Collectors.joining("&"));
        return hmacSha256(checksumKey, query);
    }

    private static String canonicalValue(JsonNode value) {
        if (value == null || value.isNull()) return "";
        if (value.isContainerNode()) return value.toString();
        return value.asText();
    }

    private static String hmacSha256(String secret, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("Không thể tạo chữ ký PayOS.", ex);
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8)
                .replace("+", "%20")
                .replace("%21", "!")
                .replace("%27", "'")
                .replace("%28", "(")
                .replace("%29", ")")
                .replace("%7E", "~");
    }

    private static String payOsDescription(long orderCode) {
        String suffix = Long.toString(orderCode, 36).toUpperCase(java.util.Locale.ROOT);
        return "T" + suffix.substring(Math.max(0, suffix.length() - 8));
    }

    private static Instant parseTransferTime(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return java.time.OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException offsetParseError) {
            try {
                return LocalDateTime.parse(value, PAYOS_LOCAL_TIME).atZone(PAYOS_LOCAL_ZONE).toInstant();
            } catch (DateTimeParseException localParseError) {
                return null;
            }
        }
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private record PayOsStoredLink(Long orderCode, String checkoutUrl) { }
    private record PayOsCreateRequest(
            long orderCode, long amount, String description, String cancelUrl,
            String returnUrl, long expiredAt, String signature) { }
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record PayOsApiResponse(String code, String desc, PayOsPaymentData data) { }
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record PayOsPaymentData(String checkoutUrl, long orderCode, long amount, String description) { }
}

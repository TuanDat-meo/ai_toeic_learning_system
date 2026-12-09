package com.toeic.ai.toeic_api.billing;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class SePayTransactionSyncService {
    private static final Logger log = LoggerFactory.getLogger(SePayTransactionSyncService.class);
    private static final ZoneId SEPAY_LOCAL_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter SEPAY_LOCAL_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Duration MIN_POLL_INTERVAL = Duration.ofSeconds(5);

    private final JdbcTemplate jdbc;
    private final PaymentTransactionService transactions;
    private final RestClient sepayClient;
    private final String apiToken;
    private final String webhookToken;
    private final AtomicBoolean syncInFlight = new AtomicBoolean(false);

    private volatile Instant lastAttemptAt;
    private volatile Instant lastSyncedAt;
    private volatile String lastSyncMessage = "Chưa thực hiện đồng bộ từ SePay API.";

    public SePayTransactionSyncService(
            JdbcTemplate jdbc,
            PaymentTransactionService transactions,
            @Value("${app.payment.sepay.api-token:}") String apiToken,
            @Value("${app.payment.sepay.webhook-token:}") String webhookToken,
            @Value("${app.payment.sepay.api-base-url:https://my.sepay.vn}") String apiBaseUrl) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.apiToken = apiToken == null ? "" : apiToken.trim();
        this.webhookToken = webhookToken == null ? "" : webhookToken.trim();

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(6));
        String baseUrl = (apiBaseUrl == null || apiBaseUrl.isBlank()) ? "https://my.sepay.vn" : apiBaseUrl.trim();
        this.sepayClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
    }

    public boolean isApiSyncConfigured() {
        return !apiToken.isBlank();
    }

    public boolean isWebhookConfigured() {
        return !webhookToken.isBlank();
    }

    public SePayIntegrationStatus getStatus() {
        return new SePayIntegrationStatus(
                isApiSyncConfigured(),
                isWebhookConfigured(),
                "/api/webhooks/sepay",
                lastSyncedAt,
                lastSyncMessage);
    }

    @Scheduled(fixedDelayString = "${app.payment.sepay.sync-interval-ms:15000}")
    public void scheduledSync() {
        syncPendingIfThrottled();
    }

    public void syncPendingIfThrottled() {
        if (!isApiSyncConfigured() || !hasOpenBankOrders()) return;
        Instant previous = lastAttemptAt;
        Instant now = Instant.now();
        if (previous != null && Duration.between(previous, now).compareTo(MIN_POLL_INTERVAL) < 0) return;
        syncPendingNow();
    }

    public SePaySyncResult syncPendingNow() {
        Instant now = Instant.now();
        if (!isApiSyncConfigured()) {
            String msg = "Chưa cấu hình SEPAY_API_TOKEN. Hệ thống đang chờ Webhook (/api/webhooks/sepay) hoặc Admin duyệt thủ công.";
            lastSyncMessage = msg;
            return new SePaySyncResult(false, isWebhookConfigured(), 0, 0, msg, now);
        }
        if (!syncInFlight.compareAndSet(false, true)) {
            return new SePaySyncResult(true, isWebhookConfigured(), 0, 0,
                    "Đang đồng bộ giao dịch từ SePay...", lastSyncedAt != null ? lastSyncedAt : now);
        }
        lastAttemptAt = now;
        try {
            SePayTransactionsResponse payload = sepayClient.get()
                    .uri("/userapi/transactions/list?limit=50")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiToken)
                    .retrieve()
                    .body(SePayTransactionsResponse.class);
            List<SePayApiTransaction> items = payload == null
                    ? List.of()
                    : (payload.transactions() != null ? payload.transactions()
                            : (payload.data() != null ? payload.data() : List.of()));
            int scanned = 0;
            int matched = 0;
            for (SePayApiTransaction item : items) {
                long amountIn = parseAmountIn(item.amountIn());
                if (amountIn <= 0) continue;
                scanned++;
                String description = java.util.stream.Stream.of(
                                item.transactionContent(), item.code(), item.referenceNumber())
                        .filter(part -> part != null && !part.isBlank())
                        .map(value -> value.trim())
                        .collect(java.util.stream.Collectors.joining(" "));
                if (description.isEmpty()) continue;
                if (transactions.confirmSePayPayment(description, amountIn, parseTransferTime(item.transactionDate()))) {
                    matched++;
                }
            }
            lastSyncedAt = Instant.now();
            lastSyncMessage = matched > 0
                    ? "Đã đối soát " + scanned + " giao dịch SePay, khớp " + matched + " đơn."
                    : "Đã kiểm tra " + scanned + " giao dịch tiền vào từ SePay (chưa có đơn mới khớp).";
            return new SePaySyncResult(true, isWebhookConfigured(), scanned, matched, lastSyncMessage, lastSyncedAt);
        } catch (Exception ex) {
            log.warn("Failed to sync transactions from SePay API: {}", ex.getMessage());
            lastSyncMessage = "Không thể kết nối SePay API: " + ex.getMessage();
            return new SePaySyncResult(true, isWebhookConfigured(), 0, 0, lastSyncMessage, Instant.now());
        } finally {
            syncInFlight.set(false);
        }
    }

    private boolean hasOpenBankOrders() {
        Integer openCount = jdbc.queryForObject("""
                SELECT count(*)
                FROM payment_transactions
                WHERE payment_method = 'BANK_TRANSFER'
                  AND payment_provider = 'SEPAY'
                  AND status IN ('PENDING', 'REVIEW_REQUIRED', 'EXPIRED')
                  AND created_at > now() - INTERVAL '24 hours'
                """, Integer.class);
        return openCount != null && openCount > 0;
    }

    private static long parseAmountIn(String raw) {
        if (raw == null || raw.isBlank()) return 0;
        try {
            return (long) Math.floor(Double.parseDouble(raw.trim()));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static Instant parseTransferTime(String transactionDate) {
        if (transactionDate == null || transactionDate.isBlank()) return null;
        try {
            return OffsetDateTime.parse(transactionDate).toInstant();
        } catch (DateTimeParseException offsetParseError) {
            try {
                return LocalDateTime.parse(transactionDate, SEPAY_LOCAL_TIME)
                        .atZone(SEPAY_LOCAL_ZONE)
                        .toInstant();
            } catch (DateTimeParseException localParseError) {
                return null;
            }
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record SePayTransactionsResponse(
            Object status,
            List<SePayApiTransaction> transactions,
            List<SePayApiTransaction> data) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record SePayApiTransaction(
            String id,
            @JsonProperty("transaction_date") String transactionDate,
            @JsonProperty("amount_in") String amountIn,
            @JsonProperty("transaction_content") String transactionContent,
            @JsonProperty("reference_number") String referenceNumber,
            String code) { }

    public record SePaySyncResult(
            boolean apiSyncConfigured,
            boolean webhookConfigured,
            int scanned,
            int matched,
            String message,
            Instant syncedAt) { }

    public record SePayIntegrationStatus(
            boolean apiSyncConfigured,
            boolean webhookConfigured,
            String webhookEndpointPath,
            Instant lastSyncAt,
            String lastSyncMessage) { }
}

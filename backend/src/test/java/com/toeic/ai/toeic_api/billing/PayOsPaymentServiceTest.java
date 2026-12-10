package com.toeic.ai.toeic_api.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;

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
                  "signature": "183547c7732ff1fa7c4a3c3a01497e9e090393bf6cf83f13aacaab76a534a1e7"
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
        assertThatThrownBy(service::requireConfigured)
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void rejectsUnsupportedPaymentProvider() {
        assertThatThrownBy(() -> new PayOsPaymentService(
                mock(JdbcTemplate.class), "", "", "", "https://api-merchant.payos.vn",
                "", "", "STRIPE", "https://example.com"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void createOrResumeCheckoutReturnsStoredLinkOrCallsPayOsApi() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        UUID txId = UUID.randomUUID();
        PaymentTransaction tx = new PaymentTransaction(
                txId, "TX-1", "ORD-1", UUID.randomUUID().toString(), "User", "u@test.com",
                UUID.randomUUID().toString(), "Pro", 50000L, "PAYOS", "PENDING", null, "", Instant.now());

        AtomicInteger statusCode = new AtomicInteger(200);
        AtomicInteger callMode = new AtomicInteger(0);
        HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/v2/payment-requests", exchange -> {
            String body = switch (callMode.get()) {
                case 0 -> """
                        {"code":"00","desc":"ok","data":{"checkoutUrl":"https://pay.payos.vn/web/abc","orderCode":777,"amount":50000,"description":"T1"}}
                        """;
                case 1 -> """
                        {"code":"01","desc":"fail","data":null}
                        """;
                default -> "error";
            };
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(statusCode.get(), bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();
        try {
            String baseUrl = "http://localhost:" + server.getAddress().getPort();
            PayOsPaymentService service = new PayOsPaymentService(
                    jdbc, "client-id", "api-key", "checksum-key", baseUrl,
                    "", "", "PAYOS", "https://example.com/");

            // 1. Not found
            when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Object>>any(), eq(txId)))
                    .thenReturn(List.of());
            assertThatThrownBy(() -> service.createOrResumeCheckout(tx))
                    .isInstanceOf(ResponseStatusException.class)
                    .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                    .isEqualTo(HttpStatus.NOT_FOUND);

            // 2. Stored checkoutUrl already exists
            when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Object>>any(), eq(txId)))
                    .thenAnswer(inv -> {
                        RowMapper<?> mapper = inv.getArgument(1);
                        ResultSet rs = mock(ResultSet.class);
                        when(rs.getLong("payos_order_code")).thenReturn(555L);
                        when(rs.wasNull()).thenReturn(false);
                        when(rs.getString("payos_checkout_url")).thenReturn("https://pay.payos.vn/existing");
                        return List.of(mapper.mapRow(rs, 0));
                    });
            StudentCheckoutResponse resumed = service.createOrResumeCheckout(tx);
            assertThat(resumed.checkoutUrl()).isEqualTo("https://pay.payos.vn/existing");
            assertThat(resumed.provider()).isEqualTo("PAYOS");

            // 3. New link generated via PayOS HTTP call
            when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Object>>any(), eq(txId)))
                    .thenAnswer(inv -> {
                        RowMapper<?> mapper = inv.getArgument(1);
                        ResultSet rs = mock(ResultSet.class);
                        when(rs.getLong("payos_order_code")).thenReturn(0L);
                        when(rs.wasNull()).thenReturn(true);
                        when(rs.getString("payos_checkout_url")).thenReturn(null);
                        return List.of(mapper.mapRow(rs, 0));
                    });
            when(jdbc.queryForObject("SELECT nextval('payos_order_code_seq')", Long.class)).thenReturn(777L);

            StudentCheckoutResponse created = service.createOrResumeCheckout(tx);
            assertThat(created.checkoutUrl()).isEqualTo("https://pay.payos.vn/web/abc");
            verify(jdbc).update(contains("SET payos_order_code = ?, payos_checkout_url = ?"),
                    eq(777L), eq("https://pay.payos.vn/web/abc"), eq(txId));

            // 4. Invalid PayOS payload -> BAD_GATEWAY
            callMode.set(1);
            assertThatThrownBy(() -> service.createOrResumeCheckout(tx))
                    .isInstanceOf(ResponseStatusException.class)
                    .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                    .isEqualTo(HttpStatus.BAD_GATEWAY);

            // 5. HTTP 500 error -> BAD_GATEWAY
            statusCode.set(500);
            callMode.set(2);
            assertThatThrownBy(() -> service.createOrResumeCheckout(tx))
                    .isInstanceOf(ResponseStatusException.class)
                    .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                    .isEqualTo(HttpStatus.BAD_GATEWAY);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void confirmWebhookPaymentValidatesFieldsAndParsesTimestamps() throws Exception {
        PayOsPaymentService service = new PayOsPaymentService(
                mock(JdbcTemplate.class), "cid", "key", "chk", "https://api-merchant.payos.vn",
                "", "", "PAYOS", "https://example.com");
        PaymentTransactionService txService = mock(PaymentTransactionService.class);

        assertThat(service.verifyWebhook(null)).isFalse();

        var failedWebhook = objectMapper.readTree("""
                {"code":"00","success":false,"data":{"code":"00","orderCode":123,"amount":5000}}
                """);
        assertThat(service.confirmWebhookPayment(failedWebhook, txService)).isFalse();
        verify(txService, never()).confirmPayOsPayment(any(Long.class), any(Long.class), any());

        var invalidNumbers = objectMapper.readTree("""
                {"code":"00","success":true,"data":{"code":"00","orderCode":0,"amount":-1}}
                """);
        assertThat(service.confirmWebhookPayment(invalidNumbers, txService)).isFalse();

        when(txService.confirmPayOsPayment(eq(123L), eq(5000L), any())).thenReturn(true);
        var validLocalTime = objectMapper.readTree("""
                {"code":"00","success":true,"data":{"code":"00","orderCode":123,"amount":5000,"transactionDateTime":"2026-12-10 09:30:00"}}
                """);
        assertThat(service.confirmWebhookPayment(validLocalTime, txService)).isTrue();

        var validOffsetTime = objectMapper.readTree("""
                {"code":"00","success":true,"data":{"code":"00","orderCode":123,"amount":5000,"transactionDateTime":"2026-12-10T09:30:00+07:00"}}
                """);
        assertThat(service.confirmWebhookPayment(validOffsetTime, txService)).isTrue();

        var badTime = objectMapper.readTree("""
                {"code":"00","success":true,"data":{"code":"00","orderCode":123,"amount":5000,"transactionDateTime":"not-a-date"}}
                """);
        assertThat(service.confirmWebhookPayment(badTime, txService)).isTrue();
    }

    private static String contains(String fragment) {
        return org.mockito.ArgumentMatchers.contains(fragment);
    }
}

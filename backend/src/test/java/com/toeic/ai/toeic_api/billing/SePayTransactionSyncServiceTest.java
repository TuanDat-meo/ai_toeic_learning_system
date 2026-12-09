package com.toeic.ai.toeic_api.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class SePayTransactionSyncServiceTest {
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
    }

    @Test
    void reportsConfigurationAndSkipsApiWhenTokenIsMissing() {
        var service = new SePayTransactionSyncService(mock(org.springframework.jdbc.core.JdbcTemplate.class),
                mock(PaymentTransactionService.class), " ", "webhook-secret", "http://localhost:1");

        var result = service.syncPendingNow();
        var status = service.getStatus();

        assertThat(result.apiSyncConfigured()).isFalse();
        assertThat(result.webhookConfigured()).isTrue();
        assertThat(status.apiSyncConfigured()).isFalse();
        assertThat(status.webhookEndpointPath()).isEqualTo("/api/webhooks/sepay");
    }

    @Test
    void syncsTransactionsFromApiAndParsesAmountAndTransferTimeVariants() throws Exception {
        var payment = mock(PaymentTransactionService.class);
        when(payment.confirmSePayPayment(any(String.class), any(Long.class), nullable(Instant.class))).thenReturn(true);
        startServer("""
                {"transactions":[
                  {"amount_in":"0","transaction_content":"zero"},
                  {"amount_in":"bad","transaction_content":"bad amount"},
                  {"amount_in":"50.8","transaction_content":"  ORDER-1  ","transaction_date":"2026-12-09T10:00:00+07:00"},
                  {"amount_in":"30","transaction_content":"   ","code":"  REF-2 ","transaction_date":"2026-12-09 11:15:00"},
                  {"amount_in":"20","transaction_content":"ORDER-3","transaction_date":"not-a-date"}
                ]}
                """);
        var service = new SePayTransactionSyncService(mock(org.springframework.jdbc.core.JdbcTemplate.class), payment,
                "api-secret", "", baseUrl());

        var result = service.syncPendingNow();

        assertThat(result.apiSyncConfigured()).isTrue();
        assertThat(result.scanned()).isEqualTo(3);
        assertThat(result.matched()).isEqualTo(3);
        assertThat(result.syncedAt()).isNotNull();
        verify(payment).confirmSePayPayment(eq("ORDER-1"), eq(50L), eq(Instant.parse("2026-12-09T03:00:00Z")));
        verify(payment).confirmSePayPayment(eq("REF-2"), eq(30L), eq(Instant.parse("2026-12-09T04:15:00Z")));
        verify(payment).confirmSePayPayment(eq("ORDER-3"), eq(20L), eq(null));
    }

    @Test
    void returnsApiErrorInStatusWhenRemoteServerFails() throws Exception {
        startServer("upstream unavailable", 503);
        var service = new SePayTransactionSyncService(mock(org.springframework.jdbc.core.JdbcTemplate.class),
                mock(PaymentTransactionService.class), "api-secret", "", baseUrl());

        var result = service.syncPendingNow();

        assertThat(result.apiSyncConfigured()).isTrue();
        assertThat(result.scanned()).isZero();
        assertThat(result.message()).contains("SePay API");
        assertThat(service.getStatus().lastSyncMessage()).isEqualTo(result.message());
    }

    @Test
    void pollsOnlyWhenOpenOrdersExistAndThrottlesRepeatedAttempts() throws Exception {
        var jdbc = mock(org.springframework.jdbc.core.JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), eq(Integer.class))).thenReturn(0, 2);
        var requests = new AtomicInteger();
        startServer("{\"data\":[]}", 200, requests);
        var service = new SePayTransactionSyncService(jdbc, mock(PaymentTransactionService.class),
                "api-secret", "", baseUrl());

        service.syncPendingIfThrottled();
        service.syncPendingIfThrottled();
        service.syncPendingIfThrottled();

        assertThat(requests.get()).isEqualTo(1);
        verify(jdbc, org.mockito.Mockito.times(3)).queryForObject(anyString(), eq(Integer.class));
    }

    private void startServer(String response) throws Exception {
        startServer(response, 200);
    }

    private void startServer(String response, int status) throws Exception {
        startServer(response, status, new AtomicInteger());
    }

    private void startServer(String response, int status, AtomicInteger requests) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/userapi/transactions/list", exchange -> {
            requests.incrementAndGet();
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (var body = exchange.getResponseBody()) {
                body.write(bytes);
            }
        });
        server.start();
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }
}

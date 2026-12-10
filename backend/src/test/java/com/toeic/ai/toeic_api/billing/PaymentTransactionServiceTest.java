package com.toeic.ai.toeic_api.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.server.ResponseStatusException;

import com.toeic.ai.toeic_api.notification.NotificationService;
import com.toeic.ai.toeic_api.settings.SystemSettings;
import com.toeic.ai.toeic_api.settings.SystemSettingsService;

class PaymentTransactionServiceTest {
    @Test
    void mapsAdminAndStudentTransactionRowsIncludingNullablePaymentTimes() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        UUID transactionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        Timestamp createdAt = Timestamp.from(Instant.parse("2026-10-18T20:00:00Z"));
        Timestamp paidAt = Timestamp.from(Instant.parse("2026-10-18T20:05:00Z"));
        ResultSet adminRow = mock(ResultSet.class);
        when(adminRow.getObject("id", UUID.class)).thenReturn(transactionId);
        when(adminRow.getObject("user_id", UUID.class)).thenReturn(userId);
        when(adminRow.getObject("plan_id", UUID.class)).thenReturn(planId);
        when(adminRow.getString("transaction_code")).thenReturn("TX-ADMIN");
        when(adminRow.getString("order_code")).thenReturn("ORDER-ADMIN");
        when(adminRow.getString("user_name")).thenReturn("Student");
        when(adminRow.getString("user_email")).thenReturn("student@test.local");
        when(adminRow.getString("plan_name")).thenReturn("PRO");
        when(adminRow.getLong("amount")).thenReturn(75000L);
        when(adminRow.getString("payment_method")).thenReturn("BANK_TRANSFER");
        when(adminRow.getString("status")).thenReturn("PENDING");
        when(adminRow.getTimestamp("paid_at")).thenReturn(null);
        when(adminRow.getString("note")).thenReturn(null);
        when(adminRow.getTimestamp("created_at")).thenReturn(createdAt);
        when(adminRow.getString("payment_content")).thenReturn("QR-ADMIN");

        ResultSet studentRow = mock(ResultSet.class);
        when(studentRow.getObject("id", UUID.class)).thenReturn(transactionId);
        when(studentRow.getObject("plan_id", UUID.class)).thenReturn(planId);
        when(studentRow.getString("transaction_code")).thenReturn("TX-STUDENT");
        when(studentRow.getString("order_code")).thenReturn("ORDER-STUDENT");
        when(studentRow.getString("plan_name")).thenReturn("PRO");
        when(studentRow.getLong("amount")).thenReturn(75000L);
        when(studentRow.getString("payment_method")).thenReturn("BANK_TRANSFER");
        when(studentRow.getString("status")).thenReturn("SUCCESS");
        when(studentRow.getTimestamp("paid_at")).thenReturn(paidAt);
        when(studentRow.getTimestamp("created_at")).thenReturn(createdAt);
        when(studentRow.getString("payment_content")).thenReturn("QR-STUDENT");

        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<PaymentTransaction>>any())).thenAnswer(invocation -> {
            RowMapper<PaymentTransaction> mapper = invocation.getArgument(1);
            return List.of(mapper.mapRow(adminRow, 0));
        });
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<StudentPaymentTransaction>>any(), eq(userId)))
                .thenAnswer(invocation -> {
                    RowMapper<StudentPaymentTransaction> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(studentRow, 0));
                });
        PaymentTransactionService service = new PaymentTransactionService(
                jdbc, mock(SubscriptionService.class), mock(VietQrPaymentService.class));

        PaymentTransaction adminResult = service.listTransactions().getFirst();
        StudentPaymentTransaction studentResult = service.listTransactionsForUser(userId).getFirst();

        assertThat(adminResult.id()).isEqualTo(transactionId);
        assertThat(adminResult.userId()).isEqualTo(userId.toString());
        assertThat(adminResult.paidAt()).isNull();
        assertThat(adminResult.paymentContent()).isEqualTo("QR-ADMIN");
        assertThat(studentResult.id()).isEqualTo(transactionId);
        assertThat(studentResult.planId()).isEqualTo(planId);
        assertThat(studentResult.paidAt()).isEqualTo(paidAt.toInstant());
        assertThat(studentResult.paymentContent()).isEqualTo("QR-STUDENT");
    }

    @Test
    void confirmingAPendingTransactionActivatesItsPaidPlan() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SubscriptionService subscriptions = mock(SubscriptionService.class);
        UUID transactionId = UUID.randomUUID();
        PaymentTransaction transaction = transaction(transactionId, "SUCCESS");
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        when(jdbc.queryForObject(anyString(), ArgumentMatchers.<RowMapper<Object>>any(), any(Object[].class)))
                .thenReturn(transaction);
        PaymentTransactionService service = new PaymentTransactionService(jdbc, subscriptions, mock(VietQrPaymentService.class));

        PaymentTransaction result = service.confirm(transactionId);

        assertThat(result.status()).isEqualTo("SUCCESS");
        verify(subscriptions).activatePaidSubscription(transactionId);
    }

    @Test
    void refundingATransactionRevokesTheSubscriptionCreatedFromIt() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SubscriptionService subscriptions = mock(SubscriptionService.class);
        UUID transactionId = UUID.randomUUID();
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        when(jdbc.queryForObject(anyString(), ArgumentMatchers.<RowMapper<Object>>any(), any(Object[].class)))
                .thenReturn(transaction(transactionId, "REFUNDED"));
        PaymentTransactionService service = new PaymentTransactionService(jdbc, subscriptions, mock(VietQrPaymentService.class));

        PaymentTransaction result = service.refund(transactionId);

        assertThat(result.status()).isEqualTo("REFUNDED");
        verify(subscriptions).revokePaidSubscription(transactionId);
    }

    @Test
    void confirmsAWebhookDeliveredLateWhenTransferWasBeforeTheInvoiceDeadline() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SubscriptionService subscriptions = mock(SubscriptionService.class);
        UUID transactionId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-10-18T20:00:00Z");
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<Object>>any(), eq("payment TOEICREFERENCE")))
                .thenReturn(List.of(new PaymentTransactionService.SePayPaymentMatch(
                        transactionId, 75_000, "EXPIRED", createdAt)));
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        PaymentTransactionService service = new PaymentTransactionService(
                jdbc, subscriptions, mock(VietQrPaymentService.class));

        boolean matched = service.confirmSePayPayment(
                "payment TOEICREFERENCE", 75_000, createdAt.plusSeconds(29 * 60L));

        assertThat(matched).isTrue();
        verify(subscriptions).activatePaidSubscription(transactionId);
    }

    @Test
    void routesLateOrUnverifiableTransfersToManualReviewWithoutActivatingThePlan() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SubscriptionService subscriptions = mock(SubscriptionService.class);
        UUID transactionId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-10-18T20:00:00Z");
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<Object>>any(), eq("payment TOEICREFERENCE")))
                .thenReturn(List.of(new PaymentTransactionService.SePayPaymentMatch(
                        transactionId, 75_000, "EXPIRED", createdAt)));
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        PaymentTransactionService service = new PaymentTransactionService(
                jdbc, subscriptions, mock(VietQrPaymentService.class));

        boolean matched = service.confirmSePayPayment("payment TOEICREFERENCE", 75_000, null);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(sql.capture(), any(Object[].class));
        assertThat(matched).isTrue();
        assertThat(sql.getValue()).contains("REVIEW_REQUIRED");
        verify(subscriptions, never()).activatePaidSubscription(transactionId);
    }

    @Test
    void routesTransfersWithAnIncorrectAmountToManualReview() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SubscriptionService subscriptions = mock(SubscriptionService.class);
        UUID transactionId = UUID.randomUUID();
        Instant createdAt = Instant.now();
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<Object>>any(), eq("payment TOEICREFERENCE")))
                .thenReturn(List.of(new PaymentTransactionService.SePayPaymentMatch(
                        transactionId, 75_000, "PENDING", createdAt)));
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        PaymentTransactionService service = new PaymentTransactionService(
                jdbc, subscriptions, mock(VietQrPaymentService.class));

        boolean matched = service.confirmSePayPayment("payment TOEICREFERENCE", 70_000, createdAt.plusSeconds(60));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(sql.capture(), any(Object[].class));
        assertThat(matched).isTrue();
        assertThat(sql.getValue()).contains("REVIEW_REQUIRED");
        verify(subscriptions, never()).activatePaidSubscription(transactionId);
    }

    @Test
    void refusesWebhookDescriptionsMatchingMoreThanOnePaymentReference() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        UUID firstId = UUID.randomUUID();
        Instant createdAt = Instant.now();
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<Object>>any(), eq("two references")))
                .thenReturn(List.of(
                        new PaymentTransactionService.SePayPaymentMatch(firstId, 75_000, "PENDING", createdAt),
                        new PaymentTransactionService.SePayPaymentMatch(UUID.randomUUID(), 75_000, "PENDING", createdAt)));
        PaymentTransactionService service = new PaymentTransactionService(
                jdbc, mock(SubscriptionService.class), mock(VietQrPaymentService.class));

        boolean matched = service.confirmSePayPayment("two references", 75_000, Instant.now());

        assertThat(matched).isFalse();
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void confirmsPayOsWebhookForAnExactOrderAndAmount() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SubscriptionService subscriptions = mock(SubscriptionService.class);
        UUID transactionId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-10-18T20:00:00Z");
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<Object>>any(), eq(1_000_000_000L)))
                .thenReturn(List.of(new PaymentTransactionService.SePayPaymentMatch(
                        transactionId, 4_000, "PENDING", createdAt)));
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        PaymentTransactionService service = new PaymentTransactionService(
                jdbc, subscriptions, mock(VietQrPaymentService.class));

        boolean matched = service.confirmPayOsPayment(
                1_000_000_000L, 4_000, createdAt.plusSeconds(60));

        assertThat(matched).isTrue();
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), ArgumentMatchers.<RowMapper<Object>>any(), eq(1_000_000_000L));
        assertThat(sql.getValue()).contains("payment_provider = 'PAYOS'");
        verify(subscriptions).activatePaidSubscription(transactionId);
    }

    @Test
    void routesPayOsAmountMismatchToManualReview() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SubscriptionService subscriptions = mock(SubscriptionService.class);
        UUID transactionId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-10-18T20:00:00Z");
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<Object>>any(), eq(1_000_000_000L)))
                .thenReturn(List.of(new PaymentTransactionService.SePayPaymentMatch(
                        transactionId, 4_000, "PENDING", createdAt)));
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        PaymentTransactionService service = new PaymentTransactionService(
                jdbc, subscriptions, mock(VietQrPaymentService.class));

        boolean matched = service.confirmPayOsPayment(
                1_000_000_000L, 3_000, createdAt.plusSeconds(60));

        assertThat(matched).isTrue();
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(sql.capture(), any(Object[].class));
        assertThat(sql.getValue()).contains("REVIEW_REQUIRED");
        verify(subscriptions, never()).activatePaidSubscription(transactionId);
    }

    @Test
    void expiresOnlyUnpaidVietQrOrdersWithAnExistingQrSession() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.update(anyString())).thenReturn(1);
        PaymentTransactionService service = new PaymentTransactionService(
                jdbc, mock(SubscriptionService.class), mock(VietQrPaymentService.class));

        service.expireUnpaidStudentOrders();

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(sql.capture());
        assertThat(sql.getValue())
                .contains("status = 'PENDING'")
                .contains("payment_method = 'BANK_TRANSFER'")
                .contains("INTERVAL '30 minutes'")
                .contains("payment_provider = 'PAYOS'")
                .contains("FROM payment_qr_sessions");
    }

    @Test
    void validatesPaymentMethodAndStatusCombinationsBeforeDatabaseAccess() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SubscriptionService subscriptions = mock(SubscriptionService.class);
        PaymentTransactionService service = new PaymentTransactionService(jdbc, subscriptions, mock(VietQrPaymentService.class));

        assertBadRequest(service, request("CRYPTO", "PENDING", null));
        assertBadRequest(service, request("MOMO", "UNKNOWN", null));
        assertBadRequest(service, request("MOMO", "REFUNDED", Instant.now()));
        assertBadRequest(service, request("MOMO", "SUCCESS", null));
        verifyNoInteractions(jdbc, subscriptions);
    }

    @Test
    void blocksCashCheckoutWhenTheAdminSettingIsDisabled() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SystemSettingsService settings = mock(SystemSettingsService.class);
        when(settings.getSettings()).thenReturn(mock(SystemSettings.class));
        PaymentTransactionService service = new PaymentTransactionService(
                jdbc, mock(SubscriptionService.class), mock(VietQrPaymentService.class), null, null, settings);

        assertThatThrownBy(() -> service.createStudentCheckoutOrder(UUID.randomUUID(), UUID.randomUUID(), "CASH"))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("403");
        verifyNoInteractions(jdbc);
    }

    @Test
    void createsAndResumesCashCheckoutWithoutGeneratingQr() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        VietQrPaymentService vietQr = mock(VietQrPaymentService.class);
        SystemSettingsService settings = mock(SystemSettingsService.class);
        SystemSettings enabledSettings = new SystemSettings(
                "TOEIC", "help@example.test", 30, "19:00",
                new com.toeic.ai.toeic_api.settings.SystemSettingNotifications(true, true, false),
                true, 650, 20, true, false, false, true, 1, Instant.now());
        when(settings.getSettings()).thenReturn(enabledSettings);
        UUID userId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        UUID transactionId = UUID.randomUUID();
        PaymentTransaction transaction = new PaymentTransaction(
                transactionId, "CASH-1", "ORDER-1", userId.toString(), "Student", "student@example.test",
                planId.toString(), "Premium", 75_000, "CASH", "PENDING", null,
                "Thanh toán tiền mặt; đang chờ Admin xác nhận.", Instant.now());
        when(jdbc.query(ArgumentMatchers.contains("SELECT id FROM users"),
                ArgumentMatchers.<RowMapper<UUID>>any(), eq(userId))).thenReturn(List.of(userId));
        when(jdbc.queryForObject(ArgumentMatchers.contains("SELECT EXISTS"), eq(Boolean.class), eq(userId)))
                .thenReturn(false);
        when(jdbc.query(ArgumentMatchers.startsWith("SELECT promotional_price"),
                ArgumentMatchers.<RowMapper<Long>>any(), eq(planId))).thenReturn(List.of(75_000L));
        when(jdbc.update(ArgumentMatchers.contains("AND p.promotional_price > 0"), any(Object[].class)))
                .thenReturn(1);
        when(jdbc.queryForObject(ArgumentMatchers.contains("transaction_code = ?"),
                ArgumentMatchers.<RowMapper<Object>>any(), anyString())).thenReturn(transaction);
        PaymentTransactionService service = new PaymentTransactionService(
                jdbc, mock(SubscriptionService.class), vietQr, null, null, settings);

        StudentCheckoutResponse created = service.createStudentCheckoutOrder(userId, planId, "CASH");
        assertThat(created.provider()).isEqualTo("CASH");
        assertThat(created.status()).isEqualTo("PENDING");
        assertThat(created.expiresAt()).isNull();

        when(jdbc.query(ArgumentMatchers.contains("status = 'PENDING'"),
                ArgumentMatchers.<RowMapper<PaymentTransaction>>any(), eq(transactionId), eq(userId)))
                .thenReturn(List.of(transaction));
        StudentCheckoutResponse resumed = service.refreshStudentCheckoutQr(transactionId, userId);
        assertThat(resumed.provider()).isEqualTo("CASH");
        verify(vietQr, never()).createQr(any());
    }

    @Test
    void mapsDuplicateAndMissingTransactionInsertTargetsToHttpErrors() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PaymentTransactionService service = new PaymentTransactionService(
                jdbc, mock(SubscriptionService.class), mock(VietQrPaymentService.class));
        when(jdbc.update(anyString(), any(Object[].class))).thenThrow(new DuplicateKeyException("duplicate"));
        assertThatThrownBy(() -> service.create(request("MOMO", "PENDING", null)))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");

        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(0);
        assertThatThrownBy(() -> service.create(request("MOMO", "PENDING", null)))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
    }

    @Test
    void validatesStudentAndPlanEligibilityBeforeCreatingCheckoutOrder() {
        UUID userId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PaymentTransactionService service = new PaymentTransactionService(
                jdbc, mock(SubscriptionService.class), mock(VietQrPaymentService.class));
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<UUID>>any(), eq(userId))).thenReturn(List.of());
        assertThatThrownBy(() -> service.createStudentOrder(userId, planId))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");

        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<UUID>>any(), eq(userId))).thenReturn(List.of(userId));
        when(jdbc.queryForObject(org.mockito.ArgumentMatchers.contains("SELECT EXISTS"), eq(Boolean.class), eq(userId)))
                .thenReturn(true, false, false);
        assertThatThrownBy(() -> service.createStudentOrder(userId, planId))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");

        when(jdbc.query(org.mockito.ArgumentMatchers.startsWith("SELECT promotional_price"),
                ArgumentMatchers.<RowMapper<Long>>any(), eq(planId))).thenReturn(List.of());
        assertThatThrownBy(() -> service.createStudentOrder(userId, planId))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        when(jdbc.query(org.mockito.ArgumentMatchers.startsWith("SELECT promotional_price"),
                ArgumentMatchers.<RowMapper<Long>>any(), eq(planId))).thenReturn(List.of(0L));
        assertThatThrownBy(() -> service.createStudentOrder(userId, planId))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
    }

    @Test
    void rejectsPendingOrderLookupOutsideTheOwnerOrAfterProcessing() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PaymentTransactionService service = new PaymentTransactionService(
                jdbc, mock(SubscriptionService.class), mock(VietQrPaymentService.class));
        UUID id = UUID.randomUUID();
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<PaymentTransaction>>any(), any(Object[].class)))
                .thenReturn(List.of());

        assertThatThrownBy(() -> service.findPendingStudentOrder(id, UUID.randomUUID()))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");
    }

    @Test
    void listsTransactionsAndStudentTransactionsWithRowMappers() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PaymentTransactionService service = new PaymentTransactionService(
                jdbc, mock(SubscriptionService.class), mock(VietQrPaymentService.class));
        UUID id = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        Instant now = Instant.parse("2026-05-01T00:00:00Z");

        when(jdbc.query(org.mockito.ArgumentMatchers.contains("ORDER BY t.created_at DESC"),
                ArgumentMatchers.<RowMapper<PaymentTransaction>>any()))
                .thenAnswer(inv -> {
                    RowMapper<PaymentTransaction> mapper = inv.getArgument(1);
                    java.sql.ResultSet rs = mock(java.sql.ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(id);
                    when(rs.getString("transaction_code")).thenReturn("TX-1");
                    when(rs.getString("order_code")).thenReturn("ORD-1");
                    when(rs.getObject("user_id", UUID.class)).thenReturn(userId);
                    when(rs.getString("user_name")).thenReturn("Student");
                    when(rs.getString("user_email")).thenReturn("s@test.com");
                    when(rs.getObject("plan_id", UUID.class)).thenReturn(planId);
                    when(rs.getString("plan_name")).thenReturn("Pro");
                    when(rs.getLong("amount")).thenReturn(75_000L);
                    when(rs.getString("payment_method")).thenReturn("BANK_TRANSFER");
                    when(rs.getString("status")).thenReturn("SUCCESS");
                    when(rs.getTimestamp("paid_at")).thenReturn(java.sql.Timestamp.from(now));
                    when(rs.getString("note")).thenReturn("ok");
                    when(rs.getTimestamp("created_at")).thenReturn(java.sql.Timestamp.from(now));
                    when(rs.getString("payment_content")).thenReturn("VQR-2");
                    return List.of(mapper.mapRow(rs, 0));
                });

        List<PaymentTransaction> all = service.listTransactions();
        assertThat(all).hasSize(1);
        assertThat(all.getFirst().paidAt()).isEqualTo(now);

        when(jdbc.query(org.mockito.ArgumentMatchers.contains("WHERE t.user_id = ?"),
                ArgumentMatchers.<RowMapper<StudentPaymentTransaction>>any(), eq(userId)))
                .thenAnswer(inv -> {
                    RowMapper<StudentPaymentTransaction> mapper = inv.getArgument(1);
                    java.sql.ResultSet rs = mock(java.sql.ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(id);
                    when(rs.getObject("plan_id", UUID.class)).thenReturn(planId);
                    when(rs.getString("transaction_code")).thenReturn("TX-2");
                    when(rs.getString("order_code")).thenReturn("ORD-2");
                    when(rs.getString("plan_name")).thenReturn("Pro");
                    when(rs.getLong("amount")).thenReturn(75_000L);
                    when(rs.getString("payment_method")).thenReturn("BANK_TRANSFER");
                    when(rs.getString("status")).thenReturn("PENDING");
                    when(rs.getTimestamp("paid_at")).thenReturn(null);
                    when(rs.getTimestamp("created_at")).thenReturn(java.sql.Timestamp.from(now));
                    when(rs.getString("payment_content")).thenReturn("VQR-2");
                    return List.of(mapper.mapRow(rs, 0));
                });

        List<StudentPaymentTransaction> mine = service.listTransactionsForUser(userId);
        assertThat(mine).hasSize(1);
        assertThat(mine.getFirst().paidAt()).isNull();
    }

    @Test
    void createsTransactionsAndStudentCheckoutOrdersAndHandlesConfirmRefundConflicts() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SubscriptionService subscriptions = mock(SubscriptionService.class);
        VietQrPaymentService vietQr = mock(VietQrPaymentService.class);
        PaymentTransactionService service = new PaymentTransactionService(jdbc, subscriptions, vietQr);

        UUID txId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        PaymentTransaction successTx = transaction(txId, "SUCCESS");
        PaymentTransaction pendingTx = transaction(txId, "PENDING");

        when(jdbc.update(org.mockito.ArgumentMatchers.contains("INSERT INTO payment_transactions"), any(Object[].class)))
                .thenReturn(1);
        when(jdbc.queryForObject(org.mockito.ArgumentMatchers.contains("transaction_code = ?"),
                ArgumentMatchers.<RowMapper<PaymentTransaction>>any(), anyString()))
                .thenReturn(successTx, pendingTx);

        PaymentTransaction createdSuccess = service.create(request("MOMO", "SUCCESS", Instant.now()));
        assertThat(createdSuccess.status()).isEqualTo("SUCCESS");
        verify(subscriptions).activatePaidSubscription(txId);

        // createStudentOrder -> inserted == 0 conflict, then happy path + createStudentCheckoutOrder + refreshStudentCheckoutQr
        when(jdbc.query(org.mockito.ArgumentMatchers.contains("SELECT id FROM users"),
                ArgumentMatchers.<RowMapper<UUID>>any(), eq(userId))).thenReturn(List.of(userId));
        when(jdbc.queryForObject(org.mockito.ArgumentMatchers.contains("SELECT EXISTS"), eq(Boolean.class), eq(userId)))
                .thenReturn(false);
        when(jdbc.query(org.mockito.ArgumentMatchers.startsWith("SELECT promotional_price"),
                ArgumentMatchers.<RowMapper<Long>>any(), eq(planId))).thenReturn(List.of(75_000L));
        when(jdbc.update(org.mockito.ArgumentMatchers.contains("AND p.promotional_price > 0"), any(Object[].class)))
                .thenReturn(0, 1);

        assertThatThrownBy(() -> service.createStudentOrder(userId, planId))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");

        StudentCheckoutResponse checkoutResp = mock(StudentCheckoutResponse.class);
        when(vietQr.createQr(pendingTx)).thenReturn(checkoutResp);
        assertThat(service.createStudentCheckoutOrder(userId, planId)).isSameAs(checkoutResp);
        verify(vietQr).requireConfigured();

        when(jdbc.query(org.mockito.ArgumentMatchers.contains("status = 'PENDING'"),
                ArgumentMatchers.<RowMapper<PaymentTransaction>>any(), eq(txId), eq(userId)))
                .thenReturn(List.of(pendingTx));
        assertThat(service.refreshStudentCheckoutQr(txId, userId)).isSameAs(checkoutResp);

        // confirm & refund conflict when updated == 0
        when(jdbc.update(org.mockito.ArgumentMatchers.contains("SET status = 'SUCCESS'"), any(Object[].class))).thenReturn(0);
        assertThatThrownBy(() -> service.confirm(txId))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");

        when(jdbc.update(org.mockito.ArgumentMatchers.contains("SET status = 'REFUNDED'"), eq(txId))).thenReturn(0);
        assertThatThrownBy(() -> service.refund(txId))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");
    }

    @Test
    void keepsReviewRequiredStatusForLateWebhookAndMapsSePayRows() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SubscriptionService subscriptions = mock(SubscriptionService.class);
        PaymentTransactionService service = new PaymentTransactionService(jdbc, subscriptions, mock(VietQrPaymentService.class));
        UUID txId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-01-01T00:00:00Z");

        when(jdbc.query(org.mockito.ArgumentMatchers.contains("FROM payment_qr_sessions q"),
                ArgumentMatchers.<RowMapper<PaymentTransactionService.SePayPaymentMatch>>any(), eq("late ref")))
                .thenAnswer(inv -> {
                    RowMapper<PaymentTransactionService.SePayPaymentMatch> mapper = inv.getArgument(1);
                    java.sql.ResultSet rs = mock(java.sql.ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(txId);
                    when(rs.getLong("amount")).thenReturn(75_000L);
                    when(rs.getString("status")).thenReturn("REVIEW_REQUIRED");
                    when(rs.getTimestamp("created_at")).thenReturn(java.sql.Timestamp.from(createdAt));
                    return List.of(mapper.mapRow(rs, 0));
                });

        assertThat(service.confirmSePayPayment("late ref", 75_000L, createdAt.plusSeconds(40 * 60L))).isTrue();
        verify(subscriptions, never()).activatePaidSubscription(any());
    }

    @Test
    void confirmsExpiredOrderManuallyAndActivatesSubscription() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SubscriptionService subscriptions = mock(SubscriptionService.class);
        UUID transactionId = UUID.randomUUID();
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        when(jdbc.queryForObject(anyString(), ArgumentMatchers.<RowMapper<Object>>any(), any(Object[].class)))
                .thenReturn(transaction(transactionId, "SUCCESS"));
        PaymentTransactionService service = new PaymentTransactionService(jdbc, subscriptions, mock(VietQrPaymentService.class));

        PaymentTransaction result = service.confirm(transactionId);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(sql.capture(), any(Object[].class));
        assertThat(sql.getValue()).contains("'EXPIRED'");
        assertThat(result.status()).isEqualTo("SUCCESS");
        verify(subscriptions).activatePaidSubscription(transactionId);
    }

    @Test
    void marksPendingTransactionAsFailedWithReason() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SubscriptionService subscriptions = mock(SubscriptionService.class);
        UUID transactionId = UUID.randomUUID();
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        when(jdbc.queryForObject(anyString(), ArgumentMatchers.<RowMapper<Object>>any(), any(Object[].class)))
                .thenReturn(transaction(transactionId, "FAILED"));
        PaymentTransactionService service = new PaymentTransactionService(jdbc, subscriptions, mock(VietQrPaymentService.class));

        PaymentTransaction result = service.fail(transactionId, "Chưa nhận được tiền");

        assertThat(result.status()).isEqualTo("FAILED");
        verify(subscriptions, never()).activatePaidSubscription(any());
    }

    @Test
    void requestManualReviewRoutesToReviewRequiredAndNotifiesAdminsWithoutActivatingPlan() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SubscriptionService subscriptions = mock(SubscriptionService.class);
        NotificationService notifications = mock(NotificationService.class);
        UUID transactionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        PaymentTransaction reviewTx = transaction(transactionId, "REVIEW_REQUIRED");

        when(jdbc.update(anyString(), eq(transactionId), eq(userId))).thenReturn(1);
        when(jdbc.query(
                ArgumentMatchers.contains("WHERE t.id = ? AND t.user_id = ?"),
                ArgumentMatchers.<RowMapper<PaymentTransaction>>any(),
                eq(transactionId),
                eq(userId)))
                .thenReturn(List.of(reviewTx));

        PaymentTransactionService service = new PaymentTransactionService(
                jdbc, subscriptions, mock(VietQrPaymentService.class), notifications);

        service.requestManualReview(transactionId, userId);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(sql.capture(), eq(transactionId), eq(userId));
        assertThat(sql.getValue()).contains("REVIEW_REQUIRED");
        verify(subscriptions, never()).activatePaidSubscription(any());
        verify(notifications).notifyAdminsPaymentReviewRequired(
                reviewTx.orderCode(), reviewTx.userName(), reviewTx.userEmail(), reviewTx.planName(), reviewTx.amount());
    }

    @Test
    void confirmsPayOsPaymentsAcrossEdgeCasesAndFindsStudentTransaction() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SubscriptionService subscriptions = mock(SubscriptionService.class);
        NotificationService notifications = mock(NotificationService.class);
        PaymentTransactionService service = new PaymentTransactionService(
                jdbc, subscriptions, mock(VietQrPaymentService.class), notifications);

        UUID txId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        // findStudentTransaction -> not found then found
        StudentPaymentTransaction expectedStudentTx = new StudentPaymentTransaction(
                txId, UUID.randomUUID(), "TX-1", "ORD-1", "Pro", 75_000L,
                "PAYOS", "PENDING", null, Instant.now(), "ref");
        when(jdbc.query(
                ArgumentMatchers.contains("WHERE t.id = ? AND t.user_id = ?"),
                ArgumentMatchers.<RowMapper<StudentPaymentTransaction>>any(),
                eq(txId), eq(userId)))
                .thenReturn(List.of(), List.of(expectedStudentTx));
        assertThatThrownBy(() -> service.findStudentTransaction(txId, userId))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("404");
        assertThat(service.findStudentTransaction(txId, userId)).isEqualTo(expectedStudentTx);

        // confirmPayOsPayment -> empty match, SUCCESS, FAILED
        when(jdbc.query(ArgumentMatchers.contains("WHERE payos_order_code = ?"),
                ArgumentMatchers.<RowMapper<PaymentTransactionService.SePayPaymentMatch>>any(), eq(101L)))
                .thenReturn(List.of());
        assertThat(service.confirmPayOsPayment(101L, 75_000L, Instant.now())).isFalse();

        Instant now = Instant.now();
        when(jdbc.query(ArgumentMatchers.contains("WHERE payos_order_code = ?"),
                ArgumentMatchers.<RowMapper<PaymentTransactionService.SePayPaymentMatch>>any(), eq(102L)))
                .thenReturn(List.of(new PaymentTransactionService.SePayPaymentMatch(txId, 75_000L, "SUCCESS", now)));
        assertThat(service.confirmPayOsPayment(102L, 75_000L, now)).isTrue();

        when(jdbc.query(ArgumentMatchers.contains("WHERE payos_order_code = ?"),
                ArgumentMatchers.<RowMapper<PaymentTransactionService.SePayPaymentMatch>>any(), eq(103L)))
                .thenReturn(List.of(new PaymentTransactionService.SePayPaymentMatch(txId, 75_000L, "FAILED", now)));
        assertThat(service.confirmPayOsPayment(103L, 75_000L, now)).isFalse();

        // Amount mismatch -> REVIEW_REQUIRED
        when(jdbc.query(ArgumentMatchers.contains("WHERE payos_order_code = ?"),
                ArgumentMatchers.<RowMapper<PaymentTransactionService.SePayPaymentMatch>>any(), eq(104L)))
                .thenReturn(List.of(new PaymentTransactionService.SePayPaymentMatch(txId, 75_000L, "PENDING", now)));
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        assertThat(service.confirmPayOsPayment(104L, 50_000L, now)).isTrue();

        // Null transfer time -> REVIEW_REQUIRED
        when(jdbc.query(ArgumentMatchers.contains("WHERE payos_order_code = ?"),
                ArgumentMatchers.<RowMapper<PaymentTransactionService.SePayPaymentMatch>>any(), eq(105L)))
                .thenReturn(List.of(new PaymentTransactionService.SePayPaymentMatch(txId, 75_000L, "PENDING", now)));
        assertThat(service.confirmPayOsPayment(105L, 75_000L, null)).isTrue();

        // On-time match -> SUCCESS + activate subscription + mark notification read
        when(jdbc.query(ArgumentMatchers.contains("WHERE payos_order_code = ?"),
                ArgumentMatchers.<RowMapper<PaymentTransactionService.SePayPaymentMatch>>any(), eq(106L)))
                .thenReturn(List.of(new PaymentTransactionService.SePayPaymentMatch(txId, 75_000L, "PENDING", now.minusSeconds(60))));
        when(jdbc.query(ArgumentMatchers.contains("SELECT order_code FROM payment_transactions"),
                ArgumentMatchers.<RowMapper<String>>any(), eq(txId)))
                .thenReturn(List.of("ORD-106"));

        assertThat(service.confirmPayOsPayment(106L, 75_000L, now)).isTrue();
        verify(subscriptions, org.mockito.Mockito.atLeastOnce()).activatePaidSubscription(txId);
        verify(notifications, org.mockito.Mockito.atLeastOnce()).markPaymentReviewNotificationsRead("ORD-106");
    }

    private void assertBadRequest(PaymentTransactionService service, PaymentTransactionRequest request) {
        assertThatThrownBy(() -> service.create(request))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
    }

    private static PaymentTransactionRequest request(String method, String status, Instant paidAt) {
        return new PaymentTransactionRequest("TX-1", "ORDER-1", UUID.randomUUID(), UUID.randomUUID(),
                75000, method, status, paidAt, "note");
    }

    private static PaymentTransaction transaction(UUID id, String status) {
        return new PaymentTransaction(
                id, "VQR-ORDER", "TOEIC-ORDER", UUID.randomUUID().toString(), "Student",
                "student@example.test", UUID.randomUUID().toString(), "Pro", 75_000,
                "BANK_TRANSFER", status, Instant.now(), null, Instant.now());
    }
}

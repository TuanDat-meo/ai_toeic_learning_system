package com.toeic.ai.toeic_api.billing;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.toeic.ai.toeic_api.notification.NotificationService;
import com.toeic.ai.toeic_api.settings.SystemSettingsService;

@Service
public class PaymentTransactionService {
    private static final Logger log = LoggerFactory.getLogger(PaymentTransactionService.class);
    private static final Duration PAYMENT_LIFETIME = Duration.ofMinutes(30);
    private static final Set<String> PAYMENT_METHODS = Set.of("MOMO", "VNPAY", "BANK_TRANSFER", "CREDIT_CARD", "CASH");
    private static final Set<String> STATUSES = Set.of(
            "SUCCESS", "PENDING", "FAILED", "REFUNDED", "EXPIRED", "REVIEW_REQUIRED");
    private static final String SELECT_COLUMNS = """
            SELECT t.id, t.transaction_code, t.order_code, t.user_id, t.user_name, t.user_email,
                   t.plan_id, t.plan_name, t.amount, t.payment_method, t.status, t.paid_at, t.note, t.created_at,
                   (SELECT q.qr_reference
                    FROM payment_qr_sessions q
                    WHERE q.transaction_id = t.id
                    ORDER BY q.created_at DESC
                    LIMIT 1) AS payment_content
            FROM payment_transactions t
            """;

    private final JdbcTemplate jdbc;
    private final SubscriptionService subscriptions;
    private final VietQrPaymentService vietQr;
    private final NotificationService notifications;
    private final PayOsPaymentService payOs;
    private final SystemSettingsService systemSettings;

    public PaymentTransactionService(
            JdbcTemplate jdbc,
            SubscriptionService subscriptions,
            VietQrPaymentService vietQr) {
        this(jdbc, subscriptions, vietQr, null, null, null);
    }

    public PaymentTransactionService(
            JdbcTemplate jdbc,
            SubscriptionService subscriptions,
            VietQrPaymentService vietQr,
            NotificationService notifications) {
        this(jdbc, subscriptions, vietQr, notifications, null, null);
    }

    public PaymentTransactionService(
            JdbcTemplate jdbc,
            SubscriptionService subscriptions,
            VietQrPaymentService vietQr,
            NotificationService notifications,
            PayOsPaymentService payOs) {
        this(jdbc, subscriptions, vietQr, notifications, payOs, null);
    }

    @Autowired
    public PaymentTransactionService(
            JdbcTemplate jdbc,
            SubscriptionService subscriptions,
            VietQrPaymentService vietQr,
            NotificationService notifications,
            PayOsPaymentService payOs,
            SystemSettingsService systemSettings) {
        this.jdbc = jdbc;
        this.subscriptions = subscriptions;
        this.vietQr = vietQr;
        this.notifications = notifications;
        this.payOs = payOs;
        this.systemSettings = systemSettings;
    }

    public List<PaymentTransaction> listTransactions() {
        expireUnpaidStudentOrders();
        return jdbc.query(SELECT_COLUMNS + " ORDER BY t.created_at DESC, t.id DESC", this::mapTransaction);
    }

    public List<StudentPaymentTransaction> listTransactionsForUser(UUID userId) {
        expireUnpaidStudentOrders();
        return jdbc.query("""
                SELECT t.id, t.plan_id, t.transaction_code, t.order_code, t.plan_name, t.amount, t.payment_method,
                       t.status, t.paid_at, t.created_at,
                       (SELECT q.qr_reference
                        FROM payment_qr_sessions q
                        WHERE q.transaction_id = t.id
                        ORDER BY q.created_at DESC
                        LIMIT 1) AS payment_content
                FROM payment_transactions t
                WHERE t.user_id = ?
                ORDER BY t.created_at DESC, t.id DESC
                """, (rs, row) -> mapStudentTransaction(rs), userId);
    }

    public StudentPaymentTransaction findStudentTransaction(UUID transactionId, UUID userId) {
        expireUnpaidStudentOrders();
        List<StudentPaymentTransaction> rows = jdbc.query("""
                SELECT t.id, t.plan_id, t.transaction_code, t.order_code, t.plan_name, t.amount, t.payment_method,
                       t.status, t.paid_at, t.created_at,
                       (SELECT q.qr_reference
                        FROM payment_qr_sessions q
                        WHERE q.transaction_id = t.id
                        ORDER BY q.created_at DESC
                        LIMIT 1) AS payment_content
                FROM payment_transactions t
                WHERE t.id = ? AND t.user_id = ?
                """, (rs, row) -> mapStudentTransaction(rs), transactionId, userId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy giao dịch.");
        }
        return rows.getFirst();
    }

    private StudentPaymentTransaction mapStudentTransaction(ResultSet rs) throws SQLException {
        Timestamp paidAt = rs.getTimestamp("paid_at");
        return new StudentPaymentTransaction(
                rs.getObject("id", UUID.class),
                rs.getObject("plan_id", UUID.class),
                rs.getString("transaction_code"),
                rs.getString("order_code"),
                rs.getString("plan_name"),
                rs.getLong("amount"),
                rs.getString("payment_method"),
                rs.getString("status"),
                paidAt == null ? null : paidAt.toInstant(),
                rs.getTimestamp("created_at").toInstant(),
                rs.getString("payment_content"));
    }

    @Transactional
    public PaymentTransaction create(PaymentTransactionRequest request) {
        validate(request);
        try {
            int inserted = jdbc.update("""
                    INSERT INTO payment_transactions (
                        transaction_code, order_code, user_id, plan_id, user_name, user_email,
                        plan_name, amount, payment_method, status, paid_at, note
                    )
                    SELECT ?, ?, u.id, p.id, u.full_name, u.email, p.name, ?, ?, ?, ?, ?
                    FROM users u CROSS JOIN subscription_plans p
                    WHERE u.id = ? AND p.id = ?
                    """,
                    request.transactionCode().trim(), request.orderCode().trim(), request.amount(),
                    request.paymentMethod(), request.status(), timestamp(request.paidAt()), blankToNull(request.note()),
                    request.userId(), request.planId());
            if (inserted == 0) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy học viên hoặc gói học.");
            }
            PaymentTransaction transaction = findByCode(request.transactionCode().trim());
            if ("SUCCESS".equals(transaction.status())) {
                subscriptions.activatePaidSubscription(transaction.id());
            }
            return transaction;
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Mã giao dịch hoặc mã đơn hàng đã tồn tại.");
        }
    }

    @Transactional
    public PaymentTransaction createStudentOrder(UUID userId, UUID planId) {
        return createStudentOrder(userId, planId, "SEPAY", "Thanh toán VietQR qua SePay");
    }

    @Transactional
    private PaymentTransaction createStudentOrder(
            UUID userId, UUID planId, String provider, String paymentNote) {
        List<UUID> students = jdbc.query(
                "SELECT id FROM users WHERE id=? AND role='STUDENT' FOR UPDATE",
                (rs, row) -> rs.getObject("id", UUID.class), userId);
        if (students.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy học viên.");
        }
        boolean hasLifetimeSubscription = Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1
                    FROM user_subscriptions s
                    JOIN subscription_plans p ON p.id = s.plan_id
                    WHERE s.user_id = ? AND s.status IN ('ACTIVE', 'SCHEDULED')
                      AND p.plan_category <> 'FREE' AND p.billing_cycle = 'LIFETIME'
                )
                """, Boolean.class, userId));
        if (hasLifetimeSubscription) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Bạn đang có gói trọn đời nên không thể đăng ký thêm gói trả phí.");
        }

        long price = jdbc.query("""
                SELECT promotional_price
                FROM subscription_plans
                WHERE id = ? AND status = 'ACTIVE'
                  AND plan_category <> 'FREE'
                  AND (plan_category <> 'PROMOTION'
                       OR (offer_starts_at <= now() AND offer_ends_at > now()))
                """, (rs, row) -> rs.getLong("promotional_price"), planId)
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Gói học không tồn tại hoặc đã ngừng phát hành."));
        if (price <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Gói miễn phí không cần thanh toán. Vui lòng chọn gói Free đang hoạt động.");
        }

        String transactionCode = ("PAYOS".equals(provider) ? "PAYOS-" : "CASH".equals(provider) ? "CASH-" : "VQR-")
                + UUID.randomUUID().toString().replace("-", "").toUpperCase();
        String orderCode = "TOEIC-" + UUID.randomUUID().toString().replace("-", "").toUpperCase();
        int inserted = jdbc.update("""
                INSERT INTO payment_transactions (
                    transaction_code, order_code, user_id, plan_id, user_name, user_email,
                    plan_name, amount, payment_method, status, note, payment_provider
                )
                SELECT ?, ?, u.id, p.id, u.full_name, u.email, p.name, p.promotional_price,
                       'BANK_TRANSFER', 'PENDING', ?, ?
                FROM users u CROSS JOIN subscription_plans p
                WHERE u.id = ? AND u.role = 'STUDENT'
                  AND p.id = ? AND p.status = 'ACTIVE' AND p.plan_category <> 'FREE'
                  AND p.promotional_price > 0
                  AND (p.plan_category <> 'PROMOTION'
                       OR (p.offer_starts_at <= now() AND p.offer_ends_at > now()))
                """, transactionCode, orderCode, paymentNote, provider, userId, planId);
        if (inserted == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Gói học vừa thay đổi hoặc tài khoản không thể tạo đơn thanh toán. Vui lòng tải lại trang.");
        }
        return findByCode(transactionCode);
    }

    @Transactional
    public StudentCheckoutResponse createStudentCheckoutOrder(UUID userId, UUID planId) {
        return createStudentCheckoutOrder(userId, planId, null);
    }

    @Transactional
    public StudentCheckoutResponse createStudentCheckoutOrder(UUID userId, UUID planId, String paymentMethod) {
        if ("CASH".equalsIgnoreCase(paymentMethod)) {
            if (systemSettings == null || !systemSettings.getSettings().cashPaymentEnabled()) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "Thanh toán tiền mặt hiện không khả dụng.");
            }
            PaymentTransaction transaction = createStudentOrder(
                    userId, planId, "CASH", "Thanh toán tiền mặt; đang chờ Admin xác nhận.");
            return cashCheckoutResponse(transaction);
        }
        if (paymentMethod != null && !paymentMethod.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Phương thức thanh toán không hợp lệ.");
        }
        if (payOs != null && payOs.isEnabled()) {
            payOs.requireConfigured();
            return payOs.createOrResumeCheckout(createStudentOrder(userId, planId, "PAYOS", "Thanh toán PayOS"));
        }
        vietQr.requireConfigured();
        return vietQr.createQr(createStudentOrder(userId, planId));
    }

    public boolean isPayOsEnabled() {
        return payOs != null && payOs.isEnabled();
    }

    @Transactional
    public StudentCheckoutResponse refreshStudentCheckoutQr(UUID transactionId, UUID userId) {
        PaymentTransaction transaction = findPendingStudentOrder(transactionId, userId);
        if ("CASH".equals(transaction.paymentMethod())) {
            return cashCheckoutResponse(transaction);
        }
        if (payOs != null && payOs.isEnabled()) {
            payOs.requireConfigured();
            return payOs.createOrResumeCheckout(transaction);
        }
        vietQr.requireConfigured();
        return vietQr.createQr(transaction);
    }

    private StudentCheckoutResponse cashCheckoutResponse(PaymentTransaction transaction) {
        return new StudentCheckoutResponse(
                transaction.id().toString(), transaction.orderCode(), transaction.planName(),
                transaction.amount(), transaction.status(), "", "", "", "", "", null, null, "CASH");
    }

    public PaymentTransaction findPendingStudentOrder(UUID transactionId, UUID userId) {
        List<PaymentTransaction> matches = jdbc.query(
                SELECT_COLUMNS + " WHERE t.id = ? AND t.user_id = ? AND t.status = 'PENDING'",
                this::mapTransaction, transactionId, userId);
        if (matches.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Đơn thanh toán không tồn tại, không thuộc tài khoản của bạn hoặc đã được xử lý.");
        }
        return matches.getFirst();
    }

    @Transactional
    public PaymentTransaction confirm(UUID id) {
        return confirm(id, Instant.now());
    }

    @Transactional
    public PaymentTransaction confirm(UUID id, Instant paidAt) {
        int updated = jdbc.update("""
                UPDATE payment_transactions
                SET status = 'SUCCESS',
                    paid_at = COALESCE(paid_at, ?),
                    note = CASE
                        WHEN status IN ('EXPIRED', 'REVIEW_REQUIRED')
                            THEN CONCAT_WS(E'\\n', NULLIF(note, ''), 'Admin đã đối soát và xác nhận thanh toán thành công.')
                        ELSE note
                    END,
                    updated_at = now()
                WHERE id = ? AND status IN ('PENDING', 'REVIEW_REQUIRED', 'EXPIRED')
                """, timestamp(paidAt), id);
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Giao dịch không tồn tại hoặc không thể xác nhận ở trạng thái hiện tại.");
        }
        subscriptions.activatePaidSubscription(id);
        PaymentTransaction updatedTransaction = findById(id);
        if (notifications != null && updatedTransaction != null) {
            notifications.markPaymentReviewNotificationsRead(updatedTransaction.orderCode());
        }
        return updatedTransaction;
    }

    @Transactional
    public void requestManualReview(UUID transactionId, UUID userId) {
        jdbc.update("""
                UPDATE payment_transactions
                SET status = 'REVIEW_REQUIRED',
                    note = CASE
                        WHEN COALESCE(note, '') LIKE '%Học viên đã báo đã chuyển khoản%' THEN note
                        ELSE CONCAT_WS(E'\\n', NULLIF(note, ''), 'Học viên đã báo đã chuyển khoản; đang chờ tín hiệu SePay hoặc Admin đối soát sao kê.')
                    END,
                    updated_at = now()
                WHERE id = ? AND user_id = ?
                  AND payment_method = 'BANK_TRANSFER'
                  AND status IN ('PENDING', 'EXPIRED')
                """, transactionId, userId);

        if (notifications != null) {
            List<PaymentTransaction> matches = jdbc.query(
                    SELECT_COLUMNS + " WHERE t.id = ? AND t.user_id = ?",
                    this::mapTransaction,
                    transactionId,
                    userId);
            if (!matches.isEmpty()) {
                PaymentTransaction tx = matches.getFirst();
                if ("REVIEW_REQUIRED".equals(tx.status())) {
                    notifications.notifyAdminsPaymentReviewRequired(
                            tx.orderCode(), tx.userName(), tx.userEmail(), tx.planName(), tx.amount());
                }
            }
        }
    }

    @Transactional
    public PaymentTransaction fail(UUID id, String reason) {
        String noteText = (reason == null || reason.isBlank())
                ? "Admin đánh dấu giao dịch thanh toán thất bại."
                : reason.trim();
        int updated = jdbc.update("""
                UPDATE payment_transactions
                SET status = 'FAILED',
                    note = CONCAT_WS(E'\\n', NULLIF(note, ''), ?),
                    updated_at = now()
                WHERE id = ? AND status IN ('PENDING', 'REVIEW_REQUIRED', 'EXPIRED')
                """, noteText, id);
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Giao dịch không tồn tại hoặc không thể chuyển sang thất bại ở trạng thái hiện tại.");
        }
        PaymentTransaction updatedTransaction = findById(id);
        if (notifications != null && updatedTransaction != null) {
            notifications.markPaymentReviewNotificationsRead(updatedTransaction.orderCode());
        }
        return updatedTransaction;
    }

    @Transactional
    public boolean confirmSePayPayment(String description, long transferAmount, Instant transferAt) {
        List<SePayPaymentMatch> matches = jdbc.query("""
                WITH input AS (
                    SELECT ?::text AS raw_desc
                )
                SELECT t.id, t.amount, t.status, t.created_at
                FROM input i
                JOIN payment_transactions t
                  ON t.payment_method = 'BANK_TRANSFER' AND t.payment_provider = 'SEPAY'
                WHERE (
                    EXISTS (
                        SELECT 1
                        FROM payment_qr_sessions q
                        WHERE q.transaction_id = t.id
                          AND (
                              UPPER(i.raw_desc) ~ ('(^|[^A-Z0-9])' || UPPER(q.qr_reference) || '([^A-Z0-9]|$)')
                              OR regexp_replace(UPPER(i.raw_desc), '[^A-Z0-9]', '', 'g') LIKE '%' || UPPER(q.qr_reference) || '%'
                          )
                    )
                    OR (
                        t.order_code IS NOT NULL
                        AND LENGTH(regexp_replace(UPPER(t.order_code), '[^A-Z0-9]', '', 'g')) >= 10
                        AND regexp_replace(UPPER(i.raw_desc), '[^A-Z0-9]', '', 'g')
                            LIKE '%' || regexp_replace(UPPER(t.order_code), '[^A-Z0-9]', '', 'g') || '%'
                    )
                )
                FOR UPDATE OF t
                """, (rs, row) -> new SePayPaymentMatch(
                rs.getObject("id", UUID.class), rs.getLong("amount"), rs.getString("status"),
                rs.getTimestamp("created_at").toInstant()), description);
        if (matches.size() != 1) return false;

        SePayPaymentMatch match = matches.getFirst();
        if ("SUCCESS".equals(match.status())) return true;
        if (match.amount() != transferAmount) {
            if (!Set.of("PENDING", "EXPIRED", "REVIEW_REQUIRED").contains(match.status())) return false;
            if ("REVIEW_REQUIRED".equals(match.status())) return true;
            int updated = jdbc.update("""
                    UPDATE payment_transactions
                    SET status = 'REVIEW_REQUIRED',
                        paid_at = COALESCE(?, paid_at),
                        note = CONCAT_WS(E'\\n', NULLIF(note, ''), 'Đã nhận giao dịch khớp mã nhưng số tiền không khớp hóa đơn; cần admin kiểm tra.'),
                        updated_at = now()
                    WHERE id = ? AND status IN ('PENDING', 'EXPIRED')
                    """, timestamp(transferAt), match.id());
            return updated > 0;
        }
        if ("REVIEW_REQUIRED".equals(match.status())
                && !isVerifiedOnTime(match, transferAt, Instant.now())) return true;
        if (!Set.of("PENDING", "EXPIRED", "REVIEW_REQUIRED").contains(match.status())) return false;

        Instant receivedAt = Instant.now();
        if (isVerifiedOnTime(match, transferAt, receivedAt)) {
            int updated = jdbc.update("""
                UPDATE payment_transactions
                SET status = 'SUCCESS', paid_at = ?, updated_at = now()
                WHERE id = ? AND status IN ('PENDING', 'EXPIRED', 'REVIEW_REQUIRED') AND amount = ?
                """, timestamp(transferAt == null ? receivedAt : transferAt), match.id(), transferAmount);
            if (updated == 0) return false;
            subscriptions.activatePaidSubscription(match.id());
            if (notifications != null) {
                List<String> codes = jdbc.query(
                        "SELECT order_code FROM payment_transactions WHERE id = ?",
                        (rs, row) -> rs.getString("order_code"),
                        match.id());
                if (!codes.isEmpty()) {
                    notifications.markPaymentReviewNotificationsRead(codes.getFirst());
                }
            }
            return true;
        }

        if ("REVIEW_REQUIRED".equals(match.status())) return true;
        int updated = jdbc.update("""
                UPDATE payment_transactions
                SET status = 'REVIEW_REQUIRED',
                    paid_at = COALESCE(?, paid_at),
                    note = CONCAT_WS(E'\\n', NULLIF(note, ''), ?),
                    updated_at = now()
                WHERE id = ? AND status IN ('PENDING', 'EXPIRED') AND amount = ?
                """,
                timestamp(transferAt),
                transferAt == null
                        ? "Đã nhận giao dịch khớp mã sau hạn nhưng không xác minh được thời điểm chuyển tiền; cần admin kiểm tra."
                        : "Giao dịch khớp mã được chuyển sau hạn thanh toán; cần admin kiểm tra.",
                match.id(), transferAmount);
        if (updated == 0) return false;
        return true;
    }

    @Transactional
    public boolean confirmPayOsPayment(long payOsOrderCode, long transferAmount, Instant transferAt) {
        List<SePayPaymentMatch> matches = jdbc.query("""
                SELECT id, amount, status, created_at
                FROM payment_transactions
                WHERE payos_order_code = ? AND payment_provider = 'PAYOS'
                FOR UPDATE
                """, (rs, row) -> new SePayPaymentMatch(
                rs.getObject("id", UUID.class), rs.getLong("amount"), rs.getString("status"),
                rs.getTimestamp("created_at").toInstant()), payOsOrderCode);
        if (matches.size() != 1) return false;

        SePayPaymentMatch match = matches.getFirst();
        if ("SUCCESS".equals(match.status())) return true;
        if (!Set.of("PENDING", "EXPIRED", "REVIEW_REQUIRED").contains(match.status())) return false;
        if (match.amount() != transferAmount) {
            if ("REVIEW_REQUIRED".equals(match.status())) return true;
            return jdbc.update("""
                    UPDATE payment_transactions
                    SET status = 'REVIEW_REQUIRED',
                        paid_at = COALESCE(?, paid_at),
                        note = CONCAT_WS(E'\\n', NULLIF(note, ''), 'PayOS báo số tiền không khớp hóa đơn; cần admin kiểm tra.'),
                        updated_at = now()
                    WHERE id = ? AND status IN ('PENDING', 'EXPIRED')
                    """, timestamp(transferAt), match.id()) > 0;
        }

        Instant receivedAt = Instant.now();
        if (!isVerifiedOnTime(match, transferAt, receivedAt)) {
            if ("REVIEW_REQUIRED".equals(match.status())) return true;
            return jdbc.update("""
                    UPDATE payment_transactions
                    SET status = 'REVIEW_REQUIRED',
                        paid_at = COALESCE(?, paid_at),
                        note = CONCAT_WS(E'\\n', NULLIF(note, ''), ?),
                        updated_at = now()
                    WHERE id = ? AND status IN ('PENDING', 'EXPIRED')
                    """,
                    timestamp(transferAt),
                    transferAt == null
                            ? "PayOS xác nhận giao dịch nhưng thiếu thời điểm thanh toán; cần admin kiểm tra."
                            : "PayOS xác nhận giao dịch sau thời hạn thanh toán; cần admin kiểm tra.",
                    match.id()) > 0;
        }
        int updated = jdbc.update("""
                UPDATE payment_transactions
                SET status = 'SUCCESS', paid_at = ?, updated_at = now()
                WHERE id = ? AND status IN ('PENDING', 'EXPIRED', 'REVIEW_REQUIRED') AND amount = ?
                """, timestamp(transferAt == null ? receivedAt : transferAt), match.id(), transferAmount);
        if (updated == 0) return false;
        subscriptions.activatePaidSubscription(match.id());
        if (notifications != null) {
            List<String> codes = jdbc.query(
                    "SELECT order_code FROM payment_transactions WHERE id = ?",
                    (rs, row) -> rs.getString("order_code"), match.id());
            if (!codes.isEmpty()) notifications.markPaymentReviewNotificationsRead(codes.getFirst());
        }
        return true;
    }

    @Scheduled(fixedDelayString = "${app.payment.expiration-scan-interval-ms:15000}")
    public void expireUnpaidStudentOrders() {
        int expired = jdbc.update("""
                UPDATE payment_transactions t
                SET status = 'EXPIRED',
                    note = CONCAT_WS(E'\\n', NULLIF(note, ''), 'Hóa đơn hết hạn sau 30 phút, chưa ghi nhận thanh toán.'),
                    updated_at = now()
                WHERE t.status = 'PENDING'
                  AND t.payment_method = 'BANK_TRANSFER'
                  AND t.created_at <= now() - INTERVAL '30 minutes'
                  AND (
                      t.payment_provider = 'PAYOS'
                      OR EXISTS (
                          SELECT 1
                          FROM payment_qr_sessions q
                          WHERE q.transaction_id = t.id
                      )
                  )
                """);
        if (expired > 0) {
            log.info("Expired {} unpaid VietQR order(s)", expired);
        }
    }

    @Transactional
    public PaymentTransaction refund(UUID id) {
        int updated = jdbc.update("""
                UPDATE payment_transactions
                SET status = 'REFUNDED',
                    note = CONCAT_WS(E'\\n', NULLIF(note, ''), 'Đã ghi nhận hoàn tiền bởi Admin'),
                    updated_at = now()
                WHERE id = ? AND status = 'SUCCESS'
                """, id);
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Giao dịch không tồn tại hoặc chưa ở trạng thái thành công.");
        }
        subscriptions.revokePaidSubscription(id);
        return findById(id);
    }

    private PaymentTransaction findById(UUID id) {
        return jdbc.queryForObject(SELECT_COLUMNS + " WHERE t.id = ?", this::mapTransaction, id);
    }

    private PaymentTransaction findByCode(String transactionCode) {
        return jdbc.queryForObject(SELECT_COLUMNS + " WHERE t.transaction_code = ?", this::mapTransaction, transactionCode);
    }

    private PaymentTransaction mapTransaction(ResultSet rs, int rowNum) throws SQLException {
        Timestamp paidAt = rs.getTimestamp("paid_at");
        return new PaymentTransaction(
                rs.getObject("id", UUID.class),
                rs.getString("transaction_code"),
                rs.getString("order_code"),
                rs.getObject("user_id", UUID.class).toString(),
                rs.getString("user_name"),
                rs.getString("user_email"),
                rs.getObject("plan_id", UUID.class).toString(),
                rs.getString("plan_name"),
                rs.getLong("amount"),
                rs.getString("payment_method"),
                rs.getString("status"),
                paidAt == null ? null : paidAt.toInstant(),
                rs.getString("note"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getString("payment_content"));
    }

    private static Timestamp timestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static void validate(PaymentTransactionRequest request) {
        if (!PAYMENT_METHODS.contains(request.paymentMethod())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Phương thức thanh toán không hợp lệ.");
        }
        if (!STATUSES.contains(request.status())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Trạng thái giao dịch không hợp lệ.");
        }
        if ("REFUNDED".equals(request.status())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Giao dịch chỉ có thể chuyển sang hoàn tiền sau khi được ghi nhận thành công.");
        }
        if ("SUCCESS".equals(request.status()) && request.paidAt() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Giao dịch thành công phải có thời điểm thanh toán thực tế.");
        }
    }

    private static boolean isVerifiedOnTime(SePayPaymentMatch match, Instant transferAt, Instant receivedAt) {
        Instant expiresAt = match.createdAt().plus(PAYMENT_LIFETIME);
        if (transferAt == null) return receivedAt.isBefore(expiresAt);
        // Allow up to 5s clock/second-truncation tolerance when SePay timestamps omit milliseconds
        return !transferAt.isBefore(match.createdAt().minusSeconds(5)) && !transferAt.isAfter(expiresAt);
    }

    record SePayPaymentMatch(UUID id, long amount, String status, Instant createdAt) { }
}

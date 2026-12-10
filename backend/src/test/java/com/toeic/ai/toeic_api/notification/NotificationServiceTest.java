package com.toeic.ai.toeic_api.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;

class NotificationServiceTest {
    private JdbcTemplate jdbc;
    private NotificationService service;
    private final UUID userId = UUID.randomUUID();
    private final UUID notificationId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        service = new NotificationService(jdbc);
    }

    @Test
    void clampsListLimitAndSynchronizesResolvedSupportTickets() {
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Notification>>any(), eq(userId), eq(1)))
                .thenReturn(List.of());
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Notification>>any(), eq(userId), eq(100)))
                .thenReturn(List.of());

        assertThat(service.listForUser(userId, 0)).isEmpty();
        assertThat(service.listForUser(userId, 500)).isEmpty();

        verify(jdbc, times(2)).update(contains("SUPPORT_REPORT_NEW"), eq(userId));
        verify(jdbc).query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Notification>>any(), eq(userId), eq(1));
        verify(jdbc).query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Notification>>any(), eq(userId), eq(100));
    }

    @Test
    void unreadCountDefaultsToZeroAndReturnsDatabaseCount() {
        when(jdbc.queryForObject(contains("COUNT(*)"), eq(Integer.class), eq(userId)))
                .thenReturn(null, 3);

        assertThat(service.getUnreadCount(userId)).isZero();
        assertThat(service.getUnreadCount(userId)).isEqualTo(3);
        verify(jdbc, times(2)).update(contains("SUPPORT_REPORT_NEW"), eq(userId));
    }

    @Test
    void marksAndDeletesOnlyOwnedNotificationsAndReportsMissingRows() {
        when(jdbc.update(startsWith("UPDATE notifications SET is_read = true WHERE id"), eq(notificationId), eq(userId)))
                .thenReturn(1, 0);
        when(jdbc.update(startsWith("DELETE FROM notifications WHERE id"), eq(notificationId), eq(userId)))
                .thenReturn(1, 0);

        service.markAsRead(notificationId, userId);
        assertThatThrownBy(() -> service.markAsRead(notificationId, userId))
                .isInstanceOf(ResponseStatusException.class);
        service.delete(notificationId, userId);
        assertThatThrownBy(() -> service.delete(notificationId, userId))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void ignoresBlankSupportReferencesAndTrimsValidReference() {
        service.markSupportReportNotificationsRead(null);
        service.markSupportReportNotificationsRead("  ");
        service.deleteSupportReportNotifications("");
        service.deleteSupportReportNotifications("  ");
        verify(jdbc, never()).update(contains("reference_id"), anyString());

        service.markSupportReportNotificationsRead(" T-123 ");
        service.deleteSupportReportNotifications(" T-123 ");
        verify(jdbc).update(contains("SET is_read = true WHERE reference_id"), eq("T-123"));
        verify(jdbc).update(startsWith("DELETE FROM notifications WHERE reference_id"), eq("T-123"));
    }

    @Test
    void notifiesAdminsForPaymentReviewSkipsDuplicatesAndMarksRead() {
        service.notifyAdminsPaymentReviewRequired(" ", "A", "a@b.com", "Pro", 10000L);
        verify(jdbc, never()).queryForObject(contains("PAYMENT_REVIEW_REQUIRED"), eq(Boolean.class), anyString());

        when(jdbc.queryForObject(contains("PAYMENT_REVIEW_REQUIRED"), eq(Boolean.class), eq("ORD-1")))
                .thenReturn(true, false);
        service.notifyAdminsPaymentReviewRequired(" ORD-1 ", "A", "a@b.com", "Pro", 10000L);
        verify(jdbc, never()).query(contains("FROM users WHERE role = 'ADMIN'"), org.mockito.ArgumentMatchers.<RowMapper<UUID>>any());

        UUID adminId = UUID.randomUUID();
        when(jdbc.query(contains("FROM users WHERE role = 'ADMIN'"), org.mockito.ArgumentMatchers.<RowMapper<UUID>>any()))
                .thenReturn(List.of(adminId));
        when(jdbc.query(contains("WHERE id = ? AND user_id = ?"),
                org.mockito.ArgumentMatchers.<RowMapper<Notification>>any(), any(UUID.class), eq(adminId)))
                .thenReturn(List.of(mock(Notification.class)));

        service.notifyAdminsPaymentReviewRequired(" ORD-1 ", null, " ", null, 50000L);
        verify(jdbc).update(contains("INSERT INTO notifications"), any(UUID.class),
                eq(adminId), eq("PAYMENT_REVIEW_REQUIRED"), contains("#ORD-1"),
                contains("Học viên vừa báo đã chuyển 50.000 đ cho gói học"),
                eq("/admin/billing/transactions"), eq("ORD-1"));

        service.markPaymentReviewNotificationsRead(null);
        service.markPaymentReviewNotificationsRead(" ORD-1 ");
        verify(jdbc).update(contains("type = 'PAYMENT_REVIEW_REQUIRED'"), eq("ORD-1"));

        service.markAllAsRead(userId);
        verify(jdbc).update(contains("WHERE user_id = ? AND is_read = false"), eq(userId));
    }
}

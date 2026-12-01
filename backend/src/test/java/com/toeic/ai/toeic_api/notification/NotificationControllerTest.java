package com.toeic.ai.toeic_api.notification;

import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;

import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;

class NotificationControllerTest {
    private NotificationService notifications;
    private UserAccountService users;
    private NotificationController controller;
    private final UUID ownerId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        notifications = mock(NotificationService.class);
        users = mock(UserAccountService.class);
        controller = new NotificationController(notifications, users);
        Authentication auth = mock(Authentication.class);
        when(auth.getName()).thenReturn("owner@test.local");
        when(users.findManagedUser("owner@test.local"))
                .thenReturn(new ManagedUser(ownerId, "owner@test.local", "Owner", "STUDENT", "ACTIVE", Instant.now()));
        this.auth = auth;
    }

    private Authentication auth;

    @Test
    void scopesReadOperationsToCurrentUserAndUsesDefaultLimit() {
        controller.list(30, auth);
        controller.unreadCount(auth);
        verify(notifications).listForUser(ownerId, 30);
        verify(notifications).getUnreadCount(ownerId);
    }

    @Test
    void scopesMutationsToCurrentUser() {
        UUID notificationId = UUID.randomUUID();
        controller.markAsRead(notificationId, auth);
        controller.markAllAsRead(auth);
        controller.delete(notificationId, auth);
        verify(notifications).markAsRead(notificationId, ownerId);
        verify(notifications).markAllAsRead(ownerId);
        verify(notifications).delete(notificationId, ownerId);
    }
}

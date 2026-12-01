package com.toeic.ai.toeic_api.announcement;

import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;

import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;

class AnnouncementControllerTest {
    private AnnouncementService announcements;
    private UserAccountService users;
    private AnnouncementController controller;
    private final UUID userId = UUID.randomUUID();
    private Authentication auth;

    @BeforeEach
    void setUp() {
        announcements = mock(AnnouncementService.class);
        users = mock(UserAccountService.class);
        controller = new AnnouncementController(announcements, users);
        auth = mock(Authentication.class);
        when(auth.getName()).thenReturn("user@test.local");
        when(users.findManagedUser("user@test.local"))
                .thenReturn(new ManagedUser(userId, "user@test.local", "User", "STUDENT", "ACTIVE", Instant.now()));
    }

    @Test
    void delegatesAdminAnnouncementLifecycle() {
        AnnouncementRequest request = new AnnouncementRequest("Title", null, "Content", "SYSTEM", "ALL", "ACTIVE", false, null);
        UUID id = UUID.randomUUID();
        controller.adminList();
        controller.create(request, auth);
        controller.update(id, request);
        controller.delete(id);
        verify(announcements).listForAdmin();
        verify(announcements).create(request, userId);
        verify(announcements).update(id, request);
        verify(announcements).delete(id);
    }

    @Test
    void scopesStudentListingAndReadStateToCurrentUser() {
        UUID id = UUID.randomUUID();
        controller.studentList(auth);
        controller.markRead(id, auth);
        controller.markAllRead(auth);
        verify(announcements).listForStudent(userId);
        verify(announcements).markRead(id, userId);
        verify(announcements).markAllRead(userId);
    }
}

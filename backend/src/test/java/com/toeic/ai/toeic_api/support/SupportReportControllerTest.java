package com.toeic.ai.toeic_api.support;

import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;

import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;

class SupportReportControllerTest {
    private SupportReportService reports;
    private UserAccountService users;
    private SupportReportController controller;
    private final UUID userId = UUID.randomUUID();
    private Authentication auth;

    @BeforeEach
    void setUp() {
        reports = mock(SupportReportService.class);
        users = mock(UserAccountService.class);
        controller = new SupportReportController(reports, users);
        auth = mock(Authentication.class);
        when(auth.getName()).thenReturn("user@test.local");
        when(users.findManagedUser("user@test.local"))
                .thenReturn(new ManagedUser(userId, "user@test.local", "User", "STUDENT", "ACTIVE", Instant.now()));
    }

    @Test
    void delegatesCreateAndUserScopedListing() {
        CreateSupportReportRequest request = new CreateSupportReportRequest(
                "OTHER", "Title", "A sufficiently detailed description", "OTHER", null, null, null);
        controller.create(request, auth);
        controller.mine(auth);
        verify(reports).create(userId, request);
        verify(reports).listForUser(userId);
    }

    @Test
    void delegatesAdministrativeQueriesAndQuestionCorrectionLookup() {
        UUID id = UUID.randomUUID();
        UpdateSupportReportRequest update = new UpdateSupportReportRequest("RESOLVED", "Fixed", null);
        controller.list();
        controller.update(id, update, auth);
        controller.delete(id);
        controller.correction("READING-42");
        verify(reports).listForAdmin();
        verify(reports).update(id, userId, update);
        verify(reports).delete(id);
        verify(reports).findQuestionCorrection("READING-42");
    }
}

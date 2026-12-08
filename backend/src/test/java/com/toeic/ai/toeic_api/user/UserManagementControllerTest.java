package com.toeic.ai.toeic_api.user;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import com.toeic.ai.toeic_api.audit.AuditLogService;

class UserManagementControllerTest {
    private final UserAccountService users = mock(UserAccountService.class);
    private final AuditLogService audit = mock(AuditLogService.class);
    private final UserManagementController controller = new UserManagementController(users, audit);
    private final UUID adminId = UUID.randomUUID();
    private final UUID targetId = UUID.randomUUID();
    private final Authentication admin = UsernamePasswordAuthenticationToken.authenticated(
            "admin@example.test", "", List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
    private final HttpServletRequest request = mock(HttpServletRequest.class);
    private final ManagedUser actor = new ManagedUser(adminId, "admin@example.test", "Admin", "ADMIN", "ACTIVE", Instant.now());
    private final ManagedUser target = new ManagedUser(targetId, "learner@example.test", "Learner", "STUDENT", "ACTIVE", Instant.now());

    @Test
    void listsCreatesUpdatesAndDisablesUsersWithAuditRecords() {
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        when(users.createManagedUser("Learner", "learner@example.test", "password123", "STUDENT")).thenReturn(target);
        when(users.updateManagedUser(targetId, "Updated", "learner@example.test", null, "STUDENT", "ACTIVE", "admin@example.test"))
                .thenReturn(target);
        when(users.findManagedUser(targetId)).thenReturn(target);
        when(users.findManagedUser("admin@example.test")).thenReturn(actor);

        controller.list();
        controller.create(new UserManagementController.CreateUserRequest(
                "Learner", "learner@example.test", "password123", "STUDENT"), admin, request);
        controller.update(targetId, new UserManagementController.UpdateUserRequest(
                "Updated", "learner@example.test", null, "STUDENT", "ACTIVE"), admin, request);
        controller.disable(targetId, admin, request);

        verify(users).listManagedUsers();
        verify(users).createManagedUser("Learner", "learner@example.test", "password123", "STUDENT");
        verify(users).updateManagedUser(targetId, "Updated", "learner@example.test", null, "STUDENT", "ACTIVE", "admin@example.test");
        verify(users).disableManagedUser(targetId, "admin@example.test");
        verify(audit).record(eq(adminId), eq("CREATE"), eq("USER"), eq(targetId), any(String.class), eq("127.0.0.1"));
        verify(audit).record(eq(adminId), eq("UPDATE"), eq("USER"), eq(targetId), any(String.class), eq("127.0.0.1"));
        verify(audit).record(eq(adminId), eq("DISABLE"), eq("USER"), eq(targetId), any(String.class), eq("127.0.0.1"));
    }
}

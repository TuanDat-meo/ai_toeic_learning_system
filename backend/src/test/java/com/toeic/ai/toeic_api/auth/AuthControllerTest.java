package com.toeic.ai.toeic_api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.server.ResponseStatusException;

import com.toeic.ai.toeic_api.audit.AuditLogService;
import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;

class AuthControllerTest {
    private final AuthenticationManager authenticationManager = mock(AuthenticationManager.class);
    private final SecurityContextRepository contextRepository = mock(SecurityContextRepository.class);
    private final UserAccountService users = mock(UserAccountService.class);
    private final PasswordResetService passwords = mock(PasswordResetService.class);
    private final AuditLogService audit = mock(AuditLogService.class);
    private final AuthController controller = new AuthController(authenticationManager, contextRepository, users, passwords, audit);
    private final UUID userId = UUID.randomUUID();
    private final ManagedUser managed = new ManagedUser(userId, "user@example.test", "Test User", "STUDENT", "ACTIVE", Instant.now());
    private final Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
            "user@example.test", "", List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void servesCsrfRegistrationPasswordResetAndCurrentActivityEndpoints() {
        CsrfToken token = mock(CsrfToken.class);
        when(token.getToken()).thenReturn("csrf-value");
        when(token.getHeaderName()).thenReturn("X-CSRF-TOKEN");
        when(users.findManagedUser("user@example.test")).thenReturn(managed);

        assertThat(controller.csrf(token)).isEqualTo(new AuthController.CsrfResponse("csrf-value", "X-CSRF-TOKEN"));
        controller.register(new AuthController.RegisterRequest("New Student", "new@example.test", "password123"));
        controller.forgotPassword(new AuthController.ForgotPasswordRequest("user@example.test"));
        controller.resetPassword(new AuthController.ResetPasswordRequest("123456", "new-password"));
        assertThat(controller.currentUser(authentication).email()).isEqualTo(managed.email());
        controller.activity(authentication, 7);

        verify(users).registerStudent("New Student", "new@example.test", "password123");
        verify(passwords).requestReset("user@example.test");
        verify(passwords).resetPassword("123456", "new-password");
        verify(audit).listForUser(userId, 7);
    }

    @Test
    void logsInAndPersistsSessionVersionAndSecurityContext() {
        when(authenticationManager.authenticate(any(Authentication.class))).thenReturn(authentication);
        when(users.getSessionVersion("user@example.test")).thenReturn(4L);
        when(users.findManagedUser("user@example.test")).thenReturn(managed);
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        HttpSession session = mock(HttpSession.class);
        when(request.getSession(false)).thenReturn(session);
        when(request.getSession(true)).thenReturn(session);

        var result = controller.login(new AuthController.LoginRequest(" user@example.test ", "password"), request, response);

        assertThat(result.id()).isEqualTo(userId.toString());
        verify(request).changeSessionId();
        verify(session).setAttribute(UserAccountService.SESSION_VERSION_ATTRIBUTE, 4L);
        verify(contextRepository).saveContext(any(), eq(request), eq(response));
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isSameAs(authentication);
    }

    @Test
    void mapsFailedLoginToUnauthorized() {
        when(authenticationManager.authenticate(any(Authentication.class)))
                .thenThrow(new org.springframework.security.authentication.BadCredentialsException("bad credentials"));

        assertThatThrownBy(() -> controller.login(new AuthController.LoginRequest("user@example.test", "bad"),
                mock(HttpServletRequest.class), mock(HttpServletResponse.class)))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("401");
        verify(users, never()).findManagedUser(any(String.class));
    }

    @Test
    void updatesProfileAndRebuildsAuthenticationAndAllowsPasswordAndSessionRevocation() {
        when(users.findManagedUser("user@example.test")).thenReturn(managed);
        ManagedUser updated = new ManagedUser(userId, "updated@example.test", "Updated User", "STUDENT", "ACTIVE", Instant.now());
        when(users.updateCurrentUserProfile("user@example.test", "Updated User", "updated@example.test")).thenReturn(updated);
        UserDetails details = User.withUsername("updated@example.test").password("encoded").authorities("ROLE_STUDENT").build();
        when(users.loadUserByUsername("updated@example.test")).thenReturn(details);
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        HttpServletResponse response = mock(HttpServletResponse.class);

        assertThat(controller.updateCurrentUser(new AuthController.UpdateProfileRequest("Updated User", "updated@example.test"),
                authentication, request, response).email()).isEqualTo("updated@example.test");
        controller.changePassword(new AuthController.ChangePasswordRequest("current", "new-password"), authentication, request, response);
        controller.logoutAll(authentication, request, response);

        verify(contextRepository).saveContext(any(), eq(request), eq(response));
        verify(users).changePassword("user@example.test", "current", "new-password");
        verify(users).revokeAllSessions("user@example.test");
        verify(audit).record(eq(userId), eq("UPDATE"), eq("PROFILE"), eq(userId), any(String.class), eq("127.0.0.1"));
        verify(audit).record(eq(userId), eq("UPDATE"), eq("PASSWORD"), eq(userId), any(String.class), eq("127.0.0.1"));
        verify(audit).record(eq(userId), eq("REVOKE_SESSIONS"), eq("SESSION"), eq(null), any(String.class), eq("127.0.0.1"));
    }

    @Test
    void logoutAuditsKnownUserAndIgnoresLookupFailuresAndAnonymousContexts() {
        when(users.findManagedUser("user@example.test")).thenReturn(managed);
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        HttpServletResponse response = mock(HttpServletResponse.class);

        controller.logout(request, response, authentication);
        verify(audit).record(eq(userId), eq("LOGOUT"), eq("SESSION"), eq(null), any(String.class), eq("127.0.0.1"));

        when(users.findManagedUser("user@example.test")).thenThrow(new IllegalStateException("lookup failure"));
        controller.logout(request, response, authentication);
        controller.logout(request, response, null);
    }
}

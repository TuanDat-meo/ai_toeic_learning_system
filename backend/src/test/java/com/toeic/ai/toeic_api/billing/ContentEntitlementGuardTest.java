package com.toeic.ai.toeic_api.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.server.ResponseStatusException;

class ContentEntitlementGuardTest {

    @Test
    void skipsCheckWhenEnforcementDisabled() {
        EntitlementService entitlements = mock(EntitlementService.class);
        UserAccountService users = mock(UserAccountService.class);
        ContentEntitlementGuard guard = new ContentEntitlementGuard(entitlements, users, false);
        var auth = new UsernamePasswordAuthenticationToken(
                "student@test.local", "pw", List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));

        guard.check(auth, "READING_PRACTICE");

        verify(users, never()).findManagedUser("student@test.local");
    }

    @Test
    void enforcesWhenEnabledAndBlocksUnentitledStudentWith403() {
        EntitlementService entitlements = mock(EntitlementService.class);
        UserAccountService users = mock(UserAccountService.class);
        UUID userId = UUID.randomUUID();
        ManagedUser managed = mock(ManagedUser.class);
        when(managed.id()).thenReturn(userId);
        when(users.findManagedUser("student@test.local")).thenReturn(managed);
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "Chưa có gói"))
                .when(entitlements).assertEntitled(userId, "READING_PRACTICE");

        ContentEntitlementGuard guard = new ContentEntitlementGuard(entitlements, users, true);
        var auth = new UsernamePasswordAuthenticationToken(
                "student@test.local", "pw", List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));

        assertThatThrownBy(() -> guard.check(auth, "READING_PRACTICE"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void allowsEntitledStudentAndAdminWhenEnabled() {
        EntitlementService entitlements = mock(EntitlementService.class);
        UserAccountService users = mock(UserAccountService.class);
        UUID userId = UUID.randomUUID();
        ManagedUser managed = mock(ManagedUser.class);
        when(managed.id()).thenReturn(userId);
        when(users.findManagedUser("pro@test.local")).thenReturn(managed);
        doNothing().when(entitlements).assertEntitled(userId, "MOCK_TEST_PRACTICE");

        ContentEntitlementGuard guard = new ContentEntitlementGuard(entitlements, users, true);
        var proAuth = new UsernamePasswordAuthenticationToken(
                "pro@test.local", "pw", List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));
        var adminAuth = new UsernamePasswordAuthenticationToken(
                "admin@test.local", "pw", List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));

        guard.check(proAuth, "MOCK_TEST_PRACTICE");
        guard.check(adminAuth, "MOCK_TEST_PRACTICE");

        verify(entitlements).assertEntitled(userId, "MOCK_TEST_PRACTICE");
        verify(users, never()).findManagedUser("admin@test.local");
    }

    @Test
    void enforcesAllStudentActionFeatureKeysConsistently() {
        EntitlementService entitlements = mock(EntitlementService.class);
        UserAccountService users = mock(UserAccountService.class);
        UUID freeId = UUID.randomUUID();
        UUID proId = UUID.randomUUID();
        ManagedUser freeUser = mock(ManagedUser.class);
        ManagedUser proUser = mock(ManagedUser.class);
        when(freeUser.id()).thenReturn(freeId);
        when(proUser.id()).thenReturn(proId);
        when(users.findManagedUser("free@test.local")).thenReturn(freeUser);
        when(users.findManagedUser("pro@test.local")).thenReturn(proUser);

        List<String> keys = List.of(
                "READING_PRACTICE", "LISTENING_PART_PRACTICE", "LISTENING_DICTATION",
                "GRAMMAR", "VOCABULARY", "MOCK_TEST_PRACTICE", "MOCK_TEST_EXAM");
        for (String key : keys) {
            doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "Chưa có gói"))
                    .when(entitlements).assertEntitled(freeId, key);
            doNothing().when(entitlements).assertEntitled(proId, key);
        }

        ContentEntitlementGuard enforced = new ContentEntitlementGuard(entitlements, users, true);
        ContentEntitlementGuard disabled = new ContentEntitlementGuard(entitlements, users, false);
        var freeAuth = new UsernamePasswordAuthenticationToken(
                "free@test.local", "pw", List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));
        var proAuth = new UsernamePasswordAuthenticationToken(
                "pro@test.local", "pw", List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));

        for (String key : keys) {
            assertThatThrownBy(() -> enforced.check(freeAuth, key))
                    .isInstanceOf(ResponseStatusException.class)
                    .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
            enforced.check(proAuth, key);
            disabled.check(freeAuth, key);
        }
    }
}

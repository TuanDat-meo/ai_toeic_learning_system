package com.toeic.ai.toeic_api.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.ResultSet;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import com.toeic.ai.toeic_api.billing.SubscriptionService;

class UserAccountServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final SubscriptionService subscriptions = mock(SubscriptionService.class);
    private final UserAccountService service = new UserAccountService(jdbc, encoder, subscriptions);
    private final UUID userId = UUID.randomUUID();
    private final ManagedUser user = new ManagedUser(userId, "student@example.test", "Student", "STUDENT", "ACTIVE", Instant.now());

    @Test
    void loadsCaseInsensitiveAccountsAndRejectsUnknownUsers() {
        UserDetails active = User.withUsername("student@example.test").password("hash").roles("STUDENT").build();
        UserDetails disabled = User.withUsername("student@example.test").password("hash").roles("STUDENT").disabled(true).build();
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<UserDetails>>any(), eq("STUDENT@example.test")))
                .thenReturn(List.of(active));
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<UserDetails>>any(), eq("locked@example.test")))
                .thenReturn(List.of(disabled));
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<UserDetails>>any(), eq("missing@example.test")))
                .thenReturn(List.of());

        assertThat(service.loadUserByUsername("STUDENT@example.test").isEnabled()).isTrue();
        assertThat(service.loadUserByUsername("locked@example.test").isEnabled()).isFalse();
        assertThatThrownBy(() -> service.loadUserByUsername("missing@example.test"))
                .isInstanceOf(UsernameNotFoundException.class);
    }

    @Test
    void mapsMissingManagedUsersToNotFound() {
        when(jdbc.queryForObject(anyString(), org.mockito.ArgumentMatchers.<RowMapper<ManagedUser>>any(), eq("missing@example.test")))
                .thenThrow(new EmptyResultDataAccessException(1));
        when(jdbc.queryForObject(anyString(), org.mockito.ArgumentMatchers.<RowMapper<ManagedUser>>any(), eq(userId)))
                .thenThrow(new EmptyResultDataAccessException(1));

        assertThatThrownBy(() -> service.findManagedUser("missing@example.test"))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        assertThatThrownBy(() -> service.findManagedUser(userId))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
    }

    @Test
    void protectsCurrentAccountAndUpdatesOtherUsersWithOptionalPassword() {
        when(jdbc.queryForObject(contains("SELECT id, email, full_name"),
                org.mockito.ArgumentMatchers.<RowMapper<ManagedUser>>any(), eq(userId))).thenReturn(user);
        assertThatThrownBy(() -> service.updateManagedUser(userId, "Student", "changed@example.test", null,
                "STUDENT", "ACTIVE", "student@example.test")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.updateManagedUser(userId, "Student", "student@example.test", null,
                "ADMIN", "ACTIVE", "STUDENT@example.test")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.disableManagedUser(userId, "STUDENT@example.test"))
                .isInstanceOf(IllegalArgumentException.class);

        UUID otherId = UUID.randomUUID();
        ManagedUser other = new ManagedUser(otherId, "other@example.test", "Other", "STUDENT", "ACTIVE", Instant.now());
        ManagedUser updated = new ManagedUser(otherId, "updated@example.test", "Updated", "TEACHER", "DISABLED", Instant.now());
        when(jdbc.queryForObject(contains("SELECT id, email, full_name"),
                org.mockito.ArgumentMatchers.<RowMapper<ManagedUser>>any(), eq(otherId))).thenReturn(other, updated);
        when(jdbc.queryForObject(contains("SELECT count(*)"), eq(Integer.class), eq("updated@example.test"), eq(otherId)))
                .thenReturn(0);

        assertThat(service.updateManagedUser(otherId, "Updated", "UPDATED@example.test", "  ",
                "TEACHER", "DISABLED", "admin@example.test")).isEqualTo(updated);
        verify(jdbc).update(contains("session_version = session_version + 1"),
                eq("updated@example.test"), eq("Updated"), eq("TEACHER"), eq("DISABLED"), eq(otherId));
        verify(encoder, never()).encode(anyString());
    }

    @Test
    void validatesPasswordChangesAndRotatesSessionVersionOnSuccess() throws Exception {
        when(jdbc.queryForObject(contains("SELECT id, password_hash"),
                org.mockito.ArgumentMatchers.<RowMapper<Object>>any(), eq("student@example.test")))
                .thenAnswer(invocation -> {
                    RowMapper<?> mapper = invocation.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(userId);
                    when(rs.getString("password_hash")).thenReturn("old-hash");
                    return mapper.mapRow(rs, 0);
                });
        when(encoder.matches(anyString(), eq("old-hash"))).thenReturn(false, true, true, true, false);
        when(encoder.encode("new-password")).thenReturn("new-hash");

        assertThatThrownBy(() -> service.changePassword("student@example.test", "wrong", "new-password"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.changePassword("student@example.test", "old-password", "old-password"))
                .isInstanceOf(IllegalArgumentException.class);
        service.changePassword("student@example.test", "old-password", "new-password");

        verify(jdbc).update(contains("password_hash = ?, session_version = session_version + 1"), eq("new-hash"), eq(userId));
    }

    @Test
    void incrementsSessionVersionAndDefaultsNullDatabaseVersionToZero() {
        when(jdbc.queryForObject(contains("SELECT session_version"), eq(Long.class), eq("student@example.test")))
                .thenReturn(null, 8L);

        assertThat(service.getSessionVersion("student@example.test")).isZero();
        assertThat(service.getSessionVersion("student@example.test")).isEqualTo(8L);
        service.revokeAllSessions("student@example.test");

        verify(jdbc).update(contains("session_version = session_version + 1"), eq("student@example.test"));
    }

    @Test
    void listsUsersUpdatesProfileCreatesGoogleAccountsAndDisablesOtherUsers() throws Exception {
        Instant createdAt = Instant.parse("2026-05-01T00:00:00Z");
        when(jdbc.query(contains("FROM users ORDER BY created_at DESC"), org.mockito.ArgumentMatchers.<RowMapper<ManagedUser>>any()))
                .thenAnswer(inv -> {
                    RowMapper<ManagedUser> rm = inv.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(userId);
                    when(rs.getString("email")).thenReturn("student@example.test");
                    when(rs.getString("full_name")).thenReturn("Student");
                    when(rs.getString("role")).thenReturn("STUDENT");
                    when(rs.getString("status")).thenReturn("ACTIVE");
                    when(rs.getTimestamp("created_at")).thenReturn(java.sql.Timestamp.from(createdAt));
                    return List.of(rm.mapRow(rs, 0));
                });
        assertThat(service.listManagedUsers()).hasSize(1);

        // updateCurrentUserProfile + ensureEmailAvailable conflict + findManagedUser(UUID) RowMapper
        when(jdbc.queryForObject(contains("WHERE lower(email) = lower(?)"),
                org.mockito.ArgumentMatchers.<RowMapper<ManagedUser>>any(), eq("student@example.test")))
                .thenReturn(user);
        when(jdbc.queryForObject(contains("AND id <> ?"), eq(Integer.class), eq("taken@example.test"), eq(userId)))
                .thenReturn(1);
        assertThatThrownBy(() -> service.updateCurrentUserProfile("student@example.test", "New Name", "taken@example.test"))
                .isInstanceOf(IllegalArgumentException.class);

        when(jdbc.queryForObject(contains("AND id <> ?"), eq(Integer.class), eq("new@example.test"), eq(userId)))
                .thenReturn(0);
        when(jdbc.queryForObject(contains("WHERE id = ?"), org.mockito.ArgumentMatchers.<RowMapper<ManagedUser>>any(), eq(userId)))
                .thenAnswer(inv -> {
                    RowMapper<ManagedUser> rm = inv.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(userId);
                    when(rs.getString("email")).thenReturn("new@example.test");
                    when(rs.getString("full_name")).thenReturn("New Name");
                    when(rs.getString("role")).thenReturn("STUDENT");
                    when(rs.getString("status")).thenReturn("ACTIVE");
                    when(rs.getTimestamp("created_at")).thenReturn(java.sql.Timestamp.from(createdAt));
                    return rm.mapRow(rs, 0);
                });
        ManagedUser updatedProfile = service.updateCurrentUserProfile("student@example.test", " New Name ", "NEW@example.test");
        assertThat(updatedProfile.email()).isEqualTo("new@example.test");

        // updateManagedUser with new password + disableManagedUser
        when(encoder.encode("StrongPass1!")).thenReturn("encoded-pass");
        service.updateManagedUser(userId, "New Name", "new@example.test", "StrongPass1!", "TEACHER", "ACTIVE", "admin@example.test");
        verify(jdbc).update(contains("password_hash = ?"), eq("new@example.test"), eq("New Name"), eq("encoded-pass"), eq("TEACHER"), eq("ACTIVE"), eq(userId));

        service.disableManagedUser(userId, "admin@example.test");
        verify(jdbc).update(contains("SET status = 'DISABLED'"), eq(userId));

        // createManagedUser (ADMIN -> no free subscription)
        when(jdbc.queryForObject(contains("SELECT count(*) FROM users WHERE lower(email) = lower(?)"), eq(Integer.class), eq("admin2@example.test")))
                .thenReturn(0);
        when(jdbc.queryForObject(contains("WHERE lower(email) = lower(?)"),
                org.mockito.ArgumentMatchers.<RowMapper<ManagedUser>>any(), eq("admin2@example.test")))
                .thenReturn(new ManagedUser(UUID.randomUUID(), "admin2@example.test", "Admin2", "ADMIN", "ACTIVE", createdAt));
        assertThat(service.createManagedUser("Admin2", "admin2@example.test", "StrongPass1!", "ADMIN").role()).isEqualTo("ADMIN");

        // findOrCreateGoogleAccount (creates new + locked account rejection)
        UserDetails enabled = User.withUsername("g@example.test").password("h").roles("STUDENT").build();
        UserDetails locked = User.withUsername("locked@example.test").password("h").roles("STUDENT").disabled(true).build();
        when(jdbc.queryForObject(contains("SELECT count(*) FROM users WHERE lower(email) = lower(?)"), eq(Integer.class), eq("g@example.test")))
                .thenReturn(0, 0);
        when(jdbc.queryForObject(contains("WHERE lower(email) = lower(?)"),
                org.mockito.ArgumentMatchers.<RowMapper<ManagedUser>>any(), eq("g@example.test")))
                .thenReturn(user);
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<UserDetails>>any(), eq("g@example.test")))
                .thenReturn(List.of(enabled));
        when(encoder.encode(anyString())).thenReturn("gen-hash");
        assertThat(service.findOrCreateGoogleAccount("Google User", "g@example.test").isEnabled()).isTrue();

        when(jdbc.queryForObject(contains("SELECT count(*) FROM users WHERE lower(email) = lower(?)"), eq(Integer.class), eq("locked@example.test")))
                .thenReturn(1);
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<UserDetails>>any(), eq("locked@example.test")))
                .thenReturn(List.of(locked));
        assertThatThrownBy(() -> service.findOrCreateGoogleAccount("Locked", "locked@example.test"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

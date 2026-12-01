package com.toeic.ai.toeic_api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

class PasswordResetServiceTest {
    private static final String EMAIL = "student@example.test";
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final JavaMailSender mail = mock(JavaMailSender.class);
    private final UUID userId = UUID.randomUUID();

    @Test
    void silentlyIgnoresUnknownAccountsAndRateLimitedRequests() {
        StubJdbcTemplate unknown = new StubJdbcTemplate(userId);
        PasswordResetService service = service(unknown);
        service.requestReset(" nobody@example.test ");
        assertThat(unknown.updates).isEmpty();
        verify(mail, never()).send(any(SimpleMailMessage.class));

        StubJdbcTemplate limited = new StubJdbcTemplate(userId);
        limited.activeAccount = true;
        limited.recentlyRequested = true;
        service(limited).requestReset(EMAIL);
        assertThat(limited.updates).isEmpty();
        verify(mail, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void storesOnlyHashedOtpWithExpiryAndSendsTheGeneratedCode() {
        StubJdbcTemplate jdbc = new StubJdbcTemplate(userId);
        jdbc.activeAccount = true;
        PasswordResetService service = service(jdbc);
        when(encoder.encode("new-password")).thenReturn("encoded-password");

        service.requestReset("  " + EMAIL + "  ");

        assertThat(jdbc.updates).hasSize(1);
        StubJdbcTemplate.UpdateCall insert = jdbc.updates.getFirst();
        assertThat(insert.sql()).contains("INSERT INTO password_reset_tokens");
        assertThat(insert.args()[1].toString()).matches("[a-f0-9]{64}");
        assertThat(insert.args()[2]).isInstanceOf(Timestamp.class);
        Instant expiry = ((Timestamp) insert.args()[2]).toInstant();
        assertThat(expiry).isAfter(Instant.now().plus(Duration.ofMinutes(29)));

        org.mockito.ArgumentCaptor<SimpleMailMessage> message = org.mockito.ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(message.capture());
        assertThat(message.getValue().getTo()).containsExactly(EMAIL);
        Matcher otp = Pattern.compile("(?<!\\d)\\d{6}(?!\\d)").matcher(message.getValue().getText());
        assertThat(otp.find()).isTrue();
        String token = otp.group();
        assertThat(insert.args()[1]).isEqualTo(sha256(token));
    }

    @Test
    void invalidatesTokenWhenEmailDeliveryFails() {
        StubJdbcTemplate jdbc = new StubJdbcTemplate(userId);
        jdbc.activeAccount = true;
        org.mockito.Mockito.doThrow(new MailSendException("smtp unavailable")).when(mail).send(any(SimpleMailMessage.class));

        service(jdbc).requestReset(EMAIL);

        assertThat(jdbc.updates).hasSize(2);
        assertThat(jdbc.updates.getLast().sql()).contains("SET used_at = now()");
    }

    @Test
    void rejectsUnknownResetTokenWithoutChangingCredentials() {
        StubJdbcTemplate jdbc = new StubJdbcTemplate(userId);

        assertThatThrownBy(() -> service(jdbc).resetPassword("123456", "new-password"))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("400");
        assertThat(jdbc.updates).isEmpty();
    }

    @Test
    void updatesPasswordAndConsumesValidToken() {
        StubJdbcTemplate jdbc = new StubJdbcTemplate(userId);
        jdbc.validResetToken = true;
        when(encoder.encode("new-password")).thenReturn("encoded-password");

        service(jdbc).resetPassword("123456", "new-password");

        assertThat(jdbc.updates).hasSize(2);
        assertThat(jdbc.updates.getFirst().sql()).contains("session_version = session_version + 1");
        assertThat(jdbc.updates.getFirst().args()).containsExactly("encoded-password", userId);
        assertThat(jdbc.updates.getLast().sql()).contains("password_reset_tokens SET used_at = now()");
        verify(encoder).encode("new-password");
    }

    private PasswordResetService service(JdbcTemplate jdbc) {
        return new PasswordResetService(jdbc, encoder, mail, Duration.ofMinutes(30), "no-reply@example.test");
    }

    private String sha256(String token) {
        try {
            byte[] bytes = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(bytes);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static final class StubJdbcTemplate extends JdbcTemplate {
        private final UUID userId;
        private final List<UpdateCall> updates = new ArrayList<>();
        private boolean activeAccount;
        private boolean recentlyRequested;
        private boolean validResetToken;

        private StubJdbcTemplate(UUID userId) {
            this.userId = userId;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) {
            boolean accountQuery = sql.contains("SELECT id, email, full_name");
            if (accountQuery && !activeAccount) return List.of();
            if (!accountQuery && !validResetToken) return List.of();
            try {
                ResultSet rs = mock(ResultSet.class);
                when(rs.getObject("id", UUID.class)).thenReturn(userId);
                when(rs.getObject("user_id", UUID.class)).thenReturn(userId);
                when(rs.getString("email")).thenReturn(EMAIL);
                when(rs.getString("full_name")).thenReturn("Student");
                return List.of(mapper.mapRow(rs, 0));
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T queryForObject(String sql, Class<T> requiredType, Object... args) {
            return (T) Boolean.valueOf(recentlyRequested);
        }

        @Override
        public int update(String sql, Object... args) {
            updates.add(new UpdateCall(sql, args));
            return 1;
        }

        private record UpdateCall(String sql, Object[] args) { }
    }
}

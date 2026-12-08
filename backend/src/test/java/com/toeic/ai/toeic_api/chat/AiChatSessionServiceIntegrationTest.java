package com.toeic.ai.toeic_api.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@Transactional
class AiChatSessionServiceIntegrationTest {
    @Autowired private AiChatSessionService sessions;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void createsSessionsAppendsTurnsAndListsMessages() {
        UUID user = createUser("STUDENT");
        var first = sessions.recordExchange(user, null, false, "  hello   TOEIC  ", "Hello reply");
        var appended = sessions.recordExchange(user, first.sessionId(), false, "follow-up", "Follow-up reply");

        assertThat(appended.sessionId()).isEqualTo(first.sessionId());
        assertThat(appended.sessionTitle()).isEqualTo("hello TOEIC");
        var messages = sessions.getSessionMessages(first.sessionId(), user, false);
        assertThat(messages).hasSize(4);
        assertThat(messages).extracting(message -> java.util.Objects.requireNonNull(message).role())
                .contains("user", "model");
        assertThat(messages).extracting(message -> java.util.Objects.requireNonNull(message).content())
                .contains("  hello   TOEIC  ", "Hello reply", "follow-up", "Follow-up reply");

        var summaries = sessions.listUserSessions(user, false);
        assertThat(summaries)
                .extracting(summary -> java.util.Objects.requireNonNull(summary).id()).contains(first.sessionId());
        assertThat(summaries.getFirst().messageCount()).isEqualTo(4);
        assertThat(summaries.getFirst().lastMessage()).isNotBlank();
    }

    @Test
    void appliesDefaultAndMaximumSessionTitlesAndReplacesUnknownRequestedSession() {
        UUID user = createUser("STUDENT");
        var blank = sessions.recordExchange(user, null, false, "  ", "reply");
        assertThat(blank.sessionTitle()).isNotBlank();

        var longTitle = sessions.recordExchange(user, null, false, "x".repeat(100), "reply");
        assertThat(longTitle.sessionTitle()).hasSize(80).endsWith("...");

        UUID unknown = UUID.randomUUID();
        var replacement = sessions.recordExchange(user, unknown, false, "new session", "reply");
        assertThat(replacement.sessionId()).isNotEqualTo(unknown);
        assertThat(replacement.sessionTitle()).isEqualTo("new session");
    }

    @Test
    void filtersAdminSessionsAndEnforcesOwnershipAndWorkspaceRoles() {
        UUID student = createUser("STUDENT");
        UUID admin = createUser("ADMIN");
        var studentSession = sessions.recordExchange(student, null, false, "student prompt", "answer");
        var adminSession = sessions.recordExchange(admin, null, true, "admin prompt", "admin answer");

        assertThat(sessions.listUserSessions(student, false))
                .extracting(summary -> java.util.Objects.requireNonNull(summary).id())
                .contains(studentSession.sessionId()).doesNotContain(adminSession.sessionId());
        assertThat(sessions.listUserSessions(admin, true))
                .extracting(summary -> java.util.Objects.requireNonNull(summary).id())
                .contains(adminSession.sessionId());
        assertThatThrownBy(() -> sessions.getSessionMessages(adminSession.sessionId(), admin, false))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThat(sessions.getSessionMessages(adminSession.sessionId(), admin, true)).hasSize(2);
        assertThatThrownBy(() -> sessions.getSessionMessages(studentSession.sessionId(), admin, true))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> sessions.getSessionMessages(UUID.randomUUID(), student, false))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void deletesOwnedSessionsAndRejectsMissingOrForeignSessionIds() {
        UUID owner = createUser("STUDENT");
        UUID other = createUser("STUDENT");
        var saved = sessions.recordExchange(owner, null, false, "prompt", "reply");

        assertThatThrownBy(() -> sessions.deleteSession(saved.sessionId(), other))
                .isInstanceOf(ResponseStatusException.class);
        sessions.deleteSession(saved.sessionId(), owner);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_chat_messages WHERE session_id = ?", Integer.class,
                saved.sessionId())).isZero();
        assertThatThrownBy(() -> sessions.deleteSession(saved.sessionId(), owner))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    private UUID createUser(String role) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO users (id, email, password_hash, full_name, role, status)
                VALUES (?, ?, 'test-hash', 'AI Chat Test', ?, 'ACTIVE')
                """, id, "ai-chat-" + id + "@example.test", role);
        return id;
    }
}

package com.toeic.ai.toeic_api.chat;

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

class ChatServiceTest {
    private JdbcTemplate jdbc;
    private ChatService service;
    private final UUID userId = UUID.randomUUID();
    private final UUID threadId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        service = new ChatService(jdbc);
    }

    @Test
    void onlineCountTreatsNullAsZero() {
        when(jdbc.queryForObject(contains("chat_presence"), eq(Integer.class))).thenReturn(null, 4);
        assertThat(service.onlineCount()).isZero();
        assertThat(service.onlineCount()).isEqualTo(4);
    }

    @Test
    void returnsExistingOpenSupportThreadOrCreatesOne() {
        UUID existing = UUID.randomUUID();
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<UUID>>any(), eq(userId)))
                .thenReturn(List.of(existing)).thenReturn(List.of());
        assertThat(service.getOrCreateThread(userId)).isEqualTo(existing);
        UUID created = service.getOrCreateThread(userId);
        assertThat(created).isNotNull();
        verify(jdbc).update(startsWith("INSERT INTO chat_support_threads"), eq(created), eq(userId));
    }

    @Test
    void rejectsBlankMessagesAndRepliesOutsideTheCurrentRoom() {
        assertThatThrownBy(() -> service.sendDiscussion(userId, "   "))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("400");
        UUID replyId = UUID.randomUUID();
        when(jdbc.queryForObject(contains("SELECT count(*) FROM chat_messages"), eq(Integer.class),
                eq(replyId), eq("DISCUSSION"), isNull())).thenReturn(0);
        assertThatThrownBy(() -> service.sendDiscussion(userId, "Reply", replyId))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("400");
    }

    @Test
    void checksThreadOwnershipForStudentAndAllowsStaffLookupByThreadId() {
        when(jdbc.queryForObject(contains("chat_support_threads"), eq(Integer.class), eq(threadId), eq(userId)))
                .thenReturn(0);
        assertThatThrownBy(() -> service.supportMessages(threadId, userId, false))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("404");

        when(jdbc.queryForObject(contains("chat_support_threads"), eq(Integer.class), eq(threadId)))
                .thenReturn(1);
        when(jdbc.query(anyString(),
                org.mockito.ArgumentMatchers.<RowMapper<ChatMessage>>any(), eq(threadId))).thenReturn(List.of());
        assertThat(service.supportMessages(threadId, userId, true)).isEmpty();
    }

    @Test
    void coversHeartbeatDiscussionMessagesSupportRepliesAndThreadsMapping() throws Exception {
        service.heartbeat(userId);
        verify(jdbc).update(contains("chat_presence"), eq(userId));

        UUID msgId = UUID.randomUUID();
        java.time.Instant now = java.time.Instant.parse("2026-05-01T10:00:00Z");
        when(jdbc.query(contains("room_type='DISCUSSION'"), any(RowMapper.class)))
                .thenAnswer(inv -> {
                    RowMapper<ChatMessage> rm = inv.getArgument(1);
                    java.sql.ResultSet rs = mock(java.sql.ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(msgId);
                    when(rs.getObject("thread_id", UUID.class)).thenReturn(null);
                    when(rs.getObject("sender_id", UUID.class)).thenReturn(userId);
                    when(rs.getString("sender_name")).thenReturn("Student");
                    when(rs.getString("sender_role")).thenReturn("STUDENT");
                    when(rs.getString("content")).thenReturn("Hi");
                    when(rs.getObject("reply_to_id", UUID.class)).thenReturn(null);
                    when(rs.getString("reply_sender_name")).thenReturn(null);
                    when(rs.getString("reply_content")).thenReturn(null);
                    when(rs.getTimestamp("created_at")).thenReturn(java.sql.Timestamp.from(now));
                    return new java.util.ArrayList<>(List.of(rm.mapRow(rs, 0)));
                });
        assertThat(service.discussionMessages()).hasSize(1);

        when(jdbc.queryForObject(contains("chat_support_threads"), eq(Integer.class), eq(threadId))).thenReturn(1);
        when(jdbc.queryForObject(contains("SELECT count(*) FROM chat_messages"), eq(Integer.class),
                eq(msgId), eq("SUPPORT"), eq(threadId))).thenReturn(1);
        ChatMessage saved = new ChatMessage(msgId, threadId, userId, "Admin", "ADMIN", "Hello", msgId, "Student", "Hi", now);
        when(jdbc.queryForObject(contains("WHERE m.id=?"), any(RowMapper.class), any(UUID.class))).thenReturn(saved);

        assertThat(service.sendSupport(threadId, userId, true, "Hello")).isEqualTo(saved);
        assertThat(service.sendSupport(threadId, userId, true, "Hello", msgId)).isEqualTo(saved);

        when(jdbc.query(contains("FROM chat_support_threads t"), any(RowMapper.class)))
                .thenAnswer(inv -> {
                    RowMapper<ChatThread> rm = inv.getArgument(1);
                    java.sql.ResultSet rs = mock(java.sql.ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(threadId);
                    when(rs.getObject("user_id", UUID.class)).thenReturn(userId);
                    when(rs.getString("full_name")).thenReturn("Student");
                    when(rs.getString("email")).thenReturn("s@test.com");
                    when(rs.getString("status")).thenReturn("OPEN");
                    when(rs.getString("last_message")).thenReturn("Hello");
                    when(rs.getTimestamp("updated_at")).thenReturn(null);
                    return List.of(rm.mapRow(rs, 0));
                });
        assertThat(service.threads()).hasSize(1);
    }
}

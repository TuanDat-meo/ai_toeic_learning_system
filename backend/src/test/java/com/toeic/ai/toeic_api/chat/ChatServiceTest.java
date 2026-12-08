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
}

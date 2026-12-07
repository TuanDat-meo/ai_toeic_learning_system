package com.toeic.ai.toeic_api.community;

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

class CommunityServiceTest {
    private JdbcTemplate jdbc;
    private CommunityService service;
    private final UUID postId = UUID.randomUUID();
    private final UUID ownerId = UUID.randomUUID();
    private final UUID otherId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        service = new CommunityService(jdbc);
    }

    @Test
    void onlyOwnerOrAdminCanDeletePostAndMissingPostIsNotFound() {
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<UUID>>any(), eq(postId)))
                .thenReturn(List.of(ownerId));
        service.delete(postId, ownerId, false);
        service.delete(postId, otherId, true);
        verify(jdbc, times(2)).update(startsWith("DELETE FROM community_posts"), eq(postId));

        assertThatThrownBy(() -> service.delete(postId, otherId, false))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("403");
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<UUID>>any(), eq(postId)))
                .thenReturn(List.of());
        assertThatThrownBy(() -> service.delete(postId, ownerId, true))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("404");
    }

    @Test
    void requiresExistingPostForCommentsAndCommentCreation() {
        when(jdbc.queryForObject(contains("count(*)"), eq(Integer.class), eq(postId)))
                .thenReturn(0, 1);
        assertThatThrownBy(() -> service.comments(postId))
                .isInstanceOf(ResponseStatusException.class);

        CommunityComment saved = new CommunityComment(UUID.randomUUID(), postId, ownerId, "Owner", "A comment", null);
        when(jdbc.query(anyString(),
                org.mockito.ArgumentMatchers.<RowMapper<CommunityComment>>any(), any(UUID.class)))
                .thenReturn(List.of(saved));
        org.assertj.core.api.Assertions.assertThat(service.addComment(postId, ownerId, "  A comment  "))
                .isEqualTo(saved);
        verify(jdbc).update(contains("INSERT INTO community_comments"), any(), eq(postId), eq(ownerId), eq("A comment"));
    }

    @Test
    void findReturnsNotFoundForUnknownPost() {
        when(jdbc.query(anyString(),
                org.mockito.ArgumentMatchers.<RowMapper<CommunityPost>>any(), eq(postId))).thenReturn(List.of());

        assertThatThrownBy(() -> service.find(postId))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("404");
    }

    @Test
    void createTrimsTextAndStoresNullForEmptyQuestionSnapshot() {
        CommunityPost saved = new CommunityPost(UUID.randomUUID(), ownerId, "Owner", "A title", "A longer body",
                "QUESTION", null, 0, null, null);
        when(jdbc.query(anyString(),
                org.mockito.ArgumentMatchers.<RowMapper<CommunityPost>>any(), any(UUID.class)))
                .thenReturn(List.of(saved));

        CommunityPost result = service.create(
                new CreateCommunityPostRequest("  A title  ", "  A longer body  ", "QUESTION", java.util.Map.of()),
                ownerId);

        org.assertj.core.api.Assertions.assertThat(result).isEqualTo(saved);
        verify(jdbc).update(contains("INSERT INTO community_posts"), any(), eq(ownerId), eq("A title"),
                eq("A longer body"), eq("QUESTION"), isNull());
    }
}

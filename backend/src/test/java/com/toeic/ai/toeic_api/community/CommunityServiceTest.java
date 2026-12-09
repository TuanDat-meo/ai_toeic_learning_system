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

    @Test
    void mapsPostsCommentsAndRejectsInvalidQuestionSnapshotJson() throws Exception {
        java.time.Instant now = java.time.Instant.parse("2026-05-01T10:00:00Z");
        when(jdbc.query(contains("ORDER BY p.created_at DESC"), any(RowMapper.class)))
                .thenAnswer(inv -> {
                    RowMapper<CommunityPost> rm = inv.getArgument(1);
                    java.sql.ResultSet rs = mock(java.sql.ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(postId);
                    when(rs.getObject("author_id", UUID.class)).thenReturn(ownerId);
                    when(rs.getString("author_name")).thenReturn("Owner");
                    when(rs.getString("title")).thenReturn("Title");
                    when(rs.getString("content")).thenReturn("Body");
                    when(rs.getString("post_type")).thenReturn("QUESTION");
                    when(rs.getString("question_snapshot")).thenReturn("{\"part\":\"5\"}");
                    when(rs.getLong("comment_count")).thenReturn(2L);
                    when(rs.getTimestamp("created_at")).thenReturn(java.sql.Timestamp.from(now));
                    when(rs.getTimestamp("updated_at")).thenReturn(java.sql.Timestamp.from(now));
                    return List.of(rm.mapRow(rs, 0));
                });
        var posts = service.list();
        org.assertj.core.api.Assertions.assertThat(posts).hasSize(1);
        org.assertj.core.api.Assertions.assertThat(posts.getFirst().questionSnapshot()).containsEntry("part", "5");

        when(jdbc.queryForObject(contains("count(*)"), eq(Integer.class), eq(postId))).thenReturn(1);
        when(jdbc.query(contains("FROM community_comments c"), any(RowMapper.class), eq(postId)))
                .thenAnswer(inv -> {
                    RowMapper<CommunityComment> rm = inv.getArgument(1);
                    java.sql.ResultSet rs = mock(java.sql.ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(UUID.randomUUID());
                    when(rs.getObject("post_id", UUID.class)).thenReturn(postId);
                    when(rs.getObject("author_id", UUID.class)).thenReturn(ownerId);
                    when(rs.getString("author_name")).thenReturn("Owner");
                    when(rs.getString("content")).thenReturn("Nice");
                    when(rs.getTimestamp("created_at")).thenReturn(java.sql.Timestamp.from(now));
                    return List.of(rm.mapRow(rs, 0));
                });
        org.assertj.core.api.Assertions.assertThat(service.comments(postId)).hasSize(1);

        // Invalid JSON snapshot throws IllegalStateException
        when(jdbc.query(contains("WHERE p.id=?"), any(RowMapper.class), eq(postId)))
                .thenAnswer(inv -> {
                    RowMapper<CommunityPost> rm = inv.getArgument(1);
                    java.sql.ResultSet rs = mock(java.sql.ResultSet.class);
                    when(rs.getString("question_snapshot")).thenReturn("not-json");
                    return List.of(rm.mapRow(rs, 0));
                });
        assertThatThrownBy(() -> service.find(postId)).isInstanceOf(IllegalStateException.class);
    }
}

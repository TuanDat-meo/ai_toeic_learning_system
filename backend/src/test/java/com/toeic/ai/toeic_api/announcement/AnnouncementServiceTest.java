package com.toeic.ai.toeic_api.announcement;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.UUID;
import java.sql.ResultSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;

class AnnouncementServiceTest {
    private JdbcTemplate jdbc;
    private AnnouncementService service;
    private final UUID announcementId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        service = new AnnouncementService(jdbc);
    }

    @Test
    void rejectsReadOfMissingOrInactiveAnnouncementAndMarksActiveAsReadIdempotently() {
        when(jdbc.query(anyString(),
                org.mockito.ArgumentMatchers.<ResultSetExtractor<Integer>>any(), eq(announcementId)))
                .thenReturn(0, 1);
        assertThatThrownBy(() -> service.markRead(announcementId, userId))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("404");
        service.markRead(announcementId, userId);
        verify(jdbc).update(contains("ON CONFLICT DO NOTHING"), eq(announcementId), eq(userId));
    }

    @Test
    void deleteMissingAnnouncementReturnsNotFound() {
        when(jdbc.update(startsWith("DELETE FROM announcements"), eq(announcementId))).thenReturn(0);
        assertThatThrownBy(() -> service.delete(announcementId))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("404");
    }

    @Test
    void mapsAdminAndStudentListsAndNormalizesNullableText() throws Exception {
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Announcement>>any()))
                .thenAnswer(invocation -> List.of(mapRow(invocation.getArgument(1))));
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Announcement>>any(),
                eq(userId), eq(userId), eq(userId)))
                .thenAnswer(invocation -> List.of(mapRow(invocation.getArgument(1))));

        Announcement adminItem = service.listForAdmin().getFirst();
        Announcement studentItem = service.listForStudent(userId).getFirst();

        assertEquals("", adminItem.summary());
        assertEquals("", adminItem.content());
        assertEquals(4L, adminItem.readCount());
        assertEquals("Admin", adminItem.createdBy());
        assertEquals(null, studentItem.actionUrl());
        verify(jdbc).query(contains("a.target='VIP_USERS'"),
                org.mockito.ArgumentMatchers.<RowMapper<Announcement>>any(), eq(userId), eq(userId), eq(userId));
    }

    @Test
    void rejectsMissingUpdateAndAllowsSuccessfulDeleteAndMarkAllRead() {
        when(jdbc.update(startsWith("UPDATE announcements"), any(), any(), any(), any(), any(), any(), any(), any(), eq(announcementId)))
                .thenReturn(0);
        when(jdbc.update("DELETE FROM announcements WHERE id=?", announcementId)).thenReturn(1);

        AnnouncementRequest request = new AnnouncementRequest(" title ", null, "content", "SYSTEM", "ALL", "ACTIVE", false, null);
        assertThatThrownBy(() -> service.update(announcementId, request))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        service.delete(announcementId);
        service.markAllRead(userId);

        verify(jdbc).update(contains("INSERT INTO announcement_reads"), eq(userId), eq(userId), eq(userId));

        // create & update happy paths
        Announcement expected = new Announcement(announcementId, "Notice", "Sum", "Body", "SYSTEM", "ALL", "ACTIVE",
                true, "/go", 0, false, null, null, "Admin");
        when(jdbc.query(contains("WHERE a.id=?"), org.mockito.ArgumentMatchers.<RowMapper<Announcement>>any(), any(UUID.class)))
                .thenReturn(List.of(expected));
        when(jdbc.update(startsWith("UPDATE announcements"), any(), any(), any(), any(), any(), any(), any(), any(), eq(announcementId)))
                .thenReturn(1);
        AnnouncementRequest fullReq = new AnnouncementRequest(" Notice ", " Sum ", " Body ", "SYSTEM", "ALL", "ACTIVE", true, " /go ");
        assertEquals(expected, service.create(fullReq, userId));
        assertEquals(expected, service.update(announcementId, fullReq));
    }

    private Announcement mapRow(RowMapper<Announcement> mapper) throws Exception {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getObject("id", UUID.class)).thenReturn(announcementId);
        when(rs.getString("title")).thenReturn("Notice");
        when(rs.getString("summary")).thenReturn(null);
        when(rs.getString("content")).thenReturn(null);
        when(rs.getString("type")).thenReturn("SYSTEM");
        when(rs.getString("target")).thenReturn("ALL");
        when(rs.getString("status")).thenReturn("ACTIVE");
        when(rs.getBoolean("is_pinned")).thenReturn(false);
        when(rs.getString("action_url")).thenReturn(null);
        when(rs.getLong("read_count")).thenReturn(4L);
        when(rs.getBoolean("is_read")).thenReturn(true);
        when(rs.getString("created_by")).thenReturn("Admin");
        return mapper.mapRow(rs, 0);
    }
}

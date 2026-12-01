package com.toeic.ai.toeic_api.chat;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AiChatSessionService {
    private final JdbcTemplate jdbc;

    public AiChatSessionService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record SessionSummary(
            UUID id,
            String title,
            String workspaceRole,
            int messageCount,
            String lastMessage,
            Instant updatedAt) { }

    public record SessionMessage(
            UUID id,
            String role,
            String content,
            Instant createdAt) { }

    public record SavedTurnResult(UUID sessionId, String sessionTitle) { }

    @Transactional
    public SavedTurnResult recordExchange(
            UUID userId,
            UUID requestedSessionId,
            boolean isAdmin,
            String userPrompt,
            String assistantReply) {
        String role = isAdmin ? "ADMIN" : "STUDENT";
        UUID sessionId = null;
        String title = buildSessionTitle(userPrompt);

        if (requestedSessionId != null) {
            List<String> existingTitles = jdbc.query(
                    "SELECT title FROM ai_chat_sessions WHERE id = ? AND user_id = ?",
                    (rs, rowNum) -> rs.getString("title"),
                    requestedSessionId,
                    userId);
            if (!existingTitles.isEmpty()) {
                sessionId = requestedSessionId;
                title = existingTitles.getFirst();
            }
        }

        if (sessionId == null) {
            sessionId = jdbc.queryForObject(
                    """
                    INSERT INTO ai_chat_sessions (user_id, workspace_role, title, created_at, updated_at)
                    VALUES (?, ?, ?, now(), now())
                    RETURNING id
                    """,
                    UUID.class,
                    userId,
                    role,
                    title);
        } else {
            jdbc.update("UPDATE ai_chat_sessions SET updated_at = now() WHERE id = ?", sessionId);
        }

        jdbc.update(
                "INSERT INTO ai_chat_messages (session_id, role, content, created_at) VALUES (?, 'user', ?, now())",
                sessionId,
                userPrompt);
        jdbc.update(
                "INSERT INTO ai_chat_messages (session_id, role, content, created_at) VALUES (?, 'model', ?, now())",
                sessionId,
                assistantReply);

        return new SavedTurnResult(sessionId, title);
    }

    public List<SessionSummary> listUserSessions(UUID userId, boolean isAdmin) {
        String sql = """
                SELECT
                    s.id,
                    s.title,
                    s.workspace_role,
                    s.updated_at,
                    (SELECT count(*) FROM ai_chat_messages m WHERE m.session_id = s.id) AS message_count,
                    (SELECT m.content FROM ai_chat_messages m
                     WHERE m.session_id = s.id
                     ORDER BY m.created_at DESC
                     LIMIT 1) AS last_message
                FROM ai_chat_sessions s
                WHERE s.user_id = ?
                  AND (? OR s.workspace_role <> 'ADMIN')
                ORDER BY s.updated_at DESC
                LIMIT 50
                """;
        return jdbc.query(
                sql,
                (rs, rowNum) -> {
                    Timestamp ts = rs.getTimestamp("updated_at");
                    return new SessionSummary(
                            UUID.fromString(rs.getString("id")),
                            rs.getString("title"),
                            rs.getString("workspace_role"),
                            rs.getInt("message_count"),
                            rs.getString("last_message"),
                            ts != null ? ts.toInstant() : Instant.now());
                },
                userId,
                isAdmin);
    }

    public List<SessionMessage> getSessionMessages(UUID sessionId, UUID userId, boolean isAdmin) {
        List<String> owners = jdbc.query(
                "SELECT workspace_role FROM ai_chat_sessions WHERE id = ? AND user_id = ?",
                (rs, rowNum) -> rs.getString("workspace_role"),
                sessionId,
                userId);
        if (owners.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy cuộc trò chuyện.");
        }
        if (!isAdmin && "ADMIN".equalsIgnoreCase(owners.getFirst())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Không có quyền truy cập phiên trò chuyện quản trị.");
        }

        return jdbc.query(
                "SELECT id, role, content, created_at FROM ai_chat_messages WHERE session_id = ? ORDER BY created_at ASC",
                (rs, rowNum) -> {
                    Timestamp ts = rs.getTimestamp("created_at");
                    return new SessionMessage(
                            UUID.fromString(rs.getString("id")),
                            rs.getString("role"),
                            rs.getString("content"),
                            ts != null ? ts.toInstant() : Instant.now());
                },
                sessionId);
    }

    @Transactional
    public void deleteSession(UUID sessionId, UUID userId) {
        int deleted = jdbc.update("DELETE FROM ai_chat_sessions WHERE id = ? AND user_id = ?", sessionId, userId);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy cuộc trò chuyện để xóa.");
        }
    }

    private String buildSessionTitle(String prompt) {
        if (prompt == null || prompt.isBlank()) return "Cuộc trò chuyện mới";
        String clean = prompt.replaceAll("\\s+", " ").trim();
        return clean.length() > 80 ? clean.substring(0, 77) + "..." : clean;
    }
}

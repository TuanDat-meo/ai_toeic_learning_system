package com.toeic.ai.toeic_api.chat;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.toeic.ai.toeic_api.billing.EntitlementService;
import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;

@RestController
public class ChatController {
    private final ChatService chat;
    private final UserAccountService users;
    private final GeminiChatService gemini;
    private final AiChatSessionService aiChatSessions;
    private final JdbcTemplate jdbc;
    private final String geminiModel;
    private final EntitlementService entitlements;

    public ChatController(
            ChatService chat,
            UserAccountService users,
            GeminiChatService gemini,
            AiChatSessionService aiChatSessions,
            JdbcTemplate jdbc,
            @Value("${gemini.model:gemini-2.5-flash}") String geminiModel) {
        this(chat, users, gemini, aiChatSessions, jdbc, geminiModel, null);
    }

    @Autowired
    public ChatController(
            ChatService chat,
            UserAccountService users,
            GeminiChatService gemini,
            AiChatSessionService aiChatSessions,
            JdbcTemplate jdbc,
            @Value("${gemini.model:gemini-2.5-flash}") String geminiModel,
            EntitlementService entitlements) {
        this.chat = chat;
        this.users = users;
        this.gemini = gemini;
        this.aiChatSessions = aiChatSessions;
        this.jdbc = jdbc;
        this.geminiModel = geminiModel;
        this.entitlements = entitlements;
    }

    @PostMapping("/api/chat/ai")
    public AiChatResponse askAi(@Valid @RequestBody AiChatRequest request, Authentication auth) {
        UUID userId = null;
        boolean isAdmin = false;
        boolean isStudent = false;
        if (auth != null && auth.isAuthenticated() && !"anonymousUser".equals(auth.getName())) {
            try {
                var user = users.findManagedUser(auth.getName());
                if (user != null) {
                    userId = user.id();
                    isAdmin = "ADMIN".equalsIgnoreCase(user.role());
                    isStudent = "STUDENT".equalsIgnoreCase(user.role());
                }
            } catch (Exception ignored) {
                // Anonymous or unresolvable user
            }
        }
        if (userId != null && isStudent && entitlements != null) {
            entitlements.assertCanUse(userId, "AI_ASSISTANT");
        }
        String lastPrompt = request.messages().stream()
                .filter(turn -> "user".equals(turn.role()))
                .reduce((first, second) -> second)
                .map(turn -> java.util.Objects.requireNonNull(turn).content())
                .orElse("(empty)");
        try {
            AiChatResponse response = gemini.reply(request.messages(), isAdmin);
            if (userId != null) {
                if (isStudent && entitlements != null) {
                    entitlements.consumeUse(userId, "AI_ASSISTANT", UUID.randomUUID());
                }
                logAiInteraction(userId, lastPrompt, response.reply(), "SUCCESS");
                var saved = aiChatSessions.recordExchange(
                        userId, request.sessionId(), isAdmin, lastPrompt, response.reply());
                return new AiChatResponse(response.reply(), saved.sessionId(), saved.sessionTitle());
            }
            return response;
        } catch (RuntimeException exception) {
            if (userId != null) {
                logAiInteraction(userId, lastPrompt, exception.getMessage(), "FAILED");
            }
            throw exception;
        }
    }

    @GetMapping("/api/chat/ai/sessions")
    public List<AiChatSessionService.SessionSummary> listAiSessions(Authentication auth) {
        var user = requireUser(auth);
        return aiChatSessions.listUserSessions(user.id(), "ADMIN".equalsIgnoreCase(user.role()));
    }

    @GetMapping("/api/chat/ai/sessions/{sessionId}/messages")
    public List<AiChatSessionService.SessionMessage> getAiSessionMessages(
            @PathVariable UUID sessionId, Authentication auth) {
        var user = requireUser(auth);
        return aiChatSessions.getSessionMessages(sessionId, user.id(), "ADMIN".equalsIgnoreCase(user.role()));
    }

    @DeleteMapping("/api/chat/ai/sessions/{sessionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAiSession(@PathVariable UUID sessionId, Authentication auth) {
        var user = requireUser(auth);
        aiChatSessions.deleteSession(sessionId, user.id());
    }

    private ManagedUser requireUser(Authentication auth) {
        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getName())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Vui lòng đăng nhập để xem lịch sử trò chuyện.");
        }
        var user = users.findManagedUser(auth.getName());
        if (user == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Không tìm thấy tài khoản.");
        }
        return user;
    }

    private void logAiInteraction(UUID userId, String prompt, String response, String status) {
        try {
            jdbc.update("""
                    INSERT INTO ai_interactions (user_id, type, prompt, response, model, status, completed_at)
                    VALUES (?, 'EXPLAIN_ANSWER', ?, ?, ?, ?, now())
                    """, userId, prompt, response, geminiModel, status);
        } catch (Exception ignored) {
            // Never block student AI chat if telemetry logging fails
        }
    }

    @GetMapping("/api/chat/discussion")
    public Map<String,Object> discussion() { return Map.of("onlineCount", chat.onlineCount(), "messages", chat.discussionMessages()); }

    @PostMapping("/api/chat/presence")
    public Map<String,Integer> heartbeat(Authentication auth) {
        chat.heartbeat(users.findManagedUser(auth.getName()).id());
        return Map.of("onlineCount", chat.onlineCount());
    }

    @PostMapping("/api/chat/discussion")
    @ResponseStatus(HttpStatus.CREATED)
    public ChatMessage sendDiscussion(@Valid @RequestBody SendChatMessageRequest request, Authentication auth) {
        return chat.sendDiscussion(users.findManagedUser(auth.getName()).id(), request.content(), request.replyToId());
    }

    @PostMapping("/api/chat/support/thread")
    public Map<String,UUID> supportThread(Authentication auth) {
        return Map.of("threadId", chat.getOrCreateThread(users.findManagedUser(auth.getName()).id()));
    }

    @GetMapping("/api/chat/support/{threadId}/messages")
    public List<ChatMessage> supportMessages(@PathVariable UUID threadId, Authentication auth) {
        var user = users.findManagedUser(auth.getName());
        return chat.supportMessages(threadId, user.id(), isSupportAgent(user.role()));
    }

    @PostMapping("/api/chat/support/{threadId}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    public ChatMessage sendSupport(@PathVariable UUID threadId, @Valid @RequestBody SendChatMessageRequest request, Authentication auth) {
        var user = users.findManagedUser(auth.getName());
        return chat.sendSupport(threadId, user.id(), isSupportAgent(user.role()), request.content(), request.replyToId());
    }

    @GetMapping("/api/admin/chat/support")
    public List<ChatThread> threads() { return chat.threads(); }

    private boolean isSupportAgent(String role) {
        return "ADMIN".equals(role) || "TEACHER".equals(role);
    }
}

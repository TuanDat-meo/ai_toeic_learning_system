package com.toeic.ai.toeic_api.chat;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;

import com.toeic.ai.toeic_api.billing.EntitlementService;
import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;

class ChatControllerTest {
    private ChatService chat;
    private UserAccountService users;
    private GeminiChatService gemini;
    private AiChatSessionService sessions;
    private JdbcTemplate jdbc;
    private ChatController controller;
    private final UUID userId = UUID.randomUUID();
    private Authentication auth;

    @BeforeEach
    void setUp() {
        chat = mock(ChatService.class);
        users = mock(UserAccountService.class);
        gemini = mock(GeminiChatService.class);
        sessions = mock(AiChatSessionService.class);
        jdbc = mock(JdbcTemplate.class);
        controller = new ChatController(chat, users, gemini, sessions, jdbc, "test-model");
        auth = mock(Authentication.class);
        when(auth.isAuthenticated()).thenReturn(true);
        when(auth.getName()).thenReturn("user@test.local");
        when(users.findManagedUser("user@test.local"))
                .thenReturn(new ManagedUser(userId, "user@test.local", "User", "STUDENT", "ACTIVE", Instant.now()));
    }

    @Test
    void guestCanAskAiWithoutTelemetryAndAuthenticatedUserIsLogged() {
        List<AiChatTurn> turns = List.of(new AiChatTurn("user", "First"), new AiChatTurn("user", "Latest"));
        when(gemini.reply(turns, false)).thenReturn(new AiChatResponse("Answer"));
        when(sessions.recordExchange(userId, null, false, "Latest", "Answer"))
                .thenReturn(new AiChatSessionService.SavedTurnResult(UUID.randomUUID(), "Latest"));

        assertThat(controller.askAi(new AiChatRequest(null, turns), null).reply()).isEqualTo("Answer");
        verifyNoInteractions(jdbc);
        assertThat(controller.askAi(new AiChatRequest(null, turns), auth).reply()).isEqualTo("Answer");
        verify(jdbc).update(anyString(), eq(userId), eq("Latest"), eq("Answer"), eq("test-model"), eq("SUCCESS"));
    }

    @Test
    void aiFailureIsLoggedButTelemetryFailureDoesNotMaskSuccessfulReply() {
        List<AiChatTurn> turns = List.of(new AiChatTurn("user", "Help"));
        when(gemini.reply(turns, false)).thenThrow(new IllegalStateException("provider unavailable"));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> controller.askAi(new AiChatRequest(null, turns), auth))
                .isInstanceOf(IllegalStateException.class);
        verify(jdbc).update(anyString(), eq(userId), eq("Help"), eq("provider unavailable"), eq("test-model"), eq("FAILED"));

        reset(jdbc, gemini);
        when(gemini.reply(turns, false)).thenReturn(new AiChatResponse("Still available"));
        when(sessions.recordExchange(userId, null, false, "Help", "Still available"))
                .thenReturn(new AiChatSessionService.SavedTurnResult(UUID.randomUUID(), "Help"));
        when(jdbc.update(anyString(), any(), any(), any(), any(), any())).thenThrow(new RuntimeException("telemetry down"));
        assertThat(controller.askAi(new AiChatRequest(null, turns), auth).reply()).isEqualTo("Still available");
    }

    @Test
    void delegatesDiscussionAndSupportOperationsWithRoleFlags() {
        UUID threadId = UUID.randomUUID();
        when(users.findManagedUser("user@test.local"))
                .thenReturn(new ManagedUser(userId, "user@test.local", "User", "TEACHER", "ACTIVE", Instant.now()));
        when(chat.getOrCreateThread(userId)).thenReturn(threadId);
        SendChatMessageRequest request = new SendChatMessageRequest("Hello", null);

        controller.discussion();
        controller.heartbeat(auth);
        controller.sendDiscussion(request, auth);
        assertThat(controller.supportThread(auth).get("threadId")).isEqualTo(threadId);
        controller.supportMessages(threadId, auth);
        controller.sendSupport(threadId, request, auth);
        controller.threads();

        verify(chat).heartbeat(userId);
        verify(chat).sendDiscussion(userId, "Hello", null);
        verify(chat).supportMessages(threadId, userId, true);
        verify(chat).sendSupport(threadId, userId, true, "Hello", null);
        verify(chat).threads();
    }

    @Test
    void studentIsNotTreatedAsSupportAgent() {
        UUID threadId = UUID.randomUUID();
        SendChatMessageRequest request = new SendChatMessageRequest("Need help", null);
        controller.supportMessages(threadId, auth);
        controller.sendSupport(threadId, request, auth);
        verify(chat).supportMessages(threadId, userId, false);
        verify(chat).sendSupport(threadId, userId, false, "Need help", null);
    }

    @Test
    void checksAndConsumesAiAssistantEntitlementForStudents() {
        EntitlementService entitlements = mock(EntitlementService.class);
        ChatController gated = new ChatController(chat, users, gemini, sessions, jdbc, "test-model", entitlements);
        List<AiChatTurn> turns = List.of(new AiChatTurn("user", "Giải thích TOEIC Part 5"));
        when(gemini.reply(turns, false)).thenReturn(new AiChatResponse("Explanation"));
        when(sessions.recordExchange(userId, null, false, "Giải thích TOEIC Part 5", "Explanation"))
                .thenReturn(new AiChatSessionService.SavedTurnResult(UUID.randomUUID(), "Giải thích TOEIC Part 5"));

        AiChatResponse res = gated.askAi(new AiChatRequest(null, turns), auth);

        assertThat(res.reply()).isEqualTo("Explanation");
        verify(entitlements).assertCanUse(userId, "AI_ASSISTANT");
        verify(entitlements).consumeUse(eq(userId), eq("AI_ASSISTANT"), any(UUID.class));
    }

    @Test
    void aiSessionEndpointsRequireAuthenticatedUserAndDelegate() {
        UUID sid = UUID.randomUUID();
        assertThatThrownBy(() -> controller.listAiSessions(null))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);

        when(sessions.listUserSessions(userId, false)).thenReturn(List.of());
        when(sessions.getSessionMessages(sid, userId, false)).thenReturn(List.of());
        assertThat(controller.listAiSessions(auth)).isEmpty();
        assertThat(controller.getAiSessionMessages(sid, auth)).isEmpty();
        controller.deleteAiSession(sid, auth);
        verify(sessions).deleteSession(sid, userId);

        Authentication missingAuth = mock(Authentication.class);
        when(missingAuth.isAuthenticated()).thenReturn(true);
        when(missingAuth.getName()).thenReturn("ghost@test.local");
        when(users.findManagedUser("ghost@test.local")).thenReturn(null);
        assertThatThrownBy(() -> controller.listAiSessions(missingAuth))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }
}

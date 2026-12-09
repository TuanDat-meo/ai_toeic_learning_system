package com.toeic.ai.toeic_api.reading;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;

import com.toeic.ai.toeic_api.billing.EntitlementService;
import com.toeic.ai.toeic_api.chat.AiChatResponse;
import com.toeic.ai.toeic_api.chat.AiChatTurn;
import com.toeic.ai.toeic_api.chat.GeminiChatService;
import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;

class ReadingAiControllerTest {
    private UserAccountService users;
    private GeminiChatService gemini;
    private EntitlementService entitlements;
    private ReadingAiController controller;
    private Authentication auth;
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        users = mock(UserAccountService.class);
        gemini = mock(GeminiChatService.class);
        entitlements = mock(EntitlementService.class);
        controller = new ReadingAiController(users, gemini, entitlements);
        auth = mock(Authentication.class);
        when(auth.isAuthenticated()).thenReturn(true);
        when(auth.getName()).thenReturn("student@test.local");
        when(users.findManagedUser("student@test.local"))
                .thenReturn(new ManagedUser(userId, "student@test.local", "Student", "STUDENT", "ACTIVE", Instant.now()));
    }

    @Test
    void asksWithReadingContextAndConsumesFeatureAndAiQuotasAfterSuccess() {
        var request = new ReadingAiController.ReadingAiRequest("Why is B correct?", "Passage and options", true);
        when(gemini.reply(any(), eq(false))).thenReturn(new AiChatResponse("Because the passage states so."));

        AiChatResponse response = controller.ask(request, auth);

        assertThat(response.reply()).isEqualTo("Because the passage states so.");
        verify(entitlements).assertCanUse(userId, "READING_AI_ASK");
        verify(entitlements).assertCanUse(userId, "AI_ASSISTANT");
        verify(gemini).reply(argThat(turns ->
                turns.size() == 1
                        && turns.getFirst().content().contains("Passage and options")
                        && turns.getFirst().content().contains("có thể giải thích đáp án đúng")), eq(false));
        verify(entitlements).consumeUse(eq(userId), eq("READING_AI_ASK"), any(UUID.class));
        verify(entitlements).consumeUse(eq(userId), eq("AI_ASSISTANT"), any(UUID.class));
    }

    @Test
    void rejectsUnauthenticatedOrNonStudentUsers() {
        when(auth.isAuthenticated()).thenReturn(false);
        assertThatThrownBy(() -> controller.ask(new ReadingAiController.ReadingAiRequest("Question", "Context", false), auth))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode().value())
                .isEqualTo(401);
        verifyNoInteractions(users, gemini, entitlements);

        when(auth.isAuthenticated()).thenReturn(true);
        when(users.findManagedUser("student@test.local"))
                .thenReturn(new ManagedUser(userId, "student@test.local", "Teacher", "TEACHER", "ACTIVE", Instant.now()));
        assertThatThrownBy(() -> controller.ask(new ReadingAiController.ReadingAiRequest("Question", "Context", false), auth))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode().value())
                .isEqualTo(403);
        verifyNoInteractions(gemini, entitlements);
    }

    @Test
    void doesNotConsumeQuotaWhenAiCallFails() {
        when(gemini.reply(any(), eq(false))).thenThrow(new IllegalStateException("AI unavailable"));

        assertThatThrownBy(() -> controller.ask(
                new ReadingAiController.ReadingAiRequest("Question", "Context", false), auth))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("AI unavailable");

        verify(entitlements).assertCanUse(userId, "READING_AI_ASK");
        verify(entitlements).assertCanUse(userId, "AI_ASSISTANT");
        verify(entitlements, never()).consumeUse(any(), any(), any());
    }

    @Test
    void doesNotRevealAnswerBeforeTheGroupIsChecked() {
        when(gemini.reply(any(), eq(false))).thenReturn(new AiChatResponse("Hint"));

        controller.ask(new ReadingAiController.ReadingAiRequest("Question", "Context", false), auth);

        verify(gemini).reply(argThat((List<AiChatTurn> turns) ->
                turns.getFirst().content().contains("không tiết lộ đáp án đúng")), eq(false));
    }
}

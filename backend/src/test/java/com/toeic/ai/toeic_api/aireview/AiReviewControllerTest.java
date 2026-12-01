package com.toeic.ai.toeic_api.aireview;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;

class AiReviewControllerTest {
    private final AiReviewService review = mock(AiReviewService.class);
    private final AiContentGenerationService generation = mock(AiContentGenerationService.class);
    private final UserAccountService users = mock(UserAccountService.class);
    private final AiReviewController controller = new AiReviewController(review, generation, users);
    private final UUID adminId = UUID.randomUUID();
    private final UUID contentId = UUID.randomUUID();
    private final Authentication admin = UsernamePasswordAuthenticationToken.authenticated(
            "admin@example.test", "", List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
    private final HttpServletRequest request = mock(HttpServletRequest.class);

    @Test
    void delegatesAllReviewOperationsWithAdminIdentityAndOptionalRejectionFields() {
        when(users.findManagedUser("admin@example.test"))
                .thenReturn(new ManagedUser(adminId, "admin@example.test", "Admin", "ADMIN", "ACTIVE", Instant.now()));
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        Map<String, Object> payload = Map.of("summary", "Updated text");
        var generate = new AiContentGenerationService.GenerateRequest("QUESTION", "Office grammar", null, null);

        controller.getQueue(AiReviewStatus.PENDING, 20);
        controller.getAuditOverview(10);
        controller.generate(generate, admin, request);
        controller.updatePayload(contentId, payload, admin, request);
        controller.approve(contentId, admin, request);
        controller.reject(contentId, null, admin, request);
        controller.reject(contentId, new AiReviewController.RejectRequest("QUALITY", "Needs revision"), admin, request);

        verify(review).getQueue(AiReviewStatus.PENDING, 20);
        verify(review).getAuditOverview(10);
        verify(generation).generate(generate, adminId, "127.0.0.1");
        verify(review).updatePayload(contentId, payload, adminId, "127.0.0.1");
        verify(review).review(contentId, adminId, AiReviewDecision.APPROVE, "127.0.0.1");
        verify(review).review(contentId, adminId, AiReviewDecision.REJECT, null, null, "127.0.0.1");
        verify(review).review(contentId, adminId, AiReviewDecision.REJECT, "QUALITY", "Needs revision", "127.0.0.1");
    }
}

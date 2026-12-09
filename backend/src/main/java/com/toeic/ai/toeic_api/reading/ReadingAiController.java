package com.toeic.ai.toeic_api.reading;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.toeic.ai.toeic_api.billing.EntitlementService;
import com.toeic.ai.toeic_api.chat.AiChatResponse;
import com.toeic.ai.toeic_api.chat.AiChatTurn;
import com.toeic.ai.toeic_api.chat.GeminiChatService;
import com.toeic.ai.toeic_api.user.UserAccountService;

@RestController
public class ReadingAiController {
    private final UserAccountService users;
    private final GeminiChatService gemini;
    private final EntitlementService entitlements;

    public ReadingAiController(
            UserAccountService users,
            GeminiChatService gemini,
            EntitlementService entitlements) {
        this.users = users;
        this.gemini = gemini;
        this.entitlements = entitlements;
    }

    @PostMapping("/api/reading/ai/ask")
    @Transactional
    public AiChatResponse ask(@Valid @RequestBody ReadingAiRequest request, Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()
                || "anonymousUser".equals(authentication.getName())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Vui lòng đăng nhập để hỏi AI về Reading.");
        }

        var user = users.findManagedUser(authentication.getName());
        if (user == null || !"STUDENT".equalsIgnoreCase(user.role())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Chức năng này chỉ dành cho học viên.");
        }

        UUID userId = user.id();
        entitlements.assertCanUse(userId, "READING_AI_ASK");
        entitlements.assertCanUse(userId, "AI_ASSISTANT");

        String prompt = """
                Bạn là gia sư TOEIC Reading. Hãy giải đáp câu hỏi của học viên bằng tiếng Việt, ngắn gọn và có căn cứ.
                Chỉ dùng ngữ cảnh bài đọc và câu hỏi được cung cấp; nếu dữ liệu không đủ, hãy nói rõ điều đó.
                Không bịa chi tiết hoặc trích dẫn không có trong ngữ cảnh. Giải thích từ vựng/ngữ pháp khi phù hợp.
                %s

                NGỮ CẢNH READING:
                %s

                CÂU HỎI CỦA HỌC VIÊN:
                %s
                """.formatted(
                request.revealAnswer()
                        ? "Học viên đã nộp/kiểm tra câu trả lời, có thể giải thích đáp án đúng và lý do."
                        : "Học viên đang làm bài, chỉ gợi ý cách suy luận; không tiết lộ đáp án đúng.",
                request.context().trim(),
                request.question().trim());

        AiChatResponse answer = gemini.reply(List.of(new AiChatTurn("user", prompt)), false);
        entitlements.consumeUse(userId, "READING_AI_ASK", UUID.randomUUID());
        entitlements.consumeUse(userId, "AI_ASSISTANT", UUID.randomUUID());
        return answer;
    }

    public record ReadingAiRequest(
            @NotBlank @Size(max = 2000) String question,
            @NotBlank @Size(max = 18000) String context,
            boolean revealAnswer) { }
}

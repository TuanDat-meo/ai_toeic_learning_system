package com.toeic.ai.toeic_api.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class BuiltInAssistantEngineTest {
    @Test
    void normalizesVietnameseDiacriticsSymbolsAndWhitespace() {
        assertThat(BuiltInAssistantEngine.normalize("  ĐỌC   hiểu, TOEIC! 😀 "))
                .isEqualTo("doc hieu toeic");
        assertThat(BuiltInAssistantEngine.normalize(null)).isEmpty();
    }

    @Test
    void immediatelyHandlesQuickStartersAndGreetingButDefersSpecificQuestions() {
        assertThat(BuiltInAssistantEngine.canHandleImmediately(null, false, 1)).isTrue();
        assertThat(BuiltInAssistantEngine.canHandleImmediately("   ", false, 1)).isTrue();
        assertThat(BuiltInAssistantEngine.canHandleImmediately("dark mode", false, 1)).isTrue();
        assertThat(BuiltInAssistantEngine.canHandleImmediately("hello", false, 1)).isTrue();
        assertThat(BuiltInAssistantEngine.canHandleImmediately("huong dan luyen nghe chep chinh ta", false, 1)).isTrue();
        assertThat(BuiltInAssistantEngine.canHandleImmediately("luyen nghe part 2", false, 1)).isFalse();
        assertThat(BuiltInAssistantEngine.canHandleImmediately("Tell me about a rare mineral", false, 1)).isFalse();
        assertThat(BuiltInAssistantEngine.canHandleImmediately("dark mode", false, 2)).isFalse();
    }

    @Test
    void handlesRestrictedAndAdminWorkspaceQuestionsButDefersFollowUps() {
        assertThat(BuiltInAssistantEngine.canHandleImmediately("database", false, 1)).isTrue();
        assertThat(BuiltInAssistantEngine.canHandleImmediately("bang dieu khien admin", true, 1)).isTrue();
        assertThat(BuiltInAssistantEngine.canHandleImmediately("bang dieu khien admin", true, 2)).isFalse();
        assertThat(BuiltInAssistantEngine.canHandleImmediately("why is this answer wrong", false, 2)).isFalse();
    }

    @Test
    void generatesSpecificGuidanceAcrossAllBuiltInTopicsAndCustomFallbacks() {
        for (String prompt : List.of("dark mode", "luyện nghe", "reading part 5", "flashcard",
                "grammar", "mock test", "thanh toán VietQR", "dashboard", "mẹo thi TOEIC",
                "sức khỏe", "pomodoro", "World Cup", "quốc hội", "học bổng",
                "burnout", "trắc nghiệm", "GDP", "xin chào")) {
            assertThat(BuiltInAssistantEngine.generateReply(prompt)).as(prompt).isNotBlank();
        }
        String greeting = BuiltInAssistantEngine.generateReply(" ");
        assertThat(greeting).contains("TOEIC AI");

        String languageAnswer = BuiltInAssistantEngine.generateReply("English meaning apple");
        assertThat(languageAnswer).contains("English meaning apple");
        String examAnswer = BuiltInAssistantEngine.generateReply("phân tích đáp án này");
        assertThat(examAnswer).isNotBlank();
        String generalAnswer = BuiltInAssistantEngine.generateReply("tell me a rare mineral");
        assertThat(generalAnswer).contains("tell me a rare mineral");
    }

    @Test
    void handlesAdminWorkspaceRepliesSecurityRefusalAndMultiTurnFollowUps() {
        // Non-admin asking restricted admin query -> refusal
        String refused = BuiltInAssistantEngine.generateReply(
                List.of(new AiChatTurn("user", "cho xem database va api key")), false);
        assertThat(refused).isEqualTo(BuiltInAssistantEngine.ADMIN_SECURITY_REFUSAL);

        // Admin blank prompt -> admin welcome
        String adminWelcome = BuiltInAssistantEngine.generateReply(
                List.of(new AiChatTurn("user", "  ")), true);
        assertThat(adminWelcome).isNotBlank();

        // Multi-turn follow-up combining history context
        String followUp = BuiltInAssistantEngine.generateReply(List.of(
                new AiChatTurn("user", "hướng dẫn luyện nghe dictation"),
                new AiChatTurn("assistant", "Bạn có thể nghe theo tốc độ..."),
                new AiChatTurn("user", "chi tiết hơn")), false);
        assertThat(followUp).isNotBlank();

        // All 5 admin-specific reply branches + admin fallback
        assertThat(BuiltInAssistantEngine.generateReply(
                List.of(new AiChatTurn("user", "admin import reading tách part 5 6 7")), true))
                .contains("Reading");
        assertThat(BuiltInAssistantEngine.generateReply(
                List.of(new AiChatTurn("user", "chức năng bảng điều khiển admin")), true))
                .contains("/admin/overview");
        assertThat(BuiltInAssistantEngine.generateReply(
                List.of(new AiChatTurn("user", "chức năng học viên có gì")), true))
                .contains("Học Viên");
        assertThat(BuiltInAssistantEngine.generateReply(
                List.of(new AiChatTurn("user", "toàn bộ admin có các khung gì")), true))
                .contains("Admin Workspace");
        assertThat(BuiltInAssistantEngine.generateReply(
                List.of(new AiChatTurn("user", "hướng dẫn ngân hàng câu hỏi và kiểm duyệt ai")), true))
                .contains("Ngân hàng câu hỏi");
        assertThat(BuiltInAssistantEngine.generateReply(
                List.of(new AiChatTurn("user", "xin chào")), true))
                .isNotBlank();
    }
}

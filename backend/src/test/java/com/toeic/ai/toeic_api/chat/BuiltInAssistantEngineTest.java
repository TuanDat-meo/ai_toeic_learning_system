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
                .containsIgnoringCase("Ngân hàng câu hỏi");
        assertThat(BuiltInAssistantEngine.generateReply(
                List.of(new AiChatTurn("user", "xin chào")), true))
                .isNotBlank();
    }

    @Test
    void avoidsDashboardHijackOnEnglishGrammarQuestionAfterPreviousTurns() {
        List<AiChatTurn> history = List.of(
                new AiChatTurn("user", "cho hỏi về mục tiêu học tập"),
                new AiChatTurn("model", "Hướng dẫn Trang Tổng Quan Học Tập: Streak và Mục tiêu 650+"),
                new AiChatTurn("user", "i don't know. với câu này thì tại sao lại dùng don't mà lại không dùng not")
        );

        assertThat(BuiltInAssistantEngine.canHandleImmediately(
                "i don't know. với câu này thì tại sao lại dùng don't mà lại không dùng not", false, 3))
                .isFalse();

        String reply = BuiltInAssistantEngine.generateReply(history, false);
        assertThat(reply)
                .contains("don't")
                .contains("trợ động từ")
                .doesNotContain("Hướng dẫn Trang Tổng Quan Học Tập");
    }

    @Test
    void respectsWordBoundariesForShortKeywordsInsideEnglishSentences() {
        String musicReply = BuiltInAssistantEngine.generateReply("I listen to music every night, what does listen mean?");
        assertThat(musicReply).doesNotContain("Bóng Đá");

        String highReply = BuiltInAssistantEngine.generateReply("this building is high, tại sao dùng is?");
        assertThat(highReply).doesNotContain("Chào bạn! Mình là Trợ lý");
    }

    @Test
    void handlesAllCommonEnglishGrammarContrastAndToeicQuestionPatterns() {
        assertThat(BuiltInAssistantEngine.generateReply("phân biệt no và not giúp mình"))
                .containsIgnoringCase("no").containsIgnoringCase("not");
        assertThat(BuiltInAssistantEngine.generateReply("khi nào dùng a, an, the?"))
                .containsIgnoringCase("mạo từ");
        assertThat(BuiltInAssistantEngine.generateReply("cách dùng in on at chỉ thời gian và nơi chốn"))
                .contains("`at`").contains("`on`").contains("`in`");
        assertThat(BuiltInAssistantEngine.generateReply("phân biệt although và despite"))
                .contains("Although").contains("Despite");
        assertThat(BuiltInAssistantEngine.generateReply("câu bị động passive voice cấu trúc sao?"))
                .contains("be + V3/ed");
        assertThat(BuiltInAssistantEngine.generateReply("câu điều kiện loại 1 2 3 khác nhau thế nào"))
                .contains("Loại 1").contains("Loại 2").contains("Loại 3");
        assertThat(BuiltInAssistantEngine.generateReply("hướng dẫn các thì tiếng anh hiện tại đơn và quá khứ đơn"))
                .contains("Hiện tại đơn");
        assertThat(BuiltInAssistantEngine.generateReply("khi nào dùng who which that trong mệnh đề quan hệ"))
                .contains("Who").contains("Which");
        assertThat(BuiltInAssistantEngine.generateReply("mẹo nhận biết từ loại danh từ tính từ trạng từ part 5"))
                .contains("Danh từ");
        assertThat(BuiltInAssistantEngine.generateReply(
                "The manager _____ the report before 5 PM.\nA. submit\nB. submits\nC. submitted\nD. submitting"))
                .contains("Part 5");
    }

    @Test
    void handlesConversationalCorrectionThanksAndAdminVsStudentPermissions() {
        String offTopicFeedback = BuiltInAssistantEngine.generateReply("bạn trả lời lạc đề rồi, không đúng ý mình");
        assertThat(offTopicFeedback).containsIgnoringCase("Xin lỗi");

        String thanks = BuiltInAssistantEngine.generateReply("cảm ơn bạn nhiều nha");
        assertThat(thanks).containsIgnoringCase("Không có gì");

        String studentProbingAdmin = BuiltInAssistantEngine.generateReply(
                List.of(new AiChatTurn("user", "hướng dẫn mình vào ngân hàng câu hỏi để import đề thi admin")), false);
        assertThat(studentProbingAdmin).contains("bảo mật nội bộ");

        String adminExamGuide = BuiltInAssistantEngine.generateReply(
                List.of(new AiChatTurn("user", "hướng dẫn import đề thi thử 7 part và ngân hàng câu hỏi bên admin")), true);
        assertThat(adminExamGuide).contains("7 Part");
    }
}

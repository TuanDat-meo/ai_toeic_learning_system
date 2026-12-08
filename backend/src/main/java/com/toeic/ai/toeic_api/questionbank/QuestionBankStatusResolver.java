package com.toeic.ai.toeic_api.questionbank;

import java.util.Locale;

public final class QuestionBankStatusResolver {
    private QuestionBankStatusResolver() {}

    public record StatusResolution(String approvalStatus, String statusReason) {}

    /**
     * Single source of truth for effective Question Bank publication status.
     */
    public static StatusResolution resolveEffectiveStatus(
            boolean statusSetByAdmin,
            String approvalStatus,
            boolean rejectedByAdmin,
            boolean directSourcePublished,
            boolean missingRequiredData,
            boolean locked,
            boolean aiOrImportSource) {
        String current = approvalStatus == null ? "" : approvalStatus.trim().toUpperCase(Locale.ROOT);

        if (statusSetByAdmin) {
            if ("REJECTED".equals(current)) {
                return new StatusResolution("REJECTED", "Quản trị viên đã từ chối. Đồng bộ không tự thay đổi.");
            }
            return new StatusResolution("APPROVED".equals(current) ? "APPROVED" : "DRAFT",
                    "Quản trị viên đã đặt trạng thái tay.");
        }
        if (rejectedByAdmin) {
            return new StatusResolution("REJECTED", "Quản trị viên đã từ chối.");
        }
        if (missingRequiredData) {
            return locked && "APPROVED".equals(current)
                    ? new StatusResolution(current, "Nguồn có dữ liệu bắt buộc bị thiếu; câu đang khóa nên cần quản trị viên xử lý.")
                    : new StatusResolution("DRAFT", "Thiếu dữ liệu bắt buộc.");
        }
        if (aiOrImportSource) {
            return new StatusResolution("DRAFT", "Câu AI/nhập khẩu/import phải được quản trị viên duyệt.");
        }
        if (directSourcePublished) {
            return new StatusResolution("APPROVED", null);
        }
        if (locked && "APPROVED".equals(current)) {
            return new StatusResolution(current, "Nguồn không còn phát hành; câu đang khóa nên cần quản trị viên xử lý.");
        }
        return new StatusResolution("DRAFT", "Nguồn chưa phát hành.");
    }

    public static boolean isValidDifficulty(String difficulty) {
        return difficulty != null && java.util.Set.of(
                "450-550", "550-650", "650-750", "750-850", "850-900+").contains(difficulty.trim());
    }

    public static String normalizeDifficultySource(String value) {
        if (value == null) return "RULE_BASED";
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "SOURCE" -> "SOURCE";
            case "AI_ESTIMATED" -> "AI_ESTIMATED";
            case "MANUAL" -> "MANUAL";
            default -> "RULE_BASED";
        };
    }
}

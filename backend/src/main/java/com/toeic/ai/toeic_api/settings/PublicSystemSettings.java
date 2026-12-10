package com.toeic.ai.toeic_api.settings;

public record PublicSystemSettings(
        String systemName,
        String supportEmail,
        int dailyStudyMinutes,
        String reminderTime,
        int defaultTargetScore,
        int aiDailyChatLimitFree,
        boolean showExplanationImmediately,
        boolean preventCopyingExam,
        boolean maintenanceMode,
        boolean cashPaymentEnabled) {
}

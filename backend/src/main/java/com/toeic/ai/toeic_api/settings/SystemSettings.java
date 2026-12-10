package com.toeic.ai.toeic_api.settings;

import java.time.Instant;

public record SystemSettings(
        String systemName,
        String supportEmail,
        int dailyStudyMinutes,
        String reminderTime,
        SystemSettingNotifications notifications,
        boolean aiModerationEnabled,
        int defaultTargetScore,
        int aiDailyChatLimitFree,
        boolean showExplanationImmediately,
        boolean preventCopyingExam,
        boolean maintenanceMode,
        boolean cashPaymentEnabled,
        long version,
        Instant updatedAt) {

    public SystemSettings(
            String systemName,
            String supportEmail,
            int dailyStudyMinutes,
            String reminderTime,
            SystemSettingNotifications notifications,
            boolean aiModerationEnabled,
            long version,
            Instant updatedAt) {
        this(systemName, supportEmail, dailyStudyMinutes, reminderTime, notifications,
            aiModerationEnabled, 650, 20, true, false, false, false, version, updatedAt);
    }
}

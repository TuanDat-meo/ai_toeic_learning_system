import { apiRequest, writeAuthRequest } from './client';

export type SystemSettings = {
  systemName: string;
  supportEmail: string;
  dailyStudyMinutes: number;
  reminderTime: string;
  notifications: {
    newRegistrations: boolean;
    supportRequests: boolean;
    contentReports: boolean;
  };
  aiModerationEnabled: boolean;
  defaultTargetScore?: number;
  aiDailyChatLimitFree?: number;
  showExplanationImmediately?: boolean;
  preventCopyingExam?: boolean;
  maintenanceMode?: boolean;
  cashPaymentEnabled: boolean;
  version: number;
  updatedAt: string;
};

export type PublicSystemSettings = {
  systemName: string;
  supportEmail: string;
  dailyStudyMinutes: number;
  reminderTime: string;
  defaultTargetScore: number;
  aiDailyChatLimitFree: number;
  showExplanationImmediately: boolean;
  preventCopyingExam: boolean;
  maintenanceMode: boolean;
  cashPaymentEnabled: boolean;
};

export type SystemSettingsUpdate = Omit<SystemSettings, 'version' | 'updatedAt'> & {
  expectedVersion: number;
};

export function getSystemSettings() {
  return apiRequest<SystemSettings>('/api/admin/settings');
}

export function getPublicSystemSettings() {
  return apiRequest<PublicSystemSettings>('/api/settings/public');
}

export function updateSystemSettings(settings: SystemSettingsUpdate) {
  return writeAuthRequest<SystemSettings>('PUT', '/api/admin/settings', settings);
}

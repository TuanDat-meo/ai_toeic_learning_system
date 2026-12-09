"use client";

import { useEffect, useState } from "react";
import { FeatureQuotaUsage, getStudentFeatureUsage } from "@/lib/api/billing";

const FEATURE_LABELS: Record<string, string> = {
  LISTENING: "Nghe",
  VOCABULARY: "Từ vựng",
  GRAMMAR: "Ngữ pháp",
  READING_PRACTICE: "Đọc",
  READING: "Đọc",
  MOCK_TEST: "Thi thử",
  MOCK_TEST_EXAM: "Thi full",
  MOCK_TEST_PRACTICE: "Luyện từng phần",
  READING_AI_ASK: "Hỏi AI Reading",
};

const PERIOD_LABELS: Record<FeatureQuotaUsage["period"], string> = {
  DAY: "ngày",
  WEEK: "tuần",
  MONTH: "tháng",
  PLAN_TERM: "thời hạn gói",
};

const formatResetTime = (value: string) => {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return null;
  return new Intl.DateTimeFormat("vi-VN", {
    timeZone: "Asia/Ho_Chi_Minh",
    day: "2-digit",
    month: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    hourCycle: "h23",
  }).format(date);
};

export function LearningQuotaBadge({ featureKey }: { featureKey: string }) {
  const [quota, setQuota] = useState<FeatureQuotaUsage | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);

  useEffect(() => {
    let mounted = true;
    let resetTimer: number | undefined;
    const refresh = async () => {
      try {
        const features = await getStudentFeatureUsage();
        if (mounted) {
          const currentQuota = features.find((feature) => feature.featureKey === featureKey) ?? null;
          setQuota(currentQuota);
          setLoadError(null);
          if (resetTimer !== undefined) window.clearTimeout(resetTimer);
          const resetAt = currentQuota?.periodEndsAt ? new Date(currentQuota.periodEndsAt).getTime() : NaN;
          if (Number.isFinite(resetAt)) {
            resetTimer = window.setTimeout(
              () => void refresh(),
              Math.min(Math.max(0, resetAt - Date.now()) + 100, 2_147_483_647),
            );
          }
        }
      } catch (error) {
        if (mounted) {
          setQuota(null);
          setLoadError(error instanceof Error ? error.message : "Chưa tải được hạn mức.");
        }
      }
    };

    void refresh();
    window.addEventListener("learning-quota-updated", refresh);
    window.addEventListener("focus", refresh);
    document.addEventListener("visibilitychange", refresh);
    return () => {
      mounted = false;
      if (resetTimer !== undefined) window.clearTimeout(resetTimer);
      window.removeEventListener("learning-quota-updated", refresh);
      window.removeEventListener("focus", refresh);
      document.removeEventListener("visibilitychange", refresh);
    };
  }, [featureKey]);

  if (!quota) {
    return (
      <span
        role="status"
        title={loadError || "Chưa tải hạn mức hoặc chưa có gói học đang hiệu lực."}
        className="inline-flex items-center gap-1.5 rounded-full border border-amber-200 bg-amber-50 px-2.5 py-1 text-[11px] font-semibold text-amber-700"
      >
        <span aria-hidden="true" className="h-1.5 w-1.5 rounded-full bg-amber-500" />
        Chưa tải hạn mức
      </span>
    );
  }

  const limitLabel = quota.limit === null ? "∞" : quota.limit.toLocaleString("vi-VN");
  const label = FEATURE_LABELS[featureKey] ?? quota.name;
  const remaining = quota.limit === null ? null : Math.max(0, quota.limit - quota.used);
  const resetTime = quota.periodEndsAt ? formatResetTime(quota.periodEndsAt) : null;
  const title = `${label}: ${quota.used}/${limitLabel} lượt trong ${PERIOD_LABELS[quota.period]}, còn ${remaining === null ? "không giới hạn" : remaining}, đặt lại ${resetTime ?? "theo thời hạn gói"}`;
  const quotaUnit = quota.period ? `lượt/${PERIOD_LABELS[quota.period]}` : "lượt";
  const usageRatio = quota.limit === null ? 0 : quota.limit > 0 ? quota.used / quota.limit : 1;
  const quotaColor = usageRatio >= 0.8
    ? {
        badge: "border-red-200 bg-red-50 text-red-700",
        dot: "bg-red-500",
      }
    : usageRatio >= 0.6
      ? {
          badge: "border-amber-200 bg-amber-50 text-amber-800",
          dot: "bg-amber-500",
        }
      : {
          badge: "border-emerald-200 bg-emerald-50 text-emerald-700",
          dot: "bg-emerald-500",
        };

  return (
    <div role="status" aria-label={title} title={title} className="inline-flex flex-col items-start gap-1">
      <span className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-1 text-[11px] font-semibold ${quotaColor.badge}`}>
        <span aria-hidden="true" className={`h-1.5 w-1.5 rounded-full ${quotaColor.dot}`} />
        {label} ({quota.used.toLocaleString("vi-VN")}/{limitLabel} {quotaUnit}) · còn {remaining === null ? "∞" : remaining.toLocaleString("vi-VN")}
      </span>
      {resetTime && (
        <span className="pl-2 text-[10px] font-medium text-slate-500">
          Làm mới (giờ VN) {resetTime}
        </span>
      )}
    </div>
  );
}

import { API_BASE_URL } from "@/lib/api/client";

const MEDIA_BASE_URL = (process.env.NEXT_PUBLIC_MEDIA_BASE_URL ?? "").replace(/\/$/, "");

export function resolveQuestionMediaUrl(rawUrl?: string | null): string {
  const trimmed = (rawUrl ?? "").trim();
  if (!trimmed) return "";
  if (/^https?:\/\//i.test(trimmed) || trimmed.startsWith("data:") || trimmed.startsWith("blob:")) {
    return trimmed;
  }
  if (trimmed.startsWith("/api/")) {
    return `${API_BASE_URL}${trimmed}`;
  }
  if (MEDIA_BASE_URL && trimmed.startsWith("/")) {
    return `${MEDIA_BASE_URL}${trimmed}`;
  }
  return trimmed;
}

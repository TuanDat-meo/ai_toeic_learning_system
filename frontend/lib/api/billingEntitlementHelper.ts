export type WriteEntitlementRequest = <T>(
  method: "POST",
  path: string,
  body: Record<string, unknown>
) => Promise<T>;

export type EntitlementErrorKind = "NOT_SUBSCRIBED" | "QUOTA_EXCEEDED" | "NETWORK_OR_SERVER";

export class EntitlementCheckError extends Error {
  readonly kind: EntitlementErrorKind;
  readonly retryable: boolean;

  constructor(kind: EntitlementErrorKind, message: string) {
    super(message);
    this.name = "EntitlementCheckError";
    this.kind = kind;
    this.retryable = kind === "NETWORK_OR_SERVER";
  }
}

export function classifyEntitlementError(err: unknown): EntitlementCheckError {
  if (err instanceof EntitlementCheckError) return err;
  const raw = err instanceof Error ? err.message : String(err ?? "");
  const lower = raw.toLowerCase();
  if (lower.includes("hết hạn mức") || lower.includes("429") || lower.includes("quota")) {
    return new EntitlementCheckError(
      "QUOTA_EXCEEDED",
      raw || "Bạn đã sử dụng hết hạn mức của tính năng trong chu kỳ hiện tại."
    );
  }
  if (
    lower.includes("chưa có gói") ||
    lower.includes("chưa cấp quyền") ||
    lower.includes("chưa được đăng ký") ||
    lower.includes("403") ||
    lower.includes("401")
  ) {
    return new EntitlementCheckError(
      "NOT_SUBSCRIBED",
      raw || "Gói học hiện tại chưa mở quyền cho tính năng này."
    );
  }
  return new EntitlementCheckError(
    "NETWORK_OR_SERVER",
    raw ? `${raw} (Vui lòng thử lại)` : "Không thể kiểm tra quyền truy cập do lỗi mạng hoặc máy chủ. Vui lòng thử lại."
  );
}

export async function executeConsumeLearningFeature(
  writeFn: WriteEntitlementRequest,
  featureKey: string,
  operationId: string
): Promise<{ used: number }> {
  try {
    const result = await writeFn<{ used: number }>("POST", "/api/billing/entitlements/use", {
      featureKey,
      operationId,
    });
    if (typeof window !== "undefined") {
      window.dispatchEvent(new Event("learning-quota-updated"));
    }
    return result;
  } catch (error) {
    throw classifyEntitlementError(error);
  }
}

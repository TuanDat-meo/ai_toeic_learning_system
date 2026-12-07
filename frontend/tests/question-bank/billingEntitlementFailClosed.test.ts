import assert from "node:assert/strict";
import test from "node:test";
import { EntitlementCheckError, executeConsumeLearningFeature } from "../../lib/api/billingEntitlementHelper.ts";

test("executeConsumeLearningFeature classifies NOT_SUBSCRIBED on 403/401", async () => {
  const mockWrite = async () => {
    throw new Error("Bạn chưa có gói học đang hiệu lực.");
  };

  await assert.rejects(
    () => executeConsumeLearningFeature(mockWrite, "READING_PRACTICE", "00000000-0000-0000-0000-000000000001"),
    (err: unknown) => err instanceof EntitlementCheckError && err.kind === "NOT_SUBSCRIBED" && !err.retryable
  );
});

test("executeConsumeLearningFeature classifies QUOTA_EXCEEDED on 429", async () => {
  const mockWrite = async () => {
    throw new Error("Bạn đã sử dụng hết hạn mức của tính năng trong chu kỳ hiện tại.");
  };

  await assert.rejects(
    () => executeConsumeLearningFeature(mockWrite, "READING_PRACTICE", "00000000-0000-0000-0000-000000000003"),
    (err: unknown) => err instanceof EntitlementCheckError && err.kind === "QUOTA_EXCEEDED" && !err.retryable
  );
});

test("executeConsumeLearningFeature classifies NETWORK_OR_SERVER as retryable", async () => {
  const mockWrite = async () => {
    throw new Error("Failed to fetch");
  };

  await assert.rejects(
    () => executeConsumeLearningFeature(mockWrite, "READING_PRACTICE", "00000000-0000-0000-0000-000000000004"),
    (err: unknown) => err instanceof EntitlementCheckError && err.kind === "NETWORK_OR_SERVER" && err.retryable
  );
});

test("executeConsumeLearningFeature returns usage count on 200 OK", async () => {
  const mockWrite = async <T,>() => ({ used: 3 }) as T;

  const res = await executeConsumeLearningFeature(
    mockWrite,
    "READING_PRACTICE",
    "00000000-0000-0000-0000-000000000002"
  );
  assert.equal(res.used, 3);
});

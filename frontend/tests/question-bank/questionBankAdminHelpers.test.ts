import assert from "node:assert/strict";
import test from "node:test";
import {
  BULK_UNAPPROVE_QUESTIONS_PATH,
  canApplyQuestionBackfill,
  canApplyVocabReconcile,
  chunkIdsForBulk,
  compareQuestionSourceValues,
  collectGroupQuestionIds,
  getOriginDisplayLabel,
  isQuestionLockConflictError,
  MAX_BULK_BATCH_SIZE,
  mergeBulkOutcomes,
  parseQuestionSourceMetadata,
} from "../../lib/question-bank-admin-helpers.ts";

test("bulk unapprove targets the unapprove API, not the reject API", () => {
  assert.equal(
    BULK_UNAPPROVE_QUESTIONS_PATH,
    "/api/admin/question-bank/questions/unapprove",
  );
});

test("chunkIdsForBulk splits >500 IDs into 500-item batches and deduplicates", () => {
  const ids = Array.from({ length: 1205 }, (_, i) => String(i + 1));
  ids.push("1", " 2 ", "");
  const batches = chunkIdsForBulk(ids);
  assert.equal(batches.length, 3);
  assert.equal(batches[0].length, MAX_BULK_BATCH_SIZE);
  assert.equal(batches[1].length, MAX_BULK_BATCH_SIZE);
  assert.equal(batches[2].length, 205);
});

test("chunkIdsForBulk normalizes numeric IDs from API responses", () => {
  assert.deepEqual(chunkIdsForBulk([101, " 102 ", 101, ""]), [["101", "102"]]);
});

test("mergeBulkOutcomes aggregates counts and item outcomes across batches", () => {
  const merged = mergeBulkOutcomes([
    {
      total: 2,
      successCount: 1,
      skippedCount: 1,
      failedCount: 0,
      items: [
        { id: "1", status: "SUCCESS", reason: "OK" },
        { id: "2", status: "SKIPPED", reason: "Already approved" },
      ],
    },
    {
      total: 1,
      successCount: 0,
      skippedCount: 0,
      failedCount: 1,
      items: [{ id: "3", status: "FAILED", reason: "Locked" }],
    },
  ]);
  assert.equal(merged.total, 3);
  assert.equal(merged.successCount, 1);
  assert.equal(merged.skippedCount, 1);
  assert.equal(merged.failedCount, 1);
  assert.equal(merged.items.length, 3);
});

test("canApplyQuestionBackfill and canApplyVocabReconcile require dryRun=true and exact count", () => {
  assert.equal(canApplyQuestionBackfill(null, "500"), false);
  assert.equal(canApplyQuestionBackfill({ dryRun: false, validQuestionsCount: 500 }, "500"), false);
  assert.equal(canApplyQuestionBackfill({ dryRun: true, validQuestionsCount: 500 }, "499"), false);
  assert.equal(canApplyQuestionBackfill({ dryRun: true, validQuestionsCount: 500 }, " 500 "), true);

  assert.equal(canApplyVocabReconcile({ dryRun: false, matchedCount: 782 }, "782"), false);
  assert.equal(canApplyVocabReconcile({ dryRun: true, matchedCount: 782 }, "781"), false);
  assert.equal(canApplyVocabReconcile({ dryRun: true, matchedCount: 782 }, "782"), true);
});

test("collectGroupQuestionIds deduplicates and trims group question IDs", () => {
  const ids = collectGroupQuestionIds([
    { id: "101" },
    { id: " 102 " },
    { id: "101" },
    { id: "" },
  ]);
  assert.deepEqual(ids, ["101", "102"]);
});

test("collectGroupQuestionIds normalizes numeric question IDs", () => {
  assert.deepEqual(collectGroupQuestionIds([{ id: 101 }, { id: " 102 " }]), ["101", "102"]);
});

test("isQuestionLockConflictError detects HTTP 409 and lock conflict messages", () => {
  assert.equal(isQuestionLockConflictError(409, "Conflict"), true);
  assert.equal(isQuestionLockConflictError(400, "Câu hỏi đang bị khóa bởi đề đã xuất bản"), true);
  assert.equal(isQuestionLockConflictError(400, "Trường nội dung không được để trống"), false);
});

test("source comparison normalizes HTML and whitespace without erasing punctuation", () => {
  assert.equal(compareQuestionSourceValues("<p>We&nbsp;agree.</p>", "We agree."), "MATCH");
  assert.equal(compareQuestionSourceValues("We agree.", "We agree"), "FORMAT_ONLY");
  assert.equal(compareQuestionSourceValues("We do agree.", "We do not agree."), "CONTENT_MISMATCH");
  assert.equal(compareQuestionSourceValues("A", null), "UNVERIFIABLE");
});

test("source comparison handles JSON option maps independent of key order", () => {
  assert.equal(
    compareQuestionSourceValues(
      { B: "Second", A: "First" },
      [{ id: "A", text: "First" }, { id: "B", text: "Second" }],
    ),
    "MATCH",
  );
});

test("source metadata parser safely rejects invalid and non-object JSON", () => {
  assert.deepEqual(parseQuestionSourceMetadata('{"sourcePage":"4"}'), { sourcePage: "4" });
  assert.equal(parseQuestionSourceMetadata("not-json"), null);
  assert.equal(parseQuestionSourceMetadata("[]"), null);
});

test("origin labels include grammar and vocabulary question sources", () => {
  assert.equal(getOriginDisplayLabel("GRAMMAR"), "Ngữ pháp");
  assert.equal(getOriginDisplayLabel("VOCABULARY"), "Từ vựng");
});

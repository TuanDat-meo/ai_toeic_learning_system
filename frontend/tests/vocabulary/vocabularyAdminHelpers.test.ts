import { describe, it } from "node:test";
import assert from "node:assert/strict";
import {
  MAX_BULK_BATCH_SIZE,
  canRunBackfillApply,
  chunkIdsForBulk,
  computeExcludedWordIds,
  extractConflictWordId,
  isMergePreviewValidForSelection,
  mergeBulkOutcomes,
} from "../../lib/vocabulary-admin-helpers.ts";

describe("vocabulary-admin-helpers", () => {
  it("chunks and deduplicates IDs into batches of at most 500", () => {
    const ids = Array.from({ length: 1205 }, (_, i) => `word-${i}`);
    ids.push("word-0", "  ", "word-10");

    const batches = chunkIdsForBulk(ids);
    assert.equal(batches.length, 3);
    assert.equal(batches[0].length, MAX_BULK_BATCH_SIZE);
    assert.equal(batches[1].length, MAX_BULK_BATCH_SIZE);
    assert.equal(batches[2].length, 205);
    assert.deepEqual(chunkIdsForBulk([]), []);
  });

  it("merges bulk outcomes across multiple 500-ID batches", () => {
    const merged = mergeBulkOutcomes([
      {
        total: 2,
        successCount: 1,
        skippedCount: 1,
        failedCount: 0,
        items: [
          { id: "1", status: "SUCCESS", reason: "ok" },
          { id: "2", status: "SKIPPED", reason: "already approved" },
        ],
      },
      {
        total: 1,
        successCount: 0,
        skippedCount: 0,
        failedCount: 1,
        items: [{ id: "3", status: "FAILED", reason: "not found" }],
      },
    ]);

    assert.equal(merged.total, 3);
    assert.equal(merged.successCount, 1);
    assert.equal(merged.skippedCount, 1);
    assert.equal(merged.failedCount, 1);
    assert.equal(merged.items.length, 3);
  });

  it("invalidates merge preview whenever keepId or mergeIds changes", () => {
    const preview = {
      keepId: "w-keep",
      mergeIds: ["w-1", "w-2"],
    };

    assert.equal(isMergePreviewValidForSelection(preview, "w-keep", ["w-2", "w-1"]), true);
    assert.equal(isMergePreviewValidForSelection(preview, "w-other", ["w-1", "w-2"]), false);
    assert.equal(isMergePreviewValidForSelection(preview, "w-keep", ["w-1"]), false);
    assert.equal(isMergePreviewValidForSelection(preview, "w-keep", ["w-1", "w-2", "w-3"]), false);
    assert.equal(isMergePreviewValidForSelection(null, "w-keep", ["w-1"]), false);
  });

  it("computes excluded draft word IDs for partial set approval", () => {
    const excluded = computeExcludedWordIds(["d1", "d2", "d3", "d4"], ["d2", "d4"]);
    assert.deepEqual(excluded, ["d1", "d3"]);
  });

  it("gates backfill apply until dryRun is run and exact count is typed", () => {
    assert.equal(canRunBackfillApply(null, "5"), false);
    assert.equal(canRunBackfillApply({ dryRun: false, setsToCreateOrUpdate: 5 }, "5"), false);
    assert.equal(canRunBackfillApply({ dryRun: true, setsToCreateOrUpdate: 5 }, "4"), false);
    assert.equal(canRunBackfillApply({ dryRun: true, setsToCreateOrUpdate: 5 }, " 5 "), true);
    assert.equal(canRunBackfillApply({ dryRun: true, setsToCreateOrUpdate: 0 }, "0"), true);
  });

  it("extracts canonical keepId from 409 conflict error messages", () => {
    assert.equal(
      extractConflictWordId("Word was merged into canonical id=abc-123_45 and cannot be restored."),
      "abc-123_45",
    );
    assert.equal(extractConflictWordId("No id present"), null);
    assert.equal(extractConflictWordId(undefined), null);
  });
});

import assert from "node:assert/strict";
import test from "node:test";
import {
  canPublishComposedTest,
  countSelectedQuestionsByPart,
  isCustomStructure,
  moveItemInList,
  STANDARD_TOEIC_STRUCTURE,
} from "../../lib/mock-test-compose-helpers.ts";

test("countSelectedQuestionsByPart counts questions per TOEIC part", () => {
  const counts = countSelectedQuestionsByPart([
    { part: "PART_1" },
    { part: "Part 1" },
    { part: "PART_3" },
    { part: "PART_5" },
    { part: "PART_7" },
  ]);
  assert.equal(counts.PART_1, 2);
  assert.equal(counts.PART_2, 0);
  assert.equal(counts.PART_3, 1);
  assert.equal(counts.PART_5, 1);
  assert.equal(counts.PART_7, 1);
});

test("isCustomStructure detects deviations from standard 200-question TOEIC structure", () => {
  assert.equal(isCustomStructure(STANDARD_TOEIC_STRUCTURE), false);
  assert.equal(isCustomStructure({ ...STANDARD_TOEIC_STRUCTURE, PART_5: 20 }), true);
});

test("canPublishComposedTest blocks when blockingErrors exist or customStructure is unconfirmed", () => {
  assert.equal(canPublishComposedTest(null, false), false);
  assert.equal(
    canPublishComposedTest({ canPublish: false, customStructure: false, blockingErrors: [{}] }, false),
    false,
  );
  assert.equal(
    canPublishComposedTest({ canPublish: true, customStructure: true, blockingErrors: [] }, false),
    false,
  );
  assert.equal(
    canPublishComposedTest({ canPublish: true, customStructure: true, blockingErrors: [] }, true),
    true,
  );
  assert.equal(
    canPublishComposedTest({ canPublish: true, customStructure: false, blockingErrors: [] }, false),
    true,
  );
});

test("moveItemInList reorders elements safely within bounds", () => {
  assert.deepEqual(moveItemInList(["a", "b", "c"], 0, 2), ["b", "c", "a"]);
  assert.deepEqual(moveItemInList(["a", "b", "c"], -1, 2), ["a", "b", "c"]);
});

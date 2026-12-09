import assert from "node:assert/strict";
import { describe, it } from "node:test";
import type { QuestionItem } from "../../app/admin/content/questions/types.ts";
import {
  assembleListeningFromQuestionBank,
  convertQuestionItemToMockInput,
  filterQuestionBankItems,
} from "../../lib/questionBankAssembly.ts";
import { assembleReadingFromQuestionBank } from "../../lib/mockTestAssembly.ts";

const makeQuestion = (overrides: Partial<QuestionItem>): QuestionItem => ({
  id: "1",
  code: "ETS2024-T01-Q101",
  part: "Part 5",
  questionText: "Sample question text",
  options: [
    { id: "A", text: "Option A", isCorrect: true },
    { id: "B", text: "Option B", isCorrect: false },
    { id: "C", text: "Option C", isCorrect: false },
    { id: "D", text: "Option D", isCorrect: false },
  ],
  correctAnswer: "A",
  skill: "Grammar (Ngữ pháp)",
  difficulty: "650-750",
  explanation: "Explanation",
  status: "PUBLISHED",
  ...overrides,
});

describe("questionBankImportShared", () => {
  it("filters Question Bank items by band, status, keyword and ignores Grammar/Vocabulary", () => {
    const items: QuestionItem[] = [
      makeQuestion({ id: "1", part: "Part 1", difficulty: "450-550", audioUrl: "/q1.mp3" }),
      makeQuestion({ id: "2", part: "Part 5", difficulty: "650-750", status: "PUBLISHED", code: "ETS2024-P5" }),
      makeQuestion({ id: "3", part: "Part 6", difficulty: "750-850", status: "DRAFT", passage: "Notice passage" }),
      makeQuestion({ id: "4", part: "Part 7", difficulty: "650-750", status: "PUBLISHED", passage: "Article text" }),
      makeQuestion({ id: "5", part: "Grammar", difficulty: "650-750", status: "PUBLISHED" }),
      makeQuestion({ id: "6", part: "Vocabulary", difficulty: "650-750", status: "PUBLISHED" }),
    ];

    const allRes = filterQuestionBankItems(items);
    assert.equal(allRes.stats.PART_1, 1);
    assert.equal(allRes.stats.listeningTotal, 1);
    assert.equal(allRes.stats.readingTotal, 3);
    assert.equal(allRes.stats.ignoredUntagged, 2);

    const bandRes = filterQuestionBankItems(items, {
      difficultyBand: "650-750",
      status: "PUBLISHED",
    });
    assert.equal(bandRes.stats.PART_5, 1);
    assert.equal(bandRes.stats.PART_6, 0);
    assert.equal(bandRes.stats.PART_7, 1);
    assert.equal(bandRes.stats.ignoredUntagged, 2);
  });

  it("assembles Part 1-4 Listening fallback questions from Question Bank cleanly", () => {
    const items: QuestionItem[] = [
      makeQuestion({
        id: "10",
        part: "Part 1",
        audioUrl: "/ets_2024_lc/test_1/q1.mp3",
        imageUrl: "/ets_2024_lc/test_1/q1.jpg",
      }),
      makeQuestion({
        id: "11",
        part: "Part 2",
        audioUrl: "/ets_2024_lc/test_1/q7.mp3",
      }),
      makeQuestion({ id: "12", part: "Grammar" }),
    ];

    const res = assembleListeningFromQuestionBank(items, {
      neededParts: ["PART_1", "PART_2"],
      difficulty: "Trung bình",
    });
    assert.equal(res.questions.length, 2);
    assert.equal(res.questions[0].part, "PART_1");
    assert.equal(res.questions[0].questionNum, 1);
    assert.equal(res.questions[1].part, "PART_2");
    assert.equal(res.questions[1].questionNum, 7);
  });

  it("filters by approvalStatus V2 and keeps Part 3 stimulus groups intact in groupOrder", () => {
    const items: QuestionItem[] = [
      makeQuestion({
        id: "21",
        part: "Part 5",
        approvalStatus: "DRAFT",
        questionText: "Unapproved draft item",
      }),
      makeQuestion({
        id: "22",
        part: "Part 5",
        approvalStatus: "APPROVED",
        questionText: "Approved item",
      }),
      makeQuestion({
        id: "31",
        part: "Part 3",
        approvalStatus: "APPROVED",
        stimulusId: "500",
        groupOrder: 2,
        audioUrl: "/ets_2022_lc/test_8/q32_34.mp3",
        questionText: "Q2 of group",
      }),
      makeQuestion({
        id: "30",
        part: "Part 3",
        approvalStatus: "APPROVED",
        stimulusId: "500",
        groupOrder: 1,
        audioUrl: "/ets_2022_lc/test_8/q32_34.mp3",
        questionText: "Q1 of group",
      }),
    ];

    const approvedOnly = filterQuestionBankItems(items, { approvalStatus: "APPROVED" });
    assert.equal(approvedOnly.stats.PART_5, 1);
    assert.equal(approvedOnly.stats.PART_3, 2);

    const assembled = assembleListeningFromQuestionBank(approvedOnly.filteredItems, {
      neededParts: ["PART_3"],
    });
    assert.equal(assembled.questions.length, 2);
    assert.equal(assembled.questions[0].questionText, "Q1 of group");
    assert.equal(assembled.questions[1].questionText, "Q2 of group");
  });

  it("filters by part, origin, sourceId, transcript keyword and converts items cleanly for 7-Part mock assembly", () => {
    const items: QuestionItem[] = [
      makeQuestion({
        id: "101",
        part: "Part 1",
        origin: "MANUAL",
        sourceId: "MANUAL-1",
        audioUrl: "/q1.mp3",
        transcript: "A man is holding a briefcase.",
        questionText: "Part 1 photo",
      }),
      makeQuestion({
        id: "102",
        part: "Part 2",
        origin: "IMPORT_FILE",
        sourceId: "IMPORT-batch-abc",
        audioUrl: "/q7.mp3",
        transcript: "Where is the conference room?",
      }),
      makeQuestion({
        id: "103",
        part: "Part 3",
        origin: "IMPORT_FILE",
        sourceId: "IMPORT-batch-abc",
        audioUrl: "/q32.mp3",
      }),
      makeQuestion({
        id: "104",
        part: "Part 4",
        origin: "MOCK_TEST",
        audioUrl: "/q71.mp3",
      }),
      makeQuestion({
        id: "105",
        part: "Part 5",
        origin: "IMPORT_FILE",
        sourceId: "IMPORT-batch-abc",
        questionText: "The manager _____ the proposal yesterday.",
      }),
      makeQuestion({
        id: "106",
        part: "Part 6",
        origin: "MOCK_TEST",
        passage: "Dear Customer, your order is ready.",
        bilingualPassage: "Kính gửi Quý khách, đơn hàng đã sẵn sàng.",
      }),
      makeQuestion({
        id: "107",
        part: "Part 7",
        origin: "MOCK_TEST",
        passage: "Annual financial report summary.",
      }),
    ];

    const byOrigin = filterQuestionBankItems(items, { origin: "IMPORT_FILE", part: "PART_2" });
    assert.equal(byOrigin.filteredItems.length, 1);
    assert.equal(byOrigin.filteredItems[0].id, "102");

    const byBatch = filterQuestionBankItems(items, { sourceId: "IMPORT-batch-abc" });
    assert.equal(byBatch.filteredItems.length, 3);
    assert.equal(byBatch.stats.PART_2, 1);
    assert.equal(byBatch.stats.PART_3, 1);
    assert.equal(byBatch.stats.PART_5, 1);

    const byTranscript = filterQuestionBankItems(items, { keyword: "briefcase" });
    assert.equal(byTranscript.filteredItems.length, 1);
    assert.equal(byTranscript.filteredItems[0].id, "101");

    const convertedP6 = convertQuestionItemToMockInput(items[5], 131);
    assert.equal(convertedP6.part, "PART_6");
    assert.equal(convertedP6.questionNum, 131);
    assert.equal(convertedP6.passage, "Dear Customer, your order is ready.");
    assert.equal(convertedP6.bilingualPassage, "Kính gửi Quý khách, đơn hàng đã sẵn sàng.");
    assert.equal(convertedP6.options.A, "Option A");

    const lc = assembleListeningFromQuestionBank(items);
    const rc = assembleReadingFromQuestionBank(items);
    assert.equal(lc.questions.length, 4);
    assert.equal(rc.questions.length, 3);
    const sevenParts = new Set([...lc.questions, ...rc.questions].map((q) => q.part));
    assert.deepEqual(
      Array.from(sevenParts).sort(),
      ["PART_1", "PART_2", "PART_3", "PART_4", "PART_5", "PART_6", "PART_7"]
    );
  });
});

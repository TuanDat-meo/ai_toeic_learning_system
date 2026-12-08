import assert from "node:assert/strict";
import { describe, it } from "node:test";
import {
  assembleListeningFromCards,
  assembleReadingFromCards,
  assembleReadingFromQuestionBank,
  checkDeleteMockQuestionAllowed,
  parseExplicitReadingPart,
  validateSevenPartCompleteness,
} from "../../lib/mockTestAssembly.ts";

describe("mockTestAssembly", () => {
  it("validates 7-part completeness and flags missing parts", () => {
    const partial = [
      {
        questionNum: 1,
        part: "PART_1",
        questionText: "Look at photo",
        options: { A: "A", B: "B", C: "C", D: "D" },
        correctAnswer: "A",
      },
      {
        questionNum: 101,
        part: "PART_5",
        questionText: "Incomplete",
        options: { A: "A", B: "B", C: "C", D: "D" },
        correctAnswer: "B",
      },
    ];
    const check = validateSevenPartCompleteness(partial);
    assert.equal(check.isAllSevenPresent, false);
    assert.deepEqual(check.missingParts, ["PART_2", "PART_3", "PART_4", "PART_6", "PART_7"]);
  });

  it("pulls Listening and Reading from libraries and stops once each Part reaches ETS quota", () => {
    const makeLcCard = (id: string, part: "Part 1" | "Part 2" | "Part 3" | "Part 4", count: number) => ({
      id,
      part,
      title: `${part} Card ${id}`,
      totalQuestions: count,
      questions: Array.from({ length: count }, (_, idx) => ({
        id: idx + 1,
        part,
        question: `${id} Q${idx + 1}`,
        audioUrl: `/audio/${id}_${idx + 1}.mp3`,
        options: { A: "A", B: "B", C: "C", D: "D" },
        correctAnswer: "A",
      })),
    });

    const lcCards = [
      makeLcCard("lc1a", "Part 1", 4),
      makeLcCard("lc1b", "Part 1", 6), // only takes 2 to stop at 6
      makeLcCard("lc2a", "Part 2", 30), // stops at 25
      makeLcCard("lc3a", "Part 3", 45), // stops at 39
      makeLcCard("lc4a", "Part 4", 35), // stops at 30
    ];

    const lcRes = assembleListeningFromCards(lcCards as any);
    assert.equal(lcRes.countsByPart.PART_1, 6);
    assert.equal(lcRes.countsByPart.PART_2, 25);
    assert.equal(lcRes.countsByPart.PART_3, 39);
    assert.equal(lcRes.countsByPart.PART_4, 30);
    assert.equal(lcRes.questions.length, 100);
    assert.equal(lcRes.shortages.length, 0);

    const makeRcCard = (id: string, category: "part5" | "part6" | "part7", count: number) => ({
      id,
      category,
      title: `${category} ${id}`,
      totalQuestions: count,
      passageText: category === "part5" ? undefined : `Passage for ${id}`,
      sampleQuestions: Array.from({ length: count }, (_, idx) => ({
        questionNum: String(idx + 1),
        question: `${id} Q${idx + 1}`,
        options: ["A", "B", "C", "D"],
        correctIndex: 0,
      })),
    });

    const rcCards = [
      makeRcCard("r5", "part5", 35),
      makeRcCard("r6a", "part6", 8),
      makeRcCard("r6b", "part6", 16), // takes 8 and stops at 16
      makeRcCard("r7", "part7", 60), // stops at 54
    ];

    const rcRes = assembleReadingFromCards(rcCards as any);
    assert.equal(rcRes.countsByPart.PART_5, 30);
    assert.equal(rcRes.countsByPart.PART_6, 16);
    assert.equal(rcRes.countsByPart.PART_7, 54);
    assert.equal(rcRes.questions.length, 100);

    const fullCheck = validateSevenPartCompleteness([...lcRes.questions, ...rcRes.questions]);
    assert.equal(fullCheck.isAllSevenPresent, true);
    assert.equal(fullCheck.isExactEtsStandard, true);
  });

  it("filters Question Bank strictly to explicit Part 5-7 questions, ignoring Grammar/Vocabulary, and prioritizes difficulty", () => {
    assert.equal(parseExplicitReadingPart("Grammar"), null);
    assert.equal(parseExplicitReadingPart("Vocabulary"), null);
    assert.equal(parseExplicitReadingPart(""), null);
    assert.equal(parseExplicitReadingPart("Part 5"), "PART_5");
    assert.equal(parseExplicitReadingPart("PART_6"), "PART_6");
    assert.equal(parseExplicitReadingPart("Part 7"), "PART_7");

    const qbItems = [
      ...Array.from({ length: 15 }, (_, i) => ({
        id: `g-${i}`,
        part: "Grammar",
        questionText: `Grammar only ${i}`,
        options: [
          { id: "A", text: "A", isCorrect: true },
          { id: "B", text: "B", isCorrect: false },
          { id: "C", text: "C", isCorrect: false },
          { id: "D", text: "D", isCorrect: false },
        ],
        correctAnswer: "A",
        skill: "Reading",
        difficulty: "750-850",
        explanation: "",
        status: "PUBLISHED",
      })),
      ...Array.from({ length: 10 }, (_, i) => ({
        id: `v-${i}`,
        part: "Vocabulary",
        questionText: `Vocab only ${i}`,
        options: [
          { id: "A", text: "A", isCorrect: true },
          { id: "B", text: "B", isCorrect: false },
          { id: "C", text: "C", isCorrect: false },
          { id: "D", text: "D", isCorrect: false },
        ],
        correctAnswer: "A",
        skill: "Reading",
        difficulty: "750-850",
        explanation: "",
        status: "PUBLISHED",
      })),
      ...Array.from({ length: 20 }, (_, i) => ({
        id: `p5-easy-${i}`,
        part: "Part 5",
        questionText: `Easy P5 ${i}`,
        options: [
          { id: "A", text: "A", isCorrect: true },
          { id: "B", text: "B", isCorrect: false },
          { id: "C", text: "C", isCorrect: false },
          { id: "D", text: "D", isCorrect: false },
        ],
        correctAnswer: "A",
        skill: "Reading",
        difficulty: "450-550",
        explanation: "",
        status: "PUBLISHED",
      })),
      ...Array.from({ length: 30 }, (_, i) => ({
        id: `p5-hard-${i}`,
        part: "Part 5",
        questionText: `Hard P5 ${i}`,
        options: [
          { id: "A", text: "A", isCorrect: true },
          { id: "B", text: "B", isCorrect: false },
          { id: "C", text: "C", isCorrect: false },
          { id: "D", text: "D", isCorrect: false },
        ],
        correctAnswer: "A",
        skill: "Reading",
        difficulty: "750-850",
        explanation: "",
        status: "PUBLISHED",
      })),
      ...Array.from({ length: 20 }, (_, i) => ({
        id: `p6-${i}`,
        part: "Part 6",
        questionText: `P6 ${i}`,
        passage: `Passage 6-${Math.floor(i / 4)}`,
        options: [
          { id: "A", text: "A", isCorrect: true },
          { id: "B", text: "B", isCorrect: false },
          { id: "C", text: "C", isCorrect: false },
          { id: "D", text: "D", isCorrect: false },
        ],
        correctAnswer: "A",
        skill: "Reading",
        difficulty: "750-850",
        explanation: "",
        status: "PUBLISHED",
      })),
      ...Array.from({ length: 60 }, (_, i) => ({
        id: `p7-${i}`,
        part: "Part 7",
        questionText: `P7 ${i}`,
        passage: `Passage 7-${Math.floor(i / 3)}`,
        options: [
          { id: "A", text: "A", isCorrect: true },
          { id: "B", text: "B", isCorrect: false },
          { id: "C", text: "C", isCorrect: false },
          { id: "D", text: "D", isCorrect: false },
        ],
        correctAnswer: "A",
        skill: "Reading",
        difficulty: "750-850",
        explanation: "",
        status: "PUBLISHED",
      })),
    ];

    const res = assembleReadingFromQuestionBank(qbItems as any, { difficulty: "Khó" });
    assert.equal(res.countsByPart.PART_5, 30);
    assert.equal(res.countsByPart.PART_6, 16);
    assert.equal(res.countsByPart.PART_7, 54);
    assert.equal(res.questions.length, 100);
    // Ensure zero Grammar/Vocabulary questions leaked in
    assert.equal(res.questions.some((q) => q.questionText.startsWith("Grammar only") || q.questionText.startsWith("Vocab only")), false);
    // Ensure Khó prioritized all 30 Hard P5 questions first
    const p5Texts = res.questions.filter((q) => q.part === "PART_5").map((q) => q.questionText);
    assert.equal(p5Texts.every((t) => t.startsWith("Hard P5")), true);
  });

  it("blocks deleting a question unless a surplus/replacement question exists in that same Part", () => {
    const p1Six = Array.from({ length: 6 }, (_, i) => ({
      questionNum: i + 1,
      part: "PART_1",
      questionText: `P1 Q${i + 1}`,
      options: { A: "A", B: "B", C: "C", D: "D" },
      correctAnswer: "A",
    }));

    // Exactly 6/6 Part 1 questions -> deleting Q1 is blocked until replacement is added
    const blocked = checkDeleteMockQuestionAllowed(p1Six as any, p1Six[0] as any);
    assert.equal(blocked.allowed, false);
    assert.equal(blocked.part, "PART_1");
    assert.equal(blocked.currentCount, 6);
    assert.equal(blocked.targetCount, 6);
    assert.match(blocked.reason || "", /khớp với Part 1/);

    // Add 1 surplus Part 1 question (7/6) -> deleting Q1 is now allowed cleanly
    const p1Seven = [
      ...p1Six,
      {
        questionNum: 1,
        part: "PART_1",
        questionText: "P1 Replacement",
        options: { A: "A", B: "B", C: "C", D: "D" },
        correctAnswer: "B",
      },
    ];
    const allowed = checkDeleteMockQuestionAllowed(p1Seven as any, p1Seven[0] as any);
    assert.equal(allowed.allowed, true);
    assert.equal(allowed.currentCount, 7);
    assert.equal(allowed.targetCount, 6);
  });
});

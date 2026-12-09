import assert from "node:assert/strict";
import { describe, it } from "node:test";
import {
  READING_CSV_TEMPLATE,
  parseReadingCsvText,
  parseReadingJsonForMock,
  parseReadingQuickPasteText,
} from "../../lib/readingImportShared.ts";
import {
  LISTENING_CSV_TEMPLATE,
  parseListeningCsvText,
} from "../../lib/listeningImportShared.ts";
import { assembleReadingFromCards } from "../../lib/mockTestAssembly.ts";

describe("readingImportShared", () => {
  it("parses Reading Admin CSV template across Part 5, Part 6, and Part 7 cleanly", () => {
    const res = parseReadingCsvText(READING_CSV_TEMPLATE, "reading_sample.csv", "AUTO_ALL");
    assert.equal(res.questions.length, 3);
    assert.deepEqual(res.detectedParts, ["PART_5", "PART_6", "PART_7"]);
    assert.equal(res.warnings.length, 0);

    const p5 = res.questions.find((q) => q.part === "PART_5");
    const p6 = res.questions.find((q) => q.part === "PART_6");
    const p7 = res.questions.find((q) => q.part === "PART_7");

    assert.equal(p5?.passage, null);
    assert.ok((p5?.vocabList?.length || 0) >= 1);
    assert.match(p6?.passage || "", /office expansion/);
    assert.match(p7?.passage || "", /Starting June 1/);
  });

  it("parses Reading Admin Quick Paste syntax with [Part X], [Đoạn văn], inline vocab, and validates missing passages", () => {
    const raw = `
[Tiêu đề] ETS 2024 - Reading Practice
[Part 5]
101. The director asked staff to submit the proposal ------- Monday.
(A) by (B) until (C) for (D) at
Đáp án: A
Giải thích: by + mốc thời gian.
Từ vựng: proposal (/prəˈpoʊzl/): đề xuất

[Part 6]
[Đoạn văn]
Thank you for applying for the position. We will [131] ------- your application soon.
[Bản dịch đoạn văn]
Cảm ơn bạn đã ứng tuyển. Chúng tôi sẽ sớm [131] ------- hồ sơ của bạn.
131. Choose the best word for blank [131].
(A) review (B) reviews (C) reviewed (D) reviewing
Đáp án: A
`;
    const res = parseReadingQuickPasteText(raw, "AUTO_ALL");
    assert.equal(res.title, "ETS 2024 - Reading Practice");
    assert.equal(res.questions.length, 2);
    assert.equal(res.warnings.length, 0);

    const q101 = res.questions.find((q) => q.questionNum === 101);
    const q131 = res.questions.find((q) => q.questionNum === 131);
    assert.equal(q101?.part, "PART_5");
    assert.equal(q101?.passage, null);
    assert.equal(q101?.vocabList?.[0]?.word, "proposal");
    assert.equal(q131?.part, "PART_6");
    assert.match(q131?.passage || "", /\[131\]/);
    assert.match(q131?.bilingualPassage || "", /ứng tuyển/);

    // Missing passage warning for Part 7 without [Đoạn văn]
    const invalidP7 = parseReadingQuickPasteText("147. What is this notice about?\n(A) Hiring (B) Sales\nĐáp án: A", "PART_7");
    assert.equal(invalidP7.warnings.length, 1);
  });

  it("imports Reading Admin exported ExerciseCardData array cleanly across Part 5, 6, 7", () => {
    const exportedCards = [
      {
        title: "Test 01 - Part 5",
        category: "part5",
        sampleQuestions: [
          {
            questionNum: "101",
            question: "Employees must wear badges.",
            options: ["A", "B", "C", "D"],
            correctIndex: 0,
            explanation: "Rule.",
          },
        ],
      },
      {
        title: "Test 01 - Part 6",
        category: "part6",
        passageText: "Shared passage [131]...",
        sampleQuestions: [
          {
            questionNum: "131",
            question: "Choose the best word.",
            options: ["go", "goes", "going", "gone"],
            correctIndex: 0,
            explanation: "Base verb.",
          },
          {
            questionNum: "132",
            question: "Choose the best word.",
            options: ["soon", "sooner", "soonest", "fast"],
            correctIndex: 0,
            explanation: "Adverb.",
          },
        ],
      },
    ];

    const res = parseReadingJsonForMock(exportedCards, "reading_cards.json", "AUTO_ALL");
    assert.equal(res.questions.length, 3);
    assert.deepEqual(res.detectedParts, ["PART_5", "PART_6"]);
  });

  it("never falsely deduplicates Part 6 questions sharing generic prompts and identical passage", () => {
    const res = assembleReadingFromCards([
      {
        id: "r6-card",
        title: "Reading Part 6",
        category: "part6",
        status: "published",
        totalQuestions: 4,
        studiedQuestions: 0,
        correctAnswers: 0,
        wrongAnswers: 0,
        passageText: "Dear Customer, please see [131]-[134] below.",
        vocabList: [{ word: "customer", pos: "n", level: "A2", ipa: "", meaning: "khách hàng" }],
        sampleQuestions: [131, 132, 133, 134].map((num, idx) => ({
          questionNum: String(num),
          question: "Choose the best answer to fill in the blank.",
          options: [`optA_${idx}`, `optB_${idx}`, `optC_${idx}`, `optD_${idx}`],
          correctIndex: 0,
          explanation: `Exp ${num}`,
        })),
      },
    ] as any);

    assert.equal(res.countsByPart.PART_6, 4);
    assert.equal(res.questions.length, 4);
    assert.ok((res.questions[0].vocabList?.length || 0) >= 1);
  });

  it("never cross-contaminates Listening CSV and Reading CSV when auto-parsing", () => {
    const readingOnListeningCsv = parseReadingCsvText(
      LISTENING_CSV_TEMPLATE,
      "listening_template.csv",
      "AUTO_ALL"
    );
    assert.equal(readingOnListeningCsv.questions.length, 0);

    const listeningOnReadingCsv = parseListeningCsvText(
      READING_CSV_TEMPLATE,
      "reading_template.csv",
      "AUTO_ALL"
    );
    assert.equal(listeningOnReadingCsv.questions.length, 0);
  });
});

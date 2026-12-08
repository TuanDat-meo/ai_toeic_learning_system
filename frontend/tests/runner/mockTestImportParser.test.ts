import assert from "node:assert/strict";
import { describe, it } from "node:test";
import {
  PART_TARGET_COUNTS,
  deduplicateMockQuestions,
  normalizeMockMediaUrl,
  parseJsonSevenParts,
  parseRawTextSevenParts,
} from "../../lib/mockTestImportParser.ts";

describe("mockTestImportParser", () => {
  it("parses exact 200 questions when JSON includes both audioContentUnits and part1..part4 without doubling Listening", () => {
    const part1 = Array.from({ length: 6 }, (_, i) => ({
      questionNumber: 1 + i,
      questionText: `Photo ${1 + i}`,
      options: ["A", "B", "C", "D"],
      correctAnswer: "A",
    }));
    const part2 = Array.from({ length: 25 }, (_, i) => ({
      questionNumber: 7 + i,
      questionText: `QR ${7 + i}`,
      options: ["A", "B", "C"],
      correctAnswer: "B",
    }));
    const part3 = Array.from({ length: 39 }, (_, i) => ({
      questionNumber: 32 + i,
      questionText: `Conv ${32 + i}`,
      options: ["A", "B", "C", "D"],
      correctAnswer: "C",
    }));
    const part4 = Array.from({ length: 30 }, (_, i) => ({
      questionNumber: 71 + i,
      questionText: `Talk ${71 + i}`,
      options: ["A", "B", "C", "D"],
      correctAnswer: "D",
    }));

    // Mirrors ETS_2024_Test_08_Chi_Tiet.json structure where audioContentUnits
    // repeats all 100 listening items AND carries audioUrl/imageUrl metadata.
    const audioContentUnits = [
      ...part1.map((q) => ({
        unitId: `P1_Q${q.questionNumber}`,
        partNumber: 1,
        questionRange: `${q.questionNumber}`,
        audioUrl: `/audio/test08/q${q.questionNumber}.mp3`,
        imageUrl: `/images/test08/q${q.questionNumber}.jpg`,
        questions: [q],
      })),
      ...part2.map((q) => ({
        unitId: `P2_Q${q.questionNumber}`,
        partNumber: 2,
        questionRange: `${q.questionNumber}`,
        audioUrl: `/audio/test08/q${q.questionNumber}.mp3`,
        questions: [q],
      })),
      ...part3.map((q) => ({
        unitId: `P3_Q${q.questionNumber}`,
        partNumber: 3,
        questionRange: `${q.questionNumber}`,
        audioUrl: `/audio/test08/q${q.questionNumber}.mp3`,
        questions: [q],
      })),
      ...part4.map((q) => ({
        unitId: `P4_Q${q.questionNumber}`,
        partNumber: 4,
        questionRange: `${q.questionNumber}`,
        audioUrl: `/audio/test08/q${q.questionNumber}.mp3`,
        questions: [q],
      })),
    ];

    const part5 = Array.from({ length: 30 }, (_, i) => ({
      questionNum: 101 + i,
      question: `Grammar ${101 + i}`,
      options: ["optA", "optB", "optC", "optD"],
      correctIndex: 1,
    }));
    const part6 = Array.from({ length: 4 }, (_, g) => ({
      passageText: `Part 6 Passage ${g + 1}`,
      questions: Array.from({ length: 4 }, (_, j) => {
        const num = 131 + g * 4 + j;
        return {
          questionNum: num,
          question: `Blank ${num}`,
          options: ["A", "B", "C", "D"],
          correctIndex: 2,
        };
      }),
    }));
    const part7 = Array.from({ length: 54 }, (_, i) => ({
      questionNum: 147 + i,
      passageText: `Part 7 Passage for ${147 + i}`,
      question: `Reading ${147 + i}`,
      options: ["A", "B", "C", "D"],
      correctIndex: 3,
    }));

    const parsed = parseJsonSevenParts(
      {
        title: "ETS TOEIC 2024 - TEST 08",
        listening: { audioContentUnits, part1, part2, part3, part4 },
        reading: { part5, part6, part7 },
      },
      "ETS_2024_Test_08_Chi_Tiet.json"
    );

    assert.equal(parsed.questions.length, 200);

    const byPart: Record<string, number> = {};
    parsed.questions.forEach((q) => {
      byPart[q.part] = (byPart[q.part] || 0) + 1;
    });

    assert.deepEqual(byPart, PART_TARGET_COUNTS);
    // Verify imageUrl/audioUrl from audioContentUnits enriched Part 1 without duplicating questions
    assert.equal(parsed.questions[0].audioUrl, "/audio/test08/q1.mp3");
    assert.equal(parsed.questions[0].imageUrl, "/images/test08/q1.jpg");
    // Verify Part 6 nested passage propagated to questions
    const q131 = parsed.questions.find((q) => q.questionNum === 131);
    assert.equal(q131?.part, "PART_6");
    assert.equal(q131?.passage, "Part 6 Passage 1");
  });

  it("remaps standalone single-part raw text cleanly to canonical TOEIC numbering", () => {
    const samplePart5 = Array.from({ length: 3 }, (_, idx) => {
      const n = idx + 1;
      return [
        `${n}. The report was reviewed carefully by the team.`,
        `(A) review (B) reviewed (C) reviewing (D) reviews`,
        `Đáp án: B`,
      ].join("\n");
    }).join("\n\n");

    const parsedPart5 = parseRawTextSevenParts(samplePart5, "PART_5");
    assert.equal(parsedPart5.length, 3);
    assert.deepEqual(
      parsedPart5.map((q) => ({ num: q.questionNum, part: q.part })),
      [
        { num: 101, part: "PART_5" },
        { num: 102, part: "PART_5" },
        { num: 103, part: "PART_5" },
      ]
    );
  });

  it("deduplicates duplicate question numbers while preserving non-empty fields", () => {
    const deduped = deduplicateMockQuestions([
      {
        questionNum: 1,
        part: "PART_1",
        questionText: "Look at the picture.",
        options: { A: "A1", B: "B1", C: "C1", D: "D1" },
        correctAnswer: "A",
        audioUrl: null,
        imageUrl: null,
      },
      {
        questionNum: 1,
        part: "PART_1",
        questionText: "Question 1",
        options: { A: "", B: "", C: "", D: "" },
        correctAnswer: "A",
        audioUrl: "/audio/q1.mp3",
        imageUrl: "/images/q1.jpg",
      },
    ]);

    assert.equal(deduped.length, 1);
    assert.equal(deduped[0].questionText, "Look at the picture.");
    assert.equal(deduped[0].audioUrl, "/audio/q1.mp3");
    assert.equal(deduped[0].imageUrl, "/images/q1.jpg");
  });

  it("normalizes Audio_Cat_Tung_Cau audioFile/imageFile URLs and preserves full Listening/Reading richness", () => {
    const sample = {
      testNumber: 8,
      testCode: "ETS_2024_TEST_08",
      title: "ETS TOEIC 2024 - TEST 08",
      listening: {
        part1: [
          {
            questionNumber: 1,
            audioFile: "Audio_Cat_Tung_Cau/Test_08/q1.mp3",
            imageFile: "Audio_Cat_Tung_Cau/Test_08/q1.jpg",
            questionEn: "A woman is watering houseplants.",
            questionVi: "Một phụ nữ đang tưới cây.",
            options: { A: "A", B: "B", C: "C", D: "D" },
            correctAnswer: "D",
            vocabulary: [{ word: "water", ipa: "/water/", meaning: "tưới" }],
          },
        ],
        part3: [
          {
            questionNumber: 62,
            audioFile: "Audio_Cat_Tung_Cau/Test_08/q62_64.mp3",
            imageFile: "Audio_Cat_Tung_Cau/Test_08/g62_64.jpg",
            fullTranscriptEn: "Order I was just looking at the form.",
            fullTranscriptVi: "Đặt hàng tôi vừa xem biểu mẫu.",
            questionEn: "What department do they work in?",
            questionVi: "Họ làm việc ở bộ phận nào?",
            options: { A: "Sales", B: "IT", C: "HR", D: "Legal" },
            correctAnswer: "A",
            vocabulary: [{ word: "department", meaning: "bộ phận" }],
          },
        ],
      },
      reading: {
        part7: [
          {
            questionNumber: 147,
            passageTitle: "Questions 147-148 refer to the following ad.",
            passages: [
              {
                label: "Advertisement",
                text: "Sign up for our reward program.",
                textVi: "Đăng ký chương trình thưởng.",
              },
            ],
            questionEn: "What is the purpose?",
            questionVi: "Mục đích là gì?",
            options: { A: "A", B: "B", C: "C", D: "D" },
            correctAnswer: "C",
            explanation: "Chọn C.",
            steps: [{ title: "Bước 1", desc: "Đọc quảng cáo." }],
            vocabulary: [{ word: "reward", meaning: "phần thưởng" }],
          },
        ],
      },
    };

    const parsed = parseJsonSevenParts(sample, "ETS_2024_Test_08_Chi_Tiet.json");
    const q1 = parsed.questions.find((q) => q.questionNum === 1);
    const q62 = parsed.questions.find((q) => q.questionNum === 62);
    const q147 = parsed.questions.find((q) => q.questionNum === 147);

    assert.equal(q1?.audioUrl, "/ets_2024_lc/test_8/q1.mp3");
    assert.equal(q1?.imageUrl, "/ets_2024_lc/test_8/q1.jpg");
    assert.equal(q1?.vocabList?.length, 1);

    assert.equal(q62?.audioUrl, "/ets_2024_lc/test_8/q62_64.mp3");
    assert.equal(q62?.imageUrl, "/ets_2024_lc/test_8/g62_64.jpg");
    assert.equal(q62?.transcript, "Order I was just looking at the form.");
    assert.equal(q62?.bilingualPassage, "Đặt hàng tôi vừa xem biểu mẫu.");
    assert.equal(q62?.translation, "Họ làm việc ở bộ phận nào?");
    assert.equal(q62?.vocabList?.length, 1);

    assert.match(q147?.passage || "", /\[Questions 147-148 refer to the following ad\.\]/);
    assert.match(q147?.passage || "", /Sign up for our reward program\./);
    assert.match(q147?.bilingualPassage || "", /Đăng ký chương trình thưởng\./);
    assert.match(q147?.explanation || "", /Bước 1: Đọc quảng cáo\./);

    assert.equal(
      normalizeMockMediaUrl("Audio_Cat_Tung_Cau/Test_09/q32_34.mp3", { year: "2024" }),
      "/ets_2024_lc/test_9/q32_34.mp3"
    );
  });

  it("keeps ETS 2022 media in the 2022 asset namespace", () => {
    const parsed = parseJsonSevenParts(
      {
        testNumber: 1,
        testCode: "ETS_2022_TEST_01",
        listening: {
          part1: [
            {
              questionNumber: 1,
              audioFile: "Audio_Cat_Tung_Cau/Test_01/q1.mp3",
              imageFile: "Audio_Cat_Tung_Cau/Test_01/q1.jpg",
              questionEn: "He is lifting some furniture.",
              options: { A: "A", B: "B", C: "C", D: "D" },
              correctAnswer: "B",
            },
          ],
        },
      },
      "ETS_2022_Test_01_Chi_Tiet.json"
    );

    assert.equal(parsed.questions[0]?.audioUrl, "/ets_2022_lc/test_1/q1.mp3");
    assert.equal(parsed.questions[0]?.imageUrl, "/ets_2022_lc/test_1/q1.jpg");
  });

  it("prioritizes ETS 2022 year and audioContentUnits over conflicting part1 text even when default options.year is 2024", () => {
    const sample = {
      testNumber: 10,
      testCode: "ETS_2022_TEST_10",
      title: "ETS TOEIC 2022 - TEST 10 (BẢN CHI TIẾT ĐẦY ĐỦ 200 CÂU)",
      listening: {
        part1: [
          {
            questionNumber: 1,
            audioFile: "Audio_Cat_Tung_Cau/Test_10/q1.mp3",
            imageFile: "Audio_Cat_Tung_Cau/Test_10/q1.jpg",
            options: {
              A: "The man is bending over a bicycle.",
              B: "A wheel has been propped against bricks.",
              C: "The man is collecting wood.",
              D: "A fence is being installed.",
            },
            correctAnswer: "B",
          },
        ],
        audioContentUnits: [
          {
            unitId: "ETS_2022_T10_P1_Q01",
            year: 2022,
            testNumber: 10,
            partNumber: 1,
            audioFile: "Audio_Cat_Tung_Cau/Test_10/q1.mp3",
            imageFile: "Audio_Cat_Tung_Cau/Test_10/q1.jpg",
            transcriptEn:
              "(A) A woman is hanging a mirror on an office wall. (B) A woman is arranging books on a wooden display shelf.",
            questions: [
              {
                questionNumber: 1,
                options: {
                  A: "A woman is hanging a mirror on an office wall.",
                  B: "A woman is arranging books on a wooden display shelf.",
                  C: "A woman is sweeping a bookstore entryway.",
                  D: "A woman is turning off an overhead lamp.",
                },
                correctAnswer: "B",
              },
            ],
          },
        ],
      },
    };

    const parsed = parseJsonSevenParts(sample, "ETS_2022_Test_10_Chi_Tiet.json", "ALL", {
      year: "2024",
      testNumber: 1,
    });
    assert.equal(parsed.questions.length, 1);
    assert.equal(parsed.questions[0].audioUrl, "/ets_2022_lc/test_10/q1.mp3");
    assert.equal(parsed.questions[0].imageUrl, "/ets_2022_lc/test_10/q1.jpg");
    assert.equal(parsed.questions[0].options.A, "A woman is hanging a mirror on an office wall.");
    assert.match(parsed.questions[0].transcript || "", /A woman is hanging a mirror/);
  });

  it("parses Question Bank flat export JSON with DB id > 200 and out-of-order option objects cleanly", () => {
    const qbExport = [
      {
        id: "10752",
        part: "PART_5",
        questionText: "All employees must submit expense forms ------- Friday.",
        options: [
          { id: "D", text: "since" },
          { id: "A", text: "by" },
          { id: "C", text: "at" },
          { id: "B", text: "until" },
        ],
        correctAnswer: "A",
      },
    ];
    const parsed = parseJsonSevenParts(qbExport, "qb_export.json");
    assert.equal(parsed.questions.length, 1);
    assert.equal(parsed.questions[0].part, "PART_5");
    assert.equal(parsed.questions[0].questionNum, 101);
    assert.equal(parsed.questions[0].options.A, "by");
    assert.equal(parsed.questions[0].options.D, "since");
  });
});

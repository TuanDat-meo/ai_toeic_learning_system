import assert from "node:assert/strict";
import { describe, it } from "node:test";
import {
  LISTENING_CSV_TEMPLATE,
  LISTENING_SAMPLE_JSON,
  buildListeningDraftQuestionsFromUploadedMedia,
  convertListeningRowsToMockQuestions,
  mergeAiDictationIntoMockQuestion,
  mockQuestionToDictationInput,
  parseListeningCsvText,
  parseListeningJsonForMock,
  parseListeningQuickPasteForMock,
} from "../../lib/listeningImportShared.ts";
import {
  buildFastAudioProbeUrl,
  compareHeardAudioWithQuestionContent,
  computeListeningLongAudioGroups,
  evaluatePart1SubjectExpectation,
  isListeningTranscriptMismatchedWithOptions,
  matchUploadedMediaForListeningQuestion,
  shouldPreserveImportedAnswerKey,
  summarizeListeningAuditMap,
} from "../../lib/listeningParsingCore.ts";

describe("listeningImportShared", () => {
  it("parses Listening Admin CSV template across Part 1 and Part 2 cleanly", () => {
    const res = parseListeningCsvText(LISTENING_CSV_TEMPLATE, "ets2024_lc.csv", "AUTO_ALL");
    assert.equal(res.questions.length, 2);
    assert.deepEqual(res.detectedParts, ["PART_1", "PART_2"]);
    assert.equal(res.warnings.length, 0);

    const p1 = res.questions.find((q) => q.part === "PART_1");
    const p2 = res.questions.find((q) => q.part === "PART_2");
    assert.equal(p1?.audioUrl, "/ets_2024_lc/test_1/q1.mp3");
    assert.equal(p1?.imageUrl, "/ets_2024_lc/test_1/q1.jpg");
    assert.equal(p2?.correctAnswer, "B");
    assert.match(p2?.trapNote || "", /đồng âm/i);
  });

  it("parses Listening Admin JSON Dictation card arrays cleanly and preserves media", () => {
    const res = parseListeningJsonForMock(LISTENING_SAMPLE_JSON, "listening_admin.json", "AUTO_ALL");
    assert.equal(res.questions.length, 1);
    assert.deepEqual(res.detectedParts, ["PART_1"]);
    assert.equal(res.questions[0].audioUrl, "/ets_2024_lc/test_1/q1.mp3");
    assert.equal(res.questions[0].imageUrl, "/ets_2024_lc/test_1/q1.jpg");
    assert.equal(res.questions[0].correctAnswer, "A");
  });

  it("remaps single-part Listening files (e.g., Part 2 numbered 1..2) to canonical Q7..Q8", () => {
    const rows = [
      {
        part: "Part 2",
        question: "Where is the meeting room?",
        optionA: "On the second floor.",
        optionB: "At 3 PM.",
        optionC: "Yes, I did.",
        correctAnswer: "A",
      },
      {
        part: "Part 2",
        question: "Who left the package here?",
        optionA: "Tomorrow morning.",
        optionB: "The delivery driver.",
        optionC: "On the desk.",
        correctAnswer: "B",
      },
    ];
    const res = convertListeningRowsToMockQuestions(rows, "PART_2", { title: "Test 01 Part 2" });
    assert.equal(res.questions.length, 2);
    assert.deepEqual(res.detectedParts, ["PART_2"]);
    assert.equal(res.questions[0].questionNum, 7);
    assert.equal(res.questions[1].questionNum, 8);
  });

  it("parses Listening Quick Paste TSV copied from Excel/Sheets into Part 1-4 questions", () => {
    const tsv = [
      "part\tquestion\toptionA\toptionB\toptionC\toptionD\tcorrectAnswer\texplanation\ttranscript",
      "Part 1\tLook at the photo.\tShe is typing.\tShe is running.\tShe is sleeping.\tShe is eating.\tA\tMô tả hành động gõ máy\tShe is typing.",
      "Part 3\tWhat are the speakers discussing?\tA budget\tA trip\tA merger\tA schedule\tC\tThảo luận sáp nhập\tLet's review the merger plan.",
    ].join("\n");

    const res = parseListeningQuickPasteForMock(tsv, "AUTO_ALL");
    assert.equal(res.questions.length, 2);
    assert.deepEqual(res.detectedParts, ["PART_1", "PART_3"]);
    assert.equal(res.questions[1].part, "PART_3");
    assert.equal(res.questions[1].correctAnswer, "C");
  });

  it("builds draft Part 1-4 questions from uploaded MP3 and photo filenames", () => {
    const media = [
      { fileName: "q1.mp3", url: "/media/test_1/q1.mp3", mediaType: "audio" as const, sizeBytes: 100 },
      { fileName: "q1.jpg", url: "/media/test_1/q1.jpg", mediaType: "image" as const, sizeBytes: 100 },
      { fileName: "q7.mp3", url: "/media/test_1/q7.mp3", mediaType: "audio" as const, sizeBytes: 100 },
      { fileName: "c1.mp3", url: "/media/test_1/c1.mp3", mediaType: "audio" as const, sizeBytes: 100 },
      { fileName: "talk1.mp3", url: "/media/test_1/talk1.mp3", mediaType: "audio" as const, sizeBytes: 100 },
    ];
    const drafts = buildListeningDraftQuestionsFromUploadedMedia(media, "AUTO_ALL");
    assert.equal(drafts.length, 8);

    const q1 = drafts.find((d) => d.questionNum === 1);
    const q7 = drafts.find((d) => d.questionNum === 7);
    const p3 = drafts.filter((d) => d.part === "PART_3");
    const p4 = drafts.filter((d) => d.part === "PART_4");

    assert.equal(q1?.part, "PART_1");
    assert.equal(q1?.imageUrl, "/media/test_1/q1.jpg");
    assert.equal(q7?.part, "PART_2");
    assert.equal("D" in (q7?.options || {}), false);
    assert.deepEqual(p3.map((q) => q.questionNum), [32, 33, 34]);
    assert.deepEqual(p4.map((q) => q.questionNum), [71, 72, 73]);
  });

  it("converts MockTest question to DictationQuestion and merges AI output while omitting Part 2 option D", () => {
    const mockP2 = {
      questionNum: 8,
      part: "PART_2",
      questionText: "Question 8",
      audioUrl: "/media/test_1/q8.mp3",
      imageUrl: null,
      options: { A: "", B: "", C: "" },
      correctAnswer: "A",
      explanation: "",
    };

    const dictation = mockQuestionToDictationInput(mockP2, 7);
    assert.equal(dictation.part, "Part 2");
    assert.equal(dictation.question, "");

    const merged = mergeAiDictationIntoMockQuestion(
      mockP2,
      {
        ...dictation,
        question: "When is the deadline?",
        fullTranscript: "When is the deadline? (A) Yesterday. (B) Next Friday. (C) At the office.",
        vietnameseTranslation: "Hạn chót là khi nào?",
        options: { A: "Yesterday.", B: "Next Friday.", C: "At the office.", D: "Should be dropped" },
        correctAnswer: "B",
        explanation: "Câu hỏi When hỏi thời gian -> Next Friday.",
        trapNote: "Bẫy thì quá khứ",
      },
      "PART_2"
    );

    assert.equal(merged.part, "PART_2");
    assert.equal(merged.correctAnswer, "B");
    assert.equal(merged.options.B, "Next Friday.");
    assert.equal("D" in merged.options, false);
    assert.equal(merged.transcript, "When is the deadline? (A) Yesterday. (B) Next Friday. (C) At the office.");
    assert.equal(merged.trapNote, "Bẫy thì quá khứ");
  });

  it("detects when Listening transcript contradicts options A-D so AI forces audio re-transcription", () => {
    const mismatched = isListeningTranscriptMismatchedWithOptions(
      "(A) A woman is hanging a mirror on an office wall. (B) A woman is arranging books on a wooden display shelf.",
      {
        A: "The man is bending over a bicycle.",
        B: "A wheel has been propped against bricks.",
        C: "The man is collecting wood.",
        D: "A fence is being installed.",
      }
    );
    const matched = isListeningTranscriptMismatchedWithOptions(
      "(A) A woman is hanging a mirror on an office wall. (B) A woman is arranging books on a wooden display shelf.",
      {
        A: "A woman is hanging a mirror on an office wall.",
        B: "A woman is arranging books on a wooden display shelf.",
        C: "A woman is sweeping a bookstore entryway.",
        D: "A woman is turning off an overhead lamp.",
      }
    );

    assert.equal(mismatched, true);
    assert.equal(matched, false);
  });

  it("matches uploaded media accurately without test-number collisions or subset leakage", () => {
    const media = [
      { fileName: "ets_2022_test_09_q1.jpg", url: "/ets_2022_lc/test_9/q1.jpg", mediaType: "image" as const },
      { fileName: "q1.mp3", url: "/ets_2022_lc/test_9/q1.mp3", mediaType: "audio" as const },
      { fileName: "p2_q1.mp3", url: "/ets_2022_lc/test_9/p2_q1.mp3", mediaType: "audio" as const },
      { fileName: "c2.mp3", url: "/ets_2022_lc/test_9/c2.mp3", mediaType: "audio" as const },
      { fileName: "test9_g62_64.png", url: "/ets_2022_lc/test_9/g62_64.png", mediaType: "image" as const },
      { fileName: "talk1.mp3", url: "/ets_2022_lc/test_9/talk1.mp3", mediaType: "audio" as const },
    ];

    // Q1 matches ets_2022_test_09_q1.jpg cleanly and NOT as Q9
    assert.deepEqual(
      matchUploadedMediaForListeningQuestion(1, "Part 1", media),
      { audioUrl: "/ets_2022_lc/test_9/q1.mp3", imageUrl: "/ets_2022_lc/test_9/q1.jpg" }
    );
    assert.deepEqual(
      matchUploadedMediaForListeningQuestion(9, "Part 2", media),
      { audioUrl: undefined, imageUrl: undefined }
    );

    // Part 2 local p2_q1.mp3 -> Q7
    assert.deepEqual(
      matchUploadedMediaForListeningQuestion(7, "Part 2", media),
      { audioUrl: "/ets_2022_lc/test_9/p2_q1.mp3", imageUrl: undefined }
    );

    // Part 3 c2.mp3 -> Q35..37; graphic range g62_64.png -> Q62..64
    assert.equal(
      matchUploadedMediaForListeningQuestion(36, "Part 3", media).audioUrl,
      "/ets_2022_lc/test_9/c2.mp3"
    );
    assert.equal(
      matchUploadedMediaForListeningQuestion(63, "Part 3", media).imageUrl,
      "/ets_2022_lc/test_9/g62_64.png"
    );

    // Part 4 talk1.mp3 -> Q71..73; unrelated subset audio doesn't clamp into Q74
    assert.equal(
      matchUploadedMediaForListeningQuestion(72, "Part 4", media).audioUrl,
      "/ets_2022_lc/test_9/talk1.mp3"
    );
    assert.equal(
      matchUploadedMediaForListeningQuestion(74, "Part 4", media, "/long.mp3#t=10,20").audioUrl,
      "/long.mp3#t=10,20"
    );
  });

  it("plans 54 shared audio slice groups across 100 Listening questions (3-question groups for Part 3 & Part 4)", () => {
    const items = Array.from({ length: 100 }, (_, i) => ({ questionNum: i + 1 }));
    const plan = computeListeningLongAudioGroups(items);
    assert.equal(plan.totalSlices, 54);
    assert.equal(plan.groupIndexPerItem.length, 100);
    // Part 1 Q1..Q6 distinct
    assert.notEqual(plan.groupIndexPerItem[0], plan.groupIndexPerItem[1]);
    // Part 3 Q32..Q34 (indices 31..33) share one slice
    assert.equal(plan.groupIndexPerItem[31], plan.groupIndexPerItem[32]);
    assert.equal(plan.groupIndexPerItem[32], plan.groupIndexPerItem[33]);
    assert.notEqual(plan.groupIndexPerItem[33], plan.groupIndexPerItem[34]);
    // Part 4 Q71..Q73 (indices 70..72) share one slice
    assert.equal(plan.groupIndexPerItem[70], plan.groupIndexPerItem[71]);
    assert.equal(plan.groupIndexPerItem[71], plan.groupIndexPerItem[72]);
  });

  it("compares Whisper-heard audio against imported Part 1-4 content to detect matched vs mismatched tracks", () => {
    const p1Match = compareHeardAudioWithQuestionContent({
      part: "Part 1",
      heardTranscript:
        "(A) A woman is hanging a painting on an office wall. (B) A woman is plugging a printer into an outlet.",
      options: {
        A: "A woman is hanging a painting on an office wall.",
        B: "A woman is plugging a printer into an electrical outlet.",
        C: "A woman is organizing folders in an open filing drawer.",
        D: "A woman is shredding documents.",
      },
    });
    assert.equal(p1Match.status, "matched");

    const p1Mismatch = compareHeardAudioWithQuestionContent({
      part: "Part 1",
      heardTranscript:
        "Number one. (A) A man in an apron is slicing bread on a cutting board in a bakery kitchen.",
      importedTranscript:
        "(A) A woman is hanging a painting on an office wall. (C) A woman is organizing folders in an open filing drawer.",
      options: {
        A: "A woman is hanging a painting on an office wall.",
        B: "A woman is plugging a printer into an electrical outlet.",
        C: "A woman is organizing folders in an open filing drawer.",
        D: "A woman is shredding documents.",
      },
    });
    assert.equal(p1Mismatch.status, "mismatch");

    const p3Match = compareHeardAudioWithQuestionContent({
      part: "Part 3",
      heardTranscript:
        "Hello Ms. Alvarez, the quarterly budget spreadsheet for our marketing campaign needs updating before Tuesday.",
      importedTranscript:
        "M: Hello Ms. Alvarez, the quarterly budget spreadsheet for the marketing campaign needs updating before Tuesday.",
      questionText: "What are the speakers discussing?",
    });
    assert.equal(p3Match.status, "matched");

    const p4MissingRef = compareHeardAudioWithQuestionContent({
      part: "Part 4",
      heardTranscript: "Attention passengers, the train to Osaka will depart from platform three.",
      importedTranscript: "",
      questionText: "Question 71",
    });
    assert.equal(p4MissingRef.status, "missing_reference");
  });

  it("preserves verified imported answer keys (e.g. A stays A) and detects Part 1 single-subject image mismatch expectations", () => {
    // 1. Imported ETS Part 3 with options A-D, key A, and autoDetectAnswer: false -> must preserve
    assert.equal(
      shouldPreserveImportedAnswerKey({
        part: "Part 3",
        options: { A: "First option", B: "Second option", C: "Third option", D: "Fourth option" },
        correctAnswer: "A",
        autoDetectAnswer: false,
      }),
      true
    );

    // 2. Imported Part 2 with key A + existing explanation -> preserve even if autoDetectAnswer omitted/true
    assert.equal(
      shouldPreserveImportedAnswerKey({
        part: "Part 2",
        options: { A: "By Friday.", B: "In the conference room.", C: "No, thanks." },
        correctAnswer: "A",
        autoDetectAnswer: true,
        existingExplanation: "Đáp án đúng là A vì trả lời đúng mốc thời gian.",
      }),
      true
    );

    // 3. Empty/missing options MP3 draft -> allow solver to auto-detect
    assert.equal(
      shouldPreserveImportedAnswerKey({
        part: "Part 2",
        options: { A: "", B: "", C: "" },
        correctAnswer: "A",
        autoDetectAnswer: true,
      }),
      false
    );

    // 4. Explicit forceRedetectAnswer -> allow re-detection
    assert.equal(
      shouldPreserveImportedAnswerKey({
        part: "Part 3",
        options: { A: "One", B: "Two", C: "Three", D: "Four" },
        correctAnswer: "A",
        forceRedetectAnswer: true,
        existingExplanation: "Old explanation",
      }),
      false
    );

    // 5. Part 1 all-woman options (like Test 09 Q1) expect woman-only image
    const test09Q1Subj = evaluatePart1SubjectExpectation([
      "A woman is hanging a painting on an office wall.",
      "A woman is plugging a printer into an electrical outlet.",
      "A woman is organizing folders in an open filing drawer.",
      "A woman is shredding documents in an electric machine.",
    ]);
    assert.equal(test09Q1Subj.expectsWomanOnly, true);
    assert.equal(test09Q1Subj.expectsManOnly, false);
    assert.equal(test09Q1Subj.allRequirePeople, true);
    assert.equal(test09Q1Subj.majorityRequirePeople, true);
    assert.equal(test09Q1Subj.noOptionsMentionPeople, false);

    // 6. Mixed subjects (3/4 mention people) -> majorityRequirePeople catches empty scenery photos
    const mixedSubj = evaluatePart1SubjectExpectation([
      "A man is holding a briefcase.",
      "A woman is wiping a counter.",
      "People are boarding a bus.",
      "Some boxes are stacked on a shelf.",
    ]);
    assert.equal(mixedSubj.expectsWomanOnly, false);
    assert.equal(mixedSubj.expectsManOnly, false);
    assert.equal(mixedSubj.allRequirePeople, false);
    assert.equal(mixedSubj.majorityRequirePeople, true);
    assert.equal(mixedSubj.noOptionsMentionPeople, false);

    // 7. Pure objects / scenery options -> noOptionsMentionPeople catches people-focused photos
    const scenerySubj = evaluatePart1SubjectExpectation([
      "Some chairs have been arranged around a table.",
      "A lamp has been placed beside the window.",
      "Several paintings are hanging on the wall.",
      "Curtains have been drawn across the glass door.",
    ]);
    assert.equal(scenerySubj.majorityRequirePeople, false);
    assert.equal(scenerySubj.noOptionsMentionPeople, true);
  });

  it("builds fast capped audio probe URLs (#t=0,14) and summarizes 4-pillar Listening AI audit cleanly", () => {
    assert.equal(
      buildFastAudioProbeUrl("/ets_2022_lc/test_9/q32_34.mp3", 14),
      "/ets_2022_lc/test_9/q32_34.mp3#t=0,14"
    );
    assert.equal(
      buildFastAudioProbeUrl("/ets_2022_lc/test_9/long.mp3#t=120,210", 14),
      "/ets_2022_lc/test_9/long.mp3#t=120,134"
    );
    assert.equal(
      buildFastAudioProbeUrl("/ets_2022_lc/test_9/short.mp3#t=10,18", 14),
      "/ets_2022_lc/test_9/short.mp3#t=10,18"
    );

    const summary = summarizeListeningAuditMap({
      "1_PART_1": {
        audioStatus: "repaired",
        imageStatus: "swapped_fixed",
        imageConfidencePercent: 78,
        contentStatus: "matched",
        answerStatus: "verified",
      },
      "2_PART_1": {
        audioStatus: "matched",
        imageStatus: "mismatch",
        imageConfidencePercent: 28,
        contentStatus: "matched",
        answerStatus: "needs_review",
      },
      "32_PART_3": {
        audioStatus: "matched",
        audioSimilarityPercent: 82,
        imageStatus: "na",
        contentStatus: "matched",
        answerStatus: "verified",
      },
    });
    assert.deepEqual(summary, {
      totalTested: 3,
      audioMatchedCount: 3,
      imageExpectedCount: 2,
      imageMatchedCount: 1,
      contentMatchedCount: 3,
      answerVerifiedCount: 2,
      issueCount: 1,
    });
  });
});

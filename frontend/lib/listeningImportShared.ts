import type { DictationQuestion } from "../app/admin/content/listening/types.ts";
import type { MockTestImportQuestionInput } from "./api/mockTests.ts";
import type { UploadedMediaItem } from "./api/listening.ts";
import {
  inferRelativeMediaUrlFromLocalPath,
  inferToeicPartByQuestionNumber,
  mapStructuredRowsToQuestions,
  matchUploadedMediaForListeningQuestion,
  parseQuickPastedListeningQuestions,
  resolveQuestionPart,
} from "./listeningParsingCore.ts";
import { normalizeCsvHeader, parseCsvRows } from "./readingImportShared.ts";
import {
  PART_NUMBER_RANGES,
  applyScopeFilterAndRemap,
  deduplicateMockQuestions,
  displayPartLabel,
  extractYearAndTestFromText,
  normalizeMockMediaUrl,
  parseJsonSevenParts,
  parseRawTextSevenParts,
  resolveCanonicalPart,
  type MockImportPartKey,
  type ParsedMockQuestion,
} from "./mockTestImportParser.ts";

export type ListeningPartTargetScope =
  | "AUTO_ALL"
  | "PART_1"
  | "PART_2"
  | "PART_3"
  | "PART_4";

export interface ListeningParseOutcome {
  title?: string;
  detectedParts: MockImportPartKey[];
  questions: MockTestImportQuestionInput[];
  warnings: string[];
}

export const LISTENING_CSV_TEMPLATE =
  "recordType,unitType,title,part,testNumber,year,targetLevel,audioUrl,imageUrl,question,transcript,vietnameseTranslation,optionA,optionB,optionC,optionD,correctAnswer,explanation,trapNote\n" +
  '"DICTATION","","ETS 2024 - Test 1 - Part 1","Part 1","1","2024","","/ets_2024_lc/test_1/q1.mp3","/ets_2024_lc/test_1/q1.jpg","","She\'s eating in a picnic area.","Cô ấy đang ăn ở một khu vực dã ngoại.","She\'s eating in a picnic area.","She\'s waiting in line at a food truck.","She\'s wiping off a bench.","She\'s throwing away a plate.","A","Người phụ nữ đang ngồi ăn đồ ăn tại bàn đá ngoài trời.","Bẫy danh từ liên quan"\n' +
  '"DICTATION","","ETS 2024 - Test 1 - Part 2","Part 2","1","2024","","/ets_2024_lc/test_1/q7.mp3","","How old is this building?","How old is this building? (A) To ship some materials. (B) About 10 years old. (C) Company offices I think.","Tòa nhà này bao nhiêu tuổi?","To ship some materials.","About 10 years old.","Company offices I think.","","B","Câu hỏi How old hỏi tuổi thọ công trình -> About 10 years old.","Bẫy từ đồng âm"';

export const LISTENING_SAMPLE_JSON = [
  {
    recordType: "DICTATION",
    title: "ETS 2024 - Test 1 - Part 1",
    part: "Part 1",
    testNumber: 1,
    year: "2024",
    totalQuestions: 1,
    audioUrl: "/ets_2024_lc/test_1/q1.mp3",
    transcript: "She's eating in a picnic area.",
    vietnameseTranslation: "Cô ấy đang ăn ở một khu vực dã ngoại.",
    questions: [
      {
        id: 1,
        part: "Part 1",
        audioUrl: "/ets_2024_lc/test_1/q1.mp3",
        imageUrl: "/ets_2024_lc/test_1/q1.jpg",
        fullTranscript: "She's eating in a picnic area.",
        vietnameseTranslation: "Cô ấy đang ăn ở một khu vực dã ngoại.",
        options: {
          A: "She's eating in a picnic area.",
          B: "She's waiting in line at a food truck.",
          C: "She's wiping off a bench.",
          D: "She's throwing away a plate.",
        },
        correctAnswer: "A",
        explanation: "Người phụ nữ đang ngồi ăn tại bàn đá dã ngoại ngoài trời.",
        trapNote: "Bẫy danh từ liên quan: food truck không xuất hiện trong tranh.",
      },
    ],
  },
];

function toListeningDefaultPart(
  preferredScope: ListeningPartTargetScope
): DictationQuestion["part"] | "ALL" {
  if (preferredScope === "PART_1") return "Part 1";
  if (preferredScope === "PART_2") return "Part 2";
  if (preferredScope === "PART_3") return "Part 3";
  if (preferredScope === "PART_4") return "Part 4";
  return "ALL";
}

function toCanonicalListeningPart(
  part: DictationQuestion["part"] | string | undefined,
  questionNum: number
): MockImportPartKey {
  const canon = resolveCanonicalPart(part, questionNum);
  if (
    canon === "PART_1" ||
    canon === "PART_2" ||
    canon === "PART_3" ||
    canon === "PART_4"
  ) {
    return canon;
  }
  if (questionNum <= 6) return "PART_1";
  if (questionNum <= 31) return "PART_2";
  if (questionNum <= 70) return "PART_3";
  return "PART_4";
}

function finalizeListeningQuestions(
  rawList: ParsedMockQuestion[],
  preferredScope: ListeningPartTargetScope
): ListeningParseOutcome {
  const listeningOnly = rawList.filter((q) => {
    const p = resolveCanonicalPart(q.part, q.questionNum);
    return p === "PART_1" || p === "PART_2" || p === "PART_3" || p === "PART_4";
  });

  const scoped = applyScopeFilterAndRemap(
    listeningOnly,
    preferredScope === "AUTO_ALL" ? "ALL" : preferredScope
  );

  // If user chose a single part (e.g., PART_2) but numbering came in 1..25 while part field wasn't remapped yet
  const finalQuestions = deduplicateMockQuestions(
    scoped.map((q) => ({
      ...q,
      part: resolveCanonicalPart(q.part, q.questionNum),
    }))
  );

  const detectedParts = Array.from(
    new Set(finalQuestions.map((q) => resolveCanonicalPart(q.part, q.questionNum)))
  ).filter(
    (p): p is MockImportPartKey =>
      p === "PART_1" || p === "PART_2" || p === "PART_3" || p === "PART_4"
  );

  const warnings: string[] = [];
  if (
    preferredScope !== "AUTO_ALL" &&
    listeningOnly.length > 0 &&
    finalQuestions.length === 0
  ) {
    warnings.push(
      `File không chứa câu hỏi thuộc ${displayPartLabel(preferredScope)}.`
    );
  }

  return {
    detectedParts,
    questions: finalQuestions,
    warnings,
  };
}

function dictationToParsedMockQuestion(
  q: DictationQuestion,
  idx: number,
  preferredScope: ListeningPartTargetScope,
  fallbackMeta?: { year?: string; testNumber?: number; folderSlug?: string; fallbackAudio?: string }
): ParsedMockQuestion {
  const canonPart =
    preferredScope !== "AUTO_ALL"
      ? preferredScope
      : toCanonicalListeningPart(q.part, q.id || idx + 1);
  const spec = PART_NUMBER_RANGES[canonPart];
  const rawNum = Number(q.id) || idx + 1;
  const questionNum =
    rawNum >= spec.start && rawNum <= spec.end
      ? rawNum
      : preferredScope !== "AUTO_ALL"
      ? spec.start + idx
      : rawNum;

  const year = fallbackMeta?.year || "2024";
  const testNumber = fallbackMeta?.testNumber || 1;
  const rawAudio = q.audioUrl || fallbackMeta?.fallbackAudio || "";
  const inferred =
    rawAudio && !rawAudio.startsWith("/") && !/^https?:\/\//i.test(rawAudio)
      ? inferRelativeMediaUrlFromLocalPath(
          rawAudio,
          year,
          testNumber,
          fallbackMeta?.folderSlug
        )
      : {};
  const audioUrl =
    normalizeMockMediaUrl(inferred.audioUrl || rawAudio, {
      year,
      testNumber,
      folderSlug: fallbackMeta?.folderSlug,
    }) || null;
  let imageUrl =
    normalizeMockMediaUrl(q.imageUrl || inferred.imageUrl, {
      year,
      testNumber,
      folderSlug: fallbackMeta?.folderSlug,
    }) || null;
  if (canonPart === "PART_1" && !imageUrl && audioUrl) {
    imageUrl = audioUrl.replace(/\.(mp3|wav|ogg|m4a)(#.*)?$/i, ".jpg");
  }

  return {
    questionNum,
    part: canonPart,
    questionText:
      q.question?.trim() ||
      q.fullTranscript?.trim() ||
      `Question ${questionNum}`,
    audioUrl,
    imageUrl,
    options: {
      A: q.options?.A || "",
      B: q.options?.B || "",
      C: q.options?.C || "",
      D: q.options?.D || "",
    },
    optionTranslations: q.optionTranslations || null,
    correctAnswer: (q.correctAnswer || "A").toUpperCase(),
    explanation: q.explanation || "",
    transcript: q.fullTranscript || null,
    translation: q.vietnameseTranslation || null,
    trapNote: q.trapNote || null,
    vocabList: (q.vocabList as unknown as Record<string, unknown>[]) || [],
  };
}

/**
 * Chuyển các dòng bảng (Excel .xlsx hoặc CSV) chuẩn Listening Admin sang câu hỏi Mock Test Part 1-4.
 */
export function convertListeningRowsToMockQuestions(
  rows: Array<Record<string, unknown>>,
  preferredScope: ListeningPartTargetScope = "AUTO_ALL",
  mediaCtx?: { year?: string; testNumber?: number; folderSlug?: string; title?: string }
): ListeningParseOutcome {
  if (!Array.isArray(rows) || rows.length === 0) {
    return { title: mediaCtx?.title, detectedParts: [], questions: [], warnings: [] };
  }
  const defaultPart = toListeningDefaultPart(preferredScope);
  const mapped = mapStructuredRowsToQuestions(rows, defaultPart, true);

  const parsed: ParsedMockQuestion[] = mapped.map((q, idx) => {
    const rawRow = rows[idx] || {};
    const rawQNum = Number(
      rawRow.questionNumber ??
        rawRow.questionNum ??
        rawRow.cauSo ??
        rawRow.cau ??
        rawRow.id ??
        0
    );
    const resolvedPart =
      preferredScope !== "AUTO_ALL"
        ? preferredScope
        : toCanonicalListeningPart(q.part, rawQNum || idx + 1);
    const base = dictationToParsedMockQuestion(
      {
        ...q,
        id: rawQNum > 0 ? rawQNum : idx + 1,
        part: displayPartLabel(resolvedPart) as DictationQuestion["part"],
      },
      idx,
      preferredScope,
      mediaCtx
    );
    return base;
  });

  const outcome = finalizeListeningQuestions(parsed, preferredScope);
  return { ...outcome, title: mediaCtx?.title };
}

/**
 * Đọc file CSV theo đúng cấu trúc cột của Listening Admin (SAMPLE_CSV hoặc CSV xuất từ bảng).
 */
export function parseListeningCsvText(
  csvText: string,
  fileName: string,
  preferredScope: ListeningPartTargetScope = "AUTO_ALL"
): ListeningParseOutcome {
  const rows = parseCsvRows(csvText);
  if (rows.length < 2) {
    return { detectedParts: [], questions: [], warnings: [] };
  }

  const headers = rows[0].map((h) => normalizeCsvHeader(h));
  const findCol = (aliases: string[]): number =>
    headers.findIndex((h) => aliases.includes(h));

  const colPart = findCol(["part", "phanthi", "phan", "partnumber"]);
  const colTitle = findCol(["title", "tieude", "tenbai", "bode"]);
  const colTestNum = findCol(["testnumber", "sode", "test"]);
  const colYear = findCol(["year", "nam"]);
  const colQuestionNum = findCol(["questionnumber", "questionnum", "causo", "stt", "id", "so"]);
  const colQuestion = findCol(["question", "questiontext", "cauhoi", "debaitienganh"]);
  const colTranscript = findCol([
    "transcript",
    "fulltranscript",
    "script",
    "loithoai",
    "transcripten",
  ]);
  const colVi = findCol([
    "vietnamesetranslation",
    "translation",
    "dichnghia",
    "bandichtiengviet",
    "transcriptvi",
  ]);
  const colPassage = findCol(["doanvan", "passagetext", "passage", "content"]);
  const colAudio = findCol(["audiourl", "audio", "audiofile", "linkaudio"]);
  const colImage = findCol(["imageurl", "image", "imagefile", "linkanh", "anh"]);
  const colA = findCol(["optiona", "dapana", "a"]);
  const colB = findCol(["optionb", "dapanb", "b"]);
  const colC = findCol(["optionc", "dapanc", "c"]);
  const colD = findCol(["optiond", "dapand", "d"]);
  const colAns = findCol(["correctanswer", "answer", "dapandung", "dapan", "key"]);
  const colExp = findCol(["explanation", "giaithich", "giaithichchitiet", "loigiai"]);
  const colTrap = findCol(["trapnote", "baydethi", "luuybay"]);
  const colDichA = findCol(["optiontranslationa", "dicha"]);
  const colDichB = findCol(["optiontranslationb", "dichb"]);
  const colDichC = findCol(["optiontranslationc", "dichc"]);
  const colDichD = findCol(["optiontranslationd", "dichd"]);

  // Require at least one listening/option/transcript column so arbitrary CSV isn't misparsed
  if (colTranscript === -1 && colQuestion === -1 && colA === -1 && colAudio === -1) {
    return { detectedParts: [], questions: [], warnings: [] };
  }

  const structuredRows: Array<Record<string, unknown>> = [];
  let detectedTitle = "";

  for (let i = 1; i < rows.length; i++) {
    const r = rows[i];
    const get = (idx: number) => (idx >= 0 ? (r[idx] || "").trim() : "");
    if (!detectedTitle && get(colTitle)) {
      detectedTitle = get(colTitle);
    }
    const transcriptVal = get(colTranscript);
    const questionVal = get(colQuestion);
    const audioVal = get(colAudio);
    const passageVal = get(colPassage);
    const partVal = get(colPart);
    const qNumVal = parseInt(get(colQuestionNum).replace(/\D+/g, ""), 10);
    const normPartVal = partVal.toUpperCase().replace(/[\s_-]+/g, "");
    const isExplicitReadingPart =
      normPartVal.includes("PART5") ||
      normPartVal.includes("PART6") ||
      normPartVal.includes("PART7") ||
      normPartVal === "5" ||
      normPartVal === "6" ||
      normPartVal === "7" ||
      normPartVal.includes("READING") ||
      normPartVal.includes("GRAMMAR");
    if (isExplicitReadingPart) continue;
    if (!partVal && Number.isFinite(qNumVal) && qNumVal >= 101 && !audioVal && !transcriptVal) {
      continue;
    }
    if (passageVal && !audioVal && !transcriptVal && !normPartVal.match(/PART[1-4]|[1-4]/)) {
      continue;
    }
    const optA = get(colA);
    if (!transcriptVal && !questionVal && !audioVal && !optA) continue;

    structuredRows.push({
      part: get(colPart),
      questionNumber: get(colQuestionNum),
      testNumber: get(colTestNum),
      year: get(colYear),
      audioUrl: audioVal,
      imageUrl: get(colImage),
      question: questionVal,
      transcript: transcriptVal,
      vietnameseTranslation: get(colVi),
      optionA: optA,
      optionB: get(colB),
      optionC: get(colC),
      optionD: get(colD),
      correctAnswer: get(colAns) || "A",
      explanation: get(colExp),
      trapNote: get(colTrap),
      optionTranslationA: get(colDichA),
      optionTranslationB: get(colDichB),
      optionTranslationC: get(colDichC),
      optionTranslationD: get(colDichD),
    });
  }

  const cleanTitle =
    detectedTitle.replace(/\s*-\s*Part\s*[1-4].*$/i, "").trim() ||
    fileName.replace(/\.[^.]+$/, "").replace(/[_-]+/g, " ").trim();
  const { year, testNumber } = extractYearAndTestFromText(cleanTitle, fileName);

  return convertListeningRowsToMockQuestions(structuredRows, preferredScope, {
    title: cleanTitle,
    year,
    testNumber,
  });
}

/**
 * Đọc mọi định dạng JSON của Listening Admin:
 * - Mảng card Listening Admin ([{ recordType: "DICTATION"|"UNIT", part: "Part 1", questions: [...] }])
 * - JSON thô { audioUnits: [...] } / { listening: { audioContentUnits | part1..4 } }
 * - Mảng câu hỏi phẳng ([{ part: "Part 1", fullTranscript, ... }])
 */
export function parseListeningJsonForMock(
  rawJson: unknown,
  fileName: string,
  preferredScope: ListeningPartTargetScope = "AUTO_ALL",
  options?: { year?: string; testNumber?: number; folderSlug?: string }
): ListeningParseOutcome {
  const baseFileTitle = fileName.replace(/\.[^.]+$/, "").replace(/[_-]+/g, " ").trim();
  const metaFromFile = extractYearAndTestFromText(
    baseFileTitle,
    options?.year,
    options?.testNumber ? `test_${options.testNumber}` : undefined
  );
  const hasYearInFileOrJson =
    /\b(202[0-9])\b/.test(baseFileTitle) ||
    /ets[_\s-]*(202[0-9])/i.test(baseFileTitle);

  // Case 1: Listening Admin Card Array [{ recordType, title, part, questions: [...] }]
  if (
    Array.isArray(rawJson) &&
    rawJson.some(
      (item) =>
        item &&
        typeof item === "object" &&
        Array.isArray((item as Record<string, unknown>).questions)
    )
  ) {
    const cards = rawJson as Array<Record<string, unknown>>;
    const rawFirstTitle = String(cards[0]?.title || "").trim();
    const cleanedTitle =
      rawFirstTitle.replace(/\s*-\s*Part\s*[1-4].*$/i, "").trim() || baseFileTitle;
    const collected: ParsedMockQuestion[] = [];
    let runningIdx = 0;

    for (const card of cards) {
      const cardYear = String(card.year || metaFromFile.year || "2024");
      const cardTest = Number(card.testNumber || metaFromFile.testNumber || 1) || 1;
      const cardPartRaw = String(card.part || "");
      const cardAudio = String(card.audioUrl || "").trim();
      const cardQs = Array.isArray(card.questions)
        ? (card.questions as Array<Record<string, unknown>>)
        : [];

      cardQs.forEach((sq, sIdx) => {
        const partStr = String(sq.part || cardPartRaw || "");
        const resolvedPart = toCanonicalListeningPart(
          resolveQuestionPart(
            partStr,
            runningIdx,
            Math.max(100, cardQs.length),
            toListeningDefaultPart(preferredScope)
          ),
          Number(sq.questionNumber ?? sq.questionNum ?? sq.id) || runningIdx + 1
        );
        const mapped = mapStructuredRowsToQuestions(
          [
            {
              ...sq,
              part: displayPartLabel(resolvedPart),
              audioUrl: sq.audioUrl || sq.audio || cardAudio,
              transcript: sq.fullTranscript || sq.transcript || card.transcript,
              vietnameseTranslation:
                sq.vietnameseTranslation || sq.translation || card.vietnameseTranslation,
            },
          ],
          displayPartLabel(resolvedPart) as DictationQuestion["part"],
          true
        );
        if (mapped[0]) {
          const rawNum = Number(sq.questionNumber ?? sq.questionNum ?? sq.id) || runningIdx + 1;
          collected.push(
            dictationToParsedMockQuestion(
              { ...mapped[0], id: rawNum },
              sIdx,
              preferredScope,
              {
                year: cardYear,
                testNumber: cardTest,
                folderSlug: options?.folderSlug,
                fallbackAudio: cardAudio,
              }
            )
          );
        }
        runningIdx += 1;
      });
    }

    const out = finalizeListeningQuestions(collected, preferredScope);
    return { ...out, title: cleanedTitle };
  }

  // Case 2: Standard 7-Part JSON or { audioUnits } / { listening: { audioContentUnits | part1..4 } }
  const sevenRes = parseJsonSevenParts(
    rawJson,
    fileName,
    preferredScope === "AUTO_ALL" ? "ALL" : preferredScope,
    {
      year: hasYearInFileOrJson ? metaFromFile.year : options?.year || metaFromFile.year,
      testNumber: options?.testNumber || metaFromFile.testNumber,
      folderSlug: options?.folderSlug,
    }
  );
  if (sevenRes.questions.length > 0) {
    const out = finalizeListeningQuestions(sevenRes.questions, preferredScope);
    return {
      ...out,
      title: sevenRes.title || baseFileTitle,
    };
  }

  // Case 3: Flat Listening JSON array [{ part: "Part 1", transcript, optionA..D, ... }]
  if (Array.isArray(rawJson)) {
    return convertListeningRowsToMockQuestions(
      rawJson as Array<Record<string, unknown>>,
      preferredScope,
      {
        title: baseFileTitle,
        year: metaFromFile.year,
        testNumber: metaFromFile.testNumber,
        folderSlug: options?.folderSlug,
      }
    );
  }

  return { title: baseFileTitle, detectedParts: [], questions: [], warnings: [] };
}

/**
 * Dán nhanh (Quick Paste) chuẩn Listening Admin:
 * Hỗ trợ dán bảng Excel/Google Sheets (Tab \t) hoặc khối văn bản Word/PDF.
 */
export function parseListeningQuickPasteForMock(
  rawText: string,
  preferredScope: ListeningPartTargetScope = "AUTO_ALL"
): ListeningParseOutcome {
  if (!rawText.trim()) {
    return { detectedParts: [], questions: [], warnings: [] };
  }

  const pasted = parseQuickPastedListeningQuestions(
    rawText,
    toListeningDefaultPart(preferredScope),
    true
  );

  let parsedList: ParsedMockQuestion[] = [];
  if (pasted.length > 0) {
    parsedList = pasted.map((q, idx) =>
      dictationToParsedMockQuestion(q, idx, preferredScope)
    );
  }

  if (parsedList.length === 0) {
    parsedList = parseRawTextSevenParts(
      rawText,
      preferredScope === "AUTO_ALL" ? "ALL" : preferredScope
    ).filter((q) => resolveCanonicalPart(q.part, q.questionNum).match(/PART_[1-4]/));
  }

  return finalizeListeningQuestions(parsedList, preferredScope);
}

/**
 * Chuyển đổi câu hỏi Mock Test sang định dạng DictationQuestion để chạy pipeline AI Listening.
 */
export function mockQuestionToDictationInput(
  q: MockTestImportQuestionInput,
  fallbackIdx: number
): DictationQuestion {
  const num = q.questionNum || fallbackIdx + 1;
  const canon = resolveCanonicalPart(q.part, num);
  const label = displayPartLabel(canon) as DictationQuestion["part"];
  const rawQuestion = String(q.questionText || "").trim();
  const isPlaceholderQuestion = /^Question\s+\d+$/i.test(rawQuestion);
  return {
    id: num,
    part:
      label === "Part 1" ||
      label === "Part 2" ||
      label === "Part 3" ||
      label === "Part 4"
        ? label
        : inferToeicPartByQuestionNumber(num),
    audioUrl: q.audioUrl || "",
    imageUrl: q.imageUrl || undefined,
    question: isPlaceholderQuestion ? "" : rawQuestion,
    options: {
      A: q.options?.A || "",
      B: q.options?.B || "",
      C: q.options?.C || "",
      D: q.options?.D || "",
    },
    optionTranslations: q.optionTranslations || undefined,
    correctAnswer:
      (q.correctAnswer as DictationQuestion["correctAnswer"]) || "A",
    fullTranscript: q.transcript || "",
    vietnameseTranslation: q.translation || "",
    explanation: q.explanation || "",
    trapNote: q.trapNote || undefined,
  };
}

/**
 * Hợp nhất kết quả từ pipeline AI Listening vào câu hỏi Mock Test gốc.
 */
export function mergeAiDictationIntoMockQuestion(
  original: MockTestImportQuestionInput,
  aiUpdated: DictationQuestion,
  fallbackPart: MockImportPartKey
): MockTestImportQuestionInput {
  const num = original.questionNum || aiUpdated.id;
  const canon = resolveCanonicalPart(original.part || fallbackPart, num);
  return {
    ...original,
    questionNum: num,
    part: canon,
    questionText:
      aiUpdated.question?.trim() ||
      original.questionText ||
      `Question ${num}`,
    audioUrl: aiUpdated.audioUrl || original.audioUrl || null,
    imageUrl: aiUpdated.imageUrl || original.imageUrl || null,
    options: {
      A: aiUpdated.options?.A || "",
      B: aiUpdated.options?.B || "",
      C: aiUpdated.options?.C || "",
      ...(canon === "PART_2" ? {} : { D: aiUpdated.options?.D || "" }),
    },
    optionTranslations:
      aiUpdated.optionTranslations || original.optionTranslations || null,
    correctAnswer: (aiUpdated.correctAnswer || "A").toUpperCase(),
    explanation: aiUpdated.explanation || original.explanation || "",
    transcript: aiUpdated.fullTranscript || original.transcript || null,
    translation:
      aiUpdated.vietnameseTranslation || original.translation || null,
    trapNote: aiUpdated.trapNote || original.trapNote || null,
  };
}

/**
 * Tạo khung câu hỏi Part 1–4 trực tiếp từ danh sách file MP3/Ảnh đã upload
 * khi Admin muốn AI tự nghe file âm thanh & sinh Transcript + A/B/C/D + Đáp án đúng.
 */
export function buildListeningDraftQuestionsFromUploadedMedia(
  uploadedMedia: UploadedMediaItem[],
  preferredScope: ListeningPartTargetScope = "AUTO_ALL"
): MockTestImportQuestionInput[] {
  const audios = uploadedMedia.filter((m) => m.mediaType === "audio");
  const images = uploadedMedia.filter((m) => m.mediaType === "image");
  if (audios.length === 0) return [];

  const findImageForNum = (qNum: number, partLabel: string): string | null =>
    matchUploadedMediaForListeningQuestion(qNum, partLabel, images).imageUrl || null;

  const drafts: MockTestImportQuestionInput[] = [];
  const startNum =
    preferredScope === "AUTO_ALL"
      ? 1
      : PART_NUMBER_RANGES[preferredScope].start;

  audios.forEach((audio, idx) => {
    const base = audio.fileName.replace(/\.[^.]+$/, "").toLowerCase();
    const convM = base.match(/(?:^|[_-])(?:c|conv)0*(\d{1,2})$/i);
    const talkM = base.match(/(?:^|[_-])(?:talk|p4_t)0*(\d{1,2})$/i);
    const rangeM = base.match(/(?:q|g|c|cau|_|-|^)0*(\d{1,3})[_-]0*(\d{1,3})$/i);
    const singleM =
      base.match(/(?:q|cau|question|_)0*(\d{1,3})$/i) ||
      base.match(/^0*(\d{1,3})$/);

    if (preferredScope === "AUTO_ALL" && convM) {
      const cNum = Math.max(1, Number(convM[1]));
      const baseQ = 32 + (cNum - 1) * 3;
      for (let k = 0; k < 3; k++) {
        const qNum = baseQ + k;
        drafts.push({
          questionNum: qNum,
          part: "PART_3",
          questionText: `Question ${qNum}`,
          audioUrl: audio.url,
          imageUrl: findImageForNum(qNum, "Part 3"),
          options: { A: "", B: "", C: "", D: "" },
          correctAnswer: "A",
          explanation: "",
        });
      }
      return;
    }

    if (preferredScope === "AUTO_ALL" && talkM) {
      const tNum = Math.max(1, Number(talkM[1]));
      const baseQ = 71 + (tNum - 1) * 3;
      for (let k = 0; k < 3; k++) {
        const qNum = baseQ + k;
        drafts.push({
          questionNum: qNum,
          part: "PART_4",
          questionText: `Question ${qNum}`,
          audioUrl: audio.url,
          imageUrl: findImageForNum(qNum, "Part 4"),
          options: { A: "", B: "", C: "", D: "" },
          correctAnswer: "A",
          explanation: "",
        });
      }
      return;
    }

    if (preferredScope === "AUTO_ALL" && rangeM) {
      const sNum = Number(rangeM[1]);
      const eNum = Number(rangeM[2]);
      if (sNum > 0 && eNum > sNum && eNum - sNum <= 5 && eNum <= 100) {
        const rangePart = resolveCanonicalPart(undefined, sNum);
        const rangePartLabel = displayPartLabel(rangePart);
        for (let qNum = sNum; qNum <= eNum; qNum++) {
          drafts.push({
            questionNum: qNum,
            part: rangePart,
            questionText: `Question ${qNum}`,
            audioUrl: audio.url,
            imageUrl: findImageForNum(qNum, rangePartLabel),
            options:
              rangePart === "PART_2"
                ? { A: "", B: "", C: "" }
                : { A: "", B: "", C: "", D: "" },
            correctAnswer: "A",
            explanation: "",
          });
        }
        return;
      }
    }

    const qNum =
      preferredScope === "AUTO_ALL" && singleM
        ? Number(singleM[1])
        : startNum + idx;
    const part =
      preferredScope === "AUTO_ALL"
        ? resolveCanonicalPart(undefined, qNum)
        : preferredScope;
    const imgUrl = findImageForNum(qNum, displayPartLabel(part));

    drafts.push({
      questionNum: qNum,
      part,
      questionText: `Question ${qNum}`,
      audioUrl: audio.url,
      imageUrl: imgUrl,
      options:
        part === "PART_2"
          ? { A: "", B: "", C: "" }
          : { A: "", B: "", C: "", D: "" },
      correctAnswer: "A",
      explanation: "",
    });
  });

  return drafts.sort((a, b) => (a.questionNum || 0) - (b.questionNum || 0));
}

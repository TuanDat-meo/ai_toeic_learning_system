export type MockImportPartKey =
  | "PART_1"
  | "PART_2"
  | "PART_3"
  | "PART_4"
  | "PART_5"
  | "PART_6"
  | "PART_7";

export type MockImportPartScope = "ALL" | MockImportPartKey;

export interface ParsedMockQuestion {
  questionNum: number;
  part: MockImportPartKey;
  questionText: string;
  passage?: string | null;
  bilingualPassage?: string | null;
  audioUrl?: string | null;
  imageUrl?: string | null;
  options: Record<string, string>;
  optionTranslations?: Record<string, string> | null;
  correctAnswer: string;
  explanation?: string;
  transcript?: string | null;
  translation?: string | null;
  trapNote?: string | null;
  vocabList?: Record<string, unknown>[];
}

export interface MockPartSpecification {
  scope: MockImportPartScope;
  name: string;
  shortName: string;
  section: "FULL" | "LISTENING" | "READING";
  targetCount: number;
  startNum: number;
  endNum: number;
  rangeLabel: string;
  description: string;
  pastePlaceholder: string;
}

export const PART_TARGET_COUNTS: Record<MockImportPartKey, number> = {
  PART_1: 6,
  PART_2: 25,
  PART_3: 39,
  PART_4: 30,
  PART_5: 30,
  PART_6: 16,
  PART_7: 54,
};

export const PART_NUMBER_RANGES: Record<
  MockImportPartKey,
  { start: number; end: number; count: number }
> = {
  PART_1: { start: 1, end: 6, count: 6 },
  PART_2: { start: 7, end: 31, count: 25 },
  PART_3: { start: 32, end: 70, count: 39 },
  PART_4: { start: 71, end: 100, count: 30 },
  PART_5: { start: 101, end: 130, count: 30 },
  PART_6: { start: 131, end: 146, count: 16 },
  PART_7: { start: 147, end: 200, count: 54 },
};

export const MOCK_PART_SPECIFICATIONS: Record<
  MockImportPartScope,
  MockPartSpecification
> = {
  ALL: {
    scope: "ALL",
    name: "Đề thi đầy đủ 7 Part (Full 200 câu)",
    shortName: "Đủ 7 Part (200 câu)",
    section: "FULL",
    targetCount: 200,
    startNum: 1,
    endNum: 200,
    rangeLabel: "Câu 1 - 200",
    description:
      "Cấu trúc chuẩn TOEIC ETS 200 câu: Listening 100 câu (P1: 6, P2: 25, P3: 39, P4: 30 · 45 phút) + Reading 100 câu (P5: 30, P6: 16, P7: 54 · 75 phút).",
    pastePlaceholder:
      "Dán nội dung Câu 1..200, [Passage], (A)..(D), Đáp án:, Giải thích:, Audio:, Ảnh:...",
  },
  PART_1: {
    scope: "PART_1",
    name: "Part 1 - Mô tả tranh (Photographs)",
    shortName: "Part 1 (6 câu)",
    section: "LISTENING",
    targetCount: 6,
    startNum: 1,
    endNum: 6,
    rangeLabel: "Câu 1 - 6",
    description:
      "Gồm 6 câu nghe mô tả hình ảnh (Mỗi câu 4 đáp án A-D, kèm file ảnh + audio).",
    pastePlaceholder:
      "Dán 6 câu Part 1 (VD:\nCâu 1. Listen and choose...\n(A) ...\n(B) ...\nĐáp án: A\nAudio: q1.mp3\nẢnh: q1.jpg)",
  },
  PART_2: {
    scope: "PART_2",
    name: "Part 2 - Hỏi & Đáp (Question-Response)",
    shortName: "Part 2 (25 câu)",
    section: "LISTENING",
    targetCount: 25,
    startNum: 7,
    endNum: 31,
    rangeLabel: "Câu 7 - 31",
    description:
      "Gồm 25 câu hỏi đáp ngắn (Câu 7 - 31, 3 lựa chọn A-C, kèm audio/transcript).",
    pastePlaceholder:
      "Dán 25 câu Part 2 (Câu 7 - 31 hoặc đánh số 1 - 25 hệ thống tự đánh lại số câu chuẩn)...",
  },
  PART_3: {
    scope: "PART_3",
    name: "Part 3 - Hội thoại ngắn (Conversations)",
    shortName: "Part 3 (39 câu)",
    section: "LISTENING",
    targetCount: 39,
    startNum: 32,
    endNum: 70,
    rangeLabel: "Câu 32 - 70",
    description:
      "Gồm 39 câu (13 đoạn hội thoại × 3 câu hỏi, từ câu 32 - 70).",
    pastePlaceholder:
      "Dán 39 câu Part 3 (Câu 32 - 70, có thể kèm [Transcript], Audio:, Ảnh:)...",
  },
  PART_4: {
    scope: "PART_4",
    name: "Part 4 - Bài nói ngắn (Talks)",
    shortName: "Part 4 (30 câu)",
    section: "LISTENING",
    targetCount: 30,
    startNum: 71,
    endNum: 100,
    rangeLabel: "Câu 71 - 100",
    description:
      "Gồm 30 câu (10 bài nói độc thoại × 3 câu hỏi, từ câu 71 - 100).",
    pastePlaceholder:
      "Dán 30 câu Part 4 (Câu 71 - 100, có thể kèm [Transcript], Audio:, Ảnh:)...",
  },
  PART_5: {
    scope: "PART_5",
    name: "Part 5 - Hoàn thành câu (Incomplete Sentences)",
    shortName: "Part 5 (30 câu)",
    section: "READING",
    targetCount: 30,
    startNum: 101,
    endNum: 130,
    rangeLabel: "Câu 101 - 130",
    description:
      "Gồm 30 câu trắc nghiệm ngữ pháp & từ vựng điền khuyết (Câu 101 - 130).",
    pastePlaceholder:
      "Dán 30 câu Part 5 (VD:\n101. The manager asked...\n(A) ... (B) ... (C) ... (D) ...\nĐáp án: B\nGiải thích: ...)",
  },
  PART_6: {
    scope: "PART_6",
    name: "Part 6 - Hoàn thành đoạn văn (Text Completion)",
    shortName: "Part 6 (16 câu)",
    section: "READING",
    targetCount: 16,
    startNum: 131,
    endNum: 146,
    rangeLabel: "Câu 131 - 146",
    description:
      "Gồm 16 câu (4 đoạn văn × 4 câu hỏi điền từ/câu vào chỗ trống, Câu 131 - 146).",
    pastePlaceholder:
      "Dán 16 câu Part 6 (kèm [Đoạn văn]... trước cụm câu 131-134, 135-138, 139-142, 143-146)...",
  },
  PART_7: {
    scope: "PART_7",
    name: "Part 7 - Đọc hiểu đoạn văn (Reading Comprehension)",
    shortName: "Part 7 (54 câu)",
    section: "READING",
    targetCount: 54,
    startNum: 147,
    endNum: 200,
    rangeLabel: "Câu 147 - 200",
    description:
      "Gồm 54 câu đọc hiểu đoạn đơn, đoạn kép và đoạn ba (Câu 147 - 200).",
    pastePlaceholder:
      "Dán 54 câu Part 7 (kèm [Đoạn văn]... và [Bản dịch đoạn văn]... trước từng bài đọc)...",
  },
};

export function resolveCanonicalPart(
  rawPart?: string,
  questionNum?: number
): MockImportPartKey {
  const cleaned = String(rawPart || "")
    .toUpperCase()
    .replace(/[\s_-]+/g, "");
  if (cleaned.includes("PART1") || cleaned === "1") return "PART_1";
  if (cleaned.includes("PART2") || cleaned === "2") return "PART_2";
  if (cleaned.includes("PART3") || cleaned === "3") return "PART_3";
  if (cleaned.includes("PART4") || cleaned === "4") return "PART_4";
  if (cleaned.includes("PART5") || cleaned === "5") return "PART_5";
  if (cleaned.includes("PART6") || cleaned === "6") return "PART_6";
  if (cleaned.includes("PART7") || cleaned === "7") return "PART_7";

  const n = questionNum || 0;
  if (n >= 1 && n <= 6) return "PART_1";
  if (n >= 7 && n <= 31) return "PART_2";
  if (n >= 32 && n <= 70) return "PART_3";
  if (n >= 71 && n <= 100) return "PART_4";
  if (n >= 101 && n <= 130) return "PART_5";
  if (n >= 131 && n <= 146) return "PART_6";
  if (n >= 147) return "PART_7";
  return "PART_5";
}

export interface MockMediaContext {
  year?: string;
  testNumber?: number;
  folderSlug?: string;
}

export function extractYearAndTestFromText(
  ...sources: Array<string | number | undefined | null>
): { year: string; testNumber: number } {
  let year = "2024";
  let testNumber = 1;
  let foundYear = false;
  let foundTest = false;

  for (const src of sources) {
    if (src === undefined || src === null) continue;
    const text = String(src).trim();
    if (!text) continue;

    if (!foundYear) {
      if (text === "vol3" || text === "ets2022") {
        year = "2022";
        foundYear = true;
      } else if (text === "vol2" || text === "ets2023") {
        year = "2023";
        foundYear = true;
      } else if (text === "vol1" || text === "ets2024") {
        year = "2024";
        foundYear = true;
      } else {
        const ym = text.match(/\b(202[0-9])\b/) || text.match(/ets[_\s-]*(202[0-9])/i);
        if (ym) {
          year = ym[1];
          foundYear = true;
        }
      }
    }

    if (!foundTest) {
      const tm = text.match(/(?:^|[^a-z])test[_\s-]*0?(\d{1,2})\b/i) || text.match(/\bT0?(\d{1,2})[_-]/i);
      if (tm) {
        testNumber = Math.max(1, Number(tm[1]) || 1);
        foundTest = true;
      }
    }

    if (foundYear && foundTest) break;
  }

  return { year, testNumber };
}

export function normalizeMockMediaUrl(
  rawValue?: string | null,
  context?: MockMediaContext
): string | null {
  const raw = String(rawValue ?? "").trim();
  if (!raw) return null;

  // Split optional #t=start,end fragment
  const hashIdx = raw.indexOf("#");
  const baseRaw = (hashIdx >= 0 ? raw.slice(0, hashIdx) : raw).trim();
  const fragment = hashIdx >= 0 ? raw.slice(hashIdx) : "";
  const norm = baseRaw.replace(/\\/g, "/");
  if (!norm) return null;

  if (
    /^(https?:\/\/|blob:|data:)/i.test(norm) ||
    norm.startsWith("/api/media/") ||
    norm.startsWith("/api/question-media/") ||
    norm.startsWith("/ets_") ||
    norm.startsWith("/uploads/")
  ) {
    return `${norm}${fragment}`;
  }

  if (norm.startsWith("/")) {
    return `${norm}${fragment}`;
  }

  // Relative or local path such as "Audio_Cat_Tung_Cau/Test_08/q1.mp3",
  // "E:/Data/ETS 2024/Audio_Cat_Tung_Cau/Test_08/g62_64.jpg", or "q1.mp3".
  const fileName = norm.split("/").pop()?.trim() || "";
  if (!fileName) return null;

  const { year, testNumber } = extractYearAndTestFromText(
    norm,
    context?.year,
    context?.testNumber ? `test_${context.testNumber}` : undefined
  );
  const cleanSlug = context?.folderSlug?.trim().replace(/^\/+|\/+$/g, "");
  const folder = cleanSlug || `test_${testNumber}`;
  return `/ets_${year}_lc/${folder}/${fileName}${fragment}`;
}

export function displayPartLabel(part: string): string {
  return part.replace("PART_", "Part ");
}

function normalizeOptionsRecord(rawOptions: unknown): Record<string, string> {
  if (Array.isArray(rawOptions)) {
    const out: Record<string, string> = { A: "", B: "", C: "", D: "" };
    ["A", "B", "C", "D"].forEach((letter, idx) => {
      const item = rawOptions[idx];
      if (typeof item === "string") {
        out[letter] = item;
      } else if (item && typeof item === "object") {
        const obj = item as Record<string, unknown>;
        const explicitKey = String(obj.id ?? obj.key ?? obj.label ?? "")
          .trim()
          .toUpperCase();
        const targetKey =
          explicitKey === "A" || explicitKey === "B" || explicitKey === "C" || explicitKey === "D"
            ? explicitKey
            : letter;
        out[targetKey] = String(obj.text ?? obj.value ?? obj.label ?? "");
      }
    });
    return out;
  }
  if (rawOptions && typeof rawOptions === "object") {
    const obj = rawOptions as Record<string, unknown>;
    return {
      A: String(obj.A ?? obj.a ?? ""),
      B: String(obj.B ?? obj.b ?? ""),
      C: String(obj.C ?? obj.c ?? ""),
      D: String(obj.D ?? obj.d ?? ""),
    };
  }
  return { A: "", B: "", C: "", D: "" };
}

function extractBilingualText(q: Record<string, unknown>): string | null {
  if (typeof q.bilingual === "string" && q.bilingual.trim()) return q.bilingual.trim();
  if (typeof q.questionVi === "string" && q.questionVi.trim()) return q.questionVi.trim();
  if (q.vietnameseTranslation && typeof q.vietnameseTranslation === "string") {
    return q.vietnameseTranslation.trim() || null;
  }
  if (q.translation) {
    if (typeof q.translation === "string") return q.translation.trim() || null;
    if (typeof q.translation === "object") {
      const tr = q.translation as Record<string, unknown>;
      return String(tr.questionVi || tr.fullSentenceVi || tr.vi || "").trim() || null;
    }
  }
  return null;
}

function extractOptionTranslations(
  q: Record<string, unknown>
): Record<string, string> | null {
  const letters = ["A", "B", "C", "D"];
  const map: Record<string, string> = {};
  if (Array.isArray(q.optionMeanings)) {
    const meanings = q.optionMeanings as unknown[];
    letters.forEach((l, idx) => {
      const v = String(meanings[idx] ?? "").trim();
      if (v) map[l] = v;
    });
  } else if (q.optionTranslations && typeof q.optionTranslations === "object") {
    const ot = q.optionTranslations as Record<string, unknown>;
    letters.forEach((l) => {
      const v = String(ot[l] ?? ot[l.toLowerCase()] ?? "").trim();
      if (v) map[l] = v;
    });
  }
  return Object.keys(map).length > 0 ? map : null;
}

function extractPassageString(
  raw: Record<string, unknown>,
  fallbackPassage?: string
): string | null {
  const title = String(raw.passageTitle ?? "").trim();
  const direct = String(
    raw.passageTextEn ?? raw.passageText ?? raw.passage ?? raw.content ?? ""
  ).trim();

  let body = direct;
  if (!body && Array.isArray(raw.passages) && raw.passages.length > 0) {
    body = raw.passages
      .map((p) => {
        if (typeof p === "string") return p.trim();
        if (p && typeof p === "object") {
          const po = p as Record<string, unknown>;
          const label = String(po.label ?? po.title ?? "").trim();
          const text = String(po.text ?? po.textEn ?? po.content ?? po.passageText ?? "").trim();
          return (label ? `[${label}]\n` : "") + text;
        }
        return "";
      })
      .filter(Boolean)
      .join("\n\n")
      .trim();
  }

  if (!body) body = fallbackPassage?.trim() || "";
  if (!body) return null;

  if (title && !body.startsWith(title) && !body.startsWith(`[${title}]`)) {
    return `[${title}]\n${body}`;
  }
  return body;
}

function extractBilingualPassageString(
  raw: Record<string, unknown>,
  fallbackPassageVi?: string
): string | null {
  const direct = String(raw.passageTextVi ?? raw.bilingualPassage ?? "").trim();
  if (direct) return direct;

  if (Array.isArray(raw.passages) && raw.passages.length > 0) {
    const joined = raw.passages
      .map((p) => {
        if (p && typeof p === "object") {
          const po = p as Record<string, unknown>;
          const label = String(po.label ?? po.title ?? "").trim();
          const textVi = String(po.textVi ?? po.passageTextVi ?? po.vi ?? "").trim();
          if (!textVi) return "";
          return (label ? `[${label}]\n` : "") + textVi;
        }
        return "";
      })
      .filter(Boolean)
      .join("\n\n")
      .trim();
    if (joined) return joined;
  }

  return fallbackPassageVi?.trim() || null;
}

function formatStepsIntoExplanation(raw: Record<string, unknown>): string {
  const baseExp = String(
    raw.explanation ?? raw.solutionMethod ?? raw.explain ?? raw.loiGiai ?? ""
  ).trim();
  if (!Array.isArray(raw.steps) || raw.steps.length === 0) {
    return baseExp;
  }
  const stepsText = raw.steps
    .map((step, idx) => {
      if (typeof step === "string") return step.trim();
      if (step && typeof step === "object") {
        const s = step as Record<string, unknown>;
        const t = String(s.title ?? `Bước ${idx + 1}`).trim();
        const d = String(s.desc ?? s.description ?? "").trim();
        return d ? `${t}: ${d}` : t;
      }
      return "";
    })
    .filter(Boolean)
    .join("\n");
  if (!stepsText) return baseExp;
  if (!baseExp) return stepsText;
  if (baseExp.includes("Bước 1")) return baseExp;
  return `${baseExp}\n\n${stepsText}`;
}

function parseReadingQuestionItem(
  raw: Record<string, unknown>,
  fallbackNum: number,
  explicitPart?: MockImportPartKey,
  fallbackPassage?: string,
  fallbackPassageVi?: string,
  mediaContext?: MockMediaContext
): ParsedMockQuestion {
  const explicitNum = parseInt(
    String(raw.questionNum ?? raw.questionNumber ?? "").replace(/\D+/g, ""),
    10
  );
  const idNum = parseInt(String(raw.id ?? "").replace(/\D+/g, ""), 10);
  const questionNum =
    Number.isFinite(explicitNum) && explicitNum > 0
      ? explicitNum
      : Number.isFinite(idNum) && idNum >= 1 && idNum <= 200
        ? idNum
        : fallbackNum;
  const part = resolveCanonicalPart(
    String(explicitPart ?? raw.part ?? raw.partNumber ?? raw.category ?? ""),
    questionNum
  );
  const options = normalizeOptionsRecord(raw.options);
  let correctAnswer = String(raw.correctAnswer ?? raw.answer ?? raw.key ?? "")
    .trim()
    .toUpperCase()
    .charAt(0);
  if (!["A", "B", "C", "D"].includes(correctAnswer)) {
    const idx = typeof raw.correctIndex === "number" ? raw.correctIndex : 0;
    correctAnswer = ["A", "B", "C", "D"][Math.max(0, Math.min(3, idx))] || "A";
  }

  const vocabRaw = raw.vocabList ?? raw.vocabulary;
  const vocabList = Array.isArray(vocabRaw)
    ? (vocabRaw.filter((v) => v && typeof v === "object") as Record<string, unknown>[])
    : [];

  const rawImage = String(
    raw.imageUrl ?? raw.imageURL ?? raw.imageFile ?? raw.image ?? ""
  ).trim();

  return {
    questionNum,
    part,
    questionText:
      String(
        raw.questionText ??
          raw.question ??
          raw.questionEn ??
          raw.text ??
          raw.content ??
          `Question ${questionNum}`
      ).trim() || `Question ${questionNum}`,
    passage: extractPassageString(raw, fallbackPassage),
    bilingualPassage: extractBilingualPassageString(raw, fallbackPassageVi),
    imageUrl: rawImage ? normalizeMockMediaUrl(rawImage, mediaContext) : null,
    options,
    optionTranslations: extractOptionTranslations(raw),
    correctAnswer,
    explanation: formatStepsIntoExplanation(raw),
    translation: extractBilingualText(raw),
    trapNote: String(raw.trapNote ?? "").trim() || null,
    vocabList,
  };
}

function expandNumbersFromRangeText(rangeText: unknown): number[] {
  const s = String(rangeText ?? "").trim();
  if (!s) return [];
  const nums = s.match(/\d+/g)?.map(Number) ?? [];
  if (nums.length === 1) return [nums[0]];
  if (nums.length === 2 && nums[1] >= nums[0] && nums[1] - nums[0] <= 10) {
    const out: number[] = [];
    for (let n = nums[0]; n <= nums[1]; n++) out.push(n);
    return out;
  }
  return nums;
}

type MediaEnrichment = {
  audioUrl?: string | null;
  imageUrl?: string | null;
  transcript?: string | null;
  translation?: string | null;
};

function mergeQuestionFields(
  base: ParsedMockQuestion,
  incoming: ParsedMockQuestion
): ParsedMockQuestion {
  const mergedOptions: Record<string, string> = { ...base.options };
  ["A", "B", "C", "D"].forEach((k) => {
    if (!mergedOptions[k]?.trim() && incoming.options[k]?.trim()) {
      mergedOptions[k] = incoming.options[k];
    }
  });
  return {
    ...base,
    questionText:
      base.questionText && !/^Question \d+$/i.test(base.questionText)
        ? base.questionText
        : incoming.questionText,
    passage: base.passage || incoming.passage || null,
    bilingualPassage: base.bilingualPassage || incoming.bilingualPassage || null,
    audioUrl: base.audioUrl || incoming.audioUrl || null,
    imageUrl: base.imageUrl || incoming.imageUrl || null,
    options: mergedOptions,
    optionTranslations: base.optionTranslations || incoming.optionTranslations || null,
    correctAnswer: base.correctAnswer || incoming.correctAnswer || "A",
    explanation: base.explanation?.trim() ? base.explanation : incoming.explanation || "",
    transcript: base.transcript || incoming.transcript || null,
    translation: base.translation || incoming.translation || null,
    trapNote: base.trapNote || incoming.trapNote || null,
    vocabList:
      base.vocabList && base.vocabList.length > 0
        ? base.vocabList
        : incoming.vocabList || [],
  };
}

export function deduplicateMockQuestions(
  items: ParsedMockQuestion[]
): ParsedMockQuestion[] {
  const byKey = new Map<string, ParsedMockQuestion>();
  for (const item of items) {
    const num = item.questionNum;
    const key = num >= 1 && num <= 200 ? `Q:${num}` : `${item.part}:${num}`;
    const existing = byKey.get(key);
    if (!existing) {
      byKey.set(key, item);
    } else {
      byKey.set(key, mergeQuestionFields(existing, item));
    }
  }
  return Array.from(byKey.values()).sort((a, b) => a.questionNum - b.questionNum);
}

export function applyScopeFilterAndRemap(
  items: ParsedMockQuestion[],
  scopePart: MockImportPartScope
): ParsedMockQuestion[] {
  const deduped = deduplicateMockQuestions(items);
  if (scopePart === "ALL") return deduped;

  const spec = PART_NUMBER_RANGES[scopePart];
  const matching = deduped.filter((q) => q.part === scopePart);
  if (matching.length > 0) {
    if (spec.start > 1 && matching.every((q) => q.questionNum < spec.start)) {
      return matching.map((q, idx) => ({
        ...q,
        part: scopePart,
        questionNum: spec.start + idx,
      }));
    }
    return matching;
  }

  // Only remap if input looks like a single-part file whose numbering started at 1..N
  // instead of canonical TOEIC numbering (e.g., Part 5 pasted as Q1..Q30).
  const distinctParts = new Set(deduped.map((q) => q.part));
  if (deduped.length > 0 && distinctParts.size <= 2 && deduped.length <= spec.count + 5) {
    return deduped.map((q, idx) => ({
      ...q,
      part: scopePart,
      questionNum: spec.start + idx,
    }));
  }

  return [];
}

export function parseJsonSevenParts(
  rawJson: unknown,
  fileName: string,
  scopePart: MockImportPartScope = "ALL",
  options?: MockMediaContext
): { title?: string; questions: ParsedMockQuestion[] } {
  const obj = (rawJson && typeof rawJson === "object" ? rawJson : {}) as Record<
    string,
    unknown
  >;
  const title =
    typeof obj.title === "string"
      ? obj.title
      : typeof obj.testCode === "string"
      ? obj.testCode.replace(/_/g, " ")
      : undefined;

  const rawJsonSources: Array<string | number | undefined | null> = [
    typeof obj.year === "string" || typeof obj.year === "number" ? String(obj.year) : undefined,
    typeof obj.testCode === "string" ? obj.testCode : undefined,
    typeof obj.title === "string" ? obj.title : undefined,
    typeof obj.testNumber === "number" || typeof obj.testNumber === "string"
      ? `test_${obj.testNumber}`
      : undefined,
    fileName,
  ];
  const hasExplicitYearInJson = rawJsonSources.some(
    (src) => src !== undefined && src !== null && (/\b(202[0-9])\b/.test(String(src)) || /ets[_\s-]*(202[0-9])/i.test(String(src)))
  );
  const hasExplicitTestInJson = rawJsonSources.some(
    (src) =>
      src !== undefined &&
      src !== null &&
      (/(?:^|[^a-z])test[_\s-]*0?\d/i.test(String(src)) || /\bT0?\d{1,2}[_-]/i.test(String(src)))
  );

  const detectedContext = extractYearAndTestFromText(
    ...rawJsonSources,
    options?.year,
    options?.testNumber ? `test_${options.testNumber}` : undefined
  );
  const mediaContext: MockMediaContext = {
    year: hasExplicitYearInJson ? detectedContext.year : options?.year || detectedContext.year,
    testNumber: hasExplicitTestInJson
      ? detectedContext.testNumber
      : options?.testNumber || detectedContext.testNumber,
    folderSlug: options?.folderSlug,
  };

  const resolveMediaField = (
    rawVal: unknown,
    fallbackCtx?: MockMediaContext
  ): string | null => {
    const s = String(rawVal ?? "").trim();
    if (!s) return null;
    return normalizeMockMediaUrl(s, fallbackCtx || mediaContext);
  };

  const collected: ParsedMockQuestion[] = [];
  const audioUnitEnrichment = new Map<number, MediaEnrichment>();

  const registerEnrichment = (qNum: number, info: MediaEnrichment) => {
    if (!qNum || qNum < 1) return;
    const prev = audioUnitEnrichment.get(qNum) || {};
    audioUnitEnrichment.set(qNum, {
      audioUrl: prev.audioUrl || info.audioUrl || null,
      imageUrl: prev.imageUrl || info.imageUrl || null,
      transcript: prev.transcript || info.transcript || null,
      translation: prev.translation || info.translation || null,
    });
  };

  const pushRawListeningNode = (
    u: Record<string, unknown>,
    fallbackIdx: number,
    explicitPart?: MockImportPartKey
  ) => {
    const nodePart = resolveCanonicalPart(
      String(explicitPart ?? u.partNumber ?? u.part ?? ""),
      fallbackIdx
    );
    const unitMeta = extractYearAndTestFromText(
      typeof u.year === "string" || typeof u.year === "number" ? String(u.year) : undefined,
      typeof u.testCode === "string" ? u.testCode : undefined,
      typeof u.audioFile === "string" ? u.audioFile : undefined,
      typeof u.imageFile === "string" ? u.imageFile : undefined,
      mediaContext.year,
      `test_${mediaContext.testNumber || 1}`
    );
    const localCtx: MockMediaContext = {
      year: unitMeta.year,
      testNumber: unitMeta.testNumber,
      folderSlug: mediaContext.folderSlug,
    };

    const subQuestions = Array.isArray(u.questions)
      ? (u.questions as Record<string, unknown>[])
      : null;
    const baseAudio = resolveMediaField(
      u.audioUrl ?? u.audioURL ?? u.audioFile ?? u.audioGroupFile ?? u.audio,
      localCtx
    );
    const baseImg = resolveMediaField(
      u.imageUrl ?? u.imageURL ?? u.imageFile ?? u.image ?? u.photo,
      localCtx
    );
    const baseTranscript =
      String(
        u.fullTranscriptEn ??
          u.transcriptEn ??
          u.fullTranscript ??
          u.transcript ??
          ""
      ).trim() || null;
    const baseTranscriptVi =
      String(
        u.fullTranscriptVi ??
          u.transcriptVi ??
          u.vietnameseTranslation ??
          ""
      ).trim() || null;
    const baseQuestionVi =
      String(u.questionVi ?? u.translation ?? "").trim() || null;
    const baseVocabRaw = u.vocabList ?? u.vocabulary;
    const baseVocab = Array.isArray(baseVocabRaw)
      ? (baseVocabRaw.filter((v) => v && typeof v === "object") as Record<string, unknown>[])
      : [];

    if (subQuestions && subQuestions.length > 0) {
      subQuestions.forEach((sq, sIdx) => {
        const qNum =
          Number(sq.questionNumber ?? sq.questionNum ?? sq.id) ||
          fallbackIdx + sIdx;
        const extra = audioUnitEnrichment.get(qNum);
        const resolvedPart = resolveCanonicalPart(
          String(sq.part ?? explicitPart ?? nodePart),
          qNum
        );
        const sqAudio =
          resolveMediaField(
            sq.audioUrl ?? sq.audioURL ?? sq.audioFile ?? sq.audioGroupFile,
            localCtx
          ) ||
          baseAudio ||
          extra?.audioUrl ||
          null;
        let sqImage =
          resolveMediaField(
            sq.imageUrl ?? sq.imageURL ?? sq.imageFile ?? sq.image ?? sq.photo,
            localCtx
          ) ||
          baseImg ||
          extra?.imageUrl ||
          null;
        if (resolvedPart === "PART_1" && !sqImage && sqAudio) {
          sqImage = sqAudio.replace(/\.(mp3|wav|ogg|m4a)(#.*)?$/i, ".jpg");
        }
        const sqTranscript =
          String(
            sq.fullTranscriptEn ??
              sq.transcriptEn ??
              sq.fullTranscript ??
              sq.transcript ??
              baseTranscript ??
              extra?.transcript ??
              ""
          ).trim() || null;
        const sqTranscriptVi =
          String(
            sq.fullTranscriptVi ??
              sq.transcriptVi ??
              baseTranscriptVi ??
              extra?.translation ??
              ""
          ).trim() || null;
        const sqQuestionVi =
          String(
            sq.questionVi ??
              sq.vietnameseTranslation ??
              sq.translation ??
              baseQuestionVi ??
              sqTranscriptVi ??
              ""
          ).trim() || null;
        const sqVocabRaw = sq.vocabList ?? sq.vocabulary;
        const sqVocab = Array.isArray(sqVocabRaw)
          ? (sqVocabRaw.filter((v) => v && typeof v === "object") as Record<string, unknown>[])
          : baseVocab;

        collected.push({
          questionNum: qNum,
          part: resolvedPart,
          questionText: String(
            sq.questionText ?? sq.question ?? sq.questionEn ?? `Question ${qNum}`
          ),
          bilingualPassage: sqTranscriptVi,
          audioUrl: sqAudio,
          imageUrl: sqImage,
          options: normalizeOptionsRecord(sq.options),
          optionTranslations: extractOptionTranslations(sq),
          correctAnswer:
            String(sq.correctAnswer ?? sq.answer ?? "A")
              .toUpperCase()
              .slice(0, 1) || "A",
          explanation: formatStepsIntoExplanation(sq),
          transcript: sqTranscript,
          translation: sqQuestionVi,
          trapNote: String(sq.trapNote ?? u.trapNote ?? "").trim() || null,
          vocabList: sqVocab,
        });
      });
    } else {
      const qNum =
        Number(u.questionNumber ?? u.questionNum ?? u.id) || fallbackIdx;
      const extra = audioUnitEnrichment.get(qNum);
      const resolvedPart = resolveCanonicalPart(String(explicitPart ?? nodePart), qNum);
      const qAudio = baseAudio || extra?.audioUrl || null;
      let qImage = baseImg || extra?.imageUrl || null;
      if (resolvedPart === "PART_1" && !qImage && qAudio) {
        qImage = qAudio.replace(/\.(mp3|wav|ogg|m4a)(#.*)?$/i, ".jpg");
      }
      const finalTranscript = baseTranscript || extra?.transcript || null;
      const finalTranscriptVi = baseTranscriptVi || extra?.translation || null;
      const finalQuestionVi = baseQuestionVi || finalTranscriptVi;

      collected.push({
        questionNum: qNum,
        part: resolvedPart,
        questionText: String(
          u.questionText ??
            u.question ??
            u.questionEn ??
            finalTranscript ??
            `Question ${qNum}`
        ),
        bilingualPassage: finalTranscriptVi,
        audioUrl: qAudio,
        imageUrl: qImage,
        options: normalizeOptionsRecord(u.options),
        optionTranslations: extractOptionTranslations(u),
        correctAnswer:
          String(u.correctAnswer ?? u.answer ?? "A")
            .toUpperCase()
            .slice(0, 1) || "A",
        explanation: formatStepsIntoExplanation(u),
        transcript: finalTranscript,
        translation: finalQuestionVi,
        trapNote: String(u.trapNote ?? "").trim() || null,
        vocabList: baseVocab,
      });
    }
  };

  const pushRawReadingNode = (
    item: Record<string, unknown>,
    fallbackIdx: number,
    explicitPart?: MockImportPartKey
  ) => {
    const sub = Array.isArray(item.questions)
      ? (item.questions as Record<string, unknown>[])
      : Array.isArray(item.sampleQuestions)
      ? (item.sampleQuestions as Record<string, unknown>[])
      : null;

    if (sub && sub.length > 0) {
      const groupPassage = extractPassageString(item) || undefined;
      const groupPassageVi = extractBilingualPassageString(item) || undefined;
      sub.forEach((sq, sIdx) => {
        collected.push(
          parseReadingQuestionItem(
            sq,
            fallbackIdx + sIdx,
            explicitPart,
            groupPassage,
            groupPassageVi,
            mediaContext
          )
        );
      });
      return;
    }

    collected.push(
      parseReadingQuestionItem(
        item,
        fallbackIdx,
        explicitPart,
        undefined,
        undefined,
        mediaContext
      )
    );
  };

  // Case A: Full 7-Part JSON { listening: {...}, reading: {...} }
  if (obj.listening && typeof obj.listening === "object") {
    const l = obj.listening as Record<string, unknown>;
    const units = Array.isArray(l.audioContentUnits)
      ? (l.audioContentUnits as Record<string, unknown>[])
      : [];

    // Harvest audioUrl / imageUrl / transcript from audioContentUnits BEFORE parsing part1..part4
    // so we NEVER double-count questions when both audioContentUnits and part1..part4 exist!
    units.forEach((u) => {
      const unitMeta = extractYearAndTestFromText(
        typeof u.year === "string" || typeof u.year === "number" ? String(u.year) : undefined,
        typeof u.testCode === "string" ? u.testCode : undefined,
        typeof u.audioFile === "string" ? u.audioFile : undefined,
        mediaContext.year,
        `test_${mediaContext.testNumber || 1}`
      );
      const unitCtx: MockMediaContext = {
        year: unitMeta.year,
        testNumber: unitMeta.testNumber,
        folderSlug: mediaContext.folderSlug,
      };
      const info: MediaEnrichment = {
        audioUrl: resolveMediaField(
          u.audioUrl ?? u.audioURL ?? u.audioFile ?? u.audioGroupFile,
          unitCtx
        ),
        imageUrl: resolveMediaField(
          u.imageUrl ?? u.imageURL ?? u.imageFile ?? u.image ?? u.photo,
          unitCtx
        ),
        transcript:
          String(
            u.fullTranscriptEn ??
              u.transcriptEn ??
              u.fullTranscript ??
              u.transcript ??
              ""
          ).trim() || null,
        translation:
          String(
            u.fullTranscriptVi ??
              u.transcriptVi ??
              u.vietnameseTranslation ??
              u.translation ??
              ""
          ).trim() || null,
      };
      const directNum = Number(u.questionNumber ?? u.questionNum ?? 0);
      if (directNum > 0) registerEnrichment(directNum, info);
      if (Array.isArray(u.questionNumbers)) {
        u.questionNumbers.forEach((n) => registerEnrichment(Number(n), info));
      }
      expandNumbersFromRangeText(
        u.questionRange ?? u.groupRange ?? u.range
      ).forEach((n) => registerEnrichment(n, info));
      if (Array.isArray(u.questions)) {
        (u.questions as Record<string, unknown>[]).forEach((sq) => {
          const sqNum = Number(sq.questionNumber ?? sq.questionNum ?? sq.id ?? 0);
          if (sqNum > 0) {
            registerEnrichment(sqNum, {
              audioUrl:
                resolveMediaField(
                  sq.audioUrl ?? sq.audioURL ?? sq.audioFile,
                  unitCtx
                ) || info.audioUrl,
              imageUrl:
                resolveMediaField(
                  sq.imageUrl ?? sq.imageURL ?? sq.imageFile ?? sq.image,
                  unitCtx
                ) || info.imageUrl,
              transcript:
                String(
                  sq.fullTranscriptEn ??
                    sq.transcriptEn ??
                    sq.fullTranscript ??
                    sq.transcript ??
                    info.transcript ??
                    ""
                ).trim() || null,
              translation:
                String(
                  sq.fullTranscriptVi ??
                    sq.transcriptVi ??
                    sq.vietnameseTranslation ??
                    sq.translation ??
                    info.translation ??
                    ""
                ).trim() || null,
            });
          }
        });
      }
    });

    const p1 = Array.isArray(l.part1) ? (l.part1 as Record<string, unknown>[]) : [];
    const p2 = Array.isArray(l.part2) ? (l.part2 as Record<string, unknown>[]) : [];
    const p3 = Array.isArray(l.part3) ? (l.part3 as Record<string, unknown>[]) : [];
    const p4 = Array.isArray(l.part4) ? (l.part4 as Record<string, unknown>[]) : [];
    const hasExplicitListeningParts =
      p1.length > 0 || p2.length > 0 || p3.length > 0 || p4.length > 0;

    if (hasExplicitListeningParts) {
      const unitsHaveFullQuestions = units.some(
        (u) =>
          (Array.isArray(u.questions) && u.questions.length > 0) ||
          Boolean(u.options && typeof u.options === "object")
      );

      if (unitsHaveFullQuestions) {
        // Kế thừa đúng thứ tự ưu tiên của Listening Admin (prepareBulkListeningImportFile):
        // dùng audioContentUnits làm nguồn chính để Transcript và Options (A-D) khớp đồng bộ 100%,
        // tránh trộn lẫn options của mảng part1..part4 với transcript của audioContentUnits.
        units.forEach((item, idx) => pushRawListeningNode(item, idx + 1));
        const coveredNums = new Set(collected.map((q) => q.questionNum));
        const fillMissingFromPart = (arr: Record<string, unknown>[], startNum: number, pKey: MockImportPartKey) => {
          arr.forEach((item, idx) => {
            const candidateNum = Number(item.questionNumber ?? item.questionNum ?? item.id) || startNum + idx;
            if (!coveredNums.has(candidateNum)) {
              pushRawListeningNode(item, startNum + idx, pKey);
              coveredNums.add(candidateNum);
            }
          });
        };
        fillMissingFromPart(p1, 1, "PART_1");
        fillMissingFromPart(p2, 7, "PART_2");
        fillMissingFromPart(p3, 32, "PART_3");
        fillMissingFromPart(p4, 71, "PART_4");
      } else {
        p1.forEach((item, idx) => pushRawListeningNode(item, 1 + idx, "PART_1"));
        p2.forEach((item, idx) => pushRawListeningNode(item, 7 + idx, "PART_2"));
        p3.forEach((item, idx) => pushRawListeningNode(item, 32 + idx, "PART_3"));
        p4.forEach((item, idx) => pushRawListeningNode(item, 71 + idx, "PART_4"));
      }
    } else if (units.length > 0) {
      units.forEach((item, idx) => pushRawListeningNode(item, idx + 1));
    } else if (Array.isArray(l.questions)) {
      (l.questions as Record<string, unknown>[]).forEach((item, idx) =>
        pushRawListeningNode(item, idx + 1)
      );
    }
  }

  if (obj.reading && typeof obj.reading === "object") {
    const r = obj.reading as Record<string, unknown>;
    const p5 = Array.isArray(r.part5) ? (r.part5 as Record<string, unknown>[]) : [];
    const p6 = Array.isArray(r.part6) ? (r.part6 as Record<string, unknown>[]) : [];
    const p7 = Array.isArray(r.part7) ? (r.part7 as Record<string, unknown>[]) : [];
    const hasExplicitReadingParts = p5.length > 0 || p6.length > 0 || p7.length > 0;

    if (hasExplicitReadingParts) {
      p5.forEach((item, idx) => pushRawReadingNode(item, 101 + idx, "PART_5"));
      p6.forEach((item, idx) => pushRawReadingNode(item, 131 + idx, "PART_6"));
      p7.forEach((item, idx) => pushRawReadingNode(item, 147 + idx, "PART_7"));
    } else if (Array.isArray(r.questions)) {
      (r.questions as Record<string, unknown>[]).forEach((item, idx) =>
        pushRawReadingNode(item, 101 + idx)
      );
    }
  }

  // Case A2: Top-level part1..part7 keys directly on root object
  if (collected.length === 0) {
    const directParts: Array<[string, MockImportPartKey, number, boolean]> = [
      ["part1", "PART_1", 1, true],
      ["part2", "PART_2", 7, true],
      ["part3", "PART_3", 32, true],
      ["part4", "PART_4", 71, true],
      ["part5", "PART_5", 101, false],
      ["part6", "PART_6", 131, false],
      ["part7", "PART_7", 147, false],
    ];
    for (const [key, pKey, baseNum, isLc] of directParts) {
      const arr = obj[key];
      if (Array.isArray(arr) && arr.length > 0) {
        (arr as Record<string, unknown>[]).forEach((item, idx) => {
          if (isLc) pushRawListeningNode(item, baseNum + idx, pKey);
          else pushRawReadingNode(item, baseNum + idx, pKey);
        });
      }
    }
  }

  // Case B: Root array of cards or flat questions
  if (collected.length === 0) {
    const arr = Array.isArray(rawJson)
      ? (rawJson as Record<string, unknown>[])
      : Array.isArray(obj.questions)
      ? (obj.questions as Record<string, unknown>[])
      : Array.isArray(obj.sampleQuestions)
      ? (obj.sampleQuestions as Record<string, unknown>[])
      : Array.isArray(obj.items)
      ? (obj.items as Record<string, unknown>[])
      : Array.isArray(obj.audioUnits)
      ? (obj.audioUnits as Record<string, unknown>[])
      : null;

    if (arr && arr.length > 0) {
      arr.forEach((entry, idx) => {
        if (Array.isArray(entry.questions) || Array.isArray(entry.sampleQuestions)) {
          const entryPart = resolveCanonicalPart(
            String(entry.part ?? entry.category ?? ""),
            idx + 1
          );
          if (entryPart.match(/PART_[1-4]/)) {
            pushRawListeningNode(entry, idx + 1);
          } else {
            pushRawReadingNode(entry, 101 + collected.length);
          }
        } else {
          const explicitNum = Number(entry.questionNumber ?? entry.questionNum);
          const idNum = Number(entry.id);
          const candidateNum =
            Number.isFinite(explicitNum) && explicitNum >= 1 && explicitNum <= 200
              ? explicitNum
              : Number.isFinite(idNum) && idNum >= 1 && idNum <= 200
              ? idNum
              : 0;
          const part = resolveCanonicalPart(
            String(
              entry.partNumber ?? entry.part ?? entry.category ?? ""
            ),
            candidateNum || idx + 1
          );
          const partStart = PART_NUMBER_RANGES[part].start;
          const partCount = collected.filter((q) => q.part === part).length;
          const qNum = candidateNum || partStart + partCount;
          if (part.match(/PART_[1-4]/)) {
            pushRawListeningNode(entry, qNum, part);
          } else {
            pushRawReadingNode(entry, qNum, part);
          }
        }
      });
    }
  }

  const finalQuestions = applyScopeFilterAndRemap(collected, scopePart);
  const fallbackTitle =
    title || fileName.replace(/\.[^.]+$/, "").replace(/[_-]+/g, " ").trim();
  return { title: fallbackTitle, questions: finalQuestions };
}

export function parseRawTextSevenParts(
  rawText: string,
  scopePart: MockImportPartScope = "ALL"
): ParsedMockQuestion[] {
  const lines = rawText.split(/\r?\n/);
  const items: ParsedMockQuestion[] = [];
  let currentPassage = "";
  let currentPassageVi = "";
  let currentExplicitPart: MockImportPartKey | undefined =
    scopePart !== "ALL" ? scopePart : undefined;
  let blockMode: "none" | "passage" | "passageVi" | "transcript" = "none";
  let current: ParsedMockQuestion | null = null;

  const commit = () => {
    if (!current) return;
    items.push(current);
    current = null;
  };

  for (const rawLine of lines) {
    const line = rawLine.trim();
    if (!line) continue;
    const lower = line.toLowerCase();

    const partBannerMatch = line.match(/^\[?part\s*([1-7])\]?[:\s-]*$/i);
    if (partBannerMatch) {
      commit();
      currentExplicitPart = `PART_${partBannerMatch[1]}` as MockImportPartKey;
      blockMode = "none";
      continue;
    }

    if (
      lower.startsWith("[đoạn văn]") ||
      lower.startsWith("[passage]") ||
      lower === "passage:"
    ) {
      commit();
      blockMode = "passage";
      currentPassage = "";
      continue;
    }
    if (lower.startsWith("[bản dịch đoạn văn]") || lower.startsWith("[passage vi]")) {
      blockMode = "passageVi";
      currentPassageVi = "";
      continue;
    }
    if (lower.startsWith("[transcript]") || lower === "transcript:") {
      blockMode = "transcript";
      continue;
    }

    const qMatch = line.match(/^(?:câu\s*|question\s*)?(\d{1,3})[\.\:\)\s]+(.+)/i);
    if (qMatch) {
      commit();
      blockMode = "none";
      const qNum = parseInt(qMatch[1], 10);
      const part = resolveCanonicalPart(currentExplicitPart, qNum);
      const isReading = part.match(/PART_[5-7]/) !== null || qNum >= 101;
      current = {
        questionNum: qNum,
        part,
        questionText: qMatch[2].trim(),
        passage: isReading && currentPassage ? currentPassage : null,
        bilingualPassage: isReading && currentPassageVi ? currentPassageVi : null,
        options: { A: "", B: "", C: "", D: "" },
        correctAnswer: "A",
        explanation: "",
      };
      continue;
    }

    if (current) {
      const optMatch = line.match(/^\(?([A-Da-d])[\.\)\:\s]+(.+)/);
      if (optMatch) {
        const key = optMatch[1].toUpperCase();
        current.options[key] = optMatch[2].trim();
        continue;
      }
      const inlineOpts = line.match(/\(?([A-Da-d])[\.\)]\s*([^\(]+)/g);
      if (inlineOpts && inlineOpts.length >= 2) {
        inlineOpts.forEach((seg) => {
          const m = seg.match(/\(?([A-Da-d])[\.\)]\s*(.+)/);
          if (m && current) current.options[m[1].toUpperCase()] = m[2].trim();
        });
        continue;
      }
      const ansMatch = line.match(
        /^(?:đáp án|answer|key|chọn)[\:\s]+(?:\()?([A-Da-d])(?:\))?/i
      );
      if (ansMatch) {
        current.correctAnswer = ansMatch[1].toUpperCase();
        continue;
      }
      const expMatch = line.match(/^(?:giải thích|lời giải|explanation)[\:\s]+(.+)/i);
      if (expMatch) {
        current.explanation = expMatch[1].trim();
        continue;
      }
      const trMatch = line.match(/^(?:transcript|lời thoại)[\:\s]+(.+)/i);
      if (trMatch) {
        current.transcript = trMatch[1].trim();
        continue;
      }
      const viMatch = line.match(/^(?:dịch|bản dịch|translation)[\:\s]+(.+)/i);
      if (viMatch) {
        current.translation = viMatch[1].trim();
        continue;
      }
      const audioMatch = line.match(/^(?:audio|audiourl)[\:\s]+(.+)/i);
      if (audioMatch) {
        current.audioUrl = audioMatch[1].trim();
        continue;
      }
      const imgMatch = line.match(/^(?:ảnh|image|imageurl)[\:\s]+(.+)/i);
      if (imgMatch) {
        current.imageUrl = imgMatch[1].trim();
        continue;
      }
    }

    if (blockMode === "passage") {
      currentPassage += (currentPassage ? "\n" : "") + line;
    } else if (blockMode === "passageVi") {
      currentPassageVi += (currentPassageVi ? "\n" : "") + line;
    } else if (blockMode === "transcript" && current) {
      current.transcript = (current.transcript ? `${current.transcript}\n` : "") + line;
    }
  }
  commit();
  return applyScopeFilterAndRemap(items, scopePart);
}

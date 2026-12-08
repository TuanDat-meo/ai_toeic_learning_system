import type {
  DictationQuestion,
  TranscriptSegment,
} from "../app/admin/content/listening/types.ts";

export function buildTranscriptSegmentsFromText(
  transcript: string,
  translation?: string,
  totalDurationSeconds?: number
): TranscriptSegment[] {
  const cleanEn = (transcript || "").trim();
  if (!cleanEn) return [];
  const cleanVi = (translation || "").trim();

  const rawEnParts = cleanEn
    .split(/(?<=\.|\?|!)\s+(?=[A-Z(\[])|\r?\n+/)
    .map((s) => s.trim())
    .filter(Boolean);
  const enLines = rawEnParts.length > 0 ? rawEnParts : [cleanEn];

  const viLines = cleanVi
    ? cleanVi
        .split(/(?<=\.|\?|!)\s+|\r?\n+/)
        .map((s) => s.trim())
        .filter(Boolean)
    : [];

  const wordCounts = enLines.map((line) =>
    Math.max(1, line.split(/\s+/).filter(Boolean).length)
  );
  const totalWords = Math.max(1, wordCounts.reduce((acc, w) => acc + w, 0));
  const estimatedTotal =
    totalDurationSeconds &&
    Number.isFinite(totalDurationSeconds) &&
    totalDurationSeconds > 1.5
      ? totalDurationSeconds
      : Math.max(
          3.0,
          Math.round((totalWords * 0.42 + enLines.length * 0.6) * 10) / 10
        );

  let cursor = 0;
  return enLines.map((line, idx) => {
    const match = line.match(
      /^(customer:|client:|man:|woman:|speaker\s*\d*:|m-[a-z]+:|w-[a-z]+:|\([A-Da-d]\))\s*(.*)$/i
    );
    const speaker = match ? match[1].trim().replace(/:$/, "") : undefined;
    const share = wordCounts[idx] / totalWords;
    const dur =
      idx === enLines.length - 1
        ? Math.max(0.8, estimatedTotal - cursor)
        : Math.max(1.2, Math.round(estimatedTotal * share * 10) / 10);
    const startTime = Math.round(cursor * 10) / 10;
    const endTime = Math.round(
      Math.min(estimatedTotal, cursor + dur) * 10
    ) / 10;
    cursor = endTime;

    return {
      id: idx + 1,
      speaker,
      startTime,
      endTime:
        endTime > startTime
          ? endTime
          : Math.round((startTime + 1.5) * 10) / 10,
      text: line,
      translation: viLines[idx] ?? (enLines.length === 1 ? cleanVi : ""),
    };
  });
}

/**
 * Suy luận Part chuẩn của đề thi TOEIC 100 câu theo số thứ tự câu (1-based):
 * Câu 1–6: Part 1 | Câu 7–31: Part 2 | Câu 32–70: Part 3 | Câu 71+: Part 4
 */
export function inferToeicPartByQuestionNumber(
  qNum1Based: number
): DictationQuestion["part"] {
  if (qNum1Based <= 6) return "Part 1";
  if (qNum1Based <= 31) return "Part 2";
  if (qNum1Based <= 70) return "Part 3";
  return "Part 4";
}

export function resolveQuestionPart(
  rawPart: string | undefined,
  idxZeroBased: number,
  totalCount: number,
  defaultPart: DictationQuestion["part"] | "ALL"
): DictationQuestion["part"] {
  const cleaned = (rawPart || "").trim().toUpperCase();
  if (
    cleaned === "PART 1" ||
    cleaned === "PART_1" ||
    cleaned === "P1" ||
    cleaned === "1"
  ) {
    return "Part 1";
  }
  if (
    cleaned === "PART 2" ||
    cleaned === "PART_2" ||
    cleaned === "P2" ||
    cleaned === "2"
  ) {
    return "Part 2";
  }
  if (
    cleaned === "PART 3" ||
    cleaned === "PART_3" ||
    cleaned === "P3" ||
    cleaned === "3"
  ) {
    return "Part 3";
  }
  if (
    cleaned === "PART 4" ||
    cleaned === "PART_4" ||
    cleaned === "P4" ||
    cleaned === "4"
  ) {
    return "Part 4";
  }

  if (defaultPart === "ALL" || totalCount >= 45) {
    return inferToeicPartByQuestionNumber(idxZeroBased + 1);
  }
  return defaultPart;
}

/**
 * Phân tích văn bản dán nhanh (Quick Paste từ Word / PDF / Bảng Excel TSV) thành danh sách câu hỏi Listening
 */
export function parseQuickPastedListeningQuestions(
  rawText: string,
  part: DictationQuestion["part"] | "ALL",
  isDictation: boolean
): DictationQuestion[] {
  const trimmed = rawText.trim();
  if (!trimmed) return [];

  const lines = trimmed.split(/\r?\n/).filter((l) => l.trim().length > 0);
  const tabLines = lines.filter((l) => l.includes("\t"));
  if (tabLines.length >= 1) {
    const rows = lines.map((l) => l.split("\t").map((cell) => cell.trim()));
    const firstRowLower = rows[0].map((c) => c.toLowerCase());
    const hasHeader = firstRowLower.some((c) =>
      [
        "part",
        "phần",
        "transcript",
        "question",
        "audiourl",
        "optiona",
        "correctanswer",
        "lời thoại",
        "câu hỏi",
        "đáp án",
      ].includes(c)
    );
    const hasPartCol =
      hasHeader &&
      (firstRowLower[0] === "part" ||
        firstRowLower[0] === "phần" ||
        firstRowLower[0] === "phần thi");
    const dataRows = hasHeader ? rows.slice(1) : rows;
    if (dataRows.length > 0) {
      return dataRows.map((rawCols, idx): DictationQuestion => {
        const rowPart = resolveQuestionPart(
          hasPartCol ? rawCols[0] : undefined,
          idx,
          dataRows.length,
          part
        );
        const cols = hasPartCol ? rawCols.slice(1) : rawCols;
        if (isDictation) {
          const hasQuizCols = cols.length >= 6 && ["A", "B", "C", "D"].includes((cols[5] || "").toUpperCase().trim());
          if (!hasQuizCols) {
            return {
              id: idx + 1,
              part: rowPart,
              fullTranscript: cols[0] || "",
              vietnameseTranslation: cols[1] || "",
              audioUrl: cols[2] || "",
              imageUrl: cols[3] || "",
              explanation: "",
              segments: buildTranscriptSegmentsFromText(cols[0] || "", cols[1] || ""),
            };
          }
        }
        const qText = cols[0] || "";
        const optA = cols[1] || "";
        const optB = cols[2] || "";
        const optC = cols[3] || "";
        const optD = cols[4] || "";
        const ansRaw = (cols[5] || "A").toUpperCase().trim();
        const correctAnswer: "A" | "B" | "C" | "D" = ["A", "B", "C", "D"].includes(ansRaw)
          ? (ansRaw as "A" | "B" | "C" | "D")
          : "A";
        const translationOrExp = cols[6] || "";
        const fullTranscript =
          cols[7] ||
          `(${optA ? "A" : ""}) ${optA} (B) ${optB} (C) ${optC}${optD ? ` (D) ${optD}` : ""}`.trim();
        return {
          id: idx + 1,
          part: rowPart,
          question: qText,
          options: { A: optA, B: optB, C: optC, D: optD },
          optionTranslations: { A: "", B: "", C: "", D: "" },
          correctAnswer,
          fullTranscript,
          vietnameseTranslation: translationOrExp,
          explanation: translationOrExp,
          audioUrl: cols[8] || "",
          imageUrl: cols[9] || "",
        };
      });
    }
  }

  const blocks = trimmed
    .split(/\n(?=(?:Câu|Question|Q)\s*\d+[\.:\)]|\d{1,3}[\.\)]\s+)/i)
    .map((b) => b.trim())
    .filter(Boolean);

  const effectiveBlocks =
    blocks.length > 1
      ? blocks
      : trimmed
          .split(/\r?\n\s*\r?\n+/)
          .map((b) => b.trim())
          .filter(Boolean);

  return effectiveBlocks.map((block, idx) => {
    const blockLines = block
      .split(/\r?\n/)
      .map((l) => l.trim())
      .filter(Boolean);
    let questionText = "";
    const opts: { A: string; B: string; C: string; D: string } = {
      A: "",
      B: "",
      C: "",
      D: "",
    };
    let correctAnswer: "A" | "B" | "C" | "D" = "A";
    let transcript = "";
    let translation = "";
    let explanation = "";

    for (const line of blockLines) {
      const optMatch = line.match(/^(?:\(\s*([A-D])\s*\)|([A-D])[\.\)])\s*(.+)$/i);
      const ansMatch = line.match(
        /^(?:Answer|Correct|Đáp án|Key)\s*[:\-]?\s*\(?([A-D])\)?/i
      );
      const transMatch = line.match(/^(?:Transcript|Script|Lời thoại)\s*[:\-]\s*(.+)$/i);
      const viMatch = line.match(/^(?:Translation|Dịch|Nghĩa)\s*[:\-]\s*(.+)$/i);
      const expMatch = line.match(/^(?:Explanation|Giải thích)\s*[:\-]\s*(.+)$/i);

      if (ansMatch) {
        correctAnswer = ansMatch[1].toUpperCase() as "A" | "B" | "C" | "D";
      } else if (transMatch) {
        transcript = transMatch[1].trim();
      } else if (viMatch) {
        translation = viMatch[1].trim();
      } else if (expMatch) {
        explanation = expMatch[1].trim();
      } else if (optMatch) {
        const key = (optMatch[1] || optMatch[2]).toUpperCase() as
          | "A"
          | "B"
          | "C"
          | "D";
        opts[key] = optMatch[3].trim();
      } else if (!questionText) {
        questionText = line
          .replace(/^(?:(?:Câu|Question|Q)\s*\d+[\.:\)]|\d{1,3}[\.\)])\s*/i, "")
          .trim();
      } else {
        transcript = transcript ? `${transcript} ${line}` : line;
      }
    }

    if (!transcript) {
      if (opts.A || opts.B || opts.C) {
        transcript = `(A) ${opts.A} (B) ${opts.B} (C) ${opts.C}${opts.D ? ` (D) ${opts.D}` : ""}`.trim();
      } else {
        transcript = questionText;
      }
    }

    const hasOpts = Boolean(opts.A || opts.B || opts.C || opts.D);
    const resolvedBlockPart = resolveQuestionPart(
      undefined,
      idx,
      effectiveBlocks.length,
      part
    );
    return {
      id: idx + 1,
      part: resolvedBlockPart,
      audioUrl: "",
      question: isDictation && !hasOpts ? undefined : questionText,
      options: isDictation && !hasOpts ? undefined : opts,
      optionTranslations:
        isDictation && !hasOpts ? undefined : { A: "", B: "", C: "", D: "" },
      correctAnswer: isDictation && !hasOpts ? undefined : correctAnswer,
      fullTranscript: transcript,
      vietnameseTranslation: translation,
      explanation,
      segments: isDictation
        ? buildTranscriptSegmentsFromText(transcript, translation)
        : undefined,
    };
  });
}

/**
 * Chuyển đổi các dòng từ file Excel (.xlsx) hoặc JSON trong gói .zip thành danh sách DictationQuestion
 */
export function mapStructuredRowsToQuestions(
  rows: Array<Record<string, unknown>>,
  part: DictationQuestion["part"] | "ALL",
  isDictation: boolean
): DictationQuestion[] {
  return rows.map((row, idx) => {
    const getStr = (...keys: string[]): string => {
      for (const k of keys) {
        const foundKey = Object.keys(row).find(
          (rk) => rk.toLowerCase() === k.toLowerCase()
        );
        if (foundKey && row[foundKey] !== undefined && row[foundKey] !== null) {
          return String(row[foundKey]).trim();
        }
      }
      return "";
    };

    const rowPart = resolveQuestionPart(
      getStr("part", "phan", "phanThi"),
      idx,
      rows.length,
      part
    );

    const rawOptions = row.options as Record<string, string> | undefined;
    const optA = rawOptions?.A || getStr("optionA", "A", "dapAnA");
    const optB = rawOptions?.B || getStr("optionB", "B", "dapAnB");
    const optC = rawOptions?.C || getStr("optionC", "C", "dapAnC");
    const optD = rawOptions?.D || getStr("optionD", "D", "dapAnD");
    const ansRaw = (
      getStr("correctAnswer", "answer", "dapAnDung") || "A"
    ).toUpperCase();
    const correctAnswer: "A" | "B" | "C" | "D" = [
      "A",
      "B",
      "C",
      "D",
    ].includes(ansRaw)
      ? (ansRaw as "A" | "B" | "C" | "D")
      : "A";

    const transcript =
      getStr("transcript", "fullTranscript", "script", "loiThoai") ||
      (optA || optB
        ? `(A) ${optA} (B) ${optB} (C) ${optC}${optD ? ` (D) ${optD}` : ""}`.trim()
        : "");
    const translation = getStr(
      "vietnameseTranslation",
      "translation",
      "dichNghia"
    );

    const hasOptions = Boolean(optA || optB || optC || optD);
    const rawOptTrans = row.optionTranslations as
      | Record<string, string>
      | undefined;
    return {
      id: idx + 1,
      part: rowPart,
      audioUrl: getStr("audioUrl", "audio"),
      imageUrl: getStr("imageUrl", "image"),
      question: getStr("question", "questionText", "cauHoi"),
      options:
        isDictation && !hasOptions
          ? undefined
          : { A: optA, B: optB, C: optC, D: optD },
      optionTranslations:
        isDictation && !hasOptions
          ? undefined
          : {
              A: rawOptTrans?.A || getStr("optionTranslationA", "dichA"),
              B: rawOptTrans?.B || getStr("optionTranslationB", "dichB"),
              C: rawOptTrans?.C || getStr("optionTranslationC", "dichC"),
              D: rawOptTrans?.D || getStr("optionTranslationD", "dichD"),
            },
      correctAnswer: isDictation && !hasOptions ? undefined : correctAnswer,
      fullTranscript: transcript,
      vietnameseTranslation: translation,
      explanation: getStr("explanation", "giaiThich"),
      trapNote: getStr("trapNote", "bayDeThi"),
      segments: isDictation
        ? buildTranscriptSegmentsFromText(transcript, translation)
        : undefined,
    };
  });
}

export function inferRelativeMediaUrlFromLocalPath(
  localFileOrUnitId: string,
  year: string,
  testNum: number,
  folderSlug?: string
): { audioUrl?: string; imageUrl?: string } {
  const cleanYear = /^\d{4}$/.test(year) ? year : "2024";
  const basePrefix = folderSlug?.trim()
    ? `/ets_2024_lc/${folderSlug.trim()}`
    : `/ets_${cleanYear}_lc/test_${testNum}`;

  const norm = (localFileOrUnitId || "").replace(/\\/g, "/").trim();
  if (!norm) return {};

  if (/^https?:\/\//i.test(norm) || (norm.startsWith("/") && !norm.startsWith("//"))) {
    return { audioUrl: norm };
  }

  const baseName = norm.split("/").pop() || "";
  if (/\.(mp3|wav|ogg|m4a)$/i.test(baseName)) {
    const q1Match = baseName.match(/^q([1-6])\./i);
    return {
      audioUrl: `${basePrefix}/${baseName}`,
      imageUrl: q1Match ? `${basePrefix}/q${q1Match[1]}.jpg` : undefined,
    };
  }

  const p12Match = norm.match(/P([12])[_-]Q0?(\d{1,2})/i);
  if (p12Match) {
    const pNum = Number(p12Match[1]);
    const qNum = Number(p12Match[2]);
    return {
      audioUrl: `${basePrefix}/q${qNum}.mp3`,
      imageUrl:
        pNum === 1 && qNum >= 1 && qNum <= 6
          ? `${basePrefix}/q${qNum}.jpg`
          : undefined,
    };
  }
  const p3Match = norm.match(/P3[_-]C0?(\d{1,2})/i);
  if (p3Match) {
    return { audioUrl: `${basePrefix}/c${Number(p3Match[1])}.mp3` };
  }
  const p4Match = norm.match(/P4[_-]T0?(\d{1,2})/i);
  if (p4Match) {
    return { audioUrl: `${basePrefix}/talk${Number(p4Match[1])}.mp3` };
  }
  return {};
}

const TRANSCRIPT_COMPARE_STOPWORDS = new Set([
  "the",
  "and",
  "are",
  "was",
  "were",
  "for",
  "with",
  "from",
  "that",
  "this",
  "into",
  "onto",
  "some",
  "has",
  "have",
  "been",
  "being",
]);

/**
 * Phát hiện nhanh trường hợp Transcript và các lựa chọn (A)-(D) bị lệch nội dung nhau
 * (ví dụ: JSON nguồn ghép nhầm câu A khác với transcript A) để buộc AI Whisper nghe lại audio thật.
 */
export function isListeningTranscriptMismatchedWithOptions(
  transcript?: string | null,
  options?: Record<string, string> | null
): boolean {
  const cleanTranscript = (transcript || "").replace(/\r?\n/g, " ").trim();
  const optA = (options?.A || "").trim();
  const optB = (options?.B || "").trim();
  if (!cleanTranscript || optA.length < 5 || optB.length < 5) return false;

  const idxA = cleanTranscript.search(/\(\s*A\s*\)/i);
  const idxB = cleanTranscript.search(/\(\s*B\s*\)/i);
  if (idxA === -1 || idxB <= idxA) return false;

  const clauseA = cleanTranscript
    .slice(idxA, idxB)
    .replace(/^\(\s*A\s*\)\s*/i, "")
    .trim();

  const extractContentWords = (text: string): string[] =>
    (text.toLowerCase().match(/[a-z]{3,}/g) || []).filter(
      (w) => !TRANSCRIPT_COMPARE_STOPWORDS.has(w)
    );

  const tWords = extractContentWords(clauseA);
  const oWords = extractContentWords(optA);
  if (tWords.length < 2 || oWords.length < 2) return false;

  const tSet = new Set(tWords);
  const overlap = oWords.filter((w) => tSet.has(w)).length;
  return overlap === 0;
}

export interface UploadedMediaDescriptor {
  fileName: string;
  url: string;
  mediaType: "audio" | "image";
}

function stripFilenameContextTokens(rawName: string): string {
  return rawName
    .replace(/\.(mp3|wav|m4a|ogg|webm|png|jpe?g|webp)$/i, "")
    .toLowerCase()
    .replace(/(?:^|[\s_-])(?:ets|vol|test|bo[\s_-]?de|de)[\s_-]*\d+\b/gi, " ")
    .replace(/\b20[1-3]\d\b/g, " ")
    .replace(/\s+/g, "_")
    .replace(/^_+|_+$/g, "");
}

function extractExplicitRanges(cleanName: string): Array<[number, number]> {
  const ranges: Array<[number, number]> = [];
  const regex =
    /(?:^|[^0-9a-z])(?:q|g|p[1-4][_-]?q?|cau|pic|photo|img|track)?0*(\d{1,3})[\s_-]+(?:q|g|cau|to|den)?0*(\d{1,3})(?:[^0-9]|$)/gi;
  let m: RegExpExecArray | null = null;
  while ((m = regex.exec(cleanName)) !== null) {
    const start = Number(m[1]);
    const end = Number(m[2]);
    if (
      Number.isFinite(start) &&
      Number.isFinite(end) &&
      start > 0 &&
      end > start &&
      end - start <= 5 &&
      end <= 100
    ) {
      ranges.push([start, end]);
    }
  }
  return ranges;
}

function extractTaggedPart(cleanName: string): 1 | 2 | 3 | 4 | null {
  const m = cleanName.match(/(?:^|[^0-9a-z])(?:p|part)[\s_-]*([1-4])(?:[^0-9]|$)/i);
  if (!m) return null;
  return Number(m[1]) as 1 | 2 | 3 | 4;
}

function hasExplicitQuestionToken(cleanName: string, targetNum: number): boolean {
  const re = new RegExp(
    `(?:^|[^0-9a-z])(?:q|ques|question|cau|img|image|pic|photo|audio|track|p[1-4][_-]?q?|part[1-4][_-]?q?)[\\s_-]*0*${targetNum}(?:[^0-9]|$)`,
    "i"
  );
  if (re.test(cleanName)) return true;
  const bareRe = new RegExp(`(?:^|[_-])${targetNum}(?:[_-]|$)`);
  const cleanWithoutPart = cleanName.replace(/(?:^|[^0-9a-z])(?:p|part)[\s_-]*[1-4](?:[^0-9]|$)/gi, "_");
  return bareRe.test(`_${cleanWithoutPart}_`) && new RegExp(`(?:^|[_-])0*${targetNum}(?:[_-]|$)`).test(`_${cleanWithoutPart}_`);
}

function matchSingleUploadedMedia(
  items: UploadedMediaDescriptor[],
  qGlobalNum1Based: number,
  partNum: 1 | 2 | 3 | 4,
  kind: "audio" | "image"
): string | undefined {
  if (items.length === 0) return undefined;

  const localNum =
    partNum === 1
      ? qGlobalNum1Based
      : partNum === 2
      ? qGlobalNum1Based - 6
      : partNum === 3
      ? qGlobalNum1Based - 31
      : qGlobalNum1Based - 70;

  const groupIdx =
    partNum === 3 && qGlobalNum1Based >= 32
      ? Math.floor((qGlobalNum1Based - 32) / 3) + 1
      : partNum === 4 && qGlobalNum1Based >= 71
      ? Math.floor((qGlobalNum1Based - 71) / 3) + 1
      : null;

  const groupStart =
    partNum === 3 && groupIdx
      ? 32 + (groupIdx - 1) * 3
      : partNum === 4 && groupIdx
      ? 71 + (groupIdx - 1) * 3
      : null;

  const cleanedItems = items.map((item) => ({
    item,
    clean: stripFilenameContextTokens(item.fileName),
  }));

  // 1. Explicit range tag e.g. q62_64.png, 32-34.mp3, g95_97.jpg
  for (const { item, clean } of cleanedItems) {
    const ranges = extractExplicitRanges(clean);
    if (ranges.some(([s, e]) => qGlobalNum1Based >= s && qGlobalNum1Based <= e)) {
      return item.url;
    }
  }

  // 2. Explicit global question tag (respecting explicit part tags if present)
  for (const { item, clean } of cleanedItems) {
    const taggedPart = extractTaggedPart(clean);
    if (taggedPart && taggedPart !== partNum) continue;
    if (hasExplicitQuestionToken(clean, qGlobalNum1Based)) {
      return item.url;
    }
  }

  // 3. Part-local tagged filenames e.g. p2_q1.mp3 -> Q7, part1_03.png -> Q3
  if (localNum >= 1) {
    for (const { item, clean } of cleanedItems) {
      const taggedPart = extractTaggedPart(clean);
      if (taggedPart !== partNum) continue;
      if (hasExplicitQuestionToken(clean, localNum)) {
        return item.url;
      }
    }
  }

  // 4. Part 3 / Part 4 conversation or talk group names e.g. c1.mp3, conv02.mp3, talk3.mp3
  if (groupIdx) {
    for (const { item, clean } of cleanedItems) {
      const taggedPart = extractTaggedPart(clean);
      if (partNum === 3) {
        if (taggedPart && taggedPart !== 3) continue;
        const cRe = new RegExp(
          `(?:^|[^0-9a-z])(?:c|conv|conversation|doan)[\\s_-]*0*${groupIdx}(?:[^0-9]|$)`,
          "i"
        );
        const p3Re = new RegExp(`(?:^|[^0-9a-z])p3[\\s_-]*(?:c|t|g)?0*${groupIdx}(?:[^0-9]|$)`, "i");
        if (cRe.test(clean) || p3Re.test(clean)) {
          return item.url;
        }
      } else if (partNum === 4) {
        if (taggedPart && taggedPart !== 4) continue;
        const tRe = new RegExp(
          `(?:^|[^0-9a-z])(?:talk|monologue|p4[_-]?t|t)[\\s_-]*0*${groupIdx}(?:[^0-9]|$)`,
          "i"
        );
        if (tRe.test(clean)) {
          return item.url;
        }
      }
    }

    // For audio in Part 3 / 4: share groupStart file (e.g. q32.mp3) with q33 & q34 ONLY if distinct per-Q tracks do not exist
    if (kind === "audio" && groupStart && qGlobalNum1Based > groupStart) {
      const hasDistinctPerQuestion = cleanedItems.some(({ clean }) =>
        hasExplicitQuestionToken(clean, groupStart + 1) ||
        hasExplicitQuestionToken(clean, groupStart + 2)
      );
      if (!hasDistinctPerQuestion) {
        for (const { item, clean } of cleanedItems) {
          const taggedPart = extractTaggedPart(clean);
          if (taggedPart && taggedPart !== partNum) continue;
          if (hasExplicitQuestionToken(clean, groupStart)) {
            return item.url;
          }
        }
      }
    }
  }

  // 5. Part-local bare numbering (e.g. track01.mp3 / 01.mp3) ONLY when files do not use global q1..q100 tags or belong to a different part
  if (
    localNum >= 1 &&
    !(kind === "image" && partNum === 2) &&
    items.length <= (partNum === 1 ? 6 : partNum === 2 ? 25 : partNum === 3 ? 39 : 30)
  ) {
    const anyTaggedOtherPart = cleanedItems.some(({ clean }) => {
      const tp = extractTaggedPart(clean);
      return tp !== null && tp !== partNum;
    });
    const anyGlobalQPrefix = cleanedItems.some(({ clean }) =>
      /(?:^|[^a-z0-9])(?:q|ques|question|cau|img|image|pic|photo)[\s_-]*0*\d+/i.test(clean)
    );
    const anyGlobalBeyondLocal = cleanedItems.some(({ clean }) => {
      const m = clean.match(/(?:^|[^0-9])0*(\d{1,3})(?:[^0-9]|$)/);
      const n = m ? Number(m[1]) : 0;
      return n > (partNum === 1 ? 6 : 25);
    });
    if (!anyTaggedOtherPart && !(partNum > 1 && anyGlobalQPrefix) && !anyGlobalBeyondLocal) {
      for (const { item, clean } of cleanedItems) {
        if (hasExplicitQuestionToken(clean, localNum)) {
          return item.url;
        }
      }
    }
  }

  // 6. Safe positional fallback ONLY when files have no explicit q/c/talk/range numbering and batch matches full count or generic tracks
  const hasAnyExplicitTag = cleanedItems.some(
    ({ clean }) =>
      extractExplicitRanges(clean).length > 0 ||
      /(?:^|[^0-9a-z])(?:q|ques|question|cau|c|conv|talk|p[1-4]|part[1-4]|pic|photo|img)[\s_-]*\d+/i.test(clean)
  );
  if (!hasAnyExplicitTag) {
    if (kind === "audio" && qGlobalNum1Based - 1 < items.length) {
      return items[qGlobalNum1Based - 1].url;
    }
    if (kind === "image" && partNum === 1 && qGlobalNum1Based - 1 < items.length) {
      return items[qGlobalNum1Based - 1].url;
    }
  }

  return undefined;
}

/**
 * Gán Audio & Ảnh đã upload cho từng câu Listening theo tên file chuẩn Listening Admin.
 * Không gán nhầm chéo Part / nhầm file có prefix test_9, ets_2024,... hoặc lệch sang ảnh khi chỉ upload subset.
 */
export function matchUploadedMediaForListeningQuestion(
  qGlobalNum1Based: number,
  part: DictationQuestion["part"] | string,
  uploadedMedia: UploadedMediaDescriptor[],
  longAudioSliceUrl?: string
): { audioUrl?: string; imageUrl?: string } {
  const audios = uploadedMedia.filter((m) => m.mediaType === "audio");
  const images = uploadedMedia.filter((m) => m.mediaType === "image");

  const normPart = String(part || "").toUpperCase();
  const partNum: 1 | 2 | 3 | 4 =
    normPart.includes("1")
      ? 1
      : normPart.includes("2")
      ? 2
      : normPart.includes("3")
      ? 3
      : normPart.includes("4")
      ? 4
      : qGlobalNum1Based <= 6
      ? 1
      : qGlobalNum1Based <= 31
      ? 2
      : qGlobalNum1Based <= 70
      ? 3
      : 4;

  const matchedAudio =
    matchSingleUploadedMedia(audios, qGlobalNum1Based, partNum, "audio") ||
    longAudioSliceUrl ||
    undefined;
  const matchedImage = matchSingleUploadedMedia(images, qGlobalNum1Based, partNum, "image");

  return { audioUrl: matchedAudio, imageUrl: matchedImage };
}

/**
 * Tính số segment cần cắt khi Admin upload 1 file Audio dài cho Part 1-4:
 * - Part 1 & Part 2: mỗi câu 1 segment.
 * - Part 3 & Part 4: gộp mỗi nhóm 3 câu (1 hội thoại / 1 bài nói) dùng chung 1 segment.
 * Ví dụ trọn bộ 100 câu Listening => 6 + 25 + 13 + 10 = 54 segments thay vì 100 segments.
 */
export function computeListeningLongAudioGroups(
  items: Array<{ part?: string | null; questionNum?: number | null; id?: number | null }>
): { totalSlices: number; groupIndexPerItem: number[] } {
  if (items.length === 0) {
    return { totalSlices: 0, groupIndexPerItem: [] };
  }

  const groupIndexPerItem: number[] = [];
  const keyToSliceIdx = new Map<string, number>();
  let part3FallbackSeq = 0;
  let part4FallbackSeq = 0;

  for (let i = 0; i < items.length; i++) {
    const raw = items[i];
    const rawNum = Number(raw.questionNum ?? raw.id ?? i + 1) || i + 1;
    const pRaw = String(raw.part || "").toUpperCase();
    const pNum: 1 | 2 | 3 | 4 =
      pRaw.includes("1")
        ? 1
        : pRaw.includes("2")
        ? 2
        : pRaw.includes("3")
        ? 3
        : pRaw.includes("4")
        ? 4
        : rawNum <= 6
        ? 1
        : rawNum <= 31
        ? 2
        : rawNum <= 70
        ? 3
        : 4;

    let groupKey: string;
    if (pNum === 3) {
      const grp =
        rawNum >= 32 && rawNum <= 70
          ? Math.floor((rawNum - 32) / 3)
          : Math.floor(part3FallbackSeq / 3);
      part3FallbackSeq += 1;
      groupKey = `P3_${grp}`;
    } else if (pNum === 4) {
      const grp =
        rawNum >= 71 && rawNum <= 100
          ? Math.floor((rawNum - 71) / 3)
          : Math.floor(part4FallbackSeq / 3);
      part4FallbackSeq += 1;
      groupKey = `P4_${grp}`;
    } else {
      groupKey = `P${pNum}_Q${i}_${rawNum}`;
    }

    let sliceIdx = keyToSliceIdx.get(groupKey);
    if (sliceIdx === undefined) {
      sliceIdx = keyToSliceIdx.size;
      keyToSliceIdx.set(groupKey, sliceIdx);
    }
    groupIndexPerItem.push(sliceIdx);
  }

  return {
    totalSlices: keyToSliceIdx.size,
    groupIndexPerItem,
  };
}

export interface AudioContentComparisonResult {
  status: "matched" | "mismatch" | "missing_reference";
  similarityPercent: number;
  overlapCount: number;
  referenceWordCount: number;
  heardWordCount: number;
  note: string;
}

const AUDIT_STOPWORDS = new Set([
  ...TRANSCRIPT_COMPARE_STOPWORDS,
  "look",
  "picture",
  "photograph",
  "marked",
  "number",
  "question",
  "questions",
  "following",
  "conversation",
  "talk",
  "best",
  "describes",
  "statement",
  "answer",
  "sheet",
  "man",
  "woman",
  "people",
  "they",
  "there",
  "what",
  "where",
  "when",
  "which",
  "who",
  "why",
  "how",
  "about",
  "could",
  "would",
  "should",
  "will",
  "have",
  "this",
  "that",
  "from",
  "your",
  "please",
]);

function extractAuditKeywords(text: string): string[] {
  return (text || "")
    .toLowerCase()
    .replace(/\(\s*[a-d]\s*\)/gi, " ")
    .match(/[a-z]{3,}/g)
    ?.filter((w) => !AUDIT_STOPWORDS.has(w)) ?? [];
}

/**
 * So sánh lời thoại thực tế do AI Whisper nghe từ file Audio với nội dung câu hỏi đã import
 * (Transcript + câu hỏi + A/B/C/D) cho cả 4 Part 1, 2, 3, 4 để phát hiện câu bị lệch âm thanh.
 */
export function compareHeardAudioWithQuestionContent(params: {
  part?: string | null;
  heardTranscript: string;
  importedTranscript?: string | null;
  questionText?: string | null;
  options?: Record<string, string> | null;
}): AudioContentComparisonResult {
  const { part, heardTranscript, importedTranscript, questionText, options } = params;
  const heardWords = Array.from(new Set(extractAuditKeywords(heardTranscript)));
  const normPart = String(part || "").toUpperCase();
  const isPart3Or4 = normPart.includes("3") || normPart.includes("4");

  const optionsBlock = [
    options?.A || "",
    options?.B || "",
    options?.C || "",
    options?.D || "",
  ]
    .join(" ")
    .trim();

  const cleanImportedTranscript = (importedTranscript || "").trim();
  const transcriptWords = extractAuditKeywords(cleanImportedTranscript);

  // Part 1 & 2 đọc trực tiếp đáp án trong băng; Part 3 & 4 đối chiếu chủ yếu với Transcript hội thoại/bài nói
  const referenceText = isPart3Or4
    ? transcriptWords.length >= 4
      ? cleanImportedTranscript
      : `${cleanImportedTranscript} ${questionText || ""} ${optionsBlock}`
    : `${cleanImportedTranscript} ${questionText || ""} ${optionsBlock}`;

  const refWords = Array.from(new Set(extractAuditKeywords(referenceText)));

  if (refWords.length < 2 || heardWords.length === 0) {
    return {
      status: "missing_reference",
      similarityPercent: 0,
      overlapCount: 0,
      referenceWordCount: refWords.length,
      heardWordCount: heardWords.length,
      note: "Chưa có Transcript hoặc đáp án tham chiếu để đối chiếu tự động.",
    };
  }

  const refSet = new Set(refWords);
  let overlapCount = 0;
  for (const w of heardWords) {
    if (refSet.has(w)) overlapCount += 1;
  }

  const denom = Math.max(1, Math.min(heardWords.length, refWords.length));
  const similarityPercent = Math.min(100, Math.round((overlapCount / denom) * 100));
  const isMatch = similarityPercent >= 32 || overlapCount >= 4;

  return {
    status: isMatch ? "matched" : "mismatch",
    similarityPercent,
    overlapCount,
    referenceWordCount: refWords.length,
    heardWordCount: heardWords.length,
    note: isMatch
      ? `Âm thanh MP3 khớp với nội dung đã import (${similarityPercent}%).`
      : `Cảnh báo: Nội dung AI nghe được từ MP3 khác biệt với câu hỏi hiện tại (chỉ khớp ${similarityPercent}%).`,
  };
}

/**
 * Phân tích chủ thể mà 4 đáp án A/B/C/D của Part 1 đang nhắc tới
 * để phát hiện trường hợp ảnh chụp (nam/nữ/không có người) lệch hoàn toàn với Audio.
 */
export function evaluatePart1SubjectExpectation(optionTexts: string[]): {
  expectsWomanOnly: boolean;
  expectsManOnly: boolean;
  allRequirePeople: boolean;
  majorityRequirePeople: boolean;
  noOptionsMentionPeople: boolean;
} {
  const clean = optionTexts.map((t) => (t || "").trim()).filter(Boolean);
  if (clean.length < 2) {
    return {
      expectsWomanOnly: false,
      expectsManOnly: false,
      allRequirePeople: false,
      majorityRequirePeople: false,
      noOptionsMentionPeople: false,
    };
  }
  const womanRe = /\b(?:woman|women|lady|girl|she(?:'s|\s+is)?)\b/i;
  const manRe = /\b(?:man|men|gentleman|boy|he(?:'s|\s+is)?)\b/i;
  const groupRe =
    /\b(?:people|persons|workers|employees|customers|passengers|guests|diners|pedestrians|they(?:'re|\s+are)?|group|crowd|men\s+and\s+women)\b/i;
  const personRe =
    /\b(?:man|woman|men|women|lady|girl|gentleman|boy|person|people|someone|somebody|worker|employee|customer|passenger|driver|waiter|waitress|chef|clerk|receptionist|he|she|they)\b/i;

  const expectsWomanOnly = clean.every(
    (t) => womanRe.test(t) && !manRe.test(t) && !groupRe.test(t)
  );
  const expectsManOnly = clean.every(
    (t) => manRe.test(t) && !womanRe.test(t) && !groupRe.test(t)
  );
  const peopleCount = clean.filter((t) => personRe.test(t)).length;
  const allRequirePeople = clean.length >= 3 && peopleCount === clean.length;
  const majorityRequirePeople =
    clean.length >= 3 && peopleCount >= Math.max(3, clean.length - 1);
  const noOptionsMentionPeople = clean.length >= 3 && peopleCount === 0;

  return {
    expectsWomanOnly,
    expectsManOnly,
    allRequirePeople,
    majorityRequirePeople,
    noOptionsMentionPeople,
  };
}

/**
 * Quyết định có giữ nguyên đáp án đúng đã có sẵn hay cho AI/heuristic suy luận lại.
 * Luôn giữ nguyên khi caller gắn `autoDetectAnswer: false` hoặc câu hỏi import
 * đã có đủ phương án A-C(/D), đáp án hợp lệ và giải thích chi tiết.
 */
export function shouldPreserveImportedAnswerKey(params: {
  part?: string;
  options?: { A?: string; B?: string; C?: string; D?: string };
  correctAnswer?: string;
  autoDetectAnswer?: boolean;
  forceRedetectAnswer?: boolean;
  existingExplanation?: string;
}): boolean {
  if (params.forceRedetectAnswer) return false;
  if (params.autoDetectAnswer === false) return true;

  const part = params.part || "Part 1";
  const rawKey = (params.correctAnswer || "").trim().toUpperCase();
  const normalizedKey =
    rawKey === "A" || rawKey === "B" || rawKey === "C" || rawKey === "D" ? rawKey : "";
  if (!normalizedKey) return false;
  if (part === "Part 2" && normalizedKey === "D") return false;

  const opts = params.options;
  const hasCoreOptions = Boolean(
    opts?.A?.trim() &&
      opts?.B?.trim() &&
      opts?.C?.trim() &&
      (part === "Part 2" || opts?.D?.trim())
  );
  if (!hasCoreOptions) return false;

  return Boolean(params.existingExplanation?.trim());
}

export interface ListeningQuestionAiAudit {
  audioStatus: "matched" | "repaired" | "mismatch" | "file_verified" | "missing";
  audioSimilarityPercent?: number;
  imageStatus: "matched" | "swapped_fixed" | "mismatch" | "file_verified" | "missing" | "na";
  imageConfidencePercent?: number;
  contentStatus: "matched" | "incomplete";
  answerStatus: "verified" | "low_confidence" | "needs_review";
  note?: string;
}

/**
 * Tạo URL nghe thăm dò nhanh (mặc định 14 giây đầu) cho các file Part 3/4 dài
 * để AI kiểm tra chéo âm thanh ↔ transcript cực nhẹ mà vẫn bảo toàn mốc #t=start nếu có.
 */
export function buildFastAudioProbeUrl(rawUrl: string, probeSeconds = 14): string {
  const clean = (rawUrl || "").trim();
  if (!clean) return "";
  const hashIdx = clean.indexOf("#");
  if (hashIdx === -1) {
    return `${clean}#t=0,${Math.max(4, probeSeconds)}`;
  }
  const base = clean.slice(0, hashIdx);
  const frag = clean.slice(hashIdx + 1);
  const m = frag.match(/^t=(\d+(?:\.\d+)?)(?:,(\d+(?:\.\d+)?))?/i);
  if (!m) return `${base}#t=0,${Math.max(4, probeSeconds)}`;
  const start = Math.max(0, Number(m[1]) || 0);
  const end = m[2] !== undefined ? Number(m[2]) : start + probeSeconds;
  const cappedEnd = Math.min(end, start + Math.max(4, probeSeconds));
  return `${base}#t=${start},${cappedEnd}`;
}

export function summarizeListeningAuditMap(
  auditMap: Record<string, ListeningQuestionAiAudit>
): {
  totalTested: number;
  audioMatchedCount: number;
  imageExpectedCount: number;
  imageMatchedCount: number;
  contentMatchedCount: number;
  answerVerifiedCount: number;
  issueCount: number;
} {
  const values = Object.values(auditMap);
  let audioMatchedCount = 0;
  let imageExpectedCount = 0;
  let imageMatchedCount = 0;
  let contentMatchedCount = 0;
  let answerVerifiedCount = 0;
  let issueCount = 0;

  for (const item of values) {
    const audioOk =
      item.audioStatus === "matched" ||
      item.audioStatus === "repaired" ||
      item.audioStatus === "file_verified";
    if (audioOk) audioMatchedCount += 1;

    if (item.imageStatus !== "na") {
      imageExpectedCount += 1;
      if (
        item.imageStatus === "matched" ||
        item.imageStatus === "swapped_fixed" ||
        item.imageStatus === "file_verified"
      ) {
        imageMatchedCount += 1;
      }
    }

    if (item.contentStatus === "matched") contentMatchedCount += 1;
    if (item.answerStatus === "verified") answerVerifiedCount += 1;

    const hasIssue =
      item.audioStatus === "mismatch" ||
      item.audioStatus === "missing" ||
      item.imageStatus === "mismatch" ||
      item.imageStatus === "missing" ||
      item.contentStatus === "incomplete" ||
      item.answerStatus !== "verified";
    if (hasIssue) issueCount += 1;
  }

  return {
    totalTested: values.length,
    audioMatchedCount,
    imageExpectedCount,
    imageMatchedCount,
    contentMatchedCount,
    answerVerifiedCount,
    issueCount,
  };
}

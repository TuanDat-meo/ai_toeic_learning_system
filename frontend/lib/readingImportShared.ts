import type {
  ReadingSubPassage,
  SampleQuestion,
  VocabItem,
} from "../app/admin/content/reading/types.ts";
import type { MockTestImportQuestionInput } from "./api/mockTests.ts";
import {
  PART_NUMBER_RANGES,
  deduplicateMockQuestions,
  parseJsonSevenParts,
  type MockImportPartKey,
  type ParsedMockQuestion,
} from "./mockTestImportParser.ts";

export type ReadingPartTargetScope = "AUTO_ALL" | "PART_5" | "PART_6" | "PART_7";

export interface ReadingParseOutcome {
  title?: string;
  detectedParts: MockImportPartKey[];
  questions: MockTestImportQuestionInput[];
  warnings: string[];
}

export const READING_CSV_TEMPLATE =
  'cau_so,de_bai_tieng_anh,ban_dich_tieng_viet,dap_an_a,dap_an_b,dap_an_c,dap_an_d,dap_an_dung,giai_thich_chi_tiet,tu_vung,doan_van,ban_dich_doan_van\n' +
  '101,"Ms. Kim requested that all budget reports be submitted ------- Friday afternoon.","Bà Kim yêu cầu tất cả báo cáo ngân sách phải được nộp trước chiều thứ Sáu.","by","at","until","for","A","Cụm chỉ hạn chót: by + mốc thời gian.","submit (/səbˈmɪt/): nộp; budget (/ˈbʌdʒɪt/): ngân sách","",""\n' +
  '131,"Chọn từ thích hợp nhất cho chỗ trống [131].","Chọn từ thích hợp nhất cho chỗ trống [131].","announce","announces","announced","announcing","A","Sau will cần động từ nguyên mẫu.","expand (/ɪkˈspænd/): mở rộng","Dear Team, We will [131] ------- our new office expansion next month.","Kính gửi cả nhóm, Chúng tôi sẽ [131] ------- kế hoạch mở rộng văn phòng mới vào tháng tới."\n' +
  '147,"What is the main purpose of this notice?","Mục đích chính của thông báo này là gì?","To recruit staff","To relocate the office","To update store hours","To launch a new menu","C","Thông báo đề cập đến việc thay đổi giờ mở cửa cuối tuần.","relocate (/ˌriːˈloʊkeɪt/): di dời","NOTICE: Starting June 1, our store will remain open until 9:00 PM on weekends.","THÔNG BÁO: Từ ngày 1/6, cửa hàng sẽ mở cửa đến 21:00 vào cuối tuần."';

export function normalizeCsvHeader(raw: string): string {
  return raw
    .replace(/^\uFEFF/, "")
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .replace(/đ/g, "d")
    .replace(/Đ/g, "D")
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "");
}

export function parseCsvRows(text: string): string[][] {
  const cleanText = text.replace(/^\uFEFF/, "");
  const rows: string[][] = [];
  let currentRow: string[] = [];
  let currentField = "";
  let inQuotes = false;

  for (let i = 0; i < cleanText.length; i++) {
    const ch = cleanText[i];
    if (inQuotes) {
      if (ch === '"') {
        if (cleanText[i + 1] === '"') {
          currentField += '"';
          i++;
        } else {
          inQuotes = false;
        }
      } else {
        currentField += ch;
      }
    } else if (ch === '"') {
      inQuotes = true;
    } else if (ch === ",") {
      currentRow.push(currentField.trim());
      currentField = "";
    } else if (ch === "\r" || ch === "\n") {
      if (ch === "\r" && cleanText[i + 1] === "\n") i++;
      currentRow.push(currentField.trim());
      if (currentRow.some((cell) => cell.length > 0)) {
        rows.push(currentRow);
      }
      currentRow = [];
      currentField = "";
    } else {
      currentField += ch;
    }
  }
  currentRow.push(currentField.trim());
  if (currentRow.some((cell) => cell.length > 0)) {
    rows.push(currentRow);
  }
  return rows;
}

function parseReadingVocabToken(raw: string): VocabItem | null {
  const clean = raw.replace(/^[\-\•\*\d\.]+\s*/, "").trim();
  if (!clean) return null;

  let word = "";
  let pos = "n";
  let ipa = "";
  let meaning = "";

  const ipaMatch = clean.match(/\/([^\/]+)\//);
  if (ipaMatch) ipa = `/${ipaMatch[1].trim()}/`;
  const posMatch = clean.match(/\((n|v|adj|adv|prep|conj)[^\)]*\)/i);
  if (posMatch) pos = posMatch[1].toLowerCase();

  const stripped = clean
    .replace(/\(\s*\/[^\/]+\/\s*\)/g, "")
    .replace(/\/([^\/]+)\//g, "")
    .replace(/\((?:n|v|adj|adv|prep|conj)[^\)]*\)/gi, "")
    .replace(/\(\s*\)/g, "")
    .trim();
  const split = stripped.split(/[\:\-\=]\s*(.+)/);
  if (split.length >= 2) {
    word = split[0].trim();
    meaning = split[1].trim();
  } else {
    word = stripped;
  }

  word = word.replace(/[\(\)\[\]]/g, "").trim();
  if (!word || !/^[a-zA-Z][a-zA-Z\s'\-]*$/.test(word)) return null;

  return {
    word,
    pos,
    level: "B1",
    ipa,
    meaning,
  };
}

export function parseReadingBulkVocabList(raw: string): VocabItem[] {
  return raw
    .split(/[,;]/)
    .map((part) => parseReadingVocabToken(part))
    .filter((item): item is VocabItem => item !== null);
}

export function formatSubPassagesText(
  passages?: ReadingSubPassage[],
  useVietnamese = false
): string | null {
  if (!Array.isArray(passages) || passages.length === 0) return null;
  const joined = passages
    .map((p) => {
      const label = String(p?.label || "").trim();
      const body = String(useVietnamese ? p?.textVi || "" : p?.text || "").trim();
      if (!body) return "";
      return (label ? `[${label}]\n` : "") + body;
    })
    .filter(Boolean)
    .join("\n\n")
    .trim();
  return joined || null;
}

export function classifyReadingQuestionPart(
  q: {
    questionNum?: string | number;
    question?: string;
    questionText?: string;
    passageText?: string;
    passage?: string | null;
    part?: string;
  },
  preferredScope: ReadingPartTargetScope = "AUTO_ALL",
  totalInBatch = 1
): "PART_5" | "PART_6" | "PART_7" {
  if (preferredScope !== "AUTO_ALL") {
    return preferredScope;
  }

  const rawPart = String(q.part || "")
    .toUpperCase()
    .replace(/[\s_-]+/g, "");
  if (rawPart.includes("PART5") || rawPart === "5") return "PART_5";
  if (rawPart.includes("PART6") || rawPart === "6") return "PART_6";
  if (rawPart.includes("PART7") || rawPart === "7") return "PART_7";

  const num = parseInt(String(q.questionNum || "").replace(/\D+/g, ""), 10);
  if (Number.isFinite(num)) {
    if (num >= 101 && num <= 130) return "PART_5";
    if (num >= 131 && num <= 146) return "PART_6";
    if (num >= 147 && num <= 200) return "PART_7";
  }

  const text = String(q.question || q.questionText || "");
  const passage = String(q.passageText || q.passage || "").trim();
  if (/\[1[3-4]\d\]/.test(text) || /___+/.test(passage)) {
    return "PART_6";
  }
  if (passage.length > 20) {
    return totalInBatch <= 16 && /\[?\d{2,3}\]?/.test(passage) ? "PART_6" : "PART_7";
  }
  return "PART_5";
}

function formatReadingExplanation(
  baseExplanation?: string,
  steps?: { title: string; desc: string }[]
): string {
  const clean = String(baseExplanation || "").trim();
  if (!Array.isArray(steps) || steps.length === 0) return clean;
  const stepsText = steps
    .map((s, idx) => {
      const title = String(s?.title || `Bước ${idx + 1}`).trim();
      const desc = String(s?.desc || "").trim();
      return desc ? `${title}: ${desc}` : title;
    })
    .filter(Boolean)
    .join("\n");
  if (!stepsText) return clean;
  if (!clean) return stepsText;
  if (clean.includes("Bước 1")) return clean;
  return `${clean}\n\n${stepsText}`;
}

export function normalizeSampleQuestionsToMockReading(
  sampleQuestions: SampleQuestion[],
  options?: {
    title?: string;
    cardPassage?: string;
    cardPassageVi?: string;
    cardPassages?: ReadingSubPassage[];
    preferredScope?: ReadingPartTargetScope;
  }
): ReadingParseOutcome {
  const preferredScope = options?.preferredScope ?? "AUTO_ALL";
  const rawCount = sampleQuestions.length;
  const fallbackPassage =
    options?.cardPassage?.trim() ||
    formatSubPassagesText(options?.cardPassages, false) ||
    undefined;
  const fallbackPassageVi =
    options?.cardPassageVi?.trim() ||
    formatSubPassagesText(options?.cardPassages, true) ||
    undefined;

  const counters: Record<"PART_5" | "PART_6" | "PART_7", number> = {
    PART_5: 0,
    PART_6: 0,
    PART_7: 0,
  };

  const letters = ["A", "B", "C", "D"];
  const mapped: ParsedMockQuestion[] = sampleQuestions.map((sq, idx) => {
    const part = classifyReadingQuestionPart(sq, preferredScope, rawCount);
    const range = PART_NUMBER_RANGES[part];
    const parsedNum = parseInt(String(sq.questionNum || "").replace(/\D+/g, ""), 10);
    const isCanonicalForPart =
      Number.isFinite(parsedNum) && parsedNum >= range.start && parsedNum <= range.end;
    const questionNum = isCanonicalForPart
      ? parsedNum
      : range.start + counters[part];
    counters[part] += 1;

    const opts: Record<string, string> = {};
    letters.forEach((l, i) => {
      opts[l] = sq.options?.[i] || "";
    });

    const optTrans: Record<string, string> = {};
    if (Array.isArray(sq.optionMeanings)) {
      letters.forEach((l, i) => {
        if (sq.optionMeanings?.[i]) optTrans[l] = sq.optionMeanings[i];
      });
    }

    const ans = letters[Math.max(0, Math.min(3, sq.correctIndex ?? 0))] || "A";
    const sqPassage =
      sq.passageText?.trim() ||
      formatSubPassagesText(sq.passages, false) ||
      fallbackPassage ||
      null;
    const sqPassageVi =
      sq.passageTextVi?.trim() ||
      formatSubPassagesText(sq.passages, true) ||
      fallbackPassageVi ||
      null;

    // Reading Admin rule: Part 5 is always single sentences without passage blocks
    const finalPassage =
      part === "PART_5"
        ? null
        : sq.passageTitle?.trim() && sqPassage && !sqPassage.startsWith(`[${sq.passageTitle.trim()}]`)
        ? `[${sq.passageTitle.trim()}]\n${sqPassage}`
        : sqPassage;

    return {
      questionNum,
      part,
      questionText: sq.question?.trim() || `Question ${questionNum}`,
      passage: finalPassage,
      bilingualPassage: part === "PART_5" ? null : sqPassageVi,
      options: opts,
      optionTranslations: Object.keys(optTrans).length > 0 ? optTrans : null,
      correctAnswer: ans,
      explanation: formatReadingExplanation(sq.explanation, sq.steps),
      translation: sq.bilingual?.trim() || null,
      vocabList: (sq.vocabList as unknown as Record<string, unknown>[]) || [],
    };
  });

  const deduped = deduplicateMockQuestions(mapped).filter((q) =>
    preferredScope === "AUTO_ALL" ? true : q.part === preferredScope
  );

  const detectedParts = Array.from(new Set(deduped.map((q) => q.part))) as MockImportPartKey[];
  const warnings = validateReadingPartStructure(deduped);

  return {
    title: options?.title?.trim() || undefined,
    detectedParts,
    questions: deduped,
    warnings,
  };
}

export function validateReadingPartStructure(
  questions: MockTestImportQuestionInput[]
): string[] {
  const warnings: string[] = [];
  const p6WithoutPassage = questions.filter(
    (q) => q.part === "PART_6" && !q.passage?.trim()
  );
  const p7WithoutPassage = questions.filter(
    (q) => q.part === "PART_7" && !q.passage?.trim()
  );

  if (p6WithoutPassage.length > 0) {
    warnings.push(
      `Part 6 có ${p6WithoutPassage.length} câu chưa có Đoạn văn (Passage) đi kèm.`
    );
  }
  if (p7WithoutPassage.length > 0) {
    warnings.push(
      `Part 7 có ${p7WithoutPassage.length} câu chưa có Đoạn văn (Passage) đi kèm.`
    );
  }
  return warnings;
}

export function parseReadingCsvText(
  content: string,
  fileName: string,
  preferredScope: ReadingPartTargetScope = "AUTO_ALL"
): ReadingParseOutcome {
  const csvRows = parseCsvRows(content);
  if (csvRows.length < 2) {
    return { detectedParts: [], questions: [], warnings: [] };
  }

  const headers = csvRows[0].map(normalizeCsvHeader);
  const colIdx = (aliases: string[]) => {
    const exact = headers.findIndex((h) => aliases.some((a) => h === a));
    return exact !== -1
      ? exact
      : headers.findIndex((h) => aliases.some((a) => a.length >= 4 && h.includes(a)));
  };

  const idxQText = colIdx(["debaitienganh", "questiontext", "question", "debai"]);
  if (idxQText < 0) {
    return { detectedParts: [], questions: [], warnings: [] };
  }

  const idxNum = colIdx(["causo", "questionnum", "stt", "no"]);
  const idxPart = colIdx(["part", "phanthi", "category"]);
  const idxAudio = colIdx(["audiourl", "audiofile", "audio", "linkaudio"]);
  const idxTranscript = colIdx(["transcript", "fulltranscript", "loithoai"]);
  const idxVi = colIdx(["bandichtiengviet", "bilingual", "translation", "dichcau", "dich"]);
  const idxA = colIdx(["dapana", "optiona", "a"]);
  const idxB = colIdx(["dapanb", "optionb", "b"]);
  const idxC = colIdx(["dapanc", "optionc", "c"]);
  const idxD = colIdx(["dapand", "optiond", "d"]);
  const idxAns = colIdx(["dapandung", "correctanswer", "answer", "key"]);
  const idxExp = colIdx(["giaithichchitiet", "giaithich", "explanation", "loigiai"]);
  const idxVocab = colIdx(["tuvung", "vocab", "vocabulary"]);
  const idxPassage = colIdx(["doanvan", "passagetext", "passage", "content"]);
  const idxPassageVi = colIdx(["bandichdoanvan", "passagetextvi", "bilingualpassage"]);

  const rawQuestions: Array<SampleQuestion & { partHint?: string }> = [];
  let lastPassage = "";
  let lastPassageVi = "";

  csvRows.slice(1).forEach((cells, rIdx) => {
    const qText = (cells[idxQText] || "").trim();
    if (!qText) return;

    const rowPassage = idxPassage >= 0 ? (cells[idxPassage] || "").trim() : "";
    const rowPassageVi = idxPassageVi >= 0 ? (cells[idxPassageVi] || "").trim() : "";
    const rowAudio = idxAudio >= 0 ? (cells[idxAudio] || "").trim() : "";
    const rowTranscript = idxTranscript >= 0 ? (cells[idxTranscript] || "").trim() : "";
    const rawNumStr = idxNum >= 0 ? (cells[idxNum] || "").trim() : "";
    const numVal = parseInt(rawNumStr.replace(/\D+/g, ""), 10);
    const rawPartHint = idxPart >= 0 ? (cells[idxPart] || "").trim() : "";
    const normPartHint = rawPartHint.toUpperCase().replace(/[\s_-]+/g, "");
    const isExplicitListeningPart =
      normPartHint.includes("PART1") ||
      normPartHint.includes("PART2") ||
      normPartHint.includes("PART3") ||
      normPartHint.includes("PART4") ||
      normPartHint === "1" ||
      normPartHint === "2" ||
      normPartHint === "3" ||
      normPartHint === "4" ||
      normPartHint.includes("LISTENING") ||
      normPartHint.includes("DICTATION");
    if (isExplicitListeningPart) return;
    if ((rowAudio || rowTranscript) && !rowPassage && !normPartHint.match(/PART[5-7]|[5-7]/)) {
      return;
    }
    if (preferredScope === "AUTO_ALL" && !rawPartHint && Number.isFinite(numVal) && numVal >= 1 && numVal <= 100 && !rowPassage) {
      return;
    }

    if (rowPassage) {
      lastPassage = rowPassage;
      lastPassageVi = rowPassageVi || lastPassageVi;
    }

    const ansChar = (idxAns >= 0 ? cells[idxAns] || "A" : "A")
      .trim()
      .toUpperCase()
      .slice(0, 1);
    const ansIdx = Math.max(0, ["A", "B", "C", "D"].indexOf(ansChar));
    const vocabRaw = idxVocab >= 0 ? cells[idxVocab] || "" : "";

    const effectivePassage =
      rowPassage ||
      (Number.isFinite(numVal) && numVal >= 131 ? lastPassage : "");
    const effectivePassageVi =
      rowPassageVi ||
      (Number.isFinite(numVal) && numVal >= 131 ? lastPassageVi : "");

    rawQuestions.push({
      questionNum: rawNumStr || String(101 + rIdx),
      question: qText,
      bilingual: idxVi >= 0 ? (cells[idxVi] || "").trim() : "",
      options: [
        idxA >= 0 ? cells[idxA] || "" : "",
        idxB >= 0 ? cells[idxB] || "" : "",
        idxC >= 0 ? cells[idxC] || "" : "",
        idxD >= 0 ? cells[idxD] || "" : "",
      ],
      correctIndex: ansIdx,
      explanation: idxExp >= 0 ? (cells[idxExp] || "").trim() : "",
      passageText: effectivePassage || undefined,
      passageTextVi: effectivePassageVi || undefined,
      vocabList: vocabRaw ? parseReadingBulkVocabList(vocabRaw) : [],
      ...(rawPartHint ? { partHint: rawPartHint } : {}),
    });
  });

  // Preserve per-row explicit partHint if CSV included a Part column
  const normalizedSamples: SampleQuestion[] = rawQuestions.map((rq, idx) => {
    const { partHint, ...rest } = rq;
    if (!partHint) return rest;
    const part = classifyReadingQuestionPart({ ...rest, part: partHint }, preferredScope, rawQuestions.length);
    const parsedNum = parseInt(String(rest.questionNum || "").replace(/\D+/g, ""), 10);
    const range = PART_NUMBER_RANGES[part];
    const isInCanonicalRange =
      Number.isFinite(parsedNum) && parsedNum >= range.start && parsedNum <= range.end;
    return {
      ...rest,
      questionNum: isInCanonicalRange ? String(parsedNum) : String(range.start + idx),
    };
  });

  const cleanFileNameTitle = fileName.replace(/\.[^.]+$/, "").replace(/[_-]+/g, " ").trim();
  return normalizeSampleQuestionsToMockReading(normalizedSamples, {
    title: cleanFileNameTitle,
    preferredScope,
  });
}

export function parseReadingQuickPasteText(
  rawText: string,
  preferredScope: ReadingPartTargetScope = "AUTO_ALL"
): ReadingParseOutcome {
  const text = rawText.trim();
  if (!text) {
    return { detectedParts: [], questions: [], warnings: [] };
  }

  const lines = text.split(/\r?\n/).map((l) => l.trim());
  let extTitle = "";
  let extPassage = "";
  let extPassageVi = "";
  let currentPartHint: ReadingPartTargetScope = preferredScope;

  const collected: SampleQuestion[] = [];
  let currentQ: (SampleQuestion & { partHint?: ReadingPartTargetScope }) | null = null;
  let currentVocabs: VocabItem[] = [];
  let readingMode: "none" | "passage" | "passageVi" | "question" = "none";

  const commitCurrentQ = () => {
    if (currentQ && currentQ.question) {
      if (currentVocabs.length > 0) {
        currentQ.vocabList = [...currentVocabs];
        currentVocabs = [];
      }
      collected.push(currentQ);
      currentQ = null;
    }
  };

  for (const line of lines) {
    if (!line) continue;
    const lower = line.toLowerCase();

    if (lower.startsWith("[tiêu đề]") || lower.startsWith("[title]")) {
      extTitle = line.replace(/^\[(?:tiêu đề|title)\]/i, "").trim();
      continue;
    }

    if (lower.startsWith("[phần thi]") || lower.startsWith("[part]")) {
      const val = line.replace(/^\[(?:phần thi|part)\]/i, "").trim().toLowerCase();
      if (val.includes("5")) currentPartHint = "PART_5";
      else if (val.includes("6")) currentPartHint = "PART_6";
      else if (val.includes("7")) currentPartHint = "PART_7";
      continue;
    }

    const bannerPart = line.match(/^\[?part\s*([5-7])\]?[:\s-]*$/i);
    if (bannerPart) {
      commitCurrentQ();
      currentPartHint = `PART_${bannerPart[1]}` as ReadingPartTargetScope;
      readingMode = "none";
      continue;
    }

    if (
      lower.startsWith("[đoạn văn]") ||
      lower.startsWith("[passage]") ||
      lower === "passage:"
    ) {
      commitCurrentQ();
      extPassage = "";
      extPassageVi = "";
      readingMode = "passage";
      continue;
    }

    if (
      lower.startsWith("[bản dịch đoạn văn]") ||
      lower.startsWith("[bản dịch]") ||
      lower.startsWith("[passage vi]") ||
      lower === "bản dịch:"
    ) {
      extPassageVi = "";
      readingMode = "passageVi";
      continue;
    }

    const qMatch = line.match(/^(?:câu\s*|question\s*)?(\d{1,3})[\.\:\)\s]+(.+)/i);
    if (qMatch) {
      commitCurrentQ();
      readingMode = "question";
      const qNum = parseInt(qMatch[1], 10);
      const qPart = classifyReadingQuestionPart(
        {
          questionNum: qNum,
          question: qMatch[2],
          passageText: extPassage,
          part: currentPartHint !== "AUTO_ALL" ? currentPartHint : undefined,
        },
        preferredScope,
        collected.length + 1
      );
      currentQ = {
        questionNum: qMatch[1],
        question: qMatch[2].trim(),
        passageText: qPart === "PART_5" ? undefined : extPassage.trim() || undefined,
        passageTextVi: qPart === "PART_5" ? undefined : extPassageVi.trim() || undefined,
        options: ["", "", "", ""],
        correctIndex: 0,
        explanation: "",
        partHint: qPart,
      };
      continue;
    }

    if (currentQ) {
      const optMatch = line.match(/^\(?([A-Da-d])[\.\)\:\s]+(.+)/);
      if (optMatch) {
        const optIdx = optMatch[1].toUpperCase().charCodeAt(0) - 65;
        if (optIdx >= 0 && optIdx <= 3) {
          currentQ.options = currentQ.options || ["", "", "", ""];
          currentQ.options[optIdx] = optMatch[2].trim();
          continue;
        }
      }

      const inlineOpts = line.match(/\(?([A-Da-d])[\.\)]\s*([^\(]+)/g);
      if (inlineOpts && inlineOpts.length >= 2) {
        currentQ.options = currentQ.options || ["", "", "", ""];
        inlineOpts.forEach((seg) => {
          const m = seg.match(/\(?([A-Da-d])[\.\)]\s*(.+)/);
          if (m && currentQ) {
            const idx = m[1].toUpperCase().charCodeAt(0) - 65;
            if (idx >= 0 && idx <= 3) currentQ.options[idx] = m[2].trim();
          }
        });
        continue;
      }

      const ansMatch = line.match(
        /^(?:đáp án|answer|key|chọn)[\:\s]+(?:\()?([A-Da-d])(?:\))?/i
      );
      if (ansMatch) {
        currentQ.correctIndex = ansMatch[1].toUpperCase().charCodeAt(0) - 65;
        continue;
      }

      const expMatch = line.match(
        /^(?:giải thích|lời giải|explanation|hướng dẫn giải)[\:\s]+(.+)/i
      );
      if (expMatch) {
        currentQ.explanation = expMatch[1].trim();
        continue;
      }

      const viMatch = line.match(/^(?:dịch|bản dịch|translation|dịch câu)[\:\s]+(.+)/i);
      if (viMatch) {
        currentQ.bilingual = viMatch[1].trim();
        continue;
      }

      const vocabMatch = line.match(/^(?:từ vựng|vocab|vocabulary)\s*\:?\s*(.*)$/i);
      if (
        vocabMatch &&
        (lower.startsWith("từ vựng:") ||
          lower.startsWith("vocab:") ||
          lower.startsWith("vocabulary:"))
      ) {
        const payload = vocabMatch[1].trim();
        if (payload) {
          currentVocabs.push(...parseReadingBulkVocabList(payload));
        }
        continue;
      }
    }

    if (
      readingMode !== "passage" &&
      readingMode !== "passageVi" &&
      (line.startsWith("-") || line.startsWith("•"))
    ) {
      const parsedItem = parseReadingVocabToken(line);
      if (parsedItem && currentQ) {
        currentVocabs.push(parsedItem);
        continue;
      }
    }

    if (readingMode === "passage") {
      extPassage += (extPassage ? "\n" : "") + line;
    } else if (readingMode === "passageVi") {
      extPassageVi += (extPassageVi ? "\n" : "") + line;
    }
  }

  commitCurrentQ();

  if (collected.length === 0) {
    return { detectedParts: [], questions: [], warnings: [] };
  }

  return normalizeSampleQuestionsToMockReading(collected, {
    title: extTitle || undefined,
    preferredScope,
  });
}

export function parseReadingJsonForMock(
  rawJson: unknown,
  fileName: string,
  preferredScope: ReadingPartTargetScope = "AUTO_ALL"
): ReadingParseOutcome {
  // Handle arrays of Reading ExerciseCardData exported from Reading Admin
  if (
    Array.isArray(rawJson) &&
    rawJson.some(
      (item) =>
        item &&
        typeof item === "object" &&
        (Array.isArray((item as Record<string, unknown>).sampleQuestions) ||
          Array.isArray((item as Record<string, unknown>).questions))
    )
  ) {
    const allMockQs: MockTestImportQuestionInput[] = [];
    const warnings: string[] = [];
    let resolvedTitle = "";

    for (const cardRaw of rawJson as Array<Record<string, unknown>>) {
      const cardTitle = String(cardRaw.title || "").trim();
      if (!resolvedTitle && cardTitle) resolvedTitle = cardTitle;
      const cardCategory = String(cardRaw.category || "").toLowerCase();
      const scopeForCard: ReadingPartTargetScope =
        preferredScope !== "AUTO_ALL"
          ? preferredScope
          : cardCategory === "part5"
          ? "PART_5"
          : cardCategory === "part6"
          ? "PART_6"
          : cardCategory === "part7"
          ? "PART_7"
          : "AUTO_ALL";
      const qs = (cardRaw.sampleQuestions || cardRaw.questions || []) as SampleQuestion[];
      const outcome = normalizeSampleQuestionsToMockReading(qs, {
        title: cardTitle,
        cardPassage: String(cardRaw.passageText || cardRaw.content || "").trim() || undefined,
        cardPassageVi: String(cardRaw.passageTextVi || "").trim() || undefined,
        cardPassages: Array.isArray(cardRaw.passages)
          ? (cardRaw.passages as ReadingSubPassage[])
          : undefined,
        preferredScope: scopeForCard,
      });
      allMockQs.push(...outcome.questions);
      warnings.push(...outcome.warnings);
    }

    const deduped = deduplicateMockQuestions(
      allMockQs.map((q, idx) => ({
        ...q,
        questionNum: q.questionNum || 101 + idx,
        part: classifyReadingQuestionPart(q, preferredScope, allMockQs.length),
      }))
    );
    return {
      title: resolvedTitle || fileName.replace(/\.[^.]+$/, "").replace(/[_-]+/g, " ").trim(),
      detectedParts: Array.from(new Set(deduped.map((q) => q.part))) as MockImportPartKey[],
      questions: deduped,
      warnings: Array.from(new Set(warnings)),
    };
  }

  // Handle single Reading Admin ExerciseCardData object
  if (
    rawJson &&
    typeof rawJson === "object" &&
    !Array.isArray(rawJson) &&
    Array.isArray((rawJson as Record<string, unknown>).sampleQuestions)
  ) {
    const obj = rawJson as Record<string, unknown>;
    const cardCategory = String(obj.category || "").toLowerCase();
    const inferredScope: ReadingPartTargetScope =
      preferredScope !== "AUTO_ALL"
        ? preferredScope
        : cardCategory === "part5"
        ? "PART_5"
        : cardCategory === "part6"
        ? "PART_6"
        : cardCategory === "part7"
        ? "PART_7"
        : "AUTO_ALL";
    return normalizeSampleQuestionsToMockReading(
      obj.sampleQuestions as SampleQuestion[],
      {
        title: String(obj.title || fileName.replace(/\.[^.]+$/, "")),
        cardPassage: String(obj.passageText || obj.content || "").trim() || undefined,
        cardPassageVi: String(obj.passageTextVi || "").trim() || undefined,
        cardPassages: Array.isArray(obj.passages)
          ? (obj.passages as ReadingSubPassage[])
          : undefined,
        preferredScope: inferredScope,
      }
    );
  }

  // Fallback to seven-part JSON parser filtered strictly to Reading Part 5–7
  const parsedSeven = parseJsonSevenParts(rawJson, fileName, preferredScope === "AUTO_ALL" ? "ALL" : preferredScope);
  const readingOnly = parsedSeven.questions.filter((q) =>
    q.part === "PART_5" || q.part === "PART_6" || q.part === "PART_7"
  );
  return {
    title: parsedSeven.title,
    detectedParts: Array.from(new Set(readingOnly.map((q) => q.part))) as MockImportPartKey[],
    questions: readingOnly,
    warnings: validateReadingPartStructure(readingOnly),
  };
}

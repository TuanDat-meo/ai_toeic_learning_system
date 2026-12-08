import type { DictationCardData } from "../app/admin/content/listening/types.ts";
import type { ExerciseCardData, SampleQuestion, VocabItem } from "../app/admin/content/reading/types.ts";
import type { QuestionItem } from "../app/admin/content/questions/types.ts";
import type { MockTestImportQuestionInput } from "./api/mockTests.ts";
import {
  PART_NUMBER_RANGES,
  PART_TARGET_COUNTS,
  displayPartLabel,
  resolveCanonicalPart,
  type MockImportPartKey,
} from "./mockTestImportParser.ts";
import {
  classifyReadingQuestionPart,
  formatSubPassagesText,
} from "./readingImportShared.ts";

export type MockTestDifficultyLabel = "Dễ" | "Trung bình" | "Khó";

export const ALL_SEVEN_PARTS: MockImportPartKey[] = [
  "PART_1",
  "PART_2",
  "PART_3",
  "PART_4",
  "PART_5",
  "PART_6",
  "PART_7",
];

export const LISTENING_PARTS: MockImportPartKey[] = [
  "PART_1",
  "PART_2",
  "PART_3",
  "PART_4",
];

export const READING_PARTS: MockImportPartKey[] = [
  "PART_5",
  "PART_6",
  "PART_7",
];

export interface SevenPartValidationSummary {
  partCounts: Record<MockImportPartKey, number>;
  missingParts: MockImportPartKey[];
  incompleteParts: MockImportPartKey[];
  isAllSevenPresent: boolean;
  isExactEtsStandard: boolean;
  totalQuestions: number;
}

export function validateSevenPartCompleteness(
  questions: MockTestImportQuestionInput[]
): SevenPartValidationSummary {
  const partCounts: Record<MockImportPartKey, number> = {
    PART_1: 0,
    PART_2: 0,
    PART_3: 0,
    PART_4: 0,
    PART_5: 0,
    PART_6: 0,
    PART_7: 0,
  };

  questions.forEach((q, idx) => {
    const part = resolveCanonicalPart(q.part, q.questionNum ?? idx + 1);
    partCounts[part] += 1;
  });

  const missingParts = ALL_SEVEN_PARTS.filter((p) => partCounts[p] === 0);
  const incompleteParts = ALL_SEVEN_PARTS.filter(
    (p) => partCounts[p] < PART_TARGET_COUNTS[p]
  );

  return {
    partCounts,
    missingParts,
    incompleteParts,
    isAllSevenPresent: missingParts.length === 0,
    isExactEtsStandard: incompleteParts.length === 0 && questions.length === 200,
    totalQuestions: questions.length,
  };
}

export function formatMissingPartsError(missingParts: MockImportPartKey[]): string {
  const labels = missingParts.map((p) => displayPartLabel(p)).join(", ");
  return `Bộ đề thi thử TOEIC bắt buộc phải có đủ cả 7 Part (Part 1 – Part 7). Hiện đang thiếu: ${labels}. Vui lòng nạp đủ 7 Part hoặc cập nhật bộ đề mới đầy đủ 7 Part!`;
}

export function formatDeletePartBlockedError(part: MockImportPartKey): string {
  return `❌ Không thể xóa riêng ${displayPartLabel(part)}! Bộ đề thi bên Admin bắt buộc phải đủ 7 Part (100 câu Nghe + 100 câu Đọc Part 5, 6, 7). Bạn chỉ có thể thay đổi khi cập nhật lại bộ đề mới đầy đủ 7 Part.`;
}

export interface DeleteMockQuestionCheckResult {
  allowed: boolean;
  part: MockImportPartKey;
  currentCount: number;
  targetCount: number;
  reason?: string;
}

export function formatDeleteQuestionNeedsReplacementError(
  part: MockImportPartKey,
  currentCount: number,
  targetCount: number,
  questionNum?: number
): string {
  const qLabel = questionNum ? `Câu ${questionNum} (` : "";
  const pLabel = displayPartLabel(part);
  return `⚠️ Không thể xóa ${qLabel}${pLabel}${questionNum ? ")" : ""}! Hệ thống yêu cầu phải có 1 câu hỏi khác khớp với ${pLabel} để thay thế vào thì mới xóa câu muốn xóa đi được (hiện ${pLabel} đang có ${currentCount}/${targetCount} câu theo chuẩn bộ đề 100 Nghe + 100 Đọc Part 5–7).`;
}

/**
 * Kiểm tra quyền xóa 1 câu hỏi trong khung đề thi thử Admin:
 * Chỉ cho xóa trực tiếp khi Part đó đang có dư câu (> PART_TARGET_COUNTS[part]);
 * nếu đang bằng hoặc ít hơn chuẩn thì BẮT BUỘC phải có 1 câu khớp đúng Part thay thế vào mới cho xóa.
 */
export function checkDeleteMockQuestionAllowed(
  questions: MockTestImportQuestionInput[],
  targetQuestion: MockTestImportQuestionInput
): DeleteMockQuestionCheckResult {
  const part = resolveCanonicalPart(targetQuestion.part, targetQuestion.questionNum);
  const targetCount = PART_TARGET_COUNTS[part];
  const currentCount = questions.filter(
    (q, idx) => resolveCanonicalPart(q.part, q.questionNum ?? idx + 1) === part
  ).length;

  if (currentCount <= targetCount) {
    return {
      allowed: false,
      part,
      currentCount,
      targetCount,
      reason: formatDeleteQuestionNeedsReplacementError(
        part,
        currentCount,
        targetCount,
        targetQuestion.questionNum
      ),
    };
  }

  return {
    allowed: true,
    part,
    currentCount,
    targetCount,
  };
}

export function difficultyLabelToPreferredBands(difficulty?: string): string[] {
  switch (difficulty) {
    case "Dễ":
    case "EASY":
      return ["450-550", "550-650"];
    case "Khó":
    case "HARD":
      return ["750-850", "850-900+"];
    default:
      return ["650-750", "550-650"];
  }
}

function normalizeQuestionFingerprint(
  text?: string | null,
  audioOrPassage?: string | null,
  optionsKey?: string | null
): string {
  const cleanText = String(text || "")
    .toLowerCase()
    .replace(/\s+/g, " ")
    .trim();
  const cleanExtra = String(audioOrPassage || "")
    .replace(/\s+/g, " ")
    .trim()
    .toLowerCase()
    .slice(0, 220);
  const cleanOpts = String(optionsKey || "")
    .replace(/\s+/g, " ")
    .trim()
    .toLowerCase();
  if (!cleanText && !cleanExtra && !cleanOpts) return "||";
  return `${cleanText}||${cleanExtra}||${cleanOpts}`;
}

function normalizeOptionsRecord(rawOptions: unknown): Record<string, string> {
  if (Array.isArray(rawOptions)) {
    const out: Record<string, string> = { A: "", B: "", C: "", D: "" };
    ["A", "B", "C", "D"].forEach((letter, idx) => {
      const item = rawOptions[idx];
      if (typeof item === "string") out[letter] = item;
      else if (item && typeof item === "object") {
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

export function convertSampleQuestionToMockInput(
  q: SampleQuestion,
  questionNum: number,
  canonicalPart: MockImportPartKey,
  fallbackPassage?: string,
  fallbackPassageVi?: string,
  cardVocabList?: VocabItem[]
): MockTestImportQuestionInput {
  const letters = ["A", "B", "C", "D"];
  const options: Record<string, string> = {};
  letters.forEach((l, i) => {
    options[l] = q.options?.[i] || "";
  });
  const optionTranslations: Record<string, string> = {};
  if (Array.isArray(q.optionMeanings)) {
    letters.forEach((l, i) => {
      if (q.optionMeanings?.[i]) optionTranslations[l] = q.optionMeanings[i];
    });
  }
  const ans = letters[Math.max(0, Math.min(3, q.correctIndex ?? 0))] || "A";
  const isPart5 = canonicalPart === "PART_5";
  const rawPassage = isPart5
    ? null
    : q.passageText?.trim() || formatSubPassagesText(q.passages, false) || fallbackPassage?.trim() || null;
  const passage =
    rawPassage && q.passageTitle?.trim() && !rawPassage.startsWith(`[${q.passageTitle.trim()}]`)
      ? `[${q.passageTitle.trim()}]\n${rawPassage}`
      : rawPassage;
  const bilingualPassage = isPart5
    ? null
    : q.passageTextVi?.trim() ||
      formatSubPassagesText(q.passages, true) ||
      fallbackPassageVi?.trim() ||
      null;

  let explanation = String(q.explanation || "").trim();
  if (Array.isArray(q.steps) && q.steps.length > 0 && !explanation.includes("Bước 1")) {
    const stepsText = q.steps
      .map((s, idx) => `${s.title || `Bước ${idx + 1}`}: ${s.desc || ""}`.trim())
      .filter(Boolean)
      .join("\n");
    if (stepsText) {
      explanation = explanation ? `${explanation}\n\n${stepsText}` : stepsText;
    }
  }

  let vocabList = (q.vocabList as unknown as Record<string, unknown>[]) || [];
  if (vocabList.length === 0 && Array.isArray(cardVocabList) && cardVocabList.length > 0) {
    const qTextPool = `${q.question || ""} ${(q.options || []).join(" ")} ${passage || ""}`.toLowerCase();
    const matched = cardVocabList.filter(
      (v) => v?.word?.trim() && qTextPool.includes(v.word.trim().toLowerCase())
    );
    if (matched.length > 0) {
      vocabList = matched.slice(0, 3) as unknown as Record<string, unknown>[];
    }
  }

  return {
    questionNum,
    part: canonicalPart,
    questionText: q.question || `Question ${questionNum}`,
    passage,
    bilingualPassage,
    options,
    optionTranslations: Object.keys(optionTranslations).length > 0 ? optionTranslations : null,
    correctAnswer: ans,
    explanation,
    translation: q.bilingual || null,
    vocabList,
  };
}

function shuffleCopy<T>(items: T[]): T[] {
  const arr = [...items];
  for (let i = arr.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1));
    [arr[i], arr[j]] = [arr[j], arr[i]];
  }
  return arr;
}

export interface AutoAssembleSectionResult {
  questions: MockTestImportQuestionInput[];
  countsByPart: Partial<Record<MockImportPartKey, number>>;
  usedSources: string[];
  shortages: Array<{ part: MockImportPartKey; collected: number; target: number }>;
}

/**
 * Tách câu hỏi từ danh sách bài Listening (Part 1 -> Part 4).
 * Lấy lần lượt từng bài cho đến khi mỗi Part đủ chuẩn ETS (6, 25, 39, 30) thì dừng.
 */
export function assembleListeningFromCards(
  detailedCards: DictationCardData[],
  options?: {
    preferredCardIds?: Partial<Record<"Part 1" | "Part 2" | "Part 3" | "Part 4", string>>;
    randomize?: boolean;
  }
): AutoAssembleSectionResult {
  const partMap: Array<{ label: "Part 1" | "Part 2" | "Part 3" | "Part 4"; key: MockImportPartKey }> = [
    { label: "Part 1", key: "PART_1" },
    { label: "Part 2", key: "PART_2" },
    { label: "Part 3", key: "PART_3" },
    { label: "Part 4", key: "PART_4" },
  ];

  const questions: MockTestImportQuestionInput[] = [];
  const countsByPart: Partial<Record<MockImportPartKey, number>> = {};
  const usedSources: string[] = [];
  const shortages: Array<{ part: MockImportPartKey; collected: number; target: number }> = [];

  for (const { label, key } of partMap) {
    const target = PART_TARGET_COUNTS[key];
    const startNum = PART_NUMBER_RANGES[key].start;
    const preferredId = options?.preferredCardIds?.[label];

    let candidates = detailedCards.filter(
      (c) => (c.part || "").trim().toLowerCase() === label.toLowerCase()
    );
    if (options?.randomize) {
      candidates = shuffleCopy(candidates);
    }
    if (preferredId) {
      candidates.sort((a, b) => (a.id === preferredId ? -1 : b.id === preferredId ? 1 : 0));
    }

    const seen = new Set<string>();
    const collected: MockTestImportQuestionInput[] = [];

    for (const card of candidates) {
      if (collected.length >= target) break;
      const cardQs = card.questions || [];
      let tookFromCard = 0;

      for (const lq of cardQs) {
        if (collected.length >= target) break;
        const text = lq.question || lq.fullTranscript || "";
        const audio = lq.audioUrl || card.audioUrl || null;
        const fp = normalizeQuestionFingerprint(text, audio);
        if (fp !== "||" && seen.has(fp)) continue;
        if (fp !== "||") seen.add(fp);

        const qNum = startNum + collected.length;
        collected.push({
          questionNum: qNum,
          part: key,
          questionText: text || `Question ${qNum}`,
          audioUrl: audio,
          imageUrl: lq.imageUrl || null,
          options: normalizeOptionsRecord(lq.options),
          optionTranslations: lq.optionTranslations || null,
          correctAnswer: (lq.correctAnswer || "A").toUpperCase(),
          explanation: lq.explanation || "",
          transcript: lq.fullTranscript || null,
          translation: lq.vietnameseTranslation || null,
          trapNote: lq.trapNote || null,
          vocabList: (lq.vocabList as unknown as Record<string, unknown>[]) || [],
        });
        tookFromCard += 1;
      }

      if (tookFromCard > 0) {
        usedSources.push(`${card.title || card.id} (${label}: ${tookFromCard} câu)`);
      }
    }

    countsByPart[key] = collected.length;
    if (collected.length < target) {
      shortages.push({ part: key, collected: collected.length, target });
    }
    questions.push(...collected);
  }

  return { questions, countsByPart, usedSources, shortages };
}

/**
 * Tách câu hỏi từ danh sách bài Reading (Part 5 -> Part 7).
 * Lấy lần lượt từng bài đúng cấu trúc cho đến khi mỗi Part đủ chuẩn ETS (30, 16, 54) thì dừng.
 */
export function assembleReadingFromCards(
  detailedCards: ExerciseCardData[],
  options?: {
    preferredCardIds?: Partial<Record<"part5" | "part6" | "part7", string>>;
    randomize?: boolean;
  }
): AutoAssembleSectionResult {
  const partMap: Array<{ category: "part5" | "part6" | "part7"; key: MockImportPartKey }> = [
    { category: "part5", key: "PART_5" },
    { category: "part6", key: "PART_6" },
    { category: "part7", key: "PART_7" },
  ];

  const questions: MockTestImportQuestionInput[] = [];
  const countsByPart: Partial<Record<MockImportPartKey, number>> = {};
  const usedSources: string[] = [];
  const shortages: Array<{ part: MockImportPartKey; collected: number; target: number }> = [];

  for (const { category, key } of partMap) {
    const target = PART_TARGET_COUNTS[key];
    const startNum = PART_NUMBER_RANGES[key].start;
    const preferredId = options?.preferredCardIds?.[category];

    let candidates = detailedCards.filter((c) => {
      const cat = (c.category || "").trim().toLowerCase();
      if (cat === category) return true;
      return (c.sampleQuestions || []).some(
        (sq) => classifyReadingQuestionPart(sq, "AUTO_ALL", c.sampleQuestions.length) === key
      );
    });
    if (options?.randomize) {
      candidates = shuffleCopy(candidates);
    }
    candidates.sort((a, b) => {
      if (preferredId) {
        if (a.id === preferredId) return -1;
        if (b.id === preferredId) return 1;
      }
      const pubA = a.status === "published" ? 1 : 0;
      const pubB = b.status === "published" ? 1 : 0;
      return pubB - pubA;
    });

    const seen = new Set<string>();
    const collected: MockTestImportQuestionInput[] = [];

    for (const card of candidates) {
      if (collected.length >= target) break;
      const cardCat = (card.category || "").trim().toLowerCase();
      const rawSampleQs = card.sampleQuestions || [];
      const matchingQs =
        cardCat === category
          ? rawSampleQs
          : rawSampleQs.filter(
              (sq) => classifyReadingQuestionPart(sq, "AUTO_ALL", rawSampleQs.length) === key
            );
      const cardPassage =
        card.passageText?.trim() || formatSubPassagesText(card.passages, false) || undefined;
      const cardPassageVi =
        card.passageTextVi?.trim() || formatSubPassagesText(card.passages, true) || undefined;

      let tookFromCard = 0;

      for (const sq of matchingQs) {
        if (collected.length >= target) break;
        const optSig = Array.isArray(sq.options) ? sq.options.join("|") : "";
        const fp = normalizeQuestionFingerprint(
          sq.question,
          sq.passageText || cardPassage,
          optSig
        );
        if (fp !== "||" && seen.has(fp)) continue;
        if (fp !== "||") seen.add(fp);

        const qNum = startNum + collected.length;
        collected.push(
          convertSampleQuestionToMockInput(
            sq,
            qNum,
            key,
            cardPassage,
            cardPassageVi,
            card.vocabList
          )
        );
        tookFromCard += 1;
      }

      if (tookFromCard > 0) {
        usedSources.push(`${card.title || card.id} (${displayPartLabel(key)}: ${tookFromCard} câu)`);
      }
    }

    countsByPart[key] = collected.length;
    if (collected.length < target) {
      shortages.push({ part: key, collected: collected.length, target });
    }
    questions.push(...collected);
  }

  return { questions, countsByPart, usedSources, shortages };
}

/**
 * Chỉ nhận diện những câu hỏi trong Ngân hàng câu hỏi CÓ GHI RÕ PART Reading (Part 5, Part 6, Part 7).
 * Tự động loại bỏ Grammar / Vocabulary / câu chưa gán Part.
 */
export function parseExplicitReadingPart(rawPart?: string | null): MockImportPartKey | null {
  const cleaned = String(rawPart || "")
    .trim()
    .toUpperCase()
    .replace(/[\s_-]+/g, "");
  if (cleaned === "PART5" || cleaned === "5") return "PART_5";
  if (cleaned === "PART6" || cleaned === "6") return "PART_6";
  if (cleaned === "PART7" || cleaned === "7") return "PART_7";
  return null;
}

/**
 * Chế độ 3: Lấy phần Reading (Part 5–7) từ Ngân hàng câu hỏi (chỉ lấy các câu hỏi CÓ GHI PART rõ ràng),
 * ưu tiên theo cấp độ đề thi (Dễ / Trung bình / Khó) và trạng thái PUBLISHED, lấy đến khi đủ chuẩn (30, 16, 54) thì dừng.
 */
export function assembleReadingFromQuestionBank(
  bankQuestions: QuestionItem[],
  options?: {
    difficulty?: MockTestDifficultyLabel;
    randomize?: boolean;
  }
): AutoAssembleSectionResult {
  const preferredBands = new Set(difficultyLabelToPreferredBands(options?.difficulty));
  const questions: MockTestImportQuestionInput[] = [];
  const countsByPart: Partial<Record<MockImportPartKey, number>> = {};
  const usedSources: string[] = [];
  const shortages: Array<{ part: MockImportPartKey; collected: number; target: number }> = [];

  for (const key of READING_PARTS) {
    const target = PART_TARGET_COUNTS[key];
    const startNum = PART_NUMBER_RANGES[key].start;

    const eligible = bankQuestions.filter(
      (q) => parseExplicitReadingPart(q.part) === key && Boolean(q.questionText?.trim())
    );

    const priorityScore = (q: QuestionItem) => {
      const approvedScore = (q.approvalStatus || "").toUpperCase() === "APPROVED" ? 4 : 0;
      const bandScore = preferredBands.has(q.difficulty) ? 2 : 0;
      const pubScore = q.status === "PUBLISHED" ? 1 : 0;
      return approvedScore + bandScore + pubScore;
    };

    let ordered: QuestionItem[];
    if (key === "PART_6" || key === "PART_7") {
      // Giữ các câu hỏi chung stimulusId hoặc chung đoạn văn đi liền với nhau đúng thứ tự groupOrder
      const groupsMap = new Map<string, QuestionItem[]>();
      eligible.forEach((q, idx) => {
        const groupKey = q.stimulusId
          ? `stim:${q.stimulusId}`
          : q.passage?.trim()
          ? `passage:${q.passage.trim().slice(0, 180)}`
          : `single:${q.id || idx}`;
        const list = groupsMap.get(groupKey) || [];
        list.push(q);
        groupsMap.set(groupKey, list);
      });
      groupsMap.forEach((list) =>
        list.sort((a, b) => (a.groupOrder ?? 9999) - (b.groupOrder ?? 9999))
      );
      let groups = Array.from(groupsMap.values());
      if (options?.randomize) {
        groups = shuffleCopy(groups);
      }
      groups.sort((a, b) => {
        const maxA = Math.max(...a.map(priorityScore));
        const maxB = Math.max(...b.map(priorityScore));
        return maxB - maxA;
      });
      ordered = groups.flat();
    } else {
      ordered = options?.randomize ? shuffleCopy(eligible) : [...eligible];
      ordered.sort((a, b) => priorityScore(b) - priorityScore(a));
    }

    const seen = new Set<string>();
    const collected: MockTestImportQuestionInput[] = [];
    let matchedLevelCount = 0;

    for (const q of ordered) {
      if (collected.length >= target) break;
      const fp = normalizeQuestionFingerprint(q.questionText, q.passage);
      if (fp !== "||" && seen.has(fp)) continue;
      if (fp !== "||") seen.add(fp);

      const qNum = startNum + collected.length;
      const opts: Record<string, string> = { A: "", B: "", C: "", D: "" };
      (q.options || []).forEach((opt) => {
        const k = String(opt.id || "").trim().toUpperCase();
        if (k === "A" || k === "B" || k === "C" || k === "D") {
          opts[k] = opt.text || "";
        }
      });

      if (preferredBands.has(q.difficulty)) {
        matchedLevelCount += 1;
      }

      collected.push({
        questionNum: qNum,
        part: key,
        questionText: q.questionText,
        passage: q.passage || null,
        bilingualPassage: q.bilingualPassage || null,
        audioUrl: q.audioUrl || null,
        imageUrl: q.imageUrl || null,
        options: opts,
        optionTranslations: q.optionTranslations || null,
        correctAnswer: (q.correctAnswer || "A").trim().toUpperCase(),
        explanation: q.explanation || "",
        transcript: q.transcript || null,
        translation: q.translation || q.questionTranslation || null,
        trapNote: q.trapNote || null,
        vocabList: (q.vocabList as unknown as Record<string, unknown>[]) || [],
      });
    }

    countsByPart[key] = collected.length;
    if (collected.length < target) {
      shortages.push({ part: key, collected: collected.length, target });
    }
    if (collected.length > 0) {
      usedSources.push(
        `Ngân hàng câu hỏi · ${displayPartLabel(key)}: ${collected.length}/${target} câu (${matchedLevelCount} câu đúng dải cấp độ)`
      );
    }
    questions.push(...collected);
  }

  return { questions, countsByPart, usedSources, shortages };
}

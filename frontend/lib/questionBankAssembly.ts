import type {
  QuestionDifficulty,
  QuestionItem,
} from "../app/admin/content/questions/types.ts";
import {
  PART_NUMBER_RANGES,
  PART_TARGET_COUNTS,
  displayPartLabel,
  resolveCanonicalPart,
  type MockImportPartKey,
} from "./mockTestImportParser.ts";
import type { MockTestImportQuestionInput } from "./api/mockTests.ts";
import {
  difficultyLabelToPreferredBands,
  parseExplicitReadingPart,
  type AutoAssembleSectionResult,
  type MockTestDifficultyLabel,
} from "./mockTestAssembly.ts";

export interface QuestionBankFilterCriteria {
  part?: MockImportPartKey | "ALL";
  origin?: string | "ALL";
  sourceId?: string;
  difficultyBand?: QuestionDifficulty | "ALL";
  status?: "ALL" | "PUBLISHED" | "DRAFT";
  approvalStatus?: "ALL" | "APPROVED" | "DRAFT";
  keyword?: string;
}

export interface QuestionBankStats {
  PART_1: number;
  PART_2: number;
  PART_3: number;
  PART_4: number;
  PART_5: number;
  PART_6: number;
  PART_7: number;
  listeningTotal: number;
  readingTotal: number;
  ignoredUntagged: number;
}

export function parseExplicitQuestionBankPart(
  rawPart?: string | null
): MockImportPartKey | null {
  const cleaned = String(rawPart || "")
    .trim()
    .toUpperCase()
    .replace(/[\s_-]+/g, "");
  if (cleaned === "PART1" || cleaned === "1") return "PART_1";
  if (cleaned === "PART2" || cleaned === "2") return "PART_2";
  if (cleaned === "PART3" || cleaned === "3") return "PART_3";
  if (cleaned === "PART4" || cleaned === "4") return "PART_4";
  return parseExplicitReadingPart(rawPart);
}

/**
 * Lọc danh sách câu hỏi Ngân hàng theo đúng cơ chế của trang Ngân hàng câu hỏi Admin
 * (band điểm, trạng thái, từ khóa mã/câu hỏi/đoạn văn) và thống kê số câu theo từng Part.
 */
export function filterQuestionBankItems(
  items: QuestionItem[],
  criteria?: QuestionBankFilterCriteria
): { filteredItems: QuestionItem[]; stats: QuestionBankStats } {
  const kw = String(criteria?.keyword || "").trim().toLowerCase();
  const partFilter =
    criteria?.part && criteria.part !== "ALL" ? criteria.part : null;
  const originFilter =
    criteria?.origin && criteria.origin !== "ALL"
      ? criteria.origin.toUpperCase()
      : null;
  const sourceIdFilter = criteria?.sourceId?.trim() || null;
  const band =
    criteria?.difficultyBand && criteria.difficultyBand !== "ALL"
      ? criteria.difficultyBand
      : null;
  const st =
    criteria?.status && criteria.status !== "ALL" ? criteria.status : null;
  const ap =
    criteria?.approvalStatus && criteria.approvalStatus !== "ALL"
      ? criteria.approvalStatus
      : null;

  const filteredItems = items.filter((q) => {
    if (partFilter && parseExplicitQuestionBankPart(q.part) !== partFilter) return false;
    if (originFilter && (q.origin || "").toUpperCase() !== originFilter) return false;
    if (sourceIdFilter && (q.sourceId || "") !== sourceIdFilter) return false;
    if (band && q.difficulty !== band) return false;
    if (st && q.status !== st) return false;
    if (ap && (q.approvalStatus || "DRAFT").toUpperCase() !== ap) return false;
    if (kw) {
      const hit =
        (q.questionText || "").toLowerCase().includes(kw) ||
        (q.code || "").toLowerCase().includes(kw) ||
        (q.passage || "").toLowerCase().includes(kw) ||
        (q.transcript || "").toLowerCase().includes(kw);
      if (!hit) return false;
    }
    return true;
  });

  const stats: QuestionBankStats = {
    PART_1: 0,
    PART_2: 0,
    PART_3: 0,
    PART_4: 0,
    PART_5: 0,
    PART_6: 0,
    PART_7: 0,
    listeningTotal: 0,
    readingTotal: 0,
    ignoredUntagged: 0,
  };

  filteredItems.forEach((q) => {
    const p = parseExplicitQuestionBankPart(q.part);
    if (!p) {
      stats.ignoredUntagged += 1;
      return;
    }
    stats[p] += 1;
    if (p === "PART_1" || p === "PART_2" || p === "PART_3" || p === "PART_4") {
      stats.listeningTotal += 1;
    } else {
      stats.readingTotal += 1;
    }
  });

  return { filteredItems, stats };
}

/**
 * Chuyển đổi một QuestionItem từ Ngân hàng câu hỏi thành MockTestImportQuestionInput để nạp vào đề 7 Part.
 */
export function convertQuestionItemToMockInput(
  q: QuestionItem,
  questionNum: number
): MockTestImportQuestionInput {
  const opts: Record<string, string> = { A: "", B: "", C: "", D: "" };
  (q.options || []).forEach((opt) => {
    const k = String(opt.id || "").trim().toUpperCase();
    if (k === "A" || k === "B" || k === "C" || k === "D") {
      opts[k] = opt.text || "";
    }
  });
  const resolvedPart =
    parseExplicitQuestionBankPart(q.part) ||
    resolveCanonicalPart(q.part, questionNum);

  return {
    questionNum,
    part: resolvedPart,
    questionText: q.questionText || q.transcript || `Question ${questionNum}`,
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
  };
}

/**
 * Tách các câu Listening (Part 1-4) có sẵn trong Ngân hàng câu hỏi (nếu Admin đã đồng bộ
 * từ luồng Import Listening của Ngân hàng câu hỏi). Bỏ qua câu không ghi rõ Part 1-4.
 */
export function assembleListeningFromQuestionBank(
  bankQuestions: QuestionItem[],
  options?: {
    difficulty?: MockTestDifficultyLabel;
    randomize?: boolean;
    neededParts?: MockImportPartKey[];
  }
): AutoAssembleSectionResult {
  const preferredBands = new Set(
    difficultyLabelToPreferredBands(options?.difficulty)
  );
  const targetParts = options?.neededParts || [
    "PART_1",
    "PART_2",
    "PART_3",
    "PART_4",
  ];
  const questions: MockTestImportQuestionInput[] = [];
  const countsByPart: Partial<Record<MockImportPartKey, number>> = {};
  const usedSources: string[] = [];
  const shortages: Array<{
    part: MockImportPartKey;
    collected: number;
    target: number;
  }> = [];

  for (const key of targetParts) {
    if (
      key !== "PART_1" &&
      key !== "PART_2" &&
      key !== "PART_3" &&
      key !== "PART_4"
    ) {
      continue;
    }
    const target = PART_TARGET_COUNTS[key];
    const startNum = PART_NUMBER_RANGES[key].start;
    const eligible = bankQuestions.filter(
      (q) =>
        parseExplicitQuestionBankPart(q.part) === key &&
        Boolean((q.questionText || q.transcript || "").trim())
    );

    const priorityScore = (q: QuestionItem) =>
      ((q.approvalStatus || "").toUpperCase() === "APPROVED" ? 4 : 0) +
      (preferredBands.has(q.difficulty) ? 2 : 0) +
      (q.status === "PUBLISHED" ? 1 : 0);

    let ordered: QuestionItem[];
    if (key === "PART_3" || key === "PART_4") {
      const groupsMap = new Map<string, QuestionItem[]>();
      eligible.forEach((q, idx) => {
        const gKey = q.stimulusId
          ? `stim:${q.stimulusId}`
          : q.audioUrl?.trim()
          ? `audio:${q.audioUrl.trim().toLowerCase()}`
          : `single:${q.id || idx}`;
        const list = groupsMap.get(gKey) || [];
        list.push(q);
        groupsMap.set(gKey, list);
      });
      groupsMap.forEach((list) =>
        list.sort((a, b) => (a.groupOrder ?? 9999) - (b.groupOrder ?? 9999))
      );
      let groups = Array.from(groupsMap.values());
      if (options?.randomize) {
        groups = groups.sort(() => Math.random() - 0.5);
      }
      groups.sort((a, b) => {
        const maxA = Math.max(...a.map(priorityScore));
        const maxB = Math.max(...b.map(priorityScore));
        return maxB - maxA;
      });
      ordered = groups.flat();
    } else {
      ordered = options?.randomize
        ? [...eligible].sort(() => Math.random() - 0.5)
        : [...eligible];
      ordered.sort((a, b) => priorityScore(b) - priorityScore(a));
    }

    const seen = new Set<string>();
    const collected: MockTestImportQuestionInput[] = [];

    for (const q of ordered) {
      if (collected.length >= target) break;
      const fp = `${(q.questionText || "").trim().toLowerCase()}||${(
        q.audioUrl || ""
      )
        .trim()
        .toLowerCase()}`;
      if (fp !== "||" && seen.has(fp)) continue;
      if (fp !== "||") seen.add(fp);

      const qNum = startNum + collected.length;
      collected.push({
        ...convertQuestionItemToMockInput(q, qNum),
        part: key,
      });
    }

    countsByPart[key] = collected.length;
    if (collected.length < target) {
      shortages.push({ part: key, collected: collected.length, target });
    }
    if (collected.length > 0) {
      usedSources.push(
        `Ngân hàng câu hỏi · ${displayPartLabel(key)}: ${collected.length}/${target} câu`
      );
    }
    questions.push(...collected);
  }

  return { questions, countsByPart, usedSources, shortages };
}

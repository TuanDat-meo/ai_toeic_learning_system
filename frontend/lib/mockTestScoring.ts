export interface MockTestScorableQuestion {
  id: number;
  part?: string;
  correctAnswer?: string;
}

export type MockTestScoringMode = "FIXED_5_PT" | "ETS_CONVERSION_TABLE";

export interface MockTestScoringConfig {
  scoringMode: MockTestScoringMode;
  pointsPerCorrect: number;
  listeningMaxScore: number;
  readingMaxScore: number;
  totalMaxScore: number;
  listeningConversion: number[];
  readingConversion: number[];
  updatedAt?: string;
}

export const DEFAULT_ETS_LISTENING_CONVERSION: number[] = [
  5, 5, 5, 5, 5, 5, 5, 10, 15, 20,
  25, 30, 35, 40, 45, 50, 55, 60, 65, 70,
  75, 80, 85, 90, 95, 100, 105, 110, 115, 120,
  125, 135, 140, 145, 150, 155, 160, 165, 170, 175,
  180, 185, 190, 195, 200, 205, 215, 220, 225, 230,
  235, 240, 245, 255, 260, 265, 270, 275, 280, 285,
  295, 300, 305, 310, 315, 325, 330, 335, 340, 345,
  350, 360, 365, 370, 375, 380, 390, 395, 400, 405,
  410, 420, 425, 430, 435, 440, 450, 455, 460, 465,
  470, 475, 480, 485, 490, 495, 495, 495, 495, 495,
  495,
];

export const DEFAULT_ETS_READING_CONVERSION: number[] = [
  5, 5, 5, 5, 5, 5, 5, 5, 5, 5,
  10, 15, 20, 25, 30, 35, 40, 45, 50, 55,
  60, 65, 70, 75, 80, 85, 90, 95, 100, 105,
  110, 115, 120, 125, 130, 135, 140, 145, 150, 155,
  160, 165, 170, 175, 180, 185, 190, 195, 200, 205,
  210, 215, 220, 225, 230, 235, 240, 245, 250, 255,
  260, 265, 270, 275, 280, 285, 290, 295, 300, 305,
  310, 315, 320, 325, 330, 335, 340, 345, 350, 355,
  360, 365, 370, 375, 380, 385, 395, 400, 405, 415,
  420, 430, 435, 445, 455, 460, 470, 480, 485, 490,
  495,
];

export const DEFAULT_SCORING_CONFIG: MockTestScoringConfig = {
  scoringMode: "FIXED_5_PT",
  pointsPerCorrect: 5,
  listeningMaxScore: 495,
  readingMaxScore: 495,
  totalMaxScore: 990,
  listeningConversion: DEFAULT_ETS_LISTENING_CONVERSION,
  readingConversion: DEFAULT_ETS_READING_CONVERSION,
};

export interface MockTestScoreBreakdown {
  total: number;
  listening: number;
  reading: number;
  correctCount: number;
  wrongCount: number;
  listeningTotal: number;
  listeningCorrect: number;
  listeningWrong: number;
  readingTotal: number;
  readingCorrect: number;
  readingWrong: number;
  answeredCount: number;
  answeredWrongCount: number;
  wrongQuestionIds: (string | number)[];
  answeredQuestionIds: (string | number)[];
}

export function roundToeicScoreTo5(score: number | null | undefined, maxCap = 990): number {
  const num = Number(score ?? 0);
  if (!Number.isFinite(num) || num <= 0) return 0;
  return Math.min(maxCap, Math.max(0, Math.round(num / 5) * 5));
}

export function isListeningQuestion(part?: string): boolean {
  const cleaned = String(part || "").toUpperCase().replace(/[^A-Z0-9]/g, "");
  return (
    cleaned.includes("PART1") ||
    cleaned.includes("PART2") ||
    cleaned.includes("PART3") ||
    cleaned.includes("PART4")
  );
}

/**
 * Quy chuẩn chấm điểm đề thi thử TOEIC:
 * - Mặc định (`FIXED_5_PT`): Mỗi câu trả lời đúng được 5 điểm, Listening max 495, Reading max 495, Tổng max 990.
 * - Tùy chọn (`ETS_CONVERSION_TABLE`): Quy đổi theo bảng ETS Raw 0-100 -> Scaled 5-495 do Admin cấu hình.
 */
export function gradeMockTestSubmission(
  questions: MockTestScorableQuestion[],
  answers: Record<number, string>,
  scoringConfig?: MockTestScoringConfig | null
): MockTestScoreBreakdown {
  let correctCount = 0;
  let listeningTotal = 0;
  let listeningCorrect = 0;
  let readingTotal = 0;
  let readingCorrect = 0;
  let answeredWrongCount = 0;
  const wrongQuestionIds: (string | number)[] = [];
  const answeredQuestionIds: (string | number)[] = [];

  for (const q of questions) {
    const isLc = isListeningQuestion(q.part);
    if (isLc) listeningTotal += 1;
    else readingTotal += 1;

    const userAns = answers[q.id];
    const hasAnswered = userAns !== undefined && userAns !== null && userAns !== "";
    if (hasAnswered) {
      answeredQuestionIds.push(q.id);
      if (userAns === q.correctAnswer) {
        correctCount += 1;
        if (isLc) listeningCorrect += 1;
        else readingCorrect += 1;
      } else {
        answeredWrongCount += 1;
        wrongQuestionIds.push(q.id);
      }
    } else {
      wrongQuestionIds.push(q.id);
    }
  }

  const cfg = scoringConfig || DEFAULT_SCORING_CONFIG;
  const lcMax = cfg.listeningMaxScore > 0 ? cfg.listeningMaxScore : 495;
  const rcMax = cfg.readingMaxScore > 0 ? cfg.readingMaxScore : 495;
  const totalMax = cfg.totalMaxScore > 0 ? cfg.totalMaxScore : 990;
  const pts = cfg.pointsPerCorrect > 0 ? cfg.pointsPerCorrect : 5;

  let listening = 0;
  let reading = 0;

  if (cfg.scoringMode === "ETS_CONVERSION_TABLE") {
    const lcTable =
      Array.isArray(cfg.listeningConversion) && cfg.listeningConversion.length >= 101
        ? cfg.listeningConversion
        : DEFAULT_ETS_LISTENING_CONVERSION;
    const rcTable =
      Array.isArray(cfg.readingConversion) && cfg.readingConversion.length >= 101
        ? cfg.readingConversion
        : DEFAULT_ETS_READING_CONVERSION;
    listening =
      listeningTotal > 0
        ? Math.min(lcMax, lcTable[Math.max(0, Math.min(100, listeningCorrect))] ?? 5)
        : 0;
    reading =
      readingTotal > 0
        ? Math.min(rcMax, rcTable[Math.max(0, Math.min(100, readingCorrect))] ?? 5)
        : 0;
  } else {
    listening = listeningTotal > 0 ? Math.min(lcMax, listeningCorrect * pts) : 0;
    reading = readingTotal > 0 ? Math.min(rcMax, readingCorrect * pts) : 0;
  }

  const total = Math.min(totalMax, listening + reading);
  const totalCount = questions.length;

  return {
    total,
    listening,
    reading,
    correctCount,
    wrongCount: Math.max(0, totalCount - correctCount),
    listeningTotal,
    listeningCorrect,
    listeningWrong: Math.max(0, listeningTotal - listeningCorrect),
    readingTotal,
    readingCorrect,
    readingWrong: Math.max(0, readingTotal - readingCorrect),
    answeredCount: answeredQuestionIds.length,
    answeredWrongCount,
    wrongQuestionIds,
    answeredQuestionIds,
  };
}

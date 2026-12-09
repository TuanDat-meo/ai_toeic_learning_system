import type { ContentStatus, QuestionDifficulty, ToeicPart } from '@/lib/types/domain';

// ============================================================
// Mock Tests types — cập nhật theo V42 schema
// Nguồn sự thật điểm: assessments table (server-side)
// ============================================================

/** Đề thi thử. DB: mock_tests */
export interface MockTest {
  id: number;
  code?: string;               // "ETS_2024_TEST1"
  title: string;
  volId?: "vol1" | "vol2" | string;
  difficulty?: "Khó" | "Trung bình" | "Vừa sức" | QuestionDifficulty | string;
  score?: number | null;
  listeningScore?: number | null;
  readingScore?: number | null;
  description?: string;
  year?: number;
  source?: string;            // "ETS_2024", "CUSTOM"
  creationSource?: "MANUAL" | "IMPORT" | "QUESTION_BANK" | string;
  durationMinutes?: number;
  totalQuestions?: number;
  status: ContentStatus | string;
  completedAt?: string | null;
  historyAttempts?: HistoryAttempt[];
  keyVocab?: any[];
  questions?: PracticeQuestion[];
  examCount?: number;
  avgScore?: number | null;
  attemptCount?: number | null;
  [key: string]: any;
}

/** Kết quả nộp bài của học viên phục vụ Admin theo dõi */
export interface StudentSubmission {
  id: string;
  testId: number;
  testTitle: string;
  volId?: string;
  userId?: string;
  studentName: string | null;
  studentEmail: string | null;
  score: number;
  listeningScore: number;
  readingScore: number;
  correctCount: number;
  totalCount: number;
  durationSeconds: number;
  completedAt: string;
  status: string;
}

/** Legacy alias cho UI components */
export type TestItem = MockTest;

/** Câu hỏi trong đề thi — tái dùng ngân hàng questions. DB: mock_test_questions */
export interface MockTestQuestion {
  id: number;
  externalCode?: string | null;
  part: ToeicPart | string;
  section?: 'LISTENING' | 'READING';
  orderIndex?: number | null;         // 1..200
  questionNum?: number | null;        // 1..200
  questionText: string;
  passage?: string | null;
  bilingualPassage?: string | null;
  audioUrl?: string | null;
  imageUrl?: string | null;
  options: { [key: string]: string };
  groupTitle?: string | null;
  groupId?: string | null;           // stimulus_id nếu thuộc Part 3–4
  groupTotal?: number | null;
  optionGlosses?: { [key: string]: string } | null;
  optionTranslations?: { [key: string]: string } | null;
  trapNote?: string | null;
  note?: string | null;
  evidence?: string | null;
  step1?: string | null;
  step2?: string | null;
  step3?: string | null;
  correctAnswer: string;
  explanation: string;
  transcript?: string | null;
  translation?: string | null;
  difficulty?: QuestionDifficulty | string | null;
  vocabList?: VocabListItem[];
  [key: string]: any;
}

/** Legacy alias cho UI components */
export type PracticeQuestion = MockTestQuestion;

export function normalizeToeicPart(p?: string): "Part 1" | "Part 2" | "Part 3" | "Part 4" | "Part 5" | "Part 6" | "Part 7" | string {
  if (!p) return "Part 1";
  const cleaned = p.toUpperCase().replace(/[\s_:-]+/g, "");
  if (cleaned.includes("PART1")) return "Part 1";
  if (cleaned.includes("PART2")) return "Part 2";
  if (cleaned.includes("PART3")) return "Part 3";
  if (cleaned.includes("PART4")) return "Part 4";
  if (cleaned.includes("PART5")) return "Part 5";
  if (cleaned.includes("PART6")) return "Part 6";
  if (cleaned.includes("PART7")) return "Part 7";
  return p;
}

import { enrichPracticeQuestion } from "@/lib/toeicQuestionEnricher";

/**
 * Trích xuất bản dịch tiếng Việt cho các đáp án A, B, C, D
 */
export function extractOptionTranslations(q: PracticeQuestion): Record<string, string> {
  const enriched = enrichPracticeQuestion(q);
  return enriched.optionTranslations || {};
}

/**
 * Trích xuất câu hỏi tiếng Anh và tiếng Việt thực sự
 */
export function extractQuestionDetails(q: PracticeQuestion) {
  const enriched = enrichPracticeQuestion(q);
  return {
    questionEn: enriched.questionText || "",
    questionVi: enriched.translation || "",
    optionTranslations: enriched.optionTranslations || {},
    vocabList: enriched.vocabList || [],
    trapNote: enriched.trapNote || "",
    explanation: enriched.explanation || "",
  };
}


/** Lịch sử làm bài thi (legacy format dùng trong modal và client API) */
export interface HistoryAttempt {
  id?: string | number;
  date?: string;
  duration?: string;
  durationSeconds?: number;
  correctCount?: number;
  totalCount?: number;
  listening?: number;
  reading?: number;
  score?: number;
  listeningScore?: number;
  readingScore?: number;
  completedAt?: string;
  testId?: string | number;
  testTitle?: string;
  accuracy?: number;
}

/** Từ vựng đính kèm câu hỏi. DB: question_vocabularies */
export interface VocabListItem {
  word: string;
  pos: string;
  cefrLevel: string;          // cefr_level từ V39
  ipa: string;
  meaning: string;
  example?: { en: string; vi: string };
  collocations?: { en: string; vi: string }[];
  synonyms?: { en: string; vi: string }[];
  antonyms?: { en: string; vi: string }[];
  wordFamily?: { word: string; pos: string; meaning: string }[];
}

/**
 * Lần thi thử của user. DB: mock_test_attempts + assessments
 * Điểm lấy từ assessments (server chấm), không tin client.
 */
export interface MockTestAttempt {
  id: string;
  mockTestId: string;
  assessmentId: string;       // FK đến assessments (nguồn sự thật)
  attemptNumber: number;
  startedAt: string;
  completedAt?: string;       // NULL nếu chưa hoàn thành
  timeTakenSeconds?: number;
  // Điểm từ assessments — server populate
  totalScore?: number;
  listeningScore?: number;
  readingScore?: number;
  partResults?: PartResult[];
}

/** Kết quả theo Part. DB: assessment_results */
export interface PartResult {
  part: ToeicPart;
  correct: number;
  total: number;
  accuracy: number;
  avgResponseTimeMs?: number;
}

// --- Payload nộp bài — client gửi lên server ---
export interface SubmitAnswersPayload {
  sessionId: string;
  answers: {
    questionId: string;
    selectedOptionId: string;
    responseTimeMs: number;
  }[];
}

// --- Filter types ---
export type MockTestDifficulty = 'ALL' | QuestionDifficulty;
export type MockTestStatusFilter = 'ALL' | ContentStatus;

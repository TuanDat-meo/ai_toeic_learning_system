import type {
  ContentStatus,
  ProgressStatus,
  QuestionDifficulty,
  ListeningPart,
  MediaFile,
} from '@/lib/types/domain';

// ============================================================
// Listening types — cập nhật theo V41 schema
// Tách stimulus (card/ngữ liệu) khỏi câu hỏi;
// hỗ trợ Part 3–4 với nhiều câu cùng 1 audio.
// ============================================================

export type StimulusType = 'PHOTO' | 'AUDIO' | 'CONVERSATION' | 'TALK';

/** Câu hỏi listening — tái dùng ngân hàng questions. DB: questions */
export interface ListeningQuestion {
  id: string;
  externalCode?: string;          // mã tham chiếu ngoài (optional, dùng khi import file)
  questionText?: string;          // NULL cho Part 1/2 khi câu hỏi là audio
  options?: { A: string; B: string; C: string; D: string };
  correctAnswer: 'A' | 'B' | 'C' | 'D';
  explanation: string;
  trapNote?: string;
  difficulty?: QuestionDifficulty;
  orderInStimulus: number;
}

/**
 * Stimulus (card/ngữ liệu): nhóm câu hỏi cùng audio/hình ảnh.
 * DB: listening_stimuli
 * - Part 1: 1 câu + 1 ảnh
 * - Part 2: 1 câu response (không có đáp án in sẵn trên giấy)
 * - Part 3–4: 3 câu + 1 đoạn hội thoại/bài nói
 */
export interface ListeningStimulus {
  id: string;
  testNumber: number;
  part: ListeningPart;
  year?: number;
  stimulusType: StimulusType;
  audioFile?: MediaFile;
  imageFile?: MediaFile;
  transcript: string;
  translation: string;
  status: ContentStatus;
  orderIndex: number;
  questions: ListeningQuestion[];
}

/**
 * Tiến độ card theo user. DB: không có bảng riêng —
 * tính từ question_attempts liên kết với stimulus.
 */
export interface StimulusProgress {
  stimulusId: string;
  status: ProgressStatus;         // 'NOT_STARTED' | 'IN_PROGRESS' | 'COMPLETED'
  completedQuestions: number;
  totalQuestions: number;
  notesCount: number;
}

// --- Filter types ---
export type ListeningPartFilter = 'ALL' | ListeningPart;
export type ListeningYearFilter = 'ALL' | number;
export type ListeningStatusFilter = 'ALL' | ContentStatus;

// ============================================================
// Legacy dictation-card types used by the existing listening screens and API.
// ============================================================

/** Câu nhỏ kèm timestamp trong bài nghe chép chính tả */
export interface TranscriptSegment {
  id: number;
  speaker?: string;
  startTime: number;
  endTime: number;
  text: string;
  translation?: string;
}

/** Danh sách nguồn / bộ đề chuẩn gợi ý cho phần Luyện nghe */
export const LISTENING_SOURCE_PRESETS: { value: string; label: string }[] = [
  { value: '2026', label: 'ETS 2026' },
  { value: '2024', label: 'ETS 2024' },
  { value: '2023', label: 'ETS 2023' },
  { value: '2022', label: 'ETS 2022' },
  { value: 'Hacker TOEIC', label: 'Hacker TOEIC' },
  { value: 'Economy TOEIC', label: 'Economy TOEIC' },
  { value: 'YBM', label: 'YBM TOEIC' },
  { value: 'Chủ đề bổ trợ', label: 'Bài nghe chủ đề / Tự biên soạn' },
];

/** Định dạng hiển thị nhãn nguồn đề (VD: "2024" -> "ETS 2024", "Hacker TOEIC" -> "Hacker TOEIC") */
export function formatListeningSourceLabel(source?: string): string {
  const s = (source || '').trim();
  if (!s) return 'Chưa phân loại';
  if (/^\d{4}$/.test(s)) return `ETS ${s}`;
  if (s === 'Chủ đề bổ trợ') return 'Chủ đề / Tự biên soạn';
  return s;
}

/** @deprecated — dùng ListeningStimulus thay thế */
export interface DictationCardData {
  id: string;
  title?: string;
  testNumber: number;
  part: 'Part 1' | 'Part 2' | 'Part 3' | 'Part 4';
  year: string;
  totalQuestions: number;
  completedQuestions: number;
  correctCount?: number;
  wrongCount?: number;
  /** @deprecated dùng ProgressStatus thay cho string tiếng Việt */
  status: 'Chưa bắt đầu' | 'Đang luyện tập' | 'Đã hoàn thành';
  contentStatus?: 'DRAFT' | 'PUBLISHED';
  answeredQuestionIds?: (number | string)[];
  wrongQuestionIds?: (number | string)[];
  flaggedQuestionIds?: (number | string)[];
  userNotes?: Record<string, string>;
  selfAssessments?: Record<string, string>;
  lastQuestionIndex?: number;
  notesCount: number;
  vocabItems: { word: string; ipa: string; meaning: string; example?: string }[];
  questions: DictationQuestion[];
  originalTotalQuestions?: number;
  [key: string]: any;
}

/** @deprecated — dùng ListeningQuestion thay thế */
export interface DictationQuestion {
  id: number;
  stableKey?: string;
  question?: string;
  part: 'Part 1' | 'Part 2' | 'Part 3' | 'Part 4';
  audioUrl: string;
  imageUrl?: string;
  fullTranscript: string;
  vietnameseTranslation: string;
  options?: { [key: string]: string };
  optionTranslations?: { [key: string]: string };
  correctAnswer?: string;
  explanation: string;
  trapNote?: string;
  segments?: TranscriptSegment[];
  vocabList?: {
    word: string;
    pos: string;
    level: string;
    ipa: string;
    meaning: string;
    explanation?: string;
    example?: { en: string; vi: string };
    collocations?: { en: string; vi: string }[];
    synonyms?: { en: string; vi: string }[];
    antonyms?: { en: string; vi: string }[];
    wordFamily?: { word: string; pos: string; meaning: string }[];
    [key: string]: any;
  }[];
}

/** @deprecated — dùng ListeningStimulus thay thế */
export interface LevelCategoryCardData {
  id: string;
  part: 'Part 1' | 'Part 2' | 'Part 3' | 'Part 4';
  type: 'level' | 'category';
  title: string;
  targetLevel?: string;
  totalQuestions: number;
  completedQuestions: number;
  correctCount: number;
  wrongCount: number;
  /** @deprecated dùng ProgressStatus */
  status: 'Chưa luyện tập' | 'Đang học' | 'Đã hoàn thành';
  contentStatus?: 'DRAFT' | 'PUBLISHED';
  answeredQuestionIds?: (number | string)[];
  wrongQuestionIds?: (number | string)[];
  flaggedQuestionIds?: (number | string)[];
  userNotes?: Record<string, string>;
  lastQuestionIndex?: number;
  theorySummary: string;
  rules: string[];
  vocabBag: { word: string; ipa: string; meaning: string }[];
  questions: DictationQuestion[];
  originalTotalQuestions?: number;
  [key: string]: any;
}

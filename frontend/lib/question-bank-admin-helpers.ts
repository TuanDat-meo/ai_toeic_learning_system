import {
  chunkIdsForBulk,
  MAX_BULK_BATCH_SIZE,
  mergeBulkOutcomes,
  type BulkActionResultDto,
  type BulkItemOutcomeDto,
} from './vocabulary-admin-helpers.ts';

export {
  chunkIdsForBulk,
  MAX_BULK_BATCH_SIZE,
  mergeBulkOutcomes,
  type BulkActionResultDto,
  type BulkItemOutcomeDto,
};

export const BULK_UNAPPROVE_QUESTIONS_PATH = '/api/admin/question-bank/questions/unapprove';

export interface QuestionBackfillReportLike {
  dryRun: boolean;
  validQuestionsCount: number;
}

export interface VocabReconcileReportLike {
  dryRun: boolean;
  matchedCount: number;
}

export function canApplyQuestionBackfill(
  dryRunReport: QuestionBackfillReportLike | null,
  confirmInput: string,
): boolean {
  if (!dryRunReport || !dryRunReport.dryRun) return false;
  return confirmInput.trim() === String(dryRunReport.validQuestionsCount);
}

export function canApplyVocabReconcile(
  dryRunReport: VocabReconcileReportLike | null,
  confirmInput: string,
): boolean {
  if (!dryRunReport || !dryRunReport.dryRun) return false;
  return confirmInput.trim() === String(dryRunReport.matchedCount);
}

export function collectGroupQuestionIds(
  questions: ReadonlyArray<{ id: string | number }>,
): string[] {
  return Array.from(new Set(questions.map((q) => String(q.id).trim()).filter(Boolean)));
}

export function isQuestionLockConflictError(
  status: number | null | undefined,
  message: string | undefined | null,
): boolean {
  if (status === 409) return true;
  if (!message) return false;
  return /khóa|locked|PUBLISHED|bài làm|xung đột/i.test(message);
}

export type SourceComparisonStatus =
  | 'MATCH'
  | 'FORMAT_ONLY'
  | 'CONTENT_MISMATCH'
  | 'UNVERIFIABLE';

export function parseQuestionSourceMetadata(
  raw: string | null | undefined,
): Record<string, unknown> | null {
  if (!raw) return null;
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return null;
    return parsed as Record<string, unknown>;
  } catch {
    return null;
  }
}

function comparableSourceValue(value: unknown): string {
  if (Array.isArray(value)) {
    return value.map((item) => {
      if (item && typeof item === 'object' && !Array.isArray(item)) {
        const record = item as Record<string, unknown>;
        if (typeof record.id === 'string' && typeof record.text === 'string') {
          return `${record.id}:${record.text}`;
        }
      }
      return comparableSourceValue(item);
    }).join('|');
  }
  if (value && typeof value === 'object') {
    const record = value as Record<string, unknown>;
    return Object.keys(record).sort().map((key) => `${key}:${comparableSourceValue(record[key])}`).join('|');
  }
  return value == null ? '' : String(value);
}

function normalizeSourceText(value: unknown): string {
  return comparableSourceValue(value)
    .replace(/<[^>]*>/g, ' ')
    .replace(/&nbsp;|&#160;/gi, ' ')
    .replace(/&amp;/gi, '&')
    .replace(/&quot;/gi, '"')
    .replace(/&#39;|&apos;/gi, "'")
    .replace(/&lt;/gi, '<')
    .replace(/&gt;/gi, '>')
    .normalize('NFKC')
    .toLocaleLowerCase()
    .replace(/\s+/g, ' ')
    .trim();
}

export function compareQuestionSourceValues(
  original: unknown,
  current: unknown,
): SourceComparisonStatus {
  if (original == null || current == null) return 'UNVERIFIABLE';
  const normalizedOriginal = normalizeSourceText(original);
  const normalizedCurrent = normalizeSourceText(current);
  if (!normalizedOriginal || !normalizedCurrent) return 'UNVERIFIABLE';
  if (normalizedOriginal === normalizedCurrent) return 'MATCH';

  const withoutPunctuation = (value: string) => value
    .replace(/[^\p{L}\p{N}\s]/gu, '')
    .replace(/\s+/g, ' ')
    .trim();
  if (withoutPunctuation(normalizedOriginal) === withoutPunctuation(normalizedCurrent)) {
    return 'FORMAT_ONLY';
  }
  return 'CONTENT_MISMATCH';
}

export function getOriginDisplayLabel(origin: string | null | undefined): string {
  switch ((origin || '').toUpperCase()) {
    case 'READING':
      return 'Reading';
    case 'LISTENING':
      return 'Listening';
    case 'MOCK_TEST':
      return 'Đề thi thử';
    case 'MANUAL':
      return 'Nhập tay';
    case 'IMPORT':
      return 'Import';
    case 'GRAMMAR':
      return 'Ngữ pháp';
    case 'VOCABULARY':
      return 'Từ vựng';
    default:
      return origin || 'Chưa phân loại';
  }
}

export function getApprovalBadgeMeta(approvalStatus: string | null | undefined): {
  label: string;
  className: string;
} {
  switch ((approvalStatus || '').toUpperCase()) {
    case 'APPROVED':
      return { label: 'Đã duyệt', className: 'bg-emerald-100 text-emerald-700' };
    case 'REJECTED':
      return { label: 'Từ chối', className: 'bg-rose-100 text-rose-700' };
    default:
      return { label: 'Nháp (DRAFT)', className: 'bg-amber-100 text-amber-800' };
  }
}

export function getSourceStatusBadgeMeta(sourceStatus: string | null | undefined): {
  label: string;
  className: string;
} {
  if ((sourceStatus || '').toUpperCase() === 'ORPHANED') {
    return { label: 'Mồ côi (ORPHANED)', className: 'bg-orange-100 text-orange-800' };
  }
  return { label: 'Nguồn hoạt động', className: 'bg-sky-100 text-sky-700' };
}

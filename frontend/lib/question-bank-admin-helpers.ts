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
  questions: ReadonlyArray<{ id: string }>,
): string[] {
  return Array.from(new Set(questions.map((q) => q.id.trim()).filter(Boolean)));
}

export function isQuestionLockConflictError(
  status: number | null | undefined,
  message: string | undefined | null,
): boolean {
  if (status === 409) return true;
  if (!message) return false;
  return /khóa|locked|PUBLISHED|bài làm|xung đột/i.test(message);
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

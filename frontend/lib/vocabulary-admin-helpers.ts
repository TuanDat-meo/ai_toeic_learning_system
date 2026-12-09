export interface BulkItemOutcomeDto {
  id: string;
  status: 'SUCCESS' | 'SKIPPED' | 'FAILED' | string;
  reason: string;
}

export interface BulkActionResultDto {
  total: number;
  successCount: number;
  skippedCount: number;
  failedCount: number;
  items: BulkItemOutcomeDto[];
}

export interface MergePreviewLike {
  keepId: string;
  mergeIds: string[];
}

export interface BackfillReportLike {
  dryRun: boolean;
  setsToCreateOrUpdate: number;
}

export const MAX_BULK_BATCH_SIZE = 500;

export function chunkIdsForBulk(ids: ReadonlyArray<string | number>, maxBatchSize: number = MAX_BULK_BATCH_SIZE): string[][] {
  const clean = Array.from(new Set(ids.map((id) => String(id).trim()).filter(Boolean)));
  if (clean.length === 0) return [];
  const safeSize = Math.max(1, Math.min(maxBatchSize, MAX_BULK_BATCH_SIZE));
  const batches: string[][] = [];
  for (let i = 0; i < clean.length; i += safeSize) {
    batches.push(clean.slice(i, i + safeSize));
  }
  return batches;
}

export function mergeBulkOutcomes(results: BulkActionResultDto[]): BulkActionResultDto {
  const merged: BulkActionResultDto = {
    total: 0,
    successCount: 0,
    skippedCount: 0,
    failedCount: 0,
    items: [],
  };
  for (const res of results) {
    merged.total += res.total;
    merged.successCount += res.successCount;
    merged.skippedCount += res.skippedCount;
    merged.failedCount += res.failedCount;
    merged.items.push(...res.items);
  }
  return merged;
}

export function extractConflictWordId(message: string | undefined | null): string | null {
  if (!message) return null;
  const match = message.match(/id=([a-zA-Z0-9_-]+)/);
  return match ? match[1] : null;
}

export function isMergePreviewValidForSelection(
  preview: MergePreviewLike | null,
  keepId: string,
  mergeIds: string[],
): boolean {
  if (!preview || !keepId || mergeIds.length === 0) return false;
  if (preview.keepId !== keepId) return false;
  const currentSet = new Set(mergeIds);
  const previewSet = new Set(preview.mergeIds);
  if (currentSet.size !== previewSet.size) return false;
  for (const id of currentSet) {
    if (!previewSet.has(id)) return false;
  }
  return true;
}

export function computeExcludedWordIds(allDraftIds: string[], selectedIds: string[]): string[] {
  const selectedSet = new Set(selectedIds);
  return allDraftIds.filter((id) => !selectedSet.has(id));
}

export function canRunBackfillApply(
  dryRunReport: BackfillReportLike | null,
  confirmInput: string,
): boolean {
  if (!dryRunReport || !dryRunReport.dryRun) return false;
  return confirmInput.trim() === String(dryRunReport.setsToCreateOrUpdate);
}

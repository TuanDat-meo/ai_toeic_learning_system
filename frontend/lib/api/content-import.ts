import { apiBlobRequest, apiRequest, uploadAuthRequest, writeAuthRequest } from './client';

export type ImportedContentType =
  | 'VOCABULARY'
  | 'GRAMMAR'
  | 'LISTENING'
  | 'READING'
  | 'QUESTION'
  | 'MOCK_TEST';

export type ImportBatchSummary = {
  id: string;
  fileName: string;
  contentType: ImportedContentType;
  totalRecords: number;
  validCount: number;
  invalidCount: number;
  duplicateCount: number;
  publishedCount: number;
  status: 'PREVIEW' | 'SCHEDULED' | 'PUBLISHED' | 'PARTIAL' | 'PARTIAL_DELETED' | 'NO_VALID_ROWS' | 'DELETED';
  createdAt: string;
  completedAt: string | null;
  releaseAt: string | null;
};

export type ImportPreviewItem = {
  id: string;
  rowNumber: number;
  status: 'VALID' | 'INVALID' | 'DUPLICATE' | 'PUBLISHED' | 'DELETED';
  rawData: Record<string, unknown> | null;
  normalizedData: Record<string, unknown> | null;
  errors: string[];
  duplicateOfContentId: string | null;
  duplicateOfTitle: string | null;
  duplicateOfData: Record<string, unknown> | null;
  duplicateOfRowNumber: number | null;
  duplicateSource: 'PUBLISHED' | 'BATCH' | null;
  duplicateResolution: 'ADD_MEANING' | 'CREATE_NEW' | null;
};

export type ImportBatchDetails = {
  batch: ImportBatchSummary;
  items: ImportPreviewItem[];
  offset: number;
  limit: number;
  totalMatchingRecords: number;
  hasMore: boolean;
  filterCounts: {
    all: number;
    missingFields: number;
    uncertain: number;
    autoFilledValid: number;
    autoFilledInvalid: number;
  };
};

export type ImportReviewCategory =
  | 'MISSING_FIELDS'
  | 'UNCERTAIN'
  | 'AUTO_FILLED_VALID'
  | 'AUTO_FILLED_INVALID';

export type VocabularyRecognitionFieldMapping = {
  word?: string;
  meaning?: string;
  pos?: string;
  ipa?: string;
  exampleEn?: string;
  exampleVi?: string;
};

export type ContentImportDocumentExtraction = {
  fileName: string;
  contentType: ImportedContentType;
  text: string;
  storageKey: string;
};

export type ContentImportMediaAsset = {
  fileName: string;
  contentType: ImportedContentType;
  url: string;
  fieldName: 'audioUrl' | 'imageUrl';
  storageKey: string;
};

export type ParsedVocabularyFileRow = {
  rowNumber: number;
  data: Record<string, string>;
};

export function parseVocabularyQuickImportFile(file: File) {
  const body = new FormData();
  body.append('file', file);
  return uploadAuthRequest<ParsedVocabularyFileRow[]>('/api/admin/data/import/parse-vocabulary-file', body);
}

export function previewContentImport(
  type: ImportedContentType,
  file: File,
  target?: { setId?: string; setName?: string; releaseAt?: string },
) {
  const body = new FormData();
  body.append('type', type);
  body.append('file', file);
  if (target?.setId) body.append('vocabularySetId', target.setId);
  if (target?.setName) body.append('vocabularySetName', target.setName);
  if (target?.releaseAt) body.append('releaseAt', target.releaseAt);
  return uploadAuthRequest<ImportBatchDetails>('/api/admin/data/import/preview', body);
}

export function extractContentImportDocument(type: ImportedContentType, file: File) {
  const body = new FormData();
  body.append('type', type);
  body.append('file', file);
  return uploadAuthRequest<ContentImportDocumentExtraction>('/api/admin/data/import/extract', body);
}

export function uploadContentImportAsset(type: ImportedContentType, file: File) {
  const body = new FormData();
  body.append('type', type);
  body.append('file', file);
  return uploadAuthRequest<ContentImportMediaAsset>('/api/admin/data/import/assets', body);
}

export function listContentImportBatches(limit = 30) {
  return apiRequest<ImportBatchSummary[]>(`/api/admin/data/import/batches?limit=${limit}`);
}

export function getContentImportBatch(
  batchId: string,
  offset = 0,
  limit = 20,
  filters?: { status?: string; search?: string; category?: ImportReviewCategory | null },
) {
  const query = new URLSearchParams({ offset: String(offset), limit: String(limit) });
  if (filters?.status && filters.status !== 'ALL') query.set('status', filters.status);
  if (filters?.search?.trim()) query.set('search', filters.search.trim());
  if (filters?.category) query.set('category', filters.category);
  return apiRequest<ImportBatchDetails>(
    `/api/admin/data/import/batches/${encodeURIComponent(batchId)}?${query.toString()}`,
  );
}

export function addVocabularyPreviewItem(batchId: string, data: Record<string, unknown>) {
  return writeAuthRequest<ImportBatchDetails>(
    'POST',
    `/api/admin/data/import/batches/${encodeURIComponent(batchId)}/items`,
    data,
  );
}

export function updateVocabularyPreviewItem(
  batchId: string,
  itemId: string,
  data: Record<string, unknown>,
) {
  return writeAuthRequest<ImportBatchDetails>(
    'PUT',
    `/api/admin/data/import/batches/${encodeURIComponent(batchId)}/items/${encodeURIComponent(itemId)}`,
    data,
  );
}

export function updateVocabularyPreviewItems(
  batchId: string,
  updates: { itemId: string; data: Record<string, unknown> }[],
) {
  return writeAuthRequest<ImportBatchDetails>(
    'PUT',
    `/api/admin/data/import/batches/${encodeURIComponent(batchId)}/items/bulk`,
    updates,
  );
}

export function approveVocabularyPreviewItem(batchId: string, itemId: string) {
  return writeAuthRequest<ImportBatchDetails>(
    'PUT',
    `/api/admin/data/import/batches/${encodeURIComponent(batchId)}/items/${encodeURIComponent(itemId)}/approve`,
  );
}

export function approveAutoFilledVocabularyPreviewItems(batchId: string) {
  return writeAuthRequest<ImportBatchDetails>(
    'PUT',
    `/api/admin/data/import/batches/${encodeURIComponent(batchId)}/items/approve-auto-filled`,
  );
}

export function approveUncertainVocabularyPreviewItems(batchId: string) {
  return writeAuthRequest<ImportBatchDetails>(
    'PUT',
    `/api/admin/data/import/batches/${encodeURIComponent(batchId)}/items/approve-uncertain`,
  );
}

export function resolveVocabularyPreviewDuplicate(
  batchId: string,
  itemId: string,
  resolution: 'ADD_MEANING' | 'CREATE_NEW',
) {
  return writeAuthRequest<ImportBatchDetails>(
    'PUT',
    `/api/admin/data/import/batches/${encodeURIComponent(batchId)}/items/${encodeURIComponent(itemId)}/duplicate-resolution`,
    { resolution },
  );
}

export function deleteVocabularyPreviewItem(batchId: string, itemId: string) {
  return writeAuthRequest<ImportBatchDetails>(
    'DELETE',
    `/api/admin/data/import/batches/${encodeURIComponent(batchId)}/items/${encodeURIComponent(itemId)}`,
  );
}

export function deleteContentImportBatch(batchId: string) {
  return writeAuthRequest<void>(
    'DELETE',
    `/api/admin/data/import/batches/${encodeURIComponent(batchId)}`,
  );
}

export function revalidateContentImportBatch(batchId: string) {
  return writeAuthRequest<ImportBatchDetails>(
    'POST',
    `/api/admin/data/import/batches/${encodeURIComponent(batchId)}/revalidate`,
  );
}

export function downloadContentImportReviewReport(batchId: string) {
  return apiBlobRequest(
    `/api/admin/data/import/batches/${encodeURIComponent(batchId)}/review-report`,
  );
}

export function publishContentImport(
  batchId: string,
  options?: { alsoSyncListeningQuestionsToBank?: boolean; overwriteDuplicates?: boolean }
) {
  const params = new URLSearchParams();
  if (options?.alsoSyncListeningQuestionsToBank) params.set('alsoSyncListeningQuestionsToBank', 'true');
  if (options?.overwriteDuplicates) params.set('overwriteDuplicates', 'true');
  const qs = params.toString();
  return writeAuthRequest<ImportBatchSummary>(
    'POST',
    `/api/admin/data/import/batches/${encodeURIComponent(batchId)}/publish${qs ? `?${qs}` : ''}`,
  );
}

export function parseTextToContentImportPreview(
  type: ImportedContentType,
  payload: {
    text: string;
    fileName?: string;
    vocabularySetId?: string;
    vocabularySetName?: string;
    releaseAt?: string;
    recognitionInstructions?: string;
    vocabularyFieldMapping?: VocabularyRecognitionFieldMapping;
  },
) {
  return writeAuthRequest<ImportBatchDetails>(
    'POST',
    `/api/admin/data/import/parse-text-preview?type=${encodeURIComponent(type)}`,
    payload,
  );
}

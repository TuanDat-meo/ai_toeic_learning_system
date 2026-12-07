'use client';

import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import Link from 'next/link';
import {
  AlertCircle,
  ArrowDownToLine,
  CheckCircle2,
  Database,
  FileJson2,
  FileSpreadsheet,
  Headphones,
  FileText,
  LoaderCircle,
  RefreshCw,
  Search,
  ShieldCheck,
  Sparkles,
  Trash2,
  Upload,
  X,
} from 'lucide-react';
import {
  getContentImportBatch,
  listContentImportBatches,
  previewContentImport,
  publishContentImport,
  deleteContentImportBatch,
  revalidateContentImportBatch,
  downloadContentImportReviewReport,
  extractContentImportDocument,
  parseTextToContentImportPreview,
  uploadContentImportAsset,
  type ImportBatchDetails,
  type ImportReviewCategory,
  type ImportBatchSummary,
  type ImportedContentType,
  type ContentImportDocumentExtraction,
  type ContentImportMediaAsset,
  type VocabularyRecognitionFieldMapping,
} from '@/lib/api/content-import';
import { getVocabularySets } from '@/lib/api/vocabulary';
import type { VocabularyTestSet } from '@/app/admin/content/vocabulary/types';

import {
  CONTENT_TYPES,
  IMPORTABLE_CONTENT_TYPES,
  MAX_FILE_BYTES,
  STRUCTURED_EXTENSIONS,
  type PreviewStatusFilter,
} from './import/types';
import {
  cleanErrorMessage,
  extensionOf,
  formatGuidance,
  statusLabel,
} from './import/utils';
import { VocabularyPreviewList } from './import/VocabularyPreviewList';
import { GrammarPreviewList } from './import/GrammarPreviewList';
import { ReadingPreviewList } from './import/ReadingPreviewList';
import { GenericPreviewTable } from './import/GenericPreviewTable';
import { buildSampleExcelXlsxBlob } from '@/lib/api/listening';

function downloadSample(type: ImportedContentType, format: 'json' | 'csv' | 'xlsx') {
  const config = CONTENT_TYPES.find((c) => c.id === type) ?? CONTENT_TYPES[0];
  const filename = `mau-import-${type.toLowerCase()}.${format}`;

  if (format === 'xlsx') {
    const keys = Object.keys(config.sample);
    const values = keys.map((k) => {
      const val = config.sample[k];
      return typeof val === 'object' ? JSON.stringify(val) : String(val ?? '');
    });
    const blob = buildSampleExcelXlsxBlob(keys, values);
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = filename;
    link.click();
    URL.revokeObjectURL(url);
    return;
  }

  let content = '';
  if (format === 'json') {
    content = JSON.stringify([config.sample], null, 2);
  } else {
    const keys = Object.keys(config.sample);
    const values = keys.map((k) => {
      const val = config.sample[k];
      const str = typeof val === 'object' ? JSON.stringify(val) : String(val ?? '');
      return `"${str.replace(/"/g, '""')}"`;
    });
    content = `${keys.join(',')}\n${values.join(',')}`;
  }

  const blob = new Blob([content], { type: format === 'json' ? 'application/json' : 'text/csv' });
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = filename;
  link.click();
  URL.revokeObjectURL(url);
}

function downloadExtraction(extraction: ContentImportDocumentExtraction) {
  const blob = new Blob([JSON.stringify(extraction, null, 2)], { type: 'application/json' });
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = `${extraction.fileName.replace(/\.[^.]+$/, '')}-ocr-draft.json`;
  link.click();
  URL.revokeObjectURL(url);
}

function formatDate(value: string) {
  const date = new Date(value);
  return Number.isNaN(date.getTime())
    ? 'Không xác định'
    : new Intl.DateTimeFormat('vi-VN', { dateStyle: 'medium', timeStyle: 'short' }).format(date);
}

function isMissingVocabularyTargetError(error: unknown) {
  return error instanceof Error && error.message.includes('chưa có setId/topic');
}

function VocabularyTargetRecovery({
  sets,
  target,
  setTarget,
  newSetName,
  setNewSetName,
  processing,
  onRetry,
}: {
  sets: VocabularyTestSet[];
  target: string;
  setTarget: (target: string) => void;
  newSetName: string;
  setNewSetName: (name: string) => void;
  processing: boolean;
  onRetry: () => void;
}) {
  return (
    <div className="mt-3 rounded-xl border border-amber-200 bg-amber-50 p-4">
      <p className="text-sm font-semibold text-amber-950">Bổ sung bộ từ vựng còn thiếu</p>
      <p className="mt-1 text-xs leading-5 text-amber-900">
        Chọn bộ có sẵn hoặc nhập tên bộ mới. Hệ thống sẽ giữ nguyên dữ liệu hiện tại và thử tạo bản xem trước lại.
      </p>
      <label className="mt-3 block text-xs font-semibold text-slate-700" htmlFor="vocabulary-target-recovery">
        Bộ từ vựng
        <select
          id="vocabulary-target-recovery"
          value={target}
          onChange={(event) => setTarget(event.target.value)}
          disabled={processing}
          className="mt-1.5 h-10 w-full rounded-lg border border-slate-200 bg-white px-3 text-sm font-normal text-slate-800 outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-100 disabled:bg-slate-50"
        >
          {sets.map((set) => (
            <option key={set.id} value={set.id}>
              {set.title || set.name || set.id} ({set.id})
            </option>
          ))}
          <option value="__new__">Tạo bộ từ vựng mới</option>
        </select>
      </label>
      {target === '__new__' ? (
        <label className="mt-3 block text-xs font-semibold text-slate-700" htmlFor="vocabulary-target-recovery-name">
          Tên bộ từ vựng mới
          <input
            id="vocabulary-target-recovery-name"
            value={newSetName}
            onChange={(event) => setNewSetName(event.target.value)}
            maxLength={255}
            disabled={processing}
            placeholder="Ví dụ: TOEIC chủ đề văn phòng"
            className="mt-1.5 h-10 w-full rounded-lg border border-slate-200 bg-white px-3 text-sm font-normal text-slate-800 outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-100 disabled:bg-slate-50"
          />
        </label>
      ) : null}
      <button
        type="button"
        disabled={processing || (target === '__new__' && !newSetName.trim())}
        onClick={onRetry}
        className="mt-3 inline-flex h-9 items-center gap-2 rounded-lg bg-blue-600 px-3 text-xs font-semibold text-white transition hover:bg-blue-700 disabled:cursor-not-allowed disabled:opacity-50"
      >
        {processing ? <LoaderCircle size={14} className="animate-spin" aria-hidden="true" /> : <RefreshCw size={14} aria-hidden="true" />}
        Thử lại tạo bản xem trước
      </button>
    </div>
  );
}

export function ContentImportManagement() {
  const [type, setType] = useState<ImportedContentType>('VOCABULARY');
  const [showImportDialog, setShowImportDialog] = useState(false);
  const [file, setFile] = useState<File | null>(null);
  const [vocabularySets, setVocabularySets] = useState<VocabularyTestSet[]>([]);
  const [vocabularySetsError, setVocabularySetsError] = useState('');
  const [vocabularyTarget, setVocabularyTarget] = useState('__file__');
  const [newVocabularySetName, setNewVocabularySetName] = useState('');
  const [vocabularyReleaseAt, setVocabularyReleaseAt] = useState('');
  const [vocabularyTargetRequired, setVocabularyTargetRequired] = useState(false);
  const [batches, setBatches] = useState<ImportBatchSummary[]>([]);
  const [details, setDetails] = useState<ImportBatchDetails | null>(null);
  const [previewSearch, setPreviewSearch] = useState('');
  const [filterSearch, setFilterSearch] = useState('');
  const [previewStatus, setPreviewStatus] = useState<PreviewStatusFilter>('ALL');
  const [vocabularyReviewCategory, setVocabularyReviewCategory] = useState<ImportReviewCategory | null>(null);
  const [appliedFilters, setAppliedFilters] = useState<{
    batchId: string;
    status: PreviewStatusFilter;
    search: string;
    category: ImportReviewCategory | null;
  } | null>(null);
  const [extraction, setExtraction] = useState<ContentImportDocumentExtraction | null>(null);
  const [recognitionInstructions, setRecognitionInstructions] = useState('');
  const [vocabularyFieldMapping, setVocabularyFieldMapping] = useState<VocabularyRecognitionFieldMapping>({});
  const [mediaAsset, setMediaAsset] = useState<ContentImportMediaAsset | null>(null);
  const [batchToDelete, setBatchToDelete] = useState<ImportBatchSummary | null>(null);
  const [deletingBatch, setDeletingBatch] = useState(false);
  const [loadingHistory, setLoadingHistory] = useState(true);
  const [loadingDetails, setLoadingDetails] = useState(false);
  const [processing, setProcessing] = useState(false);
  const [confirmPublish, setConfirmPublish] = useState(false);
  const [confirmScheduledPublish, setConfirmScheduledPublish] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const fileInputRef = useRef<HTMLInputElement>(null);
  const previewListRef = useRef<HTMLDivElement>(null);
  const filterRequestId = useRef(0);

  const selectedType = useMemo(
    () => CONTENT_TYPES.find((contentType) => contentType.id === type)!,
    [type],
  );

  const filteredPreviewItems = details?.items ?? [];
  const totalMatchingRecords = details?.totalMatchingRecords
    ?? details?.batch.totalRecords
    ?? filteredPreviewItems.length;
  const hasMorePreviewItems = details
    ? details.hasMore ?? filteredPreviewItems.length < totalMatchingRecords
    : false;

  const refreshBatches = useCallback(async () => {
    try {
      setBatches(await listContentImportBatches());
      setError('');
    } catch (requestError) {
      setError(cleanErrorMessage(requestError));
    } finally {
      setLoadingHistory(false);
    }
  }, []);

  useEffect(() => {
    const timer = window.setTimeout(() => void refreshBatches(), 0);
    return () => window.clearTimeout(timer);
  }, [refreshBatches]);

  useEffect(() => {
    let active = true;
    getVocabularySets()
      .then((sets) => {
        if (active) setVocabularySets(sets);
      })
      .catch((requestError) => {
        if (active) {
          setVocabularySetsError(cleanErrorMessage(requestError));
        }
      });
    return () => { active = false; };
  }, []);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setFilterSearch(previewSearch.trim());
    }, 250);
    return () => window.clearTimeout(timer);
  }, [previewSearch]);

  useEffect(() => {
    const batchId = details?.batch.id;
    if (!batchId) return;
    if (
      appliedFilters?.batchId === batchId
      && appliedFilters.status === previewStatus
      && appliedFilters.search === filterSearch
      && appliedFilters.category === vocabularyReviewCategory
    ) return;

    const requestId = ++filterRequestId.current;
    setLoadingDetails(true);
    setError('');
    void getContentImportBatch(batchId, 0, 20, {
      status: previewStatus,
      search: filterSearch,
      category: vocabularyReviewCategory,
    }).then((updated) => {
      if (requestId !== filterRequestId.current) return;
      const filterIsActive = previewStatus !== 'ALL' || Boolean(filterSearch) || Boolean(vocabularyReviewCategory);
      const unsupportedFilterResponse = filterIsActive
        && (typeof updated.totalMatchingRecords !== 'number'
          || (previewStatus !== 'ALL' && updated.items.some((item) => item.status !== previewStatus)));
      if (unsupportedFilterResponse) {
        setError('Backend đang chạy phiên bản cũ, chưa hỗ trợ lọc toàn bộ lượt nhập. Hãy chạy `docker compose up --build -d backend frontend` từ thư mục dự án rồi tải lại trang.');
        return;
      }
      setDetails(updated);
      setAppliedFilters({
        batchId,
        status: previewStatus,
        search: filterSearch,
        category: vocabularyReviewCategory,
      });
    }).catch((requestError) => {
      if (requestId === filterRequestId.current) setError(cleanErrorMessage(requestError));
    }).finally(() => {
      if (requestId === filterRequestId.current) setLoadingDetails(false);
    });
  }, [appliedFilters, details?.batch.id, filterSearch, previewStatus, vocabularyReviewCategory]);

  async function handleDeleteBatch() {
    if (!batchToDelete) return;
    if (batchToDelete.status === 'PUBLISHED' || batchToDelete.status === 'PARTIAL') {
      setError('Không được xóa lô import đã publish dữ liệu.');
      setBatchToDelete(null);
      return;
    }
    setDeletingBatch(true);
    setError('');
    try {
      await deleteContentImportBatch(batchToDelete.id);
      if (details?.batch.id === batchToDelete.id) {
        setDetails(null);
      }
      setNotice(`Đã xóa lượt nhập "${batchToDelete.fileName}".`);
      setBatchToDelete(null);
      await refreshBatches();
    } catch (requestError) {
      setError(cleanErrorMessage(requestError));
    } finally {
      setDeletingBatch(false);
    }
  }

  async function openBatch(batchId: string) {
    const requestId = ++filterRequestId.current;
    setLoadingDetails(true);
    setDetails(null);
    setPreviewSearch('');
    setFilterSearch('');
    setPreviewStatus('ALL');
    setVocabularyReviewCategory(null);
    setAppliedFilters(null);
    setError('');
    setNotice('');
    try {
      const batch = await getContentImportBatch(batchId);
      if (requestId !== filterRequestId.current) return;
      setDetails(batch);
      setAppliedFilters({ batchId, status: 'ALL', search: '', category: null });
    } catch (requestError) {
      if (requestId === filterRequestId.current) setError(cleanErrorMessage(requestError));
    } finally {
      if (requestId === filterRequestId.current) setLoadingDetails(false);
    }
  }

  async function revalidateBatch() {
    if (!details || !['PREVIEW', 'NO_VALID_ROWS'].includes(details.batch.status)) return;
    setProcessing(true);
    setError('');
    setNotice('');
    try {
      await revalidateContentImportBatch(details.batch.id);
      const updated = await getContentImportBatch(details.batch.id, 0, 20, {
        status: appliedFilters?.batchId === details.batch.id ? appliedFilters.status : 'ALL',
        search: appliedFilters?.batchId === details.batch.id ? appliedFilters.search : '',
        category: appliedFilters?.batchId === details.batch.id ? appliedFilters.category : null,
      });
      setDetails(updated);
      await refreshBatches();
      setNotice('Đã kiểm tra lại dữ liệu bằng bộ quy tắc hiện tại.');
    } catch (requestError) {
      setError(cleanErrorMessage(requestError));
    } finally {
      setProcessing(false);
    }
  }

  async function downloadReviewReport() {
    if (!details) return;
    const batch = details.batch;
    setProcessing(true);
    setError('');
    setNotice('');
    try {
      if (['PREVIEW', 'NO_VALID_ROWS'].includes(batch.status)) {
        await revalidateContentImportBatch(batch.id);
        const updated = await getContentImportBatch(batch.id, 0, 20, {
          status: appliedFilters?.batchId === batch.id ? appliedFilters.status : 'ALL',
          search: appliedFilters?.batchId === batch.id ? appliedFilters.search : '',
          category: appliedFilters?.batchId === batch.id ? appliedFilters.category : null,
        });
        setDetails(updated);
        await refreshBatches();
      }

      const report = await downloadContentImportReviewReport(batch.id);
      const url = URL.createObjectURL(report);
      const link = document.createElement('a');
      link.href = url;
      link.download = `import-review-${batch.id}.csv`;
      link.click();
      window.setTimeout(() => URL.revokeObjectURL(url), 1000);
      setNotice(`Đã tải báo cáo gồm toàn bộ ${batch.totalRecords.toLocaleString('vi-VN')} dòng, không phụ thuộc bộ lọc hay số dòng đã tải trên màn hình.`);
    } catch (requestError) {
      setError(cleanErrorMessage(requestError));
    } finally {
      setProcessing(false);
    }
  }

  const loadPreviewPage = useCallback(async (offset: number) => {
    if (!details || loadingDetails || !appliedFilters) return;
    const requestId = ++filterRequestId.current;
    setLoadingDetails(true);
    setError('');
    try {
      const page = await getContentImportBatch(details.batch.id, offset, 20, {
        status: appliedFilters.status,
        search: appliedFilters.search,
        category: appliedFilters.category,
      });
      if (requestId !== filterRequestId.current) return;
      setDetails(page);
    } catch (requestError) {
      setError(cleanErrorMessage(requestError));
    } finally {
      if (requestId === filterRequestId.current) setLoadingDetails(false);
    }
  }, [appliedFilters, details, loadingDetails]);

  async function handlePreviewItemsUpdated(updated: ImportBatchDetails, revealUpdatedItems = false) {
    setError('');
    try {
      const filters = !revealUpdatedItems && appliedFilters?.batchId === updated.batch.id
        ? appliedFilters
        : { batchId: updated.batch.id, status: 'ALL' as const, search: '', category: null };
      const offset = revealUpdatedItems ? 0 : details?.batch.id === updated.batch.id ? details.offset : 0;
      if (revealUpdatedItems) {
        setPreviewStatus('ALL');
        setVocabularyReviewCategory(null);
        setPreviewSearch('');
        setFilterSearch('');
        setAppliedFilters(filters);
      }
      setDetails(await getContentImportBatch(updated.batch.id, offset, 20, filters));
    } catch (requestError) {
      setError(cleanErrorMessage(requestError));
    }
    await refreshBatches();
  }

  function handleVocabularyReviewFilterChange(category: ImportReviewCategory | null) {
    setPreviewStatus('ALL');
    setVocabularyReviewCategory(category);
  }

  async function publishBatch() {
    if (!details) return;
    setProcessing(true);
    setError('');
    setNotice('');
    try {
      await publishContentImport(details.batch.id);
      const updated = await getContentImportBatch(details.batch.id, 0, 20, {
        status: appliedFilters?.batchId === details.batch.id ? appliedFilters.status : 'ALL',
        search: appliedFilters?.batchId === details.batch.id ? appliedFilters.search : '',
        category: appliedFilters?.batchId === details.batch.id ? appliedFilters.category : null,
      });
      setDetails(updated);
      setNotice(updated.batch.releaseAt && new Date(updated.batch.releaseAt).getTime() > Date.now()
        ? `Đã publish ${updated.batch.publishedCount.toLocaleString('vi-VN')} mục và đặt lịch mở bộ từ vựng lúc ${formatDate(updated.batch.releaseAt)}. Toàn bộ bộ từ, kể cả từ cũ, sẽ hiển thị với học viên vào thời điểm đó.`
        : `Đã publish thành công ${updated.batch.publishedCount.toLocaleString('vi-VN')} mục hợp lệ vào hệ thống.`);
      if (details.batch.contentType === 'GRAMMAR') {
        if (typeof window !== 'undefined') {
          localStorage.removeItem('toeic_grammar_topics');
          window.dispatchEvent(new CustomEvent('toeic-grammar-topics-updated'));
        }
      } else if (details.batch.contentType === 'READING') {
        if (typeof window !== 'undefined') {
          window.dispatchEvent(
            new CustomEvent('toeic-reading-cards-updated', { detail: { source: 'content-import' } })
          );
        }
      }
      await refreshBatches();
    } catch (requestError) {
      setError(cleanErrorMessage(requestError));
    } finally {
      setProcessing(false);
      setConfirmPublish(false);
    }
  }

  function handleTypeChange(nextType: ImportedContentType) {
    setType(nextType);
    setVocabularyReleaseAt('');
    setVocabularyTargetRequired(false);
    setFile(null);
    if (fileInputRef.current) fileInputRef.current.value = '';
    setDetails(null);
    setExtraction(null);
    setMediaAsset(null);
    setError('');
    setNotice('');
  }

  function scheduledReleaseAt() {
    return type === 'VOCABULARY' && vocabularyReleaseAt
      ? new Date(vocabularyReleaseAt).toISOString()
      : undefined;
  }

  async function processFile() {
    if (!file) {
      setError('Chọn file trước khi tiếp tục.');
      return;
    }
    if (file.size > MAX_FILE_BYTES) {
      setError('File không được vượt quá 256 MB.');
      return;
    }

    const extension = extensionOf(file.name);
    if (type === 'VOCABULARY' && vocabularyTarget === '__new__' && !newVocabularySetName.trim()) {
      setError('Nhập tên bộ từ vựng mới trước khi tiếp tục.');
      return;
    }
    const vocabularyDestination = type !== 'VOCABULARY' || vocabularyTarget === '__file__'
      ? { releaseAt: scheduledReleaseAt() }
      : vocabularyTarget === '__new__'
        ? { setName: newVocabularySetName.trim(), releaseAt: scheduledReleaseAt() }
        : { setId: vocabularyTarget, releaseAt: scheduledReleaseAt() };

    filterRequestId.current += 1;
    setProcessing(true);
    setError('');
    setNotice('');
    setVocabularyTargetRequired(false);
    setExtraction(null);
    setMediaAsset(null);
    setDetails(null);

    try {
      if (STRUCTURED_EXTENSIONS.includes(extension)) {
        const batch = await previewContentImport(type, file, vocabularyDestination);
        setDetails(batch);
        setPreviewStatus('ALL');
        setPreviewSearch('');
        setFilterSearch('');
        setAppliedFilters({ batchId: batch.batch.id, status: 'ALL', search: '', category: null });
        setVocabularyReviewCategory(null);
        await refreshBatches();
      } else if (selectedType.mediaExtensions.includes(extension)) {
        const uploaded = await uploadContentImportAsset(type, file);
        setMediaAsset(uploaded);
        setNotice(`Đã lưu media. Dùng URL bên dưới trong trường ${uploaded.fieldName} của dữ liệu cấu trúc.`);
      } else {
        // Tài liệu (pdf/doc/docx/md/...): trích xuất text trước cho user review, rồi mới nhận dạng
        const extracted = await extractContentImportDocument(type, file);
        setExtraction(extracted);
        setShowImportDialog(false);
        setNotice(`Đã trích xuất văn bản từ "${extracted.fileName}". Kiểm tra nội dung bên dưới rồi bấm "Tự động nhận dạng sang xem trước".`);
        setFile(null);
        if (fileInputRef.current) fileInputRef.current.value = '';
        return; // không setFile(null) lại hay setShowImportDialog(false) ở finally
      }
      setFile(null);
      if (fileInputRef.current) fileInputRef.current.value = '';
      setShowImportDialog(false);
    } catch (requestError) {
      if (type === 'VOCABULARY' && isMissingVocabularyTargetError(requestError)) {
        setVocabularyTarget('__new__');
        setVocabularyTargetRequired(true);
        setError('Một hoặc nhiều dòng chưa có bộ từ vựng. Hãy chọn bộ có sẵn hoặc nhập tên bộ mới bên dưới.');
      } else {
        setError(cleanErrorMessage(requestError));
      }
    } finally {
      setProcessing(false);
    }
  }

  async function convertExtractionToPreview() {
    if (!extraction?.text) return;
    if (type === 'VOCABULARY' && vocabularyTarget === '__new__' && !newVocabularySetName.trim()) {
      setError('Nhập tên bộ từ vựng mới trước khi tiếp tục.');
      return;
    }
    const vocabularyDestination = type !== 'VOCABULARY' || vocabularyTarget === '__file__'
      ? { releaseAt: scheduledReleaseAt() }
      : vocabularyTarget === '__new__'
        ? { vocabularySetName: newVocabularySetName.trim(), releaseAt: scheduledReleaseAt() }
        : { vocabularySetId: vocabularyTarget, releaseAt: scheduledReleaseAt() };
    filterRequestId.current += 1;
    setProcessing(true);
    setError('');
    setNotice('');
    setVocabularyTargetRequired(false);
    try {
      const batch = await parseTextToContentImportPreview(type, {
        text: extraction.text,
        fileName: extraction.fileName,
        recognitionInstructions,
        vocabularyFieldMapping: type === 'VOCABULARY' ? vocabularyFieldMapping : undefined,
        ...vocabularyDestination,
      });
      setDetails(batch);
      setPreviewStatus('ALL');
      setPreviewSearch('');
      setFilterSearch('');
      setAppliedFilters({ batchId: batch.batch.id, status: 'ALL', search: '', category: null });
      setVocabularyReviewCategory(null);
      await refreshBatches();
      setNotice(`Đã tự động nhận dạng ${batch.batch.totalRecords.toLocaleString('vi-VN')} mục vào bản xem trước.`);
    } catch (requestError) {
      if (type === 'VOCABULARY' && isMissingVocabularyTargetError(requestError)) {
        setVocabularyTarget('__new__');
        setVocabularyTargetRequired(true);
        setError('Một hoặc nhiều dòng chưa có bộ từ vựng. Hãy chọn bộ có sẵn hoặc nhập tên bộ mới bên dưới.');
      } else {
        setError(cleanErrorMessage(requestError));
      }
    } finally {
      setProcessing(false);
    }
  }

  const detail = details?.batch;
  const canPublish = detail?.status === 'PREVIEW' && detail.validCount > 0;
  const currentFileExtension = file ? extensionOf(file.name) : '';
  const isStructuredFile = STRUCTURED_EXTENSIONS.includes(currentFileExtension);
  const isMediaFile = selectedType.mediaExtensions.includes(currentFileExtension);

  return (
    <main className="space-y-6">
      <header className="flex flex-col gap-4 lg:flex-row lg:items-end lg:justify-between">
        <div>
          <p className="text-xs font-semibold uppercase tracking-[0.14em] text-blue-600">Hệ thống / Dữ liệu</p>
          <h1 className="mt-2 text-2xl font-bold tracking-tight text-slate-950 md:text-3xl">Nhập và publish nội dung</h1>
          <p className="mt-2 max-w-3xl text-sm leading-6 text-slate-600">
            Chọn định dạng theo lĩnh vực, trích xuất tài liệu hoặc tải media, rồi kiểm tra dữ liệu có cấu trúc trước khi publish.
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <Link
            href="/admin/content/questions"
            className="inline-flex h-11 items-center gap-2 rounded-xl border border-slate-200 bg-white px-4 text-sm font-semibold text-slate-700 shadow-xs transition hover:bg-slate-50"
          >
            <Database size={16} aria-hidden="true" />
            Mở Ngân hàng câu hỏi
          </Link>
          <Link
            href="/admin/content/mock-tests"
            className="inline-flex h-11 items-center gap-2 rounded-xl border border-indigo-200 bg-indigo-50/70 px-4 text-sm font-semibold text-indigo-700 shadow-xs transition hover:bg-indigo-100"
          >
            <FileJson2 size={16} aria-hidden="true" />
            Nhập đề thi thử (ETS)
          </Link>
          <div className="hidden items-center gap-2 rounded-xl border border-blue-100 bg-blue-50 px-3 py-2 text-xs font-medium text-blue-800 sm:flex">
            <ShieldCheck size={16} aria-hidden="true" />
            Admin và giáo viên tạo preview · admin publish
          </div>
          <button
            type="button"
            disabled={processing}
            onClick={() => setShowImportDialog(true)}
            className="inline-flex h-11 items-center gap-2 rounded-xl bg-blue-600 px-4 text-sm font-semibold text-white shadow-xs transition hover:bg-blue-700 disabled:opacity-50"
          >
            <Upload size={16} aria-hidden="true" />
            Tạo lượt nhập
          </button>
        </div>
      </header>

      {/* Banner thông báo điều hướng cho Listening & Đề thi thử */}
      <div className="flex flex-col gap-3 rounded-2xl border border-blue-100 bg-linear-to-r from-blue-50/70 via-indigo-50/40 to-slate-50 p-4 sm:flex-row sm:items-center sm:justify-between">
        <div className="flex items-start gap-3">
          <div className="rounded-xl bg-blue-600/10 p-2 text-blue-700">
            <Sparkles size={18} />
          </div>
          <div>
            <h4 className="text-xs font-bold text-slate-900 sm:text-sm">Tạo trực tiếp Bài nghe và Đề thi thử</h4>
            <p className="mt-0.5 text-xs text-slate-600">
              Các bài nghe TOEIC Listening (Part 1–4, Chép chính tả) và Đề thi thử ETS hiện được tạo trực tiếp tại trang quản lý riêng biệt với trình biên soạn âm thanh &amp; đề thi chuyên dụng.
            </p>
          </div>
        </div>
        <div className="flex shrink-0 items-center gap-2">
          <Link
            href="/admin/content/listening"
            className="inline-flex h-9 items-center gap-1.5 rounded-xl border border-slate-200 bg-white px-3 text-xs font-semibold text-slate-700 shadow-xs transition hover:border-blue-300 hover:bg-blue-50 hover:text-blue-700"
          >
            <Headphones size={14} className="text-blue-600" />
            Tạo bài nghe
          </Link>
          <Link
            href="/admin/content/mock-tests"
            className="inline-flex h-9 items-center gap-1.5 rounded-xl border border-slate-200 bg-white px-3 text-xs font-semibold text-slate-700 shadow-xs transition hover:border-indigo-300 hover:bg-indigo-50 hover:text-indigo-700"
          >
            <FileText size={14} className="text-indigo-600" />
            Tạo đề thi thử
          </Link>
        </div>
      </div>

      {showImportDialog ? (
        <div className="fixed inset-0 z-[80] flex items-center justify-center bg-slate-950/50 p-4" role="presentation">
          <section
            role="dialog"
            aria-modal="true"
            aria-labelledby="create-import-title"
            className="max-h-[92vh] w-full max-w-2xl overflow-y-auto rounded-2xl bg-white shadow-2xl"
          >
            <div className="flex items-start justify-between gap-4 border-b border-slate-100 px-5 py-4 sm:px-6">
              <div>
                <p className="text-xs font-semibold uppercase tracking-wide text-blue-600">Bước 1 · Tải dữ liệu</p>
                <h2 id="create-import-title" className="mt-1 text-lg font-bold text-slate-900">Tạo bản xem trước</h2>
                <p className="mt-1 text-sm text-slate-500">Chọn loại nội dung và tải file tối đa 256 MB.</p>
              </div>
              <button
                type="button"
                aria-label="Đóng biểu mẫu nhập"
                disabled={processing}
                onClick={() => setShowImportDialog(false)}
                className="rounded-lg p-2 text-slate-500 hover:bg-slate-100 disabled:opacity-50"
              >
                <X size={18} />
              </button>
            </div>

            <div className="p-5 sm:p-6">
              {error ? (
                <div role="alert" className="mb-4 flex items-start gap-2 rounded-xl border border-red-200 bg-red-50 px-3 py-2.5 text-sm text-red-800">
                  <AlertCircle size={16} className="mt-0.5 shrink-0" aria-hidden="true" />
                  <p>{error}</p>
                </div>
              ) : null}
              {vocabularyTargetRequired && type === 'VOCABULARY' ? (
                <VocabularyTargetRecovery
                  sets={vocabularySets}
                  target={vocabularyTarget}
                  setTarget={setVocabularyTarget}
                  newSetName={newVocabularySetName}
                  setNewSetName={setNewVocabularySetName}
                  processing={processing}
                  onRetry={() => void processFile()}
                />
              ) : null}

              <div className="grid gap-4 sm:grid-cols-2">
                <label className="block">
                  <span className="mb-1.5 block text-xs font-semibold text-slate-700">Loại dữ liệu</span>
                  <select
                    value={type}
                    onChange={(event) => handleTypeChange(event.target.value as ImportedContentType)}
                    disabled={processing}
                    className="h-11 w-full rounded-xl border border-slate-200 bg-white px-3 text-sm text-slate-800 outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-100 disabled:bg-slate-50"
                  >
                    {IMPORTABLE_CONTENT_TYPES.map((contentType) => (
                      <option key={contentType.id} value={contentType.id}>
                        {contentType.label}
                      </option>
                    ))}
                  </select>
                </label>

                <div>
                  <span className="mb-1.5 block text-xs font-semibold text-slate-700">File</span>
                  <div className="flex h-11 items-center gap-3">
                    <label className="inline-flex h-10 shrink-0 cursor-pointer items-center gap-2 rounded-lg border border-slate-200 bg-white px-3 text-sm font-semibold text-slate-700 transition hover:border-blue-400 hover:bg-blue-50">
                      <Upload size={15} aria-hidden="true" />
                      Upload
                      <input
                        ref={fileInputRef}
                        type="file"
                        accept="*/*"
                        disabled={processing}
                        onChange={(event) => {
                          setFile(event.target.files?.[0] ?? null);
                          setError('');
                          setVocabularyTargetRequired(false);
                          setDetails(null);
                          setExtraction(null);
                          setMediaAsset(null);
                        }}
                        className="sr-only"
                      />
                    </label>
                    <span className="min-w-0 truncate text-xs text-slate-500">
                      {file ? file.name : 'Tối đa 256 MB'}
                    </span>
                  </div>
                </div>
                <p className="mt-2 text-xs leading-5 text-slate-500">
                  Tài liệu được nhận dạng theo nội dung thực kể cả khi tên đuôi sai; {formatGuidance(selectedType)}.
                </p>
              </div>

              {/* Thông báo điều hướng cho Listening & Đề thi thử */}
              <div className="mt-3.5 flex items-start gap-2.5 rounded-xl border border-amber-200 bg-amber-50/70 p-3 text-xs text-amber-900">
                <Sparkles size={16} className="mt-0.5 shrink-0 text-amber-600" aria-hidden="true" />
                <p className="leading-relaxed">
                  <span className="font-semibold">Lưu ý:</span> Chức năng nhập cho <strong>Bài nghe (Listening)</strong> và <strong>Đề thi thử</strong> hiện được tạo trực tiếp tại module chính để kiểm duyệt âm thanh &amp; cấu trúc đề chuẩn.
                  <span className="ml-1 inline-flex gap-2 font-medium">
                    <Link href="/admin/content/listening" className="text-blue-700 underline hover:text-blue-800">
                      Đến Quản lý Listening →
                    </Link>
                    <Link href="/admin/content/mock-tests" className="text-blue-700 underline hover:text-blue-800">
                      Đến Quản lý Đề thi thử →
                    </Link>
                  </span>
                </p>
              </div>

              {type === 'VOCABULARY' ? (
                <div className="mt-4 rounded-xl border border-blue-100 bg-blue-50/50 p-4">
                  {!vocabularyTargetRequired ? (
                    <>
                      <label className="block text-xs font-semibold text-slate-700" htmlFor="vocabulary-import-target">
                        Bộ từ vựng đích
                      </label>
                      <select
                        id="vocabulary-import-target"
                        value={vocabularyTarget}
                        onChange={(event) => {
                          setVocabularyTarget(event.target.value);
                          setError('');
                        }}
                        disabled={processing}
                        className="mt-1.5 h-10 w-full rounded-lg border border-slate-200 bg-white px-3 text-sm text-slate-800 outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-100 disabled:bg-slate-50"
                      >
                        <option value="__file__">Dùng setId/topic có trong file</option>
                        {vocabularySets.map((set) => (
                          <option key={set.id} value={set.id}>
                            {set.title || set.name || set.id} ({set.id})
                          </option>
                        ))}
                        <option value="__new__">Tạo bộ từ vựng mới</option>
                      </select>
                      {vocabularyTarget === '__new__' ? (
                        <label className="mt-3 block text-xs font-semibold text-slate-700" htmlFor="new-vocabulary-set-name">
                          Tên bộ từ vựng mới
                          <input
                            id="new-vocabulary-set-name"
                            value={newVocabularySetName}
                            onChange={(event) => setNewVocabularySetName(event.target.value)}
                            maxLength={255}
                            disabled={processing}
                            placeholder="Ví dụ: TOEIC chủ đề văn phòng"
                            className="mt-1.5 h-10 w-full rounded-lg border border-slate-200 bg-white px-3 text-sm font-normal text-slate-800 outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-100 disabled:bg-slate-50"
                          />
                        </label>
                      ) : null}
                    </>
                  ) : null}
                  <label className="mt-3 block text-xs font-semibold text-slate-700" htmlFor="vocabulary-import-release-at">
                    Thời gian mở bộ từ vựng
                    <input
                      id="vocabulary-import-release-at"
                      type="datetime-local"
                      value={vocabularyReleaseAt}
                      onChange={(event) => setVocabularyReleaseAt(event.target.value)}
                      disabled={processing}
                      className="mt-1.5 h-10 w-full rounded-lg border border-slate-200 bg-white px-3 text-sm font-normal text-slate-800 outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-100 disabled:bg-slate-50"
                    />
                    <span className="mt-1 block text-[11px] font-normal leading-4 text-slate-500">
                      Ngày được lưu vào bộ từ vựng khi bấm Publish. Nếu chọn ngày tương lai, nội dung import được lưu ngay nhưng toàn bộ bộ (kể cả từ cũ) sẽ ẩn với học viên đến ngày đó.
                    </span>
                  </label>
                </div>
              ) : null}

              <div className="mt-4 flex flex-wrap items-center gap-2">
                <button
                  type="button"
                  onClick={() => downloadSample(type, 'json')}
                  className="inline-flex h-8 items-center gap-1.5 rounded-lg px-2 text-xs font-medium text-slate-500 hover:bg-slate-100 hover:text-slate-700"
                >
                  <FileJson2 size={14} aria-hidden="true" />
                  Mẫu JSON
                </button>
                <button
                  type="button"
                  onClick={() => downloadSample(type, 'csv')}
                  className="inline-flex h-8 items-center gap-1.5 rounded-lg px-2 text-xs font-medium text-slate-500 hover:bg-slate-100 hover:text-slate-700"
                >
                  <FileSpreadsheet size={14} aria-hidden="true" />
                  Mẫu CSV
                </button>
                <button
                  type="button"
                  onClick={() => downloadSample(type, 'xlsx')}
                  className="inline-flex h-8 items-center gap-1.5 rounded-lg border border-emerald-200 bg-emerald-50/70 px-2.5 text-xs font-semibold text-emerald-800 hover:bg-emerald-100"
                >
                  <FileSpreadsheet size={14} aria-hidden="true" />
                  Mẫu Excel (.xlsx)
                </button>
                <button
                  type="button"
                  disabled={!file || processing}
                  onClick={() => void processFile()}
                  className="ml-auto inline-flex h-10 items-center gap-2 rounded-xl bg-blue-600 px-4 text-sm font-semibold text-white shadow-xs transition hover:bg-blue-700 disabled:cursor-not-allowed disabled:opacity-50"
                >
                  {processing ? (
                    <LoaderCircle size={16} className="animate-spin" aria-hidden="true" />
                  ) : (
                    <Upload size={16} aria-hidden="true" />
                  )}
                  {processing ? 'Đang xử lý…' : isMediaFile ? 'Tải media' : isStructuredFile ? 'Xem trước' : 'Trích xuất'}
                </button>
              </div>
            </div>
          </section>
        </div>
      ) : null}

      {error && !showImportDialog ? (
        <div role="alert" className="flex items-start gap-2 rounded-xl border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-800">
          <AlertCircle size={17} className="mt-0.5 shrink-0" aria-hidden="true" />
          <p>{error}</p>
        </div>
      ) : null}
      {vocabularyTargetRequired && !showImportDialog && extraction && type === 'VOCABULARY' ? (
        <VocabularyTargetRecovery
          sets={vocabularySets}
          target={vocabularyTarget}
          setTarget={setVocabularyTarget}
          newSetName={newVocabularySetName}
          setNewSetName={setNewVocabularySetName}
          processing={processing}
          onRetry={() => void convertExtractionToPreview()}
        />
      ) : null}

      {notice ? (
        <div role="status" className="flex items-start gap-2 rounded-xl border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm text-emerald-800">
          <CheckCircle2 size={17} className="mt-0.5 shrink-0" aria-hidden="true" />
          <p>{notice}</p>
        </div>
      ) : null}

      {extraction ? (
        <section className="rounded-2xl border border-sky-200 bg-white p-5 shadow-xs">
          <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
            <div>
              <h2 className="font-semibold text-slate-900">Văn bản trích xuất · {extraction.fileName}</h2>
              <p className="mt-1 text-xs leading-5 text-slate-500">
                Hãy rà soát và chuẩn hóa thành các trường bắt buộc trước khi import.
              </p>
            </div>
            <div className="flex flex-wrap items-center gap-2">
              <button
                type="button"
                onClick={() => downloadExtraction(extraction)}
                className="inline-flex h-9 shrink-0 items-center gap-2 rounded-lg border border-slate-200 px-3 text-xs font-semibold text-slate-700 hover:bg-slate-50"
              >
                <ArrowDownToLine size={14} aria-hidden="true" />
                Tải JSON nháp
              </button>
              <button
                type="button"
                disabled={processing}
                onClick={() => void convertExtractionToPreview()}
                className="inline-flex h-9 shrink-0 items-center gap-2 rounded-lg bg-blue-600 px-3 text-xs font-semibold text-white shadow-xs transition hover:bg-blue-700 disabled:opacity-50"
              >
                {processing ? <LoaderCircle size={14} className="animate-spin" aria-hidden="true" /> : <Sparkles size={14} aria-hidden="true" />}
                Tự động nhận dạng sang xem trước
              </button>
            </div>
          </div>
          {type === 'VOCABULARY' ? (
            <div className="mt-4 rounded-xl border border-blue-100 bg-blue-50/50 p-4">
              <h3 className="text-sm font-semibold text-slate-900">Ánh xạ nhãn trong tài liệu</h3>
              <p className="mt-1 text-xs leading-5 text-slate-600">
                Nhập đúng tiêu đề/cột xuất hiện trong file (ví dụ: “Từvựng”, “Nghĩa”, “Phiên âm”, “Ví dụ”),
                không nhập giá trị mẫu như “Abandon” hay “Từ bỏ”. Để trống trường không có trong file.
              </p>
              <div className="mt-3 grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
                {([
                  ['word', 'Từ tiếng Anh'],
                  ['meaning', 'Nghĩa'],
                  ['pos', 'Loại từ'],
                  ['ipa', 'Phiên âm'],
                  ['exampleEn', 'Ví dụ tiếng Anh'],
                  ['exampleVi', 'Dịch ví dụ'],
                ] as const).map(([field, label]) => (
                  <label key={field} className="text-xs font-medium text-slate-700">
                    {label}
                    <input
                      value={vocabularyFieldMapping[field] ?? ''}
                      onChange={(event) => setVocabularyFieldMapping((current) => ({
                        ...current,
                        [field]: event.target.value,
                      }))}
                      maxLength={100}
                      disabled={processing}
                      placeholder={`Nhãn nguồn cho ${label.toLowerCase()}`}
                      className="mt-1 block h-9 w-full rounded-lg border border-slate-200 bg-white px-2.5 text-sm font-normal outline-none focus:border-blue-500"
                    />
                  </label>
                ))}
              </div>
            </div>
          ) : null}
          <label className="mt-4 block text-xs font-semibold text-slate-700">
            Hướng dẫn nhận dạng riêng (không bắt buộc)
            <textarea
              value={recognitionInstructions}
              onChange={(event) => setRecognitionInstructions(event.target.value)}
              maxLength={4000}
              disabled={processing}
              rows={3}
              placeholder="Ví dụ: Mỗi mục gồm từ tiếng Anh, loại từ trong ngoặc, phiên âm và nghĩa tiếng Việt; bỏ qua tiêu đề và số trang."
              className="mt-1.5 w-full rounded-lg border border-slate-200 bg-white px-3 py-2 text-sm font-normal leading-5 outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-100 disabled:bg-slate-50"
            />
            <span className="mt-1 block font-normal text-slate-500">
              Hướng dẫn riêng sẽ dùng Gemini. Ánh xạ chỉ dùng Gemini nếu bộ nhận dạng không đọc được bố cục tài liệu; giới hạn 500.000 ký tự/lần.
            </span>
          </label>
          <label className="mt-4 block text-xs font-semibold text-slate-700">
            Văn bản trích xuất (có thể chỉnh sửa trước khi nhận dạng)
            <textarea
              value={extraction.text}
              onChange={(event) => setExtraction({ ...extraction, text: event.target.value })}
              disabled={processing}
              rows={12}
              className="mt-1.5 max-h-[32rem] min-h-48 w-full overflow-auto rounded-xl bg-slate-50 p-4 font-mono text-xs leading-5 text-slate-700 outline-none focus:ring-2 focus:ring-blue-100 disabled:opacity-70"
            />
          </label>
        </section>
      ) : null}

      {mediaAsset ? (
        <section className="rounded-2xl border border-emerald-200 bg-white p-5 shadow-xs">
          <h2 className="font-semibold text-slate-900">Media đã lưu trên Object Storage</h2>
          <p className="mt-1 break-all text-sm text-blue-700">
            <a href={mediaAsset.url} target="_blank" rel="noreferrer">
              {mediaAsset.url}
            </a>
          </p>
          <p className="mt-2 text-xs text-slate-500">
            Dùng URL trong trường {mediaAsset.fieldName} của dữ liệu cấu trúc.
          </p>
        </section>
      ) : null}

      <section className="grid gap-5 2xl:grid-cols-[minmax(0,1.5fr)_minmax(320px,0.7fr)]">
        <div className="min-w-0 space-y-4">
          {details ? (
            <section className="overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-xs">
              <header className="flex flex-col gap-3 border-b border-slate-100 px-5 py-4 sm:flex-row sm:items-center sm:justify-between">
                <div className="min-w-0">
                  <div className="flex flex-wrap items-center gap-2">
                    <h2 className="truncate font-semibold text-slate-900">{details.batch.fileName}</h2>
                    <span className="rounded-full bg-slate-100 px-2.5 py-1 text-[11px] font-semibold text-slate-600">
                      {CONTENT_TYPES.find((entry) => entry.id === details.batch.contentType)?.label}
                    </span>
                  </div>
                  <p className="mt-1 text-xs text-slate-500">
                    {formatDate(details.batch.createdAt)} · {statusLabel(details.batch.status)}
                  </p>
                  {details.batch.releaseAt ? (
                    <p className="mt-1 text-xs font-medium text-violet-700">
                      Ngày mở bộ từ vựng: {formatDate(details.batch.releaseAt)}
                    </p>
                  ) : null}
                </div>
                {canPublish ? (
                  <button
                    type="button"
                    disabled={processing}
                    onClick={() => {
                      setConfirmScheduledPublish(Boolean(
                        details.batch.releaseAt
                        && new Date(details.batch.releaseAt).getTime() > Date.now(),
                      ));
                      setConfirmPublish(true);
                    }}
                    className="inline-flex h-10 shrink-0 items-center justify-center gap-2 rounded-xl bg-emerald-600 px-4 text-sm font-semibold text-white hover:bg-emerald-700 disabled:opacity-50"
                  >
                    {processing ? <LoaderCircle size={16} className="animate-spin" /> : <Database size={16} />}
                    Publish {details.batch.validCount.toLocaleString('vi-VN')} dòng
                  </button>
                ) : null}
              </header>

              <div className="grid grid-cols-2 gap-px bg-slate-100 sm:grid-cols-4">
                {[
                  { label: 'Tổng dòng', value: details.batch.totalRecords, tone: 'text-slate-900' },
                  {
                    label: 'Hợp lệ',
                    value: ['PREVIEW', 'SCHEDULED'].includes(details.batch.status)
                      ? details.batch.validCount
                      : details.batch.publishedCount,
                    tone: 'text-emerald-700',
                  },
                  { label: 'Lỗi', value: details.batch.invalidCount, tone: 'text-red-700' },
                  { label: 'Trùng', value: details.batch.duplicateCount, tone: 'text-amber-700' },
                ].map((metric) => (
                  <div key={metric.label} className="bg-white px-4 py-3">
                    <p className="text-xs text-slate-500">{metric.label}</p>
                    <p className={`mt-1 text-xl font-bold ${metric.tone}`}>
                      {metric.value.toLocaleString('vi-VN')}
                    </p>
                  </div>
                ))}
              </div>

              {/* Thanh lọc & tìm kiếm */}
              <div className="flex flex-col gap-3 border-b border-slate-100 bg-white px-4 py-3 sm:flex-row sm:items-center">
                <label className="relative min-w-0 flex-1">
                  <span className="sr-only">Tìm trong bản xem trước</span>
                  <Search size={16} aria-hidden="true" className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-slate-400" />
                  <input
                    type="search"
                    value={previewSearch}
                    onChange={(event) => setPreviewSearch(event.target.value)}
                    placeholder="Tìm từ, nghĩa, nội dung, lỗi..."
                    className="h-10 w-full rounded-lg border border-slate-200 bg-white pl-9 pr-3 text-sm outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-100"
                  />
                </label>
                <label className="flex shrink-0 items-center gap-2">
                  <span className="text-xs font-medium text-slate-600">Trạng thái</span>
                  <select
                    value={previewStatus}
                    onChange={(event) => {
                      setVocabularyReviewCategory(null);
                      setPreviewStatus(event.target.value as PreviewStatusFilter);
                    }}
                    className="h-10 rounded-lg border border-slate-200 bg-white px-3 text-sm text-slate-700 outline-none focus:border-blue-500"
                  >
                    <option value="ALL">Tất cả</option>
                    <option value="VALID">Hợp lệ</option>
                    <option value="INVALID">Lỗi</option>
                    <option value="DUPLICATE">Trùng</option>
                    <option value="PUBLISHED">Đã publish</option>
                    <option value="DELETED">Đã xóa vĩnh viễn</option>
                  </select>
                </label>
                <span className="text-xs text-slate-500 sm:text-right">
                  {loadingDetails ? 'Đang tải...' : `${details.items.length.toLocaleString('vi-VN')} / ${totalMatchingRecords.toLocaleString('vi-VN')} dòng`}
                </span>
                {['PREVIEW', 'NO_VALID_ROWS'].includes(details.batch.status) ? (
                  <button
                    type="button"
                    disabled={processing || loadingDetails}
                    onClick={() => void revalidateBatch()}
                    className="inline-flex h-9 shrink-0 items-center gap-1.5 rounded-lg border border-blue-200 bg-blue-50 px-3 text-xs font-semibold text-blue-700 transition hover:bg-blue-100 disabled:opacity-50"
                  >
                    <RefreshCw size={14} className={processing ? 'animate-spin' : ''} aria-hidden="true" />
                    Kiểm tra lại
                  </button>
                ) : null}
                <button
                  type="button"
                  disabled={processing || loadingDetails}
                  onClick={() => void downloadReviewReport()}
                  title="Tải CSV chứa tất cả dòng, lỗi và thông tin trùng; không phụ thuộc bộ lọc hoặc danh sách đã tải."
                  className="inline-flex h-9 shrink-0 items-center gap-1.5 rounded-lg border border-emerald-200 bg-emerald-50 px-3 text-xs font-semibold text-emerald-700 transition hover:bg-emerald-100 disabled:opacity-50"
                >
                  {processing ? (
                    <LoaderCircle size={14} className="animate-spin" aria-hidden="true" />
                  ) : (
                    <FileSpreadsheet size={14} aria-hidden="true" />
                  )}
                  {processing ? 'Đang rà soát…' : 'Rà soát toàn bộ & tải CSV'}
                </button>
              </div>
              <p className="border-b border-slate-100 bg-slate-50 px-4 py-2 text-xs text-slate-500">
                Báo cáo CSV luôn có mọi dòng trong lượt nhập, kèm lỗi, dữ liệu gốc/đã chuẩn hóa và thông tin trùng; có thể lọc kỹ trong Excel.
              </p>
              {(previewSearch.trim() || previewStatus !== 'ALL') && hasMorePreviewItems ? (
                <p className="border-b border-slate-100 bg-slate-50 px-4 py-2 text-xs text-slate-500">
                  Bộ lọc đang áp dụng trên toàn bộ lượt nhập.
                </p>
              ) : null}

              {/* RENDER BẢN XEM TRƯỚC PHÂN THEO LOẠI NỘI DUNG */}
              <div
                ref={previewListRef}
                role="region"
                aria-label="Danh sách xem trước"
                tabIndex={0}
                className="max-h-[65vh] overflow-y-auto overscroll-contain focus:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-blue-500"
              >
                {details.items.length === 0 ? (
                  <p className="p-8 text-center text-sm text-slate-500">
                    {loadingDetails ? 'Đang tìm trong toàn bộ lượt nhập...' : 'Không tìm thấy mục phù hợp với bộ lọc.'}
                  </p>
                ) : details.batch.contentType === 'VOCABULARY' ? (
                  <VocabularyPreviewList
                    items={filteredPreviewItems}
                    fileName={details.batch.fileName}
                    totalRecords={totalMatchingRecords}
                    filterCounts={details.filterCounts}
                    activeFilter={vocabularyReviewCategory}
                    onFilterChange={handleVocabularyReviewFilterChange}
                    batchId={details.batch.id}
                    editable={['PREVIEW', 'NO_VALID_ROWS'].includes(details.batch.status)}
                    onBatchUpdated={(updated, revealUpdatedItems) =>
                      void handlePreviewItemsUpdated(updated, revealUpdatedItems)}
                  />
                ) : details.batch.contentType === 'GRAMMAR' ? (
                  <GrammarPreviewList
                    items={filteredPreviewItems}
                    fileName={details.batch.fileName}
                    totalRecords={totalMatchingRecords}
                    batchId={details.batch.id}
                    editable={['PREVIEW', 'NO_VALID_ROWS'].includes(details.batch.status)}
                    onBatchUpdated={(updated) => void handlePreviewItemsUpdated(updated)}
                  />
                ) : details.batch.contentType === 'READING' ? (
                  <ReadingPreviewList
                    items={filteredPreviewItems}
                    fileName={details.batch.fileName}
                    totalRecords={totalMatchingRecords}
                    batchId={details.batch.id}
                    editable={['PREVIEW', 'NO_VALID_ROWS'].includes(details.batch.status)}
                    onBatchUpdated={(updated) => void handlePreviewItemsUpdated(updated)}
                  />
                ) : (
                  <GenericPreviewTable items={filteredPreviewItems} />
                )}
              </div>
              <div className="flex flex-wrap items-center justify-between gap-3 border-t border-slate-100 px-4 py-3">
                <span className="text-xs text-slate-500">
                  {details.items.length > 0
                    ? `Dòng ${(details.offset + 1).toLocaleString('vi-VN')}–${(details.offset + details.items.length).toLocaleString('vi-VN')} / ${totalMatchingRecords.toLocaleString('vi-VN')}`
                    : `0 / ${totalMatchingRecords.toLocaleString('vi-VN')} dòng`}
                  {' · '}Trang {Math.floor(details.offset / 20) + 1} / {Math.max(1, Math.ceil(totalMatchingRecords / 20))}
                </span>
                <div className="flex gap-2">
                  <button
                    type="button"
                    disabled={loadingDetails || details.offset <= 0}
                    onClick={() => void loadPreviewPage(Math.max(0, details.offset - 20))}
                    className="rounded-lg border border-slate-200 px-3 py-1.5 text-xs font-semibold text-slate-700 hover:bg-slate-50 disabled:opacity-40"
                  >
                    Trang trước
                  </button>
                  <button
                    type="button"
                    disabled={loadingDetails || !hasMorePreviewItems}
                    onClick={() => void loadPreviewPage(details.offset + 20)}
                    className="rounded-lg border border-slate-200 px-3 py-1.5 text-xs font-semibold text-slate-700 hover:bg-slate-50 disabled:opacity-40"
                  >
                    Trang sau
                  </button>
                </div>
              </div>
            </section>
          ) : (
            <div className="rounded-2xl border border-dashed border-slate-200 bg-white p-12 text-center">
              <Upload size={32} className="mx-auto text-slate-400" />
              <h3 className="mt-3 text-sm font-bold text-slate-800">Chưa chọn lượt import nào</h3>
              <p className="mt-1 text-xs text-slate-500">
                Hãy bấm &quot;Tạo lượt nhập&quot; hoặc chọn một lượt từ lịch sử bên phải để kiểm tra dữ liệu.
              </p>
            </div>
          )}
        </div>

        {/* Lịch sử import */}
        <aside className="space-y-4">
          <div className="rounded-2xl border border-slate-200 bg-white p-4 shadow-xs">
            <div className="flex items-center justify-between pb-3 border-b border-slate-100">
              <h3 className="text-sm font-bold text-slate-900">Lịch sử import</h3>
              <button
                type="button"
                onClick={() => void refreshBatches()}
                disabled={loadingHistory}
                className="rounded-lg p-1.5 text-slate-400 hover:bg-slate-100 hover:text-slate-700"
                title="Làm mới"
              >
                <RefreshCw size={14} className={loadingHistory ? 'animate-spin' : ''} />
              </button>
            </div>

            <div className="mt-3 space-y-2 max-h-[600px] overflow-y-auto">
              {batches.map((batch) => {
                const isSelected = details?.batch.id === batch.id;
                const isPublished = batch.status === 'PUBLISHED'
                  || batch.status === 'PARTIAL'
                  || batch.status === 'PARTIAL_DELETED';
                return (
                  <div
                    key={batch.id}
                    className={`group relative flex items-center justify-between rounded-xl transition ${
                      isSelected
                        ? 'border border-blue-500 bg-blue-50/50 shadow-xs'
                        : 'border border-slate-100 hover:border-slate-200 hover:bg-slate-50/70'
                    }`}
                  >
                    <button
                      type="button"
                      onClick={() => void openBatch(batch.id)}
                      className="min-w-0 flex-1 p-3 text-left"
                    >
                      <div className="flex items-start justify-between gap-2">
                        <p className="text-xs font-bold text-slate-900 truncate">{batch.fileName}</p>
                        <span
                          className={`shrink-0 text-[10px] font-semibold ${
                            batch.status === 'DELETED' || batch.status === 'PARTIAL_DELETED'
                              ? 'text-slate-500'
                              : isPublished ? 'text-emerald-700' : 'text-blue-600'
                          }`}
                        >
                          {statusLabel(batch.status)}
                        </span>
                      </div>
                      <div className="mt-1 flex items-center gap-2 text-[11px] text-slate-500">
                        <span>{CONTENT_TYPES.find((t) => t.id === batch.contentType)?.label}</span>
                        <span>•</span>
                        <span>{batch.totalRecords} dòng</span>
                      </div>
                      <p className="mt-1 text-[10px] text-slate-400">{formatDate(batch.createdAt)}</p>
                      {batch.releaseAt ? (
                        <p className="mt-1 text-[10px] font-medium text-violet-700">
                          Mở bộ: {formatDate(batch.releaseAt)}
                        </p>
                      ) : null}
                    </button>

                    {/* Nút Xóa lượt nhập (Chỉ cho phép xóa khi chưa Publish) */}
                    <div className="pr-3 shrink-0">
                      {!isPublished ? (
                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            setBatchToDelete(batch);
                          }}
                          className="rounded-lg p-1.5 text-slate-400 opacity-80 transition hover:bg-red-50 hover:text-red-600 group-hover:opacity-100"
                          title="Xóa lượt nhập chưa publish này"
                        >
                          <Trash2 size={15} />
                        </button>
                      ) : (
                        <span
                          className="inline-flex items-center rounded-md px-1.5 py-0.5 text-[9px] font-bold text-slate-400"
                          title="Lô đã publish không thể xóa"
                        >
                          Đã lưu
                        </span>
                      )}
                    </div>
                  </div>
                );
              })}
              {batches.length === 0 ? (
                <p className="py-6 text-center text-xs text-slate-400">Chưa có lượt nhập nào.</p>
              ) : null}
            </div>
          </div>
        </aside>
      </section>

      {/* Dialog xác nhận xóa lượt nhập */}
      {batchToDelete ? (
        <div className="fixed inset-0 z-[90] flex items-center justify-center bg-slate-950/40 p-4">
          <div className="w-full max-w-sm rounded-2xl bg-white p-5 shadow-2xl">
            <h4 className="text-base font-bold text-slate-900">Xác nhận xóa lượt nhập</h4>
            <p className="mt-2 text-xs leading-relaxed text-slate-600">
              Bạn có chắc chắn muốn xóa lượt nhập <strong>&quot;{batchToDelete.fileName}&quot;</strong> ({statusLabel(batchToDelete.status)})?
              Thao tác này sẽ xóa toàn bộ dữ liệu xem trước của lượt nhập này.
            </p>
            <div className="mt-5 flex justify-end gap-2">
              <button
                type="button"
                disabled={deletingBatch}
                onClick={() => setBatchToDelete(null)}
                className="rounded-xl px-3.5 py-1.5 text-xs font-semibold text-slate-600 hover:bg-slate-100"
              >
                Hủy
              </button>
              <button
                type="button"
                disabled={deletingBatch}
                onClick={() => void handleDeleteBatch()}
                className="inline-flex items-center gap-1.5 rounded-xl bg-red-600 px-3.5 py-1.5 text-xs font-semibold text-white hover:bg-red-700 disabled:opacity-50"
              >
                {deletingBatch ? <LoaderCircle size={14} className="animate-spin" /> : <Trash2 size={14} />}
                {deletingBatch ? 'Đang xóa…' : 'Xóa ngay'}
              </button>
            </div>
          </div>
        </div>
      ) : null}

      {/* Dialog xác nhận publish */}
      {confirmPublish && details ? (
        <div className="fixed inset-0 z-[90] flex items-center justify-center bg-slate-950/40 p-4">
          <div className="w-full max-w-md rounded-2xl bg-white p-6 shadow-2xl">
            <h4 className="text-lg font-bold text-slate-900">
              {confirmScheduledPublish
                ? 'Publish và lên lịch mở bộ'
                : 'Xác nhận publish nội dung'}
            </h4>
            <p className="mt-2 text-xs leading-5 text-slate-600">
              {confirmScheduledPublish
                ? <>Bạn đang publish <strong>{details.batch.validCount}</strong> dòng từ file <strong>{details.batch.fileName}</strong> ngay bây giờ và đặt bộ từ vựng mở cho học viên lúc <strong>{formatDate(details.batch.releaseAt || '')}</strong>. Toàn bộ bộ từ, kể cả các từ đã có, sẽ ẩn đến thời điểm đó.</>
                : <>Bạn đang chuẩn bị publish <strong>{details.batch.validCount}</strong> dòng hợp lệ từ file <strong>{details.batch.fileName}</strong> vào hệ thống học tập. Dữ liệu sẽ có hiệu lực ngay cho người học.</>}
            </p>
            <div className="mt-6 flex justify-end gap-2.5">
              <button
                type="button"
                onClick={() => setConfirmPublish(false)}
                disabled={processing}
                className="rounded-xl px-4 py-2 text-xs font-semibold text-slate-600 hover:bg-slate-100"
              >
                Hủy
              </button>
              <button
                type="button"
                disabled={processing}
                onClick={() => void publishBatch()}
                className="inline-flex items-center gap-2 rounded-xl bg-emerald-600 px-4 py-2 text-xs font-semibold text-white shadow-xs hover:bg-emerald-700 disabled:opacity-50"
              >
                {processing ? <LoaderCircle size={15} className="animate-spin" /> : <Database size={15} />}
                {processing ? 'Đang lưu…' : confirmScheduledPublish
                  ? 'Publish và đặt lịch mở bộ'
                  : 'Xác nhận Publish'}
              </button>
            </div>
          </div>
        </div>
      ) : null}
    </main>
  );
}

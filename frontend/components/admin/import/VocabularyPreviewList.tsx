'use client';

import { useEffect, useState, type FormEvent } from 'react';
import {
  AlertCircle,
  CheckCircle2,
  CheckCheck,
  ExternalLink,
  LoaderCircle,
  Pencil,
  Plus,
  Search,
  Save,
  Trash2,
  Upload,
  X,
} from 'lucide-react';
import {
  type ImportReviewCategory,
  approveAutoFilledVocabularyPreviewItems,
  approveUncertainVocabularyPreviewItems,
  approveVocabularyPreviewItem,
  addVocabularyPreviewItem,
  deleteVocabularyPreviewItem,
  getContentImportBatch,
  revalidateContentImportBatch,
  resolveVocabularyPreviewDuplicate,
  updateVocabularyPreviewItem,
  updateVocabularyPreviewItems,
  uploadContentImportAsset,
  type ImportBatchDetails,
} from '@/lib/api/content-import';
import {
  lookupEnglishDictionary,
  type EnglishDictionarySuggestion,
} from '@/lib/api/english-dictionary';
import {
  firstText,
  normalizePartOfSpeech,
  partOfSpeechLabel,
  textList,
} from './utils';

const DICTIONARY_AUTO_FILLED_FIELD = '_dictionaryAutoFilled';
const PREVIEW_PAGE_SIZE = 20;

function isMissingFieldError(error: string) {
  return /thiếu trường|thiếu dữ liệu|cần có|bắt buộc|required|missing required/i.test(error);
}

export function VocabularyPreviewList({
  items,
  fileName,
  totalRecords,
  filterCounts,
  activeFilter,
  onFilterChange,
  batchId,
  editable,
  onBatchUpdated,
}: {
  items: ImportBatchDetails['items'];
  fileName: string;
  totalRecords: number;
  filterCounts: ImportBatchDetails['filterCounts'];
  activeFilter: ImportReviewCategory | null;
  onFilterChange: (filter: ImportReviewCategory | null) => void;
  batchId: string;
  editable: boolean;
  onBatchUpdated: (batch: ImportBatchDetails, revealUpdatedItems?: boolean) => void;
}) {
  const [editingItemId, setEditingItemId] = useState<string | null>(null);
  const [form, setForm] = useState({
    word: '',
    meaning: '',
    ipa: '',
    partOfSpeech: 'Verb',
    level: '',
    exampleEn: '',
    exampleVi: '',
    topic: '',
    subCategory: '',
    wordFamily: '',
    audioUrl: '',
    synonyms: '',
    antonyms: '',
    recognitionSourceText: '',
  });
  const [editingSenses, setEditingSenses] = useState<
    { partOfSpeech: string; subCategory?: string; meaning: string; example?: string }[]
  >([]);
  const [saving, setSaving] = useState(false);
  const [uploadingAudio, setUploadingAudio] = useState(false);
  const [editError, setEditError] = useState('');
  const [dictionarySuggestion, setDictionarySuggestion] = useState<EnglishDictionarySuggestion | null>(null);
  const [dictionaryLoadingWord, setDictionaryLoadingWord] = useState('');
  const [dictionaryError, setDictionaryError] = useState<{ word: string; message: string } | null>(null);
  const [batchSuggestions, setBatchSuggestions] = useState<Record<string, EnglishDictionarySuggestion>>({});
  const [batchSuggestionErrors, setBatchSuggestionErrors] = useState<{ word: string; message: string }[]>([]);
  const [batchSuggestionProgress, setBatchSuggestionProgress] = useState<{
    phase: 'loading' | 'lookup' | 'saving';
    completed: number;
    total: number;
  } | null>(null);
  const [batchSuggestionNotice, setBatchSuggestionNotice] = useState('');
  const [applyingBatchSuggestions, setApplyingBatchSuggestions] = useState(false);
  const [approvingItemId, setApprovingItemId] = useState<string | null>(null);
  const [approvingAllAutoFilled, setApprovingAllAutoFilled] = useState(false);
  const [approvingAllUncertain, setApprovingAllUncertain] = useState(false);
  const [pendingDuplicate, setPendingDuplicate] = useState<ImportBatchDetails['items'][number] | null>(null);
  const [pendingDelete, setPendingDelete] = useState<ImportBatchDetails['items'][number] | null>(null);

  useEffect(() => {
    const word = form.word.trim();
    if (!editingItemId || word.length < 2
      || !/^[a-zA-Z][a-zA-Z' -]*(?:\([a-zA-Z' -]+\)[a-zA-Z' -]*)?$/.test(word)) {
      return;
    }

    const controller = new AbortController();
    const timer = window.setTimeout(async () => {
      setDictionaryLoadingWord(word);
      setDictionarySuggestion((current) =>
        current?.word.toLowerCase() === word.toLowerCase() ? current : null,
      );
      setDictionaryError(null);
      try {
        const suggestion = await lookupEnglishDictionary(word, controller.signal);
        if (controller.signal.aborted) return;
        setDictionarySuggestion(suggestion);
      } catch (requestError) {
        if (controller.signal.aborted) return;
        setDictionaryError({
          word,
          message: requestError instanceof Error ? requestError.message : 'Không thể lấy gợi ý từ điển.',
        });
      } finally {
        if (!controller.signal.aborted) setDictionaryLoadingWord('');
      }
    }, 500);

    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [editingItemId, form.word]);

  function handleWordChange(word: string) {
    setForm((current) => ({ ...current, word }));
    setDictionarySuggestion(null);
    setDictionaryLoadingWord('');
    setDictionaryError(null);
  }

  function startAdding() {
    setEditingItemId('new');
    setEditingSenses([]);
    setForm({
      word: '', meaning: '', ipa: '', partOfSpeech: 'Verb', level: 'B2',
      exampleEn: '', exampleVi: '', topic: '', subCategory: '', wordFamily: '', audioUrl: '', synonyms: '', antonyms: '',
      recognitionSourceText: '',
    });
    setEditError('');
    setDictionarySuggestion(null);
    setDictionaryLoadingWord('');
    setDictionaryError(null);
  }

  function startEditing(
    item: ImportBatchDetails['items'][number],
    selectedSuggestion?: EnglishDictionarySuggestion,
    selectedMeaning?: EnglishDictionarySuggestion['meanings'][number],
  ) {
    const data = item.normalizedData ?? {};
    const raw = item.rawData ?? {};
    const rawSenses = Array.isArray(data.senses) ? data.senses : Array.isArray(raw.senses) ? raw.senses : [];
    setEditingSenses(rawSenses.flatMap((value) => {
      if (!value || typeof value !== 'object') return [];
      const sense = value as Record<string, unknown>;
      const partOfSpeech = firstText(sense.partOfSpeech, sense.part_of_speech, sense.pos);
      const meaning = firstText(sense.meaning, sense.meaningVi, sense.meaning_vi);
      if (!partOfSpeech || !meaning) return [];
      return [{
        partOfSpeech,
        subCategory: firstText(sense.subCategory, sense.sub_category),
        meaning,
        example: firstText(sense.example, sense.exampleEn, sense.example_en),
      }];
    }));
    const rawExamples = Array.isArray(raw.examples) ? raw.examples[0]
      : Array.isArray(data.examples) ? data.examples[0]
      : undefined;
    const exampleData = rawExamples && typeof rawExamples === 'object'
      ? rawExamples as Record<string, unknown>
      : {};
    setEditingItemId(item.id);
    const currentForm = {
      word: firstText(data.word, raw.word) ?? '',
      meaning: firstText(data.meaning, raw.meaning, raw.meaningVi, data.meaningVi) ?? '',
      ipa: firstText(data.ipa, raw.ipa) ?? '',
      partOfSpeech: normalizePartOfSpeech(
        firstText(data.pos, data.partOfSpeech, raw.pos, raw.partOfSpeech),
      ),
      level: ['A1', 'A2', 'B1', 'B2', 'C1', 'C2'].includes(firstText(data.level, raw.level) ?? '')
        ? firstText(data.level, raw.level)!
        : 'B2',
      exampleEn: firstText(data.exampleEn, data.example, raw.exampleEn, raw.example,
        exampleData.sentenceEn, exampleData.sentence) ?? '',
      exampleVi: firstText(data.exampleVi, raw.exampleVi, exampleData.sentenceVi,
        exampleData.translation) ?? '',
      topic: firstText(data.topic, data.category, raw.topic, raw.category, raw.themeEn,
        raw.tag) ?? '',
      subCategory: firstText(data.subCategory, data.sub_category, raw.subCategory, raw.sub_category,
        rawSenses[0] && typeof rawSenses[0] === 'object'
          ? (rawSenses[0] as Record<string, unknown>).subCategory
            ?? (rawSenses[0] as Record<string, unknown>).sub_category
          : undefined) ?? '',
      wordFamily: firstText(data.wordFamily, data.word_family, raw.wordFamily, raw.word_family) ?? '',
      audioUrl: firstText(data.audioUrl, raw.audioUrl) ?? '',
      synonyms: textList(data.synonyms ?? raw.synonyms).join(', '),
      antonyms: textList(data.antonyms ?? raw.antonyms).join(', '),
      recognitionSourceText: firstText(raw.recognitionSourceText) ?? '',
    };
    setForm(selectedSuggestion && selectedMeaning ? {
      ...currentForm,
      meaning: currentForm.meaning || selectedMeaning.meaningVi,
      ipa: currentForm.ipa || selectedSuggestion.phonetic,
      partOfSpeech: selectedMeaning.partOfSpeech
        ? normalizePartOfSpeech(selectedMeaning.partOfSpeech)
        : currentForm.partOfSpeech,
      exampleEn: currentForm.exampleEn || selectedMeaning.example,
      audioUrl: currentForm.audioUrl || selectedSuggestion.audioUrl,
      synonyms: currentForm.synonyms || selectedMeaning.synonyms.join(', '),
      antonyms: currentForm.antonyms || selectedMeaning.antonyms.join(', '),
    } : currentForm);
    setEditError('');
    setDictionarySuggestion(null);
    setDictionaryLoadingWord('');
    setDictionaryError(null);
  }

  function applyDictionarySuggestion(
    suggestion: EnglishDictionarySuggestion,
    meaning: EnglishDictionarySuggestion['meanings'][number],
  ) {
    setForm((current) => ({
      ...current,
      word: current.word.trim() || suggestion.word,
      meaning: meaning.meaningVi || current.meaning,
      ipa: suggestion.phonetic || current.ipa,
      partOfSpeech: meaning.partOfSpeech
        ? normalizePartOfSpeech(meaning.partOfSpeech)
        : current.partOfSpeech,
      exampleEn: current.exampleEn || meaning.example,
      audioUrl: current.audioUrl || suggestion.audioUrl,
      synonyms: current.synonyms || meaning.synonyms.join(', '),
      antonyms: current.antonyms || meaning.antonyms.join(', '),
    }));
  }

  function getDictionaryCandidates(sourceItems: ImportBatchDetails['items'] = items) {
    return sourceItems.flatMap((item) => {
      if (item.status !== 'INVALID') return [];
      const data = { ...(item.rawData ?? {}), ...(item.normalizedData ?? {}) };
      const word = firstText(data.word);
      if (!word || !/^[a-zA-Z][a-zA-Z' -]*(?:\([a-zA-Z' -]+\)[a-zA-Z' -]*)?$/.test(word)) return [];
      return [{ item, data, word }];
    });
  }

  async function lookupBatchSuggestions(automatic: boolean) {
    const candidates = automatic ? [] : getDictionaryCandidates();
    if (!automatic && !candidates.length) return;

    setBatchSuggestionProgress({
      phase: automatic ? 'loading' : 'lookup',
      completed: 0,
      total: candidates.length,
    });
    setBatchSuggestionErrors([]);
    setBatchSuggestions({});
    setBatchSuggestionNotice('');
    setApplyingBatchSuggestions(automatic);

    try {
      let allCandidates = candidates;
      if (automatic) {
        const invalidItems: ImportBatchDetails['items'] = [];
        let offset = 0;
        let totalInvalid = 0;
        let hasMore = true;
        while (hasMore) {
          const page = await getContentImportBatch(batchId, offset, PREVIEW_PAGE_SIZE, { status: 'INVALID' });
          totalInvalid = page.totalMatchingRecords;
          invalidItems.push(...page.items);
          offset += page.items.length;
          hasMore = page.hasMore;
          setBatchSuggestionProgress({
            phase: 'loading',
            completed: invalidItems.length,
            total: totalInvalid,
          });
          if (page.items.length === 0) break;
        }
        allCandidates = getDictionaryCandidates(invalidItems);
      }

      if (!allCandidates.length) {
        if (!automatic) return;
        setBatchSuggestionProgress({ phase: 'saving', completed: 0, total: 1 });
        const updated = await revalidateContentImportBatch(batchId);
        onBatchUpdated(updated, true);
        setBatchSuggestionNotice(
          `Không có mục lỗi tra từ điển được trong toàn bộ lô. Đã kiểm tra lại: ${updated.batch.validCount} hợp lệ, ${updated.batch.invalidCount} còn lỗi.`,
        );
        return;
      }

      setBatchSuggestionProgress({
        phase: 'lookup',
        completed: 0,
        total: allCandidates.length,
      });
      const results: Record<string, EnglishDictionarySuggestion> = {};
      const errors: { word: string; message: string }[] = [];
      let cursor = 0;
      let completed = 0;
      const worker = async () => {
        while (cursor < allCandidates.length) {
          const candidate = allCandidates[cursor++];
          try {
            results[candidate.item.id] = await lookupEnglishDictionary(candidate.word);
          } catch (requestError) {
            errors.push({
              word: candidate.word,
              message: requestError instanceof Error ? requestError.message : 'Không thể lấy gợi ý từ điển.',
            });
          } finally {
            completed += 1;
            setBatchSuggestionProgress({
              phase: 'lookup',
              completed,
              total: allCandidates.length,
            });
          }
        }
      };

      await Promise.all(Array.from({ length: Math.min(4, allCandidates.length) }, () => worker()));
      setBatchSuggestionErrors(errors);
      if (!automatic) {
        setBatchSuggestions(results);
        setBatchSuggestionNotice(
          `Đã tra được ${Object.keys(results).length}/${allCandidates.length} mục ở trang hiện tại. Chọn gợi ý ở từng dòng để mở form chỉnh sửa.`,
        );
        return;
      }

      const updates = allCandidates.flatMap(({ item, data }) => {
        const suggestion = results[item.id];
        if (!suggestion) return [];
        const primaryMeaning = suggestion.meanings.find((meaning) => meaning.meaningVi)
          ?? suggestion.meanings[0];
        const updatedData: Record<string, unknown> = { ...data };
        const senses = Array.isArray(updatedData.senses)
          ? updatedData.senses.filter(
              (sense): sense is Record<string, unknown> => Boolean(sense) && typeof sense === 'object',
            )
          : [];
        const hasSenseMeaning = senses.some((sense) =>
          Boolean(firstText(sense.meaning, sense.meaningVi, sense.meaning_vi)),
        );
        if (!firstText(updatedData.meaning, updatedData.meaningVi)
          && !hasSenseMeaning
          && primaryMeaning?.meaningVi) {
          updatedData.meaning = primaryMeaning.meaningVi;
        }
        if (!firstText(updatedData.ipa) && suggestion.phonetic) updatedData.ipa = suggestion.phonetic;
        if (!firstText(updatedData.pos, updatedData.partOfSpeech) && primaryMeaning?.partOfSpeech) {
          updatedData.pos = normalizePartOfSpeech(primaryMeaning.partOfSpeech);
        }
        if (!firstText(updatedData.exampleEn) && primaryMeaning?.example) {
          updatedData.exampleEn = primaryMeaning.example;
        }
        if (!firstText(updatedData.audioUrl) && suggestion.audioUrl) updatedData.audioUrl = suggestion.audioUrl;
        if (!textList(updatedData.synonyms).length && primaryMeaning?.synonyms.length) {
          updatedData.synonyms = primaryMeaning.synonyms;
        }
        if (!textList(updatedData.antonyms).length && primaryMeaning?.antonyms.length) {
          updatedData.antonyms = primaryMeaning.antonyms;
        }
        if (JSON.stringify(updatedData) === JSON.stringify(data)) return [];
        updatedData[DICTIONARY_AUTO_FILLED_FIELD] = true;
        return [{ itemId: item.id, data: updatedData }];
      });

      if (!updates.length) {
        setBatchSuggestionProgress({ phase: 'saving', completed: 0, total: 1 });
        const updated = await revalidateContentImportBatch(batchId);
        onBatchUpdated(updated, true);
        setBatchSuggestionNotice(
          `Tra được ${Object.keys(results).length}/${allCandidates.length} mục nhưng không tìm thấy giá trị phù hợp cho trường trống. Đã kiểm tra lại toàn bộ lô: ${updated.batch.validCount} hợp lệ, ${updated.batch.invalidCount} còn lỗi.`,
        );
      } else {
        setBatchSuggestionProgress({ phase: 'saving', completed: 0, total: 1 });
        const updated = await updateVocabularyPreviewItems(batchId, updates);
        onBatchUpdated(updated, true);
        setBatchSuggestionNotice(
          `Đã tự điền ${updates.length}/${allCandidates.length} mục và kiểm tra lại toàn bộ lô: ${updated.batch.validCount} hợp lệ, ${updated.batch.invalidCount} còn lỗi. Dòng được tự điền có nhãn “Auto điền · hợp lệ” hoặc “Auto điền · còn lỗi”. ${errors.length} mục không tra được; chưa có mục nào được publish.`,
        );
      }
      setBatchSuggestions({});
    } catch (requestError) {
      setEditError(requestError instanceof Error
        ? requestError.message
        : 'Không thể lưu các gợi ý hàng loạt vào preview.');
    } finally {
      setBatchSuggestionProgress(null);
      setApplyingBatchSuggestions(false);
    }
  }

  async function saveItem(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!editingItemId) return;
    setSaving(true);
    setEditError('');
    const payload: Record<string, unknown> = {
      word: form.word,
      meaning: form.meaning,
      ipa: form.ipa,
      partOfSpeech: form.partOfSpeech,
      level: form.level,
      exampleEn: form.exampleEn,
      exampleVi: form.exampleVi,
      topic: form.topic,
      subCategory: form.subCategory,
      wordFamily: form.wordFamily,
      audioUrl: form.audioUrl,
      synonyms: form.synonyms.split(/[,|]/).map((value) => value.trim()).filter(Boolean),
      antonyms: form.antonyms.split(/[,|]/).map((value) => value.trim()).filter(Boolean),
    };
    if (form.recognitionSourceText.trim()) {
      payload.recognitionSourceText = form.recognitionSourceText;
    }
    if (editingSenses.length > 0) {
      payload.senses = editingSenses.map((sense, index) => index === 0
        ? {
            ...sense,
            partOfSpeech: form.partOfSpeech,
            subCategory: form.subCategory,
            meaning: form.meaning,
            example: form.exampleEn,
          }
        : sense);
    }
    if (editingItemId === 'new') {
      const inheritedTarget = items
        .map((item) => item.normalizedData ?? item.rawData ?? {})
        .find((data) => ['setId', 'set_id', 'topic', 'category', 'setName'].some((field) => {
          const value = data[field];
          return typeof value === 'string' && value.trim().length > 0;
        }));
      if (inheritedTarget) {
        if (inheritedTarget.setId) payload.setId = inheritedTarget.setId;
        if (inheritedTarget.set_id) payload.setId = inheritedTarget.set_id;
        if (inheritedTarget.setName) payload.setName = inheritedTarget.setName;
        if (!payload.topic && inheritedTarget.topic) payload.topic = inheritedTarget.topic;
        if (!payload.topic && inheritedTarget.category) payload.topic = inheritedTarget.category;
      }
    }
    try {
      const updated = editingItemId === 'new'
        ? await addVocabularyPreviewItem(batchId, payload)
        : await updateVocabularyPreviewItem(batchId, editingItemId, payload);
      onBatchUpdated(updated);
      setEditingItemId(null);
    } catch (requestError) {
      setEditError(requestError instanceof Error ? requestError.message : 'Không thể lưu dòng từ vựng.');
    } finally {
      setSaving(false);
    }
  }

  async function removeItem(itemId: string) {
    setSaving(true);
    setEditError('');
    try {
      const updated = await deleteVocabularyPreviewItem(batchId, itemId);
      onBatchUpdated(updated);
      setPendingDelete(null);
      if (editingItemId === itemId) setEditingItemId(null);
    } catch (requestError) {
      setEditError(requestError instanceof Error ? requestError.message : 'Không thể xóa dòng.');
    } finally {
      setSaving(false);
    }
  }

  async function resolveDuplicate(itemId: string, resolution: 'ADD_MEANING' | 'CREATE_NEW') {
    setSaving(true);
    setEditError('');
    try {
      const updated = await resolveVocabularyPreviewDuplicate(batchId, itemId, resolution);
      onBatchUpdated(updated);
      setPendingDuplicate(null);
    } catch (requestError) {
      setEditError(requestError instanceof Error ? requestError.message : 'Không thể cập nhật xử lý trùng.');
    } finally {
      setSaving(false);
    }
  }

  async function approveInvalidItem(item: ImportBatchDetails['items'][number]) {
    const word = firstText(item.normalizedData?.word, item.rawData?.word) || `dòng #${item.rowNumber}`;
    if (!window.confirm(
      `Duyệt "${word}" thành hợp lệ để có thể publish?\n\nThao tác này sẽ xóa các lỗi validation hiện tại. Chỉ duyệt nếu bạn đã rà soát và chấp nhận dữ liệu.`,
    )) return;
    setApprovingItemId(item.id);
    setEditError('');
    try {
      const updated = await approveVocabularyPreviewItem(batchId, item.id);
      onBatchUpdated(updated);
      setBatchSuggestionNotice(`Đã duyệt thủ công ${word} và xóa các lỗi validation hiện tại.`);
    } catch (requestError) {
      setEditError(requestError instanceof Error ? requestError.message : 'Không thể duyệt dòng từ vựng.');
    } finally {
      setApprovingItemId(null);
    }
  }

  async function approveAllAutoFilledInvalid() {
    if (!window.confirm(
      `Duyệt tất cả ${filterCounts.autoFilledInvalid.toLocaleString('vi-VN')} mục auto điền đang lỗi thành hợp lệ để có thể publish?\n\nThao tác này sẽ xóa các lỗi validation hiện tại của những mục này. Chỉ tiếp tục nếu bạn đã rà soát toàn bộ.`,
    )) return;
    setApprovingAllAutoFilled(true);
    setEditError('');
    try {
      const updated = await approveAutoFilledVocabularyPreviewItems(batchId);
      onBatchUpdated(updated);
      setBatchSuggestionNotice(
        `Đã duyệt thủ công ${filterCounts.autoFilledInvalid.toLocaleString('vi-VN')} mục auto điền và xóa các lỗi validation hiện tại.`,
      );
    } catch (requestError) {
      setEditError(requestError instanceof Error
        ? requestError.message
        : 'Không thể duyệt các mục auto điền đang lỗi.');
    } finally {
      setApprovingAllAutoFilled(false);
    }
  }

  async function approveAllUncertain() {
    if (!window.confirm(
      `Duyệt tất cả ${filterCounts.uncertain.toLocaleString('vi-VN')} mục không chắc chắn / cần rà soát thành hợp lệ?\n\nThao tác này sẽ xóa lỗi validation hiện tại của các mục này. Các mục còn thiếu trường bắt buộc sẽ không bị duyệt. Chỉ tiếp tục nếu bạn đã rà soát toàn bộ.`,
    )) return;
    setApprovingAllUncertain(true);
    setEditError('');
    try {
      const updated = await approveUncertainVocabularyPreviewItems(batchId);
      onBatchUpdated(updated);
      setBatchSuggestionNotice(
        `Đã duyệt thủ công ${filterCounts.uncertain.toLocaleString('vi-VN')} mục không chắc chắn và xóa lỗi validation hiện tại.`,
      );
    } catch (requestError) {
      setEditError(requestError instanceof Error
        ? requestError.message
        : 'Không thể duyệt các mục không chắc chắn.');
    } finally {
      setApprovingAllUncertain(false);
    }
  }

  async function handleAudioUpload(file: File) {
    setUploadingAudio(true);
    setEditError('');
    try {
      const uploaded = await uploadContentImportAsset('VOCABULARY', file);
      setForm((current) => ({ ...current, audioUrl: uploaded.url }));
    } catch (requestError) {
      setEditError(requestError instanceof Error ? requestError.message : 'Không thể tải audio lên S3.');
    } finally {
      setUploadingAudio(false);
    }
  }

  const isDialogOpen = editingItemId !== null;
  const isAddingNew = editingItemId === 'new';
  const dictionaryCandidates = getDictionaryCandidates();
  const progressPercent = batchSuggestionProgress?.phase === 'saving'
    ? null
    : batchSuggestionProgress && batchSuggestionProgress.total > 0
      ? Math.round((batchSuggestionProgress.completed / batchSuggestionProgress.total) * 100)
      : 0;
  const previewFilterCounts: Record<'ALL' | ImportReviewCategory, number> = {
    ALL: filterCounts.all,
    MISSING_FIELDS: filterCounts.missingFields,
    UNCERTAIN: filterCounts.uncertain,
    AUTO_FILLED_VALID: filterCounts.autoFilledValid,
    AUTO_FILLED_INVALID: filterCounts.autoFilledInvalid,
  };

  return (
    <div className="space-y-4 p-4 sm:p-5">
      <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-100 pb-4">
        <div>
          <h3 className="text-base font-bold text-slate-900">Chi tiết từ vựng · {fileName}</h3>
          <p className="mt-0.5 text-xs text-slate-500">
            Hiển thị {items.length} / {totalRecords} từ. Bạn có thể sửa trực tiếp hoặc bổ sung từ thiếu.
          </p>
        </div>
        {editable ? (
          <div className="flex flex-wrap gap-2">
            <button
              type="button"
              onClick={() => void lookupBatchSuggestions(false)}
              disabled={Boolean(batchSuggestionProgress) || dictionaryCandidates.length === 0}
              title="Tra gợi ý cho các dòng lỗi trong trang hiện tại"
              className="inline-flex h-9 items-center gap-1.5 rounded-lg border border-blue-200 bg-blue-50 px-3 text-xs font-semibold text-blue-700 hover:bg-blue-100 disabled:opacity-50"
            >
              {batchSuggestionProgress && !applyingBatchSuggestions ? (
                <LoaderCircle size={14} className="animate-spin" aria-hidden="true" />
              ) : (
                <Search size={14} aria-hidden="true" />
              )}
              Tra gợi ý trong trang này ({dictionaryCandidates.length})
            </button>
            <button
              type="button"
              onClick={() => void lookupBatchSuggestions(true)}
              disabled={Boolean(batchSuggestionProgress)}
              title="Tra và tự điền các trường trống trong toàn bộ lượt nhập, sau đó kiểm tra lại tất cả các dòng. Không publish."
              className="inline-flex h-9 items-center gap-1.5 rounded-lg bg-violet-600 px-3 text-xs font-semibold text-white hover:bg-violet-700 disabled:opacity-50"
            >
              {batchSuggestionProgress && applyingBatchSuggestions ? (
                <LoaderCircle size={14} className="animate-spin" aria-hidden="true" />
              ) : (
                <CheckCircle2 size={14} aria-hidden="true" />
              )}
              Tự điền toàn bộ mục lỗi
            </button>
            <button
              type="button"
              onClick={startAdding}
              className="inline-flex h-9 items-center gap-1.5 rounded-lg bg-blue-600 px-3 text-xs font-semibold text-white shadow-xs hover:bg-blue-700"
            >
              <Plus size={14} aria-hidden="true" />
              Thêm từ mới
            </button>
          </div>
        ) : null}
      </div>

      {batchSuggestionProgress ? (
        <div role="status" aria-live="polite" className="space-y-2 rounded-lg bg-blue-50 px-3 py-2 text-xs text-blue-800">
          <div className="flex items-center gap-2">
            <LoaderCircle size={14} className="animate-spin" aria-hidden="true" />
            <span>
              {batchSuggestionProgress.phase === 'loading'
                ? 'Đang tải toàn bộ dòng lỗi'
                : batchSuggestionProgress.phase === 'lookup'
                  ? applyingBatchSuggestions
                    ? 'Đang tra từ điển cho toàn bộ lượt nhập'
                    : 'Đang tra từ điển trong trang hiện tại'
                  : 'Đang lưu và kiểm tra lại toàn bộ lượt nhập'}
              {batchSuggestionProgress.phase !== 'saving'
                ? `: ${batchSuggestionProgress.completed.toLocaleString('vi-VN')}/${batchSuggestionProgress.total.toLocaleString('vi-VN')}`
                : '…'}
            </span>
          </div>
          <div
            className="h-2 overflow-hidden rounded-full bg-blue-100"
            role="progressbar"
            aria-label="Tiến độ xử lý từ điển"
            aria-valuemin={0}
            aria-valuemax={100}
            aria-valuenow={progressPercent ?? undefined}
          >
            <div
              className={`h-full rounded-full bg-blue-600 transition-all duration-200 ${
                progressPercent === null ? 'w-full animate-pulse' : ''
              }`}
              style={progressPercent === null ? undefined : { width: `${progressPercent}%` }}
            />
          </div>
        </div>
      ) : null}
      {batchSuggestionNotice ? (
        <p role="status" className="rounded-lg bg-emerald-50 px-3 py-2 text-xs text-emerald-800">
          {batchSuggestionNotice}
        </p>
      ) : null}
      {batchSuggestionErrors.length ? (
        <div role="status" className="rounded-lg border border-amber-200 bg-amber-50 px-3 py-2 text-xs text-amber-900">
          <p className="font-semibold">{batchSuggestionErrors.length} mục không tra được gợi ý:</p>
          <ul className="mt-1 list-inside list-disc space-y-0.5">
            {batchSuggestionErrors.slice(0, 5).map((error, index) => (
              <li key={`${error.word}-${index}`}>{error.word}: {error.message}</li>
            ))}
          </ul>
        </div>
      ) : null}
      {editable && activeFilter === 'AUTO_FILLED_INVALID' && filterCounts.autoFilledInvalid > 0 ? (
        <div className="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-amber-200 bg-amber-50 px-3 py-2">
          <p className="text-xs text-amber-900">
            Duyệt sẽ xóa lỗi validation và cho phép publish. Chỉ duyệt sau khi đã rà soát dữ liệu.
          </p>
          <button
            type="button"
            disabled={approvingAllAutoFilled || approvingAllUncertain || Boolean(approvingItemId)}
            onClick={() => void approveAllAutoFilledInvalid()}
            className="inline-flex h-9 items-center gap-1.5 rounded-lg bg-amber-700 px-3 text-xs font-semibold text-white hover:bg-amber-800 disabled:opacity-50"
          >
            {approvingAllAutoFilled ? (
              <LoaderCircle size={14} className="animate-spin" aria-hidden="true" />
            ) : (
              <CheckCheck size={14} aria-hidden="true" />
            )}
            Duyệt tất cả {filterCounts.autoFilledInvalid.toLocaleString('vi-VN')} mục auto điền còn lỗi
          </button>
        </div>
      ) : null}
      {editable && activeFilter === 'UNCERTAIN' && filterCounts.uncertain > 0 ? (
        <div className="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-amber-200 bg-amber-50 px-3 py-2">
          <p className="text-xs text-amber-900">
            Duyệt sẽ xóa lỗi validation và cho phép publish. Các mục thiếu trường bắt buộc không nằm trong nhóm này.
            Chỉ duyệt sau khi đã rà soát dữ liệu.
          </p>
          <button
            type="button"
            disabled={approvingAllUncertain || approvingAllAutoFilled || Boolean(approvingItemId)}
            onClick={() => void approveAllUncertain()}
            className="inline-flex h-9 items-center gap-1.5 rounded-lg bg-amber-700 px-3 text-xs font-semibold text-white hover:bg-amber-800 disabled:opacity-50"
          >
            {approvingAllUncertain ? (
              <LoaderCircle size={14} className="animate-spin" aria-hidden="true" />
            ) : (
              <CheckCheck size={14} aria-hidden="true" />
            )}
            Duyệt tất cả {filterCounts.uncertain.toLocaleString('vi-VN')} mục cần rà soát
          </button>
        </div>
      ) : null}
      {editError && !isDialogOpen ? (
        <div role="alert" className="flex items-start gap-2 rounded-xl border border-red-200 bg-red-50 p-3 text-xs text-red-800">
          <AlertCircle size={15} className="mt-0.5 shrink-0" aria-hidden="true" />
          <p>{editError}</p>
        </div>
      ) : null}

      <div className="flex flex-wrap gap-2" aria-label="Phân loại kết quả từ vựng">
        {([
          ['ALL', 'Tất cả'],
          ['MISSING_FIELDS', 'Thiếu trường'],
          ['UNCERTAIN', 'Không chắc chắn / cần rà soát'],
          ['AUTO_FILLED_VALID', 'Auto điền · hợp lệ'],
          ['AUTO_FILLED_INVALID', 'Auto điền · còn lỗi'],
        ] as const).map(([filter, label]) => (
          <button
            key={filter}
            type="button"
            onClick={() => onFilterChange(filter === 'ALL' ? null : filter)}
            className={`rounded-full border px-3 py-1.5 text-xs font-semibold transition ${
              (activeFilter ?? 'ALL') === filter
                ? 'border-blue-600 bg-blue-600 text-white'
                : 'border-slate-200 bg-white text-slate-600 hover:bg-slate-50'
            }`}
          >
            {label} ({previewFilterCounts[filter]})
          </button>
        ))}
        <span className="self-center text-[11px] text-slate-400">
          Số lượng khớp bộ lọc hiện tại; danh sách vẫn phân trang
        </span>
      </div>

      <div className="space-y-3">
        {items.length === 0 ? (
          <p className="rounded-xl border border-dashed border-slate-200 p-6 text-center text-sm text-slate-500">
            Không có dòng nào trong nhóm này ở các mục đang tải.
          </p>
        ) : null}
        {items.map((item) => {
          if (item.status === 'DELETED') {
            return (
              <div key={item.id} className="rounded-xl border border-slate-200 bg-slate-50 p-4 text-sm text-slate-600">
                <span className="mr-2 text-xs font-semibold text-slate-400">#{item.rowNumber}</span>
                Dữ liệu từ vựng đã được xóa vĩnh viễn; lịch sử chỉ giữ tên file import và trạng thái.
              </div>
            );
          }

          const data = item.normalizedData ?? item.rawData ?? {};
          const senses = Array.isArray(data.senses)
            ? data.senses.filter((sense): sense is Record<string, unknown> => Boolean(sense) && typeof sense === 'object')
            : [];
          const isDuplicate = item.status === 'DUPLICATE';
          const isResolvedDuplicate = item.duplicateResolution === 'ADD_MEANING';
          const isValid = item.status === 'VALID';
          const isPublished = item.status === 'PUBLISHED';
          const wasDictionaryAutoFilled = item.rawData?.[DICTIONARY_AUTO_FILLED_FIELD] === true;
          const wasManuallyApproved = item.rawData?._manualApproved === true;
          const missingFieldError = item.errors.some(isMissingFieldError);
          const uncertainError = item.errors.some((error) => !isMissingFieldError(error));
          const duplicateData = item.duplicateOfData ?? {};
          const duplicateSenses = Array.isArray(duplicateData.senses)
            ? duplicateData.senses.filter(
                (sense): sense is Record<string, unknown> => Boolean(sense) && typeof sense === 'object',
              )
            : [];
          const duplicateMeaning = firstText(
            duplicateData.meaning,
            duplicateData.meaningVi,
            duplicateSenses[0]?.meaning,
            duplicateSenses[0]?.meaningVi,
          );

          return (
            <div
              key={item.id}
              className={`rounded-xl border p-4 transition ${
                isPublished
                  ? 'border-blue-200 bg-blue-50/20'
                  : isValid
                    ? 'border-emerald-200 bg-emerald-50/20'
                    : isDuplicate
                      ? 'border-amber-200 bg-amber-50/30'
                      : 'border-red-200 bg-red-50/30'
              }`}
            >
              <div className="flex flex-wrap items-start justify-between gap-3">
                <div className="space-y-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="text-xs font-semibold text-slate-400">#{item.rowNumber}</span>
                    <span className="text-base font-bold text-slate-900">{firstText(data.word) || 'Chưa có từ'}</span>
                    {senses.length > 1 ? (
                      <span className="rounded-md bg-slate-100 px-2 py-0.5 text-[11px] font-semibold text-slate-600">
                        {senses.length} từ loại/nghĩa
                      </span>
                    ) : (
                      <span className="rounded-md bg-slate-100 px-2 py-0.5 text-[11px] font-semibold text-slate-600">
                        {partOfSpeechLabel(firstText(data.pos, data.partOfSpeech))}
                      </span>
                    )}
                    {firstText(data.ipa) ? (
                      <span className="font-mono text-xs text-slate-500">[{firstText(data.ipa)}]</span>
                    ) : null}
                    <span
                      className={`rounded-full border px-2 py-0.5 text-[10px] font-semibold ${
                        isPublished
                          ? 'border-blue-200 bg-blue-50 text-blue-700'
                          : isValid
                            ? 'border-emerald-200 bg-emerald-50 text-emerald-700'
                            : isDuplicate
                              ? 'border-amber-200 bg-amber-50 text-amber-700'
                              : 'border-red-200 bg-red-50 text-red-700'
                      }`}
                    >
                      {isPublished ? 'Đã publish' : isValid ? 'Hợp lệ' : isDuplicate ? 'Trùng lặp' : 'Lỗi'}
                    </span>
                    {item.status === 'INVALID' && missingFieldError ? (
                      <span className="rounded-full border border-orange-200 bg-orange-50 px-2 py-0.5 text-[10px] font-semibold text-orange-700">
                        Thiếu trường
                      </span>
                    ) : null}
                    {item.status === 'INVALID' && uncertainError && !missingFieldError ? (
                      <span className="rounded-full border border-amber-200 bg-amber-50 px-2 py-0.5 text-[10px] font-semibold text-amber-700">
                        Không chắc chắn / cần rà soát
                      </span>
                    ) : null}
                    {wasDictionaryAutoFilled ? (
                      <span className={`rounded-full border px-2 py-0.5 text-[10px] font-semibold ${
                        isValid
                          ? 'border-violet-200 bg-violet-50 text-violet-700'
                          : 'border-red-200 bg-red-50 text-red-700'
                      }`}>
                        {isValid ? 'Auto điền · hợp lệ' : 'Auto điền · còn lỗi'}
                      </span>
                    ) : null}
                    {wasManuallyApproved ? (
                      <span className="rounded-full border border-amber-300 bg-amber-100 px-2 py-0.5 text-[10px] font-semibold text-amber-900">
                        Đã duyệt thủ công · đã xóa lỗi
                      </span>
                    ) : null}
                  </div>

                  {senses.length ? (
                    <div className="space-y-1.5">
                      {senses.map((sense, index) => (
                        <div key={`${firstText(sense.partOfSpeech, sense.part_of_speech)}-${index}`} className="text-sm">
                          <span className="mr-1.5 rounded bg-blue-50 px-1.5 py-0.5 text-[10px] font-semibold text-blue-700">
                            {partOfSpeechLabel(firstText(sense.partOfSpeech, sense.part_of_speech, sense.pos))}
                          </span>
                          <span className="font-medium text-slate-800">
                            {firstText(sense.meaning, sense.meaningVi, sense.meaning_vi) || 'Chưa có nghĩa'}
                          </span>
                          {firstText(sense.subCategory, sense.sub_category) ? (
                            <span className="ml-1 text-xs text-slate-500">
                              ({firstText(sense.subCategory, sense.sub_category)})
                            </span>
                          ) : null}
                        </div>
                      ))}
                    </div>
                  ) : (
                    <p className="text-sm font-medium text-slate-800">{firstText(data.meaning) || 'Chưa có nghĩa'}</p>
                  )}

                  {firstText(data.exampleEn) ? (
                    <div className="mt-1 text-xs text-slate-600">
                      <p className="italic">&quot;{firstText(data.exampleEn)}&quot;</p>
                      {firstText(data.exampleVi) ? <p className="text-slate-500">{firstText(data.exampleVi)}</p> : null}
                    </div>
                  ) : null}

                  {isDuplicate || isResolvedDuplicate ? (
                    <div className={`mt-3 rounded-lg border p-3 text-xs ${
                      isResolvedDuplicate
                        ? 'border-emerald-200 bg-emerald-50 text-emerald-950'
                        : 'border-amber-200 bg-amber-50 text-amber-950'
                    }`}>
                      <p className="font-semibold">
                        {isResolvedDuplicate
                          ? 'Đã xử lý: nghĩa được bổ sung vào từ hiện có khi publish'
                          : item.duplicateSource === 'BATCH' && item.duplicateOfRowNumber
                            ? `Trùng với dòng #${item.duplicateOfRowNumber} trong file`
                            : 'Từ này đã có trong ngân hàng từ vựng'}
                      </p>
                      <p className="mt-1">
                        Trùng theo từ tiếng Anh (không phân biệt chữ hoa/thường):{' '}
                        <span className="font-bold">{item.duplicateOfTitle || firstText(data.word) || 'Không rõ'}</span>
                      </p>
                      {duplicateMeaning ? (
                        <p className="mt-1">
                          Nghĩa hiện có: <span className="font-medium">{duplicateMeaning}</span>
                        </p>
                      ) : null}
                      {firstText(duplicateData.topic, duplicateData.category, duplicateData.setName) ? (
                        <p className="mt-1">
                          Chủ đề/bộ: {firstText(duplicateData.topic, duplicateData.category, duplicateData.setName)}
                        </p>
                      ) : null}
                    </div>
                  ) : null}

                  {item.errors.length ? (
                    <ul className="mt-2 space-y-0.5 text-xs text-red-600">
                      {item.errors.map((error, idx) => (
                        <li key={idx}>• {error}</li>
                      ))}
                    </ul>
                  ) : null}
                  {batchSuggestions[item.id] ? (
                    <div className="mt-3 space-y-2 rounded-lg border border-blue-200 bg-blue-50 p-3">
                      <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
                        <p className="font-semibold text-blue-900">
                          Gợi ý cho {batchSuggestions[item.id].word}
                          {batchSuggestions[item.id].phonetic
                            ? ` · ${batchSuggestions[item.id].phonetic}`
                            : ''}
                        </p>
                        {batchSuggestions[item.id].sourceUrl ? (
                          <a
                            href={batchSuggestions[item.id].sourceUrl}
                            target="_blank"
                            rel="noreferrer"
                            className="inline-flex items-center gap-1 text-blue-700 underline"
                          >
                            Nguồn <ExternalLink size={11} aria-hidden="true" />
                          </a>
                        ) : null}
                      </div>
                      {batchSuggestions[item.id].meanings.slice(0, 5).map((meaning) => (
                        <div key={meaning.id} className="flex flex-wrap items-center justify-between gap-2 rounded-md bg-white p-2 text-xs">
                          <span className="min-w-0 flex-1 text-slate-800">
                            {meaning.meaningVi || meaning.definition}
                            {!meaning.meaningVi ? ' (định nghĩa tiếng Anh)' : ''}
                            {meaning.partOfSpeech ? ` · ${meaning.partOfSpeech}` : ''}
                          </span>
                          <button
                            type="button"
                            onClick={() => startEditing(item, batchSuggestions[item.id], meaning)}
                            className="shrink-0 rounded-md border border-blue-200 px-2 py-1 font-semibold text-blue-700 hover:bg-blue-50"
                          >
                            Chọn và chỉnh sửa
                          </button>
                        </div>
                      ))}
                    </div>
                  ) : null}
                </div>

                {editable ? (
                  <div className="flex items-center gap-1.5">
                    {item.status === 'INVALID' ? (
                      <button
                        type="button"
                        disabled={approvingAllAutoFilled || approvingAllUncertain || approvingItemId === item.id}
                        onClick={() => void approveInvalidItem(item)}
                        className="inline-flex items-center gap-1 rounded-lg border border-amber-300 bg-amber-50 px-2.5 py-1 text-xs font-semibold text-amber-800 hover:bg-amber-100 disabled:opacity-50"
                        title="Duyệt thủ công, xóa lỗi validation và cho phép publish"
                      >
                        {approvingItemId === item.id ? (
                          <LoaderCircle size={13} className="animate-spin" aria-hidden="true" />
                        ) : (
                          <CheckCircle2 size={13} aria-hidden="true" />
                        )}
                        Duyệt
                      </button>
                    ) : null}
                    {isDuplicate ? (
                      <button
                        type="button"
                        onClick={() => setPendingDuplicate(item)}
                        className="rounded-lg border border-amber-300 bg-white px-2.5 py-1 text-xs font-semibold text-amber-800 hover:bg-amber-50"
                      >
                        Xử lý trùng
                      </button>
                    ) : null}
                    <button
                      type="button"
                      onClick={() => startEditing(item)}
                      className="rounded-lg p-1.5 text-slate-500 hover:bg-white hover:text-slate-800"
                      title="Chỉnh sửa"
                    >
                      <Pencil size={15} />
                    </button>
                    <button
                      type="button"
                      onClick={() => setPendingDelete(item)}
                      className="rounded-lg p-1.5 text-slate-400 hover:bg-red-50 hover:text-red-600"
                      title="Xóa dòng"
                    >
                      <Trash2 size={15} />
                    </button>
                  </div>
                ) : null}
              </div>
            </div>
          );
        })}
      </div>

      {/* ── Dialog: Thêm / Sửa từ vựng ── */}
      {isDialogOpen ? (
        <div className="fixed inset-0 z-[90] flex items-center justify-center bg-slate-950/40 p-4">
          <div className="w-full max-w-2xl rounded-2xl bg-white shadow-2xl flex flex-col max-h-[90vh]">
            {/* Header */}
            <div className="flex items-center justify-between border-b border-slate-100 px-5 py-4">
              <h4 className="text-base font-bold text-slate-900">
                {isAddingNew ? 'Thêm từ vựng mới' : 'Chỉnh sửa từ vựng'}
              </h4>
              <button
                type="button"
                onClick={() => setEditingItemId(null)}
                className="rounded-lg p-1.5 text-slate-400 hover:bg-slate-100 hover:text-slate-700"
                aria-label="Đóng"
              >
                <X size={18} />
              </button>
            </div>

            {/* Body – scrollable */}
            <form onSubmit={saveItem} className="flex flex-col overflow-hidden">
              <div className="overflow-y-auto px-5 py-4 space-y-4">

                {editError ? (
                  <div role="alert" className="flex items-start gap-2 rounded-xl border border-red-200 bg-red-50 p-3 text-xs text-red-800">
                    <AlertCircle size={15} className="mt-0.5 shrink-0" aria-hidden="true" />
                    <p>{editError}</p>
                  </div>
                ) : null}

                {form.recognitionSourceText ? (
                  <label className="block text-xs font-semibold text-amber-900">
                    Nội dung nguồn chưa nhận dạng chắc chắn
                    <p className="mt-1 mb-2 font-normal text-amber-800">
                      Kiểm tra nội dung OCR này, sau đó sửa từ, nghĩa, từ loại và các nghĩa phụ ở bên dưới.
                      Dòng chỉ được nhập khi dữ liệu đã hợp lệ.
                    </p>
                    <textarea
                      rows={5}
                      value={form.recognitionSourceText}
                      onChange={(e) => setForm({ ...form, recognitionSourceText: e.target.value })}
                      className="w-full rounded-lg border border-amber-300 bg-amber-50 px-3 py-2 font-mono text-xs font-normal outline-none focus:border-amber-500"
                    />
                  </label>
                ) : null}

                {dictionaryLoadingWord
                  && dictionaryLoadingWord.toLowerCase() === form.word.trim().toLowerCase() ? (
                  <p role="status" className="flex items-center gap-1.5 text-xs text-slate-500">
                    <LoaderCircle size={13} className="animate-spin" aria-hidden="true" />
                    Đang tra từ điển cho &quot;{dictionaryLoadingWord}&quot;…
                  </p>
                ) : null}
                {dictionarySuggestion
                  && dictionarySuggestion.word.toLowerCase() === form.word.trim().toLowerCase() ? (
                  <div className="space-y-2 rounded-xl border border-blue-200 bg-blue-50 p-3 text-xs text-blue-900">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <p className="font-semibold">Gợi ý từ điển cho &quot;{dictionarySuggestion.word}&quot;</p>
                      {dictionarySuggestion.sourceUrl ? (
                        <a
                          href={dictionarySuggestion.sourceUrl}
                          target="_blank"
                          rel="noreferrer"
                          className="inline-flex items-center gap-1 font-medium underline"
                        >
                          Nguồn từ điển <ExternalLink size={12} aria-hidden="true" />
                        </a>
                      ) : null}
                    </div>
                    {dictionarySuggestion.phonetic ? (
                      <p>Phiên âm: <span className="font-mono">{dictionarySuggestion.phonetic}</span></p>
                    ) : null}
                    <div className="space-y-2">
                      {dictionarySuggestion.meanings.map((meaning) => (
                        <div key={meaning.id} className="rounded-lg border border-blue-100 bg-white p-2.5">
                          <p className="font-semibold">
                            {meaning.meaningVi || meaning.definition}
                            {!meaning.meaningVi ? (
                              <span className="ml-1 font-normal text-slate-500">(định nghĩa tiếng Anh)</span>
                            ) : null}
                          </p>
                          {meaning.meaningVi && meaning.definition ? (
                            <p className="mt-0.5 text-slate-600">{meaning.definition}</p>
                          ) : null}
                          <div className="mt-1 flex flex-wrap gap-x-3 gap-y-1 text-slate-600">
                            {meaning.partOfSpeech ? <span>Từ loại: {meaning.partOfSpeech}</span> : null}
                            {meaning.example ? <span>Ví dụ: {meaning.example}</span> : null}
                          </div>
                          <button
                            type="button"
                            onClick={() => applyDictionarySuggestion(dictionarySuggestion, meaning)}
                            className="mt-2 rounded-md bg-blue-700 px-2.5 py-1.5 font-semibold text-white hover:bg-blue-800"
                          >
                            Điền gợi ý này
                          </button>
                        </div>
                      ))}
                    </div>
                    <p className="text-[11px] text-blue-800">
                      Gợi ý sẽ bổ sung nghĩa tiếng Việt nếu có, từ loại, IPA, ví dụ tiếng Anh và audio. Hãy kiểm tra lại trước khi lưu.
                    </p>
                  </div>
                ) : null}
                {dictionaryError
                  && dictionaryError.word.toLowerCase() === form.word.trim().toLowerCase() ? (
                  <p className="text-xs text-amber-700">⚠ {dictionaryError.message}</p>
                ) : null}

                {/* Row 1: word, meaning, partOfSpeech */}
                <div className="grid gap-3 sm:grid-cols-3">
                  <label className="block text-xs font-semibold text-slate-700">
                    Từ tiếng Anh *
                    <input
                      required
                      value={form.word}
                      onChange={(e) => handleWordChange(e.target.value)}
                      className="mt-1 h-9 w-full rounded-lg border border-slate-200 px-2.5 text-xs outline-none focus:border-blue-500"
                    />
                  </label>
                  <label className="block text-xs font-semibold text-slate-700">
                    Nghĩa tiếng Việt *
                    <input
                      required
                      value={form.meaning}
                      onChange={(e) => setForm({ ...form, meaning: e.target.value })}
                      className="mt-1 h-9 w-full rounded-lg border border-slate-200 px-2.5 text-xs outline-none focus:border-blue-500"
                    />
                  </label>
                  <label className="block text-xs font-semibold text-slate-700">
                    Từ loại
                    <select
                      value={form.partOfSpeech}
                      onChange={(e) => setForm({ ...form, partOfSpeech: e.target.value })}
                      className="mt-1 h-9 w-full rounded-lg border border-slate-200 px-2 text-xs outline-none focus:border-blue-500"
                    >
                      <option value="Noun">Danh từ</option>
                      <option value="Verb">Động từ</option>
                      <option value="Adjective">Tính từ</option>
                      <option value="Adverb">Trạng từ</option>
                      <option value="Pronoun">Đại từ</option>
                      <option value="Preposition">Giới từ</option>
                      <option value="Conjunction">Liên từ</option>
                      <option value="Interjection">Thán từ</option>
                      <option value="Determiner">Từ hạn định</option>
                    </select>
                  </label>
                </div>

                {/* Row 2: ipa, level, topic */}
                <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
                  <label className="block text-xs font-semibold text-slate-700">
                    Phiên âm IPA
                    <input
                      value={form.ipa}
                      onChange={(e) => setForm({ ...form, ipa: e.target.value })}
                      className="mt-1 h-9 w-full rounded-lg border border-slate-200 px-2.5 text-xs outline-none focus:border-blue-500"
                    />
                  </label>
                  <label className="block text-xs font-semibold text-slate-700">
                    Cấp độ
                    <select
                      value={form.level}
                      onChange={(e) => setForm({ ...form, level: e.target.value })}
                      className="mt-1 h-9 w-full rounded-lg border border-slate-200 px-2 text-xs outline-none focus:border-blue-500"
                    >
                      {['A1', 'A2', 'B1', 'B2', 'C1', 'C2'].map((lv) => (
                        <option key={lv} value={lv}>{lv}</option>
                      ))}
                    </select>
                  </label>
                  <label className="block text-xs font-semibold text-slate-700">
                    Chủ đề / Topic
                    <input
                      value={form.topic}
                      onChange={(e) => setForm({ ...form, topic: e.target.value })}
                      className="mt-1 h-9 w-full rounded-lg border border-slate-200 px-2.5 text-xs outline-none focus:border-blue-500"
                    />
                  </label>
                  <label className="block text-xs font-semibold text-slate-700">
                    Họ từ
                    <input
                      value={form.wordFamily}
                      onChange={(e) => setForm({ ...form, wordFamily: e.target.value })}
                      className="mt-1 h-9 w-full rounded-lg border border-slate-200 px-2.5 text-xs outline-none focus:border-blue-500"
                    />
                  </label>
                  <label className="block text-xs font-semibold text-slate-700">
                    Nhóm từ loại
                    <input
                      value={form.subCategory}
                      onChange={(e) => setForm({ ...form, subCategory: e.target.value })}
                      className="mt-1 h-9 w-full rounded-lg border border-slate-200 px-2.5 text-xs outline-none focus:border-blue-500"
                    />
                  </label>
                </div>

                {/* Row 3: exampleEn, exampleVi */}
                <div className="grid gap-3 sm:grid-cols-2">
                  <label className="block text-xs font-semibold text-slate-700">
                    Ví dụ tiếng Anh
                    <input
                      value={form.exampleEn}
                      onChange={(e) => setForm({ ...form, exampleEn: e.target.value })}
                      className="mt-1 h-9 w-full rounded-lg border border-slate-200 px-2.5 text-xs outline-none focus:border-blue-500"
                    />
                  </label>
                  <label className="block text-xs font-semibold text-slate-700">
                    Ví dụ tiếng Việt
                    <input
                      value={form.exampleVi}
                      onChange={(e) => setForm({ ...form, exampleVi: e.target.value })}
                      className="mt-1 h-9 w-full rounded-lg border border-slate-200 px-2.5 text-xs outline-none focus:border-blue-500"
                    />
                  </label>
                </div>

                {/* Row 4: synonyms, antonyms */}
                <div className="grid gap-3 sm:grid-cols-2">
                  <label className="block text-xs font-semibold text-slate-700">
                    Từ đồng nghĩa (cách nhau bằng dấu phẩy)
                    <input
                      value={form.synonyms}
                      onChange={(e) => setForm({ ...form, synonyms: e.target.value })}
                      className="mt-1 h-9 w-full rounded-lg border border-slate-200 px-2.5 text-xs outline-none focus:border-blue-500"
                    />
                  </label>
                  <label className="block text-xs font-semibold text-slate-700">
                    Từ trái nghĩa (cách nhau bằng dấu phẩy)
                    <input
                      value={form.antonyms}
                      onChange={(e) => setForm({ ...form, antonyms: e.target.value })}
                      className="mt-1 h-9 w-full rounded-lg border border-slate-200 px-2.5 text-xs outline-none focus:border-blue-500"
                    />
                  </label>
                </div>

                {/* Row 5: audioUrl */}
                <div>
                  <label className="block text-xs font-semibold text-slate-700">
                    URL audio
                    <div className="mt-1 flex gap-2">
                      <input
                        value={form.audioUrl}
                        onChange={(e) => setForm({ ...form, audioUrl: e.target.value })}
                        className="h-9 flex-1 rounded-lg border border-slate-200 px-2.5 text-xs outline-none focus:border-blue-500"
                        placeholder="https://..."
                      />
                      <label className="inline-flex h-9 cursor-pointer items-center gap-1.5 rounded-lg border border-slate-200 bg-slate-50 px-3 text-xs font-medium text-slate-600 hover:bg-slate-100">
                        <Upload size={13} aria-hidden="true" />
                        {uploadingAudio ? 'Đang tải…' : 'Tải lên'}
                        <input
                          type="file"
                          accept="audio/*"
                          className="sr-only"
                          disabled={uploadingAudio}
                          onChange={(e) => {
                            const file = e.target.files?.[0];
                            if (file) void handleAudioUpload(file);
                          }}
                        />
                      </label>
                    </div>
                  </label>
                </div>
              </div>

              {/* Footer */}
              <div className="flex justify-end gap-2 border-t border-slate-100 px-5 py-3">
                <button
                  type="button"
                  onClick={() => setEditingItemId(null)}
                  className="rounded-lg px-3 py-1.5 text-xs font-medium text-slate-600 hover:bg-slate-100"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  disabled={saving}
                  className="inline-flex items-center gap-1.5 rounded-lg bg-blue-600 px-3 py-1.5 text-xs font-semibold text-white shadow-xs hover:bg-blue-700 disabled:opacity-50"
                >
                  <Save size={13} />
                  {saving ? 'Đang lưu…' : isAddingNew ? 'Thêm từ' : 'Lưu thay đổi'}
                </button>
              </div>
            </form>
          </div>
        </div>
      ) : null}

      {/* ── Dialog: Xử lý trùng ── */}
      {pendingDuplicate ? (
        <div className="fixed inset-0 z-[90] flex items-center justify-center bg-slate-950/40 p-4">
          <div className="w-full max-w-md rounded-2xl bg-white p-5 shadow-2xl">
            <h4 className="text-base font-bold text-slate-900">Xử lý từ trùng lặp</h4>
            <p className="mt-2 text-xs leading-5 text-slate-600">
              Từ <strong>{firstText(pendingDuplicate.normalizedData?.word, pendingDuplicate.rawData?.word)}</strong> đã
              tồn tại trong bộ hoặc kho nội dung. Chọn phương án xử lý:
            </p>
            <div className="mt-4 flex flex-col gap-2">
              <button
                type="button"
                disabled={saving}
                onClick={() => void resolveDuplicate(pendingDuplicate.id, 'ADD_MEANING')}
                className="rounded-xl border border-blue-200 bg-blue-50 px-4 py-2.5 text-left text-xs font-semibold text-blue-900 hover:bg-blue-100 disabled:opacity-50"
              >
                Gộp thêm nghĩa mới vào từ đã có
              </button>
              <button
                type="button"
                disabled={saving}
                onClick={() => void resolveDuplicate(pendingDuplicate.id, 'CREATE_NEW')}
                className="rounded-xl border border-slate-200 bg-slate-50 px-4 py-2.5 text-left text-xs font-semibold text-slate-800 hover:bg-slate-100 disabled:opacity-50"
              >
                Tạo thành mục từ độc lập mới
              </button>
            </div>
            <div className="mt-4 flex justify-end">
              <button
                type="button"
                onClick={() => setPendingDuplicate(null)}
                className="rounded-lg px-3 py-1.5 text-xs font-semibold text-slate-500 hover:bg-slate-100"
              >
                Đóng
              </button>
            </div>
          </div>
        </div>
      ) : null}

      {/* ── Dialog: Xác nhận xóa ── */}
      {pendingDelete ? (
        <div className="fixed inset-0 z-[90] flex items-center justify-center bg-slate-950/40 p-4">
          <div className="w-full max-w-sm rounded-2xl bg-white p-5 shadow-2xl">
            <h4 className="text-base font-bold text-slate-900">Xác nhận xóa</h4>
            <p className="mt-2 text-xs text-slate-600">
              Bạn có chắc chắn muốn xóa dòng từ vựng này khỏi bản xem trước?
            </p>
            <div className="mt-4 flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setPendingDelete(null)}
                className="rounded-lg px-3 py-1.5 text-xs font-medium text-slate-600 hover:bg-slate-100"
              >
                Hủy
              </button>
              <button
                type="button"
                disabled={saving}
                onClick={() => void removeItem(pendingDelete.id)}
                className="rounded-lg bg-red-600 px-3 py-1.5 text-xs font-semibold text-white hover:bg-red-700 disabled:opacity-50"
              >
                Xóa ngay
              </button>
            </div>
          </div>
        </div>
      ) : null}
    </div>
  );
}

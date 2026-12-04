"use client";

import React, { useCallback, useEffect, useState } from "react";
import {
  AudioLines,
  CheckCircle2,
  Eye,
  FolderPlus,
  RefreshCw,
  Search,
  Trash2,
  Volume2,
  X,
} from "lucide-react";
import {
  addAdminVocabWordsToSet,
  approveAdminVocabWords,
  getAdminVocabWordDetail,
  getAdminVocabWordQuestions,
  listAdminVocabWords,
  listFilteredAdminVocabWordIds,
  normalizeAdminApiError,
  patchAdminVocabWord,
  rejectAdminVocabWords,
  removeAdminVocabWordsFromSet,
  type AdminVocabSetDto,
  type AdminVocabWordDetailDto,
  type AdminVocabWordDto,
  type LinkedQuestionDto,
} from "@/lib/api/vocabulary-admin";
import { fillMissingVocabularyAudio } from "@/lib/api/vocabulary";
import type { BulkActionResultDto } from "@/lib/vocabulary-admin-helpers";
import { getOriginLabel } from "./VocabularyAdminSetsTab";

interface VocabularyAdminWordsTabProps {
  refreshTrigger: number;
  initialSetId?: string;
  availableSets: AdminVocabSetDto[];
  playAudio: (audioUrl: string, word: string) => void;
  onJumpToDuplicates: (focusWordId?: string | null) => void;
  onNotify: (message: string) => void;
  onContentChanged: () => void;
}

export const VocabularyAdminWordsTab: React.FC<VocabularyAdminWordsTabProps> = ({
  refreshTrigger,
  initialSetId = "",
  availableSets,
  playAudio,
  onJumpToDuplicates,
  onNotify,
  onContentChanged,
}) => {
  const [keyword, setKeyword] = useState("");
  const [debouncedKeyword, setDebouncedKeyword] = useState("");
  const [approvalFilter, setApprovalFilter] = useState("ALL");
  const [qualityFilter, setQualityFilter] = useState<"ALL" | "AUDIO" | "IPA" | "EXAMPLE">("ALL");
  const [setIdFilter, setSetIdFilter] = useState(initialSetId);
  const [originFilter, setOriginFilter] = useState("ALL");
  const [duplicatesOnly, setDuplicatesOnly] = useState(false);
  const [unassignedOnly, setUnassignedOnly] = useState(false);
  const [page, setPage] = useState(0);
  const [pageSize] = useState(25);

  const [items, setItems] = useState<AdminVocabWordDto[]>([]);
  const [totalItems, setTotalItems] = useState(0);
  const [totalPages, setTotalPages] = useState(1);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [selectedIds, setSelectedIds] = useState<string[]>([]);
  const [allFilteredWarning, setAllFilteredWarning] = useState<string | null>(null);
  const [bulkBusy, setBulkBusy] = useState(false);
  const [bulkResult, setBulkResult] = useState<BulkActionResultDto | null>(null);
  const [targetAddSetId, setTargetAddSetId] = useState("");
  const [showAddToSetModal, setShowAddToSetModal] = useState(false);
  const [audioSyncing, setAudioSyncing] = useState(false);

  // Sets popover modal
  const [setsModalWord, setSetsModalWord] = useState<AdminVocabWordDto | null>(null);

  // Drawer detail/edit
  const [drawerDetail, setDrawerDetail] = useState<AdminVocabWordDetailDto | null>(null);
  const [drawerQuestions, setDrawerQuestions] = useState<LinkedQuestionDto[]>([]);
  const [drawerQuestionsTotal, setDrawerQuestionsTotal] = useState(0);
  const [drawerLoading, setDrawerLoading] = useState(false);
  const [drawerSaving, setDrawerSaving] = useState(false);
  const [drawerError, setDrawerError] = useState<string | null>(null);
  const [drawerConflictId, setDrawerConflictId] = useState<string | null>(null);
  const [formState, setFormState] = useState({
    word: "",
    partOfSpeech: "",
    ipa: "",
    meaning: "",
    example: "",
    exampleMeaning: "",
    level: "B1",
    audioUrl: "",
  });

  useEffect(() => {
    setSetIdFilter(initialSetId);
    setPage(0);
  }, [initialSetId]);

  useEffect(() => {
    const t = setTimeout(() => {
      setDebouncedKeyword(keyword);
      setPage(0);
    }, 300);
    return () => clearTimeout(t);
  }, [keyword]);

  const loadWords = useCallback(async () => {
    try {
      setLoading(true);
      setError(null);
      const res = await listAdminVocabWords({
        approvalStatus: approvalFilter,
        missingAudio: qualityFilter === "AUDIO",
        missingIpa: qualityFilter === "IPA",
        missingExample: qualityFilter === "EXAMPLE",
        setId: setIdFilter || undefined,
        origin: originFilter,
        duplicatesOnly,
        unassignedOnly,
        keyword: debouncedKeyword,
        page,
        size: pageSize,
      });
      setItems(res.items);
      setTotalItems(res.totalItems);
      setTotalPages(Math.max(1, res.totalPages));
    } catch (err) {
      setError(normalizeAdminApiError(err).message);
    } finally {
      setLoading(false);
    }
  }, [approvalFilter, qualityFilter, setIdFilter, originFilter, duplicatesOnly, unassignedOnly, debouncedKeyword, page, pageSize]);

  useEffect(() => {
    void loadWords();
  }, [loadWords, refreshTrigger]);

  const toggleSelectAllOnPage = () => {
    const pageIds = items.map((i) => i.id);
    const allSelected = pageIds.length > 0 && pageIds.every((id) => selectedIds.includes(id));
    setAllFilteredWarning(null);
    if (allSelected) {
      setSelectedIds((prev) => prev.filter((id) => !pageIds.includes(id)));
    } else {
      setSelectedIds((prev) => Array.from(new Set([...prev, ...pageIds])));
    }
  };

  const handleSelectAllFiltered = async () => {
    try {
      setBulkBusy(true);
      const res = await listFilteredAdminVocabWordIds({
        approvalStatus: approvalFilter,
        missingAudio: qualityFilter === "AUDIO",
        missingIpa: qualityFilter === "IPA",
        missingExample: qualityFilter === "EXAMPLE",
        setId: setIdFilter || undefined,
        origin: originFilter,
        duplicatesOnly,
        unassignedOnly,
        keyword: debouncedKeyword,
      });
      setSelectedIds(res.wordIds);
      setAllFilteredWarning(
        res.truncated
          ? `Đã chọn tối đa 5.000/${res.totalMatched} từ khớp bộ lọc (đạt trần 5.000 mục mỗi lần).`
          : `Đã chọn tất cả ${res.wordIds.length} từ khớp bộ lọc hiện tại.`,
      );
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    } finally {
      setBulkBusy(false);
    }
  };

  const runBulk = async (action: () => Promise<BulkActionResultDto>) => {
    try {
      setBulkBusy(true);
      const res = await action();
      setBulkResult(res);
      setSelectedIds([]);
      setAllFilteredWarning(null);
      onContentChanged();
      await loadWords();
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    } finally {
      setBulkBusy(false);
    }
  };

  const handleFillAudio = async () => {
    try {
      setAudioSyncing(true);
      const count = await fillMissingVocabularyAudio(setIdFilter || undefined, originFilter !== "ALL" ? originFilter : undefined);
      onNotify(`Đã bổ sung audio cho ${count} từ còn thiếu.`);
      onContentChanged();
      await loadWords();
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    } finally {
      setAudioSyncing(false);
    }
  };

  const openDrawer = async (wordId: string) => {
    try {
      setDrawerLoading(true);
      setDrawerError(null);
      setDrawerConflictId(null);
      const [detail, questionsPage] = await Promise.all([
        getAdminVocabWordDetail(wordId),
        getAdminVocabWordQuestions(wordId, 0, 10).catch(() => ({ items: [], page: 0, size: 10, totalItems: 0, totalPages: 1 })),
      ]);
      setDrawerDetail(detail);
      setDrawerQuestions(questionsPage.items);
      setDrawerQuestionsTotal(questionsPage.totalItems);
      setFormState({
        word: detail.word.word,
        partOfSpeech: detail.word.partOfSpeech || "",
        ipa: detail.word.ipa || "",
        meaning: detail.word.meaning || "",
        example: detail.word.example || "",
        exampleMeaning: detail.word.exampleMeaning || "",
        level: detail.word.level || "B1",
        audioUrl: detail.word.audioUrl || "",
      });
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    } finally {
      setDrawerLoading(false);
    }
  };

  const handleSaveDrawer = async () => {
    if (!drawerDetail) return;
    try {
      setDrawerSaving(true);
      setDrawerError(null);
      setDrawerConflictId(null);
      await patchAdminVocabWord(drawerDetail.word.id, formState);
      onNotify("Đã cập nhật từ vựng.");
      onContentChanged();
      await openDrawer(drawerDetail.word.id);
      await loadWords();
    } catch (err) {
      const normalized = normalizeAdminApiError(err);
      setDrawerError(normalized.message);
      setDrawerConflictId(normalized.conflictId);
    } finally {
      setDrawerSaving(false);
    }
  };

  return (
    <div className="space-y-4">
      {/* Filter Toolbar */}
      <div className="rounded-2xl border border-slate-200 bg-white p-4 shadow-2xs space-y-3">
        <div className="flex flex-wrap items-center gap-2">
          <div className="relative flex-1 min-w-[220px]">
            <Search className="w-4 h-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
            <input
              type="text"
              value={keyword}
              onChange={(e) => setKeyword(e.target.value)}
              placeholder="Tìm từ, lemma hoặc nghĩa..."
              aria-label="Tìm từ vựng"
              className="w-full h-9 pl-9 pr-3 text-xs rounded-xl border border-slate-200 bg-slate-50/50 focus:outline-none focus:border-blue-500"
            />
          </div>
          <select
            value={approvalFilter}
            onChange={(e) => { setApprovalFilter(e.target.value); setPage(0); }}
            aria-label="Lọc trạng thái duyệt"
            className="h-9 rounded-xl border border-slate-200 bg-white px-3 text-xs font-semibold text-slate-700 focus:outline-none focus:border-blue-500"
          >
            <option value="ALL">Tất cả trạng thái duyệt</option>
            <option value="DRAFT">Chưa duyệt (DRAFT)</option>
            <option value="APPROVED">Đã duyệt (APPROVED)</option>
          </select>
          <select
            value={qualityFilter}
            onChange={(e) => { setQualityFilter(e.target.value as "ALL" | "AUDIO" | "IPA" | "EXAMPLE"); setPage(0); }}
            aria-label="Lọc thiếu dữ liệu"
            className="h-9 rounded-xl border border-slate-200 bg-white px-3 text-xs font-semibold text-slate-700 focus:outline-none focus:border-blue-500"
          >
            <option value="ALL">Chất lượng: Tất cả</option>
            <option value="AUDIO">Thiếu audio</option>
            <option value="IPA">Thiếu IPA</option>
            <option value="EXAMPLE">Thiếu ví dụ</option>
          </select>
          <select
            value={setIdFilter}
            onChange={(e) => { setSetIdFilter(e.target.value); setPage(0); }}
            aria-label="Lọc theo bộ từ"
            className="h-9 rounded-xl border border-slate-200 bg-white px-3 text-xs font-semibold text-slate-700 max-w-[220px] focus:outline-none focus:border-blue-500"
          >
            <option value="">Tất cả bộ từ</option>
            {availableSets.map((s) => (
              <option key={s.id} value={s.id}>{s.title}</option>
            ))}
          </select>
          <select
            value={originFilter}
            onChange={(e) => { setOriginFilter(e.target.value); setPage(0); }}
            aria-label="Lọc theo nguồn gốc bộ chứa"
            className="h-9 rounded-xl border border-slate-200 bg-white px-3 text-xs font-semibold text-slate-700 focus:outline-none focus:border-blue-500"
          >
            <option value="ALL">Mọi nguồn gốc</option>
            <option value="MANUAL">Thủ công</option>
            <option value="IMPORT">Import</option>
            <option value="READING">Reading</option>
            <option value="LISTENING">Listening</option>
            <option value="MOCK_TEST">Đề thi</option>
            <option value="GRAMMAR">Ngữ pháp</option>
          </select>
        </div>

        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex flex-wrap items-center gap-4 text-xs font-semibold text-slate-700">
            <label className="inline-flex items-center gap-1.5 cursor-pointer">
              <input
                type="checkbox"
                checked={duplicatesOnly}
                onChange={(e) => { setDuplicatesOnly(e.target.checked); setPage(0); }}
              />
              Chỉ từ trùng lặp
            </label>
            <label className="inline-flex items-center gap-1.5 cursor-pointer">
              <input
                type="checkbox"
                checked={unassignedOnly}
                onChange={(e) => { setUnassignedOnly(e.target.checked); setPage(0); }}
              />
              Chỉ từ chưa gán bộ
            </label>
          </div>
          <button
            type="button"
            disabled={audioSyncing}
            onClick={() => void handleFillAudio()}
            className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl border border-blue-200 bg-blue-50 text-blue-700 text-xs font-semibold hover:bg-blue-100 disabled:opacity-50 cursor-pointer"
          >
            <AudioLines className="w-3.5 h-3.5" />
            {audioSyncing ? "Đang bổ sung..." : "Bổ sung audio thiếu"}
          </button>
        </div>
      </div>

      {/* Bulk action bar */}
      <div className="rounded-2xl border border-slate-200 bg-slate-50 px-4 py-2.5 flex flex-wrap items-center justify-between gap-2 text-xs">
        <div className="flex items-center gap-2 flex-wrap">
          <span className="font-bold text-slate-700">Đã chọn: {selectedIds.length}</span>
          {totalItems > items.length && (
            <button
              type="button"
              disabled={bulkBusy}
              onClick={() => void handleSelectAllFiltered()}
              className="text-blue-600 font-semibold hover:underline cursor-pointer"
            >
              Chọn tất cả {totalItems} kết quả lọc
            </button>
          )}
          {allFilteredWarning && <span className="text-amber-700 font-medium">{allFilteredWarning}</span>}
        </div>
        <div className="flex items-center gap-2 flex-wrap">
          <button
            type="button"
            disabled={bulkBusy || selectedIds.length === 0}
            onClick={() => void runBulk(() => approveAdminVocabWords(selectedIds))}
            className="px-3 py-1.5 rounded-lg bg-emerald-600 text-white font-semibold disabled:opacity-40 cursor-pointer inline-flex items-center gap-1"
          >
            <CheckCircle2 className="w-3.5 h-3.5" /> Duyệt
          </button>
          <button
            type="button"
            disabled={bulkBusy || selectedIds.length === 0}
            onClick={() => void runBulk(() => rejectAdminVocabWords(selectedIds))}
            className="px-3 py-1.5 rounded-lg bg-rose-600 text-white font-semibold disabled:opacity-40 cursor-pointer inline-flex items-center gap-1"
          >
            <Trash2 className="w-3.5 h-3.5" /> Từ chối (Xóa mềm)
          </button>
          <button
            type="button"
            disabled={bulkBusy || selectedIds.length === 0}
            onClick={() => setShowAddToSetModal(true)}
            className="px-3 py-1.5 rounded-lg border border-slate-300 bg-white text-slate-700 font-semibold disabled:opacity-40 cursor-pointer inline-flex items-center gap-1"
          >
            <FolderPlus className="w-3.5 h-3.5" /> Thêm vào bộ
          </button>
          {setIdFilter && (
            <button
              type="button"
              disabled={bulkBusy || selectedIds.length === 0}
              onClick={() => void runBulk(() => removeAdminVocabWordsFromSet(setIdFilter, selectedIds))}
              className="px-3 py-1.5 rounded-lg border border-amber-300 bg-amber-50 text-amber-800 font-semibold disabled:opacity-40 cursor-pointer"
            >
              Gỡ khỏi bộ đang lọc
            </button>
          )}
        </div>
      </div>

      {/* Table */}
      <div className="rounded-2xl border border-slate-200 bg-white shadow-2xs overflow-hidden">
        {loading ? (
          <div className="p-6 space-y-3">
            {[1, 2, 3, 4].map((r) => (
              <div key={r} className="h-11 rounded-xl bg-slate-100 animate-pulse" />
            ))}
          </div>
        ) : error ? (
          <div className="p-8 text-center space-y-3">
            <p className="text-sm font-medium text-rose-600">{error}</p>
            <button
              type="button"
              onClick={() => void loadWords()}
              className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-blue-600 text-white text-xs font-semibold cursor-pointer"
            >
              <RefreshCw className="w-3.5 h-3.5" /> Thử lại
            </button>
          </div>
        ) : items.length === 0 ? (
          <div className="p-10 text-center text-xs text-slate-500">Không có từ vựng nào khớp bộ lọc.</div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left border-collapse text-xs">
              <thead>
                <tr className="bg-slate-50/90 border-b border-slate-200 text-[11px] font-bold uppercase tracking-wider text-slate-500">
                  <th className="py-3 px-3 w-10 text-center align-middle">
                    <input
                      type="checkbox"
                      aria-label="Chọn tất cả trang này"
                      checked={items.length > 0 && items.every((i) => selectedIds.includes(i.id))}
                      onChange={toggleSelectAllOnPage}
                    />
                  </th>
                  <th className="py-3 px-3 text-left whitespace-nowrap align-middle">Từ vựng</th>
                  <th className="py-3 px-3 text-left whitespace-nowrap align-middle">Nghĩa</th>
                  <th className="py-3 px-3 text-center whitespace-nowrap align-middle">Trạng thái</th>
                  <th className="py-3 px-3 text-left whitespace-nowrap align-middle">Đang nằm trong bộ</th>
                  <th className="py-3 px-4 text-right whitespace-nowrap align-middle">Thao tác</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {items.map((w) => {
                  const checked = selectedIds.includes(w.id);
                  const visibleSets = w.sets.slice(0, 2);
                  const extraCount = w.sets.length - visibleSets.length;
                  return (
                    <tr key={w.id} className="hover:bg-slate-50/70">
                      <td className="py-3 px-3 text-center align-middle">
                        <input
                          type="checkbox"
                          aria-label={`Chọn từ ${w.word}`}
                          checked={checked}
                          onChange={() =>
                            setSelectedIds((prev) =>
                              checked ? prev.filter((id) => id !== w.id) : [...prev, w.id],
                            )
                          }
                        />
                      </td>
                      <td className="py-3 px-3">
                        <div className="flex items-center gap-1.5">
                          <span className="font-bold text-slate-900">{w.word}</span>
                          <span className="text-[11px] text-slate-500">({w.partOfSpeech || "—"})</span>
                          <button
                            type="button"
                            onClick={() => playAudio(w.audioUrl || "", w.word)}
                            className="text-slate-400 hover:text-blue-600 cursor-pointer"
                            aria-label={`Nghe phát âm ${w.word}`}
                          >
                            <Volume2 className="w-3.5 h-3.5" />
                          </button>
                        </div>
                        <p className="text-[11px] text-slate-400">{w.ipa || "Chưa có IPA"}</p>
                      </td>
                      <td className="py-3 px-3 max-w-[260px] truncate text-slate-700">{w.meaning || "—"}</td>
                      <td className="py-3 px-3 whitespace-nowrap">
                        <div className="flex items-center gap-1.5">
                          <span
                            className={`px-2 py-0.5 rounded-full text-[10px] font-bold border whitespace-nowrap ${
                              w.approvalStatus === "APPROVED"
                                ? "bg-emerald-50 text-emerald-700 border-emerald-200"
                                : "bg-amber-50 text-amber-700 border-amber-200"
                            }`}
                          >
                            {w.approvalStatus === "APPROVED" ? "Đã duyệt" : "Nháp"}
                          </span>
                          {w.editedByAdmin && (
                            <span className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-blue-50 text-blue-700 border border-blue-200 whitespace-nowrap">
                              Đã chỉnh tay
                            </span>
                          )}
                        </div>
                      </td>
                      <td className="py-3 px-3">
                        {w.sets.length === 0 ? (
                          <span className="text-[11px] text-slate-400 italic">Chưa gán bộ</span>
                        ) : (
                          <div className="flex flex-wrap items-center gap-1">
                            {visibleSets.map((s) => (
                              <span
                                key={s.id}
                                className="px-2 py-0.5 rounded-full text-[10px] font-semibold bg-slate-100 text-slate-700 border border-slate-200 max-w-[150px] truncate"
                                title={`${s.title} (${getOriginLabel(s.origin)})`}
                              >
                                {s.title}
                              </span>
                            ))}
                            {extraCount > 0 && (
                              <button
                                type="button"
                                onClick={() => setSetsModalWord(w)}
                                className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-blue-50 text-blue-700 border border-blue-200 cursor-pointer"
                              >
                                +{extraCount}
                              </button>
                            )}
                          </div>
                        )}
                      </td>
                      <td className="py-3 px-4 text-right">
                        <button
                          type="button"
                          onClick={() => void openDrawer(w.id)}
                          className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg border border-slate-200 text-slate-700 font-semibold hover:bg-slate-100 cursor-pointer"
                        >
                          <Eye className="w-3.5 h-3.5" /> Chi tiết
                        </button>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
        <div className="flex items-center justify-between px-4 py-3 border-t border-slate-200 bg-slate-50 text-xs text-slate-600">
          <span>Tổng {totalItems} từ · Trang {page + 1}/{totalPages}</span>
          <div className="flex items-center gap-2">
            <button
              type="button"
              disabled={page <= 0 || loading}
              onClick={() => setPage((p) => Math.max(0, p - 1))}
              className="px-3 py-1.5 rounded-lg border border-slate-200 bg-white font-semibold disabled:opacity-50 cursor-pointer"
            >
              Trước
            </button>
            <button
              type="button"
              disabled={page + 1 >= totalPages || loading}
              onClick={() => setPage((p) => p + 1)}
              className="px-3 py-1.5 rounded-lg border border-slate-200 bg-white font-semibold disabled:opacity-50 cursor-pointer"
            >
              Sau
            </button>
          </div>
        </div>
      </div>

      {/* Add to set modal */}
      {showAddToSetModal && (
        <div className="fixed inset-0 z-50 bg-slate-900/50 flex items-center justify-center p-4">
          <div className="bg-white rounded-2xl border border-slate-200 shadow-xl w-full max-w-md p-6 space-y-4">
            <h3 className="text-base font-bold text-slate-900">Thêm {selectedIds.length} từ vào bộ khác</h3>
            <select
              value={targetAddSetId}
              onChange={(e) => setTargetAddSetId(e.target.value)}
              className="w-full rounded-xl border border-slate-200 px-3 py-2 text-xs"
            >
              <option value="">-- Chọn bộ từ đích --</option>
              {availableSets.map((s) => (
                <option key={s.id} value={s.id}>{s.title}</option>
              ))}
            </select>
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setShowAddToSetModal(false)}
                className="px-4 py-2 rounded-xl border border-slate-200 text-xs font-semibold cursor-pointer"
              >
                Hủy
              </button>
              <button
                type="button"
                disabled={!targetAddSetId || bulkBusy}
                onClick={() => {
                  const id = targetAddSetId;
                  setShowAddToSetModal(false);
                  void runBulk(() => addAdminVocabWordsToSet(id, selectedIds));
                }}
                className="px-4 py-2 rounded-xl bg-blue-600 text-white text-xs font-semibold disabled:opacity-50 cursor-pointer"
              >
                Thêm vào bộ
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Bulk Result Modal */}
      {bulkResult && (
        <div className="fixed inset-0 z-50 bg-slate-900/50 flex items-center justify-center p-4">
          <div className="bg-white rounded-2xl border border-slate-200 shadow-xl w-full max-w-lg p-6 space-y-4">
            <div className="flex items-center justify-between">
              <h3 className="text-base font-bold text-slate-900">Kết quả thao tác hàng loạt</h3>
              <button type="button" onClick={() => setBulkResult(null)} className="text-slate-400 hover:text-slate-700 cursor-pointer">
                <X className="w-4 h-4" />
              </button>
            </div>
            <div className="grid grid-cols-3 gap-2 text-xs text-center">
              <div className="rounded-xl bg-emerald-50 p-2.5 font-bold text-emerald-700">Thành công: {bulkResult.successCount}</div>
              <div className="rounded-xl bg-amber-50 p-2.5 font-bold text-amber-700">Bỏ qua: {bulkResult.skippedCount}</div>
              <div className="rounded-xl bg-rose-50 p-2.5 font-bold text-rose-700">Lỗi: {bulkResult.failedCount}</div>
            </div>
            <div className="max-h-56 overflow-y-auto border border-slate-200 rounded-xl divide-y divide-slate-100 text-xs">
              {bulkResult.items.map((item, idx) => (
                <div key={`${item.id}-${idx}`} className="px-3 py-2 flex items-center justify-between gap-2">
                  <span className="font-mono text-slate-700 truncate">{item.id}</span>
                  <span className="font-semibold text-slate-600">{item.status}: {item.reason}</span>
                </div>
              ))}
            </div>
          </div>
        </div>
      )}

      {/* Sets Popover Modal */}
      {setsModalWord && (
        <div className="fixed inset-0 z-50 bg-slate-900/50 flex items-center justify-center p-4">
          <div className="bg-white rounded-2xl border border-slate-200 shadow-xl w-full max-w-md p-6 space-y-3">
            <div className="flex items-center justify-between">
              <h3 className="text-sm font-bold text-slate-900">Bộ chứa từ &ldquo;{setsModalWord.word}&rdquo;</h3>
              <button type="button" onClick={() => setSetsModalWord(null)} className="text-slate-400 cursor-pointer">
                <X className="w-4 h-4" />
              </button>
            </div>
            <ul className="space-y-2 text-xs max-h-60 overflow-y-auto">
              {setsModalWord.sets.map((s) => (
                <li key={s.id} className="flex items-center justify-between rounded-xl border border-slate-200 px-3 py-2">
                  <span className="font-semibold text-slate-800">{s.title}</span>
                  <div className="flex items-center gap-1">
                    <span className="px-2 py-0.5 rounded-full text-[10px] bg-slate-100">{getOriginLabel(s.origin)}</span>
                    {s.sourceStatus === "ORPHANED" && (
                      <span className="px-2 py-0.5 rounded-full text-[10px] bg-rose-50 text-rose-700">Mồ côi</span>
                    )}
                  </div>
                </li>
              ))}
            </ul>
          </div>
        </div>
      )}

      {/* Word Detail & Edit Drawer */}
      {(drawerDetail || drawerLoading) && (
        <div className="fixed inset-0 z-50 bg-slate-900/40 flex justify-end">
          <div className="bg-white w-full max-w-xl h-full overflow-y-auto shadow-2xl p-6 space-y-5">
            <div className="flex items-center justify-between border-b border-slate-200 pb-3">
              <div>
                <h3 className="text-base font-bold text-slate-900">
                  {drawerLoading ? "Đang tải chi tiết..." : `Chi tiết từ: ${drawerDetail?.word.word}`}
                </h3>
                {drawerDetail?.word.editedByAdmin && (
                  <p className="text-[11px] font-semibold text-blue-600 mt-0.5">
                    Đã chỉnh tay (bảo vệ khỏi ghi đè khi trích lại nguồn)
                  </p>
                )}
              </div>
              <button type="button" onClick={() => setDrawerDetail(null)} className="text-slate-400 hover:text-slate-700 cursor-pointer">
                <X className="w-5 h-5" />
              </button>
            </div>

            {drawerDetail && (
              <>
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-xs">
                  <label className="block">
                    <span className="font-semibold text-slate-700">Từ tiếng Anh</span>
                    <input
                      type="text"
                      value={formState.word}
                      onChange={(e) => setFormState({ ...formState, word: e.target.value })}
                      className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2"
                    />
                  </label>
                  <label className="block">
                    <span className="font-semibold text-slate-700">Từ loại</span>
                    <input
                      type="text"
                      value={formState.partOfSpeech}
                      onChange={(e) => setFormState({ ...formState, partOfSpeech: e.target.value })}
                      className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2"
                    />
                  </label>
                  <label className="block">
                    <span className="font-semibold text-slate-700">Phiên âm IPA</span>
                    <input
                      type="text"
                      value={formState.ipa}
                      onChange={(e) => setFormState({ ...formState, ipa: e.target.value })}
                      className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2"
                    />
                  </label>
                  <label className="block">
                    <span className="font-semibold text-slate-700">Audio URL</span>
                    <input
                      type="text"
                      value={formState.audioUrl}
                      onChange={(e) => setFormState({ ...formState, audioUrl: e.target.value })}
                      className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2"
                    />
                  </label>
                  <label className="block sm:col-span-2">
                    <span className="font-semibold text-slate-700">Nghĩa tiếng Việt</span>
                    <textarea
                      rows={2}
                      value={formState.meaning}
                      onChange={(e) => setFormState({ ...formState, meaning: e.target.value })}
                      className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2"
                    />
                  </label>
                  <label className="block sm:col-span-2">
                    <span className="font-semibold text-slate-700">Ví dụ</span>
                    <input
                      type="text"
                      value={formState.example}
                      onChange={(e) => setFormState({ ...formState, example: e.target.value })}
                      className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2"
                    />
                  </label>
                </div>

                {drawerError && (
                  <div className="rounded-xl bg-rose-50 border border-rose-200 p-3 text-xs text-rose-700 space-y-2">
                    <p className="font-semibold">{drawerError}</p>
                    {drawerConflictId && (
                      <button
                        type="button"
                        onClick={() => {
                          setDrawerDetail(null);
                          onJumpToDuplicates(drawerConflictId);
                        }}
                        className="px-3 py-1.5 rounded-lg bg-rose-600 text-white font-semibold hover:bg-rose-700 cursor-pointer"
                      >
                        Mở công cụ gộp từ trùng
                      </button>
                    )}
                  </div>
                )}

                <div className="flex justify-end gap-2">
                  <button
                    type="button"
                    disabled={drawerSaving}
                    onClick={() => void handleSaveDrawer()}
                    className="px-4 py-2 rounded-xl bg-blue-600 text-white text-xs font-semibold hover:bg-blue-700 disabled:opacity-50 cursor-pointer"
                  >
                    {drawerSaving ? "Đang lưu..." : "Lưu thay đổi"}
                  </button>
                </div>

                <div className="border-t border-slate-200 pt-4 space-y-2 text-xs">
                  <h4 className="font-bold text-slate-800">Đang nằm trong ({drawerDetail.word.sets.length} bộ)</h4>
                  <div className="flex flex-wrap gap-1.5">
                    {drawerDetail.word.sets.map((s) => (
                      <span key={s.id} className="px-2.5 py-1 rounded-full bg-slate-100 text-slate-700 font-medium">
                        {s.title} · {getOriginLabel(s.origin)}
                      </span>
                    ))}
                  </div>
                </div>

                {drawerDetail.senses.length > 0 && (
                  <div className="border-t border-slate-200 pt-4 space-y-2 text-xs">
                    <h4 className="font-bold text-slate-800">Nghĩa phụ ({drawerDetail.senses.length})</h4>
                    {drawerDetail.senses.map((s, idx) => (
                      <div key={s.id ?? idx} className="rounded-xl bg-slate-50 p-2.5">
                        <span className="font-semibold">{s.partOfSpeech}:</span> {s.meaning}
                      </div>
                    ))}
                  </div>
                )}

                <div className="border-t border-slate-200 pt-4 space-y-2 text-xs">
                  <div className="flex items-center justify-between gap-2">
                    <h4 className="font-bold text-slate-800">
                      Câu hỏi chứa từ này ({drawerDetail.linkedQuestionCount ?? drawerQuestionsTotal})
                    </h4>
                    <a
                      href={`/admin/content/questions?linkedVocabularyId=${encodeURIComponent(drawerDetail.word.id)}`}
                      className="text-blue-600 font-semibold hover:underline"
                    >
                      Mở trong Ngân hàng câu hỏi →
                    </a>
                  </div>
                  {drawerQuestions.length === 0 ? (
                    <p className="text-slate-500">Chưa có câu hỏi ngân hàng nào liên kết với từ này.</p>
                  ) : (
                    <div className="space-y-1.5">
                      {drawerQuestions.map((q) => (
                        <div key={q.questionId} className="rounded-xl border border-slate-200 bg-slate-50 p-2.5 space-y-1">
                          <div className="flex flex-wrap items-center gap-1.5">
                            <span className="px-1.5 py-0.5 rounded bg-slate-200 text-slate-800 font-semibold">{q.part}</span>
                            <span className="px-1.5 py-0.5 rounded bg-indigo-100 text-indigo-700 font-semibold">{q.linkSource}</span>
                            <span className="px-1.5 py-0.5 rounded bg-emerald-100 text-emerald-700 font-semibold">{q.approvalStatus}</span>
                            {q.externalCode && <span className="font-mono text-[11px] text-slate-500">{q.externalCode}</span>}
                          </div>
                          <p className="text-slate-700 line-clamp-2">{q.questionText}</p>
                        </div>
                      ))}
                    </div>
                  )}
                </div>
              </>
            )}
          </div>
        </div>
      )}
    </div>
  );
};

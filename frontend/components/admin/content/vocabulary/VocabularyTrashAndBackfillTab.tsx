"use client";

import React, { useCallback, useEffect, useRef, useState } from "react";
import {
  AlertCircle,
  CheckCircle2,
  DatabaseZap,
  Loader2,
  Play,
  RotateCcw,
  Search,
  Square,
  Trash2,
} from "lucide-react";
import {
  listTrashVocabSets,
  listTrashVocabWords,
  normalizeAdminApiError,
  restoreTrashVocabSet,
  restoreTrashVocabWord,
  runVocabExtractionBackfill,
  type AdminVocabSetDto,
  type BackfillReport,
  type TrashWordDto,
} from "@/lib/api/vocabulary-admin";
import { canRunBackfillApply } from "@/lib/vocabulary-admin-helpers";

interface VocabularyTrashAndBackfillTabProps {
  onShowToast: (message: string) => void;
  onDataChanged?: () => void;
}

const BACKFILL_BATCH_SIZE = 20;

export default function VocabularyTrashAndBackfillTab({
  onShowToast,
  onDataChanged,
}: VocabularyTrashAndBackfillTabProps) {
  const [trashType, setTrashType] = useState<"sets" | "words">("sets");
  const [keyword, setKeyword] = useState("");
  const [page, setPage] = useState(0);
  const [loadingTrash, setLoadingTrash] = useState(false);
  const [setsData, setSetsData] = useState<{
    items: AdminVocabSetDto[];
    totalItems: number;
    totalPages: number;
  }>({ items: [], totalItems: 0, totalPages: 0 });
  const [wordsData, setWordsData] = useState<{
    items: TrashWordDto[];
    totalItems: number;
    totalPages: number;
  }>({ items: [], totalItems: 0, totalPages: 0 });
  const [restoringId, setRestoringId] = useState<string | null>(null);
  const [trashError, setTrashError] = useState<string | null>(null);

  // Backfill state
  const [dryRunReport, setDryRunReport] = useState<BackfillReport | null>(null);
  const [scanningDryRun, setScanningDryRun] = useState(false);
  const [confirmInput, setConfirmInput] = useState("");
  const [runningApply, setRunningApply] = useState(false);
  const [applyProgress, setApplyProgress] = useState<{
    processedSources: number;
    totalSources: number;
    setsCreatedOrUpdated: number;
    newWords: number;
    reusedWords: number;
    errors: string[];
    stoppedByUser: boolean;
  } | null>(null);
  const stopApplyRef = useRef(false);

  const loadTrash = useCallback(async () => {
    setLoadingTrash(true);
    setTrashError(null);
    try {
      if (trashType === "sets") {
        const res = await listTrashVocabSets(keyword, page, 20);
        setSetsData({
          items: res.items,
          totalItems: res.totalItems,
          totalPages: res.totalPages,
        });
      } else {
        const res = await listTrashVocabWords(keyword, page, 20);
        setWordsData({
          items: res.items,
          totalItems: res.totalItems,
          totalPages: res.totalPages,
        });
      }
    } catch (err) {
      const normalized = normalizeAdminApiError(err);
      setTrashError(normalized.message);
    } finally {
      setLoadingTrash(false);
    }
  }, [trashType, keyword, page]);

  useEffect(() => {
    void loadTrash();
  }, [loadTrash]);

  const handleRestoreSet = async (setId: string) => {
    setRestoringId(setId);
    try {
      const res = await restoreTrashVocabSet(setId);
      onShowToast(
        `Đã khôi phục bộ từ (${res.restoredLinksCount} liên kết từ, ${res.wordCount} từ).`,
      );
      await loadTrash();
      onDataChanged?.();
    } catch (err) {
      const normalized = normalizeAdminApiError(err);
      onShowToast(normalized.message);
    } finally {
      setRestoringId(null);
    }
  };

  const handleRestoreWord = async (wordId: string) => {
    setRestoringId(wordId);
    try {
      const res = await restoreTrashVocabWord(wordId);
      onShowToast(`Đã khôi phục từ (${res.restoredLinksCount} liên kết bộ từ).`);
      await loadTrash();
      onDataChanged?.();
    } catch (err) {
      const normalized = normalizeAdminApiError(err);
      if (normalized.status === 409 && normalized.conflictId) {
        onShowToast(
          `Từ này đã được gộp vào bản giữ lại (ID: ${normalized.conflictId}) nên không thể khôi phục.`,
        );
      } else {
        onShowToast(normalized.message);
      }
    } finally {
      setRestoringId(null);
    }
  };

  const handleDryRun = async () => {
    setScanningDryRun(true);
    setConfirmInput("");
    setApplyProgress(null);
    try {
      const report = await runVocabExtractionBackfill({
        dryRun: true,
        limit: 500,
        offset: 0,
      });
      setDryRunReport(report);
      onShowToast(
        `Quét thử xong: ${report.totalSourcesScanned} nguồn, dự kiến ${report.setsToCreateOrUpdate} bộ từ.`,
      );
    } catch (err) {
      const normalized = normalizeAdminApiError(err);
      onShowToast(normalized.message);
    } finally {
      setScanningDryRun(false);
    }
  };

  const handleApplyBatches = async () => {
    if (!canRunBackfillApply(dryRunReport, confirmInput)) return;
    stopApplyRef.current = false;
    setRunningApply(true);

    const totalSources = dryRunReport?.totalSourcesScanned ?? 0;
    let offset = 0;
    let setsCreatedOrUpdated = 0;
    let newWords = 0;
    let reusedWords = 0;
    const errors: string[] = [];

    setApplyProgress({
      processedSources: 0,
      totalSources,
      setsCreatedOrUpdated: 0,
      newWords: 0,
      reusedWords: 0,
      errors: [],
      stoppedByUser: false,
    });

    try {
      while (offset < Math.max(totalSources, 1)) {
        if (stopApplyRef.current) {
          setApplyProgress((prev) => (prev ? { ...prev, stoppedByUser: true } : prev));
          onShowToast("Đã dừng chạy trích xuất hàng loạt theo yêu cầu.");
          break;
        }
        const batch = await runVocabExtractionBackfill({
          dryRun: false,
          limit: BACKFILL_BATCH_SIZE,
          offset,
        });
        setsCreatedOrUpdated += batch.setsToCreateOrUpdate;
        newWords += batch.newWordsCount;
        reusedWords += batch.reusedWordsCount;
        if (batch.errors.length > 0) {
          errors.push(...batch.errors);
        }
        offset += BACKFILL_BATCH_SIZE;
        const processed = Math.min(offset, Math.max(totalSources, batch.totalSourcesScanned));
        setApplyProgress({
          processedSources: processed,
          totalSources: Math.max(totalSources, batch.totalSourcesScanned),
          setsCreatedOrUpdated,
          newWords,
          reusedWords,
          errors: [...errors],
          stoppedByUser: false,
        });
        if (batch.totalSourcesScanned === 0 || offset >= batch.totalSourcesScanned) {
          break;
        }
      }
      if (!stopApplyRef.current) {
        onShowToast(
          `Hoàn tất backfill: cập nhật ${setsCreatedOrUpdated} bộ, tạo ${newWords} từ mới, dùng lại ${reusedWords} từ.`,
        );
      }
      onDataChanged?.();
    } catch (err) {
      const normalized = normalizeAdminApiError(err);
      onShowToast(normalized.message);
    } finally {
      setRunningApply(false);
    }
  };

  const applyReady = canRunBackfillApply(dryRunReport, confirmInput);

  return (
    <div className="space-y-8">
      {/* Section 1: Trash */}
      <section className="bg-white border border-slate-200 rounded-2xl shadow-sm overflow-hidden">
        <div className="p-5 border-b border-slate-200 flex flex-wrap items-center justify-between gap-4">
          <div>
            <h2 className="text-lg font-bold text-slate-900 flex items-center gap-2">
              <Trash2 className="w-5 h-5 text-slate-600" />
              Thùng rác từ vựng
            </h2>
            <p className="text-xs text-slate-500 mt-0.5">
              Khôi phục bộ từ hoặc từ vựng đã xóa mềm. Từ đã bị gộp (merged) không thể khôi phục.
            </p>
          </div>
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => {
                setTrashType("sets");
                setPage(0);
              }}
              className={`px-3.5 py-2 rounded-xl text-xs font-semibold transition-colors ${
                trashType === "sets"
                  ? "bg-slate-900 text-white"
                  : "bg-slate-100 text-slate-600 hover:bg-slate-200"
              }`}
            >
              Bộ từ đã xóa
            </button>
            <button
              type="button"
              onClick={() => {
                setTrashType("words");
                setPage(0);
              }}
              className={`px-3.5 py-2 rounded-xl text-xs font-semibold transition-colors ${
                trashType === "words"
                  ? "bg-slate-900 text-white"
                  : "bg-slate-100 text-slate-600 hover:bg-slate-200"
              }`}
            >
              Từ vựng đã xóa
            </button>
          </div>
        </div>

        <div className="p-4 border-b border-slate-100 bg-slate-50/70 flex flex-wrap items-center gap-3">
          <div className="relative flex-1 min-w-[220px]">
            <Search className="w-4 h-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
            <input
              type="text"
              value={keyword}
              onChange={(e) => {
                setKeyword(e.target.value);
                setPage(0);
              }}
              placeholder={
                trashType === "sets"
                  ? "Tìm theo tên bộ từ đã xóa..."
                  : "Tìm theo từ hoặc nghĩa đã xóa..."
              }
              className="w-full pl-9 pr-3 py-2 rounded-xl border border-slate-200 bg-white text-xs focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
            />
          </div>
        </div>

        {trashError && (
          <div className="m-4 p-3 rounded-xl bg-rose-50 border border-rose-200 text-xs text-rose-700 flex items-center gap-2">
            <AlertCircle className="w-4 h-4 shrink-0" />
            <span>{trashError}</span>
          </div>
        )}

        {loadingTrash ? (
          <div className="p-10 flex items-center justify-center gap-2 text-xs text-slate-500">
            <Loader2 className="w-5 h-5 animate-spin text-indigo-600" />
            Đang tải dữ liệu thùng rác...
          </div>
        ) : trashType === "sets" ? (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead>
                <tr className="bg-slate-50/90 border-b border-slate-200 text-[11px] font-bold uppercase tracking-wider text-slate-500">
                  <th className="px-4 py-3 text-left whitespace-nowrap align-middle">Bộ từ</th>
                  <th className="px-3 py-3 text-left whitespace-nowrap align-middle">Nguồn</th>
                  <th className="px-3 py-3 text-center whitespace-nowrap align-middle">Trạng thái</th>
                  <th className="px-3 py-3 text-center whitespace-nowrap align-middle">Ngày xóa</th>
                  <th className="px-4 py-3 text-right whitespace-nowrap align-middle">Thao tác</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {setsData.items.length === 0 ? (
                  <tr>
                    <td colSpan={5} className="px-4 py-8 text-center text-slate-400">
                      Không có bộ từ nào trong thùng rác.
                    </td>
                  </tr>
                ) : (
                  setsData.items.map((setItem) => (
                    <tr key={setItem.id} className="hover:bg-slate-50/70">
                      <td className="px-4 py-3 font-semibold text-slate-900">
                        {setItem.title}
                        <div className="text-[11px] font-normal text-slate-400">
                          {setItem.category} • {setItem.wordCount} từ
                        </div>
                      </td>
                      <td className="px-4 py-3 text-slate-600">{setItem.origin}</td>
                      <td className="px-4 py-3 text-slate-600">{setItem.status}</td>
                      <td className="px-4 py-3 text-slate-500">
                        {setItem.deletedAt ? new Date(setItem.deletedAt).toLocaleString("vi-VN") : "-"}
                      </td>
                      <td className="px-4 py-3 text-right">
                        <button
                          type="button"
                          onClick={() => void handleRestoreSet(setItem.id)}
                          disabled={restoringId === setItem.id}
                          className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-emerald-600 text-white font-semibold hover:bg-emerald-700 disabled:opacity-50"
                        >
                          {restoringId === setItem.id ? (
                            <Loader2 className="w-3.5 h-3.5 animate-spin" />
                          ) : (
                            <RotateCcw className="w-3.5 h-3.5" />
                          )}
                          Khôi phục
                        </button>
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead>
                <tr className="bg-slate-50/90 border-b border-slate-200 text-[11px] font-bold uppercase tracking-wider text-slate-500">
                  <th className="px-4 py-3 text-left whitespace-nowrap align-middle">Từ vựng</th>
                  <th className="px-3 py-3 text-left whitespace-nowrap align-middle">Nghĩa</th>
                  <th className="px-3 py-3 text-center whitespace-nowrap align-middle">Ghi chú gộp</th>
                  <th className="px-3 py-3 text-center whitespace-nowrap align-middle">Ngày xóa</th>
                  <th className="px-4 py-3 text-right whitespace-nowrap align-middle">Thao tác</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {wordsData.items.length === 0 ? (
                  <tr>
                    <td colSpan={5} className="px-4 py-8 text-center text-slate-400">
                      Không có từ vựng nào trong thùng rác.
                    </td>
                  </tr>
                ) : (
                  wordsData.items.map((w) => (
                    <tr key={w.id} className="hover:bg-slate-50/70">
                      <td className="px-4 py-3 font-semibold text-slate-900">
                        {w.word}{" "}
                        <span className="text-[11px] font-normal text-slate-500">
                          ({w.partOfSpeech || "-"})
                        </span>
                      </td>
                      <td className="px-4 py-3 text-slate-700 max-w-xs">
                        <div className="line-clamp-2">{w.meaning}</div>
                      </td>
                      <td className="px-4 py-3">
                        {w.mergedIntoId ? (
                          <span className="px-2 py-0.5 rounded-full bg-amber-100 text-amber-800 font-semibold">
                            Đã gộp → {w.mergedIntoId}
                          </span>
                        ) : (
                          <span className="text-slate-400">Xóa thường</span>
                        )}
                      </td>
                      <td className="px-4 py-3 text-slate-500">
                        {w.deletedAt ? new Date(w.deletedAt).toLocaleString("vi-VN") : "-"}
                      </td>
                      <td className="px-4 py-3 text-right">
                        <button
                          type="button"
                          onClick={() => void handleRestoreWord(w.id)}
                          disabled={restoringId === w.id || Boolean(w.mergedIntoId)}
                          title={
                            w.mergedIntoId
                              ? `Không thể khôi phục từ đã gộp vào ${w.mergedIntoId}`
                              : "Khôi phục từ vựng"
                          }
                          className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-emerald-600 text-white font-semibold hover:bg-emerald-700 disabled:opacity-40 disabled:cursor-not-allowed"
                        >
                          {restoringId === w.id ? (
                            <Loader2 className="w-3.5 h-3.5 animate-spin" />
                          ) : (
                            <RotateCcw className="w-3.5 h-3.5" />
                          )}
                          Khôi phục
                        </button>
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        )}

        <div className="px-5 py-3 border-t border-slate-100 flex items-center justify-between text-xs text-slate-500">
          <span>
            Tổng:{" "}
            {trashType === "sets" ? setsData.totalItems : wordsData.totalItems} mục
          </span>
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => setPage((p) => Math.max(0, p - 1))}
              disabled={page === 0}
              className="px-3 py-1 rounded-lg border border-slate-200 disabled:opacity-40"
            >
              Trước
            </button>
            <span>
              Trang {page + 1} /{" "}
              {Math.max(
                1,
                trashType === "sets" ? setsData.totalPages : wordsData.totalPages,
              )}
            </span>
            <button
              type="button"
              onClick={() => setPage((p) => p + 1)}
              disabled={
                page + 1 >=
                (trashType === "sets" ? setsData.totalPages : wordsData.totalPages)
              }
              className="px-3 py-1 rounded-lg border border-slate-200 disabled:opacity-40"
            >
              Sau
            </button>
          </div>
        </div>
      </section>

      {/* Section 2: Backfill */}
      <section className="bg-white border border-slate-200 rounded-2xl shadow-sm p-6 space-y-5">
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div>
            <h2 className="text-lg font-bold text-slate-900 flex items-center gap-2">
              <DatabaseZap className="w-5 h-5 text-indigo-600" />
              Trích xuất từ vựng tự động hàng loạt (Backfill)
            </h2>
            <p className="text-xs text-slate-500 mt-0.5 max-w-2xl">
              Quét toàn bộ Reading, Listening, Mock Test và Grammar hiện có để tạo hoặc cập nhật bộ
              từ tương ứng. Bắt buộc chạy <strong>Quét thử</strong> trước và nhập đúng số lượng bộ
              dự kiến để mở khóa nút <strong>Thực hiện</strong>.
            </p>
          </div>
          <button
            type="button"
            onClick={() => void handleDryRun()}
            disabled={scanningDryRun || runningApply}
            className="inline-flex items-center gap-2 px-4 py-2 rounded-xl bg-slate-900 text-white text-xs font-semibold hover:bg-slate-800 disabled:opacity-50 cursor-pointer shrink-0"
          >
            {scanningDryRun ? (
              <Loader2 className="w-4 h-4 animate-spin" />
            ) : (
              <Search className="w-4 h-4" />
            )}
            Quét thử (Dry-run)
          </button>
        </div>

        {dryRunReport && (
          <div className="bg-slate-50 border border-slate-200 rounded-2xl p-4 space-y-4">
            <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 text-xs">
              <div className="bg-white rounded-xl p-3 border border-slate-200">
                <div className="text-slate-500">Nguồn đã quét</div>
                <div className="text-lg font-bold text-slate-900">
                  {dryRunReport.totalSourcesScanned}
                </div>
              </div>
              <div className="bg-white rounded-xl p-3 border border-slate-200">
                <div className="text-slate-500">Bộ từ tạo/cập nhật</div>
                <div className="text-lg font-bold text-indigo-600">
                  {dryRunReport.setsToCreateOrUpdate}
                </div>
              </div>
              <div className="bg-white rounded-xl p-3 border border-slate-200">
                <div className="text-slate-500">Từ mới dự kiến</div>
                <div className="text-lg font-bold text-emerald-600">
                  {dryRunReport.newWordsCount}
                </div>
              </div>
              <div className="bg-white rounded-xl p-3 border border-slate-200">
                <div className="text-slate-500">Từ dùng lại</div>
                <div className="text-lg font-bold text-slate-700">
                  {dryRunReport.reusedWordsCount}
                </div>
              </div>
            </div>

            <div className="flex flex-wrap items-center gap-3 pt-1">
              <label className="text-xs font-medium text-slate-700">
                Nhập số <strong>{dryRunReport.setsToCreateOrUpdate}</strong> để xác nhận thực hiện:
              </label>
              <input
                type="text"
                value={confirmInput}
                onChange={(e) => setConfirmInput(e.target.value)}
                disabled={runningApply}
                placeholder={String(dryRunReport.setsToCreateOrUpdate)}
                className="w-32 px-3 py-1.5 rounded-lg border border-slate-300 bg-white text-xs font-semibold focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
              />
              {!runningApply ? (
                <button
                  type="button"
                  onClick={() => void handleApplyBatches()}
                  disabled={!applyReady}
                  className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-blue-600 text-white text-xs font-semibold hover:bg-blue-700 disabled:opacity-40 disabled:cursor-not-allowed cursor-pointer"
                >
                  <Play className="w-3.5 h-3.5" />
                  Thực hiện theo lô ({BACKFILL_BATCH_SIZE} nguồn/lô)
                </button>
              ) : (
                <button
                  type="button"
                  onClick={() => {
                    stopApplyRef.current = true;
                  }}
                  className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-rose-600 text-white text-xs font-semibold hover:bg-rose-700"
                >
                  <Square className="w-3.5 h-3.5" />
                  Dừng
                </button>
              )}
            </div>
          </div>
        )}

        {applyProgress && (
          <div className="bg-indigo-50/70 border border-indigo-200 rounded-2xl p-4 space-y-2 text-xs">
            <div className="font-bold text-indigo-900 flex items-center gap-2">
              {runningApply ? (
                <Loader2 className="w-4 h-4 animate-spin text-indigo-600" />
              ) : (
                <CheckCircle2 className="w-4 h-4 text-emerald-600" />
              )}
              <span>
                Tiến độ: {applyProgress.processedSources} / {applyProgress.totalSources} nguồn
                {applyProgress.stoppedByUser ? " (Đã dừng)" : ""}
              </span>
            </div>
            <div className="text-slate-700">
              Bộ từ đã xử lý: <strong>{applyProgress.setsCreatedOrUpdated}</strong> • Từ mới:{" "}
              <strong>{applyProgress.newWords}</strong> • Dùng lại:{" "}
              <strong>{applyProgress.reusedWords}</strong> • Lỗi:{" "}
              <strong>{applyProgress.errors.length}</strong>
            </div>
          </div>
        )}
      </section>
    </div>
  );
}

"use client";

import React, { useCallback, useEffect, useState } from "react";
import {
  AlertTriangle,
  CheckCircle2,
  Eye,
  GitMerge,
  Loader2,
  RefreshCw,
  ShieldAlert,
  Sparkles,
} from "lucide-react";
import {
  executeAdminVocabMerge,
  normalizeAdminApiError,
  previewAdminVocabMerge,
  scanAdminVocabDuplicates,
  type DuplicateGroupDto,
  type DuplicateScanResult,
  type MergePreviewResult,
} from "@/lib/api/vocabulary-admin";
import { isMergePreviewValidForSelection } from "@/lib/vocabulary-admin-helpers";

interface VocabularyDuplicatesTabProps {
  onShowToast: (message: string) => void;
  onDataChanged?: () => void;
}

interface GroupSelectionState {
  keepId: string;
  mergeIds: string[];
}

export default function VocabularyDuplicatesTab({
  onShowToast,
  onDataChanged,
}: VocabularyDuplicatesTabProps) {
  const [scanResult, setScanResult] = useState<DuplicateScanResult | null>(null);
  const [loading, setLoading] = useState(true);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [selections, setSelections] = useState<Record<string, GroupSelectionState>>({});

  const [activePreviewGroupKey, setActivePreviewGroupKey] = useState<string | null>(null);
  const [previewResult, setPreviewResult] = useState<MergePreviewResult | null>(null);
  const [previewingKey, setPreviewingKey] = useState<string | null>(null);

  const [confirmMergeGroup, setConfirmMergeGroup] = useState<DuplicateGroupDto | null>(null);
  const [merging, setMerging] = useState(false);

  const initSelections = (data: DuplicateScanResult) => {
    const next: Record<string, GroupSelectionState> = {};
    const allGroups = [...data.exactDuplicates, ...data.possibleDuplicates];
    for (const group of allGroups) {
      const keepId = group.recommendedKeepId || group.items[0]?.id || "";
      const mergeIds = group.items.filter((i) => i.id !== keepId).map((i) => i.id);
      next[group.groupKey] = { keepId, mergeIds };
    }
    setSelections(next);
  };

  const loadDuplicates = useCallback(async () => {
    setLoading(true);
    setErrorMsg(null);
    setPreviewResult(null);
    setActivePreviewGroupKey(null);
    try {
      const data = await scanAdminVocabDuplicates();
      setScanResult(data);
      initSelections(data);
    } catch (err) {
      const normalized = normalizeAdminApiError(err);
      setErrorMsg(normalized.message);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadDuplicates();
  }, [loadDuplicates]);

  const handleSelectKeep = (groupKey: string, nextKeepId: string) => {
    setSelections((prev) => {
      const current = prev[groupKey] ?? { keepId: nextKeepId, mergeIds: [] };
      const nextMergeIds = current.mergeIds.filter((id) => id !== nextKeepId);
      return {
        ...prev,
        [groupKey]: { keepId: nextKeepId, mergeIds: nextMergeIds },
      };
    });
  };

  const handleToggleMergeId = (groupKey: string, wordId: string) => {
    setSelections((prev) => {
      const current = prev[groupKey];
      if (!current || current.keepId === wordId) return prev;
      const exists = current.mergeIds.includes(wordId);
      const nextMergeIds = exists
        ? current.mergeIds.filter((id) => id !== wordId)
        : [...current.mergeIds, wordId];
      return {
        ...prev,
        [groupKey]: { ...current, mergeIds: nextMergeIds },
      };
    });
  };

  const handlePreview = async (group: DuplicateGroupDto) => {
    const sel = selections[group.groupKey];
    if (!sel || !sel.keepId || sel.mergeIds.length === 0) {
      onShowToast("Vui lòng chọn 1 từ giữ lại và ít nhất 1 từ để gộp.");
      return;
    }
    setPreviewingKey(group.groupKey);
    try {
      const res = await previewAdminVocabMerge(sel.keepId, sel.mergeIds);
      setActivePreviewGroupKey(group.groupKey);
      setPreviewResult(res);
    } catch (err) {
      const normalized = normalizeAdminApiError(err);
      onShowToast(normalized.message);
    } finally {
      setPreviewingKey(null);
    }
  };

  const handleConfirmMerge = async () => {
    if (!confirmMergeGroup) return;
    const sel = selections[confirmMergeGroup.groupKey];
    if (
      !sel ||
      activePreviewGroupKey !== confirmMergeGroup.groupKey ||
      !isMergePreviewValidForSelection(previewResult, sel.keepId, sel.mergeIds)
    ) {
      onShowToast("Lựa chọn đã thay đổi. Vui lòng bấm Xem trước lại trước khi gộp.");
      setConfirmMergeGroup(null);
      return;
    }

    setMerging(true);
    try {
      const res = await executeAdminVocabMerge(sel.keepId, sel.mergeIds);
      onShowToast(
        `Đã gộp ${res.mergedIds.length} từ vào bản giữ lại (chuyển ${res.progressRowsMoved} tiến độ, ${res.learningEventsMoved} lịch sử học).`,
      );
      setConfirmMergeGroup(null);
      setPreviewResult(null);
      setActivePreviewGroupKey(null);
      await loadDuplicates();
      onDataChanged?.();
    } catch (err) {
      const normalized = normalizeAdminApiError(err);
      onShowToast(normalized.message);
    } finally {
      setMerging(false);
    }
  };

  const renderGroupList = (
    title: string,
    description: string,
    groups: DuplicateGroupDto[],
    badgeClass: string,
  ) => (
    <section className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <h3 className="text-base font-bold text-slate-900 flex items-center gap-2">
            <span>{title}</span>
            <span className={`px-2 py-0.5 rounded-full text-xs font-bold ${badgeClass}`}>
              {groups.length} nhóm
            </span>
          </h3>
          <p className="text-xs text-slate-500 mt-0.5">{description}</p>
        </div>
      </div>

      {groups.length === 0 ? (
        <div className="bg-white border border-slate-200 rounded-2xl p-6 text-center text-sm text-slate-500">
          Không phát hiện nhóm trùng lặp nào ở mục này.
        </div>
      ) : (
        <div className="space-y-4">
          {groups.map((group) => {
            const sel = selections[group.groupKey] ?? { keepId: "", mergeIds: [] };
            const isPreviewValid =
              activePreviewGroupKey === group.groupKey &&
              isMergePreviewValidForSelection(previewResult, sel.keepId, sel.mergeIds);

            return (
              <div
                key={group.groupKey}
                className="bg-white border border-slate-200 rounded-2xl shadow-sm overflow-hidden"
              >
                <div className="px-5 py-3.5 bg-slate-50 border-b border-slate-200 flex flex-wrap items-center justify-between gap-3">
                  <div className="flex items-center gap-2.5">
                    <span className="text-sm font-bold text-slate-900">
                      Nhóm: <code className="text-indigo-700">{group.groupKey}</code>
                    </span>
                    <span className="text-xs text-slate-500">
                      ({group.items.length} bản ghi)
                    </span>
                  </div>
                  <div className="flex items-center gap-2">
                    <button
                      type="button"
                      onClick={() => handlePreview(group)}
                      disabled={previewingKey === group.groupKey || sel.mergeIds.length === 0}
                      className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-slate-300 bg-white text-slate-700 text-xs font-semibold hover:bg-slate-100 disabled:opacity-50 cursor-pointer"
                    >
                      {previewingKey === group.groupKey ? (
                        <Loader2 className="w-3.5 h-3.5 animate-spin" />
                      ) : (
                        <Eye className="w-3.5 h-3.5" />
                      )}
                      Xem trước
                    </button>
                    <button
                      type="button"
                      onClick={() => setConfirmMergeGroup(group)}
                      disabled={!isPreviewValid || merging}
                      title={
                        isPreviewValid
                          ? "Thực hiện gộp từ"
                          : "Cần bấm Xem trước đúng với lựa chọn hiện tại trước khi gộp"
                      }
                      className="inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-lg bg-blue-600 text-white text-xs font-semibold hover:bg-blue-700 disabled:opacity-40 disabled:cursor-not-allowed cursor-pointer"
                    >
                      <GitMerge className="w-3.5 h-3.5" />
                      Gộp từ ({sel.mergeIds.length})
                    </button>
                  </div>
                </div>

                <div className="overflow-x-auto">
                  <table className="w-full text-left text-xs">
                    <thead>
                      <tr className="bg-slate-50/90 border-b border-slate-200 text-[11px] font-bold uppercase tracking-wider text-slate-500">
                        <th className="px-3 py-3 w-20 text-center whitespace-nowrap align-middle">Giữ lại</th>
                        <th className="px-3 py-3 w-20 text-center whitespace-nowrap align-middle">Gộp vào</th>
                        <th className="px-4 py-3 text-left whitespace-nowrap align-middle">Từ &amp; Loại</th>
                        <th className="px-4 py-3 text-left whitespace-nowrap align-middle">Nghĩa</th>
                        <th className="px-3 py-3 text-center whitespace-nowrap align-middle">Trạng thái</th>
                        <th className="px-4 py-3 text-right whitespace-nowrap align-middle">Học viên / Bộ</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-100">
                      {group.items.map((item) => {
                        const isKeep = sel.keepId === item.id;
                        const isMerge = sel.mergeIds.includes(item.id);
                        return (
                          <tr
                            key={item.id}
                            className={isKeep ? "bg-emerald-50/40" : isMerge ? "bg-amber-50/40" : ""}
                          >
                            <td className="px-3 py-3 text-center align-middle">
                              <input
                                type="radio"
                                name={`keep-${group.groupKey}`}
                                checked={isKeep}
                                onChange={() => handleSelectKeep(group.groupKey, item.id)}
                                className="h-4 w-4 text-emerald-600 cursor-pointer"
                              />
                            </td>
                            <td className="px-3 py-3 text-center align-middle">
                              <input
                                type="checkbox"
                                checked={isMerge}
                                disabled={isKeep}
                                onChange={() => handleToggleMergeId(group.groupKey, item.id)}
                                className="h-4 w-4 rounded text-blue-600 disabled:opacity-30 cursor-pointer"
                              />
                            </td>
                            <td className="px-4 py-3 align-middle">
                              <div className="font-bold text-slate-900 flex items-center gap-1.5">
                                <span>{item.word}</span>
                                <span className="px-1.5 py-0.5 rounded bg-slate-100 text-slate-600 font-medium">
                                  {item.partOfSpeech || item.posNorm || "-"}
                                </span>
                                {item.recommendedKeep && (
                                  <span className="inline-flex items-center gap-0.5 px-1.5 py-0.5 rounded bg-emerald-100 text-emerald-800 font-semibold">
                                    <Sparkles className="w-3 h-3" /> Gợi ý giữ
                                  </span>
                                )}
                              </div>
                              <div className="text-[11px] text-slate-400 mt-0.5">
                                {item.ipa || "Chưa có IPA"} •{" "}
                                {item.audioUrl ? "Có audio" : "Thiếu audio"}
                              </div>
                            </td>
                            <td className="px-4 py-3 max-w-xs text-slate-700 align-middle">
                              <div className="line-clamp-2">{item.meaning}</div>
                            </td>
                            <td className="px-3 py-3 text-center align-middle whitespace-nowrap">
                              <span
                                className={`inline-flex px-2 py-0.5 rounded-full font-semibold ${
                                  item.approvalStatus === "APPROVED"
                                    ? "bg-emerald-100 text-emerald-800"
                                    : "bg-amber-100 text-amber-800"
                                }`}
                              >
                                {item.approvalStatus}
                              </span>
                              {item.editedByAdmin && (
                                <div className="text-[10px] text-blue-600 font-medium mt-0.5">
                                  Admin đã sửa
                                </div>
                              )}
                            </td>
                            <td className="px-4 py-3 text-right text-slate-600 align-middle whitespace-nowrap">
                              <div>{item.studentCount} học viên</div>
                              <div className="text-[11px] text-slate-400">
                                {item.setCount} bộ từ
                              </div>
                            </td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>

                {isPreviewValid && previewResult && (
                  <div className="px-5 py-4 bg-indigo-50/70 border-t border-indigo-100 text-xs text-slate-800 space-y-2">
                    <div className="font-bold text-indigo-900 flex items-center gap-1.5">
                      <CheckCircle2 className="w-4 h-4 text-indigo-600" />
                      Kết quả Xem trước gộp từ (hợp lệ cho lựa chọn hiện tại)
                    </div>
                    <div className="grid grid-cols-2 sm:grid-cols-4 gap-2">
                      <div className="bg-white rounded-lg px-3 py-2 border border-indigo-100">
                        <div className="text-slate-500">Tiến độ học chuyển</div>
                        <div className="font-bold text-slate-900">
                          {previewResult.progressRowsToMove} (xung đột: {previewResult.progressConflicts})
                        </div>
                      </div>
                      <div className="bg-white rounded-lg px-3 py-2 border border-indigo-100">
                        <div className="text-slate-500">Sự kiện học / Game</div>
                        <div className="font-bold text-slate-900">
                          {previewResult.learningEventsToMove + previewResult.secondWordEventsToMove} /{" "}
                          {previewResult.gameSessionQuestionsToMove}
                        </div>
                      </div>
                      <div className="bg-white rounded-lg px-3 py-2 border border-indigo-100">
                        <div className="text-slate-500">Nghĩa &amp; Liên kết ngữ pháp</div>
                        <div className="font-bold text-slate-900">
                          {previewResult.sensesToMove} / {previewResult.grammarLinksToMove}
                        </div>
                      </div>
                      <div className="bg-white rounded-lg px-3 py-2 border border-indigo-100">
                        <div className="text-slate-500">Liên kết bộ từ</div>
                        <div className="font-bold text-slate-900">
                          {previewResult.setLinksToMove}
                        </div>
                      </div>
                    </div>
                    {Object.keys(previewResult.fieldsToFill).length > 0 && (
                      <div className="text-[11px] text-indigo-800">
                        Trường sẽ tự điền bổ sung cho từ giữ lại:{" "}
                        <span className="font-semibold">
                          {Object.keys(previewResult.fieldsToFill).join(", ")}
                        </span>
                      </div>
                    )}
                  </div>
                )}
              </div>
            );
          })}
        </div>
      )}
    </section>
  );

  return (
    <div className="space-y-6">
      <div className="bg-white border border-slate-200 rounded-2xl p-5 flex flex-wrap items-center justify-between gap-4">
        <div>
          <h2 className="text-lg font-bold text-slate-900">Kiểm tra &amp; Gộp từ trùng lặp</h2>
          <p className="text-xs text-slate-500 mt-0.5">
            Bắt buộc bấm <strong>Xem trước</strong> cho đúng lựa chọn trước khi gộp. Thay đổi từ giữ
            lại hoặc danh sách gộp sẽ vô hiệu hóa nút Gộp cho tới khi Xem trước lại.
          </p>
        </div>
        <button
          type="button"
          onClick={() => void loadDuplicates()}
          disabled={loading}
          className="inline-flex items-center gap-2 px-4 py-2 rounded-xl border border-slate-200 bg-slate-50 hover:bg-slate-100 text-xs font-semibold text-slate-700 disabled:opacity-50"
        >
          <RefreshCw className={`w-4 h-4 ${loading ? "animate-spin" : ""}`} />
          Quét lại
        </button>
      </div>

      {errorMsg && (
        <div className="bg-rose-50 border border-rose-200 rounded-2xl p-4 text-sm text-rose-700 flex items-center gap-2">
          <ShieldAlert className="w-5 h-5 shrink-0" />
          <span>{errorMsg}</span>
        </div>
      )}

      {loading ? (
        <div className="bg-white border border-slate-200 rounded-2xl p-12 flex flex-col items-center justify-center text-slate-500 gap-3">
          <Loader2 className="w-7 h-7 animate-spin text-indigo-600" />
          <span className="text-sm font-medium">Đang quét các nhóm từ trùng lặp...</span>
        </div>
      ) : scanResult ? (
        <div className="space-y-8">
          {renderGroupList(
            "Trùng khớp chính xác (Exact)",
            "Cùng lemma và cùng từ loại chuẩn hóa (pos_norm).",
            scanResult.exactDuplicates,
            "bg-rose-100 text-rose-800",
          )}
          {renderGroupList(
            "Có thể trùng (Possible)",
            "Cùng lemma nhưng khác từ loại hoặc thiếu từ loại.",
            scanResult.possibleDuplicates,
            "bg-amber-100 text-amber-800",
          )}
        </div>
      ) : null}

      {confirmMergeGroup && previewResult && (
        <div className="fixed inset-0 z-50 bg-slate-900/50 flex items-center justify-center p-4">
          <div className="bg-white rounded-2xl max-w-lg w-full p-6 shadow-xl space-y-4">
            <div className="flex items-start gap-3">
              <div className="p-2.5 rounded-xl bg-amber-100 text-amber-700 shrink-0">
                <AlertTriangle className="w-5 h-5" />
              </div>
              <div>
                <h3 className="text-base font-bold text-slate-900">
                  Xác nhận gộp {previewResult.mergeIds.length} từ vựng
                </h3>
                <p className="text-xs text-slate-600 mt-1 leading-relaxed">
                  Hành động này sẽ chuyển toàn bộ <strong>{previewResult.progressRowsToMove}</strong>{" "}
                  bản ghi tiến độ học viên,{" "}
                  <strong>
                    {previewResult.learningEventsToMove + previewResult.secondWordEventsToMove}
                  </strong>{" "}
                  lịch sử học và <strong>{previewResult.gameSessionQuestionsToMove}</strong> câu hỏi
                  game sang từ giữ lại (<code>{previewResult.keepId}</code>). Các từ bị gộp sẽ được
                  đánh dấu xóa mềm (<code>merged_into_id</code>) và không thể khôi phục độc lập.
                </p>
              </div>
            </div>

            <div className="flex items-center justify-end gap-2 pt-2">
              <button
                type="button"
                onClick={() => setConfirmMergeGroup(null)}
                disabled={merging}
                className="px-4 py-2 rounded-xl border border-slate-200 text-xs font-semibold text-slate-700 hover:bg-slate-50"
              >
                Hủy
              </button>
                <button
                type="button"
                onClick={() => void handleConfirmMerge()}
                disabled={merging}
                className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-blue-600 text-white text-xs font-semibold hover:bg-blue-700 disabled:opacity-50 cursor-pointer"
              >
                {merging && <Loader2 className="w-3.5 h-3.5 animate-spin" />}
                Xác nhận gộp
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

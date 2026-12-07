"use client";

import React, { useCallback, useEffect, useRef, useState } from "react";
import { CheckCircle2, Play, RefreshCw, RotateCcw, Square } from "lucide-react";
import {
  approveQuestionsBySource,
  getQuestionBankSyncStatus,
  listAggregationSourcesV2,
  listQuestionBankImportBatches,
  rollbackQuestionBankImportBatch,
  runAggregationBackfill,
  runVocabLinksReconcile,
  type AggregationSourceDto,
  type BackfillReportDto,
  type QuestionBankImportBatchDto,
  type VocabReconcileReportDto,
  type QuestionBankSyncStatusDto,
} from "@/lib/api/question-bank-admin";
import { normalizeAdminApiError } from "@/lib/api/vocabulary-admin";
import {
  canApplyQuestionBackfill,
  canApplyVocabReconcile,
  type BulkActionResultDto,
} from "@/lib/question-bank-admin-helpers";

interface QuestionBankSourcesAndSyncTabProps {
  refreshTrigger: number;
  onNotify: (message: string) => void;
  onContentChanged: () => void;
}

export const QuestionBankSourcesAndSyncTab: React.FC<QuestionBankSourcesAndSyncTabProps> = ({
  refreshTrigger,
  onNotify,
  onContentChanged,
}) => {
  const [sources, setSources] = useState<AggregationSourceDto[]>([]);
  const [importBatches, setImportBatches] = useState<QuestionBankImportBatchDto[]>([]);
  const [loadingSources, setLoadingSources] = useState(true);
  const [syncStatus, setSyncStatus] = useState<QuestionBankSyncStatusDto | null>(null);
  const [sourceApprovalResult, setSourceApprovalResult] = useState<{
    sourceId: string;
    result: BulkActionResultDto;
  } | null>(null);

  // Backfill state
  const [dryBackfill, setDryBackfill] = useState<BackfillReportDto | null>(null);
  const [backfillConfirm, setBackfillConfirm] = useState("");
  const [backfillRunning, setBackfillRunning] = useState(false);
  const [backfillProgress, setBackfillProgress] = useState<string | null>(null);
  const stopRef = useRef(false);

  // Vocab reconcile state
  const [dryReconcile, setDryReconcile] = useState<VocabReconcileReportDto | null>(null);
  const [reconcileConfirm, setReconcileConfirm] = useState("");
  const [reconcileRunning, setReconcileRunning] = useState(false);

  const loadSources = useCallback(async () => {
    try {
      setLoadingSources(true);
      const [list, status, batches] = await Promise.all([
        listAggregationSourcesV2(),
        getQuestionBankSyncStatus(),
        listQuestionBankImportBatches(),
      ]);
      setSources(list);
      setSyncStatus(status);
      setImportBatches(batches);
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    } finally {
      setLoadingSources(false);
    }
  }, [onNotify]);

  useEffect(() => {
    void loadSources();
  }, [loadSources, refreshTrigger]);

  const handleDryRunBackfill = async () => {
    try {
      setBackfillRunning(true);
      setBackfillConfirm("");
      const report = await runAggregationBackfill({ dryRun: true, limit: 500, offset: 0 });
      setDryBackfill(report);
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    } finally {
      setBackfillRunning(false);
    }
  };

  const handleApplyBackfill = async () => {
    if (!canApplyQuestionBackfill(dryBackfill, backfillConfirm)) return;
    stopRef.current = false;
    setBackfillRunning(true);
    let offset = 0;
    const limit = 100;
    let totalCreated = 0;
    let totalUpdated = 0;

    try {
      while (!stopRef.current) {
        setBackfillProgress(`Đang chạy lô từ vị trí ${offset}...`);
        const res = await runAggregationBackfill({ dryRun: false, limit, offset });
        totalCreated += res.createdCount;
        totalUpdated += res.updatedCount;
        if (res.totalSourcesScanned < limit) {
          break;
        }
        offset += limit;
      }
      onNotify(
        stopRef.current
          ? `Đã dừng đồng bộ theo yêu cầu (tạo mới ${totalCreated}, cập nhật ${totalUpdated}).`
          : `Đồng bộ hoàn tất: tạo mới ${totalCreated}, cập nhật ${totalUpdated}.`,
      );
      setDryBackfill(null);
      setBackfillConfirm("");
      onContentChanged();
      await loadSources();
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    } finally {
      setBackfillRunning(false);
      setBackfillProgress(null);
    }
  };

  const handleDryRunReconcile = async () => {
    try {
      setReconcileRunning(true);
      setReconcileConfirm("");
      const res = await runVocabLinksReconcile(true);
      setDryReconcile(res);
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    } finally {
      setReconcileRunning(false);
    }
  };

  const handleApplyReconcile = async () => {
    if (!canApplyVocabReconcile(dryReconcile, reconcileConfirm)) return;
    try {
      setReconcileRunning(true);
      const res = await runVocabLinksReconcile(false);
      onNotify(`Đối soát từ vựng hoàn tất: tạo mới ${res.linksCreated} liên kết.`);
      setDryReconcile(null);
      setReconcileConfirm("");
      onContentChanged();
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    } finally {
      setReconcileRunning(false);
    }
  };

  const handleApproveSource = async (sourceType: string, sourceId: string, draftCount: number) => {
    if (!window.confirm(
      `Duyệt các câu DRAFT thuộc nguồn "${sourceId}" (hiện có ${draftCount} câu nháp)? ` +
      "Câu thiếu nội dung/đáp án/media, câu trùng hoặc phiên bản cũ sẽ không được duyệt và được liệt kê sau thao tác.",
    )) return;
    try {
      const res = await approveQuestionsBySource(sourceType, sourceId);
      setSourceApprovalResult({ sourceId, result: res });
      onNotify(
        `Duyệt nguồn ${sourceId}: ${res.successCount} thành công, ` +
        `${res.skippedCount} bỏ qua, ${res.failedCount} lỗi.`,
      );
      onContentChanged();
      await loadSources();
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    }
  };

  const handleRollbackBatch = async (batch: QuestionBankImportBatchDto) => {
    if (!window.confirm(
      `Rollback lô "${batch.fileName}"? Câu đã dùng trong đề hoặc đang khóa sẽ được giữ lại.`,
    )) return;
    try {
      const result = await rollbackQuestionBankImportBatch(batch.id);
      onNotify(
        `Rollback: xóa mềm ${result.deletedCount}, giữ ${result.skippedUsedCount} câu đã vào đề và ${result.skippedLockedCount} câu đang khóa.`,
      );
      onContentChanged();
      await loadSources();
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    }
  };

  return (
    <div className="space-y-5">
      <section className="rounded-2xl border border-slate-200 bg-white p-4 space-y-3">
        <div className="flex items-center justify-between gap-3">
          <div>
            <h3 className="font-bold text-slate-900">Các lô import</h3>
            <p className="text-xs text-slate-500">Chỉ rollback câu chưa được đưa vào đề và chưa bị khóa.</p>
          </div>
          <button type="button" onClick={() => void loadSources()}
            className="inline-flex items-center gap-1 rounded-lg border px-2.5 py-1.5 text-xs font-semibold hover:bg-slate-50">
            <RefreshCw className="h-3.5 w-3.5" /> Làm mới
          </button>
        </div>
        {importBatches.length === 0 ? (
          <p className="text-xs text-slate-500">Chưa có lô import đã commit.</p>
        ) : (
          <div className="divide-y divide-slate-100">
            {importBatches.map((batch) => (
              <div key={batch.id} className="flex flex-wrap items-center justify-between gap-3 py-2 text-xs">
                <div>
                  <p className="font-semibold text-slate-800">{batch.fileName}</p>
                  <p className="text-slate-500">
                    {batch.createdAt} · {batch.createdCount}/{batch.totalRows} câu tạo · {batch.status}
                  </p>
                </div>
                <button type="button" disabled={batch.status !== "COMMITTED"}
                  onClick={() => void handleRollbackBatch(batch)}
                  className="inline-flex items-center gap-1 rounded-lg border border-rose-200 px-2.5 py-1.5 font-semibold text-rose-700 hover:bg-rose-50 disabled:opacity-40">
                  <RotateCcw className="h-3.5 w-3.5" /> Rollback
                </button>
              </div>
            ))}
          </div>
        )}
      </section>
      {syncStatus && (
        <div className="grid grid-cols-2 lg:grid-cols-4 gap-3">
          {[
            ["Tổng câu", syncStatus.totalQuestions],
            ["Nguồn orphan", syncStatus.orphanedCount],
            ["Thiếu difficulty", syncStatus.missingDifficultyCount],
            ["Xung đột", syncStatus.conflictCount],
          ].map(([label, value]) => (
            <div key={String(label)} className="rounded-2xl border border-slate-200 bg-white p-3">
              <div className="text-[11px] text-slate-500">{label}</div>
              <div className="mt-1 text-lg font-bold text-slate-900">{value}</div>
            </div>
          ))}
        </div>
      )}
      {/* Sync controls */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4 text-xs">
        <div className="rounded-2xl border border-slate-200 bg-white p-4 space-y-3">
          <div className="flex items-center justify-between">
            <h3 className="font-bold text-slate-900">1. Tổng hợp câu hỏi từ nguồn</h3>
            <div className="flex items-center gap-2">
              <button
                type="button"
                disabled={backfillRunning}
                onClick={() => void handleDryRunBackfill()}
                className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl border border-slate-300 bg-white font-semibold hover:bg-slate-50 cursor-pointer"
              >
                <Play className="w-3.5 h-3.5" /> Chạy thử (Dry-run)
              </button>
              {backfillRunning && (
                <button
                  type="button"
                  onClick={() => {
                    stopRef.current = true;
                  }}
                  className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl bg-rose-600 text-white font-semibold cursor-pointer"
                >
                  <Square className="w-3.5 h-3.5" /> Dừng
                </button>
              )}
            </div>
          </div>

          {backfillProgress && <p className="text-blue-700 font-medium">{backfillProgress}</p>}

          {dryBackfill && (
            <div className="rounded-xl bg-slate-50 border border-slate-200 p-3 space-y-2">
              <p>
                Nguồn quét: <strong>{dryBackfill.totalSourcesScanned}</strong> · Câu hợp lệ:{" "}
                <strong>{dryBackfill.validQuestionsCount}</strong> · Nhóm stimulus:{" "}
                <strong>{dryBackfill.stimulusGroupsCount}</strong> · Trùng nội dung:{" "}
                <strong>{dryBackfill.duplicateContentCount}</strong>
              </p>
              {dryBackfill.note && <p className="text-amber-800">{dryBackfill.note}</p>}
              {dryBackfill.rejectedTotal > 0 && (
                <div className="rounded-lg border border-rose-200 bg-rose-50 p-2 text-rose-800">
                  <p className="font-semibold">
                    Câu bị loại: {dryBackfill.rejectedTotal}
                    {dryBackfill.rejectedTotal > dryBackfill.rejectedQuestions.length
                      ? ` (hiển thị ${dryBackfill.rejectedQuestions.length} đầu tiên)`
                      : ""}
                  </p>
                  <ul className="mt-1 max-h-36 space-y-1 overflow-auto">
                    {dryBackfill.rejectedQuestions.slice(0, 20).map((item, index) => (
                      <li key={`${item.sourceType}:${item.sourceId}:${item.sourceQuestionKey}:${index}`}>
                        {item.sourceType}/{item.sourceId}/{item.sourceQuestionKey ?? "?"}: {item.reason}
                      </li>
                    ))}
                  </ul>
                </div>
              )}
              <div className="flex items-center gap-2 pt-1">
                <input
                  type="text"
                  value={backfillConfirm}
                  onChange={(e) => setBackfillConfirm(e.target.value)}
                  placeholder={`Nhập ${dryBackfill.validQuestionsCount} để xác nhận`}
                  className="flex-1 rounded-xl border border-slate-200 bg-white px-3 py-1.5"
                />
                <button
                  type="button"
                  disabled={
                    backfillRunning || !canApplyQuestionBackfill(dryBackfill, backfillConfirm)
                  }
                  onClick={() => void handleApplyBackfill()}
                  className="px-3 py-1.5 rounded-xl bg-blue-600 text-white font-semibold disabled:opacity-40 cursor-pointer"
                >
                  Áp dụng đồng bộ
                </button>
              </div>
            </div>
          )}
        </div>

        <div className="rounded-2xl border border-slate-200 bg-white p-4 space-y-3">
          <div className="flex items-center justify-between">
            <h3 className="font-bold text-slate-900">2. Đối soát liên kết từ vựng</h3>
            <button
              type="button"
              disabled={reconcileRunning}
              onClick={() => void handleDryRunReconcile()}
              className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl border border-slate-300 bg-white font-semibold hover:bg-slate-50 cursor-pointer"
            >
              <RefreshCw className="w-3.5 h-3.5" /> Chạy thử (Dry-run)
            </button>
          </div>

          {dryReconcile && (
            <div className="rounded-xl bg-slate-50 border border-slate-200 p-3 space-y-2">
              <p>
                Câu quét: <strong>{dryReconcile.questionsScanned}</strong> · Từ vựng:{" "}
                <strong>{dryReconcile.vocabItemsScanned}</strong> · Khớp:{" "}
                <strong>{dryReconcile.matchedCount}</strong> · Đã có/đã gỡ:{" "}
                <strong>{dryReconcile.skippedAlreadyOrDeleted}</strong>
              </p>
              <div className="flex items-center gap-2 pt-1">
                <input
                  type="text"
                  value={reconcileConfirm}
                  onChange={(e) => setReconcileConfirm(e.target.value)}
                  placeholder={`Nhập ${dryReconcile.matchedCount} để xác nhận`}
                  className="flex-1 rounded-xl border border-slate-200 bg-white px-3 py-1.5"
                />
                <button
                  type="button"
                  disabled={
                    reconcileRunning || !canApplyVocabReconcile(dryReconcile, reconcileConfirm)
                  }
                  onClick={() => void handleApplyReconcile()}
                  className="px-3 py-1.5 rounded-xl bg-emerald-600 text-white font-semibold disabled:opacity-40 cursor-pointer"
                >
                  Áp dụng đối soát
                </button>
              </div>
            </div>
          )}
        </div>
      </div>

      {/* Sources table */}
      <div className="rounded-2xl border border-slate-200 bg-white overflow-x-auto">
        <table className="w-full text-left text-xs">
          <thead className="bg-slate-50 border-b border-slate-200 text-slate-600 font-semibold">
            <tr>
              <th className="p-3">Loại nguồn</th>
              <th className="p-3">Tiêu đề / ID nguồn</th>
              <th className="p-3">Tổng câu</th>
              <th className="p-3">Đã duyệt</th>
              <th className="p-3">Nháp</th>
              <th className="p-3">Mồ côi</th>
              <th className="p-3 text-right">Thao tác</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100">
            {loadingSources ? (
              <tr>
                <td colSpan={7} className="p-6 text-center text-slate-500">
                  Đang tải danh sách nguồn...
                </td>
              </tr>
            ) : sources.length === 0 ? (
              <tr>
                <td colSpan={7} className="p-6 text-center text-slate-500">
                  Chưa có nguồn dữ liệu nào.
                </td>
              </tr>
            ) : (
              sources.map((s) => (
                <tr key={`${s.sourceType}:${s.sourceId}`} className="hover:bg-slate-50/70">
                  <td className="p-3 font-mono text-[11px]">{s.sourceType}</td>
                  <td className="p-3">
                    <div className="font-semibold text-slate-900">{s.sourceTitle}</div>
                    <div className="font-mono text-[11px] text-slate-500">{s.sourceId}</div>
                  </td>
                  <td className="p-3 font-semibold">{s.totalQuestions}</td>
                  <td className="p-3 text-emerald-700 font-semibold">{s.approvedCount}</td>
                  <td className="p-3 text-amber-700 font-semibold">{s.draftCount}</td>
                  <td className="p-3 text-orange-700 font-semibold">{s.orphanedCount}</td>
                  <td className="p-3 text-right">
                    <button
                      type="button"
                      disabled={s.draftCount === 0}
                      onClick={() => void handleApproveSource(s.sourceType, s.sourceId, s.draftCount)}
                      className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg bg-emerald-600 text-white font-semibold hover:bg-emerald-700 disabled:opacity-40 cursor-pointer"
                    >
                      <CheckCircle2 className="w-3.5 h-3.5" /> Duyệt cả nguồn
                    </button>
                  </td>
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>
      {sourceApprovalResult && (
        <div className="rounded-xl border border-slate-200 bg-white px-4 py-3 text-xs space-y-2">
          <div className="flex items-center justify-between gap-2">
            <p className="font-bold text-slate-800">
              Kết quả duyệt nguồn {sourceApprovalResult.sourceId}:{" "}
              {sourceApprovalResult.result.successCount} thành công ·{" "}
              {sourceApprovalResult.result.skippedCount} bỏ qua ·{" "}
              {sourceApprovalResult.result.failedCount} lỗi
            </p>
            <button
              type="button"
              onClick={() => setSourceApprovalResult(null)}
              className="text-slate-500 hover:text-slate-800 cursor-pointer"
            >
              Đóng
            </button>
          </div>
          {sourceApprovalResult.result.items.some((item) => item.status !== "SUCCESS") && (
            <details>
              <summary className="cursor-pointer font-semibold text-rose-700">
                Xem toàn bộ câu bị bỏ qua hoặc lỗi
              </summary>
              <div className="mt-2 max-h-56 space-y-1 overflow-auto">
                {sourceApprovalResult.result.items
                  .filter((item) => item.status !== "SUCCESS")
                  .map((item) => (
                    <p key={`${item.id}-${item.status}`} className="text-rose-700">
                      #{item.id} ({item.status}): {item.reason}
                    </p>
                  ))}
              </div>
            </details>
          )}
        </div>
      )}
    </div>
  );
};

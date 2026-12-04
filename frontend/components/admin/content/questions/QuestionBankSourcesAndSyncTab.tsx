"use client";

import React, { useCallback, useEffect, useRef, useState } from "react";
import { CheckCircle2, Play, RefreshCw, Square } from "lucide-react";
import {
  approveQuestionsBySource,
  listAggregationSourcesV2,
  runAggregationBackfill,
  runVocabLinksReconcile,
  type AggregationSourceDto,
  type BackfillReportDto,
  type VocabReconcileReportDto,
} from "@/lib/api/question-bank-admin";
import { normalizeAdminApiError } from "@/lib/api/vocabulary-admin";
import {
  canApplyQuestionBackfill,
  canApplyVocabReconcile,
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
  const [loadingSources, setLoadingSources] = useState(true);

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
      const list = await listAggregationSourcesV2();
      setSources(list);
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

  const handleApproveSource = async (sourceType: string, sourceId: string) => {
    try {
      const res = await approveQuestionsBySource(sourceType, sourceId);
      onNotify(`Đã duyệt ${res.successCount} câu hỏi từ nguồn ${sourceId}.`);
      onContentChanged();
      await loadSources();
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    }
  };

  return (
    <div className="space-y-5">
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
                      onClick={() => void handleApproveSource(s.sourceType, s.sourceId)}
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
    </div>
  );
};

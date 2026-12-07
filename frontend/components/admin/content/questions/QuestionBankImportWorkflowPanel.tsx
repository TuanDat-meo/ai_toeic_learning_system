"use client";

import React, { useCallback, useEffect, useState } from "react";
import {
  AlertTriangle,
  CheckCircle2,
  FileSpreadsheet,
  FolderOpen,
  History,
  Play,
  RefreshCw,
  RotateCcw,
  Upload,
} from "lucide-react";
import {
  importQuestionBankFile,
  listQuestionBankImportBatches,
  rollbackQuestionBankImportBatch,
  type QuestionBankImportBatchDto,
  type QuestionBankImportReportDto,
} from "@/lib/api/question-bank-admin";

interface QuestionBankImportWorkflowPanelProps {
  refreshTrigger: number;
  onNotify: (message: string) => void;
  onContentChanged: () => void;
  onBatchCommitted?: (report: QuestionBankImportReportDto) => void;
}

export const QuestionBankImportWorkflowPanel: React.FC<QuestionBankImportWorkflowPanelProps> = ({
  refreshTrigger,
  onNotify,
  onContentChanged,
  onBatchCommitted,
}) => {
  const [file, setFile] = useState<File | null>(null);
  const [mediaRoot, setMediaRoot] = useState("");
  const [dryRunReport, setDryRunReport] = useState<QuestionBankImportReportDto | null>(null);
  const [commitReport, setCommitReport] = useState<QuestionBankImportReportDto | null>(null);
  const [isRunningDryRun, setIsRunningDryRun] = useState(false);
  const [isCommitting, setIsCommitting] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const [batches, setBatches] = useState<QuestionBankImportBatchDto[]>([]);
  const [loadingBatches, setLoadingBatches] = useState(true);
  const [confirmRollbackBatch, setConfirmRollbackBatch] = useState<QuestionBankImportBatchDto | null>(null);
  const [rollingBackId, setRollingBackId] = useState<string | null>(null);

  const loadBatches = useCallback(async () => {
    setLoadingBatches(true);
    try {
      const list = await listQuestionBankImportBatches();
      setBatches(list);
    } catch (err) {
      onNotify(err instanceof Error ? err.message : "Không thể tải danh sách lô import.");
    } finally {
      setLoadingBatches(false);
    }
  }, [onNotify]);

  useEffect(() => {
    void loadBatches();
  }, [loadBatches, refreshTrigger]);

  const handleFileChange = (nextFile: File | null) => {
    setFile(nextFile);
    setDryRunReport(null);
    setCommitReport(null);
    setErrorMsg(null);
  };

  const handleDryRun = async () => {
    if (!file) {
      setErrorMsg("Vui lòng chọn file JSON, CSV hoặc XLSX trước khi kiểm tra.");
      return;
    }
    setIsRunningDryRun(true);
    setErrorMsg(null);
    setCommitReport(null);
    try {
      const report = await importQuestionBankFile(file, true, mediaRoot.trim() || undefined);
      setDryRunReport(report);
      onNotify(`Dry-run hoàn tất: ${report.newCount} câu mới, ${report.errorCount} lỗi.`);
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : "Không thể chạy kiểm tra file import.");
    } finally {
      setIsRunningDryRun(false);
    }
  };

  const handleCommit = async () => {
    if (!file) return;
    setIsCommitting(true);
    setErrorMsg(null);
    try {
      const report = await importQuestionBankFile(file, false, mediaRoot.trim() || undefined);
      setCommitReport(report);
      onNotify(`Import thành công: đã tạo ${report.importedCount} câu hỏi mới (ở trạng thái Nháp).`);
      onContentChanged();
      onBatchCommitted?.(report);
      await loadBatches();
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : "Không thể ghi dữ liệu import.");
    } finally {
      setIsCommitting(false);
    }
  };

  const handleConfirmRollback = async () => {
    if (!confirmRollbackBatch) return;
    setRollingBackId(confirmRollbackBatch.id);
    try {
      const res = await rollbackQuestionBankImportBatch(confirmRollbackBatch.id);
      onNotify(
        `Đã rollback lô ${confirmRollbackBatch.fileName}: xóa mềm ${res.deletedCount} câu, giữ lại ${res.skippedUsedCount} câu đang dùng trong đề và ${res.skippedLockedCount} câu bị khóa.`,
      );
      setConfirmRollbackBatch(null);
      onContentChanged();
      await loadBatches();
    } catch (err) {
      onNotify(err instanceof Error ? err.message : "Không thể rollback lô import.");
    } finally {
      setRollingBackId(null);
    }
  };

  const activeReport = commitReport || dryRunReport;

  return (
    <div className="space-y-6">
      {/* Step-by-step Import Card */}
      <section className="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm">
        <div className="flex flex-wrap items-start justify-between gap-4 border-b border-slate-100 pb-4">
          <div>
            <h2 className="flex items-center gap-2 text-base font-bold text-slate-900">
              <FileSpreadsheet className="h-5 w-5 text-indigo-600" />
              Import câu hỏi theo lô (Dry-run → Xác nhận → Rollback)
            </h2>
            <p className="mt-1 text-xs text-slate-600">
              Hỗ trợ JSON, CSV, XLSX theo lược đồ chuẩn. Mọi câu import mới sẽ vào trạng thái{" "}
              <span className="font-semibold text-amber-700">DRAFT</span> để kiểm duyệt trước khi xuất bản.
            </p>
          </div>
          <div className="flex items-center gap-2 text-xs text-slate-500">
            <span className={`rounded-full px-2.5 py-1 font-semibold ${file ? "bg-indigo-100 text-indigo-700" : "bg-slate-100 text-slate-600"}`}>
              1. Chọn file
            </span>
            <span>→</span>
            <span className={`rounded-full px-2.5 py-1 font-semibold ${dryRunReport ? "bg-indigo-100 text-indigo-700" : "bg-slate-100 text-slate-600"}`}>
              2. Dry-run
            </span>
            <span>→</span>
            <span className={`rounded-full px-2.5 py-1 font-semibold ${commitReport ? "bg-emerald-100 text-emerald-700" : "bg-slate-100 text-slate-600"}`}>
              3. Commit
            </span>
          </div>
        </div>

        <div className="mt-4 grid gap-4 md:grid-cols-2">
          <div>
            <label htmlFor="qb-import-file" className="block text-xs font-semibold text-slate-700">
              Tệp dữ liệu (JSON / CSV / XLSX) <span className="text-rose-600">*</span>
            </label>
            <input
              id="qb-import-file"
              type="file"
              accept=".json,.csv,.xlsx"
              onChange={(e) => handleFileChange(e.target.files?.[0] ?? null)}
              className="mt-1.5 block w-full rounded-xl border border-slate-300 bg-slate-50 px-3 py-2 text-xs text-slate-700 file:mr-3 file:rounded-lg file:border-0 file:bg-indigo-600 file:px-3 file:py-1.5 file:text-xs file:font-semibold file:text-white hover:file:bg-indigo-700"
            />
            {file && (
              <p className="mt-1 text-xs text-slate-500">
                Đã chọn: <span className="font-semibold text-slate-800">{file.name}</span> ({Math.round(file.size / 1024)} KB)
              </p>
            )}
          </div>

          <div>
            <label htmlFor="qb-import-media-root" className="flex items-center gap-1.5 text-xs font-semibold text-slate-700">
              <FolderOpen className="h-3.5 w-3.5 text-slate-500" />
              Thư mục media gốc (mediaRoot, tùy chọn)
            </label>
            <input
              id="qb-import-media-root"
              type="text"
              value={mediaRoot}
              onChange={(e) => setMediaRoot(e.target.value)}
              placeholder="Ví dụ: D:\Media\ETS_2022 (để trống nếu dùng URL)"
              className="mt-1.5 w-full rounded-xl border border-slate-300 px-3 py-2 text-xs text-slate-800 outline-none focus:border-indigo-500 focus:ring-2 focus:ring-indigo-100"
            />
            <p className="mt-1 text-[11px] text-slate-500">
              Dùng để đối chiếu <code>audioFile</code> / <code>imageFile</code> cục bộ và chống trùng media theo SHA-256.
            </p>
          </div>
        </div>

        {errorMsg && (
          <div role="alert" className="mt-4 flex items-center gap-2 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-xs font-medium text-rose-800">
            <AlertTriangle className="h-4 w-4 shrink-0 text-rose-600" />
            <span>{errorMsg}</span>
          </div>
        )}

        <div className="mt-4 flex flex-wrap items-center gap-3">
          <button
            type="button"
            disabled={!file || isRunningDryRun || isCommitting}
            onClick={() => void handleDryRun()}
            className="inline-flex items-center gap-2 rounded-xl border border-indigo-300 bg-indigo-50 px-4 py-2 text-xs font-semibold text-indigo-800 transition hover:bg-indigo-100 disabled:cursor-not-allowed disabled:opacity-50"
          >
            <Play className="h-3.5 w-3.5" />
            {isRunningDryRun ? "Đang kiểm tra..." : "1. Chạy Dry-run (Kiểm tra trước)"}
          </button>

          <button
            type="button"
            disabled={!file || !dryRunReport || isCommitting || isRunningDryRun}
            onClick={() => void handleCommit()}
            className="inline-flex items-center gap-2 rounded-xl bg-indigo-600 px-4 py-2 text-xs font-semibold text-white shadow-sm transition hover:bg-indigo-700 disabled:cursor-not-allowed disabled:opacity-50"
          >
            <Upload className="h-3.5 w-3.5" />
            {isCommitting ? "Đang ghi dữ liệu..." : "2. Xác nhận Commit Import"}
          </button>
        </div>

        {/* Report Summary */}
        {activeReport && (
          <div className="mt-5 space-y-4 rounded-2xl border border-slate-200 bg-slate-50 p-4">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h3 className="flex items-center gap-2 text-sm font-bold text-slate-900">
                <CheckCircle2 className={`h-4 w-4 ${activeReport.dryRun ? "text-indigo-600" : "text-emerald-600"}`} />
                {activeReport.dryRun ? "Kết quả Dry-run (Chưa ghi DB)" : `Kết quả Commit (Batch ${activeReport.batchId.slice(0, 8)}…)`}
              </h3>
              <span className="text-xs text-slate-500">
                Media mới: <strong>{activeReport.mediaAssetsCreated}</strong> · Tái sử dụng: <strong>{activeReport.mediaAssetsReused}</strong>
              </span>
            </div>

            <div className="grid grid-cols-2 gap-2 sm:grid-cols-5">
              <div className="rounded-xl border border-slate-200 bg-white p-3">
                <div className="text-[11px] font-medium text-slate-500">Tổng dòng</div>
                <div className="mt-0.5 text-lg font-bold text-slate-900">{activeReport.totalRows}</div>
              </div>
              <div className="rounded-xl border border-emerald-200 bg-emerald-50/70 p-3">
                <div className="text-[11px] font-medium text-emerald-700">
                  {activeReport.dryRun ? "Hợp lệ mới" : "Đã tạo mới"}
                </div>
                <div className="mt-0.5 text-lg font-bold text-emerald-800">
                  {activeReport.dryRun ? activeReport.newCount : activeReport.importedCount}
                </div>
              </div>
              <div className="rounded-xl border border-slate-200 bg-white p-3">
                <div className="text-[11px] font-medium text-slate-500">Trùng lặp</div>
                <div className="mt-0.5 text-lg font-bold text-slate-700">{activeReport.duplicateCount}</div>
              </div>
              <div className="rounded-xl border border-amber-200 bg-amber-50/70 p-3">
                <div className="text-[11px] font-medium text-amber-700">Xung đột</div>
                <div className="mt-0.5 text-lg font-bold text-amber-800">{activeReport.conflictCount}</div>
              </div>
              <div className="rounded-xl border border-rose-200 bg-rose-50/70 p-3">
                <div className="text-[11px] font-medium text-rose-700">Lỗi</div>
                <div className="mt-0.5 text-lg font-bold text-rose-800">{activeReport.errorCount}</div>
              </div>
            </div>

            {activeReport.errors && activeReport.errors.length > 0 && (
              <div className="overflow-hidden rounded-xl border border-rose-200 bg-white">
                <div className="border-b border-rose-100 bg-rose-50 px-3 py-2 text-xs font-semibold text-rose-800">
                  Chi tiết lỗi theo dòng ({activeReport.errors.length})
                </div>
                <div className="max-h-56 overflow-auto">
                  <table className="w-full text-left text-xs">
                    <thead className="bg-slate-50 text-[11px] uppercase text-slate-500">
                      <tr>
                        <th className="px-3 py-2">Dòng</th>
                        <th className="px-3 py-2">Khóa câu hỏi</th>
                        <th className="px-3 py-2">Lý do</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-100">
                      {activeReport.errors.map((err, idx) => (
                        <tr key={`${err.rowNumber}-${err.sourceQuestionKey}-${idx}`}>
                          <td className="px-3 py-2 font-mono text-slate-700">#{err.rowNumber}</td>
                          <td className="px-3 py-2 font-mono text-slate-700">{err.sourceQuestionKey || "—"}</td>
                          <td className="px-3 py-2 text-rose-700">{err.reason}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </div>
            )}
          </div>
        )}
      </section>

      {/* Batch History & Rollback */}
      <section className="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm">
        <div className="flex items-center justify-between gap-2 pb-4">
          <div>
            <h3 className="flex items-center gap-2 text-sm font-bold text-slate-900">
              <History className="h-4 w-4 text-indigo-600" />
              Lịch sử các lô Import & Rollback
            </h3>
            <p className="mt-0.5 text-xs text-slate-500">
              Rollback sẽ xóa mềm các câu được tạo từ lô đó nếu chưa bị khóa và chưa gắn vào đề thi.
            </p>
          </div>
          <button
            type="button"
            onClick={() => void loadBatches()}
            className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200 px-3 py-1.5 text-xs font-semibold text-slate-700 hover:bg-slate-50"
          >
            <RefreshCw className={`h-3.5 w-3.5 ${loadingBatches ? "animate-spin" : ""}`} />
            Làm mới
          </button>
        </div>

        {loadingBatches ? (
          <div className="py-8 text-center text-xs text-slate-500">Đang tải lịch sử lô import...</div>
        ) : batches.length === 0 ? (
          <div className="rounded-xl border border-dashed border-slate-200 py-8 text-center text-xs text-slate-500">
            Chưa có lô import nào được ghi nhận.
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead className="border-b border-slate-200 bg-slate-50 text-[11px] uppercase text-slate-500">
                <tr>
                  <th className="px-3 py-2.5">Tệp tin</th>
                  <th className="px-3 py-2.5">Trạng thái</th>
                  <th className="px-3 py-2.5 text-right">Tổng</th>
                  <th className="px-3 py-2.5 text-right">Tạo mới</th>
                  <th className="px-3 py-2.5 text-right">Trùng</th>
                  <th className="px-3 py-2.5 text-right">Lỗi</th>
                  <th className="px-3 py-2.5">Thời gian</th>
                  <th className="px-3 py-2.5 text-right">Thao tác</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {batches.map((b) => (
                  <tr key={b.id} className="hover:bg-slate-50/70">
                    <td className="px-3 py-2.5 font-medium text-slate-900">{b.fileName}</td>
                    <td className="px-3 py-2.5">
                      <span
                        className={`inline-flex rounded-full px-2 py-0.5 text-[11px] font-semibold ${
                          b.status === "COMMITTED"
                            ? "bg-emerald-100 text-emerald-800"
                            : b.status === "ROLLED_BACK"
                              ? "bg-slate-200 text-slate-700"
                              : "bg-amber-100 text-amber-800"
                        }`}
                      >
                        {b.status}
                      </span>
                    </td>
                    <td className="px-3 py-2.5 text-right font-mono">{b.totalRows}</td>
                    <td className="px-3 py-2.5 text-right font-mono text-emerald-700">{b.createdCount}</td>
                    <td className="px-3 py-2.5 text-right font-mono text-slate-600">{b.duplicateCount}</td>
                    <td className="px-3 py-2.5 text-right font-mono text-rose-600">{b.errorCount}</td>
                    <td className="px-3 py-2.5 text-slate-500">{b.createdAt?.slice(0, 19).replace("T", " ")}</td>
                    <td className="px-3 py-2.5 text-right">
                      {b.status === "COMMITTED" ? (
                        <button
                          type="button"
                          onClick={() => setConfirmRollbackBatch(b)}
                          className="inline-flex items-center gap-1 rounded-lg border border-rose-200 bg-rose-50 px-2.5 py-1 text-[11px] font-semibold text-rose-700 hover:bg-rose-100"
                        >
                          <RotateCcw className="h-3 w-3" />
                          Rollback
                        </button>
                      ) : (
                        <span className="text-[11px] text-slate-400">—</span>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {/* Rollback Confirmation Dialog */}
      {confirmRollbackBatch && (
        <div
          role="dialog"
          aria-modal="true"
          aria-labelledby="rollback-dialog-title"
          className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/50 p-4"
        >
          <div className="w-full max-w-md rounded-2xl border border-slate-200 bg-white p-5 shadow-xl">
            <h4 id="rollback-dialog-title" className="text-base font-bold text-slate-900">
              Xác nhận Rollback lô import?
            </h4>
            <p className="mt-2 text-xs leading-relaxed text-slate-600">
              Lô <strong>{confirmRollbackBatch.fileName}</strong> đã tạo{" "}
              <strong>{confirmRollbackBatch.createdCount}</strong> câu hỏi. Thao tác rollback sẽ xóa mềm các câu
              chưa khóa; các câu đã đưa vào đề thi hoặc đang khóa sẽ được giữ nguyên.
            </p>
            <div className="mt-5 flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setConfirmRollbackBatch(null)}
                disabled={rollingBackId !== null}
                className="rounded-xl border border-slate-200 px-4 py-2 text-xs font-semibold text-slate-700 hover:bg-slate-50"
              >
                Hủy
              </button>
              <button
                type="button"
                onClick={() => void handleConfirmRollback()}
                disabled={rollingBackId !== null}
                className="rounded-xl bg-rose-600 px-4 py-2 text-xs font-semibold text-white hover:bg-rose-700 disabled:opacity-50"
              >
                {rollingBackId ? "Đang rollback..." : "Xác nhận Rollback"}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};

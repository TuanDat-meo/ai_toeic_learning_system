"use client";

import React, { useCallback, useEffect, useState } from "react";
import { AlertTriangle, Check, ChevronLeft, ChevronRight, Eye, Lock, Merge } from "lucide-react";
import {
  getQuestionBankConflict,
  listQuestionBankConflicts,
  reevaluateQuestionBankConflicts,
  resolveQuestionBankConflict,
  rollbackConflictReevaluation,
  type ConflictReevaluationResultDto,
  type QuestionBankConflictDetailDto,
  type QuestionBankConflictItemDto,
} from "@/lib/api/question-bank-admin";
import { normalizeAdminApiError } from "@/lib/api/vocabulary-admin";

interface Props {
  refreshTrigger: number;
  onNotify: (message: string) => void;
  onContentChanged: () => void;
}

function optionsOf(raw: string): Array<[string, string]> {
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) return [];
    return Object.entries(parsed as Record<string, unknown>)
      .filter((entry): entry is [string, string] => typeof entry[1] === "string");
  } catch {
    return [];
  }
}

export const QuestionBankConflictsTab: React.FC<Props> = ({
  refreshTrigger,
  onNotify,
  onContentChanged,
}) => {
  const [items, setItems] = useState<QuestionBankConflictItemDto[]>([]);
  const [detail, setDetail] = useState<QuestionBankConflictDetailDto | null>(null);
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [selectedCanonical, setSelectedCanonical] = useState<number | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [reevalPreview, setReevalPreview] = useState<ConflictReevaluationResultDto | null>(null);
  const [lastBatchId, setLastBatchId] = useState<string | null>(null);

  const load = useCallback(async () => {
    try {
      setLoading(true);
      const result = await listQuestionBankConflicts({ status: "OPEN", page, size: 10 });
      setItems(result.items);
      setTotalPages(result.totalPages);
      if (detail && !result.items.some((item) => item.id === detail.id)) setDetail(null);
    } catch (error) {
      onNotify(normalizeAdminApiError(error).message);
    } finally {
      setLoading(false);
    }
  }, [detail, onNotify, page]);

  useEffect(() => {
    void load();
  }, [load, refreshTrigger]);

  useEffect(() => {
    if (!detail) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape" && !busy) setDetail(null);
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [detail, busy]);

  const openDetail = async (item: QuestionBankConflictItemDto) => {
    try {
      setDetail(await getQuestionBankConflict(item.id));
      setSelectedCanonical(item.questionIdA);
    } catch (error) {
      onNotify(normalizeAdminApiError(error).message);
    }
  };

  const resolve = async (action: "MERGE" | "KEEP_BOTH" | "IGNORE") => {
    if (!detail) return;
    if (action === "MERGE" && (detail.questionA.locked || detail.questionB.locked)) {
      onNotify("Không thể gộp vì một trong hai câu đang bị khóa.");
      return;
    }
    const confirmation = action === "MERGE"
      ? `Gộp hai câu vào câu #${selectedCanonical}? Các nguồn và liên kết từ vựng sẽ chuyển sang câu canonical.`
      : action === "KEEP_BOTH"
        ? "Giữ cả hai câu và đóng conflict này?"
        : "Bỏ qua conflict này?";
    if (!window.confirm(confirmation)) return;
    try {
      setBusy(true);
      await resolveQuestionBankConflict(detail.id, {
        action,
        ...(action === "MERGE" ? { canonicalQuestionId: selectedCanonical ?? detail.questionA.id } : {}),
      });
      setDetail(null);
      onNotify(action === "MERGE" ? "Đã gộp conflict." : "Đã lưu quyết định conflict.");
      onContentChanged();
      await load();
    } catch (error) {
      onNotify(normalizeAdminApiError(error).message);
    } finally {
      setBusy(false);
    }
  };

  const compareQuestion = (question: QuestionBankConflictDetailDto["questionA"]) => (
    <article className="min-w-0 rounded-xl border border-slate-200 bg-white p-4">
      <label className="mb-3 flex cursor-pointer items-center gap-2 font-semibold text-slate-900">
        <input
          type="radio"
          name="conflict-canonical"
          checked={selectedCanonical === question.id}
          onChange={() => setSelectedCanonical(question.id)}
        />
        Canonical #{question.id}
      </label>
      <div className="mb-2 flex flex-wrap items-center gap-2 text-[11px]">
        <span className="rounded bg-slate-100 px-2 py-1 font-semibold">{question.part}</span>
        <span>{question.origin ?? "—"} · {question.approvalStatus}</span>
        {question.locked && <span className="inline-flex items-center gap-1 text-rose-700"><Lock className="h-3 w-3" /> Đang khóa</span>}
      </div>
      <p className="mb-3 font-medium text-slate-900">{question.questionText}</p>
      <ul className="space-y-1 text-xs text-slate-700">
        {optionsOf(question.optionsJson).map(([key, value]) => (
          <li key={key} className={question.correctAnswer === key ? "font-bold text-emerald-700" : ""}>
            {key}. {value}{question.correctAnswer === key ? " ✓" : ""}
          </li>
        ))}
      </ul>
      <p className="mt-3 text-xs text-slate-600">Đáp án: <strong>{question.correctAnswer}</strong></p>
      {question.explanation && <p className="mt-2 text-xs text-slate-500">{question.explanation}</p>}
      <div className="mt-3 border-t border-slate-100 pt-2">
        <p className="mb-1 font-semibold text-slate-600">Nguồn</p>
        {question.sources.map((source) => (
          <p key={`${source.sourceType}:${source.sourceId}:${source.sourceQuestionKey}`} className="break-all text-[11px] text-slate-500">
            {source.sourceType} · {source.sourceId} · {source.sourceQuestionKey}
          </p>
        ))}
        <p className="mt-2 font-semibold text-slate-600">Từ vựng liên kết</p>
        <p className="text-[11px] text-slate-500">
          {question.vocabularyLinks.map((link) => link.word).join(", ") || "Chưa có liên kết"}
        </p>
      </div>
    </article>
  );

  const runReevaluate = async (dryRun: boolean) => {
    try {
      setBusy(true);
      const res = await reevaluateQuestionBankConflicts(dryRun);
      setReevalPreview(res);
      if (!dryRun) {
        setLastBatchId(res.batchId);
        onNotify(`Đã đóng ${res.dismissedCount} conflict giả (lô ${res.batchId}), giữ lại ${res.keptCount} conflict thật.`);
        onContentChanged();
        await load();
      }
    } catch (error) {
      onNotify(normalizeAdminApiError(error).message);
    } finally {
      setBusy(false);
    }
  };

  const runRollback = async () => {
    if (!lastBatchId) return;
    try {
      setBusy(true);
      const res = await rollbackConflictReevaluation(lastBatchId);
      setLastBatchId(null);
      setReevalPreview(null);
      onNotify(res.message);
      onContentChanged();
      await load();
    } catch (error) {
      onNotify(normalizeAdminApiError(error).message);
    } finally {
      setBusy(false);
    }
  };

  if (loading) return <div className="rounded-2xl border border-slate-200 bg-white p-8 text-center text-xs text-slate-500">Đang tải conflict...</div>;

  return (
    <div className="space-y-4 text-xs">
      <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-amber-200 bg-amber-50 p-3 text-amber-900">
        <div>
          <AlertTriangle className="mr-2 inline h-4 w-4" />
          Conflict là câu cùng stem nhưng khác options hoặc đáp án. Đồng bộ sẽ không tự ghi đè hay gộp.
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            disabled={busy}
            onClick={() => void runReevaluate(true)}
            className="rounded-lg border border-amber-300 bg-white px-3 py-1.5 font-semibold text-amber-900 hover:bg-amber-100 disabled:opacity-50"
          >
            Quét lại conflict giả (Dry-run)
          </button>
          {lastBatchId && (
            <button
              type="button"
              disabled={busy}
              onClick={() => void runRollback()}
              className="rounded-lg border border-slate-300 bg-white px-3 py-1.5 font-semibold text-slate-700 hover:bg-slate-50 disabled:opacity-50"
            >
              Hoàn tác lô {lastBatchId}
            </button>
          )}
        </div>
      </div>
      {reevalPreview && reevalPreview.dryRun && (
        <div className="rounded-xl border border-indigo-200 bg-indigo-50 p-3 text-indigo-950">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <p className="font-semibold">
              Kết quả Dry-run: quét {reevalPreview.scannedCount} cặp · Sẽ đóng {reevalPreview.dismissedCount} conflict giả · Giữ lại {reevalPreview.keptCount} conflict thật.
            </p>
            <div className="flex items-center gap-2">
              {reevalPreview.dismissedCount > 0 && (
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => {
                    if (window.confirm(`Xác nhận đóng ${reevalPreview.dismissedCount} conflict giả (trạng thái AUTO_DISMISSED, có thể hoàn tác)?`)) {
                      void runReevaluate(false);
                    }
                  }}
                  className="rounded-lg bg-indigo-600 px-3 py-1.5 font-semibold text-white hover:bg-indigo-700 disabled:opacity-50"
                >
                  Xác nhận đóng {reevalPreview.dismissedCount} cặp
                </button>
              )}
              <button
                type="button"
                onClick={() => setReevalPreview(null)}
                className="rounded-lg border border-indigo-200 bg-white px-2.5 py-1.5 font-semibold text-indigo-700"
              >
                Đóng
              </button>
            </div>
          </div>
          {reevalPreview.candidates.length > 0 && (
            <div className="mt-2 max-h-36 overflow-y-auto rounded-lg border border-indigo-100 bg-white p-2 text-[11px] text-slate-700">
              {reevalPreview.candidates.slice(0, 15).map((c) => (
                <p key={c.conflictId}>
                  #{c.conflictId} ({c.part}): Câu #{c.questionIdA} × #{c.questionIdB} → <strong>{c.reason}</strong>
                </p>
              ))}
              {reevalPreview.candidates.length > 15 && (
                <p className="mt-1 italic text-slate-500">... và {reevalPreview.candidates.length - 15} cặp khác.</p>
              )}
            </div>
          )}
        </div>
      )}
      {items.length === 0 ? (
        <div className="rounded-2xl border border-slate-200 bg-white p-8 text-center text-slate-500">Không có conflict đang chờ xử lý.</div>
      ) : (
        <div className="grid gap-3 lg:grid-cols-[minmax(0,0.8fr)_minmax(0,1.2fr)]">
          <div className="space-y-2">
            {items.map((item) => (
              <button
                type="button"
                key={item.id}
                onClick={() => void openDetail(item)}
                className={`w-full rounded-xl border p-3 text-left hover:border-amber-400 ${detail?.id === item.id ? "border-amber-400 bg-amber-50" : "border-slate-200 bg-white"}`}
              >
                <span className="flex items-center justify-between gap-2 font-semibold text-slate-900">
                  <span>{item.part} · #{item.questionIdA} / #{item.questionIdB}</span>
                  <Eye className="h-3.5 w-3.5" />
                </span>
                <span className="mt-1 block line-clamp-2 text-slate-600">{item.stem}</span>
                {(item.questionALocked || item.questionBLocked) && <span className="mt-1 inline-flex items-center gap-1 text-rose-700"><Lock className="h-3 w-3" /> Có câu bị khóa</span>}
              </button>
            ))}
            <div className="flex items-center justify-between rounded-xl border border-slate-200 bg-white p-2">
              <button type="button" disabled={page === 0} onClick={() => setPage((value) => Math.max(0, value - 1))} className="rounded p-1 disabled:opacity-40"><ChevronLeft className="h-4 w-4" /></button>
              <span>Trang {page + 1} / {Math.max(1, totalPages)}</span>
              <button type="button" disabled={page + 1 >= totalPages} onClick={() => setPage((value) => value + 1)} className="rounded p-1 disabled:opacity-40"><ChevronRight className="h-4 w-4" /></button>
            </div>
          </div>
          {detail ? (
            <section className="space-y-3">
              <div className="grid gap-3 md:grid-cols-2">
                {compareQuestion(detail.questionA)}
                {compareQuestion(detail.questionB)}
              </div>
              <div className="flex flex-wrap justify-end gap-2 rounded-xl border border-slate-200 bg-white p-3">
                <button type="button" disabled={busy || detail.questionA.locked || detail.questionB.locked} onClick={() => void resolve("MERGE")} className="inline-flex items-center gap-1 rounded-lg bg-indigo-600 px-3 py-2 font-semibold text-white disabled:opacity-40">
                  <Merge className="h-3.5 w-3.5" /> Gộp vào câu đã chọn
                </button>
                <button type="button" disabled={busy} onClick={() => void resolve("KEEP_BOTH")} className="inline-flex items-center gap-1 rounded-lg border border-slate-300 px-3 py-2 font-semibold text-slate-700 disabled:opacity-40">
                  <Check className="h-3.5 w-3.5" /> Giữ cả hai
                </button>
                <button type="button" disabled={busy} onClick={() => void resolve("IGNORE")} className="rounded-lg border border-slate-300 px-3 py-2 font-semibold text-slate-700 disabled:opacity-40">
                  Bỏ qua
                </button>
              </div>
            </section>
          ) : (
            <div className="rounded-xl border border-dashed border-slate-300 bg-white p-8 text-center text-slate-500">Chọn conflict để so sánh hai câu.</div>
          )}
        </div>
      )}
    </div>
  );
};

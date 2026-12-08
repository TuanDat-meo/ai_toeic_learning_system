"use client";

import React, { useCallback, useEffect, useState } from "react";
import { AlertTriangle, ChevronLeft, ChevronRight, Eye, Lock } from "lucide-react";
import {
  getQuestionBankConflictCluster,
  listQuestionBankConflictClusters,
  reevaluateQuestionBankConflicts,
  resolveQuestionBankConflictCluster,
  rollbackConflictReevaluation,
  type QuestionBankConflictClusterDetailDto,
  type QuestionBankConflictClusterDto,
  type ConflictReevaluationResultDto,
  type QuestionBankConflictQuestionDto,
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
  const [items, setItems] = useState<QuestionBankConflictClusterDto[]>([]);
  const [detail, setDetail] = useState<QuestionBankConflictClusterDetailDto | null>(null);
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [selectedCanonical, setSelectedCanonical] = useState<number | null>(null);
  const [memberActions, setMemberActions] = useState<Record<number, "MERGE" | "KEEP_SEPARATE" | "ARCHIVE" | "REJECT">>({});
  const [confirmedCorrectAnswer, setConfirmedCorrectAnswer] = useState("");
  const [resolutionNote, setResolutionNote] = useState("");
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [reevalPreview, setReevalPreview] = useState<ConflictReevaluationResultDto | null>(null);
  const [lastBatchId, setLastBatchId] = useState<string | null>(null);

  const load = useCallback(async () => {
    try {
      setLoading(true);
      const result = await listQuestionBankConflictClusters({ page, size: 10 });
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

  const openDetail = async (item: QuestionBankConflictClusterDto) => {
    try {
      const result = await getQuestionBankConflictCluster(item.id);
      setDetail(result);
      const canonical = result.suggestedCanonicalQuestionId ?? result.questions[0]?.id ?? null;
      setSelectedCanonical(canonical);
      setMemberActions(Object.fromEntries(
        result.questions.filter((question) => question.id !== canonical)
          .map((question) => [question.id, "KEEP_SEPARATE" as const]),
      ));
      setConfirmedCorrectAnswer("");
      setResolutionNote("");
    } catch (error) {
      onNotify(normalizeAdminApiError(error).message);
    }
  };

  const resolve = async () => {
    if (!detail || selectedCanonical === null) return;
    const decisions = detail.questions
      .filter((question) => question.id !== selectedCanonical)
      .map((question) => ({
        questionId: question.id,
        action: memberActions[question.id] ?? "KEEP_SEPARATE",
      }));
    const hasAnswerMismatch = new Set(detail.questions.map((question) => question.correctAnswer)).size > 1;
    const needsAnswerConfirmation = hasAnswerMismatch
      && decisions.some((decision) => decision.action === "MERGE");
    if (!resolutionNote.trim()) {
      onNotify("Hãy ghi lý do xử lý cluster để lưu audit.");
      return;
    }
    if (needsAnswerConfirmation && (!confirmedCorrectAnswer || !resolutionNote.trim())) {
      onNotify("Cluster khác đáp án: cần xác nhận đáp án đúng và ghi lý do.");
      return;
    }
    const confirmation = [
      `Xử lý toàn bộ cluster #${detail.id}?`,
      `Canonical: #${selectedCanonical}.`,
      `Gộp: ${decisions.filter((decision) => decision.action === "MERGE").length};`,
      `lưu trữ: ${decisions.filter((decision) => decision.action === "ARCHIVE").length};`,
      `từ chối: ${decisions.filter((decision) => decision.action === "REJECT").length};`,
      `giữ riêng: ${decisions.filter((decision) => decision.action === "KEEP_SEPARATE").length}.`,
      "Lịch sử làm bài không bị chuyển hoặc xóa.",
    ].join(" ");
    if (!window.confirm(confirmation)) return;
    try {
      setBusy(true);
      const result = await resolveQuestionBankConflictCluster(detail.id, {
        canonicalQuestionId: selectedCanonical,
        decisions,
        note: resolutionNote.trim() || undefined,
        confirmedCorrectAnswer: confirmedCorrectAnswer || undefined,
      });
      setDetail(null);
      onNotify(`${result.message} Đã gộp ${result.mergedCount}, lưu trữ ${result.archivedCount}, từ chối ${result.rejectedCount}, giữ riêng ${result.keptSeparateCount}.`);
      onContentChanged();
      await load();
    } catch (error) {
      onNotify(normalizeAdminApiError(error).message);
    } finally {
      setBusy(false);
    }
  };

  const compareQuestion = (question: QuestionBankConflictQuestionDto) => (
    <article className="min-w-0 rounded-xl border border-slate-200 bg-white p-4">
      <label className="mb-3 flex cursor-pointer items-center gap-2 font-semibold text-slate-900">
        <input
          type="radio"
          name={`cluster-${detail?.id}-canonical`}
          checked={selectedCanonical === question.id}
          onChange={() => {
            setSelectedCanonical(question.id);
            setConfirmedCorrectAnswer("");
            setMemberActions((current) => ({
              ...current,
              [selectedCanonical ?? question.id]: current[selectedCanonical ?? question.id] ?? "KEEP_SEPARATE",
            }));
          }}
        />
        Canonical #{question.id}
      </label>
      <div className="mb-2 flex flex-wrap items-center gap-2 text-[11px]">
        <span className="rounded bg-slate-100 px-2 py-1 font-semibold">{question.part}</span>
        <span>{question.origin ?? "—"} · {question.status} · {question.approvalStatus}</span>
        {question.locked && <span className="inline-flex items-center gap-1 text-rose-700"><Lock className="h-3 w-3" /> Đang khóa</span>}
      </div>
      <p className={`mb-3 rounded px-1 font-medium text-slate-900 ${
        detail?.questions.some((other) => other.id !== question.id && other.questionText !== question.questionText)
          ? "bg-amber-50"
          : ""
      }`}>{question.questionText}</p>
      <ul className="space-y-1 text-xs text-slate-700">
        {optionsOf(question.optionsJson).map(([key, value]) => {
          const optionDiffers = detail?.questions.some((other) => other.id !== question.id
            && optionsOf(other.optionsJson).find(([otherKey]) => otherKey === key)?.[1] !== value);
          return (
          <li key={key} className={`${question.correctAnswer === key ? "font-bold text-emerald-700" : ""} ${optionDiffers ? "rounded bg-amber-50 px-1" : ""}`}>
            {key}. {value}{question.correctAnswer === key ? " ✓" : ""}
          </li>
          );
        })}
      </ul>
      <p className={`mt-3 text-xs ${detail?.questions.some((other) => other.id !== question.id && other.correctAnswer !== question.correctAnswer) ? "rounded bg-rose-50 px-1 text-rose-800" : "text-slate-600"}`}>
        Đáp án: <strong>{question.correctAnswer}</strong>
      </p>
      <p className="mt-1 text-[11px] text-slate-500">
        Đề liên quan: {question.usedInTestsCount} · Lượt làm: {question.attemptCount}
        {question.mergedIntoId !== null && ` · Đã gộp vào #${question.mergedIntoId}`}
      </p>
      {question.explanation && <p className="mt-2 text-xs text-slate-500">{question.explanation}</p>}
      {selectedCanonical !== question.id && (
        <label className="mt-3 block text-[11px] font-semibold text-slate-700">
          Hành động với câu #{question.id}
          <select
            value={memberActions[question.id] ?? "KEEP_SEPARATE"}
            onChange={(event) => setMemberActions((current) => ({
              ...current,
              [question.id]: event.target.value as "MERGE" | "KEEP_SEPARATE" | "ARCHIVE" | "REJECT",
            }))}
            className="mt-1 block w-full rounded-lg border border-slate-300 bg-white px-2 py-1.5"
          >
            <option value="KEEP_SEPARATE">Giữ riêng</option>
            <option value="MERGE" disabled={question.locked}>Gộp vào canonical{question.locked ? " (đang khóa)" : ""}</option>
            <option value="ARCHIVE">Lưu trữ, giữ nguyên liên kết</option>
            <option value="REJECT">Từ chối, giữ nguyên liên kết</option>
          </select>
        </label>
      )}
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
                  <span>Cluster #{item.id} · {item.questionCount} câu</span>
                  <Eye className="h-3.5 w-3.5" />
                </span>
                <span className="mt-1 block text-slate-600">{item.part} · {item.conflictCount} cặp · {item.answerVariantCount} đáp án</span>
                <span className="mt-1 block line-clamp-2 text-slate-600">{item.stem}</span>
                {item.lockedQuestionCount > 0 && <span className="mt-1 inline-flex items-center gap-1 text-rose-700"><Lock className="h-3 w-3" /> {item.lockedQuestionCount} câu đang khóa</span>}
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
              <div className="rounded-xl border border-indigo-200 bg-indigo-50 p-3 text-indigo-950">
                <p className="font-semibold">Cluster #{detail.id}: {detail.questions.length} câu · {detail.conflicts.length} conflict pairwise</p>
                <p className="mt-1">{detail.canonicalSuggestionReason}</p>
                <div className="mt-2 flex flex-wrap gap-2 text-[11px]">
                  {detail.conflicts.map((conflict) => (
                    <span key={conflict.id} className="rounded bg-white px-2 py-1">
                      #{conflict.questionIdA} ↔ #{conflict.questionIdB}
                    </span>
                  ))}
                </div>
              </div>
              <div className="grid gap-3 md:grid-cols-2 xl:grid-cols-3">
                {detail.questions.map((question) => (
                  <React.Fragment key={question.id}>{compareQuestion(question)}</React.Fragment>
                ))}
              </div>
              {new Set(detail.questions.map((question) => question.correctAnswer)).size > 1 && (
                <div className="space-y-2 rounded-xl border border-rose-300 bg-rose-50 p-3 text-rose-950">
                  <p className="font-semibold">Cảnh báo: các câu có đáp án khác nhau. Không merge cho đến khi quản trị viên xác nhận đáp án đúng.</p>
                  <label className="block">
                    Đáp án đúng đã xác nhận
                    <select
                      value={confirmedCorrectAnswer}
                      onChange={(event) => setConfirmedCorrectAnswer(event.target.value)}
                      className="mt-1 block w-full rounded-lg border border-rose-300 bg-white px-2 py-1.5"
                    >
                      <option value="">Chọn đáp án</option>
                      {optionsOf(detail.questions.find((question) => question.id === selectedCanonical)?.optionsJson ?? "")
                        .map(([key, value]) => <option key={key} value={key}>{key}. {value}</option>)}
                    </select>
                  </label>
                </div>
              )}
              <label className="block rounded-xl border border-slate-200 bg-white p-3 font-semibold text-slate-700">
                Lý do / căn cứ xử lý (bắt buộc)
                <textarea
                  value={resolutionNote}
                  onChange={(event) => setResolutionNote(event.target.value)}
                  rows={2}
                  className="mt-1 block w-full rounded-lg border border-slate-300 px-2 py-1.5 font-normal"
                  placeholder="Ghi căn cứ xác định đáp án hoặc lý do xử lý cluster"
                />
              </label>
              <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-slate-200 bg-white p-3">
                <p className="max-w-2xl text-[11px] text-slate-600">
                  Gộp chỉ chuyển liên kết hợp lệ; archive/reject giữ nguyên liên kết và lịch sử. Toàn bộ quyết định của cluster được áp dụng trong một transaction.
                </p>
                <button
                  type="button"
                  disabled={busy || selectedCanonical === null}
                  onClick={() => void resolve()}
                  className="rounded-lg bg-indigo-600 px-3 py-2 font-semibold text-white disabled:opacity-40"
                >
                  {busy ? "Đang xử lý..." : "Xác nhận xử lý cluster"}
                </button>
              </div>
            </section>
          ) : (
            <div className="rounded-xl border border-dashed border-slate-300 bg-white p-8 text-center text-slate-500">Chọn cluster để so sánh các câu liên quan.</div>
          )}
        </div>
      )}
    </div>
  );
};

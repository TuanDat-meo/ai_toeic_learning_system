"use client";

import React, { useCallback, useEffect, useState } from "react";
import { Bot, RefreshCw } from "lucide-react";
import {
  getVocabularyAiJob,
  startVocabularyAiJob,
  type VocabularyAiJobDto,
} from "@/lib/api/question-bank-admin";
import { listAdminVocabSetsV2, type AdminVocabSetDto } from "@/lib/api/vocabulary-admin";
import { normalizeAdminApiError } from "@/lib/api/vocabulary-admin";

interface Props {
  onNotify: (message: string) => void;
  onContentChanged: () => void;
}

export const QuestionBankVocabularyAiTab: React.FC<Props> = ({ onNotify, onContentChanged }) => {
  const [sets, setSets] = useState<AdminVocabSetDto[]>([]);
  const [setId, setSetId] = useState("");
  const [maxQuestions, setMaxQuestions] = useState(10);
  const [job, setJob] = useState<VocabularyAiJobDto | null>(null);
  const [loadingSets, setLoadingSets] = useState(true);
  const [starting, setStarting] = useState(false);

  const loadSets = useCallback(async () => {
    try {
      const result = await listAdminVocabSetsV2({ page: 0, size: 100, includeDeleted: false });
      setSets(result.items);
      setSetId((current) => current || result.items[0]?.id || "");
    } catch (error) {
      onNotify(normalizeAdminApiError(error).message);
    } finally {
      setLoadingSets(false);
    }
  }, [onNotify]);

  useEffect(() => {
    void loadSets();
  }, [loadSets]);

  useEffect(() => {
    if (!job || !["QUEUED", "RUNNING"].includes(job.status)) return;
    const timer = window.setTimeout(async () => {
      try {
        const latest = await getVocabularyAiJob(job.id);
        setJob(latest);
        if (latest.status === "COMPLETED" || latest.status === "FAILED") {
          onContentChanged();
        }
      } catch (error) {
        onNotify(normalizeAdminApiError(error).message);
      }
    }, 1500);
    return () => window.clearTimeout(timer);
  }, [job, onContentChanged, onNotify]);

  const start = async () => {
    if (!setId || starting) return;
    setStarting(true);
    try {
      const created = await startVocabularyAiJob({ setId, maxQuestions });
      setJob(created);
      onNotify("Đã đưa job sinh câu từ vựng vào hàng đợi.");
    } catch (error) {
      onNotify(normalizeAdminApiError(error).message);
    } finally {
      setStarting(false);
    }
  };

  return (
    <section className="space-y-4 rounded-2xl border border-slate-200 bg-white p-4">
      <div>
        <h3 className="font-bold text-slate-900">Sinh câu hỏi từ vựng bằng AI</h3>
        <p className="mt-1 text-xs text-slate-500">
          Câu đạt chất lượng vẫn được lưu ở DRAFT để admin duyệt; tối đa 20 từ mỗi job.
        </p>
      </div>
      <div className="flex flex-wrap items-end gap-3">
        <label className="min-w-64 flex-1 text-xs font-semibold text-slate-700">
          Bộ từ
          <select
            value={setId}
            onChange={(event) => setSetId(event.target.value)}
            disabled={loadingSets || sets.length === 0}
            className="mt-1 block w-full rounded-lg border border-slate-300 bg-white px-3 py-2"
          >
            {sets.map((set) => (
              <option key={set.id} value={set.id}>{set.title} · {set.status} · {set.wordCount} từ</option>
            ))}
          </select>
        </label>
        <label className="w-36 text-xs font-semibold text-slate-700">
          Số câu tối đa
          <input
            type="number"
            min={1}
            max={20}
            value={maxQuestions}
            onChange={(event) => setMaxQuestions(Math.max(1, Math.min(20, Number(event.target.value) || 1)))}
            className="mt-1 block w-full rounded-lg border border-slate-300 px-3 py-2"
          />
        </label>
        <button
          type="button"
          onClick={() => void start()}
          disabled={!setId || starting || !["COMPLETED", "FAILED"].includes(job?.status ?? "COMPLETED")}
          className="inline-flex items-center gap-2 rounded-lg bg-slate-900 px-4 py-2 text-sm font-semibold text-white disabled:opacity-50"
        >
          <Bot className="h-4 w-4" /> {starting ? "Đang xếp hàng..." : "Sinh câu"}
        </button>
        <button
          type="button"
          onClick={() => void loadSets()}
          className="rounded-lg border border-slate-200 p-2 text-slate-600 hover:bg-slate-50"
          aria-label="Tải lại bộ từ"
        >
          <RefreshCw className="h-4 w-4" />
        </button>
      </div>

      {job && (
        <div className="space-y-3 rounded-xl bg-slate-50 p-3 text-sm">
          <div className="flex flex-wrap justify-between gap-2">
            <p className="font-semibold text-slate-800">Job {job.id}</p>
            <p className="font-bold text-indigo-700">{job.status}</p>
          </div>
          <p className="text-xs text-slate-600">
            {job.totalWords} từ · sinh {job.generatedCount} · đạt {job.acceptedCount} · loại {job.rejectedCount}
          </p>
          {job.errorMessage && <p className="text-xs text-rose-700">{job.errorMessage}</p>}
          {job.report.length > 0 && (
            <div className="max-h-72 overflow-auto divide-y divide-slate-200">
              {job.report.map((item) => (
                <div key={item.wordId} className="flex flex-wrap justify-between gap-2 py-2 text-xs">
                  <span className="font-medium text-slate-700">{item.wordId}</span>
                  <span className={item.status === "ACCEPTED" ? "text-emerald-700" : item.status === "REJECTED" ? "text-rose-700" : "text-slate-500"}>
                    {item.status}{item.reason ? ` · ${item.reason}` : ""}
                  </span>
                  {item.questionId && (
                    <a className="text-indigo-700 underline" href={`/admin/content/questions?status=DRAFT&keyword=${item.questionId}`}>
                      Mở câu DRAFT #{item.questionId}
                    </a>
                  )}
                </div>
              ))}
            </div>
          )}
        </div>
      )}
    </section>
  );
};
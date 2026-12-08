"use client";

import React, { useMemo, useState } from "react";
import Link from "next/link";
import {
  ArrowLeft,
  Pencil,
  BookOpen,
  CheckCircle2,
  AlertTriangle,
  Sparkles,
  Copy,
  Check,
  Search,
  ExternalLink,
  Volume2,
  List,
  LayoutGrid,
  ChevronLeft,
  ChevronRight,
} from "lucide-react";
import {
  TestItem,
  PracticeQuestion,
  normalizeToeicPart,
  extractQuestionDetails,
} from "@/app/admin/content/mock-tests/types";
import { AudioWaveformPlayer } from "@/components/common/AudioWaveformPlayer";
import {
  extractYearAndTestFromText,
  normalizeMockMediaUrl,
} from "@/lib/mockTestImportParser";
import { isListeningTranscriptMismatchedWithOptions } from "@/lib/listeningParsingCore";

export interface MockTestAuditWorkspaceProps {
  test: TestItem;
  questions: PracticeQuestion[];
  collectionName: string;
  onClose: () => void;
  onEditTest: (test: TestItem) => void;
  onToggleStatus?: (test: TestItem) => Promise<void> | void;
  triggerToast: (msg: string) => void;
}

function getAuditWarnings(q: PracticeQuestion): string[] {
  const warnings: string[] = [];
  const part = normalizeToeicPart(q.part);
  const isLc = ["Part 1", "Part 2", "Part 3", "Part 4"].includes(part);

  if (isLc && !q.audioUrl) warnings.push("Thiếu file Audio");
  if (part === "Part 1" && !q.imageUrl) warnings.push("Part 1 thiếu hình ảnh");
  if (isLc && isListeningTranscriptMismatchedWithOptions(q.transcript, q.options)) {
    warnings.push("Lệch nội dung Transcript & A/B/C/D");
  }
  if ((part === "Part 6" || part === "Part 7") && !q.passage) warnings.push("Thiếu đoạn văn đọc hiểu");
  if (!q.correctAnswer) warnings.push("Chưa có đáp án đúng");
  if (!q.explanation || !q.explanation.trim()) warnings.push("Thiếu giải thích chi tiết");
  return warnings;
}

export const MockTestAuditWorkspace: React.FC<MockTestAuditWorkspaceProps> = ({
  test,
  questions,
  collectionName,
  onClose,
  onEditTest,
  onToggleStatus,
  triggerToast,
}) => {
  const [partFilter, setPartFilter] = useState<string>("ALL");
  const [auditFilter, setAuditFilter] = useState<"ALL" | "ISSUES" | "OK">("ALL");
  const [bilingualMode, setBilingualMode] = useState<"both" | "en" | "vi">("both");
  const [viewMode, setViewMode] = useState<"list" | "card">("list");
  const [searchText, setSearchText] = useState("");
  const [selectedIdx, setSelectedIdx] = useState(0);
  const [copiedId, setCopiedId] = useState<number | null>(null);
  const mediaCtx = useMemo(
    () => extractYearAndTestFromText(test.volId, test.title),
    [test.volId, test.title]
  );

  const auditSummary = useMemo(() => {
    let issuesCount = 0;
    const byPart: Record<string, number> = {
      "Part 1": 0,
      "Part 2": 0,
      "Part 3": 0,
      "Part 4": 0,
      "Part 5": 0,
      "Part 6": 0,
      "Part 7": 0,
    };
    questions.forEach((q) => {
      const p = normalizeToeicPart(q.part);
      if (byPart[p] !== undefined) byPart[p] += 1;
      if (getAuditWarnings(q).length > 0) issuesCount += 1;
    });
    return {
      total: questions.length,
      issuesCount,
      okCount: Math.max(0, questions.length - issuesCount),
      byPart,
    };
  }, [questions]);

  const filteredList = useMemo(() => {
    const kw = searchText.trim().toLowerCase();
    return questions
      .map((q, idx) => ({ q, idx, warnings: getAuditWarnings(q) }))
      .filter(({ q, idx, warnings }) => {
        const part = normalizeToeicPart(q.part);
        if (partFilter !== "ALL" && part !== partFilter) return false;
        if (auditFilter === "ISSUES" && warnings.length === 0) return false;
        if (auditFilter === "OK" && warnings.length > 0) return false;
        if (kw) {
          const hit =
            String(q.questionNum || idx + 1).includes(kw) ||
            (q.questionText || "").toLowerCase().includes(kw) ||
            (q.transcript || "").toLowerCase().includes(kw) ||
            (q.passage || "").toLowerCase().includes(kw);
          if (!hit) return false;
        }
        return true;
      });
  }, [questions, partFilter, auditFilter, searchText]);

  const safeCardEntry = filteredList[selectedIdx] || filteredList[0];
  const isDraft = test.status === "DRAFT" || test.status === "Bản nháp";

  const handleCopyQuestion = (q: PracticeQuestion, idx: number) => {
    const opts = Object.entries(q.options || {})
      .map(([k, v]) => `(${k}) ${v}`)
      .join("\n");
    const content = `Câu ${q.questionNum || idx + 1} (${normalizeToeicPart(q.part)}): ${q.questionText}\n${opts}\nĐáp án đúng: ${q.correctAnswer}\nGiải thích: ${q.explanation || "N/A"}`;
    void navigator.clipboard.writeText(content);
    setCopiedId(q.id);
    triggerToast(`Đã sao chép Câu ${q.questionNum || idx + 1}!`);
    window.setTimeout(() => setCopiedId(null), 1800);
  };

  const renderQuestionAuditCard = (q: PracticeQuestion, idx: number, warnings: string[]) => {
    const qPart = normalizeToeicPart(q.part);
    const details = extractQuestionDetails(q);
    const isLc = ["Part 1", "Part 2", "Part 3", "Part 4"].includes(qPart);
    const resolvedAudioUrl = q.audioUrl
      ? normalizeMockMediaUrl(q.audioUrl, mediaCtx) || q.audioUrl
      : null;
    const resolvedImageUrl = q.imageUrl
      ? normalizeMockMediaUrl(q.imageUrl, mediaCtx) || q.imageUrl
      : null;

    return (
      <article
        key={q.id}
        className={`rounded-2xl sm:rounded-3xl border bg-white p-4 sm:p-5 shadow-xs space-y-4 ${
          warnings.length > 0 ? "border-amber-300 bg-amber-50/15" : "border-slate-200/90"
        }`}
      >
        {/* Question Meta Row */}
        <div className="flex flex-wrap items-center justify-between gap-2 pb-3 border-b border-slate-100">
          <div className="flex flex-wrap items-center gap-2">
            <span className="px-2.5 py-1 rounded-lg bg-blue-600 text-white text-xs font-extrabold">
              Câu {q.questionNum || idx + 1}
            </span>
            <span className="px-2.5 py-1 rounded-lg bg-blue-50 border border-blue-200 text-blue-700 text-xs font-bold">
              {qPart}
            </span>
            {warnings.length === 0 ? (
              <span className="inline-flex items-center gap-1 px-2.5 py-1 rounded-full bg-emerald-50 border border-emerald-200 text-emerald-700 text-[11px] font-bold">
                <CheckCircle2 className="w-3.5 h-3.5" />
                <span>Đạt chuẩn</span>
              </span>
            ) : (
              warnings.map((w) => (
                <span
                  key={w}
                  className="inline-flex items-center gap-1 px-2.5 py-1 rounded-full bg-amber-100 border border-amber-300 text-amber-900 text-[11px] font-bold"
                >
                  <AlertTriangle className="w-3 h-3" />
                  <span>{w}</span>
                </span>
              ))
            )}
          </div>

          <button
            type="button"
            onClick={() => handleCopyQuestion(q, idx)}
            className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg border border-slate-200 hover:bg-slate-50 text-xs font-bold text-slate-600 cursor-pointer"
          >
            {copiedId === q.id ? <Check className="w-3.5 h-3.5 text-emerald-600" /> : <Copy className="w-3.5 h-3.5" />}
            <span>{copiedId === q.id ? "Đã chép" : "Sao chép"}</span>
          </button>
        </div>

        {/* Media & Passage */}
        {resolvedAudioUrl && (
          <AudioWaveformPlayer
            audioUrl={resolvedAudioUrl}
            showSpeedControl={true}
            showReplayButton={true}
            title={`Audio ${qPart} • Câu ${q.questionNum || idx + 1}`}
          />
        )}

        {resolvedImageUrl && (
          <div className="p-3 rounded-xl bg-slate-50 border border-slate-200 flex justify-center">
            <img src={resolvedImageUrl} alt="Question stimulus" className="max-h-56 w-auto rounded-lg object-contain" />
          </div>
        )}

        {(q.passage || q.transcript) && (
          <div className="p-3.5 rounded-2xl bg-slate-50 border border-slate-200 text-xs space-y-2">
            <p className="font-bold text-slate-700 flex items-center gap-1.5">
              {isLc ? <Volume2 className="w-3.5 h-3.5 text-blue-600" /> : <BookOpen className="w-3.5 h-3.5 text-indigo-600" />}
              <span>{isLc ? "Transcript" : "Đoạn văn"}</span>
            </p>
            {(bilingualMode === "both" || bilingualMode === "en") && (
              <p className="font-mono text-slate-800 whitespace-pre-line leading-relaxed">
                {q.passage || q.transcript}
              </p>
            )}
            {(bilingualMode === "both" || bilingualMode === "vi") && (q.bilingualPassage || q.translation) && (
              <p className="text-indigo-900 whitespace-pre-line leading-relaxed pt-2 border-t border-slate-200">
                {q.bilingualPassage || q.translation}
              </p>
            )}
          </div>
        )}

        {/* Question text */}
        <div className="space-y-1.5">
          {(bilingualMode === "both" || bilingualMode === "en") && (
            <p className="text-sm font-extrabold text-slate-900">
              {qPart === "Part 2" ? details.questionEn : q.questionText}
            </p>
          )}
          {(bilingualMode === "both" || bilingualMode === "vi") && details.questionVi && (
            <p className="text-xs font-medium text-blue-800 bg-blue-50/70 px-3 py-2 rounded-xl border border-blue-200">
              Dịch: {details.questionVi}
            </p>
          )}
        </div>

        {/* Options */}
        <div className="grid grid-cols-1 md:grid-cols-2 gap-2">
          {Object.entries(q.options || {}).map(([optKey, optVal]) => {
            if (qPart === "Part 2" && optKey === "D") return null;
            const isCorrect = optKey === q.correctAnswer;
            const optVi = details.optionTranslations[optKey];
            return (
              <div
                key={optKey}
                className={`p-3 rounded-xl border text-xs space-y-0.5 ${
                  isCorrect
                    ? "bg-emerald-50 border-emerald-400 text-emerald-950 font-bold"
                    : "bg-white border-slate-200 text-slate-700"
                }`}
              >
                <div className="flex items-center justify-between gap-2">
                  <span>
                    ({optKey}) {optVal}
                  </span>
                  {isCorrect && <span className="text-[10px] font-black text-emerald-700">ĐÚNG ✓</span>}
                </div>
                {(bilingualMode === "both" || bilingualMode === "vi") && optVi && (
                  <p className="text-[11px] italic text-slate-500 font-normal">↳ {optVi}</p>
                )}
              </div>
            );
          })}
        </div>

        {/* Explanation */}
        <div className="p-3.5 rounded-xl bg-blue-50/60 border border-blue-200 text-xs space-y-1">
          <p className="font-bold text-blue-900 flex items-center gap-1.5">
            <Sparkles className="w-3.5 h-3.5 text-blue-600" />
            <span>Giải thích đối soát:</span>
          </p>
          <p className="text-slate-700 whitespace-pre-line leading-relaxed">
            {details.explanation || q.explanation || "Chưa có giải thích."}
          </p>
        </div>
      </article>
    );
  };

  return (
    <div className="fixed inset-0 z-50 bg-slate-100 overflow-y-auto flex flex-col text-slate-900 pb-14">
      {/* Top Sticky Audit Header */}
      <header className="sticky top-0 z-40 bg-white border-b border-slate-200 shadow-xs">
        <div className="max-w-7xl mx-auto px-3 sm:px-6 py-3 flex flex-col lg:flex-row lg:items-center justify-between gap-3">
          <div className="flex items-center gap-2.5 min-w-0">
            <button
              type="button"
              onClick={onClose}
              className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl border border-slate-200 text-xs font-bold text-slate-700 hover:bg-slate-50 transition cursor-pointer shrink-0"
            >
              <ArrowLeft className="w-4 h-4 text-slate-500" />
              <span>Quay lại</span>
            </button>

            <div className="min-w-0 flex-1">
              <div className="flex flex-wrap items-center gap-1.5">
                <span className="text-[10px] font-extrabold uppercase px-2 py-0.5 rounded-full bg-emerald-100 text-emerald-800">
                  Kiểm duyệt đề thi
                </span>
                <span className="text-[11px] font-bold text-blue-700 bg-blue-50 px-2 py-0.5 rounded-full border border-blue-200">
                  {collectionName}
                </span>
                <span className="text-xs text-slate-500 font-semibold">
                  {auditSummary.total} câu ·{" "}
                  <span className={auditSummary.issuesCount > 0 ? "text-amber-700 font-bold" : "text-emerald-700 font-bold"}>
                    {auditSummary.issuesCount > 0
                      ? `${auditSummary.issuesCount} câu cần bổ sung`
                      : "Đạt chuẩn 100%"}
                  </span>
                </span>
              </div>
              <h1 className="text-sm sm:text-base font-extrabold text-slate-900 truncate mt-0.5">
                {test.title}
              </h1>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <div className="flex items-center p-1 bg-slate-100 rounded-xl border border-slate-200 text-[11px] font-bold">
              {(
                [
                  { key: "both" as const, label: "Song ngữ" },
                  { key: "en" as const, label: "English" },
                  { key: "vi" as const, label: "Tiếng Việt" },
                ]
              ).map((m) => (
                <button
                  key={m.key}
                  type="button"
                  onClick={() => setBilingualMode(m.key)}
                  className={`px-2.5 py-1 rounded-lg cursor-pointer transition ${
                    bilingualMode === m.key ? "bg-white text-blue-700 shadow-2xs" : "text-slate-600"
                  }`}
                >
                  {m.label}
                </button>
              ))}
            </div>

            {onToggleStatus && (
              <button
                type="button"
                onClick={() => void onToggleStatus(test)}
                className={`px-3 py-2 rounded-xl text-xs font-extrabold border transition cursor-pointer ${
                  isDraft
                    ? "bg-emerald-600 hover:bg-emerald-700 text-white border-emerald-600"
                    : "bg-amber-50 hover:bg-amber-100 text-amber-800 border-amber-300"
                }`}
              >
                {isDraft ? "✓ Duyệt & Xuất bản" : "Chuyển về Bản nháp"}
              </button>
            )}

            <button
              type="button"
              onClick={() => {
                onClose();
                onEditTest(test);
              }}
              className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl border border-slate-200 bg-white hover:bg-slate-50 text-xs font-bold text-slate-700 cursor-pointer"
            >
              <Pencil className="w-3.5 h-3.5" />
              <span>Sửa</span>
            </button>

            <Link
              href="/mock-tests"
              className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-blue-600 hover:bg-blue-700 text-white text-xs font-extrabold"
            >
              <ExternalLink className="w-3.5 h-3.5" />
              <span>Xem phía User</span>
            </Link>
          </div>
        </div>
      </header>

      {/* Main Content */}
      <main className="max-w-7xl w-full mx-auto px-3 sm:px-6 pt-5 space-y-4">
        {/* Filter Toolbar */}
        <div className="p-3.5 sm:p-4 rounded-2xl sm:rounded-3xl bg-white border border-slate-200/80 shadow-xs space-y-3">
          <div className="flex flex-col md:flex-row md:items-center justify-between gap-3">
            <div className="relative w-full md:w-80">
              <Search className="w-4 h-4 absolute left-3 top-1/2 -translate-y-1/2 text-slate-400" />
              <input
                type="text"
                value={searchText}
                onChange={(e) => {
                  setSearchText(e.target.value);
                  setSelectedIdx(0);
                }}
                placeholder="Tìm số câu, nội dung, transcript..."
                className="w-full pl-9 pr-3 py-2 rounded-xl border border-slate-200 text-xs bg-slate-50 focus:bg-white focus:border-blue-500 outline-none"
              />
            </div>

            <div className="flex flex-wrap items-center gap-2">
              <div className="flex items-center p-1 bg-slate-100 rounded-xl text-xs font-bold">
                <button
                  type="button"
                  onClick={() => {
                    setAuditFilter("ALL");
                    setSelectedIdx(0);
                  }}
                  className={`px-3 py-1 rounded-lg cursor-pointer ${
                    auditFilter === "ALL" ? "bg-white text-slate-900 shadow-2xs" : "text-slate-600"
                  }`}
                >
                  Tất cả ({auditSummary.total})
                </button>
                <button
                  type="button"
                  onClick={() => {
                    setAuditFilter("OK");
                    setSelectedIdx(0);
                  }}
                  className={`px-3 py-1 rounded-lg cursor-pointer ${
                    auditFilter === "OK" ? "bg-emerald-600 text-white" : "text-emerald-700"
                  }`}
                >
                  Đạt chuẩn ({auditSummary.okCount})
                </button>
                <button
                  type="button"
                  onClick={() => {
                    setAuditFilter("ISSUES");
                    setSelectedIdx(0);
                  }}
                  className={`px-3 py-1 rounded-lg cursor-pointer ${
                    auditFilter === "ISSUES" ? "bg-amber-500 text-white" : "text-amber-700"
                  }`}
                >
                  Cần kiểm tra ({auditSummary.issuesCount})
                </button>
              </div>

              <div className="flex items-center p-1 bg-slate-100 rounded-xl text-xs font-bold">
                <button
                  type="button"
                  onClick={() => setViewMode("list")}
                  className={`p-1.5 rounded-lg cursor-pointer ${viewMode === "list" ? "bg-white text-blue-600 shadow-2xs" : "text-slate-500"}`}
                  title="Xem danh sách"
                >
                  <List className="w-4 h-4" />
                </button>
                <button
                  type="button"
                  onClick={() => setViewMode("card")}
                  className={`p-1.5 rounded-lg cursor-pointer ${viewMode === "card" ? "bg-white text-blue-600 shadow-2xs" : "text-slate-500"}`}
                  title="Xem từng câu"
                >
                  <LayoutGrid className="w-4 h-4" />
                </button>
              </div>
            </div>
          </div>

          {/* 7-Part Pills */}
          <div className="flex flex-wrap gap-1.5">
            {["ALL", "Part 1", "Part 2", "Part 3", "Part 4", "Part 5", "Part 6", "Part 7"].map((pKey) => (
              <button
                key={pKey}
                type="button"
                onClick={() => {
                  setPartFilter(pKey);
                  setSelectedIdx(0);
                }}
                className={`px-3 py-1.5 rounded-xl text-xs font-bold transition cursor-pointer ${
                  partFilter === pKey
                    ? "bg-blue-600 text-white shadow-2xs"
                    : "bg-slate-100 text-slate-600 hover:bg-slate-200"
                }`}
              >
                {pKey === "ALL" ? `7 Part (${auditSummary.total})` : `${pKey} (${auditSummary.byPart[pKey] || 0})`}
              </button>
            ))}
          </div>
        </div>

        {/* Question List / Single Card View */}
        {filteredList.length === 0 ? (
          <div className="p-12 text-center bg-white rounded-3xl border border-slate-200 text-xs text-slate-500">
            Không có câu hỏi nào phù hợp với tiêu chí kiểm duyệt đang chọn.
          </div>
        ) : viewMode === "list" ? (
          <div className="space-y-4">
            {filteredList.map(({ q, idx, warnings }) => renderQuestionAuditCard(q, idx, warnings))}
          </div>
        ) : (
          <div className="space-y-4">
            <div className="flex items-center justify-between bg-white px-4 py-2.5 rounded-2xl border border-slate-200">
              <button
                type="button"
                disabled={selectedIdx <= 0}
                onClick={() => setSelectedIdx((prev) => Math.max(0, prev - 1))}
                className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl border border-slate-200 text-xs font-bold disabled:opacity-40 cursor-pointer"
              >
                <ChevronLeft className="w-4 h-4" />
                <span>Câu trước</span>
              </button>
              <span className="text-xs font-extrabold text-slate-700">
                {selectedIdx + 1} / {filteredList.length}
              </span>
              <button
                type="button"
                disabled={selectedIdx >= filteredList.length - 1}
                onClick={() => setSelectedIdx((prev) => Math.min(filteredList.length - 1, prev + 1))}
                className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl bg-blue-600 text-white text-xs font-bold disabled:opacity-40 cursor-pointer"
              >
                <span>Câu tiếp</span>
                <ChevronRight className="w-4 h-4" />
              </button>
            </div>
            {safeCardEntry && renderQuestionAuditCard(safeCardEntry.q, safeCardEntry.idx, safeCardEntry.warnings)}
          </div>
        )}
      </main>
    </div>
  );
};

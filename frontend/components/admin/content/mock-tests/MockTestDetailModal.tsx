"use client";

import React, { useMemo, useState } from "react";
import {
  X,
  BookOpen,
  FileText,
  ListOrdered,
  Sparkles,
  Check,
  Volume2,
  ClipboardCheck,
  Edit3,
  Layers,
  Clock,
  CheckCircle2,
  AlertTriangle,
  Headphones,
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

export interface MockTestDetailModalProps {
  test: TestItem;
  questions: PracticeQuestion[];
  collectionName: string;
  onClose: () => void;
  onOpenAudit: (test: TestItem) => void;
  onEditTest?: (test: TestItem) => void;
  onOpenReplaceSevenParts?: (test: TestItem) => void;
}

type DetailTab = "overview" | "questions" | "vocab";

const ETS_STANDARD_COUNTS: Record<string, { label: string; expected: number; skill: "Listening" | "Reading" }> = {
  "Part 1": { label: "Part 1 · Mô tả tranh", expected: 6, skill: "Listening" },
  "Part 2": { label: "Part 2 · Hỏi – Đáp", expected: 25, skill: "Listening" },
  "Part 3": { label: "Part 3 · Hội thoại ngắn", expected: 39, skill: "Listening" },
  "Part 4": { label: "Part 4 · Bài nói ngắn", expected: 30, skill: "Listening" },
  "Part 5": { label: "Part 5 · Hoàn thành câu", expected: 30, skill: "Reading" },
  "Part 6": { label: "Part 6 · Hoàn thành đoạn văn", expected: 16, skill: "Reading" },
  "Part 7": { label: "Part 7 · Đọc hiểu đoạn văn", expected: 54, skill: "Reading" },
};

export const MockTestDetailModal: React.FC<MockTestDetailModalProps> = ({
  test,
  questions,
  collectionName,
  onClose,
  onOpenAudit,
  onEditTest,
  onOpenReplaceSevenParts,
}) => {
  const [activeTab, setActiveTab] = useState<DetailTab>("overview");
  const [selectedPartFilter, setSelectedPartFilter] = useState<string>("ALL");
  const [selectedQuestionIdx, setSelectedQuestionIdx] = useState<number>(0);

  const stats = useMemo(() => {
    const byPart: Record<string, number> = {
      "Part 1": 0,
      "Part 2": 0,
      "Part 3": 0,
      "Part 4": 0,
      "Part 5": 0,
      "Part 6": 0,
      "Part 7": 0,
    };
    let withAudio = 0;
    let withImage = 0;
    let withPassage = 0;
    let withExplanation = 0;
    let listeningCount = 0;
    let readingCount = 0;

    questions.forEach((q) => {
      const p = normalizeToeicPart(q.part);
      if (byPart[p] !== undefined) byPart[p] += 1;
      const isLc = ["Part 1", "Part 2", "Part 3", "Part 4"].includes(p);
      if (isLc) listeningCount += 1;
      else readingCount += 1;

      if (q.audioUrl) withAudio += 1;
      if (q.imageUrl) withImage += 1;
      if (q.passage || q.transcript) withPassage += 1;
      if (q.explanation && q.explanation.trim()) withExplanation += 1;
    });

    return {
      byPart,
      listeningCount,
      readingCount,
      withAudio,
      withImage,
      withPassage,
      withExplanation,
    };
  }, [questions]);

  const filteredQuestions = useMemo(() => {
    return questions
      .map((q, idx) => ({ q, idx }))
      .filter(({ q }) => selectedPartFilter === "ALL" || normalizeToeicPart(q.part) === selectedPartFilter);
  }, [questions, selectedPartFilter]);

  const safeQEntry = filteredQuestions[selectedQuestionIdx] || filteredQuestions[0];

  const extractedVocab = useMemo(() => {
    const seen = new Set<string>();
    const items: Array<{
      word: string;
      pos?: string;
      ipa?: string;
      meaning?: string;
      exampleEn?: string;
      exampleVi?: string;
    }> = [];

    const pushItem = (raw: {
      word?: string;
      pos?: string;
      ipa?: string;
      meaning?: string;
      example?: string | { en?: string; vi?: string };
    }) => {
      const w = (raw.word || "").trim();
      if (!w) return;
      const key = w.toLowerCase();
      if (seen.has(key)) return;
      seen.add(key);
      items.push({
        word: w,
        pos: raw.pos,
        ipa: raw.ipa,
        meaning: raw.meaning,
        exampleEn: typeof raw.example === "string" ? raw.example : raw.example?.en,
        exampleVi: typeof raw.example === "object" ? raw.example?.vi : undefined,
      });
    };

    (test.keyVocab || []).forEach((v) => pushItem(v));
    questions.forEach((q) => {
      (q.vocabList || []).forEach((v) => pushItem(v));
    });
    return items;
  }, [test.keyVocab, questions]);

  const isDraft = test.status === "DRAFT" || test.status === "Bản nháp";

  return (
    <div className="fixed inset-0 z-50 bg-slate-900/60 backdrop-blur-xs flex items-center justify-center p-2 sm:p-4 animate-in fade-in duration-150">
      <div className="bg-white rounded-2xl sm:rounded-3xl max-w-5xl w-full max-h-[94vh] flex flex-col overflow-hidden shadow-2xl border border-slate-200">
        {/* Header */}
        <div className="px-4 sm:px-6 py-4 bg-gradient-to-r from-blue-600 to-indigo-700 text-white flex items-start justify-between gap-3 shrink-0">
          <div className="space-y-1.5 min-w-0">
            <div className="flex flex-wrap items-center gap-1.5">
              <span className="px-2.5 py-0.5 rounded-full bg-white/20 text-[11px] font-extrabold uppercase tracking-wide">
                {collectionName}
              </span>
              <span className="px-2 py-0.5 rounded-full bg-white/15 font-mono text-[11px] font-bold">
                #{test.id}
              </span>
              <span
                className={`px-2.5 py-0.5 rounded-full text-[11px] font-extrabold ${
                  isDraft ? "bg-amber-300 text-amber-950" : "bg-emerald-300 text-emerald-950"
                }`}
              >
                {isDraft ? "Bản nháp" : "Đã xuất bản"}
              </span>
            </div>
            <h2 className="text-lg sm:text-xl font-extrabold truncate">{test.title}</h2>
            <p className="text-xs text-blue-100 flex flex-wrap items-center gap-x-3 gap-y-1">
              <span>{questions.length} câu hỏi đã liên kết</span>
              <span>•</span>
              <span>{test.durationMinutes ?? 120} phút (45p Nghe + 75p Đọc)</span>
              <span>•</span>
              <span>Listening: {stats.listeningCount} câu · Reading: {stats.readingCount} câu</span>
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="p-2 rounded-full bg-white/15 hover:bg-white/25 text-white cursor-pointer shrink-0"
            title="Đóng"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {/* Inner Tabs */}
        <div className="px-4 sm:px-6 pt-3 pb-2 bg-slate-50 border-b border-slate-200 flex flex-wrap items-center gap-2 shrink-0">
          {[
            { id: "overview" as const, label: "Tổng quan & 7 Part", icon: Layers },
            { id: "questions" as const, label: `Đáp án & Giải thích (${questions.length})`, icon: ListOrdered },
            { id: "vocab" as const, label: `Từ vựng (${extractedVocab.length})`, icon: BookOpen },
          ].map((tab) => {
            const Icon = tab.icon;
            const active = activeTab === tab.id;
            return (
              <button
                key={tab.id}
                type="button"
                onClick={() => setActiveTab(tab.id)}
                className={`inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl text-xs font-extrabold transition cursor-pointer ${
                  active
                    ? "bg-blue-600 text-white shadow-xs"
                    : "bg-white border border-slate-200 text-slate-600 hover:bg-slate-100"
                }`}
              >
                <Icon className="w-3.5 h-3.5" />
                <span>{tab.label}</span>
              </button>
            );
          })}
        </div>

        {/* Body */}
        <div className="flex-1 overflow-y-auto p-4 sm:p-6 space-y-5 bg-slate-50/40">
          {activeTab === "overview" && (
            <div className="space-y-5">
              {/* Quick metrics */}
              <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
                <div className="p-3.5 rounded-2xl bg-white border border-slate-200">
                  <p className="text-[11px] font-bold text-slate-500">Tổng số câu hỏi</p>
                  <p className="text-xl font-black text-blue-700 mt-1">{questions.length}</p>
                  <p className="text-[11px] text-slate-400">Chuẩn ETS: 200 câu</p>
                </div>
                <div className="p-3.5 rounded-2xl bg-white border border-slate-200">
                  <p className="text-[11px] font-bold text-slate-500">Có Audio Listening</p>
                  <p className="text-xl font-black text-indigo-700 mt-1">{stats.withAudio}</p>
                  <p className="text-[11px] text-slate-400">Trên {stats.listeningCount} câu Nghe</p>
                </div>
                <div className="p-3.5 rounded-2xl bg-white border border-slate-200">
                  <p className="text-[11px] font-bold text-slate-500">Có Hình / Đoạn văn</p>
                  <p className="text-xl font-black text-emerald-700 mt-1">
                    {stats.withImage + stats.withPassage}
                  </p>
                  <p className="text-[11px] text-slate-400">
                    {stats.withImage} ảnh · {stats.withPassage} đoạn/transcript
                  </p>
                </div>
                <div className="p-3.5 rounded-2xl bg-white border border-slate-200">
                  <p className="text-[11px] font-bold text-slate-500">Có Giải thích</p>
                  <p className="text-xl font-black text-amber-700 mt-1">{stats.withExplanation}</p>
                  <p className="text-[11px] text-slate-400">
                    {questions.length > 0 ? Math.round((stats.withExplanation / questions.length) * 100) : 0}% câu hỏi
                  </p>
                </div>
              </div>

              {/* 7 Part Breakdown */}
              <div className="bg-white rounded-2xl border border-slate-200 p-4 sm:p-5 space-y-3">
                <h3 className="text-sm font-extrabold text-slate-900 flex items-center gap-2">
                  <FileText className="w-4 h-4 text-blue-600" />
                  <span>Cấu trúc chi tiết 7 Part trong đề thi</span>
                </h3>
                <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-2.5">
                  {Object.entries(ETS_STANDARD_COUNTS).map(([partKey, meta]) => {
                    const actual = stats.byPart[partKey] || 0;
                    const complete = actual >= meta.expected;
                    return (
                      <button
                        key={partKey}
                        type="button"
                        onClick={() => {
                          setSelectedPartFilter(partKey);
                          setSelectedQuestionIdx(0);
                          setActiveTab("questions");
                        }}
                        className="text-left p-3 rounded-xl border border-slate-200 hover:border-blue-400 hover:bg-blue-50/40 transition cursor-pointer space-y-1"
                      >
                        <div className="flex items-center justify-between gap-2">
                          <span className="text-[11px] font-extrabold text-slate-800">{meta.label}</span>
                          {complete ? (
                            <CheckCircle2 className="w-3.5 h-3.5 text-emerald-600 shrink-0" />
                          ) : actual > 0 ? (
                            <AlertTriangle className="w-3.5 h-3.5 text-amber-500 shrink-0" />
                          ) : null}
                        </div>
                        <p className="text-xs font-mono font-bold text-blue-700">
                          {actual} / {meta.expected} câu
                        </p>
                      </button>
                    );
                  })}
                </div>
              </div>

              {/* Description */}
              {test.description && (
                <div className="bg-white rounded-2xl border border-slate-200 p-4 space-y-1.5">
                  <h4 className="text-xs font-extrabold text-slate-700 uppercase tracking-wider flex items-center gap-1.5">
                    <Clock className="w-3.5 h-3.5 text-slate-500" />
                    <span>Mô tả &amp; Hướng dẫn đề thi</span>
                  </h4>
                  <p className="text-xs sm:text-sm text-slate-700 leading-relaxed">{test.description}</p>
                </div>
              )}
            </div>
          )}

          {activeTab === "questions" && (
            <div className="space-y-4">
              {/* Filter bar */}
              <div className="flex flex-wrap items-center justify-between gap-2 bg-white p-3 rounded-2xl border border-slate-200">
                <div className="flex flex-wrap items-center gap-1.5">
                  {["ALL", "Part 1", "Part 2", "Part 3", "Part 4", "Part 5", "Part 6", "Part 7"].map((pKey) => (
                    <button
                      key={pKey}
                      type="button"
                      onClick={() => {
                        setSelectedPartFilter(pKey);
                        setSelectedQuestionIdx(0);
                      }}
                      className={`px-2.5 py-1.5 rounded-xl text-xs font-bold transition cursor-pointer ${
                        selectedPartFilter === pKey
                          ? "bg-blue-600 text-white"
                          : "bg-slate-100 text-slate-600 hover:bg-slate-200"
                      }`}
                    >
                      {pKey === "ALL" ? `Tất cả (${questions.length})` : `${pKey} (${stats.byPart[pKey] || 0})`}
                    </button>
                  ))}
                </div>
              </div>

              {filteredQuestions.length === 0 ? (
                <div className="p-10 text-center bg-white rounded-2xl border border-slate-200 text-xs text-slate-500">
                  Không có câu hỏi nào thuộc bộ lọc đã chọn.
                </div>
              ) : (
                <div className="grid grid-cols-1 lg:grid-cols-12 gap-4 items-start">
                  {/* Question navigator list */}
                  <div className="lg:col-span-4 bg-white rounded-2xl border border-slate-200 p-3 space-y-2 max-h-[460px] overflow-y-auto">
                    <p className="text-[11px] font-extrabold text-slate-500 uppercase px-1">
                      Chọn câu hỏi ({filteredQuestions.length})
                    </p>
                    <div className="grid grid-cols-5 sm:grid-cols-8 lg:grid-cols-5 gap-1.5">
                      {filteredQuestions.map(({ q, idx }, listIdx) => {
                        const active = listIdx === selectedQuestionIdx;
                        return (
                          <button
                            key={q.id}
                            type="button"
                            onClick={() => setSelectedQuestionIdx(listIdx)}
                            className={`h-8 rounded-lg text-xs font-extrabold border transition cursor-pointer ${
                              active
                                ? "bg-blue-600 text-white border-blue-600 shadow-xs"
                                : "bg-slate-50 text-slate-700 border-slate-200 hover:border-blue-400"
                            }`}
                          >
                            {q.questionNum || idx + 1}
                          </button>
                        );
                      })}
                    </div>
                  </div>

                  {/* Active Question Detail */}
                  {safeQEntry && (() => {
                    const { q, idx } = safeQEntry;
                    const qPart = normalizeToeicPart(q.part);
                    const details = extractQuestionDetails(q);
                    return (
                      <div className="lg:col-span-8 bg-white rounded-2xl border border-slate-200 p-4 sm:p-5 space-y-4">
                        <div className="flex flex-wrap items-center justify-between gap-2 pb-3 border-b border-slate-100">
                          <div className="flex items-center gap-2">
                            <span className="px-2.5 py-1 rounded-lg bg-blue-600 text-white text-xs font-extrabold">
                              Câu {q.questionNum || idx + 1}
                            </span>
                            <span className="px-2.5 py-1 rounded-lg bg-blue-50 border border-blue-200 text-blue-700 text-xs font-bold">
                              {qPart}
                            </span>
                          </div>
                          <span className="px-2.5 py-1 rounded-lg bg-emerald-50 border border-emerald-200 text-emerald-800 text-xs font-extrabold">
                            Đáp án đúng: {q.correctAnswer}
                          </span>
                        </div>

                        {(() => {
                          const mediaCtx = extractYearAndTestFromText(test.volId, test.title);
                          const resolvedAudio = q.audioUrl
                            ? normalizeMockMediaUrl(q.audioUrl, mediaCtx) || q.audioUrl
                            : null;
                          const resolvedImage = q.imageUrl
                            ? normalizeMockMediaUrl(q.imageUrl, mediaCtx) || q.imageUrl
                            : null;
                          return (
                            <>
                              {resolvedAudio && (
                                <AudioWaveformPlayer
                                  audioUrl={resolvedAudio}
                                  showSpeedControl={true}
                                  showReplayButton={true}
                                  title={`Audio ${qPart} • Câu ${q.questionNum || idx + 1}`}
                                />
                              )}

                              {resolvedImage && (
                                <div className="p-3 rounded-xl bg-slate-50 border border-slate-200 flex justify-center">
                                  <img src={resolvedImage} alt="Question stimulus" className="max-h-56 w-auto rounded-lg object-contain" />
                                </div>
                              )}
                            </>
                          );
                        })()}

                        {(q.passage || q.transcript) && (
                          <div className="p-3.5 rounded-xl bg-slate-50 border border-slate-200 text-xs space-y-1.5">
                            <div className="flex flex-wrap items-center justify-between gap-2">
                              <p className="font-bold text-slate-700 flex items-center gap-1.5">
                                {["Part 1", "Part 2", "Part 3", "Part 4"].includes(qPart) ? (
                                  <Headphones className="w-3.5 h-3.5 text-blue-600" />
                                ) : (
                                  <BookOpen className="w-3.5 h-3.5 text-indigo-600" />
                                )}
                                <span>
                                  {["Part 1", "Part 2", "Part 3", "Part 4"].includes(qPart)
                                    ? "Transcript"
                                    : "Đoạn văn"}
                                </span>
                              </p>
                              {["Part 1", "Part 2", "Part 3", "Part 4"].includes(qPart) &&
                                (onOpenReplaceSevenParts || onEditTest) && (
                                <button
                                  type="button"
                                  onClick={() => {
                                    onClose();
                                    if (onOpenReplaceSevenParts && test.creationSource !== "QUESTION_BANK") {
                                      onOpenReplaceSevenParts(test);
                                    } else if (onEditTest) {
                                      onEditTest(test);
                                    }
                                  }}
                                  className="px-2 py-1 rounded-lg bg-indigo-50 hover:bg-indigo-100 border border-indigo-200 text-indigo-700 text-[11px] font-bold inline-flex items-center gap-1 cursor-pointer"
                                  title="Mở trình sửa đề 7 Part để cho AI Whisper nghe lại MP3 gốc và đồng bộ Transcript + A/B/C/D"
                                >
                                  <Sparkles className="w-3 h-3" />
                                  <span>Nghe lại MP3 &amp; Đồng bộ AI</span>
                                </button>
                              )}
                            </div>
                            {["Part 1", "Part 2", "Part 3", "Part 4"].includes(qPart) &&
                              isListeningTranscriptMismatchedWithOptions(q.transcript, q.options) && (
                                <div className="px-2.5 py-1.5 rounded-lg bg-amber-50 border border-amber-200 text-[11px] text-amber-900 font-semibold">
                                  ⚠️ Nội dung Transcript đang lệch với phương án (A)-(D) hoặc file âm thanh. Hãy bấm &quot;Nghe lại MP3 &amp; Đồng bộ AI&quot; hoặc cập nhật lại từ file nguồn!
                                </div>
                              )}
                            <p className="font-mono whitespace-pre-line text-slate-800 leading-relaxed">
                              {q.passage || q.transcript}
                            </p>
                          </div>
                        )}

                        <div className="text-sm font-bold text-slate-900">
                          {qPart === "Part 2" ? details.questionEn : q.questionText}
                        </div>

                        <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                          {Object.entries(q.options || {}).map(([optKey, optVal]) => {
                            if (qPart === "Part 2" && optKey === "D") return null;
                            const isCorrect = optKey === q.correctAnswer;
                            return (
                              <div
                                key={optKey}
                                className={`p-3 rounded-xl border text-xs flex items-start justify-between gap-2 ${
                                  isCorrect
                                    ? "bg-emerald-50 border-emerald-400 text-emerald-950 font-bold"
                                    : "bg-white border-slate-200 text-slate-700"
                                }`}
                              >
                                <span>
                                  ({optKey}) {optVal}
                                </span>
                                {isCorrect && <Check className="w-4 h-4 text-emerald-600 shrink-0" />}
                              </div>
                            );
                          })}
                        </div>

                        <div className="p-3.5 rounded-xl bg-blue-50/70 border border-blue-200 text-xs space-y-1">
                          <p className="font-bold text-blue-900 flex items-center gap-1.5">
                            <Sparkles className="w-3.5 h-3.5 text-blue-600" />
                            <span>Giải thích chi tiết</span>
                          </p>
                          <p className="text-slate-700 whitespace-pre-line leading-relaxed">
                            {details.explanation || q.explanation || "Chưa có giải thích chi tiết."}
                          </p>
                        </div>
                      </div>
                    );
                  })()}
                </div>
              )}
            </div>
          )}

          {activeTab === "vocab" && (
            <div className="bg-white rounded-2xl border border-slate-200 p-4 sm:p-5">
              {extractedVocab.length === 0 ? (
                <div className="py-10 text-center text-xs text-slate-500">
                  Đề thi chưa có danh sách từ vựng trọng tâm đính kèm.
                </div>
              ) : (
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                  {extractedVocab.map((v, idx) => (
                    <div key={`${v.word}-${idx}`} className="p-3.5 rounded-xl border border-slate-200 bg-slate-50/60 space-y-1 text-xs">
                      <div className="flex items-center gap-2 flex-wrap">
                        <span className="font-extrabold text-sm text-slate-900">{v.word}</span>
                        {v.pos && (
                          <span className="px-2 py-0.5 rounded bg-blue-100 text-blue-800 text-[10px] font-bold">
                            {v.pos}
                          </span>
                        )}
                        {v.ipa && <span className="font-mono text-slate-500">{v.ipa}</span>}
                      </div>
                      {v.meaning && <p className="font-semibold text-slate-700">{v.meaning}</p>}
                      {v.exampleEn && (
                        <p className="text-slate-600 italic pt-1 border-t border-slate-200/70">
                          &ldquo;{v.exampleEn}&rdquo;
                          {v.exampleVi ? ` — ${v.exampleVi}` : ""}
                        </p>
                      )}
                    </div>
                  ))}
                </div>
              )}
            </div>
          )}
        </div>

        {/* Footer */}
        <div className="px-4 sm:px-6 py-3.5 bg-white border-t border-slate-200 flex flex-wrap items-center justify-between gap-2 shrink-0">
          <button
            type="button"
            onClick={onClose}
            className="px-4 py-2 rounded-xl border border-slate-200 hover:bg-slate-50 text-xs font-bold text-slate-700 cursor-pointer"
          >
            Đóng
          </button>
          <div className="flex flex-wrap items-center gap-2">
            {onEditTest && (
              <button
                type="button"
                onClick={() => {
                  onClose();
                  onEditTest(test);
                }}
                className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl border border-amber-200 bg-amber-50 hover:bg-amber-100 text-amber-800 text-xs font-bold cursor-pointer"
              >
                <Edit3 className="w-3.5 h-3.5" />
                <span>Chỉnh sửa thông tin</span>
              </button>
            )}
            <button
              type="button"
              onClick={() => {
                onClose();
                onOpenAudit(test);
              }}
              className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-extrabold cursor-pointer shadow-xs"
            >
              <ClipboardCheck className="w-4 h-4" />
              <span>Mở Kiểm duyệt đề thi</span>
            </button>
          </div>
        </div>
      </div>
    </div>
  );
};

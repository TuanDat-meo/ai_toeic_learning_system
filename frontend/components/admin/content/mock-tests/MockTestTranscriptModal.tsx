"use client";

import React, { useMemo, useState } from "react";
import { TestItem, PracticeQuestion, normalizeToeicPart } from "@/app/admin/content/mock-tests/types";
import { extractYearAndTestFromText, normalizeMockMediaUrl } from "@/lib/mockTestImportParser";
import { AudioWaveformPlayer } from "@/components/common/AudioWaveformPlayer";
import { X, FileText, Search } from "lucide-react";

interface MockTestTranscriptModalProps {
  test: TestItem;
  questions: PracticeQuestion[];
  onClose: () => void;
}

export const MockTestTranscriptModal: React.FC<MockTestTranscriptModalProps> = ({
  test,
  questions,
  onClose,
}) => {
  const [transcriptSearch, setTranscriptSearch] = useState("");
  const [partFilter, setPartFilter] = useState<string>("ALL");
  const mediaCtx = useMemo(
    () => extractYearAndTestFromText(test.volId, test.title),
    [test.volId, test.title]
  );

  const filteredQuestions = useMemo(() => {
    const query = transcriptSearch.trim().toLowerCase();
    return questions
      .map((q, idx) => ({ q, idx }))
      .filter(({ q, idx }) => {
        const qPart = normalizeToeicPart(q.part);
        if (partFilter !== "ALL" && qPart !== partFilter) return false;
        if (!query) return true;
        const qNum = String(q.questionNum || idx + 1);
        return (
          qNum.includes(query) ||
          (q.questionText || "").toLowerCase().includes(query) ||
          (q.transcript || "").toLowerCase().includes(query) ||
          (q.passage || "").toLowerCase().includes(query) ||
          (q.translation || "").toLowerCase().includes(query) ||
          (q.bilingualPassage || "").toLowerCase().includes(query) ||
          (q.explanation || "").toLowerCase().includes(query)
        );
      });
  }, [questions, partFilter, transcriptSearch]);

  return (
    <div className="fixed inset-0 z-50 bg-slate-900/60 backdrop-blur-xs flex items-center justify-center p-3 sm:p-5">
      <div className="bg-white rounded-3xl max-w-3xl w-full max-h-[88vh] flex flex-col shadow-2xl overflow-hidden border border-slate-200 animate-in fade-in duration-200">
        <div className="bg-slate-900 text-white p-4 sm:p-5 flex items-center justify-between gap-3">
          <div className="flex items-center gap-3 min-w-0">
            <div className="w-9 h-9 rounded-xl bg-white/10 flex items-center justify-center text-white shrink-0">
              <FileText className="w-5 h-5" />
            </div>
            <div className="min-w-0">
              <h3 className="font-bold text-base sm:text-lg truncate">
                Đáp án &amp; Lời thoại (Transcript): {test.title}
              </h3>
              <p className="text-xs text-slate-400">
                Tra cứu nhanh {questions.length} câu hỏi, audio, đáp án và dịch nghĩa chi tiết
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="w-8 h-8 rounded-lg bg-white/10 hover:bg-white/20 text-white flex items-center justify-center cursor-pointer shrink-0"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {/* Ô tìm kiếm transcript & lọc Part */}
        <div className="p-4 bg-slate-50 border-b border-slate-200 space-y-2.5">
          <div className="relative">
            <Search className="w-4 h-4 text-slate-400 absolute left-3.5 top-1/2 -translate-y-1/2" />
            <input
              type="text"
              placeholder="Tìm theo số câu, nội dung câu hỏi, từ khóa transcript..."
              value={transcriptSearch}
              onChange={(e) => setTranscriptSearch(e.target.value)}
              className="w-full pl-10 pr-4 py-2 bg-white rounded-xl border border-slate-200 text-xs focus:outline-none focus:border-blue-500"
            />
          </div>
          <div className="flex flex-wrap gap-1.5">
            {["ALL", "Part 1", "Part 2", "Part 3", "Part 4", "Part 5", "Part 6", "Part 7"].map((p) => (
              <button
                key={p}
                type="button"
                onClick={() => setPartFilter(p)}
                className={`px-2.5 py-1 rounded-lg text-[11px] font-bold transition cursor-pointer ${
                  partFilter === p
                    ? "bg-blue-600 text-white"
                    : "bg-white border border-slate-200 text-slate-600 hover:bg-slate-100"
                }`}
              >
                {p === "ALL" ? "Tất cả (7 Part)" : p}
              </button>
            ))}
          </div>
        </div>

        <div className="flex-1 overflow-y-auto p-5 space-y-4 custom-scrollbar">
          {filteredQuestions.length === 0 ? (
            <div className="py-12 text-center text-xs text-slate-500 font-semibold">
              Không có câu hỏi hoặc transcript nào phù hợp với bộ lọc.
            </div>
          ) : (
            filteredQuestions.map(({ q, idx }) => {
              const qPart = normalizeToeicPart(q.part);
              const qNum = q.questionNum || idx + 1;
              const resolvedAudio = q.audioUrl
                ? normalizeMockMediaUrl(q.audioUrl, mediaCtx) || q.audioUrl
                : null;
              const transcriptText = q.transcript || (["Part 1", "Part 2", "Part 3", "Part 4"].includes(qPart) ? q.passage : "");
              const translationText = q.translation || q.bilingualPassage || "";

              return (
                <div key={q.id} className="bg-slate-50/70 rounded-2xl p-4 border border-slate-200 space-y-2.5">
                  <div className="flex items-center justify-between gap-2 flex-wrap">
                    <span className="font-bold text-xs text-blue-700 bg-blue-50 px-2.5 py-1 rounded-full border border-blue-200">
                      Câu {qNum} ({qPart})
                    </span>
                    <span className="font-black text-xs text-emerald-700 bg-emerald-50 px-3 py-1 rounded-full border border-emerald-200">
                      Đáp án đúng: {q.correctAnswer}
                    </span>
                  </div>

                  {resolvedAudio && (
                    <AudioWaveformPlayer
                      audioUrl={resolvedAudio}
                      showSpeedControl={true}
                      showReplayButton={true}
                      title={`Audio ${qPart} • Câu ${qNum}`}
                    />
                  )}

                  <p className="text-xs font-semibold text-slate-900">{q.questionText}</p>

                  {transcriptText && (
                    <div className="bg-white p-3 rounded-xl border border-slate-200/80 text-xs space-y-1">
                      <p className="font-bold text-slate-800">Transcript / Đoạn văn:</p>
                      <p className="italic text-slate-700 whitespace-pre-line">{transcriptText}</p>
                      {translationText && (
                        <p className="text-slate-500 pt-1 border-t border-slate-100 whitespace-pre-line">{translationText}</p>
                      )}
                    </div>
                  )}

                  {q.explanation && (
                    <div className="text-xs text-slate-600 bg-white p-3 rounded-xl border border-slate-200/80">
                      <span className="font-bold text-slate-800">Giải thích:</span> {q.explanation}
                    </div>
                  )}
                </div>
              );
            })
          )}
        </div>
      </div>
    </div>
  );
};

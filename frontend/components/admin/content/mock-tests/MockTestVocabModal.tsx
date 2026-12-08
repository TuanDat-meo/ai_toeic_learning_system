"use client";

import React, { useMemo, useState } from "react";
import { TestItem, PracticeQuestion } from "@/app/admin/content/mock-tests/types";
import { X, Languages, Bookmark, Search, Loader2, BookOpen } from "lucide-react";

interface MockTestVocabModalProps {
  test: TestItem;
  questions?: PracticeQuestion[];
  isLoading?: boolean;
  savedVocabBag: string[];
  onToggleSaveVocab: (word: string) => void;
  onClose: () => void;
}

interface NormalizedVocabEntry {
  word: string;
  pos?: string;
  ipa?: string;
  meaning?: string;
  exampleEn?: string;
  exampleVi?: string;
  part?: string;
}

export const MockTestVocabModal: React.FC<MockTestVocabModalProps> = ({
  test,
  questions = [],
  isLoading = false,
  savedVocabBag,
  onToggleSaveVocab,
  onClose,
}) => {
  const [searchTerm, setSearchTerm] = useState("");
  const [onlySaved, setOnlySaved] = useState(false);

  const vocabItems = useMemo(() => {
    const seen = new Set<string>();
    const list: NormalizedVocabEntry[] = [];

    const pushRaw = (
      raw: {
        word?: string;
        pos?: string;
        ipa?: string;
        meaning?: string;
        example?: string | { en?: string; vi?: string };
      },
      part?: string
    ) => {
      const w = (raw?.word || "").trim();
      if (!w) return;
      const key = w.toLowerCase();
      if (seen.has(key)) return;
      seen.add(key);
      list.push({
        word: w,
        pos: raw.pos,
        ipa: raw.ipa,
        meaning: raw.meaning,
        exampleEn: typeof raw.example === "string" ? raw.example : raw.example?.en,
        exampleVi: typeof raw.example === "object" ? raw.example?.vi : undefined,
        part,
      });
    };

    (test.keyVocab || []).forEach((v: any) => pushRaw(v));
    questions.forEach((q) => {
      (q.vocabList || []).forEach((v) => pushRaw(v, q.part));
    });
    return list;
  }, [test.keyVocab, questions]);

  const filteredVocab = useMemo(() => {
    const query = searchTerm.trim().toLowerCase();
    return vocabItems.filter((item) => {
      if (onlySaved && !savedVocabBag.includes(item.word)) return false;
      if (!query) return true;
      return (
        item.word.toLowerCase().includes(query) ||
        (item.meaning || "").toLowerCase().includes(query) ||
        (item.exampleEn || "").toLowerCase().includes(query)
      );
    });
  }, [vocabItems, searchTerm, onlySaved, savedVocabBag]);

  return (
    <div className="fixed inset-0 z-50 bg-slate-900/60 backdrop-blur-xs flex items-center justify-center p-3 sm:p-5">
      <div className="bg-white rounded-3xl max-w-2xl w-full max-h-[86vh] flex flex-col shadow-2xl overflow-hidden border border-slate-200 animate-in fade-in duration-200">
        <div className="bg-gradient-to-r from-indigo-700 to-blue-700 text-white p-4 sm:p-5 flex items-center justify-between gap-3">
          <div className="flex items-center gap-3 min-w-0">
            <div className="w-9 h-9 rounded-xl bg-white/15 flex items-center justify-center text-white shrink-0">
              <Languages className="w-5 h-5" />
            </div>
            <div className="min-w-0">
              <h3 className="font-bold text-base sm:text-lg truncate">
                Sổ từ vựng trọng tâm: {test.title}
              </h3>
              <p className="text-xs text-indigo-100">
                {vocabItems.length} từ vựng cốt lõi • Đã lưu {savedVocabBag.length} từ vào giỏ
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

        {/* Filter & Search Bar */}
        <div className="p-3.5 sm:p-4 bg-slate-50 border-b border-slate-200 flex flex-col sm:flex-row gap-2.5">
          <div className="relative flex-1">
            <Search className="w-4 h-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
            <input
              type="text"
              value={searchTerm}
              onChange={(e) => setSearchTerm(e.target.value)}
              placeholder="Tìm từ vựng, nghĩa tiếng Việt..."
              className="w-full pl-9 pr-3 py-2 rounded-xl border border-slate-200 bg-white text-xs focus:outline-none focus:border-indigo-500"
            />
          </div>
          <button
            type="button"
            onClick={() => setOnlySaved((prev) => !prev)}
            className={`inline-flex items-center justify-center gap-1.5 px-3.5 py-2 rounded-xl text-xs font-bold border transition cursor-pointer shrink-0 ${
              onlySaved
                ? "bg-amber-100 border-amber-300 text-amber-800"
                : "bg-white border-slate-200 text-slate-600 hover:bg-slate-100"
            }`}
          >
            <Bookmark className={`w-3.5 h-3.5 ${onlySaved ? "fill-amber-600 text-amber-600" : ""}`} />
            <span>Đã lưu ({savedVocabBag.length})</span>
          </button>
        </div>

        <div className="flex-1 overflow-y-auto p-5 space-y-3.5 custom-scrollbar">
          {isLoading ? (
            <div className="py-12 text-center space-y-2 text-slate-500">
              <Loader2 className="w-7 h-7 animate-spin mx-auto text-indigo-600" />
              <p className="text-xs font-semibold">Đang tổng hợp từ vựng từ bộ câu hỏi...</p>
            </div>
          ) : filteredVocab.length === 0 ? (
            <div className="py-12 text-center space-y-2 text-slate-500">
              <BookOpen className="w-9 h-9 mx-auto text-slate-300" />
              <p className="text-sm font-semibold">
                {onlySaved
                  ? "Bạn chưa lưu từ vựng nào trong giỏ từ."
                  : searchTerm.trim()
                    ? "Không tìm thấy từ vựng phù hợp."
                    : "Đề thi này chưa có dữ liệu từ vựng trọng tâm."}
              </p>
            </div>
          ) : (
            filteredVocab.map((item, idx) => {
              const isSaved = savedVocabBag.includes(item.word);

              return (
                <div
                  key={`${item.word}-${idx}`}
                  className="p-4 rounded-2xl border border-slate-200 bg-slate-50 hover:bg-white hover:border-indigo-200 transition flex items-start justify-between gap-4"
                >
                  <div className="space-y-1 min-w-0">
                    <div className="flex items-center gap-2 flex-wrap">
                      <span className="font-extrabold text-sm text-slate-900">{item.word}</span>
                      {item.ipa && (
                        <span className="text-xs font-mono text-indigo-600 font-semibold">{item.ipa}</span>
                      )}
                      {item.pos && (
                        <span className="text-[10px] uppercase font-bold px-1.5 py-0.5 rounded-md bg-slate-200 text-slate-700">
                          {item.pos}
                        </span>
                      )}
                      {item.part && (
                        <span className="text-[10px] font-bold px-1.5 py-0.5 rounded-md bg-blue-50 text-blue-700 border border-blue-100">
                          {item.part}
                        </span>
                      )}
                    </div>
                    {item.meaning && <p className="text-xs text-slate-700 font-medium">{item.meaning}</p>}
                    {item.exampleEn && (
                      <p className="text-xs italic text-slate-500 font-sans">Ví dụ: &quot;{item.exampleEn}&quot;</p>
                    )}
                    {item.exampleVi && (
                      <p className="text-[11px] text-slate-500 font-sans">↳ {item.exampleVi}</p>
                    )}
                  </div>

                  <button
                    type="button"
                    onClick={() => onToggleSaveVocab(item.word)}
                    title={isSaved ? "Bỏ khỏi giỏ từ vựng" : "Lưu vào giỏ từ vựng"}
                    className={`p-2 rounded-xl transition cursor-pointer shrink-0 ${
                      isSaved
                        ? "bg-amber-100 text-amber-700 hover:bg-amber-200"
                        : "bg-white border border-slate-200 text-slate-400 hover:text-indigo-600 hover:bg-slate-50"
                    }`}
                  >
                    <Bookmark className={`w-4 h-4 ${isSaved ? "fill-amber-600" : ""}`} />
                  </button>
                </div>
              );
            })
          )}
        </div>
      </div>
    </div>
  );
};

"use client";

import React, { useMemo, useState } from "react";
import {
  BookOpen,
  Check,
  Flame,
  Layers,
  ListChecks,
  Play,
  Search,
  Shuffle,
  SlidersHorizontal,
  Sparkles,
  X,
} from "lucide-react";
import type { GrammarQuestionItem, GrammarTopicItem } from "@/app/admin/content/grammar/types";

export type GrammarPracticeModeKey = "SINGLE_SET" | "ALL_SETS" | "MIXED_SETS" | "ADVANCED_TRAPS";
export type GrammarQuestionFilterKey = "ALL" | "TRAPS_ONLY" | "HARD_ONLY" | "PART_5" | "PART_6";

export interface GrammarPracticeLaunchConfig {
  title: string;
  questions: GrammarQuestionItem[];
  activeTopic: GrammarTopicItem | null;
  mode: "PRACTICE" | "MIXED";
  practiceMode: "PRACTICE" | "TEST";
  shuffle: boolean;
  showExplanationImmediately: boolean;
}

interface GrammarAdvancedPracticePanelProps {
  topics: GrammarTopicItem[];
  onLaunchPractice: (config: GrammarPracticeLaunchConfig) => void;
}

function shuffleArray<T>(items: T[]): T[] {
  const copy = [...items];
  for (let i = copy.length - 1; i > 0; i -= 1) {
    const j = Math.floor(Math.random() * (i + 1));
    [copy[i], copy[j]] = [copy[j], copy[i]];
  }
  return copy;
}

function enrichTopicQuestions(topic: GrammarTopicItem): GrammarQuestionItem[] {
  const title = topic.titleVi || topic.title || topic.code || "Chuyên đề ngữ pháp";
  return (topic.questions || []).map((q) => ({
    ...q,
    topicId: topic.id,
    topicCode: topic.code,
    topicTitle: title,
  }));
}

function matchesQuestionFilter(q: GrammarQuestionItem, filter: GrammarQuestionFilterKey): boolean {
  if (filter === "ALL") return true;
  if (filter === "TRAPS_ONLY") return Boolean(q.trapNote && q.trapNote.trim().length > 0);
  if (filter === "HARD_ONLY") return String(q.difficulty || "").toUpperCase() === "HARD";
  if (filter === "PART_5") return String(q.part || "").toUpperCase().includes("5");
  if (filter === "PART_6") return String(q.part || "").toUpperCase().includes("6");
  return true;
}

export function GrammarAdvancedPracticePanel({
  topics,
  onLaunchPractice,
}: GrammarAdvancedPracticePanelProps) {
  const topicsWithQuestions = useMemo(
    () => topics.filter((t) => Array.isArray(t.questions) && t.questions.length > 0),
    [topics],
  );

  const totalQuestionCount = useMemo(
    () => topicsWithQuestions.reduce((sum, t) => sum + (t.questions?.length || 0), 0),
    [topicsWithQuestions],
  );

  const trapQuestionCount = useMemo(
    () =>
      topicsWithQuestions.reduce(
        (sum, t) =>
          sum + (t.questions || []).filter((q) => Boolean(q.trapNote && q.trapNote.trim().length > 0)).length,
        0,
      ),
    [topicsWithQuestions],
  );

  // Builder modal state
  const [builderOpen, setBuilderOpen] = useState(false);
  const [mode, setMode] = useState<GrammarPracticeModeKey>("MIXED_SETS");
  const [singleTopicId, setSingleTopicId] = useState<string>("");
  const [selectedTopicIds, setSelectedTopicIds] = useState<string[]>([]);
  const [topicSearch, setTopicSearch] = useState("");
  const [questionFilter, setQuestionFilter] = useState<GrammarQuestionFilterKey>("ALL");
  const [shuffleOrder, setShuffleOrder] = useState<boolean>(true);
  const [questionLimit, setQuestionLimit] = useState<number>(20); // 0 = ALL
  const [showExplanationImmediately, setShowExplanationImmediately] = useState<boolean>(true);

  const openBuilderWithMode = (targetMode: GrammarPracticeModeKey) => {
    setMode(targetMode);
    setTopicSearch("");

    if (targetMode === "SINGLE_SET") {
      if (!singleTopicId && topicsWithQuestions.length > 0) {
        setSingleTopicId(topicsWithQuestions[0].id);
      }
      setQuestionFilter("ALL");
      setShuffleOrder(false);
      setQuestionLimit(0);
      setShowExplanationImmediately(true);
    } else if (targetMode === "ALL_SETS") {
      setQuestionFilter("ALL");
      setShuffleOrder(true);
      setQuestionLimit(30);
      setShowExplanationImmediately(true);
    } else if (targetMode === "MIXED_SETS") {
      if (selectedTopicIds.length < 2 && topicsWithQuestions.length >= 2) {
        setSelectedTopicIds(topicsWithQuestions.slice(0, Math.min(3, topicsWithQuestions.length)).map((t) => t.id));
      } else if (selectedTopicIds.length === 0 && topicsWithQuestions.length > 0) {
        setSelectedTopicIds(topicsWithQuestions.map((t) => t.id));
      }
      setQuestionFilter("ALL");
      setShuffleOrder(true);
      setQuestionLimit(20);
      setShowExplanationImmediately(true);
    } else if (targetMode === "ADVANCED_TRAPS") {
      setQuestionFilter(trapQuestionCount > 0 ? "TRAPS_ONLY" : "HARD_ONLY");
      setShuffleOrder(true);
      setQuestionLimit(20);
      setShowExplanationImmediately(false);
    }

    setBuilderOpen(true);
  };

  const filteredTopicsForPicker = useMemo(() => {
    const q = topicSearch.trim().toLowerCase();
    if (!q) return topicsWithQuestions;
    return topicsWithQuestions.filter((t) => {
      const titleVi = (t.titleVi || t.title || "").toLowerCase();
      const titleEn = (t.titleEn || t.englishTitle || "").toLowerCase();
      const code = (t.code || "").toLowerCase();
      return titleVi.includes(q) || titleEn.includes(q) || code.includes(q);
    });
  }, [topicsWithQuestions, topicSearch]);

  const effectiveSingleTopic = useMemo(() => {
    if (singleTopicId) {
      const found = topicsWithQuestions.find((t) => t.id === singleTopicId);
      if (found) return found;
    }
    return topicsWithQuestions[0] || null;
  }, [topicsWithQuestions, singleTopicId]);

  const candidatePool = useMemo(() => {
    let sourceTopics: GrammarTopicItem[] = [];
    if (mode === "SINGLE_SET") {
      sourceTopics = effectiveSingleTopic ? [effectiveSingleTopic] : [];
    } else if (mode === "MIXED_SETS") {
      const selectedSet = new Set(selectedTopicIds);
      sourceTopics = topicsWithQuestions.filter((t) => selectedSet.has(t.id));
    } else {
      sourceTopics = topicsWithQuestions;
    }

    const allQuestions = sourceTopics.flatMap(enrichTopicQuestions);
    const filtered = allQuestions.filter((q) => matchesQuestionFilter(q, questionFilter));
    return {
      topicCount: sourceTopics.length,
      questions: filtered,
    };
  }, [mode, effectiveSingleTopic, selectedTopicIds, topicsWithQuestions, questionFilter]);

  const targetCount = useMemo(() => {
    if (questionLimit === 0) return candidatePool.questions.length;
    return Math.min(questionLimit, candidatePool.questions.length);
  }, [questionLimit, candidatePool.questions.length]);

  const toggleTopicSelection = (topicId: string) => {
    setSelectedTopicIds((prev) =>
      prev.includes(topicId) ? prev.filter((id) => id !== topicId) : [...prev, topicId],
    );
  };

  const applyQuickPreset = (preset: "ALL" | "NONE" | "PART_5" | "PART_6" | "UNMASTERED") => {
    if (preset === "ALL") {
      setSelectedTopicIds(topicsWithQuestions.map((t) => t.id));
      return;
    }
    if (preset === "NONE") {
      setSelectedTopicIds([]);
      return;
    }
    if (preset === "PART_5") {
      setSelectedTopicIds(
        topicsWithQuestions
          .filter((t) => String(t.part || "").includes("5"))
          .map((t) => t.id),
      );
      return;
    }
    if (preset === "PART_6") {
      setSelectedTopicIds(
        topicsWithQuestions
          .filter((t) => String(t.part || "").includes("6"))
          .map((t) => t.id),
      );
      return;
    }
    if (preset === "UNMASTERED") {
      setSelectedTopicIds(
        topicsWithQuestions
          .filter((t) => t.learningStatus !== "ĐÃ ĐẠT" && t.learningStatus !== "ĐÃ GHI NHỚ")
          .map((t) => t.id),
      );
    }
  };

  const handleStart = () => {
    if (candidatePool.questions.length === 0) return;

    const prepared = shuffleOrder ? shuffleArray(candidatePool.questions) : [...candidatePool.questions];
    const finalQuestions = questionLimit > 0 ? prepared.slice(0, questionLimit) : prepared;

    let sessionTitle = "";
    if (mode === "SINGLE_SET" && effectiveSingleTopic) {
      sessionTitle = `Luyện theo bộ: ${effectiveSingleTopic.titleVi || effectiveSingleTopic.title} (${finalQuestions.length} câu)`;
    } else if (mode === "ALL_SETS") {
      sessionTitle = `Luyện toàn bộ ngữ pháp (${finalQuestions.length} câu)`;
    } else if (mode === "MIXED_SETS") {
      sessionTitle = `Xáo trộn ${candidatePool.topicCount} bộ ngữ pháp (${finalQuestions.length} câu)`;
    } else {
      sessionTitle = `Luyện nâng cao & Bẫy đề thi (${finalQuestions.length} câu)`;
    }

    setBuilderOpen(false);
    onLaunchPractice({
      title: sessionTitle,
      questions: finalQuestions,
      activeTopic: mode === "SINGLE_SET" ? effectiveSingleTopic : null,
      mode: mode === "SINGLE_SET" ? "PRACTICE" : "MIXED",
      practiceMode: showExplanationImmediately ? "PRACTICE" : "TEST",
      shuffle: shuffleOrder,
      showExplanationImmediately,
    });
  };

  if (topicsWithQuestions.length === 0) {
    return null;
  }

  const modeCards: Array<{
    key: GrammarPracticeModeKey;
    title: string;
    subtitle: string;
    badge: string;
    icon: React.ComponentType<{ className?: string }>;
    accent: string;
    iconBg: string;
  }> = [
    {
      key: "SINGLE_SET",
      title: "Theo từng bộ ngữ pháp",
      subtitle: "Chọn 1 chuyên đề cụ thể, lọc độ khó hoặc xáo trộn câu hỏi.",
      badge: `${topicsWithQuestions.length} bộ`,
      icon: BookOpen,
      accent: "hover:border-blue-400 hover:bg-blue-50/40",
      iconBg: "bg-blue-100 text-blue-700",
    },
    {
      key: "ALL_SETS",
      title: "Toàn bộ bộ ngữ pháp",
      subtitle: "Tổng hợp toàn bộ câu hỏi của mọi chuyên đề để rà soát kiến thức.",
      badge: `${totalQuestionCount} câu`,
      icon: Layers,
      accent: "hover:border-indigo-400 hover:bg-indigo-50/40",
      iconBg: "bg-indigo-100 text-indigo-700",
    },
    {
      key: "MIXED_SETS",
      title: "Xáo trộn nhiều bộ",
      subtitle: "Tự chọn nhiều chuyên đề & trộn ngẫu nhiên để luyện phản xạ đề thi.",
      badge: "Tùy chỉnh",
      icon: Shuffle,
      accent: "hover:border-emerald-400 hover:bg-emerald-50/40",
      iconBg: "bg-emerald-100 text-emerald-700",
    },
    {
      key: "ADVANCED_TRAPS",
      title: "Nâng cao & Bẫy đề thi",
      subtitle: "Tập trung câu bẫy thường gặp, câu khó & chế độ ẩn đáp án.",
      badge: trapQuestionCount > 0 ? `${trapQuestionCount} bẫy` : "Nâng cao",
      icon: Flame,
      accent: "hover:border-amber-400 hover:bg-amber-50/40",
      iconBg: "bg-amber-100 text-amber-700",
    },
  ];

  return (
    <>
      {/* Quick Launch Section */}
      <section className="rounded-2xl border border-slate-200/90 bg-white p-4 shadow-xs sm:p-5">
        <div className="mb-3.5 flex flex-col gap-2 sm:flex-row sm:items-center sm:justify-between">
          <div className="flex items-center gap-2">
            <span className="flex h-8 w-8 items-center justify-center rounded-xl bg-indigo-50 text-indigo-600">
              <Sparkles className="h-4 w-4" />
            </span>
            <div>
              <h2 className="text-sm font-extrabold text-slate-900 sm:text-base">
                Luyện Tập Ngữ Pháp Nâng Cao
              </h2>
              <p className="text-xs text-slate-500">
                Chọn chế độ luyện theo từng bộ, toàn bộ hoặc xáo trộn nhiều bộ ngữ pháp để tăng phản xạ Part 5 &amp; Part 6.
              </p>
            </div>
          </div>

          <button
            type="button"
            onClick={() => openBuilderWithMode("MIXED_SETS")}
            className="inline-flex min-h-9 shrink-0 cursor-pointer items-center justify-center gap-1.5 rounded-xl border border-indigo-200 bg-indigo-50 px-3.5 py-2 text-xs font-bold text-indigo-700 transition hover:bg-indigo-100"
          >
            <SlidersHorizontal className="h-3.5 w-3.5" />
            <span>Tùy chỉnh bài luyện</span>
          </button>
        </div>

        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 xl:grid-cols-4">
          {modeCards.map((card) => {
            const IconComp = card.icon;
            return (
              <button
                key={card.key}
                type="button"
                onClick={() => openBuilderWithMode(card.key)}
                className={`group flex cursor-pointer flex-col justify-between rounded-2xl border border-slate-200/90 bg-slate-50/40 p-3.5 text-left transition-all ${card.accent}`}
              >
                <div className="flex items-start justify-between gap-2">
                  <span className={`flex h-9 w-9 shrink-0 items-center justify-center rounded-xl ${card.iconBg}`}>
                    <IconComp className="h-4 w-4" />
                  </span>
                  <span className="rounded-full border border-slate-200 bg-white px-2 py-0.5 text-[10px] font-extrabold text-slate-700">
                    {card.badge}
                  </span>
                </div>
                <div className="mt-3">
                  <h3 className="text-xs font-extrabold text-slate-900 sm:text-sm group-hover:text-blue-700 transition-colors">
                    {card.title}
                  </h3>
                  <p className="mt-1 line-clamp-2 text-[11px] leading-relaxed text-slate-500">
                    {card.subtitle}
                  </p>
                </div>
              </button>
            );
          })}
        </div>
      </section>

      {/* Builder Modal */}
      {builderOpen && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/60 backdrop-blur-xs p-4 animate-in fade-in duration-150 font-sans">
          <div className="relative flex max-h-[90vh] w-full max-w-3xl flex-col overflow-hidden rounded-3xl border border-slate-200 bg-white shadow-2xl">
            {/* Modal Header */}
            <div className="flex items-center justify-between border-b border-slate-100 px-5 py-4 sm:px-6">
              <div className="flex items-center gap-2.5">
                <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-blue-600 text-white shadow-xs">
                  <Shuffle className="h-4 w-4" />
                </span>
                <div>
                  <h3 className="text-base font-extrabold text-slate-900">
                    Thiết Lập Bài Luyện Tập Ngữ Pháp
                  </h3>
                  <p className="text-xs text-slate-500">
                    Tùy chọn bộ chuyên đề, bộ lọc câu hỏi và chế độ kiểm tra
                  </p>
                </div>
              </div>
              <button
                type="button"
                onClick={() => setBuilderOpen(false)}
                aria-label="Đóng cửa sổ thiết lập"
                className="flex h-8 w-8 cursor-pointer items-center justify-center rounded-full bg-slate-100 text-slate-500 transition hover:bg-slate-200"
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            {/* Modal Body */}
            <div className="flex-1 space-y-5 overflow-y-auto p-5 sm:p-6 custom-scrollbar">
              {/* Mode Switcher Tabs */}
              <div className="grid grid-cols-2 gap-1.5 rounded-2xl border border-slate-200/80 bg-slate-100 p-1.5 sm:grid-cols-4">
                {(
                  [
                    { key: "SINGLE_SET", label: "Từng bộ" },
                    { key: "ALL_SETS", label: "Toàn bộ" },
                    { key: "MIXED_SETS", label: "Xáo trộn nhiều bộ" },
                    { key: "ADVANCED_TRAPS", label: "Nâng cao & Bẫy" },
                  ] as const
                ).map((tab) => {
                  const active = mode === tab.key;
                  return (
                    <button
                      key={tab.key}
                      type="button"
                      onClick={() => openBuilderWithMode(tab.key)}
                      className={`cursor-pointer rounded-xl px-3 py-2 text-xs font-bold transition-all ${
                        active
                          ? "bg-white text-blue-700 shadow-xs ring-1 ring-slate-200/80"
                          : "text-slate-600 hover:bg-white/60 hover:text-slate-900"
                      }`}
                    >
                      {tab.label}
                    </button>
                  );
                })}
              </div>

              {/* Topic Selector for SINGLE_SET or MIXED_SETS */}
              {(mode === "SINGLE_SET" || mode === "MIXED_SETS") && (
                <div className="space-y-3 rounded-2xl border border-slate-200/90 bg-slate-50/60 p-4">
                  <div className="flex flex-col gap-2 sm:flex-row sm:items-center sm:justify-between">
                    <span className="flex items-center gap-1.5 text-xs font-extrabold text-slate-800">
                      <ListChecks className="h-4 w-4 text-blue-600" />
                      {mode === "SINGLE_SET"
                        ? "Chọn 1 bộ ngữ pháp muốn luyện"
                        : `Chọn các bộ ngữ pháp muốn xáo trộn (${selectedTopicIds.length}/${topicsWithQuestions.length})`}
                    </span>

                    {mode === "MIXED_SETS" && (
                      <div className="flex flex-wrap items-center gap-1.5">
                        {(
                          [
                            { id: "ALL", label: "Tất cả" },
                            { id: "PART_5", label: "Part 5" },
                            { id: "PART_6", label: "Part 6" },
                            { id: "UNMASTERED", label: "Chưa đạt" },
                            { id: "NONE", label: "Bỏ chọn" },
                          ] as const
                        ).map((preset) => (
                          <button
                            key={preset.id}
                            type="button"
                            onClick={() => applyQuickPreset(preset.id)}
                            className="cursor-pointer rounded-lg border border-slate-200 bg-white px-2.5 py-1 text-[11px] font-bold text-slate-600 transition hover:border-blue-300 hover:text-blue-700"
                          >
                            {preset.label}
                          </button>
                        ))}
                      </div>
                    )}
                  </div>

                  {/* Search inside topics */}
                  <div className="relative">
                    <Search className="pointer-events-none absolute left-3 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-slate-400" />
                    <input
                      type="text"
                      value={topicSearch}
                      onChange={(e) => setTopicSearch(e.target.value)}
                      placeholder="Tìm chuyên đề theo tên hoặc mã..."
                      className="w-full rounded-xl border border-slate-200 bg-white py-2 pl-9 pr-3 text-xs text-slate-800 placeholder:text-slate-400 focus:border-blue-500 focus:outline-hidden"
                    />
                  </div>

                  {/* Topic list */}
                  <div className="grid max-h-52 grid-cols-1 gap-2 overflow-y-auto pr-1 sm:grid-cols-2 custom-scrollbar">
                    {filteredTopicsForPicker.map((topic) => {
                      const isSelected =
                        mode === "SINGLE_SET"
                          ? effectiveSingleTopic?.id === topic.id
                          : selectedTopicIds.includes(topic.id);
                      const qCount = topic.questions?.length || 0;

                      return (
                        <button
                          key={topic.id}
                          type="button"
                          onClick={() => {
                            if (mode === "SINGLE_SET") {
                              setSingleTopicId(topic.id);
                            } else {
                              toggleTopicSelection(topic.id);
                            }
                          }}
                          className={`flex cursor-pointer items-center justify-between gap-2 rounded-xl border p-2.5 text-left transition-all ${
                            isSelected
                              ? "border-blue-500 bg-blue-50/80 ring-1 ring-blue-500/20"
                              : "border-slate-200 bg-white hover:border-slate-300"
                          }`}
                        >
                          <div className="flex min-w-0 items-center gap-2.5">
                            <span
                              className={`flex h-5 w-5 shrink-0 items-center justify-center rounded-md border text-white transition ${
                                isSelected
                                  ? "border-blue-600 bg-blue-600"
                                  : "border-slate-300 bg-white"
                              }`}
                            >
                              {isSelected && <Check className="h-3.5 w-3.5" />}
                            </span>
                            <div className="min-w-0">
                              <p className="truncate text-xs font-bold text-slate-800">
                                {topic.titleVi || topic.title}
                              </p>
                              <p className="truncate text-[10px] text-slate-500">
                                {topic.code} · {topic.part || "Part 5-6"}
                              </p>
                            </div>
                          </div>
                          <span className="shrink-0 rounded-md bg-slate-100 px-2 py-0.5 font-mono text-[10px] font-bold text-slate-700">
                            {qCount} câu
                          </span>
                        </button>
                      );
                    })}
                  </div>
                </div>
              )}

              {/* Settings Grid */}
              <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
                {/* Question Filter */}
                <div className="space-y-2">
                  <label className="block text-xs font-extrabold text-slate-700">
                    Lọc loại câu hỏi
                  </label>
                  <select
                    value={questionFilter}
                    onChange={(e) => setQuestionFilter(e.target.value as GrammarQuestionFilterKey)}
                    className="w-full cursor-pointer rounded-xl border border-slate-200 bg-white px-3 py-2.5 text-xs font-semibold text-slate-700 focus:border-blue-500 focus:outline-hidden"
                  >
                    <option value="ALL">Tất cả câu hỏi phù hợp</option>
                    <option value="TRAPS_ONLY">Chỉ câu có bẫy đề thi (Nâng cao)</option>
                    <option value="HARD_ONLY">Chỉ câu độ khó Cao (Hard)</option>
                    <option value="PART_5">Chỉ câu Part 5 (Điền khuyết câu)</option>
                    <option value="PART_6">Chỉ câu Part 6 (Điền khuyết đoạn)</option>
                  </select>
                </div>

                {/* Question Limit */}
                <div className="space-y-2">
                  <label className="block text-xs font-extrabold text-slate-700">
                    Số lượng câu hỏi
                  </label>
                  <div className="flex flex-wrap gap-1.5">
                    {[10, 20, 30, 50, 0].map((limitVal) => {
                      const active = questionLimit === limitVal;
                      return (
                        <button
                          key={limitVal}
                          type="button"
                          onClick={() => setQuestionLimit(limitVal)}
                          className={`cursor-pointer rounded-xl border px-3 py-2 text-xs font-bold transition ${
                            active
                              ? "border-blue-600 bg-blue-600 text-white shadow-xs"
                              : "border-slate-200 bg-white text-slate-700 hover:border-slate-300"
                          }`}
                        >
                          {limitVal === 0 ? "Tất cả" : `${limitVal} câu`}
                        </button>
                      );
                    })}
                  </div>
                </div>

                {/* Order */}
                <div className="space-y-2">
                  <label className="block text-xs font-extrabold text-slate-700">
                    Thứ tự câu hỏi
                  </label>
                  <div className="grid grid-cols-2 gap-2">
                    <button
                      type="button"
                      onClick={() => setShuffleOrder(true)}
                      className={`cursor-pointer rounded-xl border px-3 py-2 text-xs font-bold transition ${
                        shuffleOrder
                          ? "border-blue-600 bg-blue-50 text-blue-700"
                          : "border-slate-200 bg-white text-slate-600 hover:border-slate-300"
                      }`}
                    >
                      Xáo trộn ngẫu nhiên
                    </button>
                    <button
                      type="button"
                      onClick={() => setShuffleOrder(false)}
                      className={`cursor-pointer rounded-xl border px-3 py-2 text-xs font-bold transition ${
                        !shuffleOrder
                          ? "border-blue-600 bg-blue-50 text-blue-700"
                          : "border-slate-200 bg-white text-slate-600 hover:border-slate-300"
                      }`}
                    >
                      Theo thứ tự chuẩn
                    </button>
                  </div>
                </div>

                {/* Practice Mode: Ôn luyện vs Test ngữ pháp */}
                <div className="space-y-2">
                  <label className="block text-xs font-extrabold text-slate-700">
                    Chế độ làm bài
                  </label>
                  <div className="grid grid-cols-2 gap-2">
                    <button
                      type="button"
                      onClick={() => setShowExplanationImmediately(true)}
                      className={`cursor-pointer rounded-xl border px-3 py-2 text-xs font-bold transition text-left ${
                        showExplanationImmediately
                          ? "border-emerald-600 bg-emerald-50 text-emerald-800"
                          : "border-slate-200 bg-white text-slate-600 hover:border-slate-300"
                      }`}
                    >
                      <span className="block">Ôn luyện</span>
                      <span className="block text-[10px] font-medium opacity-80">
                        Chọn xong hiện đáp án ngay
                      </span>
                    </button>
                    <button
                      type="button"
                      onClick={() => setShowExplanationImmediately(false)}
                      className={`cursor-pointer rounded-xl border px-3 py-2 text-xs font-bold transition text-left ${
                        !showExplanationImmediately
                          ? "border-indigo-600 bg-indigo-50 text-indigo-800"
                          : "border-slate-200 bg-white text-slate-600 hover:border-slate-300"
                      }`}
                    >
                      <span className="block">Test ngữ pháp</span>
                      <span className="block text-[10px] font-medium opacity-80">
                        Nộp bài mới chấm &amp; đánh dấu vàng
                      </span>
                    </button>
                  </div>
                </div>
              </div>
            </div>

            {/* Modal Footer */}
            <div className="flex flex-col gap-3 border-t border-slate-100 bg-slate-50/70 px-5 py-4 sm:flex-row sm:items-center sm:justify-between sm:px-6">
              <div className="text-xs text-slate-600">
                {candidatePool.questions.length > 0 ? (
                  <span>
                    Tìm thấy <strong className="text-slate-900">{candidatePool.questions.length}</strong> câu hỏi từ{" "}
                    <strong className="text-slate-900">{candidatePool.topicCount}</strong> chuyên đề · Sẽ luyện{" "}
                    <strong className="text-blue-700">{targetCount} câu</strong>
                  </span>
                ) : (
                  <span className="font-semibold text-rose-600">
                    Không có câu hỏi nào khớp với bộ lọc hiện tại. Hãy thử đổi chuyên đề hoặc bộ lọc.
                  </span>
                )}
              </div>

              <div className="flex items-center justify-end gap-2.5">
                <button
                  type="button"
                  onClick={() => setBuilderOpen(false)}
                  className="cursor-pointer rounded-xl border border-slate-200 bg-white px-4 py-2.5 text-xs font-bold text-slate-700 transition hover:bg-slate-100"
                >
                  Hủy
                </button>
                <button
                  type="button"
                  disabled={targetCount === 0}
                  onClick={handleStart}
                  className="inline-flex cursor-pointer items-center gap-1.5 rounded-xl bg-blue-600 px-5 py-2.5 text-xs font-bold text-white shadow-xs transition hover:bg-blue-700 disabled:cursor-not-allowed disabled:opacity-50"
                >
                  <Play className="h-3.5 w-3.5" />
                  <span>Bắt đầu luyện tập ({targetCount} câu)</span>
                </button>
              </div>
            </div>
          </div>
        </div>
      )}
    </>
  );
}

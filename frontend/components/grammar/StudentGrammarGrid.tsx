"use client";

import React, { useEffect, useState, useMemo } from "react";
import { useRouter } from "next/navigation";
import {
  Search,
  AlertTriangle,
  Layers,
  SlidersHorizontal,
  Bookmark,
  X,
  Target,
  BookOpen,
  FileText,
  RotateCcw,
  ChevronDown,
  CheckCircle2,
  Gauge,
  ArrowUpDown,
} from "lucide-react";
import { GrammarTopicItem } from "@/app/admin/content/grammar/types";
import { StudentCardProgressAction } from "@/components/common/StudentCardProgressAction";
import { searchGrammar, setGrammarBookmark, removeGrammarBookmark } from "@/lib/api/grammar";
import { getGrammarTopicDisplayStats } from "@/lib/grammarDisplayStats";

interface StudentGrammarGridProps {
  topics: GrammarTopicItem[];
  onOpenTheory: (topic: GrammarTopicItem) => void;
  onStartQuiz: (topic: GrammarTopicItem, startIndex?: number, isRedoWrong?: boolean) => void;
}

function StudentGrammarCardItem({
  topic,
  allTopics,
  onOpenTheory,
  onStartQuiz,
  isBookmarked,
  onToggleBookmark,
}: {
  topic: GrammarTopicItem;
  allTopics: GrammarTopicItem[];
  onOpenTheory: (topic: GrammarTopicItem) => void;
  onStartQuiz: (topic: GrammarTopicItem, startIndex?: number, isRedoWrong?: boolean) => void;
  isBookmarked: boolean;
  onToggleBookmark: (topicId: string, currentState: boolean) => void;
}) {
  const router = useRouter();
  const childTopics = allTopics.filter((item) => item.parentTopicId === topic.id);
  const displayStats = getGrammarTopicDisplayStats(topic, allTopics);
  const totalQ = displayStats.questionCount;
  const completedQ = topic.completedQuestions ?? 0;
  const progressPercent = totalQ ? Math.min(100, Math.round((completedQ / totalQ) * 100)) : 0;

  // Format Target Score
  const scoreLabel = useMemo(() => {
    if (!topic.targetScore) return null;
    const raw = String(topic.targetScore).trim();
    if (raw.includes("350")) return "Target 350+";
    if (raw.includes("500")) return "Target 500+";
    if (raw.includes("650")) return "Target 650+";
    if (raw.includes("750")) return "Target 750+";
    if (raw.includes("900")) return "Target 900+";
    return `Band ${raw}`;
  }, [topic.targetScore]);

  return (
    <article className="group relative flex h-full min-w-0 flex-col justify-between rounded-2xl border border-slate-200/90 bg-white p-4 shadow-xs transition-all duration-200 hover:border-blue-400 hover:shadow-md sm:p-5">
      <div className="min-w-0 space-y-3.5">
        {/* Card Top: Code, Part, Target Score, Bookmark */}
        <div className="flex items-start justify-between gap-2">
          <div className="flex min-w-0 flex-wrap items-center gap-1.5">
            <span className="rounded-lg border border-slate-200 bg-slate-100 px-2.5 py-0.5 font-mono text-xs font-bold text-slate-800">
              {topic.code}
            </span>
            <span className="rounded-md border border-blue-100 bg-blue-50 px-2 py-0.5 text-[10px] font-extrabold text-blue-700">
              {topic.part || "Part 5-6"}
            </span>
            {scoreLabel && (
              <span className="inline-flex items-center gap-1 rounded-md border border-amber-200 bg-amber-50 px-2 py-0.5 text-[10px] font-bold text-amber-800">
                <Target className="h-2.5 w-2.5 shrink-0 text-amber-600" />
                {scoreLabel}
              </span>
            )}
          </div>

          <button
            type="button"
            onClick={(e) => {
              e.stopPropagation();
              onToggleBookmark(topic.id, isBookmarked);
            }}
            title={isBookmarked ? "Đã lưu vào sổ tay (Nhấn để hủy)" : "Lưu vào sổ tay"}
            aria-label={isBookmarked ? "Hủy lưu vào sổ tay" : "Lưu vào sổ tay"}
            className={`shrink-0 cursor-pointer rounded-lg p-1.5 transition-colors ${
              isBookmarked
                ? "bg-amber-50 text-amber-600 hover:bg-amber-100"
                : "text-slate-400 hover:bg-slate-100 hover:text-slate-600"
            }`}
          >
            <Bookmark className={`h-4 w-4 ${isBookmarked ? "fill-amber-500 text-amber-500" : ""}`} />
          </button>
        </div>

        {/* Title & Info */}
        <div className="min-w-0">
          <h3
            onClick={() => onOpenTheory(topic)}
            className="line-clamp-2 cursor-pointer text-base font-bold leading-snug text-slate-900 transition-colors group-hover:text-blue-600 sm:text-lg"
          >
            {topic.titleVi || topic.title}
          </h3>
          <p className="mt-1 line-clamp-1 text-xs italic text-slate-500 sm:text-sm">
            {topic.titleEn || topic.englishTitle || "TOEIC Grammar Topic"}
          </p>

          {(topic.learningStatus || (topic.dueCount ?? 0) > 0) && (
            <div className="mt-2.5 flex flex-wrap items-center gap-1.5">
              {topic.learningStatus && (
                <span className="inline-flex rounded-full border border-slate-200 bg-slate-50 px-2.5 py-0.5 text-[11px] font-bold text-slate-700">
                  {topic.learningStatus}
                </span>
              )}
              {(topic.dueCount ?? 0) > 0 && (
                <span className="inline-flex rounded-full border border-amber-200 bg-amber-50 px-2.5 py-0.5 text-[11px] font-bold text-amber-700">
                  {topic.dueCount} câu đến hạn
                </span>
              )}
            </div>
          )}

          {topic.lockedSoft && topic.prerequisiteNames?.length ? (
            <p className="mt-2.5 rounded-lg border border-amber-200 bg-amber-50/80 p-2 text-xs font-semibold leading-relaxed text-amber-700">
              💡 Khuyên học trước: {topic.prerequisiteNames.join(", ")}
            </p>
          ) : null}
        </div>
      </div>

      {/* Card Footer: Metrics, Progress & Actions */}
      <div className="mt-4 space-y-3 border-t border-slate-100 pt-3">
        {/* Badges / Metrics */}
        <div className="flex flex-wrap items-center gap-x-4 gap-y-1.5 text-xs text-slate-600 sm:text-sm">
          <span className="flex items-center gap-1.5 font-medium">
            <Layers className="h-3.5 w-3.5 shrink-0 text-blue-600 sm:h-4 sm:w-4" />
            {totalQ} câu bài tập
          </span>
          <span className="flex items-center gap-1.5 font-medium">
            <AlertTriangle className="h-3.5 w-3.5 shrink-0 text-amber-500 sm:h-4 sm:w-4" />
            {displayStats.trapCount} bẫy đề thi
          </span>
          <span className="flex items-center gap-1.5 font-medium">
            <FileText className="h-3.5 w-3.5 shrink-0 text-indigo-500 sm:h-4 sm:w-4" />
            {displayStats.exampleCount} ví dụ
          </span>
        </div>

        {childTopics.length > 0 ? (
          <button
            type="button"
            onClick={() => onOpenTheory(topic)}
            className="w-full rounded-xl border border-blue-200 bg-blue-50 px-3 py-2.5 text-xs font-bold text-blue-700 transition hover:bg-blue-100"
          >
            Xem {childTopics.length} chủ điểm con và luyện tập
          </button>
        ) : (
          <>
            <div className="space-y-1">
              <div className="flex justify-between gap-2 text-xs font-medium text-slate-500">
                <span>Tiến độ</span>
                <span className="font-semibold text-slate-700">
                  {completedQ}/{totalQ} câu ({progressPercent}%)
                </span>
              </div>
              <div className="h-1.5 overflow-hidden rounded-full bg-slate-100">
                <div
                  className={`h-full rounded-full transition-all duration-300 ${
                    progressPercent >= 100
                      ? "bg-emerald-500"
                      : progressPercent > 0
                        ? "bg-blue-600"
                        : "bg-slate-200"
                  }`}
                  style={{ width: `${progressPercent}%` }}
                />
              </div>
            </div>

            <StudentCardProgressAction
              progressKey={`grammar-${topic.id}`}
              totalQuestions={totalQ}
              savedCount={topic.savedCount ?? (isBookmarked ? 1 : 0)}
              completedCount={completedQ}
              wrongCountOverride={topic.wrongCount ?? 0}
              actionLabel={completedQ > 0 ? "Tiếp tục" : "Luyện tập"}
              onStart={(nextIdx) => onStartQuiz(topic, nextIdx, false)}
              onRedoWrong={() => onStartQuiz(topic, 0, true)}
              onOpenTheory={() => onOpenTheory(topic)}
              onOpenSaved={() => router.push(`/grammar/notebook?topicId=${encodeURIComponent(topic.id)}`)}
            />
          </>
        )}
      </div>
    </article>
  );
}

export const StudentGrammarGrid: React.FC<StudentGrammarGridProps> = ({
  topics,
  onOpenTheory,
  onStartQuiz,
}) => {
  const [searchQuery, setSearchQuery] = useState("");
  const [filterPart, setFilterPart] = useState<string>("ALL");
  const [filterStatus, setFilterStatus] = useState<string>("ALL");
  const [filterDifficulty, setFilterDifficulty] = useState<string>("ALL");
  const [filterScore, setFilterScore] = useState<string>("ALL");
  const [sortMode, setSortMode] = useState<string>("DEFAULT");
  const [searchError, setSearchError] = useState<string | null>(null);
  const [serverTopicIds, setServerTopicIds] = useState<string[] | null>(null);
  const [showFilters, setShowFilters] = useState(false);
  const [bookmarkedTopicIds, setBookmarkedTopicIds] = useState<Set<string>>(new Set());

  // Debounced server search
  useEffect(() => {
    const keyword = searchQuery.trim();
    if (!keyword) {
      setServerTopicIds(null);
      setSearchError(null);
      return;
    }
    const timeout = window.setTimeout(() => {
      void searchGrammar(keyword)
        .then((result) => {
          setServerTopicIds(
            (result.topics || [])
              .map((topic) => String(topic.id ?? ""))
              .filter(Boolean),
          );
          setSearchError(null);
        })
        .catch((error) => {
          setServerTopicIds(null);
          setSearchError(error instanceof Error ? error.message : "Tìm kiếm ngữ pháp không khả dụng.");
        });
    }, 300);
    return () => window.clearTimeout(timeout);
  }, [searchQuery]);

  // Handle bookmark toggle
  const handleToggleBookmark = async (topicId: string, currentState: boolean) => {
    try {
      if (currentState) {
        await removeGrammarBookmark("TOPIC", topicId);
        setBookmarkedTopicIds((prev) => {
          const next = new Set(prev);
          next.delete(topicId);
          return next;
        });
      } else {
        await setGrammarBookmark("TOPIC", topicId, "Đánh dấu từ danh sách chuyên đề");
        setBookmarkedTopicIds((prev) => new Set(prev).add(topicId));
      }
    } catch (err) {
      console.warn("Không thể cập nhật dấu trang:", err);
    }
  };

  const partCounts = useMemo(() => {
    return {
      ALL: topics.length,
      "Part 5": topics.filter((t) => (t.part || "").includes("5")).length,
      "Part 6": topics.filter((t) => (t.part || "").includes("6")).length,
      "Part 7": topics.filter((t) => (t.part || "").includes("7")).length,
    };
  }, [topics]);

  const advancedFilterCount = [
    filterStatus !== "ALL",
    filterDifficulty !== "ALL",
    filterScore !== "ALL",
    sortMode !== "DEFAULT",
  ].filter(Boolean).length;

  const hasActiveFilters =
    filterPart !== "ALL" ||
    advancedFilterCount > 0 ||
    searchQuery.trim().length > 0;

  const resetFilters = () => {
    setSearchQuery("");
    setFilterPart("ALL");
    setFilterStatus("ALL");
    setFilterDifficulty("ALL");
    setFilterScore("ALL");
    setSortMode("DEFAULT");
    setServerTopicIds(null);
  };

  const filteredTopics = useMemo(() => {
    const base = topics.filter((t) => {
      const q = searchQuery.toLowerCase().trim();
      if (q && serverTopicIds) {
        if (!serverTopicIds.includes(t.id)) return false;
      }
      const topicTitle = (t.title || t.titleVi || "").toLowerCase();
      const topicEnTitle = (t.englishTitle || t.titleEn || "").toLowerCase();
      const matchSearch =
        !q ||
        topicTitle.includes(q) ||
        topicEnTitle.includes(q) ||
        (t.code || "").toLowerCase().includes(q) ||
        (t.formula || "").toLowerCase().includes(q) ||
        (t.summary || "").toLowerCase().includes(q);

      const partStr = t.part || "";
      const matchPart =
        filterPart === "ALL" ||
        partStr.toLowerCase() === filterPart.toLowerCase() ||
        (filterPart === "Part 5" && partStr.includes("5")) ||
        (filterPart === "Part 6" && partStr.includes("6")) ||
        (filterPart === "Part 7" && partStr.includes("7"));

      const matchStatus =
        filterStatus === "ALL" ||
        (filterStatus === "CHƯA HỌC" && (!t.learningStatus || t.learningStatus === "CHƯA HỌC")) ||
        t.learningStatus === filterStatus;

      const matchDifficulty =
        filterDifficulty === "ALL" ||
        String(t.difficulty || "").toUpperCase() === filterDifficulty;

      const matchScore =
        filterScore === "ALL" ||
        (filterScore === "350_500" && String(t.targetScore || "").includes("350")) ||
        (filterScore === "500_750" && (String(t.targetScore || "").includes("500") || String(t.targetScore || "").includes("650"))) ||
        (filterScore === "750_PLUS" && (String(t.targetScore || "").includes("750") || String(t.targetScore || "").includes("900")));

      return matchSearch && matchPart && matchStatus && matchDifficulty && matchScore;
    });

    if (sortMode === "NEW") {
      return [...base].sort((a, b) => (b.orderIndex ?? 0) - (a.orderIndex ?? 0));
    }
    if (sortMode === "PRIORITY") {
      return [...base].sort((a, b) => (b.dueCount ?? 0) - (a.dueCount ?? 0));
    }
    return base;
  }, [topics, searchQuery, serverTopicIds, filterPart, filterStatus, filterDifficulty, filterScore, sortMode]);

  return (
    <div className="min-w-0 space-y-4 sm:space-y-5">
      {/* Search & Filter Toolbar */}
      <section className="flex min-w-0 flex-col gap-3.5 rounded-2xl border border-slate-200/80 bg-white p-3.5 shadow-sm sm:p-5">
        <div className="flex min-w-0 flex-col gap-3 xl:flex-row xl:items-center xl:justify-between">
          {/* Search Input */}
          <div className="relative w-full min-w-0 xl:max-w-md xl:flex-1">
            <Search className="pointer-events-none absolute left-3.5 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
            <input
              type="text"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder="Tìm theo tên chuyên đề, công thức, mã..."
              className="min-h-11 w-full rounded-xl border border-slate-200/90 bg-slate-50/80 py-2.5 pl-10 pr-10 text-sm text-slate-800 transition placeholder:text-slate-400 hover:border-slate-300 focus:border-blue-500 focus:bg-white focus:outline-hidden focus:ring-4 focus:ring-blue-500/10"
            />
            {searchQuery && (
              <button
                type="button"
                onClick={() => setSearchQuery("")}
                aria-label="Xóa từ khóa tìm kiếm"
                className="absolute right-2.5 top-1/2 -translate-y-1/2 cursor-pointer rounded-full p-1 text-slate-400 transition hover:bg-slate-200/70 hover:text-slate-700"
              >
                <X className="h-3.5 w-3.5" />
              </button>
            )}
          </div>

          {/* Segmented Part Tabs & Filter Drawer Toggle */}
          <div className="flex min-w-0 flex-col gap-2.5 sm:flex-row sm:items-center sm:justify-between xl:justify-end">
            <div
              role="group"
              aria-label="Lọc theo Part TOEIC"
              className="grid grid-cols-2 gap-1 rounded-xl border border-slate-200/70 bg-slate-100/90 p-1 sm:flex sm:items-center"
            >
              {(["ALL", "Part 5", "Part 6", "Part 7"] as const).map((part) => {
                const count = partCounts[part] || 0;
                const isActive = filterPart === part;
                return (
                  <button
                    key={part}
                    type="button"
                    onClick={() => setFilterPart(part)}
                    className={`flex min-h-9 min-w-0 cursor-pointer items-center justify-center gap-1.5 rounded-lg px-2.5 py-1.5 text-xs font-bold transition-all sm:px-3 ${
                      isActive
                        ? "bg-white text-blue-700 shadow-xs ring-1 ring-slate-200/80"
                        : "text-slate-600 hover:bg-white/60 hover:text-slate-900"
                    }`}
                  >
                    <span className="truncate">{part === "ALL" ? "Tất cả" : part}</span>
                    <span
                      className={`rounded-full px-1.5 py-0.2 font-mono text-[10px] font-extrabold ${
                        isActive ? "bg-blue-50 text-blue-700" : "bg-slate-200/80 text-slate-600"
                      }`}
                    >
                      {count}
                    </span>
                  </button>
                );
              })}
            </div>

            <button
              type="button"
              onClick={() => setShowFilters((prev) => !prev)}
              aria-expanded={showFilters}
              className={`flex min-h-11 shrink-0 cursor-pointer items-center justify-center gap-2 rounded-xl border px-3.5 py-2 text-xs font-bold transition-all ${
                showFilters || advancedFilterCount > 0
                  ? "border-blue-300 bg-blue-50/90 text-blue-700 shadow-2xs hover:bg-blue-100/70"
                  : "border-slate-200/90 bg-white text-slate-700 shadow-2xs hover:border-slate-300 hover:bg-slate-50"
              }`}
            >
              <SlidersHorizontal className="h-3.5 w-3.5 shrink-0" />
              <span>Bộ lọc</span>
              {advancedFilterCount > 0 && (
                <span className="flex h-4 min-w-4 items-center justify-center rounded-full bg-blue-600 px-1 font-mono text-[10px] font-extrabold text-white">
                  {advancedFilterCount}
                </span>
              )}
              <ChevronDown
                className={`h-3.5 w-3.5 shrink-0 transition-transform duration-200 ${
                  showFilters ? "rotate-180" : ""
                }`}
              />
            </button>
          </div>
        </div>

        {/* Collapsible Advanced Filters Panel */}
        {showFilters && (
          <div className="grid gap-3 rounded-xl border border-slate-200/80 bg-slate-50/70 p-3.5 animate-in fade-in duration-150 sm:grid-cols-2 lg:grid-cols-4 sm:p-4">
            <div className="space-y-1.5">
              <label className="flex items-center gap-1.5 text-[11px] font-bold uppercase tracking-wide text-slate-500">
                <CheckCircle2 className="h-3.5 w-3.5 text-blue-600" />
                Trạng thái học
              </label>
              <div className="relative">
                <select
                  value={filterStatus}
                  onChange={(e) => setFilterStatus(e.target.value)}
                  className="min-h-10 w-full cursor-pointer appearance-none rounded-xl border border-slate-200 bg-white py-2 pl-3 pr-9 text-xs font-semibold text-slate-700 shadow-2xs transition hover:border-slate-300 focus:border-blue-500 focus:outline-hidden focus:ring-4 focus:ring-blue-500/10"
                >
                  <option value="ALL">Tất cả trạng thái</option>
                  <option value="CHƯA HỌC">Chưa học</option>
                  <option value="ĐANG HỌC">Đang học</option>
                  <option value="CẦN ÔN LẠI">Cần ôn lại</option>
                  <option value="ĐÃ ĐẠT">Đã đạt</option>
                  <option value="ĐÃ GHI NHỚ">Đã ghi nhớ</option>
                </select>
                <ChevronDown className="pointer-events-none absolute right-3 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-slate-400" />
              </div>
            </div>

            <div className="space-y-1.5">
              <label className="flex items-center gap-1.5 text-[11px] font-bold uppercase tracking-wide text-slate-500">
                <Target className="h-3.5 w-3.5 text-amber-600" />
                Mục tiêu điểm
              </label>
              <div className="relative">
                <select
                  value={filterScore}
                  onChange={(e) => setFilterScore(e.target.value)}
                  className="min-h-10 w-full cursor-pointer appearance-none rounded-xl border border-slate-200 bg-white py-2 pl-3 pr-9 text-xs font-semibold text-slate-700 shadow-2xs transition hover:border-slate-300 focus:border-blue-500 focus:outline-hidden focus:ring-4 focus:ring-blue-500/10"
                >
                  <option value="ALL">Mọi mục tiêu điểm</option>
                  <option value="350_500">Nền tảng (350–500)</option>
                  <option value="500_750">Trung cấp (500–750)</option>
                  <option value="750_PLUS">Nâng cao (750+)</option>
                </select>
                <ChevronDown className="pointer-events-none absolute right-3 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-slate-400" />
              </div>
            </div>

            <div className="space-y-1.5">
              <label className="flex items-center gap-1.5 text-[11px] font-bold uppercase tracking-wide text-slate-500">
                <Gauge className="h-3.5 w-3.5 text-emerald-600" />
                Độ khó
              </label>
              <div className="relative">
                <select
                  value={filterDifficulty}
                  onChange={(e) => setFilterDifficulty(e.target.value)}
                  className="min-h-10 w-full cursor-pointer appearance-none rounded-xl border border-slate-200 bg-white py-2 pl-3 pr-9 text-xs font-semibold text-slate-700 shadow-2xs transition hover:border-slate-300 focus:border-blue-500 focus:outline-hidden focus:ring-4 focus:ring-blue-500/10"
                >
                  <option value="ALL">Mọi độ khó</option>
                  <option value="EASY">Dễ (Basic)</option>
                  <option value="MEDIUM">Trung bình</option>
                  <option value="HARD">Khó (Advanced)</option>
                </select>
                <ChevronDown className="pointer-events-none absolute right-3 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-slate-400" />
              </div>
            </div>

            <div className="space-y-1.5">
              <label className="flex items-center gap-1.5 text-[11px] font-bold uppercase tracking-wide text-slate-500">
                <ArrowUpDown className="h-3.5 w-3.5 text-violet-600" />
                Sắp xếp
              </label>
              <div className="relative">
                <select
                  value={sortMode}
                  onChange={(e) => setSortMode(e.target.value)}
                  className="min-h-10 w-full cursor-pointer appearance-none rounded-xl border border-slate-200 bg-white py-2 pl-3 pr-9 text-xs font-semibold text-slate-700 shadow-2xs transition hover:border-slate-300 focus:border-blue-500 focus:outline-hidden focus:ring-4 focus:ring-blue-500/10"
                >
                  <option value="DEFAULT">Thứ tự mặc định</option>
                  <option value="PRIORITY">Cần ôn gấp (SRS cao nhất)</option>
                  <option value="NEW">Mới thêm gần đây</option>
                </select>
                <ChevronDown className="pointer-events-none absolute right-3 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-slate-400" />
              </div>
            </div>
          </div>
        )}

        {/* Filter Summary, Active Chips & Result Count */}
        <div className="flex flex-wrap items-center justify-between gap-2.5 border-t border-slate-100 pt-3 text-xs sm:text-sm">
          <div className="flex flex-wrap items-center gap-2">
            <span className="text-slate-500">
              Hiển thị{" "}
              <strong className="font-extrabold text-slate-900">{filteredTopics.length}</strong> /{" "}
              {topics.length} chuyên đề
            </span>

            {filterPart !== "ALL" && (
              <button
                type="button"
                onClick={() => setFilterPart("ALL")}
                className="inline-flex cursor-pointer items-center gap-1 rounded-full border border-blue-200 bg-blue-50 px-2.5 py-0.5 text-[11px] font-bold text-blue-700 transition hover:bg-blue-100"
              >
                <span>{filterPart}</span>
                <X className="h-3 w-3" />
              </button>
            )}
            {filterStatus !== "ALL" && (
              <button
                type="button"
                onClick={() => setFilterStatus("ALL")}
                className="inline-flex cursor-pointer items-center gap-1 rounded-full border border-slate-200 bg-slate-100 px-2.5 py-0.5 text-[11px] font-bold text-slate-700 transition hover:bg-slate-200"
              >
                <span>{filterStatus}</span>
                <X className="h-3 w-3" />
              </button>
            )}
            {filterScore !== "ALL" && (
              <button
                type="button"
                onClick={() => setFilterScore("ALL")}
                className="inline-flex cursor-pointer items-center gap-1 rounded-full border border-amber-200 bg-amber-50 px-2.5 py-0.5 text-[11px] font-bold text-amber-800 transition hover:bg-amber-100"
              >
                <span>
                  {filterScore === "350_500"
                    ? "Target 350–500"
                    : filterScore === "500_750"
                    ? "Target 500–750"
                    : "Target 750+"}
                </span>
                <X className="h-3 w-3" />
              </button>
            )}
            {filterDifficulty !== "ALL" && (
              <button
                type="button"
                onClick={() => setFilterDifficulty("ALL")}
                className="inline-flex cursor-pointer items-center gap-1 rounded-full border border-emerald-200 bg-emerald-50 px-2.5 py-0.5 text-[11px] font-bold text-emerald-700 transition hover:bg-emerald-100"
              >
                <span>
                  {filterDifficulty === "EASY"
                    ? "Dễ"
                    : filterDifficulty === "MEDIUM"
                    ? "Trung bình"
                    : "Khó"}
                </span>
                <X className="h-3 w-3" />
              </button>
            )}
            {sortMode !== "DEFAULT" && (
              <button
                type="button"
                onClick={() => setSortMode("DEFAULT")}
                className="inline-flex cursor-pointer items-center gap-1 rounded-full border border-violet-200 bg-violet-50 px-2.5 py-0.5 text-[11px] font-bold text-violet-700 transition hover:bg-violet-100"
              >
                <span>{sortMode === "PRIORITY" ? "Cần ôn gấp" : "Mới nhất"}</span>
                <X className="h-3 w-3" />
              </button>
            )}
          </div>

          {hasActiveFilters && (
            <button
              type="button"
              onClick={resetFilters}
              className="inline-flex cursor-pointer items-center gap-1.5 rounded-lg px-2.5 py-1 text-xs font-bold text-blue-600 transition hover:bg-blue-50 hover:text-blue-700"
            >
              <RotateCcw className="h-3.5 w-3.5" />
              <span>Đặt lại bộ lọc</span>
            </button>
          )}
        </div>
      </section>

      {searchError && (
        <div role="status" className="rounded-xl border border-amber-200 bg-amber-50 px-4 py-3 text-xs text-amber-800">
          Tìm kiếm máy chủ không khả dụng: {searchError}. Danh sách chuyên đề vẫn được giữ nguyên.
        </div>
      )}

      {/* Grid danh sách chuyên đề Ngữ pháp */}
      {filteredTopics.length === 0 ? (
        <div className="flex flex-col items-center justify-center rounded-3xl border border-dashed border-slate-300 bg-white p-12 text-center">
          <BookOpen className="h-10 w-10 text-slate-300 mb-3" />
          <p className="text-sm font-bold text-slate-700">Không tìm thấy chuyên đề ngữ pháp phù hợp</p>
          <p className="text-xs text-slate-500 mt-1 max-w-sm">
            Hãy thử tìm bằng từ khóa khác hoặc bấm nút đặt lại bộ lọc để xem toàn bộ chuyên đề.
          </p>
          {hasActiveFilters && (
            <button
              type="button"
              onClick={resetFilters}
              className="mt-4 rounded-xl bg-blue-600 px-4 py-2 text-xs font-bold text-white shadow-xs hover:bg-blue-700 transition"
            >
              Đặt lại bộ lọc
            </button>
          )}
        </div>
      ) : (
        <div className="grid grid-cols-1 gap-4 md:grid-cols-2 xl:grid-cols-3 lg:gap-5">
          {filteredTopics.map((topic) => (
            <StudentGrammarCardItem
              key={topic.id}
              topic={topic}
              allTopics={topics}
              onOpenTheory={onOpenTheory}
              onStartQuiz={onStartQuiz}
              isBookmarked={bookmarkedTopicIds.has(topic.id)}
              onToggleBookmark={handleToggleBookmark}
            />
          ))}
        </div>
      )}
    </div>
  );
};

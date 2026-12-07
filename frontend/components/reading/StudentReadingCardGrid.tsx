"use client";

import React, { useState, useMemo } from "react";
import {
  Search,
  CheckCircle2,
  BookOpen,
} from "lucide-react";
import { ExerciseCardData } from "@/app/admin/content/reading/types";
import { StudentCardProgressAction } from "@/components/common/StudentCardProgressAction";
import { PaginationBar, useClientPagination } from "@/components/common/PaginationBar";
import { useItemProgress } from "@/lib/practiceProgress";

interface StudentReadingCardGridProps {
  cards: ExerciseCardData[];
  onStartPractice: (card: ExerciseCardData, startIndex?: number, isRedoWrong?: boolean) => void;
  onOpenTheory: (card: ExerciseCardData) => void;
  onOpenSaved?: (card: ExerciseCardData) => void;
  onResetCardProgress?: (card: ExerciseCardData) => void;
}

function StudentReadingCardItem({
  card,
  onStartPractice,
  onOpenTheory,
  onOpenSaved,
  onResetCardProgress,
}: {
  card: ExerciseCardData;
  onStartPractice: (card: ExerciseCardData, startIndex?: number, isRedoWrong?: boolean) => void;
  onOpenTheory: (card: ExerciseCardData) => void;
  onOpenSaved?: (card: ExerciseCardData) => void;
  onResetCardProgress?: (card: ExerciseCardData) => void;
}) {
  const progress = useItemProgress(`reading-${card.id}`, card.totalQuestions);
  const correct = Math.max(progress.correctAnswers || 0, card.correctAnswers || 0);
  const wrong = Math.max(progress.wrongAnswers || 0, card.wrongAnswers || 0);
  const completed = Math.max(progress.completedQuestions || 0, card.studiedQuestions || 0, correct + wrong);
  const computedVocabCount = React.useMemo(() => {
    const seen = new Set<string>();
    (card.vocabList || []).forEach((v) => {
      if (v.word?.trim()) seen.add(v.word.trim().toLowerCase());
    });
    (card.sampleQuestions || []).forEach((q) => {
      (q.vocabList || []).forEach((v) => {
        if (v.word?.trim()) seen.add(v.word.trim().toLowerCase());
      });
    });
    return seen.size > 0
      ? seen.size
      : (card as { savedVocabCount?: number }).savedVocabCount ?? 0;
  }, [card]);

  return (
    <div className="bg-white dark:bg-slate-900 rounded-2xl border border-slate-200/90 dark:border-slate-700/80 p-5 shadow-xs dark:shadow-md hover:shadow-md hover:border-blue-300 dark:hover:border-blue-500/60 transition-all flex flex-col justify-between">
      <div className="space-y-3">
        <div className="flex items-center justify-between">
          <span className="text-[10px] font-extrabold px-2.5 py-0.5 rounded-md bg-blue-50 dark:bg-blue-950/80 text-blue-700 dark:text-blue-300 border border-blue-100 dark:border-blue-800 uppercase">
            {card.category}
          </span>
          <span className="inline-flex items-center gap-1 text-[10px] font-bold text-emerald-700 dark:text-emerald-300 bg-emerald-50 dark:bg-emerald-950/80 px-2.5 py-0.5 rounded-full border border-emerald-100 dark:border-emerald-800">
            <CheckCircle2 className="w-3 h-3 text-emerald-600 dark:text-emerald-400" />
            Sẵn sàng luyện
          </span>
        </div>

        <div>
          <h4 className="text-base font-bold text-slate-900 dark:text-white leading-snug line-clamp-1 group-hover:text-blue-600 dark:group-hover:text-blue-400 transition-colors">
            {card.title}
          </h4>
          {card.tag && (
            <p className="text-xs text-slate-400 dark:text-slate-400 mt-0.5">{card.tag}</p>
          )}
        </div>

        {/* Khung thống kê và các nút điều khiển đúng chuẩn Ảnh 2 */}
        <div className="pt-2">
          <StudentCardProgressAction
            progressKey={`reading-${card.id}`}
            totalQuestions={card.totalQuestions || 0}
            completedCount={completed}
            correctCount={correct}
            wrongCountOverride={wrong}
            savedCount={computedVocabCount}
            actionLabel="Học ngay"
            onStart={(nextIdx) => onStartPractice(card, nextIdx, false)}
            onRedoWrong={() => onStartPractice(card, 0, true)}
            onOpenTheory={() => onOpenTheory(card)}
            onOpenSaved={() => onOpenSaved?.(card)}
            onResetProgress={() => onResetCardProgress?.(card)}
          />
        </div>
      </div>
    </div>
  );
}

function PaginatedStudentReadingGrid({
  items,
  onStartPractice,
  onOpenTheory,
  onOpenSaved,
  onResetCardProgress,
}: {
  items: ExerciseCardData[];
  onStartPractice: (card: ExerciseCardData, startIndex?: number, isRedoWrong?: boolean) => void;
  onOpenTheory: (card: ExerciseCardData) => void;
  onOpenSaved?: (card: ExerciseCardData) => void;
  onResetCardProgress?: (card: ExerciseCardData) => void;
}) {
  const {
    currentPage,
    totalPages,
    pageSize,
    totalItems,
    firstVisibleIndex,
    lastVisibleIndex,
    paginatedItems,
    setPage,
    setPageSize,
  } = useClientPagination(items, 12);

  return (
    <div className="space-y-3">
      <div className="max-h-[700px] sm:max-h-[740px] overflow-y-auto p-1 pr-2">
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4 gap-4">
          {paginatedItems.map((card) => (
            <StudentReadingCardItem
              key={card.id}
              card={card}
              onStartPractice={onStartPractice}
              onOpenTheory={onOpenTheory}
              onOpenSaved={onOpenSaved}
              onResetCardProgress={onResetCardProgress}
            />
          ))}
        </div>
      </div>
      <PaginationBar
        currentPage={currentPage}
        totalPages={totalPages}
        pageSize={pageSize}
        pageSizeOptions={[12, 24, 36]}
        totalItems={totalItems}
        firstVisibleIndex={firstVisibleIndex}
        lastVisibleIndex={lastVisibleIndex}
        itemLabel="bài"
        minItemsToShow={12}
        onPageChange={setPage}
        onPageSizeChange={setPageSize}
        ariaLabel="Phân trang danh sách bài đọc"
      />
    </div>
  );
}

export const StudentReadingCardGrid: React.FC<StudentReadingCardGridProps> = ({
  cards,
  onStartPractice,
  onOpenTheory,
  onOpenSaved,
  onResetCardProgress,
}) => {
  const [searchQuery, setSearchQuery] = useState("");
  const [selectedCategory, setSelectedCategory] = useState<
    "all" | "grammar" | "part5" | "part6" | "part7"
  >("all");
  const [selectedSeries, setSelectedSeries] = useState<"all" | "2024" | "2023" | "2022">("all");

  const filteredCards = useMemo(() => {
    return cards.filter((c) => {
      const matchCategory =
        selectedCategory === "all" || c.category === selectedCategory;
      const matchSearch =
        c.title.toLowerCase().includes(searchQuery.toLowerCase()) ||
        (c.tag && c.tag.toLowerCase().includes(searchQuery.toLowerCase()));
      return matchCategory && matchSearch;
    });
  }, [cards, selectedCategory, searchQuery]);

  // Phân chia thành 3 nhóm chuẩn:
  // 1. Kho Bộ đề ETS 2024, 2023, 2022 (Full Test Part 5, 6, 7)
  const testCards = filteredCards.filter((c) => {
    const isTest =
      c.id.includes("-test-") ||
      (c.tag && c.tag.includes("Test")) ||
      c.title.includes("Test") ||
      c.title.includes("Bộ đề");
    if (!isTest) return false;
    if (selectedSeries === "all") return true;
    if (selectedSeries === "2024") return c.title.includes("2024") || c.id.includes("2024") || (c.tag && c.tag.includes("2024"));
    if (selectedSeries === "2023") return c.title.includes("2023") || c.id.includes("2023") || (c.tag && c.tag.includes("2023"));
    if (selectedSeries === "2022") return c.title.includes("2022") || c.id.includes("2022") || (c.tag && c.tag.includes("2022"));
    return true;
  });

  // 2. Theo các Level điểm (Lv.1 Dưới 200 -> Lv.4 750-990+)
  const levelCards = filteredCards.filter(
    (c) =>
      !testCards.some((tc) => tc.id === c.id) &&
      (c.subCategory === "levels" ||
        c.id.includes("-level-") ||
        c.title.startsWith("Lv.") ||
        c.title.includes("Level"))
  );

  // 3. Từ loại, Các thì & Dạng câu hỏi (Trọng tâm Ngữ pháp Reading)
  const topicAndGrammarCards = filteredCards.filter(
    (c) =>
      !testCards.some((tc) => tc.id === c.id) &&
      !levelCards.some((lc) => lc.id === c.id)
  );

  const renderCardGrid = (items: ExerciseCardData[]) => (
    <PaginatedStudentReadingGrid
      items={items}
      onStartPractice={onStartPractice}
      onOpenTheory={onOpenTheory}
      onOpenSaved={onOpenSaved}
      onResetCardProgress={onResetCardProgress}
    />
  );

  return (
    <div className="space-y-6">
      {/* Thanh tìm kiếm & lọc thể loại */}
      <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-3 bg-white dark:bg-slate-900 p-4 rounded-2xl border border-slate-200/80 dark:border-slate-800 shadow-xs dark:shadow-md overflow-hidden">
        {/* Tìm kiếm */}
        <div className="relative w-full lg:w-72 shrink-0">
          <Search className="w-4 h-4 text-slate-400 absolute left-3.5 top-1/2 -translate-y-1/2" />
          <input
            type="text"
            placeholder="Tìm theo chủ đề, dạng bài, thẻ tag..."
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            className="w-full pl-10 pr-3.5 py-2.5 text-xs rounded-xl border border-slate-200 dark:border-slate-700 focus:outline-hidden focus:border-blue-500 focus:ring-1 focus:ring-blue-500 bg-slate-50/50 dark:bg-slate-800 dark:text-white dark:placeholder-slate-500"
          />
        </div>

        {/* Lọc thể loại */}
        <div className="flex-1 min-w-0 max-w-full flex items-center gap-2 flex-wrap sm:flex-nowrap overflow-x-auto no-scrollbar">
          {/* Lọc Năm / Bộ đề ETS */}
          <div className="flex items-center gap-1.5 p-1 bg-slate-100 dark:bg-slate-800 rounded-xl overflow-x-auto no-scrollbar border border-slate-200/60 dark:border-slate-700/60">
            {[
              { id: "all", label: "Tất cả năm" },
              { id: "2024", label: "ETS 2024" },
              { id: "2023", label: "ETS 2023" },
              { id: "2022", label: "ETS 2022" },
            ].map((s) => (
              <button
                key={s.id}
                type="button"
                onClick={() => setSelectedSeries(s.id as "all" | "2024" | "2023" | "2022")}
                className={`px-3 py-1.5 rounded-lg text-xs font-bold transition cursor-pointer whitespace-nowrap ${
                  selectedSeries === s.id
                    ? "bg-white dark:bg-blue-600 text-blue-600 dark:text-white shadow-xs"
                    : "text-slate-600 dark:text-slate-300 hover:text-slate-900 dark:hover:text-white hover:bg-slate-200/60 dark:hover:bg-slate-700/60"
                }`}
              >
                {s.label}
              </button>
            ))}
          </div>

          <div className="flex items-center gap-1 p-1 bg-slate-100 dark:bg-slate-800 rounded-xl shrink-0 border border-slate-200/60 dark:border-slate-700/60">
            {[
              { id: "all", label: "Tất cả dạng bài" },
              { id: "part5", label: "Part 5 (Điền từ)" },
              { id: "part6", label: "Part 6 (Điền đoạn)" },
              { id: "part7", label: "Part 7 (Đọc hiểu)" },
              { id: "grammar", label: "Chuyên đề ngữ pháp" },
            ].map((cat) => (
              <button
                key={cat.id}
                type="button"
                onClick={() => setSelectedCategory(cat.id as "all" | "grammar" | "part5" | "part6" | "part7")}
                className={`px-3 py-1.5 rounded-lg text-xs font-bold transition cursor-pointer shrink-0 ${
                  selectedCategory === cat.id
                    ? "bg-white dark:bg-blue-600 text-blue-600 dark:text-white shadow-xs"
                    : "text-slate-600 dark:text-slate-300 hover:text-slate-900 dark:hover:text-white hover:bg-slate-200/60 dark:hover:bg-slate-700/60"
                }`}
              >
                {cat.label}
              </button>
            ))}
          </div>
        </div>
      </div>

      {/* DANH SÁCH BÀI LÀM PHÂN THEO NHÓM */}
      <div className="space-y-8">
        {/* NHÓM 1: 10 BỘ ĐỀ ETS 2024 (ẨN KHI KHÔNG CÓ ĐỀ) */}
        {testCards.length > 0 && (
          <section className="space-y-3.5">
            {renderCardGrid(testCards)}
          </section>
        )}

        {/* NHÓM 2: THEO CẤP ĐỘ ĐIỂM (LEVELS) */}
        {levelCards.length > 0 && (
          <section className="space-y-3.5">
            <div>
              <h3 className="text-base font-bold text-slate-900 dark:text-white flex items-center gap-2">
                <span>🎯 Luyện Đọc Theo 4 Cấp Độ Điểm Target</span>
                <span className="text-xs px-2 py-0.5 rounded-full bg-emerald-100 dark:bg-emerald-950/80 text-emerald-800 dark:text-emerald-300 font-extrabold font-mono border border-emerald-200 dark:border-emerald-800">
                  {levelCards.length} Bài
                </span>
              </h3>
              <p className="text-xs text-slate-500 dark:text-slate-400 mt-0.5">
                Phân cấp độ bài đọc từ cơ bản (Lv.1 dưới 200 điểm) đến nâng cao (Lv.4 trên 750 điểm).
              </p>
            </div>
            {renderCardGrid(levelCards)}
          </section>
        )}

        {/* NHÓM 3: CHUYÊN ĐỀ NGỮ PHÁP & TỪ LOẠI READING */}
        {topicAndGrammarCards.length > 0 && (
          <section className="space-y-3.5">
            <div>
              <h3 className="text-base font-bold text-slate-900 dark:text-white flex items-center gap-2">
                <span>⚡ Chuyên Đề &amp; Dạng Bài Tập Trọng Tâm</span>
                <span className="text-xs px-2 py-0.5 rounded-full bg-purple-100 dark:bg-purple-950/80 text-purple-800 dark:text-purple-300 font-extrabold font-mono border border-purple-200 dark:border-purple-800">
                  {topicAndGrammarCards.length} Chuyên đề
                </span>
              </h3>
              <p className="text-xs text-slate-500 dark:text-slate-400 mt-0.5">
                Các dạng bài tập ngữ pháp, mệnh đề danh từ, thì động từ hay gặp nhất trong TOEIC Reading.
              </p>
            </div>
            {renderCardGrid(topicAndGrammarCards)}
          </section>
        )}

        {testCards.length === 0 && levelCards.length === 0 && topicAndGrammarCards.length === 0 && (
          <div className="p-12 text-center text-slate-500 dark:text-slate-400 bg-white dark:bg-slate-900 rounded-3xl border border-slate-200/80 dark:border-slate-800 shadow-xs dark:shadow-md">
            <BookOpen className="w-12 h-12 mx-auto text-slate-300 dark:text-slate-600 mb-3" />
            <h4 className="text-sm font-bold text-slate-800 dark:text-white">Chưa có bài đọc nào trong cơ sở dữ liệu</h4>
            <p className="text-xs text-slate-400 dark:text-slate-500 mt-1 max-w-md mx-auto">
              Dữ liệu bài tập được tải trực tiếp từ PostgreSQL. Vui lòng nạp (import) bộ đề hoặc chạy lệnh seed dữ liệu.
            </p>
          </div>
        )}
      </div>
    </div>
  );
};

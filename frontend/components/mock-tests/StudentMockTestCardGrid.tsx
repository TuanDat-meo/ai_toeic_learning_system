"use client";

import React, { useState, useMemo } from "react";
import {
  Search,
  FileText,
  Languages,
  Play,
  RotateCcw,
  Layers,
  History,
} from "lucide-react";
import { TestItem } from "@/app/admin/content/mock-tests/types";
import type { MockTestCollectionItem } from "@/lib/api/mockTests";
import { PaginationBar, useClientPagination } from "@/components/common/PaginationBar";
import { StudentCardProgressAction } from "@/components/common/StudentCardProgressAction";

interface StudentMockTestCardGridProps {
  tests: TestItem[];
  collections: MockTestCollectionItem[];
  selectedVol: string;
  setSelectedVol: (vol: string) => void;
  onOpenExam: (test: TestItem) => void;
  onOpenPractice: (test: TestItem, isRedo?: boolean) => void;
  onOpenTranscript: (test: TestItem) => void;
  onOpenVocab: (test: TestItem) => void;
  onOpenHistory?: (test: TestItem) => void;
}

function resolveCollectionBadgeName(
  volId: string | undefined,
  collections: MockTestCollectionItem[]
): string {
  if (!volId) return "TOEIC";
  const matched = collections.find((c) => c.id === volId);
  if (matched) return matched.name;
  if (volId === "vol1" || volId === "ets2024") return "ETS 2024";
  if (volId === "vol2" || volId === "ets2023") return "ETS 2023";
  if (volId === "vol3" || volId === "ets2022") return "ETS 2022";
  return volId.toUpperCase();
}

function getDifficultyBadge(difficulty?: string): { label: string; classes: string } {
  if (difficulty === "Dễ" || difficulty === "EASY") {
    return { label: "Cấp độ: Dễ", classes: "bg-emerald-50 text-emerald-700 border-emerald-200" };
  }
  if (difficulty === "Khó" || difficulty === "HARD") {
    return { label: "Cấp độ: Khó", classes: "bg-rose-50 text-rose-700 border-rose-200" };
  }
  return { label: "Cấp độ: Trung bình", classes: "bg-amber-50 text-amber-800 border-amber-200" };
}

function StudentMockTestCardItem({
  test,
  collectionName,
  onOpenExam,
  onOpenPractice,
  onOpenTranscript,
  onOpenVocab,
  onOpenHistory,
}: {
  test: TestItem;
  collectionName: string;
  onOpenExam: (test: TestItem) => void;
  onOpenPractice: (test: TestItem, isRedo?: boolean) => void;
  onOpenTranscript: (test: TestItem) => void;
  onOpenVocab: (test: TestItem) => void;
  onOpenHistory?: (test: TestItem) => void;
}) {
  const totalQuestions = test.totalQuestions ?? 0;
  const diffBadge = getDifficultyBadge(test.difficulty);
  const attemptsCount = test.attemptCount || test.historyAttempts?.length || 0;

  return (
    <div className="bg-white rounded-2xl border border-slate-200/90 p-5 shadow-xs hover:shadow-md hover:border-blue-300 transition-all flex flex-col justify-between">
      <div className="space-y-3">
        {/* Header Badge */}
        <div className="flex items-center justify-between gap-2 flex-wrap">
          <span className="text-[10px] font-extrabold px-2.5 py-0.5 rounded-md bg-blue-50 text-blue-700 border border-blue-100">
            {collectionName}
          </span>
          <div className="flex items-center gap-1.5 flex-wrap">
            <span className={`text-[10px] font-bold px-2.5 py-0.5 rounded-full border ${diffBadge.classes}`}>
              {diffBadge.label}
            </span>
          </div>
        </div>

        {/* Title */}
        <div>
          <h3 className="text-base font-bold text-slate-900 line-clamp-1 group-hover:text-blue-600 transition-colors">
            {test.title}
          </h3>
          <div className="flex items-center justify-between gap-2 mt-1 flex-wrap">
            <p className="text-xs text-slate-400">
              {totalQuestions} câu hỏi • {test.durationMinutes ?? 0} phút
              {typeof test.score === "number" && (
                <span className="ml-1.5 font-bold text-amber-600">• Gần nhất: {test.score}đ</span>
              )}
            </p>
          </div>
        </div>

        {/* Quick tools: Transcript, Từ vựng & Lịch sử */}
        <div className="flex items-center gap-1.5 flex-wrap pt-0.5">
          {onOpenHistory && (
            <button
              type="button"
              onClick={() => onOpenHistory(test)}
              className={`inline-flex items-center gap-1 px-2.5 py-1 rounded-lg text-[11px] font-bold border transition cursor-pointer ${
                attemptsCount > 0
                  ? "bg-amber-50 text-amber-800 border-amber-200 hover:bg-amber-100"
                  : "bg-slate-50 text-slate-600 border-slate-200 hover:bg-slate-100"
              }`}
              title="Xem lịch sử các lượt thi thử đã nộp"
            >
              <History className="w-3 h-3" />
              <span>Lịch sử ({attemptsCount})</span>
            </button>
          )}
          <button
            type="button"
            onClick={() => onOpenTranscript(test)}
            className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg text-[11px] font-bold bg-slate-50 text-slate-600 border border-slate-200 hover:bg-blue-50 hover:text-blue-700 hover:border-blue-200 transition cursor-pointer"
            title="Tra cứu đáp án và Transcript bài nghe"
          >
            <FileText className="w-3 h-3" />
            <span>Transcript</span>
          </button>
          <button
            type="button"
            onClick={() => onOpenVocab(test)}
            className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg text-[11px] font-bold bg-slate-50 text-slate-600 border border-slate-200 hover:bg-indigo-50 hover:text-indigo-700 hover:border-indigo-200 transition cursor-pointer"
            title="Mở sổ từ vựng trọng tâm của đề"
          >
            <Languages className="w-3 h-3" />
            <span>Từ vựng</span>
          </button>
        </div>

        {/* Khung thống kê và các nút điều khiển đúng chuẩn Ảnh 2 */}
        <div className="pt-1">
          {totalQuestions > 0 ? (
            <StudentCardProgressAction
              progressKey={`mock-test-${test.id}`}
              totalQuestions={totalQuestions}
              actionLabel="Luyện tập"
              onStart={() => onOpenPractice(test, false)}
              onRedoWrong={() => onOpenPractice(test, true)}
              onOpenTheory={() => onOpenTranscript(test)}
              onOpenSaved={() => onOpenVocab(test)}
              secondaryAction={{
                label: "Thi thử",
                icon: <Play className="w-3 h-3 fill-current" />,
                onClick: () => onOpenExam(test),
                className: "px-3.5 py-1.5 rounded-full bg-blue-600 hover:bg-blue-700 active:scale-95 text-white font-extrabold text-xs transition shadow-xs hover:shadow-md cursor-pointer flex items-center justify-center gap-1 shrink-0",
              }}
            />
          ) : (
            <p className="rounded-xl border border-amber-200 bg-amber-50 p-3 text-xs text-amber-800">
              Đề thi hiện chưa có câu hỏi.
            </p>
          )}
        </div>
      </div>
    </div>
  );
}

export const StudentMockTestCardGrid: React.FC<StudentMockTestCardGridProps> = ({
  tests,
  collections,
  selectedVol,
  setSelectedVol,
  onOpenExam,
  onOpenPractice,
  onOpenTranscript,
  onOpenVocab,
  onOpenHistory,
}) => {
  const [searchQuery, setSearchQuery] = useState("");
  const [selectedDifficulty, setSelectedDifficulty] = useState<string>("ALL");

  const totalPublishedCount = useMemo(
    () => collections.reduce((sum, c) => sum + (c.publishedTests || 0), 0),
    [collections]
  );

  const filteredTests = useMemo(() => {
    return tests.filter((t) => {
      const matchSearch =
        searchQuery.trim() === "" ||
        t.title.toLowerCase().includes(searchQuery.toLowerCase()) ||
        t.id.toString().includes(searchQuery);
      const normalizedDiff =
        t.difficulty === "Dễ" || t.difficulty === "EASY"
          ? "Dễ"
          : t.difficulty === "Khó" || t.difficulty === "HARD"
            ? "Khó"
            : "Trung bình";
      const matchDiff = selectedDifficulty === "ALL" || normalizedDiff === selectedDifficulty;

      return matchSearch && matchDiff;
    });
  }, [tests, searchQuery, selectedDifficulty]);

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
  } = useClientPagination(filteredTests, 9);

  return (
    <div className="space-y-6">
      {/* Bộ lọc theo Vol, Cấp độ & Tìm kiếm */}
      <div className="flex flex-col xl:flex-row xl:items-center justify-between gap-3 bg-white p-4 rounded-2xl border border-slate-200/80 shadow-xs">
        {/* Tìm kiếm & Cấp độ */}
        <div className="flex flex-col sm:flex-row items-stretch sm:items-center gap-2 w-full xl:w-auto">
          <div className="relative w-full sm:w-64 lg:w-72">
            <Search className="w-4 h-4 text-slate-400 absolute left-3.5 top-1/2 -translate-y-1/2" />
            <input
              type="text"
              placeholder="Tìm theo số đề, tên bài thi..."
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              className="w-full pl-10 pr-3.5 py-2.5 text-xs rounded-xl border border-slate-200 focus:outline-hidden focus:border-blue-500 focus:ring-1 focus:ring-blue-500 bg-slate-50/50"
            />
          </div>

          <select
            value={selectedDifficulty}
            onChange={(e) => setSelectedDifficulty(e.target.value)}
            className="px-3 py-2.5 text-xs font-bold text-slate-700 rounded-xl border border-slate-200 bg-slate-50 hover:bg-white focus:outline-hidden focus:border-blue-500 cursor-pointer"
            aria-label="Lọc theo cấp độ đề thi"
          >
            <option value="ALL">Tất cả cấp độ</option>
            <option value="Dễ">Cấp độ: Dễ</option>
            <option value="Trung bình">Cấp độ: Trung bình</option>
            <option value="Khó">Cấp độ: Khó</option>
          </select>
        </div>

        {/* Chuyển Bộ sưu tập */}
        <div className="flex items-center gap-2 flex-wrap">
          <div className="flex items-center gap-1.5 p-1 bg-slate-100 rounded-xl flex-wrap">
            <button
              type="button"
              onClick={() => setSelectedVol("all")}
              className={`px-3.5 py-1.5 rounded-lg text-xs font-bold transition cursor-pointer ${
                selectedVol === "all"
                  ? "bg-white text-blue-600 shadow-xs"
                  : "text-slate-600 hover:text-slate-900"
              }`}
            >
              Tất cả ({totalPublishedCount})
            </button>
            {collections.map((col) => (
              <button
                key={col.id}
                type="button"
                onClick={() => setSelectedVol(col.id)}
                className={`px-3.5 py-1.5 rounded-lg text-xs font-bold transition cursor-pointer ${
                  selectedVol === col.id
                    ? "bg-white text-blue-600 shadow-xs"
                    : "text-slate-600 hover:text-slate-900"
                }`}
              >
                {col.name} ({col.publishedTests})
              </button>
            ))}
          </div>
        </div>
      </div>

      {/* Grid danh sách đề thi */}
      {filteredTests.length === 0 ? (
        <div className="p-12 text-center text-slate-500 bg-white rounded-3xl border border-slate-200/80 text-xs space-y-1">
          <p className="font-semibold text-slate-700">Chưa có đề thi TOEIC nào được xuất bản hoặc phù hợp với bộ lọc.</p>
          <p className="text-slate-400">Vui lòng đổi bộ sưu tập / từ khóa tìm kiếm hoặc xuất bản đề thi ở trang Quản trị.</p>
        </div>
      ) : (
        <div className="space-y-3">
          <div className="max-h-[720px] sm:max-h-[760px] overflow-y-auto p-1 pr-2">
            <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4 sm:gap-5">
              {paginatedItems.map((test) => (
                <StudentMockTestCardItem
                  key={test.id}
                  test={test}
                  collectionName={resolveCollectionBadgeName(test.volId, collections)}
                  onOpenExam={onOpenExam}
                  onOpenPractice={onOpenPractice}
                  onOpenTranscript={onOpenTranscript}
                  onOpenVocab={onOpenVocab}
                  onOpenHistory={onOpenHistory}
                />
              ))}
            </div>
          </div>
          <PaginationBar
            currentPage={currentPage}
            totalPages={totalPages}
            pageSize={pageSize}
            pageSizeOptions={[9, 18, 27]}
            totalItems={totalItems}
            firstVisibleIndex={firstVisibleIndex}
            lastVisibleIndex={lastVisibleIndex}
            itemLabel="đề thi"
            minItemsToShow={9}
            onPageChange={setPage}
            onPageSizeChange={setPageSize}
            ariaLabel="Phân trang danh sách đề thi thử"
          />
        </div>
      )}
    </div>
  );
};

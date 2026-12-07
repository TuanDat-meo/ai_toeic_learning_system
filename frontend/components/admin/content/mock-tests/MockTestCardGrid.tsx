"use client";

import React from "react";
import { TestItem } from "@/app/admin/content/mock-tests/types";
import type { MockTestCollectionItem } from "@/lib/api/mockTests";
import { PaginationBar, useClientPagination } from "@/components/common/PaginationBar";
import { roundToeicScoreTo5 } from "@/lib/mockTestScoring";
import {
  Pencil,
  Trash2,
  Eye,
  ClipboardCheck,
  CheckCircle2,
  Clock,
} from "lucide-react";

interface MockTestCardGridProps {
  tests: TestItem[];
  collections?: MockTestCollectionItem[];
  viewMode: "table" | "grid";
  onEditTest: (test: TestItem, e?: React.MouseEvent) => void;
  onConfirmDeleteTest: (test: TestItem) => void;
  onOpenDetail: (test: TestItem) => void;
  onOpenAudit: (test: TestItem) => void;
  onOpenCompose?: (test: TestItem) => void;
  onToggleStatus?: (test: TestItem, e?: React.MouseEvent) => void;
}

function getCollectionLabel(test: TestItem, collections: MockTestCollectionItem[]): string {
  const matched = collections.find((c) => c.id === test.volId);
  if (matched) return matched.name;
  if (test.year) return `ETS ${test.year}`;
  if (test.volId === "vol1" || test.volId === "ets2024") return "ETS 2024";
  if (test.volId === "vol2" || test.volId === "ets2023") return "ETS 2023";
  if (test.volId === "vol3" || test.volId === "ets2022") return "ETS 2022";
  return (test.volId || "TOEIC").toUpperCase();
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

function MockTestTableRow({
  test,
  collections,
  onEditTest,
  onConfirmDeleteTest,
  onOpenDetail,
  onOpenAudit,
  onOpenCompose,
  onToggleStatus,
}: {
  test: TestItem;
  collections: MockTestCollectionItem[];
  onEditTest: (test: TestItem, e?: React.MouseEvent) => void;
  onConfirmDeleteTest: (test: TestItem) => void;
  onOpenDetail: (test: TestItem) => void;
  onOpenAudit: (test: TestItem) => void;
  onOpenCompose?: (test: TestItem) => void;
  onToggleStatus?: (test: TestItem, e?: React.MouseEvent) => void;
}) {
  const attemptsCount = test.attemptCount || (test.historyAttempts ? test.historyAttempts.length : 0);
  const rawAvg = test.avgScore ?? test.score ?? 0;
  const avgScore = rawAvg > 0 ? roundToeicScoreTo5(rawAvg) : 0;
  const isDraft = test.status === "DRAFT" || test.status === "Bản nháp";
  const diffBadge = getDifficultyBadge(test.difficulty);

  return (
    <tr className="group hover:bg-slate-50/70 transition">
      <td className="py-3.5 px-4">
        <div className="flex items-start gap-2.5">
          <div>
            <p className="font-bold text-slate-900 leading-snug">{test.title}</p>
            <div className="flex items-center gap-1.5 mt-0.5 flex-wrap">
              <span className="text-[10px] font-mono font-bold text-blue-600 bg-blue-50 px-1.5 py-0.5 rounded">
                #{test.id}
              </span>
              {test.creationSource === "QUESTION_BANK" && (
                <span className="text-[10px] font-bold px-2 py-0.5 rounded-full bg-indigo-50 text-indigo-700 border border-indigo-200">
                  Ngân hàng câu hỏi
                </span>
              )}
              <span className={`text-[10px] font-bold px-2 py-0.5 rounded-full border ${diffBadge.classes}`}>
                {diffBadge.label}
              </span>
              {(test.totalQuestions ?? 0) === 0 && (
                <span
                  className="text-[10px] font-bold px-2 py-0.5 rounded-full bg-amber-50 text-amber-800 border border-amber-200"
                  title="Đề thi chưa có câu hỏi — chưa thể xuất bản cho học viên"
                >
                  Chưa có câu hỏi
                </span>
              )}
              <span className="text-[10px] text-slate-400">
                {test.totalQuestions ?? 0} câu · {test.durationMinutes ?? 0} phút
              </span>
            </div>
          </div>
        </div>
      </td>

      <td className="py-3.5 px-4 whitespace-nowrap">
        <span className="px-2.5 py-1 rounded-full text-[11px] font-extrabold bg-blue-50 text-blue-700 border border-blue-200 whitespace-nowrap inline-flex items-center">
          {getCollectionLabel(test, collections)}
        </span>
      </td>

      <td className="py-3.5 px-4 whitespace-nowrap">
        <div className="space-y-0.5 text-xs">
          <span className="font-bold text-slate-900 font-mono block">
            {test.totalQuestions ?? 0} câu • {test.durationMinutes ?? 0} phút
          </span>
          <span className="text-[11px] text-slate-500">Cấu trúc Part 1 – Part 7</span>
        </div>
      </td>

      <td className="py-3.5 px-4 min-w-[160px] whitespace-nowrap">
        <div className="space-y-0.5">
          <span className="text-xs font-bold text-slate-800 block">
            Điểm TB: {avgScore > 0 ? `${avgScore} / 990 điểm` : "Chưa có lượt thi"}
          </span>
          <span className="text-[10px] text-slate-500">
            {attemptsCount > 0 ? `${attemptsCount} học viên đã làm` : "Chưa có bài nộp"}
          </span>
        </div>
      </td>

      <td className="py-3.5 px-4 whitespace-nowrap">
        <button
          type="button"
          onClick={(e) => onToggleStatus?.(test, e)}
          className={`inline-flex items-center gap-1 px-2.5 py-1 rounded-full text-[10px] font-bold border transition cursor-pointer whitespace-nowrap ${
            isDraft
              ? "bg-amber-50 text-amber-700 border-amber-200 hover:bg-amber-100"
              : "bg-emerald-50 text-emerald-700 border-emerald-200 hover:bg-emerald-100"
          }`}
          title={
            isDraft
              ? "Bản nháp (học viên chưa thấy) - Nhấp để xuất bản"
              : "Đã xuất bản (học viên đang thấy) - Nhấp để chuyển về bản nháp"
          }
        >
          {isDraft ? (
            <>
              <Clock className="w-3 h-3 text-amber-600" />
              <span>Bản nháp</span>
            </>
          ) : (
            <>
              <CheckCircle2 className="w-3 h-3 text-emerald-600" />
              <span>Đã xuất bản</span>
            </>
          )}
        </button>
      </td>

      <td className="sticky right-0 z-10 bg-white/95 group-hover:bg-slate-50/95 backdrop-blur-xs py-3.5 px-3 sm:px-4 text-center whitespace-nowrap border-l border-slate-100 shadow-[-6px_0_10px_-4px_rgba(0,0,0,0.06)]">
        <div className="flex items-center justify-center gap-1.5">
          <button
            type="button"
            onClick={() => onOpenDetail(test)}
            className="p-1.5 sm:p-2 rounded-xl border border-blue-200 bg-blue-50/70 hover:bg-blue-100 text-blue-700 transition cursor-pointer"
            title="Xem chi tiết đề thi, đáp án & từ vựng"
          >
            <Eye className="w-3.5 h-3.5 sm:w-4 sm:h-4" />
          </button>
          {onOpenCompose && (
            <button
              type="button"
              onClick={() => onOpenCompose(test)}
              className={`rounded-xl border border-indigo-200 bg-indigo-50/70 hover:bg-indigo-100 text-indigo-700 transition cursor-pointer flex items-center gap-1 whitespace-nowrap ${
                test.creationSource === "QUESTION_BANK" && (test.totalQuestions ?? 0) === 0
                  ? "px-2.5 py-1.5 text-xs font-bold"
                  : "p-1.5 sm:p-2"
              }`}
              title="Soạn / xem cấu trúc từ Ngân hàng câu hỏi"
            >
              <CheckCircle2 className="w-3.5 h-3.5 sm:w-4 sm:h-4 shrink-0" />
              {test.creationSource === "QUESTION_BANK" && (test.totalQuestions ?? 0) === 0 && (
                <span>Chọn câu từ NH</span>
              )}
            </button>
          )}
          <button
            type="button"
            onClick={() => onOpenAudit(test)}
            className="p-1.5 sm:p-2 rounded-xl border border-emerald-200 bg-emerald-50/70 hover:bg-emerald-100 text-emerald-700 transition cursor-pointer"
            title="Kiểm duyệt & đối soát toàn bộ đề thi"
          >
            <ClipboardCheck className="w-3.5 h-3.5 sm:w-4 sm:h-4" />
          </button>
          <button
            type="button"
            onClick={(e) => onEditTest(test, e)}
            className="p-1.5 sm:p-2 rounded-xl border border-slate-200 hover:bg-amber-50 text-amber-600 transition cursor-pointer"
            title="Chỉnh sửa thông tin đề thi"
          >
            <Pencil className="w-3.5 h-3.5 sm:w-4 sm:h-4" />
          </button>
          <button
            type="button"
            onClick={() => onConfirmDeleteTest(test)}
            className="p-1.5 sm:p-2 rounded-xl border border-slate-200 hover:bg-rose-50 text-rose-600 transition cursor-pointer"
            title="Xóa đề thi này"
          >
            <Trash2 className="w-3.5 h-3.5 sm:w-4 sm:h-4" />
          </button>
        </div>
      </td>
    </tr>
  );
}

function MockTestGridItem({
  test,
  collections,
  onEditTest,
  onConfirmDeleteTest,
  onOpenDetail,
  onOpenAudit,
  onOpenCompose,
  onToggleStatus,
}: {
  test: TestItem;
  collections: MockTestCollectionItem[];
  onEditTest: (test: TestItem, e?: React.MouseEvent) => void;
  onConfirmDeleteTest: (test: TestItem) => void;
  onOpenDetail: (test: TestItem) => void;
  onOpenAudit: (test: TestItem) => void;
  onOpenCompose?: (test: TestItem) => void;
  onToggleStatus?: (test: TestItem, e?: React.MouseEvent) => void;
}) {
  const attemptsCount = test.attemptCount || (test.historyAttempts ? test.historyAttempts.length : 0);
  const rawAvg = test.avgScore ?? test.score ?? 0;
  const avgScore = rawAvg > 0 ? roundToeicScoreTo5(rawAvg) : 0;
  const isDraft = test.status === "DRAFT" || test.status === "Bản nháp";
  const diffBadge = getDifficultyBadge(test.difficulty);

  return (
    <div className="bg-white rounded-3xl border border-slate-200/80 p-4 sm:p-5 shadow-xs hover:shadow-md hover:border-blue-300 transition-all flex flex-col justify-between group min-w-0">
      <div className="space-y-3">
        {/* Header */}
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-1.5 min-w-0">
            <span className="text-[10px] font-extrabold px-2.5 py-0.5 rounded-md bg-blue-50 text-blue-700 border border-blue-200 truncate">
              {getCollectionLabel(test, collections)}
            </span>
            {test.creationSource === "QUESTION_BANK" && (
              <span className="text-[10px] font-bold px-2 py-0.5 rounded-full bg-indigo-50 text-indigo-700 border border-indigo-200 whitespace-nowrap">
                Ngân hàng
              </span>
            )}
            <span className={`text-[10px] font-bold px-2 py-0.5 rounded-full border whitespace-nowrap ${diffBadge.classes}`}>
              {diffBadge.label.replace("Cấp độ: ", "")}
            </span>
          </div>
          <span className="text-[10px] font-mono font-bold text-slate-400 shrink-0">
            #{test.id}
          </span>
        </div>

        {/* Title */}
        <div>
          <h3 className="text-sm sm:text-base font-bold text-slate-900 group-hover:text-blue-600 transition-colors line-clamp-2">
            {test.title}
          </h3>
          <p className="text-xs text-slate-400 mt-0.5">
            {test.totalQuestions ?? 0} câu • {test.durationMinutes ?? 0} phút
          </p>
        </div>

        {/* Thông tin quy mô quản trị nội dung */}
        <div className="p-3 bg-slate-50/90 rounded-2xl border border-slate-200/80 space-y-1.5 text-xs">
          <div className="flex justify-between items-center gap-2 text-slate-600">
            <span className="font-medium">Tổng số câu hỏi:</span>
            <strong
              className={`font-mono font-bold whitespace-nowrap ${
                (test.totalQuestions ?? 0) === 0 ? "text-amber-700" : "text-blue-700"
              }`}
            >
              {(test.totalQuestions ?? 0) === 0 ? "0 câu (Chưa có câu hỏi)" : `${test.totalQuestions} câu`}
            </strong>
          </div>
          <div className="flex justify-between items-center gap-2 text-slate-600">
            <span className="font-medium">Thời gian chuẩn:</span>
            <span className="font-mono text-slate-800 font-semibold whitespace-nowrap">
              {test.durationMinutes ?? 0} phút
            </span>
          </div>
          <div className="flex justify-between items-center gap-2 text-slate-600">
            <span className="font-medium">Cấu trúc đề thi:</span>
            <span className="text-slate-800 font-semibold whitespace-nowrap">Part 1 - Part 7</span>
          </div>
        </div>

        {/* Metrics */}
        <div className="p-3 bg-slate-50/70 rounded-2xl border border-slate-200/70 space-y-1.5 text-xs">
          <div className="flex items-center justify-between gap-2 text-slate-600">
            <span>Điểm TB học viên:</span>
            <strong className="text-blue-700 font-mono font-bold whitespace-nowrap">
              {avgScore > 0 ? `${avgScore} / 990 điểm` : "Chưa có lượt thi"}
            </strong>
          </div>
          <div className="flex items-center justify-between gap-2 text-slate-500 text-[11px]">
            <span>Số học viên đã làm:</span>
            <span className="font-semibold text-slate-700 whitespace-nowrap">
              {attemptsCount > 0 ? `${attemptsCount} học viên` : "Chưa có bài nộp"}
            </span>
          </div>
          <div className="flex justify-between items-center gap-2 text-slate-600">
            <span>Trạng thái:</span>
            <button
              type="button"
              onClick={(e) => onToggleStatus?.(test, e)}
              className={`inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[10px] font-bold border transition cursor-pointer whitespace-nowrap ${
                isDraft
                  ? "bg-amber-50 text-amber-700 border-amber-200 hover:bg-amber-100"
                  : "bg-emerald-50 text-emerald-700 border-emerald-200 hover:bg-emerald-100"
              }`}
              title={
                isDraft
                  ? "Bản nháp (học viên chưa thấy) - Nhấp để xuất bản"
                  : "Đã xuất bản (học viên đang thấy) - Nhấp để chuyển về bản nháp"
              }
            >
              {isDraft ? (
                <>
                  <Clock className="w-3 h-3 text-amber-600" />
                  <span>Bản nháp</span>
                </>
              ) : (
                <>
                  <CheckCircle2 className="w-3 h-3 text-emerald-600" />
                  <span>Đã xuất bản</span>
                </>
              )}
            </button>
          </div>
        </div>
      </div>

      {/* Admin Actions chuẩn Reading: Chi tiết + Kiểm duyệt + Sửa + Xóa */}
      <div className="pt-3 border-t border-slate-100 flex flex-wrap items-center justify-between gap-2 mt-4">
        <div className="flex items-center gap-1.5 flex-wrap">
          <button
            type="button"
            onClick={() => onOpenDetail(test)}
            className="px-2.5 py-1.5 rounded-xl border border-blue-200 bg-blue-50/70 hover:bg-blue-100 text-blue-700 text-xs font-bold transition flex items-center gap-1 cursor-pointer whitespace-nowrap"
            title="Xem chi tiết đề thi, cấu trúc 7 Part & đáp án"
          >
            <Eye className="w-3.5 h-3.5 shrink-0" />
            <span>Chi tiết</span>
          </button>
          {onOpenCompose && (
            <button
              type="button"
              onClick={() => onOpenCompose(test)}
              className={`rounded-xl border border-indigo-200 bg-indigo-50/70 hover:bg-indigo-100 text-indigo-700 transition cursor-pointer flex items-center gap-1 whitespace-nowrap ${
                test.creationSource === "QUESTION_BANK" && (test.totalQuestions ?? 0) === 0
                  ? "px-2.5 py-1.5 text-xs font-bold"
                  : "p-1.5 sm:p-2"
              }`}
              title="Soạn / xem cấu trúc từ Ngân hàng câu hỏi"
            >
              <CheckCircle2 className="w-3.5 h-3.5 sm:w-4 sm:h-4 shrink-0" />
              {test.creationSource === "QUESTION_BANK" && (test.totalQuestions ?? 0) === 0 && (
                <span>Chọn câu từ NH</span>
              )}
            </button>
          )}
          <button
            type="button"
            onClick={() => onOpenAudit(test)}
            className="px-2.5 py-1.5 rounded-xl border border-emerald-200 bg-emerald-50 hover:bg-emerald-100 text-emerald-700 text-xs font-bold transition flex items-center gap-1 cursor-pointer whitespace-nowrap"
            title="Kiểm duyệt & đối soát toàn bộ đề thi"
          >
            <ClipboardCheck className="w-3.5 h-3.5 shrink-0" />
            <span>Kiểm duyệt</span>
          </button>
        </div>

        <div className="flex items-center gap-1 ml-auto shrink-0">
          <button
            type="button"
            onClick={(e) => onEditTest(test, e)}
            className="p-1.5 rounded-xl border border-slate-200 hover:bg-amber-50 text-amber-600 transition cursor-pointer"
            title="Chỉnh sửa thông tin đề thi"
          >
            <Pencil className="w-3.5 h-3.5" />
          </button>
          <button
            type="button"
            onClick={() => onConfirmDeleteTest(test)}
            className="p-1.5 rounded-xl border border-slate-200 hover:bg-rose-50 text-rose-600 transition cursor-pointer"
            title="Xóa đề thi"
          >
            <Trash2 className="w-3.5 h-3.5" />
          </button>
        </div>
      </div>
    </div>
  );
}

export const MockTestCardGrid: React.FC<MockTestCardGridProps> = ({
  tests,
  collections = [],
  viewMode,
  onEditTest,
  onConfirmDeleteTest,
  onOpenDetail,
  onOpenAudit,
  onOpenCompose,
  onToggleStatus,
}) => {
  const defaultPageSize = viewMode === "table" ? 3 : 9;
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
  } = useClientPagination(tests, defaultPageSize);

  if (tests.length === 0) {
    return (
      <div className="p-12 text-center text-slate-400 bg-white rounded-3xl border border-slate-200/80 text-xs">
        Chưa có đề thi nào. Hãy bấm &quot;Import đề thi (7 Part)&quot; để nạp đề thi thật từ file của bạn.
      </div>
    );
  }

  return (
    <div className="space-y-4">
      {/* TABLE VIEW */}
      {viewMode === "table" && (
        <div className="bg-white rounded-3xl border border-slate-200/80 shadow-xs overflow-hidden">
          <div className="max-h-[480px] sm:max-h-[520px] overflow-auto">
            <table className="w-full text-left border-collapse text-xs min-w-[820px]">
              <thead>
                <tr className="bg-slate-50/95 border-b border-slate-200/80 text-slate-500 font-bold uppercase tracking-wider text-[11px] whitespace-nowrap">
                  <th className="sticky top-0 z-20 bg-slate-50/95 backdrop-blur-xs shadow-[inset_0_-1px_0_0_rgb(226,232,240)] py-3.5 px-4 min-w-[200px]">
                    Tên đề thi &amp; Mã
                  </th>
                  <th className="sticky top-0 z-20 bg-slate-50/95 backdrop-blur-xs shadow-[inset_0_-1px_0_0_rgb(226,232,240)] py-3.5 px-4 min-w-[120px]">
                    Tập đề
                  </th>
                  <th className="sticky top-0 z-20 bg-slate-50/95 backdrop-blur-xs shadow-[inset_0_-1px_0_0_rgb(226,232,240)] py-3.5 px-4 min-w-[170px]">
                    Cấu trúc bài thi
                  </th>
                  <th className="sticky top-0 z-20 bg-slate-50/95 backdrop-blur-xs shadow-[inset_0_-1px_0_0_rgb(226,232,240)] py-3.5 px-4 min-w-[150px]">
                    Lượt thi &amp; Thang điểm
                  </th>
                  <th className="sticky top-0 z-20 bg-slate-50/95 backdrop-blur-xs shadow-[inset_0_-1px_0_0_rgb(226,232,240)] py-3.5 px-4 min-w-[130px]">
                    Trạng thái
                  </th>
                  <th className="sticky top-0 right-0 z-30 bg-slate-50/95 backdrop-blur-xs py-3.5 px-4 text-center min-w-[160px] border-l border-slate-200/80 shadow-[-6px_0_10px_-4px_rgba(0,0,0,0.06),inset_0_-1px_0_0_rgb(226,232,240)]">
                    Thao tác quản trị
                  </th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 font-medium text-slate-700">
                {paginatedItems.map((test) => (
                  <MockTestTableRow
                    key={test.id}
                    test={test}
                    collections={collections}
                    onEditTest={onEditTest}
                    onConfirmDeleteTest={onConfirmDeleteTest}
                    onOpenDetail={onOpenDetail}
                    onOpenAudit={onOpenAudit}
                    onOpenCompose={onOpenCompose}
                    onToggleStatus={onToggleStatus}
                  />
                ))}
              </tbody>
            </table>
          </div>
          <PaginationBar
            currentPage={currentPage}
            totalPages={totalPages}
            pageSize={pageSize}
            pageSizeOptions={[3, 6, 9, 18]}
            totalItems={totalItems}
            firstVisibleIndex={firstVisibleIndex}
            lastVisibleIndex={lastVisibleIndex}
            itemLabel="đề thi"
            minItemsToShow={defaultPageSize}
            onPageChange={setPage}
            onPageSizeChange={setPageSize}
            ariaLabel="Phân trang danh sách đề thi quản trị"
            className="rounded-none border-0 border-t border-slate-100 shadow-none"
          />
        </div>
      )}

      {/* GRID VIEW: 3 cột trên desktop x 3 hàng = 9 đề mặc định */}
      {viewMode === "grid" && (
        <div className="space-y-3">
          <div className="max-h-[900px] lg:max-h-[1300px] overflow-y-auto p-1 pr-2">
            <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4 sm:gap-5">
              {paginatedItems.map((test) => (
                <MockTestGridItem
                  key={test.id}
                  test={test}
                  collections={collections}
                  onEditTest={onEditTest}
                  onConfirmDeleteTest={onConfirmDeleteTest}
                  onOpenDetail={onOpenDetail}
                  onOpenAudit={onOpenAudit}
                  onToggleStatus={onToggleStatus}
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
            minItemsToShow={defaultPageSize}
            onPageChange={setPage}
            onPageSizeChange={setPageSize}
            ariaLabel="Phân trang danh sách đề thi quản trị"
          />
        </div>
      )}
    </div>
  );
};

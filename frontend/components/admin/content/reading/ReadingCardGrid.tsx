"use client";

import React from "react";
import { formatReadingPartLabel } from "@/lib/readingPassageUtils";
import { ExerciseCardData } from "@/app/admin/content/reading/types";
import { PaginationBar, useClientPagination } from "@/components/common/PaginationBar";
import {
  Pencil,
  Trash2,
  BookOpen,
  Eye,
  CheckCircle2,
  Play,
  ClipboardCheck,
  FileEdit,
  Sparkles,
} from "lucide-react";

interface ReadingCardGridProps {
  cards: ExerciseCardData[];
  viewMode: "table" | "grid";
  highlightedCardId?: string | null;
  highlightedCardIds?: string[];
  onStartPractice: (card: ExerciseCardData) => void;
  onOpenTheory: (card: ExerciseCardData) => void;
  onOpenEditCard: (card: ExerciseCardData, e?: React.MouseEvent) => void;
  onOpenDeleteConfirm: (card: ExerciseCardData) => void;
  onToggleCardStatus?: (card: ExerciseCardData) => void;
  onDeleteAllDrafts?: (draftCards: ExerciseCardData[]) => void;
  onPublishAllDrafts?: (draftCards: ExerciseCardData[]) => void;
}

function ReadingTableRow({
  card,
  isHighlighted,
  onStartPractice,
  onOpenTheory,
  onOpenEditCard,
  onOpenDeleteConfirm,
  onToggleCardStatus,
}: {
  card: ExerciseCardData;
  isHighlighted?: boolean;
  onStartPractice: (card: ExerciseCardData) => void;
  onOpenTheory: (card: ExerciseCardData) => void;
  onOpenEditCard: (card: ExerciseCardData, e?: React.MouseEvent) => void;
  onOpenDeleteConfirm: (card: ExerciseCardData) => void;
  onToggleCardStatus?: (card: ExerciseCardData) => void;
}) {
  const isDraft = card.status === "draft";

  return (
    <tr
      className={`transition-all duration-300 ${
        isHighlighted
          ? "bg-emerald-50/50 ring-2 ring-emerald-400"
          : "hover:bg-slate-50/70"
      }`}
    >
      <td className="py-3.5 px-4">
        <div className="flex items-center gap-2">
          <p className="font-bold text-slate-900 leading-snug">{card.title}</p>
          {isHighlighted && (
            <span className="text-[10px] font-extrabold px-2 py-0.5 rounded-full bg-emerald-600 text-white animate-pulse whitespace-nowrap shrink-0 shadow-xs">
              ✨ Mới thêm ✨
            </span>
          )}
        </div>
        {card.tag && (
          <span className="text-[10px] font-bold text-blue-600 bg-blue-50 px-2 py-0.5 rounded inline-block mt-0.5 whitespace-nowrap">
            {card.tag}
          </span>
        )}
      </td>

      <td className="py-3.5 px-4 whitespace-nowrap">
        <span className="px-2.5 py-1 rounded-full text-[11px] font-extrabold bg-blue-50 text-blue-700 border border-blue-200 uppercase whitespace-nowrap inline-flex items-center">
          {card.category}
        </span>
      </td>

      <td className="py-3.5 px-4 text-center font-bold text-slate-900 font-mono whitespace-nowrap">
        {card.totalQuestions} câu
      </td>

      <td className="py-3.5 px-4 whitespace-nowrap">
        {isDraft ? (
          <button
            type="button"
            onClick={() => onToggleCardStatus?.(card)}
            className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full text-[10px] font-bold bg-amber-50 text-amber-800 border border-amber-300 hover:bg-amber-100 transition cursor-pointer shadow-2xs"
            title="Đang là Bản nháp (học viên chưa nhìn thấy). Bấm vào đây nếu muốn Phát hành!"
          >
            <FileEdit className="w-3 h-3 text-amber-600" />
            <span>Bản nháp</span>
          </button>
        ) : (
          <button
            type="button"
            onClick={() => onToggleCardStatus?.(card)}
            className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full text-[10px] font-bold bg-emerald-50 text-emerald-700 border border-emerald-200 hover:bg-emerald-100 transition cursor-pointer shadow-2xs"
            title="Đã phát hành cho học viên. Bấm vào đây nếu muốn chuyển về Bản nháp!"
          >
            <CheckCircle2 className="w-3 h-3 text-emerald-600" />
            <span>Đã phát hành</span>
          </button>
        )}
      </td>

      <td className="sticky right-0 z-10 bg-white/95 group-hover:bg-slate-50/95 backdrop-blur-xs py-3.5 px-3 sm:px-4 text-center whitespace-nowrap border-l border-slate-100 shadow-[-6px_0_10px_-4px_rgba(0,0,0,0.06)]">
        <div className="flex items-center justify-center gap-1.5">
          <button
            type="button"
            onClick={() => onOpenTheory(card)}
            className="p-1.5 sm:p-2 rounded-xl border border-blue-200 bg-blue-50/60 hover:bg-blue-100 text-blue-700 transition cursor-pointer"
            title="Xem chi tiết bài đọc & đáp án (Part 5, 6, 7)"
          >
            <Eye className="w-3.5 h-3.5 sm:w-4 sm:h-4" />
          </button>
          <button
            type="button"
            onClick={() => onStartPractice(card)}
            className="p-1.5 sm:p-2 rounded-xl border border-emerald-200 bg-emerald-50/60 hover:bg-emerald-100 text-emerald-700 transition cursor-pointer"
            title="Kiểm duyệt & đối soát đề thi"
          >
            <ClipboardCheck className="w-3.5 h-3.5 sm:w-4 sm:h-4" />
          </button>
          <button
            type="button"
            onClick={(e) => onOpenEditCard(card, e)}
            className="p-1.5 sm:p-2 rounded-xl border border-slate-200 hover:bg-amber-50 text-amber-600 transition cursor-pointer"
            title="Chỉnh sửa thông tin"
          >
            <Pencil className="w-3.5 h-3.5 sm:w-4 sm:h-4" />
          </button>
          <button
            type="button"
            onClick={() => onOpenDeleteConfirm(card)}
            className="p-1.5 sm:p-2 rounded-xl border border-slate-200 hover:bg-rose-50 text-rose-600 transition cursor-pointer"
            title="Xóa bài đọc"
          >
            <Trash2 className="w-3.5 h-3.5 sm:w-4 sm:h-4" />
          </button>
        </div>
      </td>
    </tr>
  );
}

function ReadingGridItem({
  card,
  isHighlighted,
  onStartPractice,
  onOpenTheory,
  onOpenEditCard,
  onOpenDeleteConfirm,
  onToggleCardStatus,
}: {
  card: ExerciseCardData;
  isHighlighted?: boolean;
  onStartPractice: (card: ExerciseCardData) => void;
  onOpenTheory: (card: ExerciseCardData) => void;
  onOpenEditCard: (card: ExerciseCardData, e?: React.MouseEvent) => void;
  onOpenDeleteConfirm: (card: ExerciseCardData) => void;
  onToggleCardStatus?: (card: ExerciseCardData) => void;
}) {
  const isDraft = card.status === "draft";

  return (
    <div
      className={`bg-white rounded-3xl border p-4 sm:p-5 shadow-xs hover:shadow-md transition-all flex flex-col justify-between group ${
        isHighlighted
          ? "border-emerald-400 ring-2 ring-emerald-300 bg-emerald-50/20 shadow-md"
          : "border-slate-200/80 hover:border-blue-400"
      }`}
    >
      <div className="space-y-3">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-1.5">
            <span className="text-[10px] font-extrabold px-2 py-0.5 rounded-md bg-blue-50 text-blue-700 border border-blue-200 uppercase whitespace-nowrap">
              {card.category}
            </span>
            {isDraft ? (
              <button
                type="button"
                onClick={() => onToggleCardStatus?.(card)}
                className="text-[10px] font-bold px-2 py-0.5 rounded-md bg-amber-50 text-amber-800 border border-amber-300 hover:bg-amber-100 transition inline-flex items-center gap-1 cursor-pointer"
                title="Đang là Bản nháp. Bấm để Phát hành!"
              >
                <FileEdit className="w-2.5 h-2.5 text-amber-600" />
                <span>Bản nháp</span>
              </button>
            ) : (
              <button
                type="button"
                onClick={() => onToggleCardStatus?.(card)}
                className="text-[10px] font-bold px-2 py-0.5 rounded-md bg-emerald-50 text-emerald-700 border border-emerald-200 hover:bg-emerald-100 transition inline-flex items-center gap-1 cursor-pointer"
                title="Đã phát hành. Bấm để chuyển về Bản nháp!"
              >
                <CheckCircle2 className="w-2.5 h-2.5 text-emerald-600" />
                <span>Đã phát hành</span>
              </button>
            )}
          </div>
          <div className="flex items-center gap-1.5">
            {isHighlighted && (
              <span className="text-[10px] font-extrabold px-2 py-0.5 rounded-full bg-emerald-600 text-white animate-pulse whitespace-nowrap">
                ✨ Mới thêm ✨
              </span>
            )}
            <span className="text-[11px] font-mono text-slate-400 whitespace-nowrap shrink-0">
              {card.totalQuestions} câu
            </span>
          </div>
        </div>

        <div>
          <h4 className="text-base font-bold text-slate-900 group-hover:text-blue-600 transition-colors line-clamp-1">
            {card.title}
          </h4>
          {card.tag && (
            <p className="text-xs text-slate-400 mt-0.5 line-clamp-1">{card.tag}</p>
          )}
        </div>

        {/* Quy mô bài học (Admin chỉ hiển thị tổng số câu) */}
        <div className="p-3 bg-slate-50/90 rounded-2xl border border-slate-200/80 space-y-1.5 text-xs">
          <div className="flex justify-between items-center gap-2 text-slate-600">
            <span className="font-medium">Tổng số câu hỏi:</span>
            <strong className="text-blue-700 font-mono font-bold whitespace-nowrap">{card.totalQuestions} câu</strong>
          </div>
          <div className="flex justify-between items-center gap-2 text-slate-600">
            <span className="font-medium">Phần thi:</span>
            <span className="text-slate-800 font-semibold whitespace-nowrap">{formatReadingPartLabel(card as any)}</span>
          </div>
        </div>
      </div>

      <div className="pt-3 border-t border-slate-100 flex flex-wrap items-center justify-between gap-2 mt-4">
        <div className="flex items-center gap-1.5">
          <button
            type="button"
            onClick={() => onOpenTheory(card)}
            className="px-2.5 py-1.5 rounded-xl border border-blue-200 bg-blue-50/70 hover:bg-blue-100 text-blue-700 text-xs font-bold transition flex items-center gap-1 cursor-pointer whitespace-nowrap"
            title="Xem chi tiết bài đọc & đáp án (Part 5, 6, 7)"
          >
            <Eye className="w-3.5 h-3.5 shrink-0" />
            <span>Chi tiết</span>
          </button>
          <button
            type="button"
            onClick={() => onStartPractice(card)}
            className="px-2.5 py-1.5 rounded-xl border border-emerald-200 bg-emerald-50 hover:bg-emerald-100 text-emerald-700 text-xs font-bold transition flex items-center gap-1 cursor-pointer whitespace-nowrap"
            title="Kiểm duyệt & đối soát đề thi"
          >
            <ClipboardCheck className="w-3.5 h-3.5 shrink-0" />
            <span>Kiểm duyệt</span>
          </button>
        </div>

        <div className="flex items-center gap-1 ml-auto">
          <button
            type="button"
            onClick={(e) => onOpenEditCard(card, e)}
            className="p-1.5 rounded-xl border border-slate-200 hover:bg-amber-50 text-amber-600 transition cursor-pointer"
            title="Chỉnh sửa bài tập"
          >
            <Pencil className="w-3.5 h-3.5" />
          </button>
          <button
            type="button"
            onClick={() => onOpenDeleteConfirm(card)}
            className="p-1.5 rounded-xl border border-slate-200 hover:bg-rose-50 text-rose-600 transition cursor-pointer"
            title="Xóa bài tập này"
          >
            <Trash2 className="w-3.5 h-3.5" />
          </button>
        </div>
      </div>
    </div>
  );
}

function ReadingTableFrame({
  items,
  maxHeightClass,
  isCardHighlighted,
  onStartPractice,
  onOpenTheory,
  onOpenEditCard,
  onOpenDeleteConfirm,
  onToggleCardStatus,
  footer,
}: {
  items: ExerciseCardData[];
  maxHeightClass: string;
  isCardHighlighted: (cardId: string) => boolean;
  onStartPractice: (card: ExerciseCardData) => void;
  onOpenTheory: (card: ExerciseCardData) => void;
  onOpenEditCard: (card: ExerciseCardData, e?: React.MouseEvent) => void;
  onOpenDeleteConfirm: (card: ExerciseCardData) => void;
  onToggleCardStatus?: (card: ExerciseCardData) => void;
  footer?: React.ReactNode;
}) {
  return (
    <div className="bg-white rounded-3xl border border-slate-200/80 shadow-xs overflow-hidden">
      <div className={`${maxHeightClass} overflow-auto`}>
        <table className="w-full text-left border-collapse text-xs sm:text-sm min-w-[760px]">
          <thead>
            <tr className="bg-slate-50/95 border-b border-slate-200/80 text-slate-500 font-bold uppercase tracking-wider text-[11px] sm:text-xs whitespace-nowrap">
              <th className="sticky top-0 z-20 bg-slate-50/95 backdrop-blur-xs shadow-[inset_0_-1px_0_0_rgb(226,232,240)] py-3.5 px-3 sm:px-4 min-w-[240px] sm:min-w-[280px]">
                Chuyên đề bài đọc
              </th>
              <th className="sticky top-0 z-20 bg-slate-50/95 backdrop-blur-xs shadow-[inset_0_-1px_0_0_rgb(226,232,240)] py-3.5 px-3 sm:px-4 min-w-[130px] sm:min-w-[150px]">
                Phần thi / Dạng bài
              </th>
              <th className="sticky top-0 z-20 bg-slate-50/95 backdrop-blur-xs shadow-[inset_0_-1px_0_0_rgb(226,232,240)] py-3.5 px-3 sm:px-4 text-center min-w-[90px] sm:min-w-[110px]">
                Số câu hỏi
              </th>
              <th className="sticky top-0 z-20 bg-slate-50/95 backdrop-blur-xs shadow-[inset_0_-1px_0_0_rgb(226,232,240)] py-3.5 px-3 sm:px-4 min-w-[120px] sm:min-w-[140px]">
                Trạng thái
              </th>
              <th className="sticky top-0 right-0 z-30 bg-slate-50/95 backdrop-blur-xs py-3.5 px-3 sm:px-4 text-center min-w-[140px] sm:min-w-[160px] border-l border-slate-200/80 shadow-[-6px_0_10px_-4px_rgba(0,0,0,0.06),inset_0_-1px_0_0_rgb(226,232,240)]">
                Thao tác quản trị
              </th>
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100 font-medium text-slate-700">
            {items.map((card) => (
              <ReadingTableRow
                key={card.id}
                card={card}
                isHighlighted={isCardHighlighted(card.id)}
                onStartPractice={onStartPractice}
                onOpenTheory={onOpenTheory}
                onOpenEditCard={onOpenEditCard}
                onOpenDeleteConfirm={onOpenDeleteConfirm}
                onToggleCardStatus={onToggleCardStatus}
              />
            ))}
          </tbody>
        </table>
      </div>
      {footer}
    </div>
  );
}

function DraftReadingScrollSection({
  items,
  viewMode,
  isCardHighlighted,
  onStartPractice,
  onOpenTheory,
  onOpenEditCard,
  onOpenDeleteConfirm,
  onToggleCardStatus,
}: {
  items: ExerciseCardData[];
  viewMode: "table" | "grid";
  isCardHighlighted: (cardId: string) => boolean;
  onStartPractice: (card: ExerciseCardData) => void;
  onOpenTheory: (card: ExerciseCardData) => void;
  onOpenEditCard: (card: ExerciseCardData, e?: React.MouseEvent) => void;
  onOpenDeleteConfirm: (card: ExerciseCardData) => void;
  onToggleCardStatus?: (card: ExerciseCardData) => void;
}) {
  if (viewMode === "table") {
    return (
      <ReadingTableFrame
        items={items}
        maxHeightClass="max-h-[248px] sm:max-h-[252px]"
        isCardHighlighted={isCardHighlighted}
        onStartPractice={onStartPractice}
        onOpenTheory={onOpenTheory}
        onOpenEditCard={onOpenEditCard}
        onOpenDeleteConfirm={onOpenDeleteConfirm}
        onToggleCardStatus={onToggleCardStatus}
      />
    );
  }

  return (
    <div className="max-h-[320px] sm:max-h-[360px] overflow-y-auto p-0.5 pr-1.5">
      <div className="grid grid-cols-1 @xl:grid-cols-2 @4xl:grid-cols-3 gap-4">
        {items.map((card) => (
          <ReadingGridItem
            key={card.id}
            card={card}
            isHighlighted={isCardHighlighted(card.id)}
            onStartPractice={onStartPractice}
            onOpenTheory={onOpenTheory}
            onOpenEditCard={onOpenEditCard}
            onOpenDeleteConfirm={onOpenDeleteConfirm}
            onToggleCardStatus={onToggleCardStatus}
          />
        ))}
      </div>
    </div>
  );
}

function PaginatedReadingSection({
  items,
  viewMode,
  isCardHighlighted,
  onStartPractice,
  onOpenTheory,
  onOpenEditCard,
  onOpenDeleteConfirm,
  onToggleCardStatus,
}: {
  items: ExerciseCardData[];
  viewMode: "table" | "grid";
  isCardHighlighted: (cardId: string) => boolean;
  onStartPractice: (card: ExerciseCardData) => void;
  onOpenTheory: (card: ExerciseCardData) => void;
  onOpenEditCard: (card: ExerciseCardData, e?: React.MouseEvent) => void;
  onOpenDeleteConfirm: (card: ExerciseCardData) => void;
  onToggleCardStatus?: (card: ExerciseCardData) => void;
}) {
  const defaultPageSize = viewMode === "table" ? 3 : 9;
  const pageSizeOptions = viewMode === "table" ? [3, 6, 9, 18] : [9, 18, 27];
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
  } = useClientPagination(items, defaultPageSize);

  if (items.length === 0) {
    return (
      <div className="p-6 text-center text-slate-400 bg-white rounded-2xl border border-dashed border-slate-200 text-xs">
        Không có bài học nào trong mục này với bộ lọc hiện tại.
      </div>
    );
  }

  if (viewMode === "table") {
    return (
      <ReadingTableFrame
        items={paginatedItems}
        maxHeightClass="max-h-[380px] sm:max-h-[420px]"
        isCardHighlighted={isCardHighlighted}
        onStartPractice={onStartPractice}
        onOpenTheory={onOpenTheory}
        onOpenEditCard={onOpenEditCard}
        onOpenDeleteConfirm={onOpenDeleteConfirm}
        onToggleCardStatus={onToggleCardStatus}
        footer={
          <PaginationBar
            currentPage={currentPage}
            totalPages={totalPages}
            pageSize={pageSize}
            pageSizeOptions={pageSizeOptions}
            totalItems={totalItems}
            firstVisibleIndex={firstVisibleIndex}
            lastVisibleIndex={lastVisibleIndex}
            itemLabel="bài"
            minItemsToShow={defaultPageSize}
            onPageChange={setPage}
            onPageSizeChange={setPageSize}
            ariaLabel="Phân trang danh sách bài đọc quản trị"
            className="rounded-none border-0 border-t border-slate-100 shadow-none"
          />
        }
      />
    );
  }

  return (
    <div className="space-y-3">
      <div className="max-h-[780px] sm:max-h-[840px] overflow-y-auto p-0.5 pr-1.5">
        <div className="grid grid-cols-1 @xl:grid-cols-2 @4xl:grid-cols-3 gap-4">
          {paginatedItems.map((card) => (
            <ReadingGridItem
              key={card.id}
              card={card}
              isHighlighted={isCardHighlighted(card.id)}
              onStartPractice={onStartPractice}
              onOpenTheory={onOpenTheory}
              onOpenEditCard={onOpenEditCard}
              onOpenDeleteConfirm={onOpenDeleteConfirm}
              onToggleCardStatus={onToggleCardStatus}
            />
          ))}
        </div>
      </div>
      <PaginationBar
        currentPage={currentPage}
        totalPages={totalPages}
        pageSize={pageSize}
        pageSizeOptions={pageSizeOptions}
        totalItems={totalItems}
        firstVisibleIndex={firstVisibleIndex}
        lastVisibleIndex={lastVisibleIndex}
        itemLabel="bài"
        minItemsToShow={defaultPageSize}
        onPageChange={setPage}
        onPageSizeChange={setPageSize}
        ariaLabel="Phân trang danh sách bài đọc quản trị"
      />
    </div>
  );
}

export const ReadingCardGrid: React.FC<ReadingCardGridProps> = ({
  cards,
  viewMode,
  highlightedCardId,
  highlightedCardIds = [],
  onStartPractice,
  onOpenTheory,
  onOpenEditCard,
  onOpenDeleteConfirm,
  onToggleCardStatus,
  onDeleteAllDrafts,
  onPublishAllDrafts,
}) => {
  const isCardHighlighted = (cardId: string) =>
    cardId === highlightedCardId || highlightedCardIds.includes(cardId);
  if (cards.length === 0) {
    return (
      <div className="p-12 text-center text-slate-400 bg-white rounded-3xl border border-slate-200/80 text-xs">
        Không tìm thấy chuyên đề đọc hiểu nào phù hợp với bộ lọc tìm kiếm.
      </div>
    );
  }

  const draftCards = cards.filter((c) => c.status === "draft");
  const publishedCards = cards.filter((c) => c.status !== "draft");

  const testCards = publishedCards.filter(
    (c) =>
      c.id.includes("-test-") ||
      (c.tag && c.tag.includes("Test")) ||
      c.title.includes("Test") ||
      c.title.includes("Bộ đề")
  );

  const levelCards = publishedCards.filter(
    (c) =>
      !testCards.some((tc) => tc.id === c.id) &&
      (c.subCategory === "levels" ||
        c.id.includes("-level-") ||
        c.title.startsWith("Lv.") ||
        c.title.includes("Level"))
  );

  const topicAndGrammarCards = publishedCards.filter(
    (c) => !testCards.some((tc) => tc.id === c.id) && !levelCards.some((lc) => lc.id === c.id)
  );

  const renderCardGrid = (items: ExerciseCardData[]) => (
    <PaginatedReadingSection
      items={items}
      viewMode={viewMode}
      isCardHighlighted={isCardHighlighted}
      onStartPractice={onStartPractice}
      onOpenTheory={onOpenTheory}
      onOpenEditCard={onOpenEditCard}
      onOpenDeleteConfirm={onOpenDeleteConfirm}
      onToggleCardStatus={onToggleCardStatus}
    />
  );

  return (
    <div className="@container w-full space-y-8">
      {/* Nhóm bộ đề đọc */}
      {/* NHÓM 0: BÀI ĐỌC MỚI THÊM & BẢN NHÁP (LUÔN ĐỨNG TRÊN CÙNG ĐỂ ADMIN DỄ THẤY) */}
      {draftCards.length > 0 && (
        <section className="space-y-3 p-4 sm:p-5 rounded-3xl bg-amber-50/40 border-2 border-amber-200/80 shadow-xs">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div>
              <h3 className="text-base font-bold text-slate-900 flex items-center gap-2">
                <span>✨ Bài Đọc Mới Thêm &amp; Bản Nháp Quản Trị</span>
                <span className="text-xs px-2.5 py-0.5 rounded-full bg-amber-500 text-white font-extrabold font-mono shadow-xs">
                  {draftCards.length} Bài
                </span>
              </h3>
              <p className="text-xs text-slate-600 mt-0.5">
                Các bộ đề vừa được import hoặc đang biên soạn ở trạng thái <strong>Bản nháp</strong> (học viên chưa nhìn thấy). Bạn có thể bấm vào huy hiệu trạng thái để Phát hành!
              </p>
            </div>

            {draftCards.length >= 2 && (
              <div className="flex flex-wrap items-center gap-2 shrink-0">
                {onPublishAllDrafts && (
                  <button
                    type="button"
                    onClick={() => onPublishAllDrafts(draftCards)}
                    className="px-3.5 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-bold shadow-xs transition flex items-center gap-1.5 cursor-pointer active:scale-95"
                    title="Phát hành toàn bộ các bài bản nháp cho học viên"
                  >
                    <CheckCircle2 className="w-3.5 h-3.5" />
                    <span>Phát hành tất cả ({draftCards.length})</span>
                  </button>
                )}
                {onDeleteAllDrafts && (
                  <button
                    type="button"
                    onClick={() => onDeleteAllDrafts(draftCards)}
                    className="px-3.5 py-2 rounded-xl bg-rose-50 hover:bg-rose-100 text-rose-700 border border-rose-200 hover:border-rose-300 text-xs font-bold shadow-2xs transition flex items-center gap-1.5 cursor-pointer active:scale-95"
                    title="Xóa toàn bộ các bài đọc bản nháp này"
                  >
                    <Trash2 className="w-3.5 h-3.5 text-rose-600" />
                    <span>Xóa toàn bộ ({draftCards.length})</span>
                  </button>
                )}
              </div>
            )}
          </div>
          <DraftReadingScrollSection
            items={draftCards}
            viewMode={viewMode}
            isCardHighlighted={isCardHighlighted}
            onStartPractice={onStartPractice}
            onOpenTheory={onOpenTheory}
            onOpenEditCard={onOpenEditCard}
            onOpenDeleteConfirm={onOpenDeleteConfirm}
            onToggleCardStatus={onToggleCardStatus}
          />
        </section>
      )}

      {/* NHÓM 1: 10 BỘ ĐỀ ETS 2024 */}
      {testCards.length > 0 && (
        <section className="space-y-3">
          {renderCardGrid(testCards)}
        </section>
      )}

      {/* NHÓM 2: THEO CẤP ĐỘ ĐIỂM (LEVELS) */}
      {levelCards.length > 0 && (
        <section className="space-y-3">
          <div>
            <h3 className="text-base font-bold text-slate-900 flex flex-wrap items-center gap-2">
              <span>🎯 Luyện Đọc Theo 4 Cấp Độ Điểm Target</span>
              <span className="text-xs px-2 py-0.5 rounded-full bg-emerald-100 text-emerald-800 font-extrabold font-mono whitespace-nowrap">
                {levelCards.length} Bài
              </span>
            </h3>
            <p className="text-xs text-slate-500 mt-0.5">
              Phân cấp độ bài đọc từ cơ bản (Lv.1 dưới 200 điểm) đến nâng cao (Lv.4 trên 750 điểm).
            </p>
          </div>
          {renderCardGrid(levelCards)}
        </section>
      )}

      {/* NHÓM 3: CHUYÊN ĐỀ NGỮ PHÁP & TỪ LOẠI READING */}
      {topicAndGrammarCards.length > 0 && (
        <section className="space-y-3">
          <div>
            <h3 className="text-base font-bold text-slate-900 flex flex-wrap items-center gap-2">
              <span>⚡ Chuyên Đề &amp; Dạng Bài Tập Trọng Tâm</span>
              <span className="text-xs px-2 py-0.5 rounded-full bg-purple-100 text-purple-800 font-extrabold font-mono whitespace-nowrap">
                {topicAndGrammarCards.length} Chuyên đề
              </span>
            </h3>
            <p className="text-xs text-slate-500 mt-0.5">
              Các dạng bài tập ngữ pháp, mệnh đề danh từ, thì động từ hay gặp nhất trong TOEIC Reading.
            </p>
          </div>
          {renderCardGrid(topicAndGrammarCards)}
        </section>
      )}
    </div>
  );
};

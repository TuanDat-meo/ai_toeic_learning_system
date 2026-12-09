"use client";

import React, { useEffect, useMemo, useState } from "react";

export interface ClientPaginationResult<T> {
  currentPage: number;
  totalPages: number;
  pageSize: number;
  totalItems: number;
  firstVisibleIndex: number;
  lastVisibleIndex: number;
  paginatedItems: T[];
  setPage: React.Dispatch<React.SetStateAction<number>>;
  setPageSize: (nextSize: number) => void;
}

/**
 * Client-side pagination state that resets or clamps safely when filters or
 * layout modes (e.g. table 3 rows vs grid 3 rows) change.
 */
export function useClientPagination<T>(
  items: T[],
  defaultPageSize: number
): ClientPaginationResult<T> {
  const [page, setPage] = useState(1);
  const [pageSize, setPageSizeState] = useState(defaultPageSize);

  useEffect(() => {
    setPageSizeState(defaultPageSize);
    setPage(1);
  }, [defaultPageSize]);

  const totalItems = items.length;
  const effectivePageSize = Math.max(1, pageSize);
  const totalPages = Math.max(1, Math.ceil(totalItems / effectivePageSize));
  const currentPage = Math.min(Math.max(1, page), totalPages);

  useEffect(() => {
    if (page !== currentPage) {
      setPage(currentPage);
    }
  }, [page, currentPage]);

  const paginatedItems = useMemo(() => {
    const start = (currentPage - 1) * effectivePageSize;
    return items.slice(start, start + effectivePageSize);
  }, [items, currentPage, effectivePageSize]);

  const firstVisibleIndex =
    totalItems === 0 ? 0 : (currentPage - 1) * effectivePageSize + 1;
  const lastVisibleIndex =
    totalItems === 0 ? 0 : Math.min(totalItems, currentPage * effectivePageSize);

  const setPageSize = (nextSize: number) => {
    setPageSizeState(Math.max(1, nextSize));
    setPage(1);
  };

  return {
    currentPage,
    totalPages,
    pageSize: effectivePageSize,
    totalItems,
    firstVisibleIndex,
    lastVisibleIndex,
    paginatedItems,
    setPage,
    setPageSize,
  };
}

interface PaginationBarProps {
  currentPage: number;
  totalPages: number;
  pageSize: number;
  pageSizeOptions: number[];
  totalItems: number;
  firstVisibleIndex: number;
  lastVisibleIndex: number;
  itemLabel?: string;
  /** Chỉ hiện thanh phân trang khi tổng số mục vượt quá ngưỡng (mặc định > 0). */
  minItemsToShow?: number;
  onPageChange: (nextPage: number) => void;
  onPageSizeChange: (nextSize: number) => void;
  ariaLabel?: string;
  className?: string;
}

export const PaginationBar: React.FC<PaginationBarProps> = ({
  currentPage,
  totalPages,
  pageSize,
  pageSizeOptions,
  totalItems,
  firstVisibleIndex,
  lastVisibleIndex,
  itemLabel = "mục",
  minItemsToShow = 0,
  onPageChange,
  onPageSizeChange,
  ariaLabel = "Phân trang danh sách",
  className = "",
}) => {
  if (totalItems === 0 || totalItems <= minItemsToShow) return null;

  const uniqueOptions = Array.from(new Set([...pageSizeOptions, pageSize])).sort(
    (a, b) => a - b
  );

  return (
    <div
      className={`flex flex-col gap-3 rounded-2xl border border-slate-200/80 dark:border-slate-700/80 bg-white dark:bg-slate-900 px-3.5 py-2.5 pr-16 sm:flex-row sm:items-center sm:justify-between sm:px-4 sm:pr-20 shadow-2xs ${className}`}
    >
      <div className="flex flex-wrap items-center justify-between gap-2.5 text-xs text-slate-500 dark:text-slate-400 sm:justify-start">
        <span>
          Hiển thị{" "}
          <strong className="text-slate-800 dark:text-slate-200">
            {firstVisibleIndex}–{lastVisibleIndex}
          </strong>{" "}
          /{" "}
          <strong className="text-slate-800 dark:text-slate-200">
            {totalItems}
          </strong>{" "}
          {itemLabel}
        </span>
        <label className="flex items-center gap-2">
          <span>Mỗi trang</span>
          <select
            value={pageSize}
            onChange={(event) => onPageSizeChange(Number(event.target.value))}
            className="min-h-8 rounded-lg border border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-800 px-2 text-xs font-semibold text-slate-700 dark:text-slate-200 outline-none focus:border-blue-500 cursor-pointer"
            aria-label={`Số ${itemLabel} hiển thị mỗi trang`}
          >
            {uniqueOptions.map((size) => (
              <option key={size} value={size}>
                {size}
              </option>
            ))}
          </select>
        </label>
      </div>

      <nav
        className="flex items-center justify-between gap-2 sm:justify-end"
        aria-label={ariaLabel}
      >
        <button
          type="button"
          onClick={() => onPageChange(Math.max(1, currentPage - 1))}
          disabled={currentPage <= 1}
          className="min-h-9 rounded-lg border border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-800 px-3 text-xs font-semibold text-slate-700 dark:text-slate-200 hover:bg-slate-50 dark:hover:bg-slate-700 disabled:cursor-not-allowed disabled:opacity-40 cursor-pointer transition"
        >
          Trang trước
        </button>
        <span className="min-w-16 text-center text-xs font-semibold text-slate-600 dark:text-slate-300 tabular-nums">
          {currentPage} / {totalPages}
        </span>
        <button
          type="button"
          onClick={() => onPageChange(Math.min(totalPages, currentPage + 1))}
          disabled={currentPage >= totalPages}
          className="min-h-9 rounded-lg border border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-800 px-3 text-xs font-semibold text-slate-700 dark:text-slate-200 hover:bg-slate-50 dark:hover:bg-slate-700 disabled:cursor-not-allowed disabled:opacity-40 cursor-pointer transition"
        >
          Trang sau
        </button>
      </nav>
    </div>
  );
};

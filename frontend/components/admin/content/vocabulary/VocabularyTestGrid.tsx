"use client";

import React, { useState, useMemo } from "react";
import {
  Search,
  LayoutGrid,
  Table as TableIcon,
  Pencil,
  Trash2,
  FolderOpen,
  Eye,
  CheckCircle2,
  Clock,
  LoaderCircle,
} from "lucide-react";
import { TestItem, getTestCategoryKey, getCategoryLabel } from "@/app/admin/content/vocabulary/types";

interface VocabularyTestGridProps {
  tests: TestItem[];
  activeSubCategory: string;
  setActiveSubCategory: (cat: string) => void;
  onOpenEditTest: (test: TestItem, e?: React.MouseEvent) => void;
  onOpenDeleteTest: (test: TestItem, e?: React.MouseEvent) => void;
  onOpenWordList: (test: TestItem) => void;
  onOpenPreview: (test: TestItem) => void;
  onToggleStatus?: (test: TestItem, e?: React.MouseEvent) => void;
  loadingSetId?: string | null;
}

export const VocabularyTestGrid: React.FC<VocabularyTestGridProps> = ({
  tests,
  activeSubCategory,
  setActiveSubCategory,
  onOpenEditTest,
  onOpenDeleteTest,
  onOpenWordList,
  onOpenPreview,
  onToggleStatus,
  loadingSetId,
}) => {
  const [searchQuery, setSearchQuery] = useState("");
  const [viewMode, setViewMode] = useState<"grid" | "table">("grid");

  const isAll = !activeSubCategory || activeSubCategory.toLowerCase() === "all";

  // Tự động gom nhóm các phân loại thực tế đang có trong danh sách tests
  const dynamicCategories = useMemo(() => {
    const map = new Map<string, { key: string; label: string; count: number }>();
    tests.forEach((t) => {
      const key = getTestCategoryKey(t);
      const existing = map.get(key);
      if (existing) {
        existing.count += 1;
      } else {
        map.set(key, { key, label: getCategoryLabel(key), count: 1 });
      }
    });
    return Array.from(map.values());
  }, [tests]);

  const filteredTests = useMemo(() => {
    return tests.filter((t) => {
      const matchCat = isAll || getTestCategoryKey(t) === activeSubCategory;
      const titleStr = t.title || t.nameVi || t.nameEn || "";
      const yearStr = t.year ? String(t.year) : "";
      const matchSearch =
        searchQuery.trim() === "" ||
        titleStr.toLowerCase().includes(searchQuery.toLowerCase()) ||
        yearStr.toLowerCase().includes(searchQuery.toLowerCase());
      return matchCat && matchSearch;
    });
  }, [tests, activeSubCategory, isAll, searchQuery]);

  return (
    <div className="space-y-5 animate-in fade-in duration-150">
      {/* Admin Filter Toolbar */}
      <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-3 bg-white p-3.5 rounded-2xl border border-slate-200/80 shadow-2xs">
        {/* Search Input */}
        <div className="relative w-full lg:w-72 xl:w-80">
          <Search className="w-4 h-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
          <input
            type="text"
            placeholder="Tìm kiếm bộ từ vựng, năm phát hành..."
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            className="w-full pl-9 pr-3 py-2 text-xs rounded-xl border border-slate-200 focus:outline-hidden focus:border-blue-500 focus:ring-1 focus:ring-blue-500 bg-slate-50/50"
          />
        </div>

        {/* Category select scales as admins add more classifications. */}
        <div className="flex w-full items-center gap-2 lg:w-auto">
          <label className="min-w-0 flex-1 lg:w-64 lg:flex-none">
            <span className="sr-only">Lọc theo phân loại</span>
            <select
              value={isAll ? "all" : activeSubCategory}
              onChange={(event) => setActiveSubCategory(event.target.value)}
              className="w-full rounded-xl border border-slate-200 bg-white px-3 py-2 text-xs font-semibold text-slate-700 focus:border-blue-500 focus:outline-none"
            >
              <option value="all">Tất cả phân loại ({tests.length})</option>
              {dynamicCategories.map((cat) => (
                <option key={cat.key} value={cat.key}>{cat.label} ({cat.count})</option>
              ))}
            </select>
          </label>

          <div className="shrink-0 flex items-center border border-slate-200 rounded-xl p-0.5 bg-slate-50">
            <button
              type="button"
              onClick={() => setViewMode("grid")}
              className={`p-1.5 rounded-lg transition cursor-pointer ${
                viewMode === "grid"
                  ? "bg-white text-blue-600 shadow-2xs"
                  : "text-slate-500 hover:text-slate-800"
              }`}
              title="Chế độ thẻ (Grid)"
            >
              <LayoutGrid className="w-4 h-4" />
            </button>
            <button
              type="button"
              onClick={() => setViewMode("table")}
              className={`p-1.5 rounded-lg transition cursor-pointer ${
                viewMode === "table"
                  ? "bg-white text-blue-600 shadow-2xs"
                  : "text-slate-500 hover:text-slate-800"
              }`}
              title="Chế độ bảng (Table)"
            >
              <TableIcon className="w-4 h-4" />
            </button>
          </div>
        </div>
      </div>

      {/* Grid Mode */}
      {viewMode === "grid" ? (
        <div className="grid gap-4.5 grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4 2xl:grid-cols-4">
          {filteredTests.map((t) => (
            <div
              key={t.id}
              className="group rounded-2xl border border-slate-200 bg-white p-5 shadow-2xs hover:shadow-md hover:border-blue-400 transition-all flex flex-col justify-between"
            >
              <div>
                {/* Card Header */}
                <div className="flex items-center justify-between gap-2">
                  <button
                    type="button"
                    onClick={(e) => onToggleStatus?.(t, e)}
                    className={`inline-flex items-center gap-1 px-2.5 py-1 rounded-full text-[10px] font-bold border transition cursor-pointer ${
                      t.status === "DRAFT"
                        ? "bg-amber-50 text-amber-700 border-amber-200 hover:bg-amber-100"
                        : t.status === "ARCHIVED"
                          ? "bg-slate-100 text-slate-600 border-slate-300 hover:bg-slate-200"
                          : "bg-emerald-50 text-emerald-700 border-emerald-200 hover:bg-emerald-100"
                    }`}
                    title={
                      t.status === "DRAFT"
                        ? "Bản nháp (học viên chưa thấy) - Nhấp để xuất bản"
                        : t.status === "ARCHIVED"
                          ? "Đã ngưng xuất bản - Nhấp để xuất bản lại"
                          : "Đã xuất bản (học viên đang thấy) - Nhấp để chuyển về bản nháp"
                    }
                  >
                    {t.status === "DRAFT" ? (
                      <>
                        <Clock className="w-3 h-3 text-amber-600" />
                        <span>Bản nháp</span>
                      </>
                    ) : t.status === "ARCHIVED" ? (
                      <span>Đã ngưng xuất bản</span>
                    ) : (
                      <>
                        <CheckCircle2 className="w-3 h-3 text-emerald-600" />
                        <span>Đã xuất bản</span>
                      </>
                    )}
                  </button>

                  <div className="flex items-center gap-1">
                    <button
                      type="button"
                      onClick={(e) => onOpenEditTest(t, e)}
                      className="p-1 rounded-lg text-slate-400 hover:bg-slate-100 hover:text-blue-600 transition cursor-pointer"
                      title="Chỉnh sửa thông tin bộ"
                    >
                      <Pencil className="w-3.5 h-3.5" />
                    </button>
                    <button
                      type="button"
                      onClick={(e) => onOpenDeleteTest(t, e)}
                      className="p-1 rounded-lg text-slate-400 hover:bg-rose-50 hover:text-rose-600 transition cursor-pointer"
                      title="Xóa bộ từ"
                    >
                      <Trash2 className="w-3.5 h-3.5" />
                    </button>
                  </div>
                </div>

                {/* Card Title & Info */}
                <h3 className="text-base font-bold text-slate-900 mt-3 group-hover:text-blue-600 transition-colors">
                  {t.title}
                </h3>
                <div className="mt-2 space-y-1 text-xs text-slate-500">
                  <p className="font-semibold text-slate-700">
                    Quy mô: <span className="text-blue-600 font-bold">{t.words?.length || t.wordCount || 0} từ vựng</span>
                  </p>
                  {t.releaseAt ? (
                    <p className="text-[11px] text-slate-500">
                      Phát hành: {new Date(t.releaseAt).toLocaleString("vi-VN")}
                    </p>
                  ) : null}
                </div>
              </div>

              {/* Action Buttons */}
              <div className="mt-4 pt-3 border-t border-slate-100 flex items-center gap-2">
                <button
                  type="button"
                  onClick={() => onOpenWordList(t)}
                  disabled={loadingSetId === t.id}
                  className="flex-1 py-2 px-3 rounded-xl bg-blue-50 hover:bg-blue-600 text-blue-700 hover:text-white text-xs font-bold transition flex items-center justify-center gap-1.5 cursor-pointer shadow-2xs"
                  title="Mở danh sách từ để quản lý, sửa nghĩa và thêm từ"
                >
                  {loadingSetId === t.id
                    ? <LoaderCircle className="w-3.5 h-3.5 animate-spin" />
                    : <FolderOpen className="w-3.5 h-3.5" />}
                  {loadingSetId === t.id ? "Đang tải..." : `Quản lý từ (${t.words?.length || t.wordCount || 0})`}
                </button>

                <button
                  type="button"
                  onClick={() => onOpenPreview(t)}
                  disabled={loadingSetId === t.id}
                  className="py-2 px-3 rounded-xl border border-slate-200 bg-white hover:bg-slate-50 text-slate-700 text-xs font-semibold transition flex items-center justify-center gap-1 cursor-pointer shadow-2xs"
                  title="Xem trước dữ liệu dưới góc nhìn quản trị"
                >
                  {loadingSetId === t.id
                    ? <LoaderCircle className="w-3.5 h-3.5 animate-spin" />
                    : <Eye className="w-3.5 h-3.5 text-slate-500" />}
                  {loadingSetId === t.id ? "Đang tải..." : "Xem trước"}
                </button>
              </div>
            </div>
          ))}
        </div>
      ) : (
        /* Table Mode */
        <div className="bg-white rounded-2xl border border-slate-200 overflow-hidden shadow-2xs">
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead className="bg-slate-50 border-b border-slate-200 text-slate-600 font-bold uppercase tracking-wider text-[11px]">
                <tr>
                  <th className="py-3 px-4">Tên bộ từ vựng</th>
                  <th className="py-3 px-4">Phân loại</th>
                  <th className="py-3 px-4">Năm / Bộ đề</th>
                  <th className="py-3 px-4">Số lượng từ</th>
                  <th className="py-3 px-4">Thời gian phát hành</th>
                  <th className="py-3 px-4">Trạng thái</th>
                  <th className="py-3 px-4 text-right">Thao tác</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {filteredTests.map((t) => (
                  <tr key={t.id} className="hover:bg-slate-50/80 transition-colors">
                    <td className="py-3.5 px-4 font-bold text-slate-900">
                      {t.title}
                    </td>
                    <td className="py-3.5 px-4 text-slate-600">{getCategoryLabel(getTestCategoryKey(t))}</td>
                    <td className="py-3.5 px-4">
                      <span className="px-2 py-0.5 rounded text-[11px] font-bold bg-slate-100 text-slate-700">
                        {t.year}
                      </span>
                    </td>
                    <td className="py-3.5 px-4 font-semibold text-blue-600">
                      {t.words?.length || t.wordCount || 0} từ
                    </td>
                    <td className="py-3.5 px-4 text-slate-600 whitespace-nowrap">
                      {t.releaseAt ? new Date(t.releaseAt).toLocaleString("vi-VN") : "—"}
                    </td>
                    <td className="py-3.5 px-4">
                      <button
                        type="button"
                        onClick={(e) => onToggleStatus?.(t, e)}
                        className={`inline-flex items-center gap-1 px-2.5 py-1 rounded-full text-[11px] font-bold border transition cursor-pointer ${
                          t.status === "DRAFT"
                            ? "bg-amber-50 text-amber-700 border-amber-200 hover:bg-amber-100"
                            : t.status === "ARCHIVED"
                              ? "bg-slate-100 text-slate-600 border-slate-300 hover:bg-slate-200"
                              : "bg-emerald-50 text-emerald-700 border-emerald-200 hover:bg-emerald-100"
                        }`}
                        title={
                          t.status === "DRAFT"
                            ? "Bản nháp (học viên chưa thấy) - Nhấp để xuất bản"
                            : "Đã xuất bản (học viên đang thấy) - Nhấp để chuyển về bản nháp"
                        }
                      >
                        {t.status === "DRAFT" ? (
                          <>
                            <Clock className="w-3 h-3 text-amber-600" />
                            <span>Bản nháp</span>
                          </>
                        ) : t.status === "ARCHIVED" ? (
                          <><span>Đã ngưng xuất bản</span></>
                        ) : (
                          <>
                            <CheckCircle2 className="w-3 h-3 text-emerald-600" />
                            <span>Đã phát hành</span>
                          </>
                        )}
                      </button>
                    </td>
                    <td className="py-3.5 px-4 text-right">
                      <div className="flex items-center justify-end gap-1.5">
                        <button
                          type="button"
                          onClick={() => onOpenWordList(t)}
                          disabled={loadingSetId === t.id}
                          className="px-2.5 py-1.5 rounded-lg bg-blue-50 text-blue-700 hover:bg-blue-600 hover:text-white font-semibold text-xs transition cursor-pointer"
                        >
                          {loadingSetId === t.id ? "Đang tải..." : "Quản lý từ"}
                        </button>
                        <button
                          type="button"
                          onClick={() => onOpenPreview(t)}
                          disabled={loadingSetId === t.id}
                          className="px-2.5 py-1.5 rounded-lg border border-slate-200 text-slate-700 hover:bg-slate-100 text-xs transition cursor-pointer"
                        >
                          {loadingSetId === t.id ? "Đang tải..." : "Xem trước"}
                        </button>
                        <button
                          type="button"
                          onClick={(e) => onOpenEditTest(t, e)}
                          className="p-1.5 rounded-lg text-slate-400 hover:text-blue-600 hover:bg-blue-50 transition cursor-pointer"
                          title="Sửa"
                        >
                          <Pencil className="w-3.5 h-3.5" />
                        </button>
                        <button
                          type="button"
                          onClick={(e) => onOpenDeleteTest(t, e)}
                          className="p-1.5 rounded-lg text-slate-400 hover:text-rose-600 hover:bg-rose-50 transition cursor-pointer"
                          title="Xóa"
                        >
                          <Trash2 className="w-3.5 h-3.5" />
                        </button>
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </div>
  );
};

"use client";

import React from "react";
import Link from "next/link";
import {
  Search,
  BookOpen,
  Users,
  Sliders,
  Layers,
  Download,
  List,
  LayoutGrid,
  Upload,
  ExternalLink,
} from "lucide-react";
import type { MockTestCollectionItem } from "@/lib/api/mockTests";

export type MockTestAdminTab = "tests" | "submissions" | "score_conversion" | "collections";

interface MockTestHeaderProps {
  activeMainTab: MockTestAdminTab;
  setActiveMainTab: (tab: MockTestAdminTab) => void;
  selectedVol: string;
  setSelectedVol: (vol: string) => void;
  searchQuery: string;
  setSearchQuery: (q: string) => void;
  filterDifficulty?: string;
  setFilterDifficulty?: (d: string) => void;
  viewMode: "table" | "grid";
  setViewMode: (v: "table" | "grid") => void;
  totalCount: number;
  collections: MockTestCollectionItem[];
  onOpenImportModal?: () => void;
  onOpenComposeModal?: () => void;
  onExportCsv: () => void;
}

export const MockTestHeader: React.FC<MockTestHeaderProps> = ({
  activeMainTab,
  setActiveMainTab,
  selectedVol,
  setSelectedVol,
  searchQuery,
  setSearchQuery,
  filterDifficulty = "ALL",
  setFilterDifficulty,
  viewMode,
  setViewMode,
  totalCount,
  collections,
  onOpenImportModal,
  onOpenComposeModal,
  onExportCsv,
}) => {
  return (
    <div className="space-y-6">
      {/* Header Banner - Image 1 Clean Layout */}
      <header className="flex flex-col gap-5 xl:flex-row xl:items-center xl:justify-between">
        <div className="max-w-2xl">
          <p className="text-xs font-medium text-slate-400">
            Trang chủ <span className="px-1.5">/</span> Quản lý nội dung <span className="px-1.5">/</span>{" "}
            <span className="font-semibold text-blue-700">Quản lý đề thi thử TOEIC</span>
          </p>
          <h1 className="mt-2 text-2xl font-bold tracking-tight text-slate-950 md:text-[30px]">
            Quản lý ngân hàng đề thi thử TOEIC
          </h1>
          <p className="mt-2 text-sm leading-6 text-slate-500 md:text-base">
            Quản lý đề thi, câu hỏi đã liên kết và kết quả nộp bài được lưu trên máy chủ.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2.5">
          <Link
            href="/mock-tests"
            className="inline-flex h-11 items-center gap-2 rounded-xl border border-indigo-200 bg-indigo-50 px-4 text-sm font-semibold text-indigo-700 hover:bg-indigo-100 cursor-pointer shadow-xs transition"
            title="Mở giao diện phòng thi thử của học viên"
          >
            <ExternalLink size={16} className="text-indigo-600" aria-hidden="true" />
            <span>Giao diện User</span>
          </Link>
          {onOpenComposeModal && (
            <button
              type="button"
              onClick={onOpenComposeModal}
              className="inline-flex h-11 items-center gap-2 rounded-xl bg-blue-600 px-4 text-sm font-semibold text-white shadow-sm shadow-blue-600/20 hover:bg-blue-700 cursor-pointer transition"
              title="Soạn đề thi thử mới bằng cách chọn câu hỏi từ Ngân hàng câu hỏi"
            >
              <Layers size={16} aria-hidden="true" />
              <span>Tạo đề từ ngân hàng</span>
            </button>
          )}
          {onOpenImportModal && (
            <button
              type="button"
              onClick={onOpenImportModal}
              className="inline-flex h-11 items-center gap-2 rounded-xl bg-emerald-600 px-4 text-sm font-semibold text-white shadow-sm shadow-emerald-600/20 hover:bg-emerald-700 cursor-pointer transition"
              title="Tạo hoặc Import đề thi đầy đủ 7 Part (Full bộ · Tách từ Lis & Read · Listening + Ngân hàng câu hỏi)"
            >
              <Upload size={16} aria-hidden="true" />
              <span>Tạo / Import đề (7 Part)</span>
            </button>
          )}
          <button
            type="button"
            onClick={onExportCsv}
            className="inline-flex h-11 items-center gap-2 rounded-xl border border-slate-200 bg-white px-4 text-sm font-semibold text-slate-700 hover:bg-slate-50 cursor-pointer shadow-xs transition"
          >
            <Download size={16} className="text-slate-500" aria-hidden="true" />
            <span>Xuất file CSV</span>
          </button>
        </div>
      </header>

      {/* Main Admin Feature Tabs */}
      <div className="flex items-center gap-2 overflow-x-auto pb-1 no-scrollbar select-none">
        <button
          type="button"
          onClick={() => setActiveMainTab("tests")}
          className={`px-4 py-2.5 rounded-2xl text-xs font-extrabold whitespace-nowrap transition cursor-pointer flex items-center gap-2 border ${
            activeMainTab === "tests"
              ? "bg-blue-600 text-white border-blue-600 shadow-sm"
              : "bg-white text-slate-600 border-slate-200 hover:bg-slate-50"
          }`}
        >
          <BookOpen className="w-4 h-4" />
          <span>Ngân hàng đề thi ({totalCount})</span>
        </button>

        <button
          type="button"
          onClick={() => setActiveMainTab("submissions")}
          className={`px-4 py-2.5 rounded-2xl text-xs font-extrabold whitespace-nowrap transition cursor-pointer flex items-center gap-2 border ${
            activeMainTab === "submissions"
              ? "bg-blue-600 text-white border-blue-600 shadow-sm"
              : "bg-white text-slate-600 border-slate-200 hover:bg-slate-50"
          }`}
        >
          <Users className="w-4 h-4" />
          <span>Nhật ký nộp bài học viên</span>
        </button>

        <button
          type="button"
          onClick={() => setActiveMainTab("score_conversion")}
          className={`px-4 py-2.5 rounded-2xl text-xs font-extrabold whitespace-nowrap transition cursor-pointer flex items-center gap-2 border ${
            activeMainTab === "score_conversion"
              ? "bg-blue-600 text-white border-blue-600 shadow-sm"
              : "bg-white text-slate-600 border-slate-200 hover:bg-slate-50"
          }`}
        >
          <Sliders className="w-4 h-4" />
          <span>Thang quy đổi điểm (Raw to 990)</span>
        </button>

        <button
          type="button"
          onClick={() => setActiveMainTab("collections")}
          className={`px-4 py-2.5 rounded-2xl text-xs font-extrabold whitespace-nowrap transition cursor-pointer flex items-center gap-2 border ${
            activeMainTab === "collections"
              ? "bg-blue-600 text-white border-blue-600 shadow-sm"
              : "bg-white text-slate-600 border-slate-200 hover:bg-slate-50"
          }`}
        >
          <Layers className="w-4 h-4" />
          <span>Quản lý bộ sưu tập</span>
        </button>
      </div>

      {/* Filter Toolbar (When tab === "tests") */}
      {activeMainTab === "tests" && (
        <div className="p-4 rounded-3xl bg-white border border-slate-200/80 shadow-xs space-y-4">
          <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-3">
            {/* Search Box + Level Filter */}
            <div className="flex flex-col sm:flex-row items-stretch sm:items-center gap-2 w-full lg:w-auto">
              <div className="relative w-full sm:w-64 xl:w-72">
                <Search className="w-4 h-4 absolute left-3.5 top-1/2 -translate-y-1/2 text-slate-400" />
                <input
                  type="text"
                  value={searchQuery}
                  onChange={(e) => setSearchQuery(e.target.value)}
                  placeholder="Tìm kiếm theo tên đề thi, từ khóa..."
                  className="w-full pl-10 pr-4 py-2 rounded-2xl border border-slate-200 text-xs font-medium text-slate-900 bg-slate-50 focus:bg-white focus:border-blue-500 outline-none transition"
                />
              </div>

              {setFilterDifficulty && (
                <select
                  value={filterDifficulty}
                  onChange={(e) => setFilterDifficulty(e.target.value)}
                  className="px-3 py-2 rounded-2xl border border-slate-200 text-xs font-bold text-slate-700 bg-slate-50 hover:bg-white focus:border-blue-500 outline-none cursor-pointer"
                  aria-label="Lọc theo cấp độ đề thi"
                >
                  <option value="ALL">Tất cả cấp độ</option>
                  <option value="Dễ">Cấp độ: Dễ</option>
                  <option value="Trung bình">Cấp độ: Trung bình</option>
                  <option value="Khó">Cấp độ: Khó</option>
                </select>
              )}
            </div>

            {/* Collection Tabs & View Mode */}
            <div className="flex flex-wrap items-center justify-between lg:justify-end gap-2 w-full lg:w-auto">
              {/* Collection switcher */}
              <div className="flex flex-wrap items-center gap-1 p-1 bg-slate-100 rounded-2xl border border-slate-200 max-w-full">
                <button
                  type="button"
                  onClick={() => setSelectedVol("all")}
                  className={`px-3 py-1.5 rounded-xl text-xs font-bold transition cursor-pointer ${
                    selectedVol === "all"
                      ? "bg-white text-blue-600 shadow-xs"
                      : "text-slate-600 hover:text-slate-900"
                  }`}
                >
                  Tất cả ({totalCount})
                </button>
                {collections.map((col) => (
                  <button
                    key={col.id}
                    type="button"
                    onClick={() => setSelectedVol(col.id)}
                    className={`px-3 py-1.5 rounded-xl text-xs font-bold transition cursor-pointer whitespace-nowrap ${
                      selectedVol === col.id
                        ? "bg-white text-blue-600 shadow-xs"
                        : "text-slate-600 hover:text-slate-900"
                    }`}
                  >
                    {col.name} ({col.totalTests})
                  </button>
                ))}
              </div>

              {/* View Switcher */}
              <div className="shrink-0 flex items-center p-1 bg-slate-100 rounded-2xl border border-slate-200">
                <button
                  type="button"
                  onClick={() => setViewMode("table")}
                  className={`p-1.5 rounded-xl text-xs font-bold transition flex items-center gap-1 ${
                    viewMode === "table"
                      ? "bg-white text-blue-600 shadow-xs"
                      : "text-slate-500 hover:text-slate-800"
                  }`}
                  title="Dạng bảng dữ liệu"
                >
                  <List className="w-3.5 h-3.5" />
                  <span className="hidden sm:inline">Bảng</span>
                </button>
                <button
                  type="button"
                  onClick={() => setViewMode("grid")}
                  className={`p-1.5 rounded-xl text-xs font-bold transition flex items-center gap-1 ${
                    viewMode === "grid"
                      ? "bg-white text-blue-600 shadow-xs"
                      : "text-slate-500 hover:text-slate-800"
                  }`}
                  title="Dạng thẻ lưới"
                >
                  <LayoutGrid className="w-3.5 h-3.5" />
                  <span className="hidden sm:inline">Lưới</span>
                </button>
              </div>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};

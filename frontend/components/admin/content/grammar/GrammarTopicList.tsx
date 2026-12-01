"use client";

import React from "react";
import {
  BookOpen,
  Pencil,
  Plus,
  Trash2,
  CheckCircle2,
  AlertCircle,
  ChevronDown,
  ChevronRight,
  GitBranch,
  Archive,
} from "lucide-react";
import { GrammarTopicItem } from "@/app/admin/content/grammar/types";
import { getGrammarTopicDisplayStats } from "@/lib/grammarDisplayStats";

interface GrammarTopicListProps {
  topics: GrammarTopicItem[];
  allTopics: GrammarTopicItem[];
  recentTopicId?: string;
  viewMode: "table" | "grid";
  selectedTopicIds: string[];
  onToggleSelectTopic: (id: string) => void;
  onSelectAllTopics: () => void;
  onOpenTheoryModal: (topic: GrammarTopicItem) => void;
  onOpenEditTopic: (topic: GrammarTopicItem) => void;
  onCreateChildTopic: (topic: GrammarTopicItem) => void;
  onOpenAddQuestion: (topic: GrammarTopicItem) => void;
  onOpenDeleteTopic: (topic: GrammarTopicItem) => void;
  onArchiveTopic: (topic: GrammarTopicItem) => void;
}

export const GrammarTopicList: React.FC<GrammarTopicListProps> = ({
  topics,
  allTopics,
  recentTopicId,
  viewMode,
  selectedTopicIds,
  onToggleSelectTopic,
  onSelectAllTopics,
  onOpenTheoryModal,
  onOpenEditTopic,
  onCreateChildTopic,
  onOpenAddQuestion,
  onOpenDeleteTopic,
  onArchiveTopic,
}) => {
  const [expandedTopicIds, setExpandedTopicIds] = React.useState<Set<string>>(() => {
    const expanded = new Set<string>();
    const topicsById = new Map(allTopics.map((topic) => [topic.id, topic]));
    let parentId = recentTopicId ? topicsById.get(recentTopicId)?.parentTopicId : undefined;
    while (parentId && !expanded.has(parentId)) {
      expanded.add(parentId);
      parentId = topicsById.get(parentId)?.parentTopicId;
    }
    return expanded;
  });
  const topicById = new Map(allTopics.map((topic) => [topic.id, topic]));
  const hasHiddenAncestor = (topic: GrammarTopicItem) => {
    const visited = new Set<string>();
    let parentId = topic.parentTopicId;
    while (parentId && !visited.has(parentId)) {
      if (!expandedTopicIds.has(parentId) && topics.some((item) => item.id === parentId)) return true;
      visited.add(parentId);
      parentId = topicById.get(parentId)?.parentTopicId;
    }
    return false;
  };
  const visibleTopics = topics.filter((topic) => !hasHiddenAncestor(topic));
  const childrenCount = (topicId: string) =>
    allTopics.filter((topic) => topic.parentTopicId === topicId).length;
  const toggleTopicExpansion = (topicId: string) => {
    setExpandedTopicIds((previous) => {
      const next = new Set(previous);
      if (next.has(topicId)) next.delete(topicId);
      else next.add(topicId);
      return next;
    });
  };
  const parentTitle = (topic: GrammarTopicItem) => {
    if (!topic.parentTopicId) return null;
    const parent = topicById.get(topic.parentTopicId);
    return parent ? parent.titleVi || parent.title : "Chủ điểm cha";
  };

  if (topics.length === 0) {
    return (
      <div className="p-12 text-center text-slate-400 bg-white rounded-3xl border border-slate-200/80 text-xs">
        Không tìm thấy chuyên đề ngữ pháp nào phù hợp với bộ lọc tìm kiếm.
      </div>
    );
  }

  const isAllSelected = topics.length > 0 && topics.every((t) => selectedTopicIds.includes(t.id));

  return (
    <div className="w-full min-w-0 space-y-4">
      {/* Selection Control Bar */}
      <div className="flex flex-wrap items-center justify-between gap-2 px-4 py-2.5 bg-slate-50/80 rounded-2xl border border-slate-200/80 text-xs font-bold text-slate-600">
        <label className="flex items-center gap-2 cursor-pointer">
          <input
            type="checkbox"
            checked={isAllSelected}
            onChange={onSelectAllTopics}
            className="w-4 h-4 rounded border-slate-300 text-blue-600 focus:ring-blue-500 cursor-pointer"
          />
          <span>Chọn tất cả ({topics.length} chuyên đề)</span>
        </label>
        <span className="text-slate-400 font-normal">
          Hiển thị dạng {viewMode === "table" ? "Bảng dữ liệu quản trị" : "Thẻ chi tiết"}
        </span>
      </div>

      {/* TABLE VIEW */}
      {viewMode === "table" && (
        <div className="grammar-list-scroll w-full max-w-full bg-white rounded-3xl border border-slate-200/80 shadow-xs">
          <div className="w-full overflow-x-auto">
            <table className="w-full min-w-[740px] text-left border-collapse text-xs">
              <thead className="sticky top-0 z-10">
                <tr className="bg-slate-50/95 border-b border-slate-200/80 text-slate-500 font-bold uppercase tracking-wider text-[11px] whitespace-nowrap">
                  <th className="py-3 px-2.5 xl:px-3.5 w-9"></th>
                  <th className="py-3 px-2.5 xl:px-3.5 min-w-[170px]">Mã &amp; Chuyên đề</th>
                  <th className="py-3 px-2 xl:px-3">Phần thi</th>
                  <th className="py-3 px-2 xl:px-3">Số câu &amp; Bẫy</th>
                  <th className="py-3 px-2.5 xl:px-3.5 min-w-[145px]">Kiểm tra nội dung</th>
                  <th className="py-3 px-2 xl:px-3">Trạng thái</th>
                  <th className="py-3 px-2.5 xl:px-3.5 text-center">Thao tác quản trị</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-200 font-medium text-slate-700">
                {visibleTopics.map((topic) => {
                  const isSelected = selectedTopicIds.includes(topic.id);
                  const childCount = childrenCount(topic.id);
                  const stats = getGrammarTopicDisplayStats(topic, allTopics);
                  const missingContentCount = [
                    !(topic.titleVi || topic.title)?.trim(),
                    !(topic.titleEn || topic.englishTitle)?.trim(),
                    !topic.summary?.trim(),
                    !stats.hasExamples,
                    childCount === 0 && !stats.hasQuestions,
                  ].filter(Boolean).length;

                  return (
                    <tr
                      key={topic.id}
                      className={`odd:bg-slate-50/50 hover:bg-blue-50/50 transition-colors ${
                        isSelected ? "bg-blue-50/30" : ""
                      } ${recentTopicId === topic.id ? "bg-emerald-50 ring-2 ring-inset ring-emerald-400" : ""}`}
                    >
                      <td className="py-3 px-2.5 xl:px-3.5">
                        <input
                          type="checkbox"
                          checked={isSelected}
                          onChange={() => onToggleSelectTopic(topic.id)}
                          className="w-4 h-4 rounded border-slate-300 text-blue-600 focus:ring-blue-500 cursor-pointer"
                        />
                      </td>
                      <td className="py-3 px-2.5 xl:px-3.5">
                        <div className={`flex items-center gap-2 ${topic.parentTopicId ? "ml-5 border-l-2 border-indigo-200 pl-3" : ""}`}>
                          {childCount > 0 ? (
                            <button
                              type="button"
                              aria-label={`${expandedTopicIds.has(topic.id) ? "Thu gọn" : "Mở"} ${childCount} chủ điểm con của ${topic.titleVi || topic.title}`}
                              aria-expanded={expandedTopicIds.has(topic.id)}
                              onClick={() => toggleTopicExpansion(topic.id)}
                              className="rounded p-1 text-slate-500 hover:bg-slate-100"
                            >
                              {expandedTopicIds.has(topic.id)
                                ? <ChevronDown className="h-3.5 w-3.5" />
                                : <ChevronRight className="h-3.5 w-3.5" />}
                            </button>
                          ) : <span className="w-6 shrink-0" />}
                          <span className="font-mono text-xs font-bold text-slate-900 bg-slate-100 px-2 py-0.5 rounded border border-slate-200 shrink-0 whitespace-nowrap">
                            {topic.code}
                          </span>
                          <div>
                            {childCount > 0 ? (
                              <button
                                type="button"
                                aria-expanded={expandedTopicIds.has(topic.id)}
                                onClick={() => toggleTopicExpansion(topic.id)}
                                className="text-left font-bold text-slate-900 leading-snug hover:text-indigo-700 focus-visible:outline-2 focus-visible:outline-indigo-600"
                              >
                                {topic.titleVi || topic.title}
                              </button>
                            ) : (
                              <p className="font-bold text-slate-900 leading-snug">{topic.titleVi || topic.title}</p>
                            )}
                            <p className="text-[11px] text-slate-400 italic">{topic.titleEn || topic.englishTitle}</p>
                            <p className="mt-1 flex flex-wrap gap-1 text-[10px] font-semibold">
                              {parentTitle(topic) ? <span className="text-slate-500">Chủ điểm cha: {parentTitle(topic)}</span> : null}
                              {childCount > 0 ? (
                                <span className="rounded-full bg-indigo-50 px-2 py-0.5 text-indigo-700">
                                  {childCount} chủ điểm con
                                </span>
                              ) : null}
                            </p>
                          </div>
                        </div>
                      </td>
                      <td className="py-3 px-2 xl:px-3 whitespace-nowrap">
                        <span className="px-2.5 py-1 rounded-full text-[11px] font-extrabold bg-blue-100 text-blue-800 whitespace-nowrap inline-flex items-center">
                          {topic.part}
                        </span>
                      </td>
                      <td className="py-3 px-2 xl:px-3 whitespace-nowrap">
                        <div className="flex flex-col text-[11px]">
                          <span className="font-semibold text-slate-800">
                            {stats.questionCount} câu hỏi
                          </span>
                          <span className="text-amber-600 font-medium">
                            {stats.trapCount} bẫy đề
                          </span>
                        </div>
                      </td>
                      <td className="py-3 px-2.5 xl:px-3.5 min-w-[145px]">
                        <div className="space-y-1">
                          <div className="flex items-center justify-between gap-2 whitespace-nowrap text-[11px] font-bold">
                            <span className="text-slate-500">
                              {missingContentCount === 0 ? "Đủ nội dung" : `Thiếu ${missingContentCount} mục`}
                            </span>
                              <span className={missingContentCount === 0 ? "text-emerald-600" : "text-amber-600"}>
                                {stats.exampleCount} ví dụ
                              </span>
                            </div>
                            <div className="w-full h-1.5 rounded-full bg-slate-100 overflow-hidden">
                              <div
                                className={`h-full ${missingContentCount === 0 ? "bg-emerald-500" : "bg-amber-500"}`}
                                style={{ width: `${Math.round(((6 - missingContentCount) / 6) * 100)}%` }}
                              />
                          </div>
                        </div>
                      </td>
                      <td className="py-3 px-2 xl:px-3 whitespace-nowrap">
                        <span
                          className={`inline-flex items-center gap-1 px-2.5 py-1 rounded-full text-[10px] font-bold whitespace-nowrap ${
                            topic.status === "PUBLISHED"
                              ? "bg-emerald-50 text-emerald-700 border border-emerald-200"
                              : "bg-slate-100 text-slate-600 border border-slate-200"
                          }`}
                        >
                          {topic.status === "PUBLISHED" ? (
                            <>
                              <CheckCircle2 className="w-3 h-3 text-emerald-600" />
                              <span>Phát hành</span>
                            </>
                          ) : (
                            <>
                              <AlertCircle className="w-3 h-3 text-slate-400" />
                              <span>Bản nháp</span>
                            </>
                          )}
                        </span>
                      </td>
                      <td className="py-3 px-2.5 xl:px-3.5 text-center whitespace-nowrap">
                        <div className="flex items-center justify-center gap-1">
                          <button
                            type="button"
                            onClick={() => onCreateChildTopic(topic)}
                            className="p-1.5 rounded-xl border border-slate-200 hover:bg-indigo-50 text-indigo-600 transition cursor-pointer"
                            title="Tạo chủ điểm con"
                            aria-label={`Tạo chủ điểm con cho ${topic.titleVi || topic.title}`}
                          >
                            <GitBranch className="w-3.5 h-3.5" />
                          </button>
                          <button
                            type="button"
                            onClick={() => onOpenTheoryModal(topic)}
                            className="p-1.5 rounded-xl border border-slate-200 hover:bg-blue-50 text-blue-600 transition cursor-pointer"
                            title="Xem chi tiết lý thuyết & công thức"
                          >
                            <BookOpen className="w-3.5 h-3.5" />
                          </button>
                          <button
                            type="button"
                            onClick={() => onOpenAddQuestion(topic)}
                            className="p-1.5 rounded-xl border border-slate-200 hover:bg-indigo-50 text-indigo-600 transition cursor-pointer"
                            title="Thêm câu hỏi mới"
                          >
                            <Plus className="w-3.5 h-3.5" />
                          </button>
                          <button
                            type="button"
                            onClick={() => onOpenEditTopic(topic)}
                            className="p-1.5 rounded-xl border border-slate-200 hover:bg-amber-50 text-amber-600 transition cursor-pointer"
                            title="Chỉnh sửa chuyên đề"
                          >
                            <Pencil className="w-3.5 h-3.5" />
                          </button>
                          <button
                            type="button"
                            onClick={() => onArchiveTopic(topic)}
                            className="p-1.5 rounded-xl border border-slate-200 hover:bg-amber-50 text-amber-600 transition cursor-pointer"
                            title="Lưu trữ chủ điểm"
                            aria-label={`Lưu trữ ${topic.titleVi || topic.title}`}
                          >
                            <Archive className="w-3.5 h-3.5" />
                          </button>
                          <button
                            type="button"
                            onClick={() => onOpenDeleteTopic(topic)}
                            className="p-1.5 rounded-xl border border-slate-200 hover:bg-rose-50 text-rose-600 transition cursor-pointer"
                            title="Xóa chuyên đề"
                          >
                            <Trash2 className="w-3.5 h-3.5" />
                          </button>
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {/* GRID VIEW */}
      {viewMode === "grid" && (
        <div className="grammar-list-scroll grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-3 2xl:grid-cols-4 content-start gap-4 p-1">
          {visibleTopics.map((topic) => {
            const isSelected = selectedTopicIds.includes(topic.id);
            const stats = getGrammarTopicDisplayStats(topic, allTopics);
            const childCount = childrenCount(topic.id);

            return (
              <div
                key={topic.id}
                className={`p-5 rounded-3xl bg-white border transition-all duration-200 shadow-xs flex flex-col justify-between space-y-4 hover:shadow-md ${
                  recentTopicId === topic.id
                      ? "border-emerald-400 bg-emerald-50/70 ring-2 ring-emerald-300"
                      : isSelected
                        ? "border-blue-500 bg-blue-50/20 ring-2 ring-blue-500/20"
                        : "border-slate-200/80"
                }`}
              >
                <div className="space-y-3">
                  {/* Card Header */}
                  <div className="flex items-start justify-between gap-2">
                    <div className="flex items-center gap-2 flex-wrap">
                      <input
                        type="checkbox"
                        checked={isSelected}
                        onChange={() => onToggleSelectTopic(topic.id)}
                        className="w-4 h-4 rounded border-slate-300 text-blue-600 focus:ring-blue-500 cursor-pointer"
                      />
                      <span className="font-mono text-xs font-bold text-slate-900 bg-slate-100 px-2 py-0.5 rounded-lg border border-slate-200">
                        {topic.code}
                      </span>
                      <span className="px-2 py-0.5 rounded-full text-[10px] font-extrabold bg-blue-100 text-blue-800">
                        {topic.part}
                      </span>
                    </div>

                    <span
                      className={`px-2 py-0.5 rounded-full text-[10px] font-bold ${
                        topic.status === "PUBLISHED"
                          ? "bg-emerald-50 text-emerald-700 border border-emerald-200"
                          : "bg-slate-100 text-slate-600 border border-slate-200"
                      }`}
                    >
                      {topic.status === "PUBLISHED" ? "Phát hành" : "Bản nháp"}
                    </span>
                  </div>

                  {/* Title & English Title */}
                  <div>
                    <div className="mb-1 flex flex-wrap items-center gap-1">
                      {parentTitle(topic) ? (
                        <span className="rounded-full bg-slate-100 px-2 py-0.5 text-[10px] text-slate-600">
                          Chủ điểm cha: {parentTitle(topic)}
                        </span>
                      ) : null}
                      {childCount > 0 ? (
                        <button
                          type="button"
                          aria-expanded={expandedTopicIds.has(topic.id)}
                          onClick={() => toggleTopicExpansion(topic.id)}
                          className="inline-flex items-center gap-1 rounded-full bg-indigo-50 px-2 py-0.5 text-[10px] font-bold text-indigo-700 hover:bg-indigo-100"
                        >
                          {expandedTopicIds.has(topic.id)
                            ? <ChevronDown className="h-3 w-3" />
                            : <ChevronRight className="h-3 w-3" />}
                          {childCount} chủ điểm con
                        </button>
                      ) : null}
                    </div>
                    <h3 className="text-base font-extrabold leading-snug">
                      <button
                        type="button"
                        onClick={() => childCount > 0 ? toggleTopicExpansion(topic.id) : onOpenTheoryModal(topic)}
                        aria-expanded={childCount > 0 ? expandedTopicIds.has(topic.id) : undefined}
                        className="text-left text-slate-900 hover:text-blue-600 transition"
                      >
                        {topic.titleVi || topic.title}
                      </button>
                    </h3>
                    <p className="text-xs text-slate-500 font-medium italic">{topic.titleEn || topic.englishTitle}</p>
                  </div>


                  {/* Summary Snippet */}
                  <p className="text-xs text-slate-600 line-clamp-2 leading-relaxed">
                    {topic.summary}
                  </p>

                  {/* Content Stats */}
                  <div className="flex items-center justify-between text-[11px] font-semibold text-slate-500 pt-1">
                    <span>Ngân hàng: {stats.questionCount} câu</span>
                    <span className="text-amber-600">{stats.trapCount} bẫy đề</span>
                    <span>{stats.exampleCount} ví dụ</span>
                  </div>
                </div>

                {/* Card Admin Actions */}
                <div className="pt-3 border-t border-slate-100 flex items-center justify-between gap-2">
                  <div className="flex items-center gap-1.5">
                    <button
                      type="button"
                      onClick={() => onOpenTheoryModal(topic)}
                      className="px-2.5 py-1.5 rounded-xl border border-slate-200 text-slate-700 hover:bg-slate-50 text-xs font-bold transition cursor-pointer flex items-center gap-1"
                      title="Xem lý thuyết & bẫy đề"
                    >
                      <BookOpen className="w-3.5 h-3.5 text-blue-600" />
                      <span>Chi tiết</span>
                    </button>
                  </div>

                  <div className="flex items-center gap-1">
                    <button
                      type="button"
                      onClick={() => onCreateChildTopic(topic)}
                      className="p-1.5 rounded-xl border border-slate-200 text-indigo-600 hover:bg-indigo-50 transition cursor-pointer"
                      title="Tạo chủ điểm con"
                      aria-label={`Tạo chủ điểm con cho ${topic.titleVi || topic.title}`}
                    >
                      <GitBranch className="w-3.5 h-3.5" />
                    </button>
                    <button
                      type="button"
                      onClick={() => onOpenAddQuestion(topic)}
                      className="p-1.5 rounded-xl border border-slate-200 text-indigo-600 hover:bg-indigo-50 transition cursor-pointer"
                      title="Thêm câu hỏi mới"
                    >
                      <Plus className="w-3.5 h-3.5" />
                    </button>
                    <button
                      type="button"
                      onClick={() => onOpenEditTopic(topic)}
                      className="p-1.5 rounded-xl border border-slate-200 text-amber-600 hover:bg-amber-50 transition cursor-pointer"
                      title="Chỉnh sửa chuyên đề"
                    >
                      <Pencil className="w-3.5 h-3.5" />
                    </button>
                    <button
                      type="button"
                      onClick={() => onArchiveTopic(topic)}
                      className="p-1.5 rounded-xl border border-slate-200 text-amber-600 hover:bg-amber-50 transition cursor-pointer"
                      title="Lưu trữ chủ điểm"
                      aria-label={`Lưu trữ ${topic.titleVi || topic.title}`}
                    >
                      <Archive className="w-3.5 h-3.5" />
                    </button>
                    <button
                      type="button"
                      onClick={() => onOpenDeleteTopic(topic)}
                      className="p-1.5 rounded-xl border border-slate-200 text-rose-600 hover:bg-rose-50 transition cursor-pointer"
                      title="Xóa chuyên đề"
                    >
                      <Trash2 className="w-3.5 h-3.5" />
                    </button>
                  </div>
                </div>
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
};

"use client";

import React, { useMemo, useState } from "react";
import {
  AlertCircle,
  CheckCircle2,
  ClipboardCheck,
  Pencil,
  Search,
  ShieldCheck,
  TriangleAlert,
} from "lucide-react";
import type { GrammarTopicItem } from "@/app/admin/content/grammar/types";
import type { GrammarQuestionItem } from "@/app/admin/content/grammar/types";
import { analyzeGrammarTopic } from "@/lib/grammarReview";

interface GrammarContentReviewViewProps {
  topics: GrammarTopicItem[];
  onEditTopic: (topic: GrammarTopicItem, findingId?: string) => void;
  onEditQuestion: (topic: GrammarTopicItem, question: GrammarQuestionItem) => void;
  onChangeStatus: (topic: GrammarTopicItem, status: "DRAFT" | "PUBLISHED") => void;
}

function getFindingDestination(findingId: string): string {
  if (findingId.startsWith("question-") || findingId.startsWith("duplicate-question-")) return "Câu hỏi";
  if (findingId === "titleVi") return "Thông tin chung · Tên chủ điểm tiếng Việt";
  if (findingId === "titleEn") return "Thông tin chung · Tên chủ điểm tiếng Anh";
  if (findingId === "summary") return "Thông tin chung · Tóm tắt";
  if (findingId === "part") return "Thông tin chung · Part";
  if (findingId === "missingParent") return "Thông tin chung · Chủ điểm cha";
  if (findingId === "theory") return "Lý thuyết";
  if (findingId === "formula") return "Công thức & bẫy · Công thức";
  if (findingId === "signalWords") return "Công thức & bẫy · Dấu hiệu nhận biết";
  if (findingId === "traps") return "Công thức & bẫy · Bẫy đề";
  if (findingId === "examples" || findingId.startsWith("example-") || findingId.startsWith("duplicate-example-")) {
    return "Ví dụ minh họa";
  }
  if (findingId === "questions") return "Câu hỏi";
  if (findingId === "duplicateCode") return "Mã chủ điểm (được tạo tự động)";
  return "Thông tin chung";
}

export const GrammarContentReviewView: React.FC<GrammarContentReviewViewProps> = ({
  topics,
  onEditTopic,
  onEditQuestion,
  onChangeStatus,
}) => {
  const [search, setSearch] = useState("");
  const [filter, setFilter] = useState<"ALL" | "INCOMPLETE" | "READY" | "DRAFT" | "IN_REVIEW" | "PUBLISHED">("ALL");
  const reviewItems = useMemo(() => topics.map((topic) => {
    const findings = analyzeGrammarTopic(topic, topics);
    const publishErrors = analyzeGrammarTopic(topic, topics, "PUBLISHED")
      .filter((finding) => finding.severity === "error");
    return { topic, findings, publishErrors };
  }), [topics]);
  const filteredItems = useMemo(() => reviewItems.filter(({ topic, findings, publishErrors }) => {
    const query = search.trim().toLocaleLowerCase();
    const matchesSearch = !query || [
      topic.code,
      topic.titleVi,
      topic.titleEn,
      topic.summary,
      topic.formula,
    ].some((value) => value?.toLocaleLowerCase().includes(query));
    const matchesFilter =
      filter === "ALL" ||
      (filter === "INCOMPLETE" && findings.length > 0) ||
      (filter === "READY" && publishErrors.length === 0) ||
      (filter === "DRAFT" && topic.status === "DRAFT") ||
      (filter === "IN_REVIEW" && topic.status === "IN_REVIEW") ||
      (filter === "PUBLISHED" && topic.status === "PUBLISHED");
    return matchesSearch && matchesFilter;
  }), [reviewItems, search, filter]);
  const incompleteCount = reviewItems.filter(({ findings }) => findings.length > 0).length;
  const readyCount = reviewItems.filter(({ publishErrors }) => publishErrors.length === 0).length;
  const publishedCount = topics.filter((topic) => topic.status === "PUBLISHED").length;
  const reviewCount = topics.filter((topic) => topic.status === "IN_REVIEW").length;
  const draftCount = topics.filter((topic) => topic.status === "DRAFT").length;

  return (
    <section className="space-y-5" aria-labelledby="grammar-review-title">
      <div>
        <h2 id="grammar-review-title" className="text-lg font-bold text-slate-900">
          Kiểm tra chất lượng và trạng thái phát hành
        </h2>
        <p className="mt-1 text-sm text-slate-500">
          Tự động rà soát nội dung bắt buộc, câu hỏi, đáp án, dữ liệu trùng và nội dung bổ sung. Bản nháp nhận cảnh báo;
          lỗi chặn phát hành được đánh dấu riêng trước khi đưa nội dung đến học viên.
        </p>
      </div>

      <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
        {[
          { label: "Tổng chuyên đề", value: topics.length, color: "text-slate-900" },
          { label: "Đủ điều kiện phát hành", value: readyCount, color: "text-emerald-700" },
          { label: "Cần hoàn thiện", value: incompleteCount, color: "text-rose-700" },
          { label: "Phát hành / Chờ duyệt / Nháp", value: `${publishedCount} / ${reviewCount} / ${draftCount}`, color: "text-blue-700" },
        ].map((item) => (
          <div key={item.label} className="rounded-2xl border border-slate-200 bg-white p-4">
            <p className="text-xs font-medium text-slate-500">{item.label}</p>
            <p className={`mt-2 text-2xl font-bold ${item.color}`}>{item.value}</p>
          </div>
        ))}
      </div>

      <div className="overflow-hidden rounded-2xl border border-slate-200 bg-white">
        <div className="flex flex-col gap-3 border-b border-slate-100 p-4 md:flex-row md:items-center md:justify-between">
          <div className="flex items-center gap-2">
            <ShieldCheck className="h-4 w-4 text-blue-600" />
            <h3 className="text-sm font-bold text-slate-800">Checklist nội dung</h3>
          </div>
          <div className="flex flex-col gap-2 sm:flex-row">
            <div className="relative">
              <Search className="absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
              <input
                type="search"
                value={search}
                onChange={(event) => setSearch(event.target.value)}
                placeholder="Tìm chuyên đề..."
                aria-label="Tìm chuyên đề cần rà soát"
                className="w-full rounded-xl border border-slate-200 py-2 pl-9 pr-3 text-xs sm:w-56"
              />
            </div>
            <select
              value={filter}
              onChange={(event) => setFilter(event.target.value as typeof filter)}
              aria-label="Lọc trạng thái rà soát"
              className="rounded-xl border border-slate-200 bg-white px-3 py-2 text-xs font-semibold text-slate-700"
            >
              <option value="ALL">Tất cả</option>
              <option value="INCOMPLETE">Cần hoàn thiện</option>
              <option value="READY">Đủ điều kiện phát hành</option>
              <option value="DRAFT">Bản nháp</option>
              <option value="IN_REVIEW">Chờ duyệt</option>
              <option value="PUBLISHED">Đã phát hành</option>
            </select>
          </div>
        </div>
        {filteredItems.length === 0 ? (
          <p className="p-8 text-center text-sm text-slate-500">
            {reviewItems.length === 0 ? "Chưa có chuyên đề để rà soát." : "Không có chuyên đề phù hợp với bộ lọc."}
          </p>
        ) : (
          <div className="grammar-list-scroll space-y-3 p-3">
            {filteredItems.map(({ topic, findings, publishErrors }) => {
              const isPublished = topic.status === "PUBLISHED";
              const isInReview = topic.status === "IN_REVIEW";
              const isReady = publishErrors.length === 0;
              const errors = findings.filter((finding) => finding.severity === "error");
              const warnings = findings.filter((finding) => finding.severity === "warning");
              return (
                <article
                  key={topic.id}
                  className="flex flex-col gap-3 rounded-xl border border-slate-200 bg-white p-4 shadow-2xs transition-colors hover:border-slate-300 hover:bg-slate-50/70 lg:flex-row lg:items-center lg:justify-between"
                >
                  <div className="min-w-0 flex-1">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="font-mono text-xs font-semibold text-slate-500">{topic.code}</span>
                      <span className={`rounded-full px-2 py-0.5 text-[11px] font-semibold ${
                        isPublished
                          ? "bg-emerald-50 text-emerald-700"
                          : isInReview
                            ? "bg-blue-50 text-blue-700"
                            : "bg-amber-50 text-amber-700"
                      }`}>
                        {isPublished ? "Đã phát hành" : isInReview ? "Chờ duyệt" : "Bản nháp"}
                      </span>
                      <span className="text-xs text-slate-500">{topic.part}</span>
                    </div>
                    <h4 className="mt-1 font-semibold text-slate-900">
                      {topic.titleVi || topic.title || "Chưa đặt tên"}
                    </h4>
                    {isReady ? (
                      <div className="mt-2 flex items-center gap-2 text-xs text-emerald-700">
                        <CheckCircle2 className="h-4 w-4" />
                        <span>Không có lỗi chặn phát hành</span>
                      </div>
                    ) : (
                      <div className="mt-2 flex items-start gap-2 text-xs text-rose-700">
                        <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" />
                        <span>{publishErrors.length} lỗi cần sửa trước khi phát hành</span>
                      </div>
                    )}
                    {errors.length > 0 ? (
                      <ul className="mt-2 space-y-1.5 text-[11px] text-rose-700">
                        {errors.map((finding) => {
                          const questionIndex = /^(?:question|duplicate-question)-(\d+)$/.exec(finding.id);
                          const question = questionIndex
                            ? topic.questions[Number(questionIndex[1])]
                            : null;
                          return (
                            <li key={finding.id} className="flex flex-wrap items-center gap-x-2 gap-y-1">
                              <span className="before:mr-1 before:content-['•']">{finding.message}</span>
                              {question ? (
                                <button
                                  type="button"
                                  onClick={() => onEditQuestion(topic, question)}
                                  className="inline-flex items-center gap-1 font-semibold text-blue-700 underline underline-offset-2 hover:text-blue-900"
                                >
                                  <Pencil className="h-3 w-3" />
                                  Sửa câu hỏi
                                </button>
                              ) : (
                                <button
                                  type="button"
                                  onClick={() => onEditTopic(topic, finding.id)}
                                  className="inline-flex items-center gap-1 font-semibold text-blue-700 underline underline-offset-2 hover:text-blue-900"
                                >
                                  <Pencil className="h-3 w-3" />
                                  Sửa tại {getFindingDestination(finding.id)}
                                </button>
                              )}
                            </li>
                          );
                        })}
                      </ul>
                    ) : null}
                    {warnings.length > 0 ? (
                      <div className="mt-2 flex items-start gap-2 text-[11px] text-amber-800">
                        <TriangleAlert className="mt-0.5 h-3.5 w-3.5 shrink-0" />
                        <ul className="list-inside list-disc space-y-1">
                          {warnings.map((finding) => {
                            const questionIndex = /^(?:question|duplicate-question)-(\d+)$/.exec(finding.id);
                            const question = questionIndex
                              ? topic.questions[Number(questionIndex[1])]
                              : null;
                            return (
                              <li key={finding.id} className="flex flex-wrap items-center gap-x-2 gap-y-1">
                                <span>{finding.message}</span>
                                {question ? (
                                  <button
                                    type="button"
                                    onClick={() => onEditQuestion(topic, question)}
                                    className="inline-flex items-center gap-1 font-semibold text-blue-700 underline underline-offset-2 hover:text-blue-900"
                                  >
                                    <Pencil className="h-3 w-3" />
                                    Mở câu hỏi
                                  </button>
                                ) : (
                                  <button
                                    type="button"
                                    onClick={() => onEditTopic(topic, finding.id)}
                                    className="inline-flex items-center gap-1 font-semibold text-blue-700 underline underline-offset-2 hover:text-blue-900"
                                  >
                                    <Pencil className="h-3 w-3" />
                                    Mở {getFindingDestination(finding.id)}
                                  </button>
                                )}
                              </li>
                            );
                          })}
                        </ul>
                      </div>
                    ) : null}
                  </div>
                  <div className="flex shrink-0 flex-wrap gap-2">
                    <button
                      type="button"
                      onClick={() => onEditTopic(topic)}
                      className="inline-flex items-center justify-center gap-2 rounded-xl border border-slate-200 px-3 py-2 text-xs font-semibold text-slate-700 transition hover:bg-slate-50"
                    >
                      <Pencil className="h-3.5 w-3.5" />
                      Chỉnh sửa nội dung
                    </button>
                    {isPublished || isInReview ? (
                      <button
                        type="button"
                        onClick={() => onChangeStatus(topic, "DRAFT")}
                        className="inline-flex items-center justify-center gap-2 rounded-xl border border-amber-200 px-3 py-2 text-xs font-semibold text-amber-800 transition hover:bg-amber-50"
                      >
                        <ClipboardCheck className="h-3.5 w-3.5" />
                        {isInReview ? "Trả về bản nháp" : "Chuyển về nháp"}
                      </button>
                    ) : null}
                    {!isPublished ? (
                      <button
                        type="button"
                        disabled={!isReady}
                        onClick={() => onChangeStatus(topic, "PUBLISHED")}
                        title={!isReady ? "Hoàn thiện các mục bắt buộc trước khi phát hành" : undefined}
                        className="inline-flex items-center justify-center gap-2 rounded-xl bg-emerald-600 px-3 py-2 text-xs font-semibold text-white transition hover:bg-emerald-700 disabled:cursor-not-allowed disabled:opacity-50"
                      >
                        <ClipboardCheck className="h-3.5 w-3.5" />
                        Phát hành
                      </button>
                    ) : null}
                  </div>
                </article>
              );
            })}
          </div>
        )}
      </div>
    </section>
  );
};

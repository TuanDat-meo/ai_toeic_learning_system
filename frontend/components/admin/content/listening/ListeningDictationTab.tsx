"use client";

import React from "react";
import { Plus, Bookmark, Pencil, Trash2, Languages, FileText, Headphones, ChevronRight, AlertCircle } from "lucide-react";
import { DictationCardData, formatListeningSourceLabel } from "@/app/admin/content/listening/types";
import { normalizeCleanMediaUrl, isSyntacticallyValidMediaUrl } from "@/lib/api/listening";

interface ListeningDictationTabProps {
  selectedYear: string;
  setSelectedYear: (year: string) => void;
  availableSources?: string[];
  statusFilter?: "ALL" | "PUBLISHED" | "DRAFT" | "MISSING_AUDIO";
  setStatusFilter?: (status: "ALL" | "PUBLISHED" | "DRAFT" | "MISSING_AUDIO") => void;
  brokenAudioUrlSet?: Set<string>;
  flaggedReviewIds: number[];
  testsGrouped: { [testNum: number]: DictationCardData[] };
  handleOpenAddDictation: () => void;
  handleOpenEditDictation: (card: DictationCardData, e?: React.MouseEvent) => void;
  handleToggleDictationStatus?: (card: DictationCardData, e?: React.MouseEvent) => void;
  setDeleteDictationConfirm: (card: DictationCardData | null) => void;
  setVocabBagModalData: (data: { title: string; items: { word: string; ipa: string; meaning: string; example?: string }[] } | null) => void;
  setTheoryModalData: (data: { title: string; summary: string; rules: string[] } | null) => void;
  handleOpenDictationPractice: (card: DictationCardData) => void;
  setShowReviewQuestionsModal: (show: boolean) => void;
}

function AdminDictationCardItem({
  card,
  brokenAudioUrlSet,
  handleOpenEditDictation,
  handleToggleDictationStatus,
  setDeleteDictationConfirm,
  setVocabBagModalData,
  setTheoryModalData,
  handleOpenDictationPractice,
}: {
  card: DictationCardData;
  brokenAudioUrlSet?: Set<string>;
  handleOpenEditDictation: (card: DictationCardData, e?: React.MouseEvent) => void;
  handleToggleDictationStatus?: (card: DictationCardData, e?: React.MouseEvent) => void;
  setDeleteDictationConfirm: (card: DictationCardData | null) => void;
  setVocabBagModalData: (data: { title: string; items: { word: string; ipa: string; meaning: string; example?: string }[] } | null) => void;
  setTheoryModalData: (data: { title: string; summary: string; rules: string[] } | null) => void;
  handleOpenDictationPractice: (card: DictationCardData) => void;
}) {
  const isDraft = card.contentStatus === "DRAFT";
  const qList = Array.isArray(card.questions) ? card.questions : [];
  const totalQ = qList.length || card.totalQuestions || 0;
  const brokenAudioCount = qList.filter((q) => {
    const clean = normalizeCleanMediaUrl(q.audioUrl);
    if (!clean) return false;
    return !isSyntacticallyValidMediaUrl(clean) || Boolean(brokenAudioUrlSet?.has(clean));
  }).length;
  const emptyAudioCount =
    qList.length > 0
      ? qList.filter((q) => !q.audioUrl?.trim()).length
      : totalQ > 0
      ? totalQ
      : 0;
  const missingAudioCount = brokenAudioCount + emptyAudioCount;
  const hasMissingAudio = missingAudioCount > 0;

  return (
    <div
      className={`bg-white rounded-2xl border p-5 shadow-xs hover:shadow-md transition-all flex flex-col justify-between ${
        hasMissingAudio
          ? "border-rose-300/90 bg-rose-50/15"
          : isDraft
          ? "border-amber-300/90 bg-amber-50/15"
          : "border-slate-200/90 hover:border-blue-200"
      }`}
    >
      <div>
        <div className="flex items-center justify-between gap-2 mb-3">
          <div className="flex items-center flex-wrap gap-1.5">
            <span className="px-3 py-1 rounded-full bg-blue-50 border border-blue-100 text-blue-700 text-xs font-bold">
              {card.part}
            </span>
            <button
              type="button"
              onClick={(e) => handleToggleDictationStatus?.(card, e)}
              title={isDraft ? "Nhấn để Xuất bản ngay" : "Nhấn để chuyển về Bản nháp"}
              className={`px-2.5 py-0.5 rounded-full text-[11px] font-bold border transition cursor-pointer ${
                isDraft
                  ? "bg-amber-100 text-amber-800 border-amber-300 hover:bg-amber-200"
                  : "bg-emerald-50 text-emerald-700 border-emerald-200 hover:bg-emerald-100"
              }`}
            >
              {isDraft ? "🟡 Bản nháp" : "🟢 Đã xuất bản"}
            </button>
            {hasMissingAudio && (
              <button
                type="button"
                onClick={(e) => handleOpenEditDictation(card, e)}
                title="Bấm để mở bài và kiểm tra hoặc bổ sung file Audio"
                className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[11px] font-bold bg-rose-100 text-rose-700 border border-rose-300 hover:bg-rose-200 transition cursor-pointer"
              >
                <AlertCircle className="w-3 h-3 shrink-0" />
                <span>
                  {brokenAudioCount > 0
                    ? `Không thấy file (${missingAudioCount}/${totalQ})`
                    : `Thiếu Audio (${missingAudioCount}/${totalQ})`}
                </span>
              </button>
            )}
          </div>

          <div className="flex items-center gap-1.5 text-slate-400">
            <button
              type="button"
              onClick={(e) => handleOpenEditDictation(card, e)}
              title="Sửa bài nghe"
              className="p-1 rounded-md hover:bg-slate-100 hover:text-blue-600 transition cursor-pointer"
            >
              <Pencil className="w-3.5 h-3.5" />
            </button>

            <button
              type="button"
              onClick={(e) => {
                e.stopPropagation();
                setDeleteDictationConfirm(card);
              }}
              title="Xóa bài nghe"
              className="p-1 rounded-md hover:bg-rose-50 hover:text-rose-600 transition cursor-pointer"
            >
              <Trash2 className="w-3.5 h-3.5" />
            </button>

            <button
              type="button"
              onClick={() =>
                setVocabBagModalData({
                  title: `Từ vựng ${card.part} - Test ${card.testNumber}`,
                  items: card.vocabItems,
                })
              }
              title="Xem từ vựng của Part"
              className="p-1 rounded-md hover:bg-slate-100 hover:text-blue-600 transition cursor-pointer"
            >
              <Languages className="w-3.5 h-3.5" />
            </button>

            <button
              type="button"
              onClick={() =>
                setTheoryModalData({
                  title: `Ghi chú & Transcript ${card.part} - Test ${card.testNumber}`,
                  summary: `Tổng hợp ${card.totalQuestions} câu nghe chép của ${card.part} Test ${card.testNumber}.`,
                  rules: [
                    "Nghe trọn vẹn câu trước khi gõ.",
                    "Chú ý âm nối và trọng âm câu.",
                  ],
                })
              }
              title="Transcript & Ghi chú"
              className="flex items-center gap-1 text-[11px] p-1 rounded-md hover:bg-slate-100 hover:text-blue-600 transition cursor-pointer"
            >
              <FileText className="w-3.5 h-3.5" />
              <span>{card.notesCount}</span>
            </button>
          </div>
        </div>

        <h3 className="mb-1 text-sm font-bold text-slate-900">
          {card.title || `Test ${card.testNumber} - ${card.part}`}
        </h3>
        <div className="flex items-center gap-2 my-2">
          <Headphones className="w-5 h-5 text-blue-600" />
          <span className="text-base font-extrabold text-slate-900">
            {card.totalQuestions} câu
          </span>
        </div>

        {/* Thông tin quy mô quản trị (Admin chỉ hiển thị tổng số câu) */}
        <div className="my-3 p-3 bg-slate-50/90 rounded-xl border border-slate-200/70 space-y-1.5 text-xs">
          <div className="flex justify-between items-center text-slate-600">
            <span className="font-medium">Số câu nghe chép:</span>
            <strong className="text-blue-700 font-mono font-bold">{card.totalQuestions} câu</strong>
          </div>
          <div className="flex justify-between items-center text-slate-600">
            <span className="font-medium">Nguồn / Bộ đề:</span>
            <span className="font-mono text-slate-800 font-semibold">{formatListeningSourceLabel(card.year)}</span>
          </div>
          <div className="flex justify-between items-center text-slate-600">
            <span className="font-medium">Tệp âm thanh (Audio):</span>
            {brokenAudioCount > 0 ? (
              <span className="text-rose-700 font-bold">
                ❌ Không tìm thấy file ({brokenAudioCount}/{totalQ} câu)
              </span>
            ) : hasMissingAudio ? (
              <span className="text-amber-700 font-bold">
                ⚠️ Chưa điền {missingAudioCount}/{totalQ} câu
              </span>
            ) : (
              <span className="text-emerald-700 font-semibold">
                ✅ Đủ {totalQ}/{totalQ} câu
              </span>
            )}
          </div>
        </div>
      </div>

      <div className="flex items-center justify-between pt-3 border-t border-slate-100 mt-2">
        <button
          type="button"
          onClick={(e) => handleToggleDictationStatus?.(card, e)}
          className={`text-xs font-bold hover:underline cursor-pointer ${
            isDraft ? "text-emerald-700" : "text-amber-700"
          }`}
        >
          {isDraft ? "🚀 Xuất bản ngay" : "📝 Chuyển về nháp"}
        </button>

        <button
          type="button"
          onClick={() => handleOpenDictationPractice(card)}
          className="inline-flex items-center gap-1 px-4 py-2 rounded-xl bg-blue-600 hover:bg-blue-700 text-white text-xs font-bold transition shadow-xs cursor-pointer active:scale-95"
        >
          Xem trước
          <ChevronRight className="w-3.5 h-3.5" />
        </button>
      </div>
    </div>
  );
}

export const ListeningDictationTab: React.FC<ListeningDictationTabProps> = ({
  selectedYear,
  setSelectedYear,
  availableSources = ["2024", "2023", "2022"],
  statusFilter = "ALL",
  setStatusFilter,
  brokenAudioUrlSet,
  flaggedReviewIds,
  testsGrouped,
  handleOpenAddDictation,
  handleOpenEditDictation,
  handleToggleDictationStatus,
  setDeleteDictationConfirm,
  setVocabBagModalData,
  setTheoryModalData,
  handleOpenDictationPractice,
  setShowReviewQuestionsModal,
}) => {
  return (
    <div className="space-y-6">
      {/* Thanh lọc theo Nguồn / Bộ đề & Trạng thái & Thêm bài */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        {/* Lọc Nguồn / Bộ đề & Trạng thái */}
        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={() => setSelectedYear("ALL")}
            className={`px-3.5 py-1.5 rounded-full text-xs font-bold transition cursor-pointer ${
              selectedYear === "ALL"
                ? "bg-blue-600 text-white shadow-sm shadow-blue-500/25"
                : "bg-white border border-slate-200 text-slate-700 hover:bg-slate-50"
            }`}
          >
            Tất cả bộ đề
          </button>
          {availableSources.map((src) => (
            <button
              key={src}
              type="button"
              onClick={() => setSelectedYear(src)}
              className={`px-3.5 py-1.5 rounded-full text-xs font-bold transition cursor-pointer ${
                selectedYear === src
                  ? "bg-blue-600 text-white shadow-sm shadow-blue-500/25"
                  : "bg-white border border-slate-200 text-slate-700 hover:bg-slate-50"
              }`}
            >
              {formatListeningSourceLabel(src)}
            </button>
          ))}

          {setStatusFilter && (
            <div className="flex items-center gap-1 ml-2 pl-2 border-l border-slate-200">
              {([
                { id: "ALL", label: "Tất cả" },
                { id: "PUBLISHED", label: "🟢 Đã xuất bản" },
                { id: "DRAFT", label: "🟡 Bản nháp" },
                { id: "MISSING_AUDIO", label: "⚠️ Thiếu Audio" },
              ] as const).map((st) => (
                <button
                  key={st.id}
                  type="button"
                  onClick={() => setStatusFilter(st.id)}
                  className={`px-3 py-1 rounded-full text-xs font-bold transition cursor-pointer ${
                    statusFilter === st.id
                      ? "bg-slate-800 text-white"
                      : "bg-white border border-slate-200 text-slate-600 hover:bg-slate-50"
                  }`}
                >
                  {st.label}
                </button>
              ))}
            </div>
          )}
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={handleOpenAddDictation}
            className="inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-full bg-blue-600 hover:bg-blue-700 text-white text-xs font-bold transition cursor-pointer shadow-xs"
          >
            <Plus className="w-3.5 h-3.5" />
            Thêm bài luyện nghe
          </button>

          <button
            type="button"
            onClick={() => setShowReviewQuestionsModal(true)}
            className="inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-full border border-amber-300 bg-amber-50/70 hover:bg-amber-100 text-amber-800 text-xs font-bold transition cursor-pointer shadow-2xs"
          >
            <Bookmark className="w-3.5 h-3.5 fill-amber-600 text-amber-600" />
            Câu cần luyện lại ({flaggedReviewIds.length})
          </button>
        </div>
      </div>

      {/* Danh sách các bài luyện nghe gom theo Test hoặc Chủ đề */}
      {Object.keys(testsGrouped).length === 0 ? (
        <p className="rounded-xl border border-dashed border-slate-300 px-4 py-8 text-center text-xs text-slate-500">
          Chưa có bài luyện nghe nào cho bộ đề {selectedYear === "ALL" ? "này" : formatListeningSourceLabel(selectedYear)}.
        </p>
      ) : Object.keys(testsGrouped).map(Number).sort((a, b) => a - b).map((testNum) => {
        const cardsInTest = testsGrouped[testNum] || [];
        if (cardsInTest.length === 0) return null;

        return (
          <div key={testNum} className="space-y-3">
            <div className="flex items-center gap-2">
              <span className="w-1 h-5 bg-blue-600 rounded-full" />
              <h3 className="text-base font-extrabold text-slate-900">
                {testNum === 0 ? "Bài nghe chủ đề / Bổ trợ" : `Test ${testNum}`}
              </h3>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4 2xl:grid-cols-4 gap-4">
              {cardsInTest.map((card) => (
                <AdminDictationCardItem
                  key={card.id}
                  card={card}
                  brokenAudioUrlSet={brokenAudioUrlSet}
                  handleOpenEditDictation={handleOpenEditDictation}
                  handleToggleDictationStatus={handleToggleDictationStatus}
                  setDeleteDictationConfirm={setDeleteDictationConfirm}
                  setVocabBagModalData={setVocabBagModalData}
                  setTheoryModalData={setTheoryModalData}
                  handleOpenDictationPractice={handleOpenDictationPractice}
                />
              ))}
            </div>
          </div>
        );
      })}
    </div>
  );
};

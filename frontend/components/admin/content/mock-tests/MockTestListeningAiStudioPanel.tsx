"use client";

import React from "react";
import { Bot, CheckCircle2, Image as ImageIcon, Loader2, ShieldCheck, Sparkles, StopCircle } from "lucide-react";

export type MockAiStudioScope = "ALL" | "PART_1" | "PART_2" | "PART_3" | "PART_4";

export interface MockAiAuditSummary {
  totalTested: number;
  audioMatchedCount: number;
  imageExpectedCount: number;
  imageMatchedCount: number;
  contentMatchedCount: number;
  answerVerifiedCount: number;
  issueCount: number;
}

export interface MockTestListeningAiStudioPanelProps {
  aiScope: MockAiStudioScope;
  onChangeAiScope: (next: MockAiStudioScope) => void;
  partCounts: {
    PART_1: number;
    PART_2: number;
    PART_3: number;
    PART_4: number;
  };
  scopedEligibleAiCount: number;
  part1VisionEligibleCount: number;
  hasUploadedAudioMedia: boolean;
  aiBusy: boolean;
  aiSingleBusy: boolean;
  aiStatusText: string | null;
  aiForceRetranscribeAudio: boolean;
  onToggleForceRetranscribe: (checked: boolean) => void;
  missingAudioCount: number;
  brokenAudioCount: number;
  missingPart1ImageCount: number;
  brokenImageCount: number;
  onRunAiSyncAll: () => void;
  onRunFullAudioAuditAll?: () => void;
  onRunPart1VisionAll: () => void;
  onCreateDraftsAndAi: () => void;
  onStopAi: () => void;
  auditSummary?: MockAiAuditSummary | null;
  onlyShowAuditIssues?: boolean;
  onToggleOnlyShowAuditIssues?: () => void;
}

export const MockTestListeningAiStudioPanel = React.memo(function MockTestListeningAiStudioPanel({
  aiScope,
  onChangeAiScope,
  partCounts,
  scopedEligibleAiCount,
  part1VisionEligibleCount,
  hasUploadedAudioMedia,
  aiBusy,
  aiSingleBusy,
  aiStatusText,
  aiForceRetranscribeAudio,
  onToggleForceRetranscribe,
  missingAudioCount,
  brokenAudioCount,
  missingPart1ImageCount,
  brokenImageCount,
  onRunAiSyncAll,
  onRunFullAudioAuditAll,
  onRunPart1VisionAll,
  onCreateDraftsAndAi,
  onStopAi,
  auditSummary,
  onlyShowAuditIssues = false,
  onToggleOnlyShowAuditIssues,
}: MockTestListeningAiStudioPanelProps) {
  const totalListeningCount =
    partCounts.PART_1 + partCounts.PART_2 + partCounts.PART_3 + partCounts.PART_4;

  const scopeOptions: Array<{ id: MockAiStudioScope; label: string; count: number }> = [
    { id: "ALL", label: "Cả 4 Part (1–4)", count: totalListeningCount },
    { id: "PART_1", label: "Part 1 (1–6)", count: partCounts.PART_1 },
    { id: "PART_2", label: "Part 2 (7–31)", count: partCounts.PART_2 },
    { id: "PART_3", label: "Part 3 (32–70)", count: partCounts.PART_3 },
    { id: "PART_4", label: "Part 4 (71–100)", count: partCounts.PART_4 },
  ];

  const hasMediaWarnings =
    missingAudioCount > 0 ||
    brokenAudioCount > 0 ||
    missingPart1ImageCount > 0 ||
    brokenImageCount > 0;

  return (
    <div className="rounded-2xl border border-indigo-200/90 bg-slate-50/90 p-3.5 space-y-2.5">
      {/* KHỐI CHÍNH (HERO FEATURE): Y HỆT KHUNG AI STUDIO BÊN LISTENING ADMIN */}
      <div className="relative overflow-hidden rounded-2xl bg-gradient-to-br from-violet-700 via-indigo-600 to-blue-600 p-4 text-white shadow-lg shadow-indigo-600/20 border border-violet-400/40">
        <div className="pointer-events-none absolute -right-10 -top-10 h-36 w-36 rounded-full bg-white/10 blur-2xl" />
        <div className="pointer-events-none absolute -left-8 -bottom-10 h-28 w-28 rounded-full bg-sky-300/15 blur-xl" />

        <div className="relative flex flex-col gap-3">
          <div className="flex flex-wrap items-start justify-between gap-2">
            <div className="flex items-start gap-3">
              <div className="w-11 h-11 rounded-2xl bg-white/15 backdrop-blur-xs border border-white/25 flex items-center justify-center shrink-0 shadow-inner">
                {aiBusy ? (
                  <Loader2 className="w-6 h-6 text-amber-300 animate-spin" />
                ) : (
                  <Bot className="w-6 h-6 text-amber-300" />
                )}
              </div>
              <div className="space-y-1">
                <div className="flex flex-wrap items-center gap-1.5">
                  <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full bg-amber-400/20 border border-amber-300/40 text-amber-200 text-[10px] font-extrabold uppercase tracking-wider">
                    <Sparkles className="w-3 h-3" />
                    Chức năng chính • AI Studio
                  </span>
                  <span className="px-2 py-0.5 rounded-full bg-white/15 text-indigo-100 text-[10px] font-semibold">
                    Local Whisper + Ollama + CLIP Vision • Không tốn Token
                  </span>
                </div>
                <h4 className="text-sm sm:text-[15px] font-extrabold tracking-tight text-white">
                  AI Tự Nghe File Audio, Chép Transcript &amp; Biên Tập Giải Thích TOEIC
                </h4>
                <p className="text-[11px] text-indigo-100/95 leading-relaxed">
                  Tự động nhận diện giọng nói tiếng Anh thành văn bản kèm mốc thời gian, dịch nghĩa tiếng Việt, tách/giữ phương án A/B/C/D, soi tranh Part 1 chọn đáp án chính xác theo âm thanh &amp; hình ảnh và phân tích bẫy TOEIC.
                </p>
              </div>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-1.5 text-[10px] font-semibold text-indigo-100">
            <span className="px-2 py-0.5 rounded-md bg-white/10 border border-white/15">
              🎙️ Speech-to-Text + Timestamp
            </span>
            <span className="px-2 py-0.5 rounded-md bg-white/10 border border-white/15">
              ✅ Tự tách A/B/C/D &amp; Chọn đáp án đúng
            </span>
            <span className="px-2 py-0.5 rounded-md bg-white/10 border border-white/15">
              🇻🇳 Dịch song ngữ &amp; Giải thích bẫy
            </span>
            <span className="px-2 py-0.5 rounded-md bg-white/10 border border-white/15">
              🖼️ Soi tranh Part 1 chọn đúng đáp án
            </span>
          </div>

          <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-2.5 pt-2.5 border-t border-white/15">
            <div className="flex flex-wrap items-center gap-1.5">
              <span className="text-[10px] font-bold uppercase tracking-wider text-indigo-200 mr-1">
                Phạm vi nghe AI:
              </span>
              {scopeOptions.map((opt) => (
                <button
                  key={opt.id}
                  type="button"
                  disabled={aiBusy || aiSingleBusy}
                  onClick={() => onChangeAiScope(opt.id)}
                  className={`px-2.5 py-1 rounded-lg text-[11px] font-bold transition cursor-pointer disabled:opacity-60 ${
                    aiScope === opt.id
                      ? "bg-white text-indigo-900 shadow-xs"
                      : "bg-white/10 hover:bg-white/20 text-indigo-100 border border-white/20"
                  }`}
                >
                  {opt.label} ({opt.count})
                </button>
              ))}
            </div>

            <div className="flex flex-wrap items-center gap-2 justify-end">
              {hasUploadedAudioMedia && (
                <button
                  type="button"
                  disabled={aiBusy || aiSingleBusy}
                  onClick={onCreateDraftsAndAi}
                  className="inline-flex items-center justify-center gap-1.5 px-3 py-2 rounded-xl bg-amber-400 hover:bg-amber-300 text-slate-950 text-xs font-extrabold transition cursor-pointer disabled:opacity-50"
                  title="Tạo tự động khung câu hỏi Part 1–4 từ MP3/Ảnh đã tải lên rồi cho AI tự nghe & điền đáp án"
                >
                  <Sparkles className="w-3.5 h-3.5 shrink-0" />
                  <span>Tạo từ MP3/Ảnh + AI Soạn</span>
                </button>
              )}

              {aiBusy ? (
                <button
                  type="button"
                  onClick={onStopAi}
                  className="inline-flex items-center justify-center gap-1.5 px-4 py-2 rounded-xl bg-rose-500 hover:bg-rose-600 text-white text-xs font-extrabold shadow-md transition cursor-pointer"
                >
                  <StopCircle className="w-4 h-4 shrink-0" />
                  <span>Dừng AI đang chạy</span>
                </button>
              ) : (
                <>
                  {onRunFullAudioAuditAll && (
                    <button
                      type="button"
                      disabled={aiSingleBusy || scopedEligibleAiCount === 0}
                      onClick={onRunFullAudioAuditAll}
                      className="inline-flex items-center justify-center gap-1.5 px-3 py-2 rounded-xl bg-emerald-400/20 hover:bg-emerald-400/30 border border-emerald-200/50 text-white text-xs font-extrabold transition cursor-pointer disabled:opacity-50"
                      title="Cho AI tự nghe file MP3 thật cho cả 4 Part (nghe nhanh 14s đầu mỗi cụm Part 3/4), tự sửa câu bị lệch MP3, xem ảnh Part 1 và kiểm tra đáp án"
                    >
                      <ShieldCheck className="w-3.5 h-3.5 text-emerald-300 shrink-0" />
                      <span>Test chéo MP3 4 Part</span>
                    </button>
                  )}

                  {part1VisionEligibleCount > 0 && (
                    <button
                      type="button"
                      disabled={aiSingleBusy}
                      onClick={onRunPart1VisionAll}
                      className="inline-flex items-center justify-center gap-1.5 px-3 py-2 rounded-xl bg-white/15 hover:bg-white/25 border border-white/30 text-white text-xs font-extrabold transition cursor-pointer disabled:opacity-50"
                      title="Dùng Whisper nghe MP3 + CLIP Vision soi toàn bộ ảnh Part 1 (tự ghép lại ảnh nếu bị tráo) và chọn đáp án đúng"
                    >
                      <ImageIcon className="w-3.5 h-3.5 text-amber-300 shrink-0" />
                      <span>Nghe MP3 &amp; Soi tranh Part 1 ({part1VisionEligibleCount})</span>
                    </button>
                  )}

                  <button
                    type="button"
                    disabled={aiSingleBusy || scopedEligibleAiCount === 0}
                    onClick={onRunAiSyncAll}
                    className="inline-flex items-center justify-center gap-2 px-4 py-2 rounded-xl bg-white hover:bg-amber-50 text-indigo-950 text-xs font-extrabold shadow-md shadow-slate-950/20 transition cursor-pointer disabled:opacity-50"
                    title="Bấm 1 lần để xử lý nhanh: chuẩn hóa 100 câu trên server + tự nghe MP3 & xem ảnh Part 1 + tự ghép ảnh bị tráo + chốt đáp án đúng"
                  >
                    <Sparkles className="w-4 h-4 text-violet-600 shrink-0" />
                    <span>
                      AI Test Khớp &amp; Soạn ({scopedEligibleAiCount} câu)
                    </span>
                  </button>
                </>
              )}
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-3 text-[10px] text-indigo-100">
            <label className="inline-flex items-center gap-1.5 cursor-pointer select-none">
              <input
                type="checkbox"
                checked={aiForceRetranscribeAudio}
                onChange={(e) => onToggleForceRetranscribe(e.target.checked)}
                className="rounded border-indigo-300 text-amber-400"
              />
              <span className="font-semibold">
                Ép Whisper nghe lại toàn bộ 100% file MP3 trên trình duyệt (chỉ tích khi muốn AI chép lại từ đầu từng câu; mặc định tắt để chạy cực nhẹ trong 2–4 giây)
              </span>
            </label>
          </div>
        </div>
      </div>

      {(aiBusy || aiStatusText) && (
        <div
          className={`px-3.5 py-2.5 rounded-xl text-xs font-bold border flex items-center gap-2 ${
            aiBusy
              ? "bg-violet-100/90 text-violet-950 border-violet-300"
              : "bg-indigo-50 text-indigo-900 border-indigo-200"
          }`}
        >
          {aiBusy ? (
            <Loader2 className="w-4 h-4 animate-spin text-violet-700 shrink-0" />
          ) : (
            <Sparkles className="w-4 h-4 text-indigo-600 shrink-0" />
          )}
          <span className="min-w-0 flex-1">{aiStatusText}</span>
        </div>
      )}

      {auditSummary && auditSummary.totalTested > 0 && (
        <div className="flex flex-wrap items-center justify-between gap-2 px-3 py-2 rounded-xl bg-white border border-indigo-200/90 text-[11px] shadow-2xs">
          <div className="flex flex-wrap items-center gap-2">
            <span className="inline-flex items-center gap-1 font-extrabold text-indigo-900">
              <CheckCircle2 className="w-3.5 h-3.5 text-emerald-600" />
              Kết quả AI Test Khớp ({auditSummary.totalTested} câu):
            </span>
            <span className="px-2 py-0.5 rounded-md bg-indigo-50 text-indigo-800 font-bold border border-indigo-100">
              🎙️ Âm thanh: {auditSummary.audioMatchedCount}/{auditSummary.totalTested}
            </span>
            <span className="px-2 py-0.5 rounded-md bg-sky-50 text-sky-800 font-bold border border-sky-100">
              🖼️ Hình ảnh: {auditSummary.imageMatchedCount}/{auditSummary.imageExpectedCount}
            </span>
            <span className="px-2 py-0.5 rounded-md bg-violet-50 text-violet-800 font-bold border border-violet-100">
              📝 Nội dung &amp; Dịch: {auditSummary.contentMatchedCount}/{auditSummary.totalTested}
            </span>
            <span className="px-2 py-0.5 rounded-md bg-emerald-50 text-emerald-800 font-bold border border-emerald-100">
              ✅ Đáp án: {auditSummary.answerVerifiedCount}/{auditSummary.totalTested}
            </span>
          </div>
          {onToggleOnlyShowAuditIssues && auditSummary.issueCount > 0 && (
            <button
              type="button"
              onClick={onToggleOnlyShowAuditIssues}
              className={`px-2.5 py-1 rounded-lg text-[11px] font-extrabold border transition cursor-pointer ${
                onlyShowAuditIssues
                  ? "bg-rose-600 text-white border-rose-700"
                  : "bg-rose-50 hover:bg-rose-100 text-rose-700 border-rose-200"
              }`}
            >
              {onlyShowAuditIssues
                ? `Đang lọc ${auditSummary.issueCount} câu cần kiểm tra (Bấm để hiện tất cả)`
                : `⚠️ Lọc ${auditSummary.issueCount} câu lệch / cần sửa`}
            </button>
          )}
        </div>
      )}

      {hasMediaWarnings && (
        <div className="flex flex-wrap items-center gap-1.5 text-[11px]">
          {missingAudioCount > 0 && (
            <span className="px-2 py-1 rounded-lg bg-amber-100 text-amber-800 font-bold">
              ⚠️ {missingAudioCount} câu thiếu Audio
            </span>
          )}
          {brokenAudioCount > 0 && (
            <span className="px-2 py-1 rounded-lg bg-rose-100 text-rose-700 font-bold">
              ❌ {brokenAudioCount} link Audio lỗi
            </span>
          )}
          {missingPart1ImageCount > 0 && (
            <span className="px-2 py-1 rounded-lg bg-amber-100 text-amber-800 font-bold">
              ⚠️ {missingPart1ImageCount} câu Part 1 thiếu ảnh
            </span>
          )}
          {brokenImageCount > 0 && (
            <span className="px-2 py-1 rounded-lg bg-rose-100 text-rose-700 font-bold">
              ❌ {brokenImageCount} link Ảnh lỗi
            </span>
          )}
        </div>
      )}
    </div>
  );
});

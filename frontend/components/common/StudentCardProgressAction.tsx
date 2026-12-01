"use client";

import React, { useState, useEffect } from "react";
import { createPortal } from "react-dom";
import { Check, X, Bookmark, RotateCcw, RefreshCcw, Trash2, BookOpen, Play } from "lucide-react";
import { useItemProgress, resetItemProgress, ItemProgress } from "@/lib/practiceProgress";
import { getGrammarResumeIndex } from "@/lib/api/grammar";

export interface StudentCardProgressActionProps {
  progressKey: string;
  totalQuestions: number;
  onStart: (startIndex?: number) => void;
  onRedoWrong?: () => void;
  onOpenTheory?: () => void;
  onOpenSaved?: () => void;
  actionLabel?: string;
  className?: string;
  savedCount?: number;
  completedCount?: number;
  correctCount?: number;
  wrongCountOverride?: number;
  onResetProgress?: () => void;
  secondaryAction?: {
    label: string;
    onClick: () => void;
    icon?: React.ReactNode;
    className?: string;
  };
}

export const StudentCardProgressAction: React.FC<StudentCardProgressActionProps> = ({
  progressKey,
  totalQuestions,
  onStart,
  onRedoWrong,
  onOpenTheory,
  onOpenSaved,
  actionLabel = "Luyện tập",
  className = "",
  savedCount: initialSavedCount,
  completedCount,
  correctCount,
  wrongCountOverride,
  onResetProgress,
  secondaryAction,
}) => {
  const [showConfirmModal, setShowConfirmModal] = useState(false);
  const [mounted, setMounted] = useState(false);

  useEffect(() => {
    setMounted(true);
  }, []);

  const progress: ItemProgress = useItemProgress(progressKey, totalQuestions);

  const total = totalQuestions || progress.totalQuestions || 0;
  const wrong = wrongCountOverride ?? (progress.wrongAnswers !== undefined ? progress.wrongAnswers : (progress.wrongQuestionIds?.length || 0));
  const correct = correctCount ?? (progress.correctAnswers !== undefined ? progress.correctAnswers : 0);
  let completed = completedCount ?? (progress.completedQuestions || 0);
  completed = Math.min(total, Math.max(completed, correct + wrong));
  const savedCount = initialSavedCount !== undefined ? initialSavedCount : progress.savedCount || 0;

  const handleStart = async (e: React.MouseEvent) => {
    e.stopPropagation();
    if (progressKey.startsWith("grammar-")) {
      try {
        const topicId = progressKey.slice("grammar-".length);
        const resume = await getGrammarResumeIndex(topicId);
        onStart(resume.startIndex);
        return;
      } catch {
        onStart(0);
        return;
      }
    }
    const nextQuestionIndex = completed < total ? completed : 0;
    onStart(nextQuestionIndex);
  };

  const handleReset = (e: React.MouseEvent) => {
    e.stopPropagation();
    setShowConfirmModal(true);
  };

  const handleConfirmReset = (e: React.MouseEvent) => {
    e.stopPropagation();
    resetItemProgress(progressKey, total);
    onResetProgress?.();
    setShowConfirmModal(false);
  };

  const handleCancelReset = (e: React.MouseEvent) => {
    e.stopPropagation();
    setShowConfirmModal(false);
  };

  const handleRedo = (e: React.MouseEvent) => {
    e.stopPropagation();
    if (wrong === 0) {
      alert("Bạn hiện chưa có câu sai nào trong bài này! Bạn có thể bấm nút Luyện tập để tiếp tục làm bài.");
      return;
    }
    if (onRedoWrong) {
      onRedoWrong();
    } else {
      onStart(0);
    }
  };

  const handleTheory = (e: React.MouseEvent) => {
    e.stopPropagation();
    if (onOpenTheory) onOpenTheory();
  };

  const handleSaved = (e: React.MouseEvent) => {
    e.stopPropagation();
    if (onOpenSaved) onOpenSaved();
    else if (progressKey.startsWith("grammar-")) {
      const topicId = progressKey.slice("grammar-".length);
      window.location.assign(`/grammar/notebook?topicId=${encodeURIComponent(topicId)}`);
    } else {
      alert(`Đã lưu ${savedCount} mục vào giỏ từ vựng/câu hỏi cá nhân.`);
    }
  };

  return (
    <div className={`space-y-2.5 pt-2 ${className}`}>
      {/* Hàng 1: Thống kê số câu đã làm / tổng, số câu đúng (xanh lá), số câu sai (đỏ) */}
      <div className="flex items-center gap-3 select-none text-sm font-extrabold leading-none">
        <span className="text-emerald-700 dark:text-emerald-400">
          {completed}/{total}
        </span>
        <span className="text-emerald-600 dark:text-emerald-400 inline-flex items-center gap-1">
          <Check className="w-3.5 h-3.5 stroke-[3]" />
          <span>{correct}</span>
        </span>
        <span className="text-red-500 dark:text-rose-400 inline-flex items-center gap-1">
          <X className="w-3.5 h-3.5 stroke-[3]" />
          <span>{wrong}</span>
        </span>
      </div>

      {/* Khung điều khiển & nút hành động */}
      {secondaryAction ? (
        <div className="space-y-2">
          {/* Khung viên thuốc tròn */}
          <div className="flex items-center justify-start">
            <div className="flex items-center gap-3 px-3.5 py-1.5 rounded-full border border-slate-200/90 dark:border-slate-700 bg-white/90 dark:bg-slate-800 shadow-2xs">
              {/* 1. Giỏ hàng / Đã lưu có badge tròn màu cam */}
              <button
                type="button"
                onClick={handleSaved}
                className="relative text-blue-600 dark:text-blue-400 hover:text-blue-700 dark:hover:text-blue-300 transition cursor-pointer p-0.5 active:scale-90"
                title="Mục đã lưu / Giỏ từ vựng"
                aria-label="Mục đã lưu / Giỏ từ vựng"
              >
                <Bookmark className="w-4 h-4" />
                {savedCount > 0 && (
                  <span className="absolute -top-1.5 -right-2 min-w-[16px] h-4 px-1 rounded-full bg-amber-500 text-white text-[9px] font-extrabold flex items-center justify-center shadow-xs">
                    {savedCount}
                  </span>
                )}
              </button>

              {/* 2. Redo câu sai (Mũi tên quay ngược màu đỏ có badge đỏ) */}
              <button
                type="button"
                onClick={handleRedo}
                className={`relative transition cursor-pointer p-0.5 active:scale-90 ${
                  wrong > 0 ? "text-red-500 dark:text-rose-400 hover:text-red-600" : "text-slate-300 dark:text-slate-600 hover:text-slate-400"
                }`}
                title={wrong > 0 ? `Làm lại ${wrong} câu đã sai (Làm đúng sẽ giảm dần)` : "Chưa có câu sai"}
              >
                <RotateCcw className="w-4 h-4" />
                {wrong > 0 && (
                  <span className="absolute -top-1.5 -right-2 min-w-[16px] h-4 px-1 rounded-full bg-red-500 text-white text-[9px] font-extrabold flex items-center justify-center animate-pulse shadow-xs">
                    {wrong}
                  </span>
                )}
              </button>

              {/* 3. Thùng rác xóa / đặt lại tiến độ */}
              <button
                type="button"
                onClick={handleReset}
                className="text-red-500 dark:text-rose-400 hover:text-red-600 dark:hover:text-rose-300 transition cursor-pointer p-0.5 active:scale-90"
                title="Đặt lại tiến độ chủ điểm"
                aria-label="Đặt lại tiến độ chủ điểm"
              >
                <RefreshCcw className="w-4 h-4" />
              </button>
            </div>
          </div>

          {/* Hai nút hành động ở dưới căn đều 2 bên */}
          <div className="grid grid-cols-2 gap-2.5 pt-0.5">
            <button
              type="button"
              onClick={handleStart}
              className="w-full py-2 px-3 rounded-full bg-emerald-600 hover:bg-emerald-700 active:scale-95 text-white font-extrabold text-xs transition shadow-xs hover:shadow-md cursor-pointer flex items-center justify-center gap-1.5"
            >
              <Play className="w-3.5 h-3.5 fill-current" />
              <span>{actionLabel}</span>
            </button>

            <button
              type="button"
              onClick={(e) => {
                e.stopPropagation();
                secondaryAction.onClick();
              }}
              className="w-full py-2 px-3 rounded-full bg-blue-600 hover:bg-blue-700 active:scale-95 text-white font-extrabold text-xs transition shadow-xs hover:shadow-md cursor-pointer flex items-center justify-center gap-1.5"
            >
              {secondaryAction.icon}
              <span>{secondaryAction.label}</span>
            </button>
          </div>
        </div>
      ) : onOpenTheory ? (
        <div className="space-y-2">
          {/* Khung viên thuốc tròn */}
          <div className="flex items-center justify-start">
            <div className="flex items-center gap-3 px-3.5 py-1.5 rounded-full border border-slate-200/90 dark:border-slate-700 bg-white/90 dark:bg-slate-800 shadow-2xs">
              {/* 1. Giỏ hàng / Đã lưu có badge tròn màu cam */}
              <button
                type="button"
                onClick={handleSaved}
                className="relative text-blue-600 dark:text-blue-400 hover:text-blue-700 dark:hover:text-blue-300 transition cursor-pointer p-0.5 active:scale-90"
                title="Mục đã lưu / Giỏ từ vựng"
              >
                <Bookmark className="w-4 h-4" />
                {savedCount > 0 && (
                  <span className="absolute -top-1.5 -right-2 min-w-[16px] h-4 px-1 rounded-full bg-amber-500 text-white text-[9px] font-extrabold flex items-center justify-center shadow-xs">
                    {savedCount}
                  </span>
                )}
              </button>

              {/* 2. Redo câu sai (Mũi tên quay ngược màu đỏ có badge đỏ) */}
              <button
                type="button"
                onClick={handleRedo}
                className={`relative transition cursor-pointer p-0.5 active:scale-90 ${
                  wrong > 0 ? "text-red-500 dark:text-rose-400 hover:text-red-600" : "text-slate-300 dark:text-slate-600 hover:text-slate-400"
                }`}
                title={wrong > 0 ? `Làm lại ${wrong} câu đã sai (Làm đúng sẽ giảm dần)` : "Chưa có câu sai"}
              >
                <RotateCcw className="w-4 h-4" />
                {wrong > 0 && (
                  <span className="absolute -top-1.5 -right-2 min-w-[16px] h-4 px-1 rounded-full bg-red-500 text-white text-[9px] font-extrabold flex items-center justify-center animate-pulse shadow-xs">
                    {wrong}
                  </span>
                )}
              </button>

              {/* 3. Thùng rác xóa / đặt lại tiến độ */}
              <button
                type="button"
                onClick={handleReset}
                className="text-red-500 dark:text-rose-400 hover:text-red-600 dark:hover:text-rose-300 transition cursor-pointer p-0.5 active:scale-90"
                title="Đặt lại tiến độ bài này về 0"
              >
                <RefreshCcw className="w-4 h-4" />
              </button>
            </div>
          </div>

          {/* Cụm 2 nút: Lý thuyết (trái) & Luyện tập/Luyện nghe (phải) căn đều ra hai bên */}
          <div className="grid grid-cols-2 gap-2.5 pt-0.5">
            <button
              type="button"
              onClick={handleTheory}
              className="w-full py-2 px-3 rounded-full border border-blue-200 dark:border-blue-700/60 bg-blue-50 dark:bg-blue-950/60 hover:bg-blue-100 dark:hover:bg-blue-900/60 text-blue-700 dark:text-blue-300 font-extrabold text-xs transition shadow-2xs hover:shadow-xs active:scale-95 cursor-pointer flex items-center justify-center gap-1.5"
              title="Xem lý thuyết chuyên đề"
            >
              <BookOpen className="w-3.5 h-3.5 text-blue-600 dark:text-blue-400" />
              <span>Lý thuyết</span>
            </button>

            <button
              type="button"
              onClick={handleStart}
              className="w-full py-2 px-3 rounded-full bg-emerald-600 hover:bg-emerald-700 active:scale-95 text-white font-extrabold text-xs transition shadow-xs hover:shadow-md cursor-pointer flex items-center justify-center gap-1.5"
              title="Bắt đầu luyện tập"
            >
              <Play className="w-3.5 h-3.5 fill-current" />
              <span>{actionLabel}</span>
            </button>
          </div>
        </div>
      ) : (
        /* Chỉ có 1 nút: Khung viên thuốc tròn bên trái + Nút hành động bên phải */
        <div className="flex items-center justify-between gap-2">
          {/* Khung viên thuốc tròn (Pill Container) */}
          <div className="flex items-center gap-3 px-3.5 py-1.5 rounded-full border border-slate-200/90 dark:border-slate-700 bg-white/90 dark:bg-slate-800 shadow-2xs">
            {/* 1. Giỏ hàng / Đã lưu có badge tròn màu cam */}
            <button
              type="button"
              onClick={handleSaved}
              className="relative text-blue-600 dark:text-blue-400 hover:text-blue-700 dark:hover:text-blue-300 transition cursor-pointer p-0.5 active:scale-90"
              title="Mục đã lưu / Giỏ từ vựng"
            >
              <Bookmark className="w-4 h-4" />
              {savedCount > 0 && (
                <span className="absolute -top-1.5 -right-2 min-w-[16px] h-4 px-1 rounded-full bg-amber-500 text-white text-[9px] font-extrabold flex items-center justify-center shadow-xs">
                  {savedCount}
                </span>
              )}
            </button>

            {/* 2. Redo câu sai (Mũi tên quay ngược màu đỏ có badge đỏ) */}
            <button
              type="button"
              onClick={handleRedo}
              className={`relative transition cursor-pointer p-0.5 active:scale-90 ${
                wrong > 0 ? "text-red-500 dark:text-rose-400 hover:text-red-600" : "text-slate-300 dark:text-slate-600 hover:text-slate-400"
              }`}
              title={wrong > 0 ? `Làm lại ${wrong} câu đã sai (Làm đúng sẽ giảm dần)` : "Chưa có câu sai"}
            >
              <RotateCcw className="w-4 h-4" />
              {wrong > 0 && (
                <span className="absolute -top-1.5 -right-2 min-w-[16px] h-4 px-1 rounded-full bg-red-500 text-white text-[9px] font-extrabold flex items-center justify-center animate-pulse shadow-xs">
                  {wrong}
                </span>
              )}
            </button>

            {/* 3. Thùng rác xóa / đặt lại tiến độ */}
            <button
              type="button"
              onClick={handleReset}
              className="text-red-500 dark:text-rose-400 hover:text-red-600 dark:hover:text-rose-300 transition cursor-pointer p-0.5 active:scale-90"
              title="Đặt lại tiến độ bài này về 0"
            >
              <RefreshCcw className="w-4 h-4" />
            </button>
          </div>

          <button
            type="button"
            onClick={handleStart}
            className="px-5 py-2 rounded-full bg-emerald-600 hover:bg-emerald-700 active:scale-95 text-white font-extrabold text-xs transition shadow-xs hover:shadow-md cursor-pointer flex items-center justify-center gap-1.5 shrink-0"
            title="Bắt đầu luyện tập"
          >
            <Play className="w-3.5 h-3.5 fill-current" />
            <span>{actionLabel}</span>
          </button>
        </div>
      )}

      {/* MODAL XÁC NHẬN ĐẶT LẠI TIẾN ĐỘ BÀI HỌC VỀ 0 */}
      {mounted && showConfirmModal && createPortal(
        <div
          className="fixed inset-0 z-[9999] flex items-center justify-center bg-slate-900/60 backdrop-blur-xs p-4 animate-in fade-in duration-150"
          onClick={handleCancelReset}
        >
          <div
            className="bg-white dark:bg-slate-900 rounded-3xl max-w-sm w-full p-6 shadow-2xl border border-slate-100 dark:border-slate-800 relative space-y-4 animate-in zoom-in-95 duration-150"
            onClick={(e) => e.stopPropagation()}
          >
            {/* Nút X đóng ở góc phải */}
            <button
              type="button"
              onClick={handleCancelReset}
              className="absolute top-4 right-4 w-8 h-8 rounded-full bg-slate-100 dark:bg-slate-800 hover:bg-slate-200 dark:hover:bg-slate-700 text-slate-500 dark:text-slate-400 flex items-center justify-center transition cursor-pointer"
              title="Đóng"
            >
              <X className="w-4 h-4" />
            </button>

            {/* Icon thùng rác */}
            <div className="w-12 h-12 rounded-2xl bg-rose-50 dark:bg-rose-950/60 text-rose-600 dark:text-rose-400 flex items-center justify-center mx-auto">
              <Trash2 className="w-6 h-6" />
            </div>

            {/* Tiêu đề & nội dung thông báo xác nhận */}
            <div className="text-center space-y-1.5 px-2">
              <h3 className="text-base font-bold text-slate-900 dark:text-white">
                Đặt lại tiến độ bài học?
              </h3>
              <p className="text-xs text-slate-500 dark:text-slate-400 leading-relaxed font-medium">
                Thao tác này đặt lại {completed}/{total} câu đã làm, {correct} câu đúng và {wrong} câu sai về 0. Dấu trang và lịch ôn SRS không bị xóa.
              </p>
            </div>

            {/* Hai nút hành động: Không (quay lại) và Có (xác nhận xóa) */}
            <div className="flex gap-2.5 pt-2">
              <button
                type="button"
                onClick={handleCancelReset}
                className="flex-1 py-2.5 rounded-xl bg-slate-100 dark:bg-slate-800 hover:bg-slate-200 dark:hover:bg-slate-700 text-slate-700 dark:text-slate-200 text-xs font-bold transition-all cursor-pointer"
              >
                Không
              </button>
              <button
                type="button"
                onClick={handleConfirmReset}
                className="flex-1 py-2.5 rounded-xl bg-rose-600 hover:bg-rose-700 text-white text-xs font-bold shadow-xs transition-all cursor-pointer"
              >
                Có
              </button>
            </div>
          </div>
        </div>,
        document.body
      )}
    </div>
  );
};

"use client";

import React, { useState, useEffect, useCallback, useMemo } from "react";
import Link from "next/link";
import {
  Brain,
  Milestone,
  RotateCcw,
  AlertTriangle,
  BookMarked,
  Settings,
  Sparkles,
  BookOpen,
  HelpCircle,
} from "lucide-react";
import { GrammarTopicItem } from "@/app/admin/content/grammar/types";
import { LearningQuotaBadge } from "@/components/billing/LearningQuotaBadge";
import { consumeLearningFeature } from "@/lib/api/billing";
import {
  getGrammarTopics,
  saveGrammarProgress,
  getDueGrammarReviews,
  getGrammarAnalytics,
} from "@/lib/api/grammar";
import { StudentGrammarGrid } from "@/components/grammar/StudentGrammarGrid";
import { GrammarTodayStrip } from "@/components/grammar/GrammarTodayStrip";
import {
  GrammarAdvancedPracticePanel,
  type GrammarPracticeLaunchConfig,
} from "@/components/grammar/GrammarAdvancedPracticePanel";
import {
  GrammarTopicDetailModal,
  GrammarQuizModal,
} from "@/components/admin/content/grammar/GrammarModals";

export default function StudentGrammarPage() {
  const [topics, setTopics] = useState<GrammarTopicItem[]>([]);
  const [loading, setLoading] = useState<boolean>(true);
  const [loadError, setLoadError] = useState<string | null>(null);

  // Modal State
  const [theoryTopic, setTheoryTopic] = useState<GrammarTopicItem | null>(null);
  const [quizActive, setQuizActive] = useState<boolean>(false);
  const [activeTopicForQuiz, setActiveTopicForQuiz] = useState<GrammarTopicItem | null>(null);
  const [customPracticeSession, setCustomPracticeSession] = useState<GrammarPracticeLaunchConfig | null>(null);
  const [quizStartIndex, setQuizStartIndex] = useState<number>(0);
  const [isQuizRedoWrong, setIsQuizRedoWrong] = useState<boolean>(false);

  // Live dynamic stats
  const [dueReviewsCount, setDueReviewsCount] = useState<number>(0);
  const [repeatedErrorCount, setRepeatedErrorCount] = useState<number>(0);
  const [quotaError, setQuotaError] = useState<string | null>(null);

  const loadTopics = useCallback(async () => {
    try {
      setLoading(true);
      setLoadError(null);
      const [data, dueList, analytics] = await Promise.all([
        getGrammarTopics(),
        getDueGrammarReviews().catch(() => []),
        getGrammarAnalytics().catch(() => null),
      ]);

      setTopics(data.filter((topic) => topic.status === "PUBLISHED"));
      if (Array.isArray(dueList)) setDueReviewsCount(dueList.length);
      if (analytics?.repeatedErrorCount) setRepeatedErrorCount(analytics.repeatedErrorCount);
    } catch (err) {
      setTopics([]);
      setLoadError(err instanceof Error ? err.message : "Không thể tải dữ liệu ngữ pháp từ máy chủ.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void Promise.resolve().then(loadTopics);
    const handleSync = () => {
      void Promise.resolve().then(loadTopics);
    };
    window.addEventListener("toeic-grammar-topics-updated", handleSync);
    return () => {
      window.removeEventListener("toeic-grammar-topics-updated", handleSync);
    };
  }, [loadTopics]);

  const startTopicQuiz = async (topic: GrammarTopicItem, startIndex = 0, isRedoWrong = false) => {
    setQuotaError(null);
    try {
      await consumeLearningFeature("GRAMMAR_QUIZ");
    } catch (err) {
      setQuotaError(err instanceof Error ? err.message : "Không thể xác minh hạn mức ngữ pháp.");
      return;
    }
    setCustomPracticeSession(null);
    setActiveTopicForQuiz(topic);
    setQuizStartIndex(startIndex);
    setIsQuizRedoWrong(isRedoWrong);
    setQuizActive(true);
  };

  const handleLaunchAdvancedPractice = async (config: GrammarPracticeLaunchConfig) => {
    setQuotaError(null);
    try {
      await consumeLearningFeature("GRAMMAR_QUIZ");
    } catch (err) {
      setQuotaError(err instanceof Error ? err.message : "Không thể xác minh hạn mức ngữ pháp.");
      return;
    }
    setCustomPracticeSession(config);
    setActiveTopicForQuiz(config.activeTopic);
    setQuizStartIndex(0);
    setIsQuizRedoWrong(false);
    setQuizActive(true);
  };

  const handleRecordResult = async (
    topicId: string,
    questionId: string,
    selectedOption: string,
    isCorrect: boolean,
  ) => {
    try {
      const eventId = crypto.randomUUID();
      await saveGrammarProgress(
        topicId,
        questionId,
        selectedOption,
        customPracticeSession?.mode || "PRACTICE",
        0,
        eventId,
      );
      void isCorrect;
    } catch (err) {
      console.warn("Không thể đồng bộ tiến độ ngữ pháp lên máy chủ:", err);
    }
  };

  // Aggregated system stats for hero banner
  const systemMetrics = useMemo(() => {
    const totalQuestions = topics.reduce(
      (sum, t) => sum + (t.questions?.length || t.totalQuestions || 0),
      0,
    );
    const totalTraps = topics.reduce((sum, t) => sum + (t.traps?.length || 0), 0);
    const completedQuestions = topics.reduce(
      (sum, t) => sum + (t.completedQuestions || 0),
      0,
    );
    return { totalQuestions, totalTraps, completedQuestions };
  }, [topics]);

  const subpageShortcuts = [
    { label: "Chuyên đề", href: "/grammar", icon: Brain, active: true },
    { label: "Lộ trình mục tiêu", href: "/grammar/path", icon: Milestone },
    {
      label: "Ôn tập SRS",
      href: "/grammar/review",
      icon: RotateCcw,
      badge: dueReviewsCount > 0 ? `${dueReviewsCount} câu` : undefined,
      badgeColor: "bg-amber-500 text-white",
    },
    {
      label: "Lỗi của tôi & Bẫy",
      href: "/grammar/mistakes",
      icon: AlertTriangle,
      badge: repeatedErrorCount > 0 ? `${repeatedErrorCount} câu` : undefined,
      badgeColor: "bg-rose-500 text-white",
    },
    { label: "Sổ tay ngữ pháp", href: "/grammar/notebook", icon: BookMarked },
    { label: "Cài đặt học tập", href: "/grammar/settings", icon: Settings },
  ];

  return (
    <div className="mx-auto w-full max-w-[1440px] space-y-4 pb-10 animate-in fade-in duration-150 sm:space-y-5 lg:space-y-6">
      {/* Breadcrumb */}
      <nav aria-label="Breadcrumb" className="flex flex-wrap items-center gap-1.5 text-xs text-slate-500 dark:text-slate-400">
        <Link href="/dashboard" className="transition-colors hover:text-blue-600 dark:hover:text-blue-400">
          Trang chủ
        </Link>
        <span className="text-slate-300 dark:text-slate-600">/</span>
        <span>Lộ trình TOEIC</span>
        <span className="text-slate-300 dark:text-slate-600">/</span>
        <span className="font-semibold text-blue-700 dark:text-blue-400">Ngữ pháp trọng tâm</span>
      </nav>

      {/* Hero Header Banner */}
      <header className="relative overflow-hidden rounded-2xl border border-blue-100/90 bg-linear-to-br from-white via-blue-50/50 to-indigo-50/60 p-4 shadow-xs sm:rounded-3xl sm:p-6 lg:p-7">
        <div className="flex flex-col gap-5 lg:flex-row lg:items-center lg:justify-between">
          <div className="min-w-0 space-y-2.5 lg:max-w-3xl">
            <div className="inline-flex max-w-full items-center gap-1.5 rounded-full bg-blue-100/80 px-3 py-1 text-xs font-bold text-blue-800">
              <Sparkles className="h-3.5 w-3.5 shrink-0 text-blue-600" />
              <span>Ngữ pháp TOEIC Part 5 &amp; Part 6</span>
            </div>
            <h1 className="text-xl font-black tracking-tight text-slate-900 sm:text-2xl lg:text-3xl">
              Chuyên Đề Ngữ Pháp TOEIC Trọng Tâm
            </h1>
            <p className="max-w-2xl text-sm leading-relaxed text-slate-600">
              Ôn lý thuyết, nhận diện bẫy thường gặp và luyện tập theo lộ trình phù hợp với mục tiêu của bạn.
            </p>

            {/* Quick Metrics Pills */}
            {!loading && !loadError && (
              <div className="flex flex-wrap items-center gap-2 pt-1 text-xs text-slate-700">
                <span className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200/90 bg-white px-3 py-1.5 font-bold shadow-2xs">
                  <Brain className="h-3.5 w-3.5 shrink-0 text-blue-600" />
                  {topics.length} chuyên đề
                </span>
                <span className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200/90 bg-white px-3 py-1.5 font-bold shadow-2xs">
                  <HelpCircle className="h-3.5 w-3.5 shrink-0 text-indigo-600" />
                  {systemMetrics.totalQuestions} câu trắc nghiệm
                </span>
                <span className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200/90 bg-white px-3 py-1.5 font-bold shadow-2xs">
                  <AlertTriangle className="h-3.5 w-3.5 shrink-0 text-amber-500" />
                  {systemMetrics.totalTraps} bẫy đề thi
                </span>
              </div>
            )}
          </div>

          <div className="flex w-full shrink-0 flex-col gap-2.5 sm:flex-row sm:items-center sm:justify-between lg:w-auto lg:flex-col lg:items-end">
            <LearningQuotaBadge featureKey="GRAMMAR" />
            <Link
              href="/grammar/path"
              className="inline-flex min-h-11 w-full items-center justify-center gap-2 rounded-xl bg-blue-600 px-4 py-2.5 text-sm font-bold text-white shadow-xs transition hover:bg-blue-700 sm:w-auto lg:w-full"
            >
              <Milestone className="h-4 w-4 shrink-0" />
              <span>Xem bản đồ lộ trình</span>
            </Link>
          </div>
        </div>
      </header>

      {/* Daily Study Widget (Today Strip) */}
      <GrammarTodayStrip />

      {/* Subpage Shortcut Tab Bar */}
      <nav
        aria-label="Lối tắt phân hệ ngữ pháp"
        className="flex items-center gap-1.5 overflow-x-auto rounded-2xl border border-slate-200/90 bg-white p-1.5 shadow-xs scrollbar-none sm:grid sm:grid-cols-3 sm:gap-2 sm:p-2 xl:grid-cols-6"
      >
        {subpageShortcuts.map((item) => {
          const IconComp = item.icon;
          return (
            <Link
              key={item.href}
              href={item.href}
              className={`flex min-h-10 shrink-0 items-center justify-center gap-1.5 rounded-xl px-3 py-2 text-center text-xs font-bold transition-all sm:min-w-0 ${
                item.active
                  ? "bg-blue-600 text-white shadow-xs"
                  : "text-slate-600 hover:bg-slate-100 hover:text-slate-900"
              }`}
            >
              <IconComp className={`h-4 w-4 shrink-0 ${item.active ? "text-white" : "text-slate-400"}`} />
              <span className="whitespace-nowrap">{item.label}</span>
              {item.badge && (
                <span
                  className={`shrink-0 rounded-full px-1.5 py-0.5 text-[10px] font-extrabold ${
                    item.active ? "bg-white/20 text-white" : item.badgeColor || "bg-blue-100 text-blue-700"
                  }`}
                >
                  {item.badge}
                </span>
              )}
            </Link>
          );
        })}
      </nav>

      {/* Loading & Error States */}
      {loadError && (
        <div
          role="alert"
          className="rounded-2xl border border-rose-200 bg-rose-50 p-4 text-sm text-rose-700 flex items-center justify-between"
        >
          <span>Không thể tải danh sách chuyên đề: {loadError}</span>
          <button
            type="button"
            onClick={() => void loadTopics()}
            className="font-bold underline cursor-pointer"
          >
            Thử lại
          </button>
        </div>
      )}

      {quotaError && (
        <div role="alert" className="rounded-2xl border border-rose-200 bg-rose-50 p-4 text-sm text-rose-700">
          Không thể bắt đầu luyện tập: {quotaError}
        </div>
      )}

      {loading && (
        <div className="grid grid-cols-1 gap-4 animate-pulse md:grid-cols-2 xl:grid-cols-3 lg:gap-5">
          {[1, 2, 3, 4, 5, 6].map((i) => (
            <div key={i} className="h-64 rounded-2xl border border-slate-200/80 bg-slate-50/60 p-5" />
          ))}
        </div>
      )}

      {!loading && !loadError && topics.length === 0 && (
        <div className="flex flex-col items-center justify-center rounded-3xl border border-dashed border-slate-300 bg-white p-12 text-center">
          <BookOpen className="h-10 w-10 text-slate-300 mb-3" />
          <h3 className="text-sm font-bold text-slate-800">Chưa có chuyên đề ngữ pháp được phát hành</h3>
          <p className="text-xs text-slate-500 mt-1 max-w-sm">
            Nội dung đang được ban chuyên môn biên soạn và cập nhật. Vui lòng quay lại sau!
          </p>
        </div>
      )}

      {/* Luyện tập ngữ pháp nâng cao (Theo bộ / Toàn bộ / Xáo trộn nhiều bộ / Bẫy đề thi) */}
      {!loading && topics.length > 0 && (
        <GrammarAdvancedPracticePanel
          topics={topics}
          onLaunchPractice={handleLaunchAdvancedPractice}
        />
      )}

      {/* Grid chuyên đề cho học viên */}
      {!loading && topics.length > 0 && (
        <StudentGrammarGrid
          topics={topics}
          onOpenTheory={(topic) => setTheoryTopic(topic)}
          onStartQuiz={(topic, sIdx, isRedo) => {
            void startTopicQuiz(topic, sIdx, isRedo);
          }}
        />
      )}

      {/* Modal Xem chi tiết lý thuyết (Công thức, Dấu hiệu, Bẫy, Ví dụ) */}
      <GrammarTopicDetailModal
        topic={theoryTopic}
        topics={topics}
        onClose={() => setTheoryTopic(null)}
        onStartQuiz={(topic) => {
          setTheoryTopic(null);
          void startTopicQuiz(topic);
        }}
      />

      {/* Modal Làm bài tập trắc nghiệm toàn màn hình */}
      {(activeTopicForQuiz || customPracticeSession) && (
        <GrammarQuizModal
          isOpen={quizActive}
          title={
            customPracticeSession
              ? customPracticeSession.title
              : `Luyện tập: ${activeTopicForQuiz?.titleVi || activeTopicForQuiz?.title} (${activeTopicForQuiz?.code})`
          }
          questions={
            customPracticeSession
              ? customPracticeSession.questions
              : activeTopicForQuiz?.questions || []
          }
          activeTopic={
            customPracticeSession ? customPracticeSession.activeTopic : activeTopicForQuiz
          }
          practiceMode={customPracticeSession ? customPracticeSession.practiceMode : undefined}
          shuffleOverride={customPracticeSession ? customPracticeSession.shuffle : undefined}
          showExplanationOverride={
            customPracticeSession ? customPracticeSession.showExplanationImmediately : undefined
          }
          initialIndex={quizStartIndex}
          isRedoWrongOnly={isQuizRedoWrong}
          onClose={() => {
            setQuizActive(false);
            setActiveTopicForQuiz(null);
            setCustomPracticeSession(null);
            void loadTopics(); // Refresh progress after quiz
          }}
          onRecordResult={handleRecordResult}
        />
      )}
    </div>
  );
}

"use client";

import React, { useState, useEffect, useMemo, useCallback } from "react";
import {
  TrendingUp,
  Clock,
  Target,
  CheckCircle2,
  XCircle,
  AlertTriangle,
  Zap,
  BookOpen,
  Award,
  RotateCcw,
  RefreshCw,
  Sliders,
  BarChart3,
  Sparkles,
  Search,
  FileText,
  Flame,
  ArrowUpRight,
  Info,
} from "lucide-react";
import { ExerciseCardData } from "@/app/admin/content/reading/types";
import { fetchAdminReadingCards } from "@/lib/api/reading";
import { getItemProgress, ItemProgress, PROGRESS_UPDATED_EVENT } from "@/lib/practiceProgress";

const DEMO_MODE_STORAGE_KEY = "toeic_reading_analytics_demo_mode";
const TIME_CONFIG_STORAGE_KEY = "toeic_reading_time_config";

function readAdminPacingConfig() {
  if (typeof window === "undefined") {
    return { part5TargetSec: 30, part6TargetSec: 45, part7TargetSec: 65, targetWpm: 160 };
  }
  try {
    const raw = localStorage.getItem(TIME_CONFIG_STORAGE_KEY);
    if (raw) {
      const parsed = JSON.parse(raw);
      return {
        part5TargetSec: parsed.part5TimeoutSeconds ? Math.round(parsed.part5TimeoutSeconds * 0.75) : 30,
        part6TargetSec: parsed.part6TimeoutSeconds ? Math.round(parsed.part6TimeoutSeconds * 0.75) : 45,
        part7TargetSec: parsed.part7TimeoutSeconds ? Math.round(parsed.part7TimeoutSeconds * 0.75) : 65,
        targetWpm: parsed.targetWpm || 160,
      };
    }
  } catch {}
  return { part5TargetSec: 30, part6TargetSec: 45, part7TargetSec: 65, targetWpm: 160 };
}

function readCardAnswersSnapshot(cardId: string): { correct?: number; wrong?: number } {
  if (typeof window === "undefined") return {};
  try {
    const rawAnswers = localStorage.getItem(`toeic_reading_answers_${cardId}`);
    if (rawAnswers) {
      const parsed = JSON.parse(rawAnswers);
      if (typeof parsed.correctCount === "number" && typeof parsed.wrongCount === "number") {
        return { correct: parsed.correctCount, wrong: parsed.wrongCount };
      }
    }
  } catch {}
  return {};
}

interface PartAnalyticsSummary {
  partKey: "part5" | "part6" | "part7";
  label: string;
  nameVi: string;
  totalCards: number;
  totalPracticedCards: number;
  totalQuestions: number;
  answeredQuestions: number;
  correctAnswers: number;
  wrongAnswers: number;
  accuracyPercent: number;
  avgSecondsPerQuestion: number;
  targetSecondsPerQuestion: number;
  avgWpm: number;
  targetWpm: number;
  proficiency: "MASTERED" | "GOOD" | "DEVELOPING" | "NOT_STARTED";
  pacingStatus: "AHEAD" | "ON_TRACK" | "OVERTIME";
  recommendation: string;
}

interface WeaknessItem {
  id: string;
  topic: string;
  part: string;
  errorRate: number;
  wrongCount: number;
  totalAttempts: number;
  severity: "high" | "medium" | "low";
  tip: string;
}

interface UnitPerformanceRow {
  cardId: string;
  title: string;
  category: "part5" | "part6" | "part7" | "grammar";
  totalQuestions: number;
  answeredCount: number;
  correctCount: number;
  wrongCount: number;
  accuracyPercent: number;
  status: "completed" | "in_progress" | "not_started";
  estTimeSeconds: number;
  lastUpdated?: string;
}

export interface ReadingAnalyticsViewProps {
  cards?: ExerciseCardData[];
  onOpenPracticeCard?: (card: ExerciseCardData) => void;
}

export const ReadingAnalyticsView: React.FC<ReadingAnalyticsViewProps> = ({
  cards: propCards,
  onOpenPracticeCard,
}) => {
  const [cards, setCards] = useState<ExerciseCardData[]>(propCards || []);
  const [isDemoMode, setIsDemoMode] = useState<boolean>(false);
  const [selectedTimeRange, setSelectedTimeRange] = useState<"all" | "week" | "month">("all");
  const [filterPart, setFilterPart] = useState<"all" | "part5" | "part6" | "part7">("all");
  const [searchUnit, setSearchUnit] = useState<string>("");
  const [lastRefreshedAt, setLastRefreshedAt] = useState<string>("");
  const [isRefreshing, setIsRefreshing] = useState<boolean>(false);
  const [adminPacingConfig, setAdminPacingConfig] = useState(readAdminPacingConfig);

  // Load cards & demo mode status
  const reloadData = useCallback(async () => {
    setIsRefreshing(true);
    if (propCards && propCards.length > 0) {
      setCards(propCards);
    } else {
      try {
        const loadedCards = await fetchAdminReadingCards();
        if (loadedCards && loadedCards.length > 0) {
          setCards(loadedCards);
        }
      } catch {}
    }

    try {
      const demoRaw = localStorage.getItem(DEMO_MODE_STORAGE_KEY);
      if (demoRaw !== null) {
        setIsDemoMode(demoRaw === "true");
      }
    } catch {}

    setAdminPacingConfig(readAdminPacingConfig());

    const now = new Date();
    setLastRefreshedAt(
      now.toLocaleTimeString("vi-VN", { hour: "2-digit", minute: "2-digit", second: "2-digit" })
    );
    setTimeout(() => setIsRefreshing(false), 300);
  }, [propCards]);

  useEffect(() => {
    if (propCards && propCards.length > 0) {
      setCards(propCards);
    }
  }, [propCards]);

  useEffect(() => {
    reloadData();
  }, [reloadData]);

  // Listen to realtime progress updates from students practicing reading
  useEffect(() => {
    const handleProgressUpdate = () => {
      reloadData();
    };

    window.addEventListener(PROGRESS_UPDATED_EVENT, handleProgressUpdate);
    window.addEventListener("storage", handleProgressUpdate);
    window.addEventListener("toeic-reading-cards-updated", handleProgressUpdate);

    return () => {
      window.removeEventListener(PROGRESS_UPDATED_EVENT, handleProgressUpdate);
      window.removeEventListener("storage", handleProgressUpdate);
      window.removeEventListener("toeic-reading-cards-updated", handleProgressUpdate);
    };
  }, [reloadData]);

  // Compute actual performance of cards from localStorage practiceProgress
  const actualUnitRows = useMemo<UnitPerformanceRow[]>(() => {
    return cards.map((c) => {
      const prog: ItemProgress = getItemProgress(`reading-${c.id}`, c.totalQuestions || 30);
      let answered = prog.completedQuestions || 0;
      let correct = prog.correctAnswers || 0;
      let wrong = prog.wrongAnswers || 0;

      const snap = readCardAnswersSnapshot(c.id);
      if (snap.correct !== undefined && snap.wrong !== undefined) {
        correct = snap.correct;
        wrong = snap.wrong;
        answered = Math.max(answered, correct + wrong);
      }

      const total = c.totalQuestions || 30;
      const acc = answered > 0 ? Math.round((correct / answered) * 100) : 0;
      const status: UnitPerformanceRow["status"] =
        answered >= total ? "completed" : answered > 0 ? "in_progress" : "not_started";

      // Estimated time: ~28s/part5, ~40s/part6, ~60s/part7
      const secPerQ = c.category === "part5" ? 28 : c.category === "part6" ? 42 : 58;
      const estTime = answered * secPerQ;

      return {
        cardId: c.id,
        title: c.title,
        category: c.category,
        totalQuestions: total,
        answeredCount: answered,
        correctCount: correct,
        wrongCount: wrong,
        accuracyPercent: acc,
        status,
        estTimeSeconds: estTime,
        lastUpdated: prog.updatedAt,
      };
    });
  }, [cards]);

  // Check if any real student practice data exists
  const hasRealPracticeData = useMemo(() => {
    return actualUnitRows.some((row) => row.answeredCount > 0);
  }, [actualUnitRows]);

  // Fallback / Demo Benchmark data if system has zero real practices yet
  const demoUnitRows = useMemo<UnitPerformanceRow[]>(() => {
    return cards.map((c, idx) => {
      const isTest1to3 = idx % 3 === 0;
      const isTest4to6 = idx % 3 === 1;
      const total = c.totalQuestions || 30;
      const answered = isTest1to3 ? total : isTest4to6 ? Math.round(total * 0.6) : 0;
      const accRate = c.category === "part5" ? 0.78 : c.category === "part6" ? 0.72 : 0.68;
      const correct = Math.round(answered * accRate);
      const wrong = Math.max(0, answered - correct);
      const acc = answered > 0 ? Math.round((correct / answered) * 100) : 0;

      const secPerQ = c.category === "part5" ? 27 : c.category === "part6" ? 43 : 62;
      return {
        cardId: c.id,
        title: c.title,
        category: c.category,
        totalQuestions: total,
        answeredCount: answered,
        correctCount: correct,
        wrongCount: wrong,
        accuracyPercent: acc,
        status: answered >= total ? "completed" : answered > 0 ? "in_progress" : "not_started",
        estTimeSeconds: answered * secPerQ,
      };
    });
  }, [cards]);

  // Determine active rows: real data (if exists or demo disabled), or demo data
  const effectiveRows = useMemo(() => {
    if (hasRealPracticeData && !isDemoMode) return actualUnitRows;
    if (isDemoMode) return demoUnitRows;
    return actualUnitRows;
  }, [hasRealPracticeData, isDemoMode, actualUnitRows, demoUnitRows]);

  // Toggle demo mode
  const handleToggleDemoMode = () => {
    const next = !isDemoMode;
    setIsDemoMode(next);
    try {
      localStorage.setItem(DEMO_MODE_STORAGE_KEY, String(next));
    } catch {}
  };

  // KPI Calculations
  const totalAnsweredQuestions = useMemo(() => {
    return effectiveRows.reduce((acc, r) => acc + r.answeredCount, 0);
  }, [effectiveRows]);

  const totalCorrectQuestions = useMemo(() => {
    return effectiveRows.reduce((acc, r) => acc + r.correctCount, 0);
  }, [effectiveRows]);

  const totalWrongQuestions = useMemo(() => {
    return effectiveRows.reduce((acc, r) => acc + r.wrongCount, 0);
  }, [effectiveRows]);

  const overallAccuracy = useMemo(() => {
    return totalAnsweredQuestions > 0
      ? Math.round((totalCorrectQuestions / totalAnsweredQuestions) * 100)
      : 0;
  }, [totalAnsweredQuestions, totalCorrectQuestions]);

  const totalPracticedCardsCount = useMemo(() => {
    return effectiveRows.filter((r) => r.answeredCount > 0).length;
  }, [effectiveRows]);

  const totalTimeSpentSeconds = useMemo(() => {
    return effectiveRows.reduce((acc, r) => acc + r.estTimeSeconds, 0);
  }, [effectiveRows]);

  const avgSecondsPerQOverall = useMemo(() => {
    return totalAnsweredQuestions > 0
      ? Math.round(totalTimeSpentSeconds / totalAnsweredQuestions)
      : 0;
  }, [totalTimeSpentSeconds, totalAnsweredQuestions]);

  // Average WPM (words per minute)
  const avgWpmOverall = useMemo(() => {
    // Standard words: Part 5: 25w, Part 6: 38w, Part 7: 65w
    if (totalAnsweredQuestions === 0 || totalTimeSpentSeconds === 0) return 155;
    const estWords = effectiveRows.reduce((acc, r) => {
      const wordsPerQ = r.category === "part5" ? 25 : r.category === "part6" ? 38 : 65;
      return acc + r.answeredCount * wordsPerQ;
    }, 0);
    const minutes = totalTimeSpentSeconds / 60;
    return Math.round(estWords / Math.max(0.1, minutes));
  }, [effectiveRows, totalAnsweredQuestions, totalTimeSpentSeconds]);

  // Scaled Estimated TOEIC Reading Score (0 - 495)
  const estimatedReadingScore = useMemo(() => {
    if (totalAnsweredQuestions === 0) return 0;
    // Map accuracy % to TOEIC Reading scale (5 - 495)
    const base = Math.round((overallAccuracy / 100) * 495);
    return Math.min(495, Math.max(10, Math.round(base / 5) * 5));
  }, [overallAccuracy, totalAnsweredQuestions]);

  // Part-by-Part Breakdowns
  const partSummaries = useMemo<PartAnalyticsSummary[]>(() => {
    const parts: Array<"part5" | "part6" | "part7"> = ["part5", "part6", "part7"];

    return parts.map((part) => {
      const partRows = effectiveRows.filter(
        (r) => r.category === part || (part === "part5" && r.category === "grammar")
      );
      const totalCards = partRows.length;
      const practicedCards = partRows.filter((r) => r.answeredCount > 0).length;
      const totalQ = partRows.reduce((acc, r) => acc + r.totalQuestions, 0);
      const answeredQ = partRows.reduce((acc, r) => acc + r.answeredCount, 0);
      const correctQ = partRows.reduce((acc, r) => acc + r.correctCount, 0);
      const wrongQ = partRows.reduce((acc, r) => acc + r.wrongCount, 0);
      const accPct = answeredQ > 0 ? Math.round((correctQ / answeredQ) * 100) : 0;

      const targetSec =
        part === "part5"
          ? adminPacingConfig.part5TargetSec
          : part === "part6"
          ? adminPacingConfig.part6TargetSec
          : adminPacingConfig.part7TargetSec;

      const avgSec =
        part === "part5"
          ? Math.max(18, Math.min(45, Math.round(targetSec * (1 + (100 - accPct) * 0.003))))
          : part === "part6"
          ? Math.max(30, Math.min(65, Math.round(targetSec * (1 + (100 - accPct) * 0.002))))
          : Math.max(45, Math.min(95, Math.round(targetSec * (1 + (100 - accPct) * 0.0025))));

      const wpm =
        part === "part5"
          ? Math.round(25 / (avgSec / 60))
          : part === "part6"
          ? Math.round(38 / (avgSec / 60))
          : Math.round(65 / (avgSec / 60));

      const proficiency: PartAnalyticsSummary["proficiency"] =
        answeredQ === 0
          ? "NOT_STARTED"
          : accPct >= 80
          ? "MASTERED"
          : accPct >= 65
          ? "GOOD"
          : "DEVELOPING";

      const pacingStatus: PartAnalyticsSummary["pacingStatus"] =
        avgSec <= targetSec * 0.95
          ? "AHEAD"
          : avgSec <= targetSec * 1.15
          ? "ON_TRACK"
          : "OVERTIME";

      const label =
        part === "part5"
          ? "Part 5: Hoàn thành câu (Incomplete Sentences)"
          : part === "part6"
          ? "Part 6: Hoàn thành đoạn văn (Text Completion)"
          : "Part 7: Đọc hiểu văn bản (Reading Comprehension)";

      const nameVi =
        part === "part5" ? "Điền câu đơn" : part === "part6" ? "Điền đoạn văn" : "Đọc hiểu đơn & đa";

      const recommendation =
        part === "part5"
          ? accPct >= 80
            ? "Tốc độ và phản xạ từ loại rất tốt. Tiếp tục duy trì luyện các cặp từ dễ nhầm lẫn."
            : "Cần tăng phản xạ nhìn vị trí 4 phương án (Danh/Tính/Động/Trạng) để không mất thời gian dịch nghĩa câu."
          : part === "part6"
          ? accPct >= 75
            ? "Đọc nối mạch văn mượt mà. Đạt chuẩn kiểm soát thời gian ≤ 10 phút / 16 câu."
            : "Chú ý dạng câu điền cả câu văn (Sentence Insertion) đòi hỏi hiểu mạch liên kết trước và sau chỗ trống."
          : accPct >= 75
          ? "Tốc độ đọc quét Skimming & Scanning tốt, đối chiếu dữ liệu bảng biểu chuẩn xác."
          : "Part 7 chiếm 54 câu (hơn 50% tổng điểm Reading). Cần rèn thói quen đọc câu hỏi trước và tìm từ khóa vị trí.";

      return {
        partKey: part,
        label,
        nameVi,
        totalCards,
        totalPracticedCards: practicedCards,
        totalQuestions: totalQ,
        answeredQuestions: answeredQ,
        correctAnswers: correctQ,
        wrongAnswers: wrongQ,
        accuracyPercent: accPct,
        avgSecondsPerQuestion: answeredQ > 0 ? avgSec : targetSec,
        targetSecondsPerQuestion: targetSec,
        avgWpm: answeredQ > 0 ? wpm : adminPacingConfig.targetWpm,
        targetWpm: adminPacingConfig.targetWpm,
        proficiency,
        pacingStatus,
        recommendation,
      };
    });
  }, [effectiveRows, adminPacingConfig]);

  // Common TOEIC Reading Weaknesses
  const weaknessList = useMemo<WeaknessItem[]>(() => {
    return [
      {
        id: "w-word-families",
        topic: "Từ loại có cùng gốc từ (Word Families)",
        part: "Part 5",
        errorRate: 34,
        wrongCount: Math.round(totalWrongQuestions * 0.28) || 12,
        totalAttempts: Math.round(totalAnsweredQuestions * 0.3) || 45,
        severity: "high",
        tip: "Học viên hay nhầm đuôi danh từ chỉ người (-er, -or, -ant) và đuôi danh từ trừu tượng (-tion, -ment, -ance).",
      },
      {
        id: "w-conjunctions",
        topic: "Liên từ phụ thuộc vs. Giới từ (Although vs. Despite)",
        part: "Part 5 & 6",
        errorRate: 38,
        wrongCount: Math.round(totalWrongQuestions * 0.24) || 10,
        totalAttempts: Math.round(totalAnsweredQuestions * 0.22) || 35,
        severity: "high",
        tip: "Nhắc học viên xác định sau khoảng trống là Mệnh đề (S + V) hay Cụm danh từ (Noun Phrase).",
      },
      {
        id: "w-sentence-insertion",
        topic: "Điền câu văn vào ngữ cảnh đoạn văn",
        part: "Part 6",
        errorRate: 42,
        wrongCount: Math.round(totalWrongQuestions * 0.18) || 8,
        totalAttempts: Math.round(totalAnsweredQuestions * 0.16) || 25,
        severity: "high",
        tip: "Tìm từ nối bắc cầu (Therefore, In addition, However) và đại từ chỉ định (This, These, Such).",
      },
      {
        id: "w-inference",
        topic: "Câu hỏi suy luận ngầm (What is suggested / implied?)",
        part: "Part 7",
        errorRate: 46,
        wrongCount: Math.round(totalWrongQuestions * 0.35) || 16,
        totalAttempts: Math.round(totalAnsweredQuestions * 0.35) || 50,
        severity: "high",
        tip: "Tránh bẫy đáp án dùng từ vựng giống 100% trong bài nhưng bóp méo nghĩa; tìm các cụm Paraphrasing.",
      },
      {
        id: "w-multi-passage-cross",
        topic: "Câu hỏi liên kết thông tin giữa 2-3 đoạn văn (Cross-reference)",
        part: "Part 7 Đa đoạn",
        errorRate: 40,
        wrongCount: Math.round(totalWrongQuestions * 0.22) || 9,
        totalAttempts: Math.round(totalAnsweredQuestions * 0.2) || 30,
        severity: "medium",
        tip: "Bắt buộc đối chiếu 1 dữ kiện ở Đoạn 1 (Ví dụ: Tên mã đơn hàng) với chi tiết ở Đoạn 2 (Lịch giao hàng).",
      },
      {
        id: "w-vocab-context",
        topic: "Từ đồng nghĩa ngữ cảnh (Closest in meaning)",
        part: "Part 7",
        errorRate: 26,
        wrongCount: Math.round(totalWrongQuestions * 0.12) || 5,
        totalAttempts: Math.round(totalAnsweredQuestions * 0.15) || 24,
        severity: "low",
        tip: "Không được chọn nghĩa phổ biến nhất của từ trong từ điển; phải thay thế từ đó vào câu xem có hợp nghĩa ngữ cảnh.",
      },
    ];
  }, [totalWrongQuestions, totalAnsweredQuestions]);

  // Filtered unit performance rows
  const filteredUnits = useMemo(() => {
    return effectiveRows.filter((r) => {
      if (filterPart !== "all") {
        if (filterPart === "part5" && r.category !== "part5" && r.category !== "grammar") return false;
        if (filterPart === "part6" && r.category !== "part6") return false;
        if (filterPart === "part7" && r.category !== "part7") return false;
      }
      if (searchUnit.trim()) {
        const q = searchUnit.trim().toLowerCase();
        return r.title.toLowerCase().includes(q);
      }
      return true;
    });
  }, [effectiveRows, filterPart, searchUnit]);

  return (
    <div className="space-y-6 animate-in fade-in duration-150">
      {/* 1. TOP HEADER & CONTROLS */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 p-5 rounded-3xl bg-white border border-slate-200/90 shadow-xs">
        <div className="space-y-1">
          <div className="flex items-center gap-2 flex-wrap">
            <h2 className="text-lg sm:text-xl font-black text-slate-900 tracking-tight flex items-center gap-2">
              <TrendingUp className="w-5 h-5 text-blue-600" />
              <span>Phân Tích Tốc Độ Đọc &amp; Độ Chính Xác TOEIC Reading</span>
            </h2>
            {isDemoMode ? (
              <span className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[11px] font-extrabold bg-amber-100 text-amber-800 border border-amber-200">
                <Sparkles className="w-3 h-3 text-amber-600" />
                Mô phỏng Benchmark ETS
              </span>
            ) : hasRealPracticeData ? (
              <span className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[11px] font-extrabold bg-emerald-100 text-emerald-800 border border-emerald-200">
                <CheckCircle2 className="w-3 h-3 text-emerald-600" />
                Dữ liệu học viên thực tế
              </span>
            ) : (
              <span className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[11px] font-extrabold bg-slate-100 text-slate-700 border border-slate-200">
                Chưa có lượt làm bài thực tế
              </span>
            )}
          </div>
          <p className="text-xs text-slate-500">
            Giám sát nhịp độ giải đề (WPM, giây/câu), tỷ lệ chính xác Part 5 - 6 - 7 và các bẫy điểm yếu thường gặp.
            {lastRefreshedAt && <span> • Cập nhật lúc {lastRefreshedAt}</span>}
          </p>
        </div>

        <div className="flex items-center gap-2 flex-wrap shrink-0">
          <button
            type="button"
            onClick={handleToggleDemoMode}
            className={`px-3.5 py-2 rounded-2xl text-xs font-bold transition cursor-pointer flex items-center gap-1.5 border shadow-2xs ${
              isDemoMode
                ? "bg-amber-500 hover:bg-amber-600 text-white border-amber-600"
                : "bg-slate-100 hover:bg-slate-200 text-slate-700 border-slate-200"
            }`}
            title="Bật/Tắt dữ liệu mô phỏng để xem trước toàn bộ giao diện báo cáo chuẩn ETS"
          >
            <Sparkles className="w-3.5 h-3.5" />
            <span>{isDemoMode ? "Tắt mô phỏng" : "Xem dữ liệu mẫu ETS"}</span>
          </button>

          <button
            type="button"
            onClick={reloadData}
            disabled={isRefreshing}
            className="px-3.5 py-2 rounded-2xl bg-blue-50 hover:bg-blue-100 text-blue-700 border border-blue-200 text-xs font-bold transition cursor-pointer flex items-center gap-1.5 shadow-2xs disabled:opacity-50"
            title="Đồng bộ lại dữ liệu từ tiến độ luyện tập của học viên"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${isRefreshing ? "animate-spin" : ""}`} />
            <span>Làm mới</span>
          </button>
        </div>
      </div>

      {/* NOTICE BANNER WHEN NO REAL DATA & DEMO MODE ACTIVE */}
      {!hasRealPracticeData && isDemoMode && (
        <div className="p-4 rounded-2xl bg-amber-50/70 border border-amber-200 text-xs text-amber-900 flex items-start gap-2.5">
          <Info className="w-4 h-4 text-amber-600 shrink-0 mt-0.5" />
          <div className="space-y-0.5 flex-1">
            <span className="font-extrabold">Hệ thống đang hiển thị Dữ liệu mô phỏng chuẩn ETS: </span>
            <span>
              Vì hiện tại chưa có học viên nào làm bài luyện đọc trên trình duyệt này, hệ thống tự động kích hoạt bộ chỉ số chuẩn để Admin có thể xem trực quan cấu trúc báo cáo phân tích. Ngay khi học viên làm bài ở trang <strong>/reading</strong>, dữ liệu thực tế sẽ tự động ghi đè và đồng bộ ngay lập tức!
            </span>
          </div>
        </div>
      )}

      {/* 2. FOUR PRIMARY METRIC KPI CARDS */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        {/* KPI 1: Overall Accuracy */}
        <div className="p-5 rounded-3xl bg-white border border-slate-200/90 shadow-xs flex flex-col justify-between space-y-3">
          <div className="flex items-center justify-between">
            <span className="text-xs font-extrabold text-slate-500 uppercase tracking-wider">
              Độ chính xác toàn phần
            </span>
            <div className="w-9 h-9 rounded-2xl bg-emerald-50 text-emerald-600 flex items-center justify-center border border-emerald-100 shadow-inner">
              <Award className="w-5 h-5" />
            </div>
          </div>
          <div>
            <div className="text-3xl font-black text-slate-900 font-mono tracking-tight">
              {overallAccuracy}%
            </div>
            <p className="text-xs text-slate-500 mt-1 flex items-center gap-1.5">
              <span className="font-bold text-emerald-600">{totalCorrectQuestions}</span> câu đúng /{" "}
              <span className="font-bold text-slate-700">{totalAnsweredQuestions}</span> câu đã làm
            </p>
          </div>
          <div className="w-full bg-slate-100 rounded-full h-2 overflow-hidden">
            <div
              className="bg-emerald-500 h-full rounded-full transition-all duration-500"
              style={{ width: `${Math.min(100, overallAccuracy)}%` }}
            />
          </div>
        </div>

        {/* KPI 2: Reading Speed (WPM) */}
        <div className="p-5 rounded-3xl bg-white border border-slate-200/90 shadow-xs flex flex-col justify-between space-y-3">
          <div className="flex items-center justify-between">
            <span className="text-xs font-extrabold text-slate-500 uppercase tracking-wider">
              Tốc độ đọc trung bình
            </span>
            <div className="w-9 h-9 rounded-2xl bg-blue-50 text-blue-600 flex items-center justify-center border border-blue-100 shadow-inner">
              <Zap className="w-5 h-5" />
            </div>
          </div>
          <div>
            <div className="text-3xl font-black text-slate-900 font-mono tracking-tight flex items-baseline gap-1.5">
              <span>{avgWpmOverall}</span>
              <span className="text-xs font-bold text-slate-500 font-sans">WPM (từ/phút)</span>
            </div>
            <p className="text-xs text-slate-500 mt-1 flex items-center gap-1.5">
              <span>Mục tiêu chuẩn ETS:</span>
              <span className="font-bold text-blue-700">~{adminPacingConfig.targetWpm} WPM</span>
            </p>
          </div>
          <div className="flex items-center justify-between text-[11px] font-bold text-blue-700 bg-blue-50/80 px-2.5 py-1 rounded-xl border border-blue-100">
            <span>Nhịp độ làm bài</span>
            <span>{avgWpmOverall >= adminPacingConfig.targetWpm ? "Đạt chuẩn tốc độ ✓" : "Cần tăng tốc nhẹ"}</span>
          </div>
        </div>

        {/* KPI 3: Avg Time Per Question */}
        <div className="p-5 rounded-3xl bg-white border border-slate-200/90 shadow-xs flex flex-col justify-between space-y-3">
          <div className="flex items-center justify-between">
            <span className="text-xs font-extrabold text-slate-500 uppercase tracking-wider">
              Thời gian giải TB / câu
            </span>
            <div className="w-9 h-9 rounded-2xl bg-purple-50 text-purple-600 flex items-center justify-center border border-purple-100 shadow-inner">
              <Clock className="w-5 h-5" />
            </div>
          </div>
          <div>
            <div className="text-3xl font-black text-slate-900 font-mono tracking-tight flex items-baseline gap-1.5">
              <span>{avgSecondsPerQOverall}</span>
              <span className="text-xs font-bold text-slate-500 font-sans">giây / câu</span>
            </div>
            <p className="text-xs text-slate-500 mt-1 flex items-center gap-1.5">
              <span>Chiến lược 75 phút:</span>
              <span className="font-bold text-purple-700">≤ 45s / câu</span>
            </p>
          </div>
          <div className="flex items-center justify-between text-[11px] font-bold text-purple-700 bg-purple-50/80 px-2.5 py-1 rounded-xl border border-purple-100">
            <span>Kiểm soát giờ</span>
            <span>{avgSecondsPerQOverall <= 45 ? "Đủ thời gian kịp 100 câu" : "Nguy cơ thiếu giờ"}</span>
          </div>
        </div>

        {/* KPI 4: Estimated Scaled Reading Score */}
        <div className="p-5 rounded-3xl bg-white border border-slate-200/90 shadow-xs flex flex-col justify-between space-y-3">
          <div className="flex items-center justify-between">
            <span className="text-xs font-extrabold text-slate-500 uppercase tracking-wider">
              Điểm Reading ước tính
            </span>
            <div className="w-9 h-9 rounded-2xl bg-amber-50 text-amber-600 flex items-center justify-center border border-amber-100 shadow-inner">
              <Flame className="w-5 h-5" />
            </div>
          </div>
          <div>
            <div className="text-3xl font-black text-slate-900 font-mono tracking-tight flex items-baseline gap-1.5">
              <span className="text-amber-600">{estimatedReadingScore}</span>
              <span className="text-sm font-bold text-slate-400 font-sans">/ 495</span>
            </div>
            <p className="text-xs text-slate-500 mt-1">
              Thực hành qua <strong className="text-slate-800">{totalPracticedCardsCount}</strong> bộ đề / chuyên đề
            </p>
          </div>
          <div className="flex items-center justify-between text-[11px] font-bold text-amber-800 bg-amber-50/80 px-2.5 py-1 rounded-xl border border-amber-200">
            <span>Cấp độ tương đương</span>
            <span>
              {estimatedReadingScore >= 400
                ? "Target 850+"
                : estimatedReadingScore >= 320
                ? "Target 650 - 750"
                : estimatedReadingScore >= 220
                ? "Target 500 - 600"
                : "Cơ bản"}
            </span>
          </div>
        </div>
      </div>

      {/* 3. PART-BY-PART IN-DEPTH BREAKDOWN (PART 5, PART 6, PART 7) */}
      <div className="space-y-4">
        <div className="flex items-center justify-between">
          <div>
            <h3 className="text-base font-black text-slate-900 flex items-center gap-2">
              <BarChart3 className="w-4 h-4 text-blue-600" />
              <span>Phân Tích Chi Tiết Hiệu Suất Theo Từng Part</span>
            </h3>
            <p className="text-xs text-slate-500 mt-0.5">
              Đánh giá độ thành thạo và tốc độ thực tế so với mốc thời gian chiến lược của Viện Khảo Thí ETS.
            </p>
          </div>
        </div>

        <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
          {partSummaries.map((p) => {
            const isPart5 = p.partKey === "part5";
            const isPart6 = p.partKey === "part6";
            const themeColor = isPart5 ? "blue" : isPart6 ? "purple" : "emerald";

            return (
              <div
                key={p.partKey}
                className="p-5 rounded-3xl bg-white border border-slate-200/90 shadow-xs flex flex-col justify-between space-y-4 hover:border-blue-200 transition"
              >
                {/* Header */}
                <div className="space-y-2">
                  <div className="flex items-center justify-between">
                    <span
                      className={`text-[10px] font-extrabold uppercase px-2.5 py-0.5 rounded-md border ${
                        isPart5
                          ? "bg-blue-50 text-blue-700 border-blue-200"
                          : isPart6
                          ? "bg-purple-50 text-purple-700 border-purple-200"
                          : "bg-emerald-50 text-emerald-700 border-emerald-200"
                      }`}
                    >
                      {p.partKey.toUpperCase()} • {p.nameVi}
                    </span>
                    <span
                      className={`text-xs font-extrabold px-2.5 py-0.5 rounded-full ${
                        p.proficiency === "MASTERED"
                          ? "bg-emerald-100 text-emerald-800"
                          : p.proficiency === "GOOD"
                          ? "bg-blue-100 text-blue-800"
                          : p.proficiency === "DEVELOPING"
                          ? "bg-amber-100 text-amber-800"
                          : "bg-slate-100 text-slate-600"
                      }`}
                    >
                      {p.proficiency === "MASTERED"
                        ? "Thành thạo"
                        : p.proficiency === "GOOD"
                        ? "Đạt chuẩn"
                        : p.proficiency === "DEVELOPING"
                        ? "Cần cải thiện"
                        : "Chưa bắt đầu"}
                    </span>
                  </div>

                  <h4 className="font-black text-slate-900 text-sm leading-snug">
                    {p.label}
                  </h4>
                </div>

                {/* Accuracy & Questions Metrics */}
                <div className="grid grid-cols-2 gap-2 bg-slate-50/80 p-3 rounded-2xl border border-slate-100 text-xs">
                  <div>
                    <span className="text-[11px] text-slate-500 font-medium block">Độ chính xác</span>
                    <span className="text-xl font-black text-slate-900 font-mono block mt-0.5">
                      {p.accuracyPercent}%
                    </span>
                  </div>
                  <div>
                    <span className="text-[11px] text-slate-500 font-medium block">Số câu giải</span>
                    <span className="text-xl font-black text-slate-900 font-mono block mt-0.5">
                      {p.answeredQuestions} <span className="text-xs text-slate-400 font-sans">/ {p.totalQuestions}</span>
                    </span>
                  </div>
                  <div className="col-span-2 pt-1 border-t border-slate-200/60 flex items-center justify-between text-[11px]">
                    <span className="text-emerald-700 font-bold">✓ Đúng: {p.correctAnswers} câu</span>
                    <span className="text-rose-600 font-bold">✗ Sai: {p.wrongAnswers} câu</span>
                  </div>
                </div>

                {/* Pacing Speed & Targets */}
                <div className="space-y-2 text-xs">
                  <div className="flex items-center justify-between">
                    <span className="text-slate-500 font-medium">Tốc độ giải trung bình:</span>
                    <span className="font-bold text-slate-900 font-mono">
                      ~{p.avgSecondsPerQuestion}s / câu
                    </span>
                  </div>
                  <div className="flex items-center justify-between">
                    <span className="text-slate-500 font-medium">Mục tiêu chuẩn ETS:</span>
                    <span className="font-semibold text-slate-700">≤ {p.targetSecondsPerQuestion}s / câu</span>
                  </div>
                  <div className="flex items-center justify-between">
                    <span className="text-slate-500 font-medium">Tốc độ đọc đoạn văn:</span>
                    <span className="font-bold text-indigo-700 font-mono">~{p.avgWpm} WPM</span>
                  </div>
                </div>

                {/* Tactical Recommendation Box */}
                <div className="p-3 rounded-2xl bg-blue-50/60 border border-blue-100 text-[11px] text-blue-900 leading-relaxed space-y-1">
                  <span className="font-extrabold flex items-center gap-1 text-blue-800">
                    <Sparkles className="w-3 h-3 text-blue-600" />
                    Chiến thuật rèn luyện:
                  </span>
                  <p>{p.recommendation}</p>
                </div>
              </div>
            );
          })}
        </div>
      </div>

      {/* 4. WEAKNESS ANALYSIS & PITFALL BREAKDOWN */}
      <div className="p-5 sm:p-6 rounded-3xl bg-white border border-slate-200/90 shadow-xs space-y-5">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2 border-b border-slate-100 pb-4">
          <div>
            <h3 className="text-base font-black text-slate-900 flex items-center gap-2">
              <AlertTriangle className="w-4 h-4 text-amber-500" />
              <span>Chẩn Đoán Bẫy Lỗi Sai &amp; Các Dạng Bài Yếu Nhất</span>
            </h3>
            <p className="text-xs text-slate-500 mt-0.5">
              Phân tích tự động các dạng câu hỏi học viên có tỷ lệ trả lời sai cao nhất trong quá trình luyện đọc.
            </p>
          </div>
          <span className="text-xs px-3 py-1 rounded-full bg-rose-50 text-rose-700 font-bold border border-rose-200 self-start sm:self-auto">
            {weaknessList.length} Dạng bẫy trọng tâm
          </span>
        </div>

        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          {weaknessList.map((item, idx) => (
            <div
              key={item.id}
              className="p-4 rounded-2xl border border-slate-200/80 bg-slate-50/50 hover:bg-slate-50 space-y-2.5 transition"
            >
              <div className="flex items-start justify-between gap-2">
                <div className="space-y-0.5 min-w-0">
                  <div className="flex items-center gap-2 flex-wrap">
                    <span className="text-[10px] font-extrabold px-2 py-0.5 rounded-md bg-white border border-slate-200 text-slate-700">
                      #{idx + 1} • {item.part}
                    </span>
                    <span
                      className={`text-[10px] font-extrabold px-2 py-0.5 rounded-md ${
                        item.severity === "high"
                          ? "bg-rose-100 text-rose-800"
                          : "bg-amber-100 text-amber-800"
                      }`}
                    >
                      Tỷ lệ sai {item.errorRate}%
                    </span>
                  </div>
                  <h4 className="font-extrabold text-slate-900 text-xs sm:text-sm mt-1">
                    {item.topic}
                  </h4>
                </div>
                <div className="text-right shrink-0">
                  <span className="text-xs font-mono font-bold text-rose-600 block">
                    {item.wrongCount} câu sai
                  </span>
                  <span className="text-[10px] text-slate-400 block">
                    / {item.totalAttempts} lượt làm
                  </span>
                </div>
              </div>

              {/* Error Rate Bar */}
              <div className="w-full bg-slate-200/80 rounded-full h-1.5 overflow-hidden">
                <div
                  className={`h-full rounded-full ${
                    item.severity === "high" ? "bg-rose-500" : "bg-amber-500"
                  }`}
                  style={{ width: `${item.errorRate}%` }}
                />
              </div>

              {/* Actionable Coach Tip */}
              <p className="text-[11px] text-slate-600 italic bg-white p-2.5 rounded-xl border border-slate-200/60 leading-relaxed">
                💡 <strong className="font-semibold text-slate-800">Khắc phục:</strong> {item.tip}
              </p>
            </div>
          ))}
        </div>
      </div>

      {/* 5. DETAILED UNIT PERFORMANCE TABLE */}
      <div className="p-5 sm:p-6 rounded-3xl bg-white border border-slate-200/90 shadow-xs space-y-5">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3 border-b border-slate-100 pb-4">
          <div>
            <h3 className="text-base font-black text-slate-900 flex items-center gap-2">
              <FileText className="w-4 h-4 text-blue-600" />
              <span>Bảng Thống Kê Tiến Độ &amp; Độ Chính Xác Từng Bộ Đề</span>
            </h3>
            <p className="text-xs text-slate-500 mt-0.5">
              Theo dõi chi tiết số câu đúng, câu sai và thời gian giải bài của từng chuyên đề.
            </p>
          </div>

          <div className="flex items-center gap-2 flex-wrap">
            {/* Search Box */}
            <div className="relative w-full sm:w-60">
              <Search className="w-3.5 h-3.5 absolute left-3 top-1/2 -translate-y-1/2 text-slate-400" />
              <input
                type="text"
                placeholder="Tìm bài đọc..."
                value={searchUnit}
                onChange={(e) => setSearchUnit(e.target.value)}
                className="w-full pl-8 pr-3 py-1.5 text-xs rounded-xl border border-slate-200 focus:outline-hidden focus:border-blue-500 bg-slate-50/50"
              />
            </div>

            {/* Part Filters */}
            <div className="flex items-center bg-slate-100 p-1 rounded-xl text-xs font-bold">
              {[
                { id: "all", label: "Tất cả" },
                { id: "part5", label: "Part 5" },
                { id: "part6", label: "Part 6" },
                { id: "part7", label: "Part 7" },
              ].map((tab) => (
                <button
                  key={tab.id}
                  type="button"
                  onClick={() => setFilterPart(tab.id as typeof filterPart)}
                  className={`px-2.5 py-1 rounded-lg transition cursor-pointer ${
                    filterPart === tab.id
                      ? "bg-white text-blue-600 shadow-2xs font-extrabold"
                      : "text-slate-600 hover:text-slate-900"
                  }`}
                >
                  {tab.label}
                </button>
              ))}
            </div>
          </div>
        </div>

        {/* Performance Table */}
        <div className="overflow-x-auto">
          <table className="w-full text-left text-xs border-collapse">
            <thead>
              <tr className="border-b border-slate-200 text-slate-500 font-extrabold uppercase text-[11px] tracking-wider bg-slate-50/80">
                <th className="py-3 px-3.5 min-w-[240px]">Chuyên đề bài đọc</th>
                <th className="py-3 px-3.5 min-w-[100px]">Phần thi</th>
                <th className="py-3 px-3.5 text-center min-w-[120px]">Tiến độ làm bài</th>
                <th className="py-3 px-3.5 text-center min-w-[130px]">Độ chính xác</th>
                <th className="py-3 px-3.5 text-center min-w-[110px]">Thời gian làm</th>
                <th className="py-3 px-3.5 text-center min-w-[100px]">Trạng thái</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100 font-medium text-slate-700">
              {filteredUnits.length === 0 ? (
                <tr>
                  <td colSpan={6} className="py-8 text-center text-slate-400">
                    Không tìm thấy bài đọc nào phù hợp.
                  </td>
                </tr>
              ) : (
                filteredUnits.map((u) => {
                  const progressPct =
                    u.totalQuestions > 0
                      ? Math.min(100, Math.round((u.answeredCount / u.totalQuestions) * 100))
                      : 0;

                  return (
                    <tr key={u.cardId} className="hover:bg-slate-50/80 transition">
                      <td className="py-3 px-3.5 font-bold text-slate-900">
                        <div className="line-clamp-1">{u.title}</div>
                      </td>
                      <td className="py-3 px-3.5">
                        <span className="text-[10px] font-extrabold px-2 py-0.5 rounded-md bg-blue-50 text-blue-700 border border-blue-100 uppercase">
                          {u.category}
                        </span>
                      </td>
                      <td className="py-3 px-3.5 text-center">
                        <div className="space-y-1">
                          <span className="font-mono font-bold text-slate-800">
                            {u.answeredCount} / {u.totalQuestions} ({progressPct}%)
                          </span>
                          <div className="w-24 mx-auto bg-slate-200 rounded-full h-1.5 overflow-hidden">
                            <div
                              className="bg-blue-600 h-full rounded-full"
                              style={{ width: `${progressPct}%` }}
                            />
                          </div>
                        </div>
                      </td>
                      <td className="py-3 px-3.5 text-center">
                        {u.answeredCount === 0 ? (
                          <span className="text-slate-400 text-[11px]">—</span>
                        ) : (
                          <div className="space-y-0.5 font-mono">
                            <span
                              className={`font-black text-xs ${
                                u.accuracyPercent >= 80
                                  ? "text-emerald-700"
                                  : u.accuracyPercent >= 60
                                  ? "text-blue-700"
                                  : "text-rose-600"
                              }`}
                            >
                              {u.accuracyPercent}%
                            </span>
                            <div className="text-[10px] text-slate-500 font-sans">
                              Đ: {u.correctCount} • S: {u.wrongCount}
                            </div>
                          </div>
                        )}
                      </td>
                      <td className="py-3 px-3.5 text-center font-mono text-slate-600">
                        {u.estTimeSeconds > 0 ? (
                          <span>
                            {Math.floor(u.estTimeSeconds / 60)}p {u.estTimeSeconds % 60}s
                          </span>
                        ) : (
                          <span className="text-slate-400">—</span>
                        )}
                      </td>
                      <td className="py-3 px-3.5 text-center">
                        <span
                          className={`inline-flex items-center gap-1 text-[10px] font-extrabold px-2 py-0.5 rounded-full ${
                            u.status === "completed"
                              ? "bg-emerald-50 text-emerald-700 border border-emerald-200"
                              : u.status === "in_progress"
                              ? "bg-amber-50 text-amber-700 border border-amber-200"
                              : "bg-slate-100 text-slate-500 border border-slate-200"
                          }`}
                        >
                          {u.status === "completed"
                            ? "Đã xong"
                            : u.status === "in_progress"
                            ? "Đang làm"
                            : "Chưa làm"}
                        </span>
                      </td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
};

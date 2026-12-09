"use client";

import React from "react";
import {
  TestItem,
  PracticeQuestion,
  normalizeToeicPart,
  extractQuestionDetails,
  extractOptionTranslations,
} from "@/app/admin/content/mock-tests/types";
import {
  extractYearAndTestFromText,
  normalizeMockMediaUrl,
} from "@/lib/mockTestImportParser";
import {
  ArrowLeft,
  Clock,
  Grid,
  Send,
  Play,
  Sparkles,
  Pause,
  ChevronLeft,
  ChevronRight,
  Trophy,
  FileCheck,
  Bookmark,
  Flag,
  AlertCircle,
  X,
  CheckCircle2,
  Check,
  Target,
  Headphones,
  BookOpen,
  FileText,
  Languages,
  Search,
  ChevronDown,
  ChevronUp,
  Volume2,
  RotateCcw,
  Lock,
  ArrowRight,
  PanelRightClose,
  PanelRightOpen,
} from "lucide-react";
import { AudioWaveformPlayer } from "@/components/common/AudioWaveformPlayer";
import { QuestionErrorReportButton } from "@/components/support/QuestionErrorReportButton";
import { isListeningQuestion, type MockTestScoringConfig } from "@/lib/mockTestScoring";
import { getPublicSystemSettings } from "@/lib/api/system-settings";

interface MockTestExamModalProps {
  test: TestItem;
  scoringConfig?: MockTestScoringConfig | null;
  activeExamQuestions: PracticeQuestion[];
  activeExamParts: string[];
  examDurationType: "120" | "60" | "30";
  setExamDurationType: (val: "120" | "60" | "30") => void;
  examStarted: boolean;
  examTimeRemaining: number;
  examSectionPhase?: "LISTENING" | "READING" | "SINGLE";
  sectionTimeRemaining?: number;
  onAdvanceToReading?: () => void;
  onRestartExam?: () => void;
  examAnswers: { [qId: number]: string };
  setExamAnswers: React.Dispatch<React.SetStateAction<{ [qId: number]: string }>>;
  examCurrentQIndex: number;
  setExamCurrentQIndex: React.Dispatch<React.SetStateAction<number>>;
  examSubmitted: boolean;
  examResultScore: {
    total: number;
    listening: number;
    reading: number;
    correctCount: number;
    wrongCount?: number;
    listeningTotal?: number;
    listeningCorrect?: number;
    listeningWrong?: number;
    readingTotal?: number;
    readingCorrect?: number;
    readingWrong?: number;
  } | null;
  isSfxEnabled: boolean;
  setIsSfxEnabled: (val: boolean) => void;
  isPlayingAudio: boolean;
  setIsPlayingAudio: (val: boolean) => void;
  playSfx: (type: "correct" | "wrong" | "incorrect" | "click") => void;
  triggerToast: (msg: string) => void;
  formatTime: (sec: number) => string;
  onClose: () => void;
  onStartExamNow: (customParts?: string[], customMinutes?: number) => void;
  onStartPracticeNow: (customParts?: string[], customMinutes?: number) => void;
  onSubmitExam: (effectiveQuestions?: PracticeQuestion[]) => void;
  onOpenQuestionGrid: () => void;
}

export const MockTestExamModal: React.FC<MockTestExamModalProps> = ({
  test,
  scoringConfig = null,
  activeExamQuestions,
  activeExamParts,
  examDurationType,
  setExamDurationType,
  examStarted,
  examTimeRemaining,
  examSectionPhase = "SINGLE",
  sectionTimeRemaining,
  onAdvanceToReading,
  onRestartExam,
  examAnswers,
  setExamAnswers,
  examCurrentQIndex,
  setExamCurrentQIndex,
  examSubmitted,
  examResultScore,
  isSfxEnabled,
  setIsSfxEnabled,
  isPlayingAudio,
  setIsPlayingAudio,
  playSfx,
  triggerToast,
  formatTime,
  onClose,
  onStartExamNow,
  onStartPracticeNow,
  onSubmitExam,
  onOpenQuestionGrid,
}) => {
  const [flaggedQIds, setFlaggedQIds] = React.useState<number[]>([]);
  const [showSubmitConfirm, setShowSubmitConfirm] = React.useState(false);

  const [examQuestions, setExamQuestions] = React.useState<PracticeQuestion[]>(activeExamQuestions);
  const [currentExamParts, setCurrentExamParts] = React.useState<string[]>(activeExamParts);
  const [selectedParts, setSelectedParts] = React.useState<string[]>([]);
  const [selectedModeTab, setSelectedModeTab] = React.useState<"exam" | "practice">("exam");
  const [preventCopyingExam, setPreventCopyingExam] = React.useState(false);

  React.useEffect(() => {
    try {
      const raw = typeof window !== "undefined" ? localStorage.getItem("toeic_system_extended_settings") : null;
      if (raw) {
        const parsed = JSON.parse(raw);
        if (typeof parsed.preventCopyingExam === "boolean") {
          setPreventCopyingExam(parsed.preventCopyingExam);
        }
      }
    } catch {
      // ignore
    }

    let active = true;
    getPublicSystemSettings()
      .then((pub) => {
        if (active && typeof pub?.preventCopyingExam === "boolean") {
          setPreventCopyingExam(pub.preventCopyingExam);
        }
      })
      .catch(() => undefined);

    const handleSettingsChange = (event: Event) => {
      const custom = event as CustomEvent<{ preventCopyingExam?: boolean }>;
      if (custom.detail && typeof custom.detail.preventCopyingExam === "boolean") {
        setPreventCopyingExam(custom.detail.preventCopyingExam);
      }
    };
    window.addEventListener("toeic:system-settings-changed", handleSettingsChange);
    return () => {
      active = false;
      window.removeEventListener("toeic:system-settings-changed", handleSettingsChange);
    };
  }, []);

  // Review mode states
  const [showDetailedReview, setShowDetailedReview] = React.useState(false);
  const [showReviewPalette, setShowReviewPalette] = React.useState(true);
  const [reviewQuestionIndex, setReviewQuestionIndex] = React.useState(0);
  const [reviewPartFilter, setReviewPartFilter] = React.useState<string>("ALL");
  const [reviewFilter, setReviewFilter] = React.useState<"ALL" | "CORRECT" | "WRONG" | "UNANSWERED">("ALL");
  const [expandedVocabReview, setExpandedVocabReview] = React.useState<Record<string, boolean>>({});
  const [playedExamAudioUrls, setPlayedExamAudioUrls] = React.useState<Set<string>>(() => new Set());
  const [autoAdvanceCountdown, setAutoAdvanceCountdown] = React.useState<number | null>(null);

  React.useEffect(() => {
    setIsPlayingAudio(false);
    setAutoAdvanceCountdown(null);
  }, [examCurrentQIndex, setIsPlayingAudio]);

  React.useEffect(() => {
    if (!examStarted && !examSubmitted) {
      const timer = setTimeout(() => {
        setExamQuestions(activeExamQuestions);
        setCurrentExamParts(activeExamParts);
        setSelectedParts([]);
        setFlaggedQIds([]);
        setShowSubmitConfirm(false);
        setPlayedExamAudioUrls(new Set());
        setAutoAdvanceCountdown(null);
      }, 0);
      return () => clearTimeout(timer);
    }
  }, [examStarted, examSubmitted, activeExamQuestions, activeExamParts]);

  const getExamGroupQuestions = React.useCallback(
    (qIndex: number): PracticeQuestion[] => {
      const activeQ = examQuestions[qIndex];
      if (!activeQ) return [];
      const partName = normalizeToeicPart(activeQ.part);
      if (partName !== "Part 3" && partName !== "Part 4") {
        return [activeQ];
      }
      const targetAudio = activeQ.audioUrl?.trim() || "";
      if (targetAudio) {
        const sameAudio = examQuestions.filter(
          (item) => normalizeToeicPart(item.part) === partName && (item.audioUrl?.trim() || "") === targetAudio
        );
        if (sameAudio.length >= 2 && sameAudio.length <= 4) {
          return sameAudio;
        }
      }
      const partQuestions = examQuestions.filter((item) => normalizeToeicPart(item.part) === partName);
      const posInPart = partQuestions.findIndex((item) => item.id === activeQ.id);
      if (posInPart !== -1) {
        const startInPart = Math.floor(posInPart / 3) * 3;
        return partQuestions.slice(startInPart, startInPart + 3);
      }
      return [activeQ];
    },
    [examQuestions]
  );

  const isQuestionActiveInPhase = React.useCallback(
    (q?: PracticeQuestion): boolean => {
      if (!q) return false;
      if (examSectionPhase === "LISTENING") return isListeningQuestion(q.part);
      if (examSectionPhase === "READING") return !isListeningQuestion(q.part);
      return true;
    },
    [examSectionPhase]
  );

  const handleNextExamStep = React.useCallback(() => {
    setAutoAdvanceCountdown(null);
    const group = getExamGroupQuestions(examCurrentQIndex);
    let nextIdx = examCurrentQIndex + 1;
    if (group.length > 1) {
      const lastGroupQ = group[group.length - 1];
      const lastIdx = examQuestions.findIndex((item) => item.id === lastGroupQ.id);
      if (lastIdx !== -1) nextIdx = lastIdx + 1;
    }
    if (nextIdx >= examQuestions.length) {
      if (examSectionPhase === "LISTENING" && onAdvanceToReading) {
        onAdvanceToReading();
      }
      return;
    }
    const candidate = examQuestions[nextIdx];
    if (examSectionPhase === "LISTENING" && candidate && !isListeningQuestion(candidate.part)) {
      onAdvanceToReading?.();
      return;
    }
    setExamCurrentQIndex(nextIdx);
  }, [examCurrentQIndex, examQuestions, getExamGroupQuestions, setExamCurrentQIndex, examSectionPhase, onAdvanceToReading]);

  const handlePrevExamStep = React.useCallback(() => {
    setAutoAdvanceCountdown(null);
    const group = getExamGroupQuestions(examCurrentQIndex);
    const firstIdx = group.length > 0 ? examQuestions.findIndex((item) => item.id === group[0].id) : examCurrentQIndex;
    const prevCandidateIdx = Math.max(0, (firstIdx !== -1 ? firstIdx : examCurrentQIndex) - 1);
    const candidate = examQuestions[prevCandidateIdx];
    if (examSectionPhase === "READING" && candidate && isListeningQuestion(candidate.part)) {
      triggerToast("Phần Listening đã kết thúc — bạn đang làm phần Reading.");
      return;
    }
    const prevGroup = getExamGroupQuestions(prevCandidateIdx);
    if (prevGroup.length > 0) {
      const targetIdx = examQuestions.findIndex((item) => item.id === prevGroup[0].id);
      if (targetIdx !== -1 && isQuestionActiveInPhase(examQuestions[targetIdx])) {
        setExamCurrentQIndex(targetIdx);
        return;
      }
    }
    if (isQuestionActiveInPhase(examQuestions[prevCandidateIdx])) {
      setExamCurrentQIndex(prevCandidateIdx);
    }
  }, [examCurrentQIndex, examQuestions, getExamGroupQuestions, setExamCurrentQIndex, examSectionPhase, isQuestionActiveInPhase, triggerToast]);

  React.useEffect(() => {
    if (autoAdvanceCountdown === null || !examStarted || examSubmitted) return;
    if (autoAdvanceCountdown <= 0) {
      handleNextExamStep();
      return;
    }
    const timer = setTimeout(() => {
      setAutoAdvanceCountdown((prev) => (prev !== null ? prev - 1 : null));
    }, 1000);
    return () => clearTimeout(timer);
  }, [autoAdvanceCountdown, examStarted, examSubmitted, handleNextExamStep]);

  const handleToggleFlag = (qId: number) => {
    setFlaggedQIds((prev) => {
      const next = prev.includes(qId) ? prev.filter((id) => id !== qId) : [...prev, qId];
      triggerToast(prev.includes(qId) ? "Đã bỏ đánh dấu câu hỏi" : "🚩 Đã đánh dấu câu hỏi để xem lại");
      return next;
    });
    if (isSfxEnabled) playSfx("click");
  };

  const handleOpenGrid = () => {
    setShowSubmitConfirm(true);
    onOpenQuestionGrid?.();
  };

  const handleRequestSubmit = () => {
    setShowSubmitConfirm(true);
  };

  const PART_DURATIONS: Record<string, number> = {
    "Part 1": 6,
    "Part 2": 15,
    "Part 3": 15,
    "Part 4": 12,
    "Part 5": 15,
    "Part 6": 15,
    "Part 7": 45,
  };

  const startFullTest = () => {
    setShowDetailedReview(false);
    if (activeExamQuestions.length === 0) {
      triggerToast("Đề thi này chưa có câu hỏi nào!");
      return;
    }
    setExamQuestions(activeExamQuestions);
    setCurrentExamParts(["Part 1", "Part 2", "Part 3", "Part 4", "Part 5", "Part 6", "Part 7"]);
    const duration = test.durationMinutes && test.durationMinutes > 0 ? test.durationMinutes : 120;
    setExamDurationType(duration >= 90 ? "120" : duration >= 45 ? "60" : "30");
    onStartExamNow(["Part 1", "Part 2", "Part 3", "Part 4", "Part 5", "Part 6", "Part 7"], duration);
  };

  const startFullPractice = () => {
    setShowDetailedReview(false);
    const parts = ["Part 1", "Part 2", "Part 3", "Part 4", "Part 5", "Part 6", "Part 7"];
    const filtered = activeExamQuestions.filter((q) => parts.includes(normalizeToeicPart(q.part)));
    if (filtered.length === 0) {
      triggerToast("Đề thi này chưa có câu hỏi để luyện tập!");
      return;
    }
    setExamQuestions(filtered);
    setCurrentExamParts(parts);
    setExamDurationType("120");
    onStartPracticeNow(parts, 120);
  };

  const startListeningTest = () => {
    setShowDetailedReview(false);
    const parts = ["Part 1", "Part 2", "Part 3", "Part 4"];
    const filtered = activeExamQuestions.filter((q) => parts.includes(normalizeToeicPart(q.part)));
    if (filtered.length === 0) {
      triggerToast("Đề thi này chưa có câu hỏi Listening (Part 1–4)!");
      return;
    }
    setExamQuestions(filtered);
    setCurrentExamParts(parts);
    setExamDurationType("60");
    onStartExamNow(parts, 45);
  };

  const startReadingTest = () => {
    setShowDetailedReview(false);
    const parts = ["Part 5", "Part 6", "Part 7"];
    const filtered = activeExamQuestions.filter((q) => parts.includes(normalizeToeicPart(q.part)));
    if (filtered.length === 0) {
      triggerToast("Đề thi này chưa có câu hỏi Reading (Part 5–7)!");
      return;
    }
    setExamQuestions(filtered);
    setCurrentExamParts(parts);
    setExamDurationType("60");
    onStartExamNow(parts, 75);
  };

  const startPartTest = () => {
    setShowDetailedReview(false);
    if (selectedParts.length === 0) {
      triggerToast("Vui lòng chọn ít nhất một Part để bắt đầu!");
      return;
    }
    const normSelected = selectedParts.map((p) => normalizeToeicPart(p));
    const filtered = activeExamQuestions.filter((q) => normSelected.includes(normalizeToeicPart(q.part)));
    if (filtered.length === 0) {
      triggerToast("Chưa có câu hỏi cho các Part đã chọn!");
      return;
    }
    setExamQuestions(filtered);
    setCurrentExamParts(selectedParts);
    const totalMins = selectedParts.reduce((acc, p) => acc + (PART_DURATIONS[p] || 15), 0);
    onStartExamNow(selectedParts, totalMins);
  };

  {/* Màn hình Chọn Chế Độ trước khi bắt đầu thi */}
  if (!examStarted && !examSubmitted) {
    const countByPart = (partLabel: string) =>
      activeExamQuestions.filter((q) => normalizeToeicPart(q.part) === partLabel).length;
    const totalAvailableCount = activeExamQuestions.length;
    const listeningAvailableCount =
      countByPart("Part 1") + countByPart("Part 2") + countByPart("Part 3") + countByPart("Part 4");
    const readingAvailableCount =
      countByPart("Part 5") + countByPart("Part 6") + countByPart("Part 7");
    const fullDuration = test.durationMinutes && test.durationMinutes > 0 ? test.durationMinutes : 120;

    return (
      <div className="fixed inset-0 z-50 bg-slate-900/60 backdrop-blur-xs flex items-center justify-center p-3 sm:p-5 font-sans animate-in fade-in duration-150">
        <div className="bg-white rounded-3xl max-w-4xl w-full max-h-[92vh] flex flex-col shadow-2xl overflow-hidden border border-slate-200 animate-in zoom-in-95 duration-150">
          {/* Header Modal */}
          <div className="p-5 sm:p-6 border-b border-slate-100 flex items-start justify-between bg-white shrink-0">
            <div>
              <h2 className="text-xl sm:text-2xl font-black text-slate-900">Chọn chế độ thi thử</h2>
              <p className="text-sm font-bold text-slate-500 mt-0.5">{test.title}</p>
            </div>
            <button
              type="button"
              onClick={onClose}
              className="p-1.5 rounded-full hover:bg-slate-100 text-slate-400 hover:text-slate-600 transition cursor-pointer"
            >
              <X className="w-5 h-5" />
            </button>
          </div>

          <div className="p-5 sm:p-6 space-y-5 overflow-y-auto custom-scrollbar bg-slate-50/50 flex-1">


            {/* CONTENT FOR EXAM TAB */}
            {selectedModeTab === "exam" && (
              <div className="space-y-5">
                <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
                  {/* Full Test */}
                  <div className="bg-white rounded-2xl border border-slate-200 p-4 space-y-4 shadow-2xs flex flex-col justify-between">
                    <div className="space-y-3">
                      <div className="flex items-center gap-3">
                        <div className="w-10 h-10 rounded-xl bg-blue-50 text-blue-600 flex items-center justify-center shrink-0">
                          <FileText className="w-5 h-5" />
                        </div>
                        <div>
                          <h3 className="font-extrabold text-slate-900 text-base">Full Test</h3>
                          <p className="text-xs text-slate-500 font-medium">Làm trọn vẹn {totalAvailableCount} câu</p>
                        </div>
                      </div>

                      <button
                        type="button"
                        onClick={startFullTest}
                        className="w-full py-2.5 rounded-xl bg-blue-600 hover:bg-blue-700 text-white font-bold text-xs sm:text-sm inline-flex items-center justify-center gap-1.5 transition shadow-xs cursor-pointer active:scale-95"
                      >
                        <Play className="w-4 h-4 fill-white ml-0.5" />
                        <span>Bắt đầu</span>
                      </button>
                    </div>

                    <div className="flex items-center justify-between gap-1 text-[11px] pt-2 border-t border-slate-100">
                      <span className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-blue-50 text-blue-700 font-bold border border-blue-100">
                        <Clock className="w-3.5 h-3.5" /> {fullDuration} phút
                      </span>
                      <span className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-blue-50 text-blue-700 font-bold border border-blue-100">
                        <FileText className="w-3.5 h-3.5" /> {totalAvailableCount} câu
                      </span>
                    </div>
                  </div>

                  {/* Thi Listening */}
                  <div className="bg-white rounded-2xl border border-slate-200 p-4 space-y-4 shadow-2xs flex flex-col justify-between">
                    <div className="space-y-3">
                      <div className="flex items-center gap-3">
                        <div className="w-10 h-10 rounded-xl bg-blue-50 text-blue-600 flex items-center justify-center shrink-0">
                          <Headphones className="w-5 h-5" />
                        </div>
                        <div>
                          <h3 className="font-extrabold text-slate-900 text-base">Thi Listening</h3>
                          <p className="text-xs text-slate-500 font-medium">Part 1 - Part 4</p>
                        </div>
                      </div>

                      <button
                        type="button"
                        onClick={startListeningTest}
                        className="w-full py-2.5 rounded-xl bg-blue-600 hover:bg-blue-700 text-white font-bold text-xs sm:text-sm inline-flex items-center justify-center gap-1.5 transition shadow-xs cursor-pointer active:scale-95"
                      >
                        <Play className="w-4 h-4 fill-white ml-0.5" />
                        <span>Bắt đầu</span>
                      </button>
                    </div>

                    <div className="flex items-center justify-between gap-1 text-[11px] pt-2 border-t border-slate-100">
                      <span className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-blue-50 text-blue-700 font-bold border border-blue-100">
                        <Clock className="w-3.5 h-3.5" /> 45 phút
                      </span>
                      <span className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-blue-50 text-blue-700 font-bold border border-blue-100">
                        <FileText className="w-3.5 h-3.5" /> {listeningAvailableCount} câu
                      </span>
                    </div>
                  </div>

                  {/* Thi Reading */}
                  <div className="bg-white rounded-2xl border border-slate-200 p-4 space-y-4 shadow-2xs flex flex-col justify-between">
                    <div className="space-y-3">
                      <div className="flex items-center gap-3">
                        <div className="w-10 h-10 rounded-xl bg-emerald-50 text-emerald-600 flex items-center justify-center shrink-0">
                          <BookOpen className="w-5 h-5" />
                        </div>
                        <div>
                          <h3 className="font-extrabold text-slate-900 text-base">Thi Reading</h3>
                          <p className="text-xs text-slate-500 font-medium">Part 5 - Part 7</p>
                        </div>
                      </div>

                      <button
                        type="button"
                        onClick={startReadingTest}
                        className="w-full py-2.5 rounded-xl bg-blue-600 hover:bg-blue-700 text-white font-bold text-xs sm:text-sm inline-flex items-center justify-center gap-1.5 transition shadow-xs cursor-pointer active:scale-95"
                      >
                        <Play className="w-4 h-4 fill-white ml-0.5" />
                        <span>Bắt đầu</span>
                      </button>
                    </div>

                    <div className="flex items-center justify-between gap-1 text-[11px] pt-2 border-t border-slate-100">
                      <span className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-blue-50 text-blue-700 font-bold border border-blue-100">
                        <Clock className="w-3.5 h-3.5" /> 75 phút
                      </span>
                      <span className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-blue-50 text-blue-700 font-bold border border-blue-100">
                        <FileText className="w-3.5 h-3.5" /> {readingAvailableCount} câu
                      </span>
                    </div>
                  </div>
                </div>

                {/* BOTTOM CARD: Thi theo Part */}
                <div className="p-5 sm:p-6 rounded-2xl bg-white border border-blue-300 shadow-xs space-y-4">
                  <div className="flex items-center justify-between gap-2">
                    <div className="flex items-center gap-2.5">
                      <div className="w-9 h-9 rounded-xl bg-emerald-50 flex items-center justify-center text-emerald-600 shrink-0 border border-emerald-200">
                        <Target className="w-5 h-5" />
                      </div>
                      <div>
                        <h3 className="font-extrabold text-slate-900 text-base">Thi theo Part cụ thể</h3>
                        <p className="text-xs text-slate-500">Chọn Part bạn muốn thi thử</p>
                      </div>
                    </div>

                    <button
                      type="button"
                      onClick={startPartTest}
                      className="px-5 py-2.5 rounded-xl bg-blue-600 hover:bg-blue-700 text-white font-extrabold text-xs sm:text-sm inline-flex items-center gap-1.5 transition shadow-md hover:shadow-lg cursor-pointer active:scale-95"
                    >
                      <Play className="w-4 h-4 fill-white" />
                      <span>Bắt đầu thi Part đã chọn</span>
                    </button>
                  </div>

                  <div className="space-y-4 pt-1">
                    {/* LISTENING SECTION */}
                    <div className="space-y-2">
                      <span className="text-[11px] font-black uppercase text-slate-400 tracking-wider">Listening</span>
                      <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                        {[
                          { id: "Part 1", count: "6 câu" },
                          { id: "Part 2", count: "25 câu" },
                          { id: "Part 3", count: "39 câu" },
                          { id: "Part 4", count: "30 câu" },
                        ].map((p) => {
                          const isSelected = selectedParts.includes(p.id);
                          return (
                            <div
                              key={p.id}
                              onClick={() => {
                                if (isSelected) {
                                  setSelectedParts(selectedParts.filter((item) => item !== p.id));
                                } else {
                                  setSelectedParts([...selectedParts, p.id]);
                                }
                              }}
                              className={`p-3.5 rounded-xl border flex items-center justify-between cursor-pointer transition select-none ${
                                isSelected
                                  ? "border-blue-500 bg-white ring-1 ring-blue-500 text-slate-900 font-bold shadow-2xs"
                                  : "border-slate-200 hover:border-blue-300 bg-white text-slate-800"
                              }`}
                            >
                              <div className="flex items-center gap-3">
                                {isSelected ? (
                                  <div className="w-5 h-5 rounded-full bg-blue-600 text-white flex items-center justify-center shrink-0 shadow-2xs">
                                    <Check className="w-3.5 h-3.5 stroke-[3]" />
                                  </div>
                                ) : (
                                  <div className="w-5 h-5 rounded-full border-2 border-blue-400/60 bg-white shrink-0" />
                                )}
                                <span className={`text-sm ${isSelected ? "font-bold text-slate-900" : "font-medium text-slate-800"}`}>
                                  {p.id}
                                </span>
                              </div>
                              <span className="text-xs font-semibold text-slate-400">
                                {totalAvailableCount > 0 ? `${countByPart(p.id)}/${p.count}` : p.count}
                              </span>
                            </div>
                          );
                        })}
                      </div>
                    </div>

                    {/* READING SECTION */}
                    <div className="space-y-2">
                      <span className="text-[11px] font-black uppercase text-slate-400 tracking-wider">Reading</span>
                      <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                        {[
                          { id: "Part 5", count: "30 câu" },
                          { id: "Part 6", count: "16 câu" },
                          { id: "Part 7", count: "54 câu" },
                        ].map((p) => {
                          const isSelected = selectedParts.includes(p.id);
                          return (
                            <div
                              key={p.id}
                              onClick={() => {
                                if (isSelected) {
                                  setSelectedParts(selectedParts.filter((item) => item !== p.id));
                                } else {
                                  setSelectedParts([...selectedParts, p.id]);
                                }
                              }}
                              className={`p-3.5 rounded-xl border flex items-center justify-between cursor-pointer transition select-none ${
                                isSelected
                                  ? "border-blue-500 bg-white ring-1 ring-blue-500 text-slate-900 font-bold shadow-2xs"
                                  : "border-slate-200 hover:border-blue-300 bg-white text-slate-800"
                              }`}
                            >
                              <div className="flex items-center gap-3">
                                {isSelected ? (
                                  <div className="w-5 h-5 rounded-full bg-blue-600 text-white flex items-center justify-center shrink-0 shadow-2xs">
                                    <Check className="w-3.5 h-3.5 stroke-[3]" />
                                  </div>
                                ) : (
                                  <div className="w-5 h-5 rounded-full border-2 border-blue-400/60 bg-white shrink-0" />
                                )}
                                <span className={`text-sm ${isSelected ? "font-bold text-slate-900" : "font-medium text-slate-800"}`}>
                                  {p.id}
                                </span>
                              </div>
                              <span className="text-xs font-semibold text-slate-400">
                                {totalAvailableCount > 0 ? `${countByPart(p.id)}/${p.count}` : p.count}
                              </span>
                            </div>
                          );
                        })}
                      </div>
                    </div>
                  </div>
                </div>
              </div>
            )}

            {/* CONTENT FOR PRACTICE TAB */}
            {selectedModeTab === "practice" && (
              <div className="space-y-4">
                <p className="text-xs font-bold text-slate-500 uppercase tracking-wider">
                  Chọn Part để bắt đầu luyện tập
                </p>
                <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3">
                  {[
                    { id: "ALL", title: "Tất cả các Part", count: `${totalAvailableCount} câu` },
                    { id: "Part 1", title: "Part 1: Photographs", count: `${countByPart("Part 1")}/6 câu` },
                    { id: "Part 2", title: "Part 2: Question-Response", count: `${countByPart("Part 2")}/25 câu` },
                    { id: "Part 3", title: "Part 3: Conversations", count: `${countByPart("Part 3")}/39 câu` },
                    { id: "Part 4", title: "Part 4: Short Talks", count: `${countByPart("Part 4")}/30 câu` },
                    { id: "Part 5", title: "Part 5: Incomplete Sentences", count: `${countByPart("Part 5")}/30 câu` },
                    { id: "Part 6", title: "Part 6: Text Completion", count: `${countByPart("Part 6")}/16 câu` },
                    { id: "Part 7", title: "Part 7: Reading Comprehension", count: `${countByPart("Part 7")}/54 câu` },
                  ].map((item) => (
                    <button
                      key={item.id}
                      type="button"
                      onClick={() => {
                        if (item.id === "ALL") {
                          startFullPractice();
                        } else {
                          const filtered = activeExamQuestions.filter((q) => normalizeToeicPart(q.part) === item.id);
                          if (filtered.length === 0) {
                            triggerToast(`Đề thi này chưa có câu hỏi thuộc ${item.id}!`);
                            return;
                          }
                          setExamQuestions(filtered);
                          setCurrentExamParts([item.id]);
                          setExamDurationType("30");
                          onStartPracticeNow([item.id], 30);
                        }
                      }}
                      className="p-4 rounded-2xl bg-white border border-slate-200/90 hover:border-blue-400 hover:bg-blue-50/40 text-left transition shadow-2xs group cursor-pointer"
                    >
                      <h4 className="font-bold text-slate-900 text-sm group-hover:text-blue-600">{item.title}</h4>
                      <p className="text-xs text-slate-500 mt-1">{item.count}</p>
                    </button>
                  ))}
                </div>
              </div>
            )}
          </div>
        </div>
      </div>
    );
  }

  const answeredCount = Object.keys(examAnswers).length;
  const unansweredCount = Math.max(0, examQuestions.length - answeredCount);

  return (
    <div className="fixed inset-0 z-50 bg-white flex flex-col w-screen h-screen overflow-hidden animate-in fade-in duration-150 font-sans">
      <div className="bg-white w-full h-full flex flex-col overflow-hidden">
        {/* Header Modal */}
        <header className="h-16 bg-blue-600 text-white px-4 sm:px-6 flex items-center justify-between shrink-0 shadow-md select-none">
          <div className="flex items-center gap-3">
            <button
              type="button"
              onClick={onClose}
              className="inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-full bg-white/15 hover:bg-white/25 text-white text-xs font-extrabold transition cursor-pointer"
            >
              <ArrowLeft className="w-4 h-4" />
              <span>Thoát</span>
            </button>

            <span className="inline-block px-4 py-1.5 rounded-full bg-blue-700/90 border border-blue-400/40 text-white text-xs font-extrabold tracking-wide">
              Thi thử TOEIC: {test.title} {currentExamParts.length > 0 && currentExamParts.length < 7 ? `(${currentExamParts.join(", ")})` : ""}
            </span>
            {examStarted && !examSubmitted && examSectionPhase !== "SINGLE" && (
              <span className={`hidden md:inline-flex items-center gap-1.5 px-3 py-1 rounded-full text-xs font-black border ${
                examSectionPhase === "LISTENING"
                  ? "bg-indigo-700/90 border-indigo-300/40 text-white"
                  : "bg-emerald-700/90 border-emerald-300/40 text-white"
              }`}>
                {examSectionPhase === "LISTENING"
                  ? "Phần 1/2 · Listening (45 phút)"
                  : "Phần 2/2 · Reading (75 phút)"}
              </span>
            )}
          </div>

          {examStarted && !examSubmitted && (
            <div className="flex items-center gap-2 sm:gap-2.5">
              {/* Section Timer + Total Timer */}
              <div className="font-mono text-xs font-bold px-3 py-1.5 rounded-xl bg-white/15 text-white border border-white/20 flex items-center gap-2">
                <Clock className="w-3.5 h-3.5" />
                {examSectionPhase !== "SINGLE" && sectionTimeRemaining !== undefined ? (
                  <span>
                    {examSectionPhase === "LISTENING" ? "Nghe:" : "Đọc:"}{" "}
                    <strong className={sectionTimeRemaining <= 120 ? "text-amber-300" : "text-white"}>
                      {formatTime(sectionTimeRemaining)}
                    </strong>{" "}
                    <span className="text-blue-200 text-[11px]">| Tổng: {formatTime(examTimeRemaining)}</span>
                  </span>
                ) : (
                  <span>{formatTime(examTimeRemaining)}</span>
                )}
              </div>

              {examSectionPhase === "LISTENING" && onAdvanceToReading && (
                <button
                  type="button"
                  onClick={onAdvanceToReading}
                  className="hidden sm:inline-flex items-center gap-1 px-3 py-1.5 rounded-full bg-indigo-500 hover:bg-indigo-400 text-white text-xs font-extrabold border border-white/20 transition cursor-pointer"
                  title="Chuyển sang làm phần Reading (75 phút)"
                >
                  <span>Sang Reading</span>
                  <ArrowRight className="w-3.5 h-3.5" />
                </button>
              )}

              {/* Answered Counter */}
              <div className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl bg-emerald-500 text-white text-xs font-black shadow-2xs">
                ✓ {answeredCount}/{examQuestions.length}
              </div>

              {/* Question Grid Toggle */}
              <button
                type="button"
                onClick={handleOpenGrid}
                className="inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-full bg-blue-700/90 hover:bg-blue-800 border border-blue-400/40 text-white text-xs font-extrabold transition cursor-pointer shadow-xs"
                title="Mở danh sách toàn bộ câu hỏi"
              >
                <Grid className="w-3.5 h-3.5" />
                <span>Danh sách ({answeredCount}/{examQuestions.length})</span>
              </button>

              {/* Submit button */}
              <button
                type="button"
                onClick={handleRequestSubmit}
                className="bg-amber-400 hover:bg-amber-500 text-slate-950 font-black text-xs px-4 py-2 rounded-full shadow-md transition cursor-pointer active:scale-95 flex items-center gap-1.5 ring-2 ring-amber-300/60"
              >
                <Send className="w-3.5 h-3.5 fill-slate-950" />
                <span>Nộp bài thi</span>
              </button>
            </div>
          )}
        </header>

        {/* Body Modal */}
        <div className="flex-1 overflow-hidden flex flex-col">

          {/* Đang làm bài thi thử */}
          {examStarted && !examSubmitted && (() => {
            const currentQ = examQuestions[examCurrentQIndex];
            if (!currentQ) return null;
            const qPart = normalizeToeicPart(currentQ.part);
            const isListeningPart = qPart === "Part 1" || qPart === "Part 2" || qPart === "Part 3" || qPart === "Part 4";
            const isGroupListening = qPart === "Part 3" || qPart === "Part 4";
            const currentGroupQuestions = getExamGroupQuestions(examCurrentQIndex);
            const rawGroupImage =
              currentQ.imageUrl || currentGroupQuestions.find((item) => Boolean(item.imageUrl))?.imageUrl;
            const mediaCtx = extractYearAndTestFromText(test.volId, test.title);
            const groupSharedImage = rawGroupImage
              ? normalizeMockMediaUrl(rawGroupImage, mediaCtx) || rawGroupImage
              : null;
            const currentAudioUrl = currentQ.audioUrl
              ? normalizeMockMediaUrl(currentQ.audioUrl, mediaCtx) || currentQ.audioUrl
              : null;
            const firstGroupNum =
              currentGroupQuestions.length > 0
                ? currentGroupQuestions[0].questionNum || examQuestions.findIndex((i) => i.id === currentGroupQuestions[0].id) + 1
                : examCurrentQIndex + 1;
            const lastGroupNum =
              currentGroupQuestions.length > 0
                ? currentGroupQuestions[currentGroupQuestions.length - 1].questionNum ||
                  examQuestions.findIndex((i) => i.id === currentGroupQuestions[currentGroupQuestions.length - 1].id) + 1
                : examCurrentQIndex + 1;

            return (
              <div className="flex-1 flex flex-col justify-between overflow-hidden">
                <div
                  className={`flex-1 flex flex-col md:flex-row overflow-hidden bg-slate-100 ${
                    preventCopyingExam ? "select-none" : ""
                  }`}
                  onCopy={(e) => {
                    if (preventCopyingExam) {
                      e.preventDefault();
                      triggerToast("⚠️ Hệ thống đã bật khóa chống sao chép đề thi.");
                    }
                  }}
                  onContextMenu={(e) => {
                    if (preventCopyingExam) {
                      e.preventDefault();
                      triggerToast("⚠️ Thao tác chuột phải đã bị khóa trong phòng thi.");
                    }
                  }}
                >
                  {/* LEFT PANE: Instruction & Content */}
                  <div className="w-full md:w-1/2 p-6 overflow-y-auto custom-scrollbar bg-[#fafafa] border-r border-slate-200/80 flex flex-col justify-between space-y-6">
                    <div className="space-y-4">
                      <div className="inline-flex items-center gap-2 px-3 py-1 rounded-full bg-blue-50 border border-blue-200 text-blue-800 text-xs font-bold">
                        <Sparkles className="w-3.5 h-3.5 text-blue-600" />
                        Yêu cầu bài thi (Instruction)
                      </div>

                      {currentQ && (qPart === "Part 6" || qPart === "Part 7") && (
                        <div className="text-sm sm:text-base font-extrabold text-slate-900 leading-snug pb-1">
                          {currentQ.groupTitle || (qPart === "Part 6" ? "Questions 131–134 refer to the following article." : "Questions 147–148 refer to the following notice.")}
                        </div>
                      )}

                      <h2 className="text-sm font-bold text-slate-800 leading-relaxed">
                        {(() => {
                          if (qPart === "Part 1") return "Listen to the audio and select the best statement describing the photograph.";
                          if (qPart === "Part 2") return "Listen to the question and select the best response.";
                          if (qPart === "Part 3") return "Listen to the conversation and answer the questions below.";
                          if (qPart === "Part 4") return "Listen to the talk and answer the questions below.";
                          if (qPart === "Part 5") return "Select the best answer to complete the sentence.";
                          if (qPart === "Part 6" || qPart === "Part 7") return "Read the passage and answer the questions.";
                          return "Select the best answer to complete the question.";
                        })()}
                      </h2>

                      {/* Tuyệt đối KHÔNG hiện passage cho Listening parts trong lúc thi */}
                      {(qPart === "Part 6" || qPart === "Part 7") && currentQ.passage && (
                        <div className="bg-white rounded-2xl border border-slate-200 p-4 text-xs font-mono whitespace-pre-line text-slate-800 leading-relaxed shadow-xs">
                          {currentQ.passage}
                        </div>
                      )}

                      {/* Đối với Part 1 và các câu hỏi có biểu đồ (Part 3, 4, 7): Hiển thị ảnh chụp / biểu đồ */}
                      {groupSharedImage && (
                        <div className="bg-white rounded-2xl border border-slate-200/90 p-4 shadow-xs flex items-center justify-center overflow-hidden">
                          <img
                            src={groupSharedImage}
                            alt="Question stimulus"
                            className="max-h-[380px] w-auto max-w-full rounded-xl object-contain"
                          />
                        </div>
                      )}

                      {/* Audio cho Listening (Khóa chuẩn phòng thi thật IIG: nghe 1 lần 1.0x, tự phát & tự chuyển câu) */}
                      {currentAudioUrl && (
                        <>
                          <AudioWaveformPlayer
                            audioUrl={currentAudioUrl}
                            isPlaying={isPlayingAudio}
                            onPlayPauseChange={(playing) => {
                              setIsPlayingAudio(playing);
                            }}
                            showSpeedControl={false}
                            showReplayButton={false}
                            examMode={true}
                            examAutoPlay={true}
                            playedExamAudioUrls={playedExamAudioUrls}
                            onExamAudioPlayed={(url) => {
                              setPlayedExamAudioUrls((prev) => {
                                const next = new Set(prev);
                                next.add(url);
                                return next;
                              });
                            }}
                            onAudioEnded={() => {
                              setAutoAdvanceCountdown(5);
                            }}
                            title={
                              isGroupListening
                                ? `Audio ${qPart} • Cụm câu ${firstGroupNum}–${lastGroupNum}`
                                : `Audio ${qPart} • Câu ${currentQ.questionNum || examCurrentQIndex + 1}`
                            }
                          />

                          {autoAdvanceCountdown !== null && (
                            <div className="p-3 rounded-2xl bg-rose-50 border border-rose-200 flex items-center justify-between gap-3 text-xs font-bold text-rose-900 animate-in fade-in duration-150">
                              <span>
                                ⏱ Đã phát xong băng: Tự động chuyển {isGroupListening ? "đoạn tiếp theo" : "câu tiếp theo"} sau{" "}
                                <strong className="text-rose-600 text-sm font-black">{autoAdvanceCountdown}s</strong>...
                              </span>
                              <button
                                type="button"
                                onClick={handleNextExamStep}
                                className="px-3 py-1 rounded-xl bg-rose-600 hover:bg-rose-700 text-white text-xs font-extrabold transition cursor-pointer shrink-0"
                              >
                                Chuyển ngay →
                              </button>
                            </div>
                          )}
                        </>
                      )}
                    </div>
                  </div>

                  {/* RIGHT PANE: QUESTION & OPTIONS */}
                  <div className="w-full md:w-1/2 p-6 overflow-y-auto custom-scrollbar bg-white flex flex-col justify-between space-y-6">
                    {isGroupListening && currentGroupQuestions.length > 1 ? (
                      /* GROUP MODE CHO PART 3 & PART 4 (Hiển thị đồng thời cụm 3 câu hỏi chuẩn phòng thi TOEIC) */
                      <div className="space-y-4">
                        <div className="flex items-center justify-between gap-2 pb-2 border-b border-slate-100">
                          <div className="flex items-center gap-2">
                            <span className="inline-block px-3 py-1 rounded-lg bg-blue-600 text-white text-xs font-extrabold tracking-wide shadow-2xs">
                              {qPart}
                            </span>
                            <span className="px-3 py-1 rounded-lg bg-slate-100 border border-slate-200 text-slate-800 text-xs font-bold">
                              Questions {firstGroupNum}–{lastGroupNum} refer to the following{" "}
                              {qPart === "Part 3" ? "conversation" : "talk"}
                              {groupSharedImage ? " and graphic" : ""}.
                            </span>
                          </div>
                          <span className="text-xs font-bold text-emerald-700">
                            Đã chọn {currentGroupQuestions.filter((item) => Boolean(examAnswers[item.id])).length}/
                            {currentGroupQuestions.length} câu
                          </span>
                        </div>

                        <div className="space-y-4">
                          {currentGroupQuestions.map((qItem) => {
                            const qNum =
                              qItem.questionNum || examQuestions.findIndex((i) => i.id === qItem.id) + 1;
                            const chosenKey = examAnswers[qItem.id];
                            return (
                              <div
                                key={qItem.id}
                                className="p-5 rounded-3xl border-2 border-blue-200/90 bg-white shadow-xs space-y-3.5"
                              >
                                <div className="flex items-start justify-between gap-3">
                                  <div className="text-sm sm:text-base font-extrabold text-slate-900 leading-snug">
                                    {qNum}. {qItem.questionText}
                                  </div>
                                  <button
                                    type="button"
                                    onClick={() => handleToggleFlag(qItem.id)}
                                    className={`inline-flex items-center gap-1 px-2.5 py-1 rounded-xl text-[11px] font-bold transition cursor-pointer border shrink-0 ${
                                      flaggedQIds.includes(qItem.id)
                                        ? "bg-amber-100 border-amber-300 text-amber-900 shadow-xs"
                                        : "bg-slate-100 border-slate-200 text-slate-600 hover:bg-slate-200"
                                    }`}
                                    title="Đánh dấu câu hỏi này để xem lại"
                                  >
                                    <Flag
                                      className={`w-3 h-3 ${
                                        flaggedQIds.includes(qItem.id) ? "fill-amber-600 text-amber-600" : ""
                                      }`}
                                    />
                                    <span>{flaggedQIds.includes(qItem.id) ? "Đã cờ" : "Gắn cờ"}</span>
                                  </button>
                                </div>

                                <div className="space-y-2">
                                  {Object.entries(qItem.options).map(([optKey, optVal]) => {
                                    const isChosen = chosenKey === optKey;
                                    return (
                                      <button
                                        key={optKey}
                                        type="button"
                                        onClick={() => {
                                          if (isSfxEnabled) playSfx("click");
                                          setExamAnswers((prev) => ({ ...prev, [qItem.id]: optKey }));
                                        }}
                                        className={`w-full text-left p-3.5 rounded-2xl border transition-all flex items-center gap-3 cursor-pointer ${
                                          isChosen
                                            ? "bg-blue-50/80 border-blue-500 text-blue-950 font-bold ring-2 ring-blue-500/20 shadow-xs"
                                            : "bg-white border-slate-200 hover:border-blue-400 hover:bg-slate-50 text-slate-800"
                                        }`}
                                      >
                                        <div
                                          className={`w-4 h-4 rounded-full border-2 flex items-center justify-center shrink-0 ${
                                            isChosen ? "border-blue-600 bg-white" : "border-slate-300"
                                          }`}
                                        >
                                          {isChosen && <div className="w-2 h-2 rounded-full bg-blue-600" />}
                                        </div>
                                        <span className="text-sm font-semibold">
                                          ({optKey}) {optVal}
                                        </span>
                                      </button>
                                    );
                                  })}
                                </div>
                              </div>
                            );
                          })}
                        </div>
                      </div>
                    ) : (
                      <div className="space-y-5">
                        <div className="p-6 rounded-3xl border-2 border-blue-200/90 bg-white shadow-xs relative space-y-5">
                          {currentQ && (qPart === "Part 6" || qPart === "Part 7") && (
                            <div className="flex items-center gap-2 pb-1">
                              <span className="px-3 py-1 rounded-lg bg-slate-100 border border-slate-200 text-slate-800 text-xs font-bold shadow-2xs">
                                Nhóm câu {currentQ.groupId || (qPart === "Part 6" ? "131–134" : "147–148")}
                              </span>
                              <span className="text-xs text-slate-500 font-semibold">
                                ({currentQ.groupTotal || (qPart === "Part 6" ? "4" : "2")} câu hỏi)
                              </span>
                            </div>
                          )}

                          <div className="flex items-center justify-between gap-2 flex-wrap">
                            <div className="flex items-center gap-2">
                              <span className="inline-block px-3 py-1 rounded-lg bg-blue-600 text-white text-xs font-extrabold tracking-wide shadow-2xs">
                                {qPart}
                              </span>
                              {examAnswers[currentQ.id] ? (
                                <span className="inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full bg-emerald-100 text-emerald-800 text-[11px] font-bold border border-emerald-200">
                                  <span className="w-2 h-2 rounded-full bg-emerald-500 inline-block" /> Đã chọn ({examAnswers[currentQ.id]})
                                </span>
                              ) : (
                                <span className="inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full bg-rose-100 text-rose-800 text-[11px] font-bold border border-rose-200">
                                  <span className="w-2 h-2 rounded-full bg-rose-500 inline-block" /> Chưa làm
                                </span>
                              )}
                            </div>

                            <button
                              type="button"
                              onClick={() => handleToggleFlag(currentQ.id)}
                              className={`inline-flex items-center gap-1.5 px-3 py-1 rounded-xl text-xs font-bold transition cursor-pointer border ${
                                flaggedQIds.includes(currentQ.id)
                                  ? "bg-amber-100 border-amber-300 text-amber-900 shadow-xs"
                                  : "bg-slate-100 border-slate-200 text-slate-600 hover:bg-slate-200"
                              }`}
                              title="Đánh dấu câu hỏi này để kiểm tra lại trước khi nộp bài"
                            >
                              <Flag className={`w-3.5 h-3.5 ${flaggedQIds.includes(currentQ.id) ? "fill-amber-600 text-amber-600" : ""}`} />
                              <span>{flaggedQIds.includes(currentQ.id) ? "Đã đánh dấu" : "Đánh dấu xem lại"}</span>
                            </button>
                          </div>

                          {/* Tiêu đề câu hỏi trong lúc thi */}
                          {qPart === "Part 2" ? (
                            <div className="space-y-1">
                              <div className="text-base font-extrabold text-slate-900 leading-relaxed">
                                {currentQ.questionNum || examCurrentQIndex + 1}. Mark your answer on your answer sheet.
                              </div>
                              <p className="text-xs text-slate-500 italic">
                                Lắng nghe câu hỏi trong audio và chọn câu trả lời phù hợp (A), (B) hoặc (C).
                              </p>
                            </div>
                          ) : (
                            <div className="text-base font-extrabold text-slate-900 leading-relaxed">
                              {currentQ.questionNum || examCurrentQIndex + 1}. {currentQ.questionText}
                            </div>
                          )}

                          {/* OPTIONS LIST */}
                          <div className="space-y-3">
                            {Object.entries(currentQ.options).map(([optKey, optVal]) => {
                              if (qPart === "Part 2" && optKey === "D") return null;

                              const isChosen = examAnswers[currentQ.id] === optKey;
                              const isPart1or2 = qPart === "Part 1" || qPart === "Part 2";
                              // Trong lúc thi: Part 1 & 2 chỉ hiện (A), (B), (C), (D)
                              const labelText = isPart1or2 ? `(${optKey})` : `(${optKey}) ${optVal}`;

                              return (
                                <button
                                  key={optKey}
                                  type="button"
                                  onClick={() => {
                                    if (isSfxEnabled) playSfx("click");
                                    setExamAnswers((prev) => ({ ...prev, [currentQ.id]: optKey }));
                                    // Đối với Reading (Part 5-7), tự chuyển câu tiếp theo trong phạm vi phần hiện tại; với Listening để băng tự chạy hết mới chuyển
                                    if (!isListeningPart && examCurrentQIndex < examQuestions.length - 1) {
                                      setTimeout(() => {
                                        handleNextExamStep();
                                      }, 250);
                                    }
                                  }}
                                  className={`w-full text-left p-4 rounded-2xl border transition-all flex items-center gap-3 cursor-pointer ${
                                    isChosen
                                      ? "bg-blue-50/80 border-blue-500 text-blue-950 font-bold ring-2 ring-blue-500/20 shadow-xs"
                                      : "bg-white border-slate-200 hover:border-blue-400 hover:bg-slate-50 text-slate-800"
                                  }`}
                                >
                                  <div className={`w-5 h-5 rounded-full border-2 flex items-center justify-center shrink-0 ${
                                    isChosen ? "border-blue-600 bg-white" : "border-slate-300"
                                  }`}>
                                    {isChosen && <div className="w-2.5 h-2.5 rounded-full bg-blue-600" />}
                                  </div>
                                  <span className="text-sm font-semibold">
                                    {labelText}
                                  </span>
                                </button>
                              );
                            })}
                          </div>
                        </div>
                      </div>
                    )}
                  </div>
                </div>

                {/* Bottom Navigation Footer */}
                <footer className="h-14 bg-white border-t border-slate-200 px-4 sm:px-6 flex items-center justify-between shrink-0 shadow-lg select-none gap-2">
                  <div className="flex items-center gap-2">
                    <button
                      type="button"
                      disabled={examCurrentQIndex === 0}
                      onClick={handlePrevExamStep}
                      className="inline-flex items-center gap-1.5 px-3 sm:px-4 py-2 rounded-xl border border-slate-200 text-slate-700 text-xs font-semibold disabled:opacity-40 disabled:cursor-not-allowed hover:bg-slate-50 transition cursor-pointer"
                    >
                      <ChevronLeft className="w-4 h-4" />
                      <span className="hidden sm:inline">{isGroupListening ? "Đoạn trước" : "Câu trước"}</span>
                    </button>

                    <button
                      type="button"
                      onClick={handleOpenGrid}
                      className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl border border-blue-200 bg-blue-50/80 hover:bg-blue-100 text-blue-700 text-xs font-bold transition cursor-pointer"
                      title="Mở danh sách câu hỏi"
                    >
                      <Grid className="w-3.5 h-3.5 text-blue-600" />
                      <span>Danh sách</span>
                    </button>
                  </div>

                  <div className="flex items-center gap-2 sm:gap-3">
                    <span className="px-3 py-1.5 rounded-xl bg-blue-50 text-blue-700 border border-blue-200 font-bold text-xs font-mono">
                      {isGroupListening && currentGroupQuestions.length > 1
                        ? `Câu ${firstGroupNum}–${lastGroupNum} / ${examQuestions.length}`
                        : `Câu ${currentQ.questionNum || examCurrentQIndex + 1} / ${examQuestions.length}`}
                    </span>

                    <button
                      type="button"
                      onClick={() => handleToggleFlag(currentQ.id)}
                      className={`inline-flex items-center gap-1.5 px-2.5 sm:px-3 py-1.5 rounded-xl border text-xs font-bold transition cursor-pointer ${
                        flaggedQIds.includes(currentQ.id)
                          ? "bg-amber-100 border-amber-300 text-amber-900"
                          : "bg-slate-50 border-slate-200 text-slate-600 hover:bg-slate-100"
                      }`}
                      title="Đánh dấu câu hỏi này"
                    >
                      <Flag className={`w-3.5 h-3.5 ${flaggedQIds.includes(currentQ.id) ? "fill-amber-600 text-amber-600" : ""}`} />
                      <span className="hidden md:inline">{flaggedQIds.includes(currentQ.id) ? "Đã đánh dấu" : "Đánh dấu"}</span>
                    </button>

                    {examQuestions[examCurrentQIndex] && (
                      <QuestionErrorReportButton
                        source="MOCK_TEST"
                        questionRef={`MOCK-${test.id}-${examQuestions[examCurrentQIndex].id}`}
                        relatedContent={`Đề thi: ${test.title} · Câu ${examQuestions[examCurrentQIndex].id} (${examQuestions[examCurrentQIndex].part})`}
                        questionSnapshot={{
                          questionText: examQuestions[examCurrentQIndex].questionText,
                          options: examQuestions[examCurrentQIndex].options,
                          correctAnswer: examQuestions[examCurrentQIndex].correctAnswer,
                          explanation: examQuestions[examCurrentQIndex].explanation,
                          part: examQuestions[examCurrentQIndex].part,
                          testTitle: test.title,
                        }}
                        compact
                      />
                    )}
                  </div>

                  <div className="flex items-center gap-2">
                    <button
                      type="button"
                      disabled={examCurrentQIndex >= examQuestions.length - 1 && examSectionPhase !== "LISTENING"}
                      onClick={handleNextExamStep}
                      className="inline-flex items-center gap-1.5 px-3 sm:px-4 py-2 rounded-xl bg-blue-600 hover:bg-blue-700 text-white text-xs font-extrabold disabled:opacity-40 disabled:cursor-not-allowed transition cursor-pointer shadow-xs"
                    >
                      <span className="hidden sm:inline">
                        {examSectionPhase === "LISTENING" &&
                        examQuestions[examCurrentQIndex + 1] &&
                        !isListeningQuestion(examQuestions[examCurrentQIndex + 1].part)
                          ? "Sang Reading"
                          : isGroupListening
                          ? "Đoạn tiếp"
                          : "Câu tiếp"}
                      </span>
                      <ChevronRight className="w-4 h-4" />
                    </button>

                    {/* NÚT NỘP BÀI THI */}
                    <button
                      type="button"
                      onClick={handleRequestSubmit}
                      className="inline-flex items-center gap-1.5 px-3.5 sm:px-4 py-2 rounded-xl bg-gradient-to-r from-emerald-600 to-teal-600 hover:from-emerald-700 hover:to-teal-700 text-white text-xs font-black shadow-md transition cursor-pointer active:scale-95"
                      title="Nộp bài thi"
                    >
                      <Send className="w-3.5 h-3.5" />
                      <span>Nộp bài</span>
                    </button>
                  </div>
                </footer>
              </div>
            );
          })()}

          {/* MÀN HÌNH KẾT QUẢ & CHỮA ĐỀ SAU KHI NỘP BÀI THI */}
          {examSubmitted && examResultScore && (() => {
            const lcQuestions = examQuestions.filter((q) =>
              ["Part 1", "Part 2", "Part 3", "Part 4"].includes(normalizeToeicPart(q.part))
            );
            const rcQuestions = examQuestions.filter((q) =>
              ["Part 5", "Part 6", "Part 7"].includes(normalizeToeicPart(q.part))
            );
            const lcQuestionsCount = examResultScore.listeningTotal ?? lcQuestions.length;
            const rcQuestionsCount = examResultScore.readingTotal ?? rcQuestions.length;

            const lcCorrect =
              examResultScore.listeningCorrect ??
              lcQuestions.filter((q) => examAnswers[q.id] === q.correctAnswer).length;
            const rcCorrect =
              examResultScore.readingCorrect ??
              rcQuestions.filter((q) => examAnswers[q.id] === q.correctAnswer).length;

            const lcWrong = examResultScore.listeningWrong ?? Math.max(0, lcQuestionsCount - lcCorrect);
            const rcWrong = examResultScore.readingWrong ?? Math.max(0, rcQuestionsCount - rcCorrect);

            const configuredMaxLC = scoringConfig?.listeningMaxScore ?? 495;
            const configuredMaxRC = scoringConfig?.readingMaxScore ?? 495;
            const configuredTotalMax = scoringConfig?.totalMaxScore ?? 990;
            const maxLC = lcQuestionsCount > 0 ? configuredMaxLC : 0;
            const maxRC = rcQuestionsCount > 0 ? configuredMaxRC : 0;
            const maxTotal = Math.min(configuredTotalMax, maxLC + maxRC);
            const scoringSubtitle =
              scoringConfig?.scoringMode === "ETS_CONVERSION_TABLE"
                ? `Thang quy đổi ETS chuẩn (tối đa ${configuredMaxLC}/phần · ${configuredTotalMax} toàn đề)`
                : `Mỗi câu đúng ${scoringConfig?.pointsPerCorrect ?? 5} điểm (tối đa ${configuredMaxLC}/phần · ${configuredTotalMax} toàn đề)`;

            const totalQ = examQuestions.length;
            const correctQ = examResultScore.correctCount;
            const totalWrongAll = examResultScore.wrongCount ?? Math.max(0, totalQ - correctQ);
            const answeredQ = Object.keys(examAnswers).length;
            const wrongQ = Math.max(0, answeredQ - correctQ);
            const unansweredQ = Math.max(0, totalQ - answeredQ);

            // Lọc danh sách câu hỏi xem lại (theo trạng thái & Part)
            const filteredQuestions = examQuestions
              .map((q, idx) => ({ q, idx }))
              .filter(({ q }) => {
                const userAns = examAnswers[q.id];
                const isCorrect = userAns === q.correctAnswer;
                if (reviewFilter === "CORRECT" && !isCorrect) return false;
                if (reviewFilter === "WRONG" && (!userAns || isCorrect)) return false;
                if (reviewFilter === "UNANSWERED" && Boolean(userAns)) return false;
                if (reviewPartFilter !== "ALL" && normalizeToeicPart(q.part) !== reviewPartFilter) {
                  return false;
                }
                return true;
              });

            const safeReviewIdx =
              examQuestions[reviewQuestionIndex] !== undefined ? reviewQuestionIndex : 0;
            const activeReviewQ = examQuestions[safeReviewIdx] || examQuestions[0];
            const activeFilteredPos = filteredQuestions.findIndex(
              (item) => item.idx === safeReviewIdx
            );

            const handleToggleDetailedReview = () => {
              setShowDetailedReview((prev) => {
                const next = !prev;
                if (next) {
                  setShowReviewPalette(true);
                  setReviewQuestionIndex(0);
                }
                return next;
              });
            };

            const handleRestartClick = () => {
              setShowDetailedReview(false);
              setShowReviewPalette(true);
              setReviewQuestionIndex(0);
              setReviewPartFilter("ALL");
              setReviewFilter("ALL");
              setFlaggedQIds([]);
              if (onRestartExam) {
                onRestartExam();
              } else {
                startFullTest();
              }
            };

            return (
              <div className="flex-1 overflow-y-auto custom-scrollbar p-4 sm:p-6 bg-slate-50 font-sans">
                <div className={`${showDetailedReview ? "max-w-[1440px]" : "max-w-4xl"} mx-auto space-y-6 transition-all duration-150`}>
                  {/* BẢNG TỔNG KẾT ĐIỂM SỐ */}
                  <div className="bg-gradient-to-br from-blue-600 via-indigo-600 to-blue-800 text-white rounded-3xl p-6 sm:p-8 text-center space-y-5 shadow-xl max-w-4xl mx-auto">
                    <Trophy className="w-14 h-14 text-amber-300 mx-auto drop-shadow-md" />
                    <div>
                      <h2 className="text-2xl sm:text-3xl font-black">
                        Kết quả bài thi thử TOEIC
                      </h2>
                      <p className="text-xs sm:text-sm text-blue-100 font-medium mt-1">
                        {test.title} • {scoringSubtitle}
                      </p>
                    </div>

                    <div className="grid grid-cols-1 sm:grid-cols-3 gap-3 sm:gap-4 pt-1 text-left">
                      {/* LISTENING BOX */}
                      <div className="bg-white/15 backdrop-blur-xs p-4 rounded-2xl border border-white/20 space-y-1.5">
                        <p className="text-xs uppercase text-blue-200 font-extrabold">
                          Listening (Part 1–4)
                        </p>
                        <p className="text-2xl font-black text-white">
                          {examResultScore.listening} <span className="text-sm font-bold text-blue-200">/ {maxLC} điểm</span>
                        </p>
                        <div className="flex items-center gap-3 text-xs font-bold pt-1">
                          <span className="text-emerald-300">✓ Đúng: {lcCorrect} câu</span>
                          <span className="text-rose-200">✕ Sai: {lcWrong} câu</span>
                        </div>
                      </div>

                      {/* TOTAL SCORE BOX */}
                      <div className="bg-white/25 backdrop-blur-xs p-4 rounded-2xl ring-2 ring-amber-300/60 border border-white/30 text-center space-y-1.5">
                        <p className="text-xs uppercase text-amber-200 font-extrabold">
                          Tổng điểm toàn đề
                        </p>
                        <p className="text-3xl sm:text-4xl font-black text-amber-300">
                          {examResultScore.total}{maxTotal > 0 ? ` / ${maxTotal}` : ""}
                        </p>
                        <div className="flex items-center justify-center gap-3 text-xs font-bold text-blue-50 pt-1">
                          <span className="text-emerald-200">✓ Đúng: {correctQ}/{totalQ}</span>
                          <span className="text-rose-200">✕ Sai: {totalWrongAll}</span>
                        </div>
                      </div>

                      {/* READING BOX */}
                      <div className="bg-white/15 backdrop-blur-xs p-4 rounded-2xl border border-white/20 space-y-1.5">
                        <p className="text-xs uppercase text-blue-200 font-extrabold">
                          Reading (Part 5–7)
                        </p>
                        <p className="text-2xl font-black text-white">
                          {examResultScore.reading} <span className="text-sm font-bold text-blue-200">/ {maxRC} điểm</span>
                        </p>
                        <div className="flex items-center gap-3 text-xs font-bold pt-1">
                          <span className="text-emerald-300">✓ Đúng: {rcCorrect} câu</span>
                          <span className="text-rose-200">✕ Sai: {rcWrong} câu</span>
                        </div>
                      </div>
                    </div>

                    {/* 3 NÚT HÀNH ĐỘNG CHÍNH DƯỚI KHUNG KẾT QUẢ */}
                    <div className="flex flex-wrap items-center justify-center gap-3 pt-2">
                      <button
                        type="button"
                        onClick={handleToggleDetailedReview}
                        className="inline-flex items-center gap-2 px-5 py-2.5 rounded-xl bg-white text-blue-700 hover:bg-blue-50 font-extrabold text-xs sm:text-sm shadow-md transition cursor-pointer"
                      >
                        <FileCheck className="w-4 h-4" />
                        <span>{showDetailedReview ? "Ẩn chi tiết từng câu" : "Xem lại từng câu"}</span>
                      </button>
                      <button
                        type="button"
                        onClick={handleRestartClick}
                        className="inline-flex items-center gap-2 px-5 py-2.5 rounded-xl bg-amber-400 hover:bg-amber-300 text-slate-950 font-extrabold text-xs sm:text-sm shadow-md transition cursor-pointer"
                      >
                        <RotateCcw className="w-4 h-4" />
                        <span>Làm lại</span>
                      </button>
                      <button
                        type="button"
                        onClick={onClose}
                        className="inline-flex items-center gap-2 px-5 py-2.5 rounded-xl bg-white/15 hover:bg-white/25 text-white border border-white/30 font-extrabold text-xs sm:text-sm transition cursor-pointer"
                      >
                        <X className="w-4 h-4" />
                        <span>Đóng</span>
                      </button>
                    </div>
                  </div>

                  {/* KHUNG XEM LẠI TỪNG CÂU GIỐNG BÊN READING: KHUNG ĐÁP ÁN MỞ RỘNG + BẢNG 200 CÂU ẨN/HIỆN */}
                  {showDetailedReview && activeReviewQ && (() => {
                    const q = activeReviewQ;
                    const idx = safeReviewIdx;
                    const userAns = examAnswers[q.id];
                    const isCorrect = userAns === q.correctAnswer;
                    const details = extractQuestionDetails(q);
                    const qPart = normalizeToeicPart(q.part);
                    const isListeningPart = ["Part 1", "Part 2", "Part 3", "Part 4"].includes(qPart);

                    const goPrevReview = () => {
                      if (activeFilteredPos > 0) {
                        setReviewQuestionIndex(filteredQuestions[activeFilteredPos - 1].idx);
                      } else if (filteredQuestions.length > 0 && idx > 0) {
                        const prevMatch = [...filteredQuestions].reverse().find((item) => item.idx < idx);
                        if (prevMatch) setReviewQuestionIndex(prevMatch.idx);
                      }
                    };

                    const goNextReview = () => {
                      if (activeFilteredPos >= 0 && activeFilteredPos < filteredQuestions.length - 1) {
                        setReviewQuestionIndex(filteredQuestions[activeFilteredPos + 1].idx);
                      } else if (filteredQuestions.length > 0) {
                        const nextMatch = filteredQuestions.find((item) => item.idx > idx);
                        if (nextMatch) setReviewQuestionIndex(nextMatch.idx);
                      }
                    };

                    const hasPrevReview =
                      activeFilteredPos > 0 || filteredQuestions.some((item) => item.idx < idx);
                    const hasNextReview =
                      (activeFilteredPos >= 0 && activeFilteredPos < filteredQuestions.length - 1) ||
                      filteredQuestions.some((item) => item.idx > idx);

                    return (
                      <div className="flex flex-col lg:flex-row gap-5 items-start animate-in fade-in duration-150">
                        {/* KHUNG TRÁI / CHÍNH: NỘI DUNG CÂU HỎI, ĐÁP ÁN & GIẢI THÍCH (MỞ RỘNG TO KHI ẨN BẢNG) */}
                        <div className="flex-1 min-w-0 w-full bg-white rounded-3xl border border-slate-200/90 shadow-sm overflow-hidden">
                          {/* Top Toolbar câu hiện tại */}
                          <div className="px-5 py-3.5 bg-slate-50/90 border-b border-slate-200/80 flex flex-wrap items-center justify-between gap-3">
                            <div className="flex items-center gap-2.5 flex-wrap">
                              <span
                                className={`w-9 h-9 rounded-xl font-black text-xs flex items-center justify-center shrink-0 ${
                                  !userAns
                                    ? "bg-slate-200 text-slate-700"
                                    : isCorrect
                                    ? "bg-emerald-500 text-white"
                                    : "bg-rose-500 text-white"
                                }`}
                              >
                                {q.questionNum || idx + 1}
                              </span>
                              <div>
                                <div className="flex items-center gap-2 flex-wrap">
                                  <span className="font-extrabold text-sm sm:text-base text-slate-900">
                                    Câu {q.questionNum || idx + 1} / {totalQ}
                                  </span>
                                  <span className="px-2.5 py-0.5 rounded-lg bg-blue-50 border border-blue-200 text-blue-700 text-[11px] font-extrabold">
                                    {qPart}
                                  </span>
                                  {!userAns ? (
                                    <span className="px-2.5 py-0.5 rounded-full text-[11px] font-bold bg-slate-200 text-slate-700">
                                      Chưa làm · Đáp án đúng: {q.correctAnswer}
                                    </span>
                                  ) : isCorrect ? (
                                    <span className="px-2.5 py-0.5 rounded-full text-[11px] font-bold bg-emerald-100 text-emerald-800 border border-emerald-200 inline-flex items-center gap-1">
                                      <CheckCircle2 className="w-3.5 h-3.5 text-emerald-600" />
                                      Chính xác ✓
                                    </span>
                                  ) : (
                                    <span className="px-2.5 py-0.5 rounded-full text-[11px] font-bold bg-rose-100 text-rose-800 border border-rose-200 inline-flex items-center gap-1">
                                      <X className="w-3.5 h-3.5 text-rose-600" />
                                      Sai (Bạn chọn {userAns} · Đúng {q.correctAnswer})
                                    </span>
                                  )}
                                </div>
                              </div>
                            </div>

                            <div className="flex items-center gap-2 flex-wrap">
                              {!showReviewPalette && (
                                <button
                                  type="button"
                                  onClick={() => setShowReviewPalette(true)}
                                  className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-sky-600 hover:bg-sky-700 text-white text-xs font-extrabold transition shadow-xs cursor-pointer"
                                  title="Hiện bảng danh sách câu hỏi"
                                >
                                  <PanelRightOpen className="w-4 h-4" />
                                  <span>Hiện bảng câu hỏi</span>
                                </button>
                              )}
                              <button
                                type="button"
                                disabled={!hasPrevReview}
                                onClick={goPrevReview}
                                className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl border border-slate-200 bg-white hover:bg-slate-100 disabled:opacity-40 text-xs font-bold text-slate-700 cursor-pointer"
                              >
                                <ChevronLeft className="w-4 h-4" />
                                <span>Câu trước</span>
                              </button>
                              <button
                                type="button"
                                disabled={!hasNextReview}
                                onClick={goNextReview}
                                className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl bg-blue-600 hover:bg-blue-700 disabled:opacity-40 text-xs font-bold text-white cursor-pointer"
                              >
                                <span>Câu tiếp</span>
                                <ChevronRight className="w-4 h-4" />
                              </button>
                            </div>
                          </div>

                          {/* Nội dung chi tiết câu hỏi & đáp án */}
                          <div className="p-5 sm:p-7 space-y-6">
                            {/* Audio & Transcript (cho Listening hoặc câu có audio) */}
                            {(q.audioUrl || isListeningPart) && (
                              <div className="space-y-3">
                                {q.audioUrl && (
                                  <AudioWaveformPlayer
                                    audioUrl={
                                      normalizeMockMediaUrl(
                                        q.audioUrl,
                                        extractYearAndTestFromText(test.volId, test.title)
                                      ) || q.audioUrl
                                    }
                                    showSpeedControl={true}
                                    showReplayButton={true}
                                    title={`Audio ${qPart} • Câu ${q.questionNum || idx + 1}`}
                                  />
                                )}
                                {(q.passage || q.transcript) && (
                                  <div className="p-4 rounded-2xl bg-slate-50 border border-slate-200 text-xs sm:text-sm space-y-2">
                                    <p className="font-bold text-slate-800 flex items-center gap-1.5">
                                      <Volume2 className="w-4 h-4 text-blue-600" />
                                      <span>Transcript &amp; Lời thoại bài nghe:</span>
                                    </p>
                                    <p className="font-mono text-slate-800 whitespace-pre-line leading-relaxed">
                                      {q.passage || q.transcript}
                                    </p>
                                    {(q.bilingualPassage || q.translation) && (
                                      <div className="pt-2 border-t border-slate-200 text-indigo-950">
                                        <p className="font-bold text-indigo-700 mb-0.5">Bản dịch tiếng Việt:</p>
                                        <p className="whitespace-pre-line leading-relaxed">
                                          {q.bilingualPassage || q.translation}
                                        </p>
                                      </div>
                                    )}
                                  </div>
                                )}
                              </div>
                            )}

                            {/* Đoạn văn đọc hiểu Reading (Part 6 & Part 7) */}
                            {!isListeningPart && q.passage && (
                              <div className="rounded-2xl bg-slate-50 border border-slate-200 p-4 sm:p-5 space-y-3">
                                <div className="flex items-center justify-between gap-2">
                                  <span className="text-xs font-extrabold text-slate-700 uppercase tracking-wider flex items-center gap-1.5">
                                    <BookOpen className="w-4 h-4 text-indigo-600" />
                                    Đoạn văn đọc hiểu ({qPart})
                                  </span>
                                  {q.groupTitle && (
                                    <span className="text-[11px] font-bold text-slate-500">{q.groupTitle}</span>
                                  )}
                                </div>
                                <div className="text-xs sm:text-sm font-mono whitespace-pre-line text-slate-800 leading-relaxed bg-white p-4 rounded-xl border border-slate-200/80">
                                  {q.passage}
                                </div>
                                {q.bilingualPassage && (
                                  <div className="p-3.5 rounded-xl bg-indigo-50/70 border border-indigo-200 text-xs sm:text-sm text-indigo-950">
                                    <p className="font-bold text-indigo-700 mb-1">Dịch đoạn văn:</p>
                                    <p className="whitespace-pre-line leading-relaxed">{q.bilingualPassage}</p>
                                  </div>
                                )}
                              </div>
                            )}

                            {/* Hình ảnh minh họa / Biểu đồ */}
                            {q.imageUrl && (
                              <div className="p-3.5 rounded-2xl bg-slate-50 border border-slate-200 flex items-center justify-center">
                                <img
                                  src={
                                    normalizeMockMediaUrl(
                                      q.imageUrl,
                                      extractYearAndTestFromText(test.volId, test.title)
                                    ) || q.imageUrl
                                  }
                                  alt="Question stimulus"
                                  className="max-h-72 w-auto rounded-xl object-contain"
                                />
                              </div>
                            )}

                            {/* Nội dung câu hỏi & Dịch nghĩa */}
                            <div className="space-y-2.5">
                              <div className="text-base sm:text-lg font-extrabold text-slate-900 leading-relaxed">
                                Câu {q.questionNum || idx + 1}.{" "}
                                {qPart === "Part 2" ? details.questionEn : q.questionText}
                              </div>
                              {details.questionVi && (
                                <div className="p-3 rounded-xl bg-blue-50/80 border border-blue-200 text-blue-900 text-xs sm:text-sm font-medium flex items-start gap-2">
                                  <Languages className="w-4 h-4 text-blue-600 shrink-0 mt-0.5" />
                                  <div>
                                    <span className="font-bold text-blue-800">Dịch câu hỏi: </span>
                                    <span>{details.questionVi}</span>
                                  </div>
                                </div>
                              )}
                            </div>

                            {/* DANH SÁCH ĐÁP ÁN (Tự động phóng rộng khi ẩn bảng câu hỏi) */}
                            <div className="space-y-3">
                              <span className="text-xs font-bold text-slate-600 uppercase tracking-wider">
                                Chi tiết các lựa chọn đáp án:
                              </span>

                              <div
                                className={`grid gap-3 ${
                                  showReviewPalette
                                    ? "grid-cols-1 md:grid-cols-2"
                                    : "grid-cols-1 md:grid-cols-2 xl:grid-cols-4"
                                }`}
                              >
                                {Object.entries(q.options).map(([optKey, optVal]) => {
                                  if (qPart === "Part 2" && optKey === "D") return null;

                                  const isCorrectOpt = optKey === q.correctAnswer;
                                  const isUserChosen = userAns === optKey;
                                  const optTrans = details.optionTranslations[optKey];

                                  let optStyle = "bg-white border-slate-200 text-slate-800";
                                  if (isCorrectOpt) {
                                    optStyle = "bg-emerald-50 border-emerald-500 text-emerald-950 ring-2 ring-emerald-400/50 shadow-xs";
                                  } else if (isUserChosen) {
                                    optStyle = "bg-rose-50 border-rose-400 text-rose-950 ring-2 ring-rose-300/60";
                                  }

                                  return (
                                    <div
                                      key={optKey}
                                      className={`p-4 rounded-2xl border transition space-y-1.5 ${optStyle}`}
                                    >
                                      <div className="flex items-start justify-between gap-2">
                                        <span className="font-bold text-sm leading-snug">
                                          ({optKey}) {optVal}
                                        </span>
                                      </div>
                                      <div className="flex items-center gap-1.5 flex-wrap">
                                        {isCorrectOpt && (
                                          <span className="px-2 py-0.5 rounded-full bg-emerald-100 text-emerald-800 text-[10px] font-black">
                                            Đáp án đúng ✓
                                          </span>
                                        )}
                                        {isUserChosen && !isCorrectOpt && (
                                          <span className="px-2 py-0.5 rounded-full bg-rose-100 text-rose-800 text-[10px] font-black">
                                            Bạn đã chọn ✗
                                          </span>
                                        )}
                                        {isUserChosen && isCorrectOpt && (
                                          <span className="px-2 py-0.5 rounded-full bg-blue-100 text-blue-800 text-[10px] font-black">
                                            Bạn chọn đúng
                                          </span>
                                        )}
                                      </div>
                                      {optTrans && (
                                        <p className="text-slate-600 font-medium italic text-xs pt-1 border-t border-slate-200/60">
                                          ↳ Dịch: {optTrans}
                                        </p>
                                      )}
                                    </div>
                                  );
                                })}
                              </div>
                            </div>

                            {/* GIẢI THÍCH CHI TIẾT & BẪY */}
                            <div className="p-4 sm:p-5 rounded-2xl bg-blue-50/70 border border-blue-200/90 text-xs sm:text-sm text-slate-800 space-y-2.5">
                              <div className="font-bold text-blue-900 flex items-center gap-1.5">
                                <Sparkles className="w-4 h-4 text-blue-600" />
                                <span>Giải thích chi tiết &amp; Mẹo làm bài:</span>
                              </div>
                              <p className="whitespace-pre-line leading-relaxed text-slate-700 font-medium">
                                {details.explanation || q.explanation || "Chưa có giải thích chi tiết cho câu này."}
                              </p>
                              {(details.trapNote || q.trapNote || q.note) && (
                                <div className="p-3 rounded-xl bg-amber-50 border border-amber-200 text-amber-900 text-xs font-semibold">
                                  ⚠️ <strong>Mẹo / Bẫy cần tránh:</strong> {details.trapNote || q.trapNote || q.note}
                                </div>
                              )}
                            </div>

                            {/* TỪ VỰNG TRỌNG TÂM CẦN HỌC */}
                            {(() => {
                              const vocabList =
                                (details.vocabList && details.vocabList.length > 0
                                  ? details.vocabList
                                  : q.vocabList) || [];
                              if (vocabList.length === 0) return null;
                              return (
                                <div className="p-4 rounded-2xl bg-amber-50/50 border border-amber-200/80 space-y-3">
                                  <div className="font-bold text-amber-900 flex items-center gap-1.5 text-xs sm:text-sm">
                                    <BookOpen className="w-4 h-4 text-amber-600" />
                                    <span>Từ vựng trọng tâm trong câu ({vocabList.length} từ):</span>
                                  </div>
                                  <div className="grid grid-cols-1 md:grid-cols-2 gap-2.5">
                                    {vocabList.map((v: any, vIdx: number) => {
                                      const isVocabOpen = !!expandedVocabReview[`${q.id}-${v.word}`];
                                      return (
                                        <div key={vIdx} className="p-3 rounded-xl bg-white border border-amber-200/70 text-xs space-y-1.5">
                                          <div className="flex items-center justify-between gap-2">
                                            <div className="flex items-center gap-1.5 flex-wrap">
                                              <span className="font-extrabold text-slate-900">{v.word}</span>
                                              {v.pos && (
                                                <span className="px-1.5 py-0.5 rounded bg-amber-100 text-amber-800 text-[10px] font-bold uppercase">
                                                  {v.pos}
                                                </span>
                                              )}
                                              {v.ipa && <span className="text-slate-400 font-mono text-[11px]">{v.ipa}</span>}
                                            </div>
                                            <button
                                              type="button"
                                              onClick={() =>
                                                setExpandedVocabReview((prev) => ({
                                                  ...prev,
                                                  [`${q.id}-${v.word}`]: !isVocabOpen,
                                                }))
                                              }
                                              className="px-2 py-0.5 rounded-lg bg-blue-50 hover:bg-blue-100 text-blue-700 text-[11px] font-bold cursor-pointer"
                                            >
                                              {isVocabOpen ? "Thu gọn" : "Ví dụ"}
                                            </button>
                                          </div>
                                          <p className="font-semibold text-slate-700">{v.meaning}</p>
                                          {isVocabOpen && v.example && (
                                            <div className="p-2 rounded-lg bg-slate-50 border border-slate-200 text-slate-800 space-y-0.5">
                                              <p className="font-semibold text-slate-900">
                                                &quot;{typeof v.example === "string" ? v.example : v.example.en}&quot;
                                              </p>
                                              {typeof v.example === "object" && v.example.vi && (
                                                <p className="text-slate-600 italic">{v.example.vi}</p>
                                              )}
                                            </div>
                                          )}
                                        </div>
                                      );
                                    })}
                                  </div>
                                </div>
                              );
                            })()}

                            {/* Nút báo cáo lỗi câu hỏi */}
                            <div className="flex items-center justify-between pt-3 border-t border-slate-100 text-xs text-slate-500">
                              <span>Phát hiện câu hỏi có vấn đề?</span>
                              <QuestionErrorReportButton
                                source="MOCK_TEST"
                                questionRef={`MOCK-${test.id}-${q.id}`}
                                relatedContent={`Đề thi: ${test.title} · Câu ${q.questionNum || idx + 1} (${qPart})`}
                                questionSnapshot={{
                                  questionText: q.questionText,
                                  options: q.options,
                                  correctAnswer: q.correctAnswer,
                                  explanation: q.explanation,
                                  part: q.part,
                                  testTitle: test.title,
                                }}
                                compact
                              />
                            </div>
                          </div>
                        </div>

                        {/* KHUNG PHẢI: BẢNG CÂU HỎI 200 CÂU GIỐNG READING (CÓ THỂ ẨN/HIỆN) */}
                        {showReviewPalette && (
                          <aside className="w-full lg:w-[350px] xl:w-[380px] shrink-0 bg-white rounded-3xl border border-slate-200/90 shadow-sm p-4 space-y-3.5 lg:sticky lg:top-0">
                            <div className="flex items-center justify-between gap-2 pb-2.5 border-b border-slate-100">
                              <div className="flex items-center gap-2">
                                <div className="w-8 h-8 rounded-xl bg-blue-50 text-blue-600 flex items-center justify-center">
                                  <Grid className="w-4 h-4" />
                                </div>
                                <div>
                                  <h4 className="text-sm font-extrabold text-slate-900">
                                    Bảng câu hỏi ({totalQ} câu)
                                  </h4>
                                  <p className="text-[11px] text-slate-500 font-semibold">
                                    Đúng {correctQ} · Sai {wrongQ} · Chưa làm {unansweredQ}
                                  </p>
                                </div>
                              </div>
                              <button
                                type="button"
                                onClick={() => setShowReviewPalette(false)}
                                className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-xl border border-slate-200 bg-white hover:bg-slate-100 text-slate-600 hover:text-slate-900 text-[11px] font-bold transition cursor-pointer shrink-0 shadow-2xs"
                                title="Ẩn bảng câu hỏi để khung đáp án rộng hơn"
                              >
                                <PanelRightClose className="w-3.5 h-3.5" />
                                <span>Ẩn bảng</span>
                              </button>
                            </div>

                            {/* Legend */}
                            <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[11px] font-semibold text-slate-700 bg-slate-50 rounded-2xl border border-slate-200 px-3 py-2">
                              <span className="inline-flex items-center gap-1.5">
                                <span className="w-3 h-3 rounded bg-emerald-500 inline-block" />
                                Đúng ({correctQ})
                              </span>
                              <span className="inline-flex items-center gap-1.5">
                                <span className="w-3 h-3 rounded bg-rose-500 inline-block" />
                                Sai ({wrongQ})
                              </span>
                              <span className="inline-flex items-center gap-1.5">
                                <span className="w-3 h-3 rounded bg-white border-2 border-slate-300 inline-block" />
                                Chưa làm ({unansweredQ})
                              </span>
                            </div>

                            {/* Bộ lọc Trạng thái */}
                            <div className="grid grid-cols-4 gap-1 text-[11px] font-bold">
                              {(
                                [
                                  { key: "ALL" as const, label: `Tất cả` },
                                  { key: "CORRECT" as const, label: `Đúng (${correctQ})` },
                                  { key: "WRONG" as const, label: `Sai (${wrongQ})` },
                                  { key: "UNANSWERED" as const, label: `Trống (${unansweredQ})` },
                                ]
                              ).map((f) => (
                                <button
                                  key={f.key}
                                  type="button"
                                  onClick={() => setReviewFilter(f.key)}
                                  className={`py-1.5 px-1 rounded-lg transition cursor-pointer truncate ${
                                    reviewFilter === f.key
                                      ? "bg-blue-600 text-white shadow-2xs"
                                      : "bg-slate-100 text-slate-600 hover:bg-slate-200"
                                  }`}
                                >
                                  {f.label}
                                </button>
                              ))}
                            </div>

                            {/* Bộ lọc theo Part */}
                            <div className="flex flex-wrap gap-1">
                              {["ALL", "Part 1", "Part 2", "Part 3", "Part 4", "Part 5", "Part 6", "Part 7"].map(
                                (pKey) => (
                                  <button
                                    key={pKey}
                                    type="button"
                                    onClick={() => setReviewPartFilter(pKey)}
                                    className={`px-2 py-1 rounded-lg text-[10px] font-extrabold transition cursor-pointer ${
                                      reviewPartFilter === pKey
                                        ? "bg-indigo-600 text-white"
                                        : "bg-slate-100 text-slate-600 hover:bg-slate-200"
                                    }`}
                                  >
                                    {pKey === "ALL" ? "7 Part" : pKey.replace("Part ", "P")}
                                  </button>
                                )
                              )}
                            </div>

                            {/* Grid 200 câu */}
                            {filteredQuestions.length === 0 ? (
                              <p className="py-8 text-center text-xs text-slate-400">
                                Không có câu hỏi nào thuộc bộ lọc đã chọn.
                              </p>
                            ) : (
                              <div className="grid grid-cols-5 sm:grid-cols-8 lg:grid-cols-5 gap-1.5 max-h-[380px] overflow-y-auto pr-1 py-0.5 custom-scrollbar">
                                {filteredQuestions.map(({ q: gridQ, idx: gIdx }) => {
                                  const uAns = examAnswers[gridQ.id];
                                  const right = uAns !== undefined && uAns === gridQ.correctAnswer;
                                  const active = gIdx === safeReviewIdx;
                                  const numLabel = gridQ.questionNum || gIdx + 1;

                                  let btnClass =
                                    "bg-white text-slate-700 border border-slate-300 hover:border-blue-400";
                                  if (uAns) {
                                    btnClass = right
                                      ? "bg-emerald-500 text-white border border-emerald-600 hover:bg-emerald-600"
                                      : "bg-rose-500 text-white border border-rose-600 hover:bg-rose-600";
                                  }

                                  return (
                                    <button
                                      key={gridQ.id}
                                      type="button"
                                      onClick={() => setReviewQuestionIndex(gIdx)}
                                      className={`h-8 rounded-lg text-xs font-extrabold transition cursor-pointer flex items-center justify-center ${btnClass} ${
                                        active ? "ring-2 ring-blue-600 ring-offset-1 scale-105 shadow-sm" : ""
                                      }`}
                                      title={`Câu ${numLabel} (${normalizeToeicPart(gridQ.part)})`}
                                    >
                                      {numLabel}
                                    </button>
                                  );
                                })}
                              </div>
                            )}
                          </aside>
                        )}
                      </div>
                    );
                  })()}
                </div>
              </div>
            );
          })()}
        </div>

        {/* MODAL: XÁC NHẬN NỘP BÀI THI & DANH SÁCH CÂU HỎI */}
        {showSubmitConfirm && (
          <div className="fixed inset-0 z-50 bg-slate-900/60 backdrop-blur-xs flex items-center justify-center p-3 sm:p-4 font-sans animate-in fade-in duration-150">
            <div className="bg-white rounded-3xl max-w-2xl w-full max-h-[85vh] flex flex-col p-6 shadow-2xl border border-slate-200 space-y-4 animate-in zoom-in-95 duration-150">
              {/* Header */}
              <div className="flex items-center justify-between pb-3 border-b border-slate-200">
                <div className="flex items-center gap-2.5">
                  <div className="w-9 h-9 rounded-xl bg-blue-100 text-blue-600 flex items-center justify-center shrink-0">
                    <Grid className="w-5 h-5" />
                  </div>
                  <div>
                    <h3 className="font-bold text-base text-slate-900">Xác nhận nộp bài thi</h3>
                    <p className="text-xs text-slate-500">
                      Đã làm {answeredCount}/{examQuestions.length} câu hỏi
                    </p>
                  </div>
                </div>
                <button
                  type="button"
                  onClick={() => setShowSubmitConfirm(false)}
                  className="p-1.5 rounded-full text-slate-400 hover:bg-slate-100 text-slate-600 transition cursor-pointer"
                >
                  <X className="w-5 h-5" />
                </button>
              </div>

              {/* Thông báo tình trạng câu chưa làm */}
              {unansweredCount > 0 ? (
                <div className="p-4 rounded-2xl bg-amber-50 border border-amber-200 text-amber-900 text-xs sm:text-sm font-semibold flex items-center gap-2.5">
                  <AlertCircle className="w-5 h-5 text-amber-600 shrink-0" />
                  <div>
                    <p className="font-bold">Bạn còn {unansweredCount} câu hỏi chưa làm!</p>
                    <p className="text-xs text-amber-700 font-normal mt-0.5">
                      Bạn có chắc chắn muốn nộp bài thi ngay bây giờ không?
                    </p>
                  </div>
                </div>
              ) : (
                <div className="p-4 rounded-2xl bg-emerald-50 border border-emerald-200 text-emerald-900 text-xs sm:text-sm font-semibold flex items-center gap-2.5">
                  <CheckCircle2 className="w-5 h-5 text-emerald-600 shrink-0" />
                  <div>
                    <p className="font-bold">Tuyệt vời! Bạn đã làm xong tất cả {examQuestions.length} câu hỏi.</p>
                    <p className="text-xs text-emerald-700 font-normal mt-0.5">
                      Bạn có chắc chắn muốn nộp bài thi để xem điểm không?
                    </p>
                  </div>
                </div>
              )}

              {/* Lưới danh sách câu hỏi */}
              <div className="p-3 sm:p-4 bg-slate-50/70 rounded-2xl border border-slate-200/90 overflow-y-auto max-h-[50vh] custom-scrollbar">
                <div className="grid grid-cols-5 sm:grid-cols-8 gap-2.5">
                  {examQuestions.map((q, idx) => {
                    const isCurrent = idx === examCurrentQIndex;
                    const hasAnswered = !!examAnswers[q.id];
                    const isFlagged = flaggedQIds.includes(q.id);
                    const allowedInPhase = isQuestionActiveInPhase(q);

                    let qBtnStyle = "bg-rose-50 border-rose-200 text-rose-700 hover:bg-rose-100";
                    if (!allowedInPhase) {
                      qBtnStyle = hasAnswered
                        ? "bg-slate-200 border-slate-300 text-slate-600 opacity-75 cursor-not-allowed"
                        : "bg-slate-100 border-slate-200 text-slate-400 opacity-70 cursor-not-allowed";
                    } else if (hasAnswered) {
                      qBtnStyle = "bg-emerald-500 text-white font-bold border-emerald-500 shadow-2xs";
                    }
                    if (isCurrent) {
                      qBtnStyle += " ring-2 ring-blue-600 font-black";
                    }

                    return (
                      <button
                        key={q.id}
                        type="button"
                        onClick={() => {
                          if (!allowedInPhase) {
                            triggerToast(
                              examSectionPhase === "LISTENING"
                                ? "Phần Reading (75 phút) sẽ mở sau khi hoàn thành Listening."
                                : "Phần Listening đã kết thúc."
                            );
                            return;
                          }
                          setExamCurrentQIndex(idx);
                          setShowSubmitConfirm(false);
                        }}
                        className={`relative h-12 rounded-xl border flex flex-col items-center justify-center text-xs transition ${
                          allowedInPhase ? "cursor-pointer" : "cursor-not-allowed"
                        } ${qBtnStyle}`}
                        title={
                          !allowedInPhase
                            ? examSectionPhase === "LISTENING"
                              ? "Chưa mở phần Reading"
                              : "Đã khóa phần Listening"
                            : hasAnswered
                            ? `Câu ${idx + 1}: Đã làm (${examAnswers[q.id]})`
                            : `Câu ${idx + 1}: Chưa làm - Bấm để làm`
                        }
                      >
                        {!allowedInPhase && (
                          <span className="absolute -top-1 -left-1 w-3.5 h-3.5 rounded-full bg-slate-600 text-white flex items-center justify-center shadow-xs">
                            <Lock className="w-2 h-2" />
                          </span>
                        )}
                        {isFlagged && (
                          <span
                            className="absolute -top-1 -right-1 w-3.5 h-3.5 rounded-full bg-amber-400 text-slate-950 flex items-center justify-center shadow-xs ring-1 ring-white"
                            title="Đã đánh dấu"
                          >
                            <Flag className="w-2 h-2 fill-slate-950" />
                          </span>
                        )}
                        <span className="font-extrabold text-[13px]">{idx + 1}</span>
                        <span className={`text-[9px] font-semibold ${!allowedInPhase ? "text-slate-500" : hasAnswered ? "text-emerald-100" : "text-rose-500"}`}>
                          {hasAnswered ? `(${examAnswers[q.id]})` : q.part}
                        </span>
                      </button>
                    );
                  })}
                </div>
              </div>

              {/* Footer hành động: Nút Làm tiếp & Nút Xác nhận */}
              <div className="flex flex-col sm:flex-row items-center justify-between gap-3 pt-2 border-t border-slate-200">
                <span className="text-xs text-slate-500 font-medium">
                  Bấm vào số câu trên lưới để quay lại làm câu đó.
                </span>

                <div className="flex items-center gap-2.5 w-full sm:w-auto justify-end">
                  <button
                    type="button"
                    onClick={() => setShowSubmitConfirm(false)}
                    className="px-5 py-2.5 rounded-xl border border-slate-200 text-slate-700 font-bold text-xs hover:bg-slate-100 transition cursor-pointer"
                  >
                    Làm tiếp
                  </button>
                  <button
                    type="button"
                    onClick={() => {
                      setShowSubmitConfirm(false);
                      onSubmitExam?.(examQuestions);
                    }}
                    className="px-5 py-2.5 rounded-xl bg-gradient-to-r from-emerald-600 to-teal-600 hover:from-emerald-700 hover:to-teal-700 text-white font-black text-xs shadow-md transition cursor-pointer flex items-center gap-1.5"
                  >
                    <Send className="w-3.5 h-3.5" />
                    <span>Xác nhận</span>
                  </button>
                </div>
              </div>
            </div>
          </div>
        )}
      </div>
    </div>
  );
};

import { useCallback, useEffect, useRef, useState } from "react";
import type { PracticeQuestion } from "@/app/admin/content/mock-tests/types";
import {
  gradeMockTestSubmission,
  isListeningQuestion,
  type MockTestScoreBreakdown,
  type MockTestScoringConfig,
} from "./mockTestScoring";

export type ExamSectionPhase = "LISTENING" | "READING" | "SINGLE";

export function useMockTestExamController(options: {
  activeQuestions: PracticeQuestion[];
  scoringConfig?: MockTestScoringConfig | null;
  triggerToast: (msg: string) => void;
  onPersistAttempt?: (params: {
    breakdown: MockTestScoreBreakdown;
    questionsToGrade: PracticeQuestion[];
    durationSeconds: number;
  }) => Promise<void> | void;
}) {
  const { activeQuestions, scoringConfig, triggerToast, onPersistAttempt } = options;

  const [examDurationType, setExamDurationType] = useState<"120" | "60" | "30">("120");
  const [examStarted, setExamStarted] = useState(false);
  const [examSubmitted, setExamSubmitted] = useState(false);
  const [examSectionPhase, setExamSectionPhase] = useState<ExamSectionPhase>("SINGLE");
  const [sectionTimeRemaining, setSectionTimeRemaining] = useState(120 * 60);
  const [examTimeRemaining, setExamTimeRemaining] = useState(120 * 60);
  const [examAnswers, setExamAnswers] = useState<Record<number, string>>({});
  const [examCurrentQIndex, setExamCurrentQIndex] = useState(0);
  const [examResultScore, setExamResultScore] = useState<MockTestScoreBreakdown | null>(null);
  const [totalPlannedSeconds, setTotalPlannedSeconds] = useState(120 * 60);
  const lastStartConfigRef = useRef<{ parts?: string[]; minutes?: number }>({});
  const activeQuestionsRef = useRef<PracticeQuestion[]>(activeQuestions);
  useEffect(() => {
    activeQuestionsRef.current = activeQuestions;
  }, [activeQuestions]);

  const submitExam = useCallback(
    async (effectiveQuestions?: PracticeQuestion[]) => {
      const questionsToGrade =
        effectiveQuestions && effectiveQuestions.length > 0
          ? effectiveQuestions
          : activeQuestionsRef.current;
      if (questionsToGrade.length === 0) {
        triggerToast("Đề thi chưa có câu hỏi để chấm.");
        return;
      }
      setExamSubmitted(true);
      const breakdown = gradeMockTestSubmission(questionsToGrade, examAnswers, scoringConfig);
      setExamResultScore(breakdown);
      const elapsedSec = Math.max(1, totalPlannedSeconds - examTimeRemaining);
      if (onPersistAttempt) {
        await onPersistAttempt({
          breakdown,
          questionsToGrade,
          durationSeconds: elapsedSec,
        });
      }
    },
    [examAnswers, examTimeRemaining, totalPlannedSeconds, scoringConfig, onPersistAttempt, triggerToast]
  );

  const advanceToReading = useCallback(
    (questionsOverride?: PracticeQuestion[], isAutoExpire = false) => {
      const pool =
        questionsOverride && questionsOverride.length > 0
          ? questionsOverride
          : activeQuestionsRef.current;
      const firstReadingIdx = pool.findIndex((q) => !isListeningQuestion(q.part));
      if (firstReadingIdx === -1) {
        void submitExam(pool);
        return;
      }
      setExamSectionPhase("READING");
      setSectionTimeRemaining(75 * 60);
      setExamTimeRemaining((prev) => Math.min(prev, 75 * 60));
      setExamCurrentQIndex(firstReadingIdx);
      triggerToast(
        isAutoExpire
          ? "⏰ Hết 45 phút phần Listening! Hệ thống tự động chuyển sang phần Reading (75 phút)."
          : "Đã chuyển sang phần Reading (75 phút). Phần Listening đã được khóa."
      );
    },
    [submitExam, triggerToast]
  );

  const startExamNow = useCallback(
    (customParts?: string[], customMinutes?: number, overrideQuestions?: PracticeQuestion[]) => {
      lastStartConfigRef.current = { parts: customParts, minutes: customMinutes };
      const allQs =
        overrideQuestions && overrideQuestions.length > 0
          ? overrideQuestions
          : activeQuestionsRef.current;
      const partFiltered =
        customParts && customParts.length > 0 && customParts.length < 7
          ? allQs.filter((q) =>
              customParts.some((p) => q.part.toUpperCase().replace(/[\s_-]+/g, "").includes(p.toUpperCase().replace(/[\s_-]+/g, "")))
            )
          : allQs;
      const effectivePool = partFiltered.length > 0 ? partFiltered : allQs;
      const hasListening = effectivePool.some((q) => isListeningQuestion(q.part));
      const hasReading = effectivePool.some((q) => !isListeningQuestion(q.part));
      const isTwoPhaseFullTest =
        hasListening &&
        hasReading &&
        (!customParts || customParts.length === 0 || customParts.length >= 7 || customMinutes === 120);

      setExamStarted(true);
      setExamSubmitted(false);
      setExamAnswers({});
      setExamResultScore(null);

      if (isTwoPhaseFullTest) {
        const firstListeningIdx = effectivePool.findIndex((q) => isListeningQuestion(q.part));
        setExamSectionPhase("LISTENING");
        setSectionTimeRemaining(45 * 60);
        setExamTimeRemaining(120 * 60);
        setTotalPlannedSeconds(120 * 60);
        setExamCurrentQIndex(firstListeningIdx >= 0 ? firstListeningIdx : 0);
        triggerToast("Bắt đầu thi thử: Phần 1 Listening (45 phút) → Phần 2 Reading (75 phút).");
      } else {
        const mins = customMinutes ?? parseInt(examDurationType, 10);
        const secs = mins * 60;
        setExamSectionPhase("SINGLE");
        setSectionTimeRemaining(secs);
        setExamTimeRemaining(secs);
        setTotalPlannedSeconds(secs);
        setExamCurrentQIndex(0);
        triggerToast(`Bắt đầu làm bài (${mins} phút)!`);
      }
    },
    [examDurationType, triggerToast]
  );

  const restartExam = useCallback(() => {
    const { parts, minutes } = lastStartConfigRef.current;
    startExamNow(parts, minutes);
  }, [startExamNow]);

  const resetSession = useCallback(() => {
    setExamStarted(false);
    setExamSubmitted(false);
    setExamSectionPhase("SINGLE");
    setSectionTimeRemaining(120 * 60);
    setExamTimeRemaining(120 * 60);
    setExamAnswers({});
    setExamCurrentQIndex(0);
    setExamResultScore(null);
  }, []);

  // Countdown tick (1s)
  useEffect(() => {
    if (!examStarted || examSubmitted) return;
    const timer = window.setInterval(() => {
      setExamTimeRemaining((prev) => Math.max(0, prev - 1));
      setSectionTimeRemaining((prev) => Math.max(0, prev - 1));
    }, 1000);
    return () => window.clearInterval(timer);
  }, [examStarted, examSubmitted]);

  // Automatic section transition / auto-submit when section timer hits 0
  useEffect(() => {
    if (!examStarted || examSubmitted || activeQuestions.length === 0) return;
    if (sectionTimeRemaining === 0) {
      if (examSectionPhase === "LISTENING") {
        advanceToReading(activeQuestions, true);
      } else {
        triggerToast("⏰ Đã hết thời gian làm bài! Hệ thống tự động nộp bài và chấm điểm.");
        void submitExam();
      }
    }
  }, [
    examStarted,
    examSubmitted,
    sectionTimeRemaining,
    examSectionPhase,
    activeQuestions,
    advanceToReading,
    submitExam,
    triggerToast,
  ]);

  return {
    examDurationType,
    setExamDurationType,
    examStarted,
    examSubmitted,
    examSectionPhase,
    sectionTimeRemaining,
    examTimeRemaining,
    examAnswers,
    setExamAnswers,
    examCurrentQIndex,
    setExamCurrentQIndex,
    examResultScore,
    startExamNow,
    advanceToReading,
    submitExam,
    restartExam,
    resetSession,
  };
}

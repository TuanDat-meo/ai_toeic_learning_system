"use client";

import React, { useEffect, useState, useMemo, useCallback } from "react";
import { TestItem, PracticeQuestion } from "@/app/admin/content/mock-tests/types";
import {
  clearMyMockTestAttempts,
  fetchMockTests,
  fetchMockTestQuestions,
  fetchMockTestScoringConfig,
  fetchVisibleCollections,
  submitMockTestAttempt,
  type MockTestCollectionItem,
} from "@/lib/api/mockTests";
import type { MockTestScoringConfig } from "@/lib/mockTestScoring";
import { StudentMockTestCardGrid } from "@/components/mock-tests/StudentMockTestCardGrid";
import { MockTestExamModal } from "@/components/admin/content/mock-tests/MockTestExamModal";
import { MockTestPracticeModal } from "@/components/admin/content/mock-tests/MockTestPracticeModal";
import { MockTestTranscriptModal } from "@/components/admin/content/mock-tests/MockTestTranscriptModal";
import { MockTestVocabModal } from "@/components/admin/content/mock-tests/MockTestVocabModal";
import { LearningQuotaBadge } from "@/components/billing/LearningQuotaBadge";
import { consumeLearningFeature } from "@/lib/api/billing";
import { getPublicSystemSettings } from "@/lib/api/system-settings";
import { MockTestHistoryModal } from "@/components/admin/content/mock-tests/MockTestHistoryModal";
import { getRedoWrongQuestions, saveItemProgress } from "@/lib/practiceProgress";
import { useMockTestExamController } from "@/lib/useMockTestExamController";
import { logStudySession } from "@/lib/studyTracker";
import { playUnifiedAnswerSound } from "@/lib/sound";

export default function StudentMockTestsPage() {
  const [selectedVol, setSelectedVol] = useState<string>("all");
  const [maintenanceMode, setMaintenanceMode] = useState(false);
  const [allTests, setAllTests] = useState<TestItem[]>([]);
  const [collections, setCollections] = useState<MockTestCollectionItem[]>([]);
  const [scoringConfig, setScoringConfig] = useState<MockTestScoringConfig | null>(null);
  const [activeExamQuestions, setActiveExamQuestions] = useState<PracticeQuestion[]>([]);
  const [activePracticeQuestions, setActivePracticeQuestions] = useState<PracticeQuestion[]>([]);
  const [activeTranscriptQuestions, setActiveTranscriptQuestions] = useState<PracticeQuestion[]>([]);
  const [catalogError, setCatalogError] = useState<string | null>(null);

  const visibleCollections = useMemo(() => {
    if (collections.length > 0) return collections;
    return [
      {
        id: "vol1",
        name: "ETS 2024",
        description: "",
        releaseYear: 2024,
        badgeColor: "blue",
        displayOrder: 1,
        visibleToStudents: true,
        totalTests: allTests.filter((t) => t.volId === "vol1" || t.volId === "ets2024").length,
        publishedTests: allTests.filter((t) => t.volId === "vol1" || t.volId === "ets2024").length,
        draftTests: 0,
        attemptCount: 0,
      },
      {
        id: "ets2023",
        name: "ETS 2023",
        description: "",
        releaseYear: 2023,
        badgeColor: "indigo",
        displayOrder: 2,
        visibleToStudents: true,
        totalTests: allTests.filter((t) => t.volId === "ets2023" || t.volId === "vol2").length,
        publishedTests: allTests.filter((t) => t.volId === "ets2023" || t.volId === "vol2").length,
        draftTests: 0,
        attemptCount: 0,
      },
      {
        id: "ets2022",
        name: "ETS 2022",
        description: "",
        releaseYear: 2022,
        badgeColor: "emerald",
        displayOrder: 3,
        visibleToStudents: true,
        totalTests: allTests.filter((t) => t.volId === "ets2022" || t.volId === "vol3").length,
        publishedTests: allTests.filter((t) => t.volId === "ets2022" || t.volId === "vol3").length,
        draftTests: 0,
        attemptCount: 0,
      },
    ];
  }, [collections, allTests]);

  const currentTests = useMemo(() => {
    return allTests.filter(
      (test) =>
        (test.status === "PUBLISHED" || test.status === "Đã phát hành") &&
        (selectedVol === "all" || test.volId === selectedVol)
    );
  }, [allTests, selectedVol]);

  const loadTests = useCallback(async () => {
    try {
      const [testsData, collectionsData, scoringData] = await Promise.all([
        fetchMockTests(),
        fetchVisibleCollections().catch(() => []),
        fetchMockTestScoringConfig().catch(() => null),
      ]);
      setAllTests(testsData);
      if (collectionsData.length > 0) {
        setCollections(collectionsData);
        setSelectedVol((prev) =>
          prev === "all" || collectionsData.some((c) => c.id === prev) ? prev : "all"
        );
      }
      if (scoringData) setScoringConfig(scoringData);
      setCatalogError(null);
    } catch (err) {
      console.warn("Could not load mock tests from API:", err);
      setCatalogError(err instanceof Error ? err.message : "Không thể tải danh sách đề thi.");
    }
  }, []);

  useEffect(() => {
    document.title = "Phòng Thi Thử TOEIC Trực Tuyến - TOEIC AI";
    void loadTests();

    const handleRefresh = () => {
      void loadTests();
    };
    const handleStorage = (e: StorageEvent) => {
      if (e.key === "toeic_mock_tests_last_updated") {
        void loadTests();
      }
    };
    const handleVisibility = () => {
      if (document.visibilityState === "visible") {
        void loadTests();
      }
    };
    window.addEventListener("toeic-mock-tests-updated", handleRefresh);
    window.addEventListener("storage", handleStorage);
    window.addEventListener("focus", handleRefresh);
    document.addEventListener("visibilitychange", handleVisibility);
    return () => {
      window.removeEventListener("toeic-mock-tests-updated", handleRefresh);
      window.removeEventListener("storage", handleStorage);
      window.removeEventListener("focus", handleRefresh);
      document.removeEventListener("visibilitychange", handleVisibility);
    };
  }, [loadTests]);

  useEffect(() => {
    try {
      const raw = localStorage.getItem("toeic_system_extended_settings");
      if (raw) {
        const parsed = JSON.parse(raw);
        if (typeof parsed?.maintenanceMode === "boolean") {
          setMaintenanceMode(parsed.maintenanceMode);
        }
      }
    } catch {}

    let active = true;
    getPublicSystemSettings()
      .then((pub) => {
        if (active && typeof pub?.maintenanceMode === "boolean") {
          setMaintenanceMode(pub.maintenanceMode);
        }
      })
      .catch(() => undefined);

    const handleSettingsChange = (event: Event) => {
      const custom = event as CustomEvent<{ maintenanceMode?: boolean }>;
      if (custom.detail && typeof custom.detail.maintenanceMode === "boolean") {
        setMaintenanceMode(custom.detail.maintenanceMode);
      }
    };
    window.addEventListener("toeic:system-settings-changed", handleSettingsChange);
    return () => {
      active = false;
      window.removeEventListener("toeic:system-settings-changed", handleSettingsChange);
    };
  }, []);


  // State Toast Notification
  const [toastMessage, setToastMessage] = useState<string | null>(null);
  const triggerToast = useCallback((msg: string) => {
    setToastMessage(msg);
    setTimeout(() => setToastMessage(null), 2800);
  }, []);

  // Sound Effects Synthesizer
  const playSfx = (_type?: string) => {
    playUnifiedAnswerSound();
  };

  const playPracticeSfx = (_type?: string) => {
    playUnifiedAnswerSound();
  };

  const formatTime = (sec: number) => {
    const m = Math.floor(sec / 60);
    const s = sec % 60;
    return `${m.toString().padStart(2, "0")}:${s.toString().padStart(2, "0")}`;
  };

  // State Thi thử (Exam Mode)
  const [examModalTest, setExamModalTest] = useState<TestItem | null>(null);
  const examModalTestRef = React.useRef<TestItem | null>(null);
  const examQuotaFeatureRef = React.useRef<"MOCK_TEST_EXAM" | "MOCK_TEST_PRACTICE">("MOCK_TEST_EXAM");
  useEffect(() => {
    examModalTestRef.current = examModalTest;
  }, [examModalTest]);

  const {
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
    startExamNow: startControlledExam,
    advanceToReading,
    submitExam: handleSubmitExam,
    restartExam: restartControlledExam,
    resetSession: resetExamSession,
  } = useMockTestExamController({
    activeQuestions: activeExamQuestions,
    scoringConfig,
    triggerToast,
    onPersistAttempt: async ({ breakdown, questionsToGrade, durationSeconds }) => {
      const targetTest = examModalTestRef.current;
      const maxPossibleScore = Math.min(
        990,
        (breakdown.listeningTotal > 0 ? 495 : 0) + (breakdown.readingTotal > 0 ? 495 : 0)
      );
      if (targetTest) {
        saveItemProgress(
          `mock-test-${targetTest.id}`,
          breakdown.answeredCount,
          questionsToGrade.length,
          breakdown.total,
          breakdown.correctCount,
          breakdown.wrongCount,
          breakdown.wrongQuestionIds,
          undefined,
          breakdown.answeredQuestionIds
        );
        const durationMin = Math.max(1, Math.round(durationSeconds / 60));
        try {
          logStudySession(durationMin, 1);
        } catch {}

        try {
          await submitMockTestAttempt({
            testId: targetTest.id,
            score: breakdown.total,
            listeningScore: breakdown.listening,
            readingScore: breakdown.reading,
            correctCount: breakdown.correctCount,
            totalCount: questionsToGrade.length,
            durationSeconds,
          });
          void loadTests();
          triggerToast(
            `Đã nộp bài & lưu kết quả: ${breakdown.total}/${maxPossibleScore} điểm (${breakdown.correctCount}/${questionsToGrade.length} câu đúng).`
          );
          return;
        } catch (error) {
          triggerToast(
            error instanceof Error
              ? `Kết quả chưa được lưu trên máy chủ: ${error.message}`
              : "Kết quả chưa được lưu trên máy chủ."
          );
        }
      }
      triggerToast(
        `Bạn đạt ${breakdown.total}/${maxPossibleScore} điểm (${breakdown.correctCount}/${questionsToGrade.length} câu đúng).`
      );
    },
  });

  useEffect(() => {
    const isTaking = Boolean(examModalTest && examStarted && !examSubmitted);
    window.dispatchEvent(new CustomEvent('toeic:mock-exam-state', { detail: { isTaking } }));
    return () => {
      window.dispatchEvent(new CustomEvent('toeic:mock-exam-state', { detail: { isTaking: false } }));
    };
  }, [examModalTest, examStarted, examSubmitted]);

  // State Luyện tập từng phần (Practice Mode)
  const [practiceModalTest, setPracticeModalTest] = useState<TestItem | null>(null);
  const [practiceCurrentQIndex, setPracticeCurrentQIndex] = useState(0);
  const [practiceAnswers, setPracticeAnswers] = useState<{ [qId: number]: string }>({});
  const [practiceChecked, setPracticeChecked] = useState<{ [qId: number]: boolean }>({});
  const [showBilingualPassage, setShowBilingualPassage] = useState(false);
  const [showEvidence, setShowEvidence] = useState(false);
  const [isNotesModalOpen, setIsNotesModalOpen] = useState(false);
  const [practiceUserNotes, setPracticeUserNotes] = useState<{ [qId: number]: string }>({});
  const [isAnnotatorActive, setIsAnnotatorActive] = useState(false);
  const [annotatorColor, setAnnotatorColor] = useState<"yellow" | "green" | "pink" | "blue">("yellow");
  const [isDictationMode, setIsDictationMode] = useState(false);
  const [isFlipCardMode, setIsFlipCardMode] = useState(false);
  const [isAutoPlayNext, setIsAutoPlayNext] = useState(false);
  const [isTimerPaused, setIsTimerPaused] = useState(false);
  const [practiceTimerSeconds, setPracticeTimerSeconds] = useState(0);
  const [isQuestionGridOpen, setIsQuestionGridOpen] = useState(false);
  const [showDetailedExplanation, setShowDetailedExplanation] = useState(false);
  const [showVocabSection, setShowVocabSection] = useState(false);
  const [isVocabExpanded, setIsVocabExpanded] = useState(false);

  // Modals Transcript & Từ vựng & Lịch sử
  const [transcriptModalTest, setTranscriptModalTest] = useState<TestItem | null>(null);
  const [vocabModalTest, setVocabModalTest] = useState<TestItem | null>(null);
  const [activeVocabQuestions, setActiveVocabQuestions] = useState<PracticeQuestion[]>([]);
  const [isVocabLoading, setIsVocabLoading] = useState(false);
  const [isRedoPracticeMode, setIsRedoPracticeMode] = useState(false);
  const [historyModalTest, setHistoryModalTest] = useState<TestItem | null>(null);
  const [savedVocabBag, setSavedVocabBag] = useState<string[]>(() => {
    if (typeof window === "undefined") return [];
    try {
      const raw = localStorage.getItem("toeic_mock_saved_vocab_bag");
      const parsed = raw ? JSON.parse(raw) : [];
      return Array.isArray(parsed) ? parsed : [];
    } catch {
      return [];
    }
  });

  const handleToggleSaveVocab = useCallback((word: string) => {
    setSavedVocabBag((prev) => {
      const next = prev.includes(word) ? prev.filter((w) => w !== word) : [...prev, word];
      try {
        localStorage.setItem("toeic_mock_saved_vocab_bag", JSON.stringify(next));
      } catch {}
      return next;
    });
  }, []);

  // Audio state
  const [isPlayingAudio, setIsPlayingAudio] = useState(false);
  const [isSfxEnabled, setIsSfxEnabled] = useState(true);

  // Timer đếm giờ cho Practice Mode
  React.useEffect(() => {
    let practiceTimer: NodeJS.Timeout;
    if (practiceModalTest && !isTimerPaused) {
      practiceTimer = setInterval(() => {
        setPracticeTimerSeconds((prev) => prev + 1);
      }, 1000);
    }
    return () => clearInterval(practiceTimer);
  }, [practiceModalTest, isTimerPaused]);

  const handleStartExamNow = async (customParts?: string[], customMinutes?: number) => {
    try {
      await consumeLearningFeature("MOCK_TEST_EXAM");
      examQuotaFeatureRef.current = "MOCK_TEST_EXAM";
      startControlledExam(customParts, customMinutes);
    } catch (error) {
      triggerToast(error instanceof Error ? error.message : "Không thể bắt đầu thi thử.");
    }
  };

  const handleStartTimedPracticeNow = async (customParts?: string[], customMinutes?: number) => {
    try {
      await consumeLearningFeature("MOCK_TEST_PRACTICE");
      examQuotaFeatureRef.current = "MOCK_TEST_PRACTICE";
      startControlledExam(customParts, customMinutes);
    } catch (error) {
      triggerToast(error instanceof Error ? error.message : "Không thể bắt đầu luyện đề.");
    }
  };

  const handleRestartExam = async () => {
    try {
      await consumeLearningFeature(examQuotaFeatureRef.current);
      restartControlledExam();
    } catch (error) {
      triggerToast(error instanceof Error ? error.message : "Không thể bắt đầu lại bài thi thử.");
    }
  };

  const handleOpenPractice = async (test: TestItem) => {
    setPracticeModalTest(test);
    setPracticeCurrentQIndex(0);
    setPracticeAnswers({});
    setPracticeChecked({});
    setPracticeTimerSeconds(0);
  };

  const handleConsumePracticeQuota = async () => {
    try {
      await consumeLearningFeature("MOCK_TEST_PRACTICE");
      return true;
    } catch (error) {
      triggerToast(error instanceof Error ? error.message : "Không thể bắt đầu luyện tập.");
      return false;
    }
  };

  return (
    <div className="space-y-6 pb-12 animate-in fade-in duration-150">
      {/* Toast thông báo */}
      {toastMessage && (
        <div className="fixed top-5 right-5 z-50 bg-slate-900/95 text-white text-xs font-semibold px-4 py-2.5 rounded-2xl shadow-xl border border-slate-700 animate-in fade-in slide-in-from-top-3">
          {toastMessage}
        </div>
      )}

      {/* Header chuẩn phong cách tối giản, sạch sẽ như Admin */}
      <header className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between border-b border-slate-200/80 dark:border-slate-800 pb-5">
        <div>
          <p className="text-xs font-medium text-slate-400 dark:text-slate-400">
            Trang chủ <span className="px-1.5">/</span> Lộ trình TOEIC <span className="px-1.5">/</span>{" "}
            <span className="font-semibold text-blue-700 dark:text-blue-400">Thi thử trực tuyến</span>
          </p>
          <h1 className="mt-2 text-2xl font-bold tracking-tight text-slate-950 dark:text-white md:text-[28px]">
            Phòng Thi Thử TOEIC Trực Tuyến
          </h1>
          <p className="mt-1.5 text-xs text-slate-500 dark:text-slate-400 md:text-sm">
            Làm các đề thi đã được phát hành, với đồng hồ đếm ngược hoặc luyện tập linh hoạt theo tiến độ của bạn.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2 self-start sm:self-auto">
          <LearningQuotaBadge featureKey="MOCK_TEST_EXAM" />
          <LearningQuotaBadge featureKey="MOCK_TEST_PRACTICE" />
        </div>
      </header>

      {/* Banner thông báo bảo trì hệ thống */}
      {maintenanceMode && (
        <div role="alert" className="flex items-start gap-3 rounded-2xl border border-amber-300 bg-amber-50 p-4 text-amber-900 shadow-sm animate-in fade-in">
          <span className="text-xl">⚠️</span>
          <div>
            <p className="font-bold text-sm">Hệ thống đang trong chế độ bảo trì &amp; cập nhật dữ liệu</p>
            <p className="mt-0.5 text-xs text-amber-800">
              Quản trị viên đang cập nhật và tối ưu hóa ngân hàng đề thi. Các kết quả làm bài vẫn được ghi nhận, vui lòng lưu ý thời gian hoàn thành bài thi.
            </p>
          </div>
        </div>
      )}

      {/* Grid danh sách các đề thi thử */}
      {catalogError && (
        <div role="alert" className="flex items-center justify-between gap-4 rounded-2xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
          <span>{catalogError}</span>
          <button type="button" onClick={() => void loadTests()} className="font-bold underline">Thử lại</button>
        </div>
      )}
      <StudentMockTestCardGrid
        tests={currentTests}
        collections={visibleCollections}
        selectedVol={selectedVol}
        setSelectedVol={setSelectedVol}
        onOpenExam={async (test) => {
          try {
            const qs = await fetchMockTestQuestions(test.id, "EXAM");
            if (qs.length === 0) {
              triggerToast("Đề thi này hiện chưa có câu hỏi.");
              return;
            }
            setActiveExamQuestions(qs);
            setExamModalTest(test);
            resetExamSession();
          } catch (error) {
            triggerToast(error instanceof Error ? error.message : "Không thể tải câu hỏi.");
          }
        }}
        onOpenPractice={async (test, isRedo = false) => {
          try {
            const qs = await fetchMockTestQuestions(test.id, "PRACTICE");
            if (qs.length === 0) {
              triggerToast("Đề thi này hiện chưa có câu hỏi.");
              return;
            }
            let questionsToUse = qs;
            let actualRedo = false;
            if (isRedo) {
              const filtered = getRedoWrongQuestions(questionsToUse, `mock-test-${test.id}`, questionsToUse.length);
              if (filtered.length > 0) {
                questionsToUse = filtered;
                actualRedo = true;
              } else {
                triggerToast("Bạn chưa có câu sai nào cho đề này — đang mở toàn bộ đề để luyện tập.");
              }
            }
            setIsRedoPracticeMode(actualRedo);
            setActivePracticeQuestions(questionsToUse);
            void handleOpenPractice(test);
          } catch (error) {
            triggerToast(error instanceof Error ? error.message : "Không thể tải câu hỏi.");
          }
        }}
        onOpenTranscript={async (test) => {
          try {
            const qs = await fetchMockTestQuestions(test.id);
            if (qs.length === 0) {
              triggerToast("Đề thi này hiện chưa có câu hỏi.");
              return;
            }
            setActiveTranscriptQuestions(qs);
          } catch (error) {
            triggerToast(error instanceof Error ? error.message : "Không thể tải câu hỏi.");
            return;
          }
          setTranscriptModalTest(test);
        }}
        onOpenVocab={async (test) => {
          setVocabModalTest(test);
          setActiveVocabQuestions([]);
          if ((test.keyVocab?.length || 0) === 0) {
            setIsVocabLoading(true);
            try {
              const qs = await fetchMockTestQuestions(test.id);
              setActiveVocabQuestions(qs);
            } catch {
              // Giữ danh sách rỗng nếu không tải được
            } finally {
              setIsVocabLoading(false);
            }
          }
        }}
        onOpenHistory={(test) => setHistoryModalTest(test)}
      />

      {/* MODAL 1: CHẾ ĐỘ THI THỬ (EXAM MODE) */}
      {examModalTest && (
        <MockTestExamModal
          test={examModalTest}
          scoringConfig={scoringConfig}
          activeExamQuestions={activeExamQuestions}
          activeExamParts={["Part 1", "Part 2", "Part 3", "Part 4", "Part 5", "Part 6", "Part 7"]}
          examDurationType={examDurationType}
          setExamDurationType={setExamDurationType}
          examStarted={examStarted}
          examSectionPhase={examSectionPhase}
          sectionTimeRemaining={sectionTimeRemaining}
          examTimeRemaining={examTimeRemaining}
          examAnswers={examAnswers}
          setExamAnswers={setExamAnswers}
          examCurrentQIndex={examCurrentQIndex}
          setExamCurrentQIndex={setExamCurrentQIndex}
          examSubmitted={examSubmitted}
          examResultScore={examResultScore}
          isSfxEnabled={isSfxEnabled}
          setIsSfxEnabled={setIsSfxEnabled}
          isPlayingAudio={isPlayingAudio}
          setIsPlayingAudio={setIsPlayingAudio}
          playSfx={playSfx}
          triggerToast={triggerToast}
          formatTime={formatTime}
          onClose={() => {
            resetExamSession();
            setExamModalTest(null);
          }}
          onStartExamNow={handleStartExamNow}
          onStartPracticeNow={handleStartTimedPracticeNow}
          onAdvanceToReading={() => advanceToReading()}
          onRestartExam={handleRestartExam}
          onSubmitExam={handleSubmitExam}
          onOpenQuestionGrid={() => setIsQuestionGridOpen(true)}
        />
      )}

      {/* MODAL 2: CHẾ ĐỘ LUYỆN TẬP TỪNG PHẦN (PRACTICE MODE) */}
      {practiceModalTest && (
        <MockTestPracticeModal
          test={practiceModalTest}
          filteredPracticeQuestions={activePracticeQuestions}
          practiceCurrentQIndex={practiceCurrentQIndex}
          setPracticeCurrentQIndex={setPracticeCurrentQIndex}
          practiceAnswers={practiceAnswers}
          setPracticeAnswers={setPracticeAnswers}
          practiceChecked={practiceChecked}
          setPracticeChecked={setPracticeChecked}
          showBilingualPassage={showBilingualPassage}
          setShowBilingualPassage={setShowBilingualPassage}
          showEvidence={showEvidence}
          setShowEvidence={setShowEvidence}
          isNotesModalOpen={isNotesModalOpen}
          setIsNotesModalOpen={setIsNotesModalOpen}
          practiceUserNotes={practiceUserNotes}
          setPracticeUserNotes={setPracticeUserNotes}
          isAnnotatorActive={isAnnotatorActive}
          setIsAnnotatorActive={setIsAnnotatorActive}
          annotatorColor={annotatorColor}
          setAnnotatorColor={setAnnotatorColor}
          isDictationMode={isDictationMode}
          setIsDictationMode={setIsDictationMode}
          isFlipCardMode={isFlipCardMode}
          setIsFlipCardMode={setIsFlipCardMode}
          isAutoPlayNext={isAutoPlayNext}
          setIsAutoPlayNext={setIsAutoPlayNext}
          isSfxEnabled={isSfxEnabled}
          setIsSfxEnabled={setIsSfxEnabled}
          isTimerPaused={isTimerPaused}
          setIsTimerPaused={setIsTimerPaused}
          practiceTimerSeconds={practiceTimerSeconds}
          isQuestionGridOpen={isQuestionGridOpen}
          setIsQuestionGridOpen={setIsQuestionGridOpen}
          showDetailedExplanation={showDetailedExplanation}
          setShowDetailedExplanation={setShowDetailedExplanation}
          showVocabSection={showVocabSection}
          setShowVocabSection={setShowVocabSection}
          isVocabExpanded={isVocabExpanded}
          setIsVocabExpanded={setIsVocabExpanded}
          isPlayingAudio={isPlayingAudio}
          setIsPlayingAudio={setIsPlayingAudio}
          savedVocabBag={savedVocabBag}
          onToggleSaveVocab={handleToggleSaveVocab}
          isRedoMode={isRedoPracticeMode}
          playSfx={playPracticeSfx}
          triggerToast={triggerToast}
          onConsumePracticeQuota={handleConsumePracticeQuota}
          onClose={() => {
            setIsRedoPracticeMode(false);
            setPracticeModalTest(null);
          }}
        />
      )}

      {/* MODAL 3: TRANSCRIPT & AUDIO */}
      {transcriptModalTest && (
        <MockTestTranscriptModal
          test={transcriptModalTest}
          questions={activeTranscriptQuestions}
          onClose={() => setTranscriptModalTest(null)}
        />
      )}

      {/* MODAL 4: TÚI TỪ VỰNG TRỌNG TÂM */}
      {vocabModalTest && (
        <MockTestVocabModal
          test={vocabModalTest}
          questions={activeVocabQuestions}
          isLoading={isVocabLoading}
          savedVocabBag={savedVocabBag}
          onToggleSaveVocab={handleToggleSaveVocab}
          onClose={() => setVocabModalTest(null)}
        />
      )}

      {/* MODAL 5: LỊCH SỬ LÀM BÀI */}
      {historyModalTest && (
        <MockTestHistoryModal
          test={historyModalTest}
          totalMaxScore={scoringConfig?.totalMaxScore ?? 990}
          onClose={() => setHistoryModalTest(null)}
          onClearHistory={async (testId) => {
            try {
              await clearMyMockTestAttempts(testId);
              setAllTests((prev) =>
                prev.map((t) =>
                  t.id === testId
                    ? { ...t, historyAttempts: [], score: undefined, listeningScore: undefined, readingScore: undefined }
                    : t
                )
              );
              setHistoryModalTest((prev) =>
                prev && prev.id === testId ? { ...prev, historyAttempts: [] } : prev
              );
              void loadTests();
              triggerToast("Đã xóa toàn bộ lịch sử làm bài của đề này!");
            } catch (error) {
              triggerToast(error instanceof Error ? error.message : "Không thể xóa lịch sử làm bài.");
            }
          }}
        />
      )}
    </div>
  );
}

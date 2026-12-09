"use client";

import React, { useState } from "react";
import { playUnifiedAnswerSound } from "@/lib/sound";
import { BookOpen, ClipboardCheck, X } from "lucide-react";
import { ExerciseCardData } from "@/app/admin/content/reading/types";
import {
  fetchReadingCardDetails,
  fetchReadingCards,
  saveReadingProgress,
} from "@/lib/api/reading";
import { StudentReadingCardGrid } from "@/components/reading/StudentReadingCardGrid";
import { StudentReadingVocabCartModal } from "@/components/reading/StudentReadingVocabCartModal";
import { ReadingTheoryModal } from "@/components/admin/content/reading/ReadingTheoryModal";
import { ReadingPracticeWorkspace } from "@/components/admin/content/reading/ReadingPracticeWorkspace";
import { LearningQuotaBadge } from "@/components/billing/LearningQuotaBadge";
import { consumeLearningFeature } from "@/lib/api/billing";

export default function StudentReadingPage() {
  const [cards, setCards] = useState<ExerciseCardData[]>([]);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [activePracticeCard, setActivePracticeCard] = useState<ExerciseCardData | null>(null);
  const [readingMode, setReadingMode] = useState<"practice" | "test">("practice");
  const [modePickerState, setModePickerState] = useState<{
    card: ExerciseCardData;
    startIndex: number;
  } | null>(null);
  const [readingStartIndex, setReadingStartIndex] = useState<number>(0);
  const [isReadingRedoWrong, setIsReadingRedoWrong] = useState<boolean>(false);
  const [theoryCard, setTheoryCard] = useState<ExerciseCardData | null>(null);
  const [vocabCartCard, setVocabCartCard] = useState<ExerciseCardData | null>(null);
  const [toastMessage, setToastMessage] = useState<string | null>(null);

  const cardsRef = React.useRef<ExerciseCardData[]>(cards);
  React.useEffect(() => {
    cardsRef.current = cards;
  }, [cards]);

  React.useEffect(() => {
    document.title = "Luyện Thi TOEIC Reading - TOEIC AI";
    let active = true;

    const loadCards = async () => {
      setLoading(true);
      setLoadError(null);
      try {
        const backendCards = await fetchReadingCards();
        if (!active) return;
        cardsRef.current = backendCards;
        setCards(backendCards);
      } catch (error) {
        if (!active) return;
        cardsRef.current = [];
        setCards([]);
        setLoadError(error instanceof Error ? error.message : "Không thể tải nội dung Reading từ máy chủ.");
      } finally {
        if (active) setLoading(false);
      }
    };

    void loadCards();
    const handleUpdated = () => { void loadCards(); };
    const handleStorage = (e: StorageEvent) => {
      if (e.key === "toeic_reading_last_updated") {
        void loadCards();
      }
    };

    window.addEventListener("toeic-reading-cards-updated", handleUpdated);
    window.addEventListener("storage", handleStorage);
    return () => {
      active = false;
      window.removeEventListener("toeic-reading-cards-updated", handleUpdated);
      window.removeEventListener("storage", handleStorage);
    };
  }, []);

  const ensureCardDetails = async (card: ExerciseCardData): Promise<ExerciseCardData> => {
    if (card.detailsLoaded || (card.sampleQuestions && card.sampleQuestions.length > 0)) {
      return card;
    }
    const detailed = await fetchReadingCardDetails(card.id);
    if (!detailed) return card;
    const mergedCard: ExerciseCardData = { ...card, ...detailed, detailsLoaded: true };
    const next = cardsRef.current.map((c) => (c.id === mergedCard.id ? mergedCard : c));
    cardsRef.current = next;
    setCards(next);
    return mergedCard;
  };

  const showToast = (msg: string) => {
    setToastMessage(msg);
    setTimeout(() => {
      setToastMessage(null);
    }, 2800);
  };

  const refreshReadingCards = React.useCallback(async () => {
    try {
      const backendCards = await fetchReadingCards();
      cardsRef.current = backendCards;
      setCards(backendCards);
    } catch {
      // Ignore silent refresh error
    }
  }, []);

  async function startReadingPractice(
    card: ExerciseCardData,
    startIndex = 0,
    isRedo = false,
    mode: "practice" | "test" = "practice"
  ): Promise<boolean> {
    try {
      await consumeLearningFeature("READING_PRACTICE");
      const hydrated = await ensureCardDetails(card);
      setReadingStartIndex(startIndex);
      setIsReadingRedoWrong(isRedo);
      setReadingMode(isRedo ? "practice" : mode);
      setActivePracticeCard(hydrated);
      return true;
    } catch (error) {
      showToast(error instanceof Error ? error.message : "Không thể bắt đầu lượt luyện Reading.");
      return false;
    }
  }

  const handleCardStartRequested = (card: ExerciseCardData, startIndex = 0, isRedo = false) => {
    if (isRedo) {
      void startReadingPractice(card, startIndex, true, "practice");
      return;
    }
    setModePickerState({ card, startIndex });
  };

  const handleResetCardProgress = (card: ExerciseCardData) => {
    try {
      localStorage.removeItem(`toeic_reading_answers_${card.id}`);
    } catch {}
    const next = cardsRef.current.map((c) =>
      c.id === card.id ? { ...c, studiedQuestions: 0, correctAnswers: 0, wrongAnswers: 0 } : c
    );
    cardsRef.current = next;
    setCards(next);
    void saveReadingProgress(card.id, 0, 0, 0);
    showToast(`Đã đặt lại tiến độ bài "${card.title}"`);
  };

  // Web Audio SFX Synthesizer
  const playSfx = (_type?: string) => {
    playUnifiedAnswerSound();
  };

  const publishedCards = React.useMemo(() => {
    return cards.filter((c) => c.status !== "draft");
  }, [cards]);

  const autoOpenedCardRef = React.useRef<string | null>(null);

  React.useEffect(() => {
    if (loading || publishedCards.length === 0 || typeof window === "undefined") return;
    const params = new URLSearchParams(window.location.search);
    const openCardId = params.get("openCard");
    if (!openCardId || autoOpenedCardRef.current === openCardId) return;
    const match = publishedCards.find((c) => c.id === openCardId);
    if (!match) return;
    autoOpenedCardRef.current = openCardId;
    const redoWrong = params.get("redoWrong") === "1";
    void startReadingPractice(match, 0, redoWrong);
  }, [loading, publishedCards]);

  const totalQuestionsCount = React.useMemo(() => {
    return publishedCards.reduce((acc, c) => acc + c.totalQuestions, 0);
  }, [publishedCards]);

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
            <span className="font-semibold text-blue-700 dark:text-blue-400">Luyện đọc Reading</span>
          </p>
          <h1 className="mt-2 text-2xl font-bold tracking-tight text-slate-950 dark:text-white md:text-[28px]">
            Luyện Thi TOEIC Reading Trọng Tâm
          </h1>
        </div>

        <div className="flex flex-wrap items-center gap-2 self-start sm:self-auto">
          <LearningQuotaBadge featureKey="READING" />
          <LearningQuotaBadge featureKey="READING_AI_ASK" />
        </div>
      </header>

      {/* Grid danh sách bài đọc cho học viên */}
      {loadError ? (
        <div role="alert" className="rounded-xl border border-red-200 dark:border-red-900/50 bg-red-50 dark:bg-red-950/40 px-4 py-3 text-sm text-red-700 dark:text-red-300">
          Không thể tải nội dung Reading từ backend: {loadError}
        </div>
      ) : null}
      {!loading && !loadError && cards.length === 0 ? (
        <div className="rounded-xl border border-dashed border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 px-6 py-10 text-center text-sm text-slate-500 dark:text-slate-400">
          Chưa có nội dung Reading được phát hành.
        </div>
      ) : null}
      <StudentReadingCardGrid
        cards={publishedCards}
        onStartPractice={(card, sIdx, isRedo) => {
          handleCardStartRequested(card, sIdx, isRedo);
        }}
        onOpenTheory={(card) => {
          void ensureCardDetails(card).then((hydrated) => setTheoryCard(hydrated));
        }}
        onOpenSaved={(card) => {
          void ensureCardDetails(card).then((hydrated) => setVocabCartCard(hydrated));
        }}
        onResetCardProgress={handleResetCardProgress}
      />

      {/* Modal chọn chế độ Luyện tập hoặc Test khi bấm "Học ngay" */}
      {modePickerState && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/60 backdrop-blur-xs p-4 animate-in fade-in duration-150"
          onClick={() => setModePickerState(null)}
        >
          <div
            className="w-full max-w-md rounded-3xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 shadow-2xl p-6 space-y-5"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-start justify-between gap-3">
              <div className="min-w-0">
                <span className="inline-block px-2.5 py-0.5 rounded-full bg-blue-50 dark:bg-blue-950/70 text-blue-700 dark:text-blue-300 text-[11px] font-extrabold uppercase border border-blue-200 dark:border-blue-800">
                  {modePickerState.card.category} · {modePickerState.card.totalQuestions} câu
                </span>
                <h3 className="mt-1.5 text-lg font-extrabold text-slate-900 dark:text-white leading-snug">
                  Chọn chế độ làm bài
                </h3>
                <p className="mt-0.5 text-xs text-slate-500 dark:text-slate-400 line-clamp-1">
                  {modePickerState.card.title}
                </p>
              </div>
              <button
                type="button"
                onClick={() => setModePickerState(null)}
                aria-label="Đóng"
                className="w-8 h-8 rounded-full bg-slate-100 dark:bg-slate-800 text-slate-500 hover:bg-slate-200 dark:hover:bg-slate-700 flex items-center justify-center cursor-pointer shrink-0"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <button
                type="button"
                onClick={() => {
                  const target = modePickerState;
                  setModePickerState(null);
                  void startReadingPractice(target.card, target.startIndex, false, "practice");
                }}
                className="group text-left rounded-2xl border-2 border-emerald-200 dark:border-emerald-800/80 bg-emerald-50/70 dark:bg-emerald-950/30 hover:border-emerald-500 hover:bg-emerald-50 dark:hover:bg-emerald-950/60 p-4 transition-all cursor-pointer space-y-2 shadow-2xs"
              >
                <div className="w-10 h-10 rounded-xl bg-emerald-600 text-white flex items-center justify-center shadow-xs group-hover:scale-105 transition-transform">
                  <BookOpen className="w-5 h-5" />
                </div>
                <div>
                  <div className="text-sm font-extrabold text-emerald-900 dark:text-emerald-200">
                    Luyện tập
                  </div>
                  <p className="mt-1 text-xs text-slate-600 dark:text-slate-300 leading-relaxed">
                    Làm xong câu nào xem ngay đáp án, dịch nghĩa, giải thích và từ cần học câu đó.
                  </p>
                </div>
              </button>

              <button
                type="button"
                onClick={() => {
                  const target = modePickerState;
                  setModePickerState(null);
                  void startReadingPractice(target.card, 0, false, "test");
                }}
                className="group text-left rounded-2xl border-2 border-blue-200 dark:border-blue-800/80 bg-blue-50/70 dark:bg-blue-950/30 hover:border-blue-600 hover:bg-blue-50 dark:hover:bg-blue-950/60 p-4 transition-all cursor-pointer space-y-2 shadow-2xs"
              >
                <div className="w-10 h-10 rounded-xl bg-blue-600 text-white flex items-center justify-center shadow-xs group-hover:scale-105 transition-transform">
                  <ClipboardCheck className="w-5 h-5" />
                </div>
                <div>
                  <div className="text-sm font-extrabold text-blue-900 dark:text-blue-200">
                    Test
                  </div>
                  <p className="mt-1 text-xs text-slate-600 dark:text-slate-300 leading-relaxed">
                    Làm hết toàn bộ các câu rồi nộp bài để chấm điểm tổng thể và xem lại từng câu.
                  </p>
                </div>
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Modal Giỏ từ vựng cá nhân */}
      {vocabCartCard && (
        <StudentReadingVocabCartModal
          card={vocabCartCard}
          onClose={() => setVocabCartCard(null)}
        />
      )}

      {/* Modal Xem Lý Thuyết */}
      {theoryCard && (
        <ReadingTheoryModal
          card={theoryCard}
          onClose={() => setTheoryCard(null)}
          onStartPractice={() => {
            if (theoryCard) {
              const chosenCard = theoryCard;
              setTheoryCard(null);
              setModePickerState({ card: chosenCard, startIndex: 0 });
            }
          }}
        />
      )}

      {/* Không gian luyện tập / Test Reading chuyên sâu */}
      {activePracticeCard && (
        <ReadingPracticeWorkspace
          card={activePracticeCard}
          mode={readingMode}
          initialQuestionIndex={readingStartIndex}
          isRedoWrongOnly={isReadingRedoWrong}
          onProgressUpdated={() => {
            void refreshReadingCards();
          }}
          onClose={() => {
            setActivePracticeCard(null);
            setIsReadingRedoWrong(false);
            void refreshReadingCards();
          }}
          playSfx={playSfx}
          showToast={showToast}
          showTimer={true}
          enableReadingAi
        />
      )}
    </div>
  );
}

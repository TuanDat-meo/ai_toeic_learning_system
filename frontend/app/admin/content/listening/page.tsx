"use client";

import React, { useEffect, useState, useMemo } from "react";
import { Sparkles, AlertTriangle } from "lucide-react";
import { DictationCardData, DictationQuestion, LevelCategoryCardData } from "./types";
import {
  createListeningCard,
  createListeningUnit,
  deleteListeningCard,
  deleteListeningUnit,
  fetchAdminListeningCards,
  fetchAdminListeningUnits,
  updateListeningCard,
  updateListeningCardStatus,
  updateListeningUnit,
  updateListeningUnitStatus,
  inferToeicPartByQuestionNumber,
  normalizeCleanMediaUrl,
  isSyntacticallyValidMediaUrl,
  verifyListeningMediaUrls,
} from "@/lib/api/listening";
import { ListeningHeader, ListeningAdminTab } from "@/components/admin/content/listening/ListeningHeader";
import {
  ListeningAudioAssetsView,
  ListeningAccentMatrixView,
} from "@/components/admin/content/listening/ListeningViews";
import { ListeningDictationTab } from "@/components/admin/content/listening/ListeningDictationTab";
import { ListeningPartTab } from "@/components/admin/content/listening/ListeningPartTab";
import { ListeningDictationModal } from "@/components/admin/content/listening/ListeningDictationModal";
import { playUnifiedAnswerSound } from "@/lib/sound";
import { ListeningQuizModal } from "@/components/admin/content/listening/ListeningQuizModal";
import { exportToExcel } from "@/lib/exportExcel";
import {
  VocabBagModal,
  TheoryModal,
  DeleteProgressModal,
  ReviewQuestionsModal,
  DictationFormModal,
  DeleteDictationModal,
  LevelFormModal,
  DeleteLevelModal,
} from "@/components/admin/content/listening/ListeningModals";
import { ListeningBulkImportModal } from "@/components/admin/content/listening/ListeningBulkImportModal";

const EMPTY_LISTENING_QUESTION: DictationQuestion = {
  id: 0,
  part: "Part 1",
  audioUrl: "",
  fullTranscript: "",
  vietnameseTranslation: "",
  options: { A: "", B: "", C: "", D: "" },
  correctAnswer: "A",
  explanation: "",
};

export default function ListeningPage() {
  // --- STATES CHÍNH ---
  const [activeAdminTab, setActiveAdminTab] = useState<ListeningAdminTab>("listening_units");
  const [activeTab, setActiveTab] = useState<"dictation" | "part1" | "part2" | "part3" | "part4">("dictation");
  const [selectedYear, setSelectedYear] = useState<string>("ALL");

  // Dữ liệu cards
  const [dictationCards, setDictationCards] = useState<DictationCardData[]>([]);
  const [part1Levels, setPart1Levels] = useState<LevelCategoryCardData[]>([]);
  const [part1Categories, setPart1Categories] = useState<LevelCategoryCardData[]>([]);
  const [part2Levels, setPart2Levels] = useState<LevelCategoryCardData[]>([]);
  const [part2Categories, setPart2Categories] = useState<LevelCategoryCardData[]>([]);
  const [part3Levels, setPart3Levels] = useState<LevelCategoryCardData[]>([]);
  const [part3Categories, setPart3Categories] = useState<LevelCategoryCardData[]>([]);
  const [part4Levels, setPart4Levels] = useState<LevelCategoryCardData[]>([]);
  const [part4Categories, setPart4Categories] = useState<LevelCategoryCardData[]>([]);
  const [dataLoadError, setDataLoadError] = useState<string | null>(null);
  const [showBulkImportModal, setShowBulkImportModal] = useState(false);

  const reloadListeningData = React.useCallback(() => {
    Promise.all([fetchAdminListeningCards(), fetchAdminListeningUnits()])
      .then(([cards, units]) => {
        setDictationCards(cards);
        const byPart = (part: LevelCategoryCardData["part"], type: "level" | "category") =>
          units.filter((unit) => unit.part === part && unit.type === type);
        setPart1Levels(byPart("Part 1", "level"));
        setPart1Categories(byPart("Part 1", "category"));
        setPart2Levels(byPart("Part 2", "level"));
        setPart2Categories(byPart("Part 2", "category"));
        setPart3Levels(byPart("Part 3", "level"));
        setPart3Categories(byPart("Part 3", "category"));
        setPart4Levels(byPart("Part 4", "level"));
        setPart4Categories(byPart("Part 4", "category"));
        setDataLoadError(null);
      })
      .catch((error: unknown) => {
        setDataLoadError(error instanceof Error ? error.message : "Không thể tải dữ liệu nghe.");
      });
  }, []);

  useEffect(() => {
    let active = true;
    Promise.all([fetchAdminListeningCards(), fetchAdminListeningUnits()])
      .then(([cards, units]) => {
        if (!active) return;
        setDictationCards(cards);
        const byPart = (part: LevelCategoryCardData["part"], type: "level" | "category") =>
          units.filter((unit) => unit.part === part && unit.type === type);
        setPart1Levels(byPart("Part 1", "level"));
        setPart1Categories(byPart("Part 1", "category"));
        setPart2Levels(byPart("Part 2", "level"));
        setPart2Categories(byPart("Part 2", "category"));
        setPart3Levels(byPart("Part 3", "level"));
        setPart3Categories(byPart("Part 3", "category"));
        setPart4Levels(byPart("Part 4", "level"));
        setPart4Categories(byPart("Part 4", "category"));
        setDataLoadError(null);
      })
      .catch((error: unknown) => {
        if (active) setDataLoadError(error instanceof Error ? error.message : "Không thể tải dữ liệu nghe.");
      });
    return () => { active = false; };
  }, []);

  const [savedVocabBag, setSavedVocabBag] = useState<string[]>([]);
  const [flaggedReviewIds, setFlaggedReviewIds] = useState<number[]>([]);
  const [toastMessage, setToastMessage] = useState<string | null>(null);

  const triggerToast = (msg: string) => {
    setToastMessage(msg);
    setTimeout(() => setToastMessage(null), 3000);
  };

  // Modal 1: Dictation Practice Studio
  const [dictationModalCard, setDictationModalCard] = useState<DictationCardData | null>(null);
  const [activeDictationQIndex, setActiveDictationQIndex] = useState(0);
  const [dictationUserInputs, setDictationUserInputs] = useState<{ [qId: number]: string }>({});
  const [dictationChecked, setDictationChecked] = useState<{ [qId: number]: boolean }>({});
  const [dictationSubTab, setDictationSubTab] = useState<"chep" | "check" | "full">("chep");
  const [fillPercentage, setFillPercentage] = useState<30 | 50 | 100>(50);
  const [revealedWordCount, setRevealedWordCount] = useState<number>(0);
  const [replayCount, setReplayCount] = useState<number>(1);
  const [audioSpeed, setAudioSpeed] = useState<"0.8" | "1.0" | "1.2">("1.0");

  // Modal 2: Quiz Practice
  const [quizModalCard, setQuizModalCard] = useState<LevelCategoryCardData | null>(null);
  const [activeQuizQIndex, setActiveQuizQIndex] = useState(0);
  const [quizSelectedOption, setQuizSelectedOption] = useState<{ [qId: number]: string }>({});
  const [quizAnswerChecked, setQuizAnswerChecked] = useState<{ [qId: number]: boolean }>({});
  const [showBilingualQuiz, setShowBilingualQuiz] = useState(false);
  const [, setIsQuestionGridOpen] = useState(false);
  const [, setIsNotesModalOpen] = useState(false);

  // Audio & SFX
  const [isPlayingAudio, setIsPlayingAudio] = useState(false);
  const [isSfxEnabled, setIsSfxEnabled] = useState(true);

  const playAudio = (text: string) => {
    if (!isSfxEnabled || !text.trim()) return;
    if (text.startsWith("http://") || text.startsWith("https://")) {
      const audio = new Audio(text);
      audio.play().catch(() => {});
      return;
    }
    if (typeof window !== "undefined" && "speechSynthesis" in window) {
      window.speechSynthesis.cancel();
      const utterance = new SpeechSynthesisUtterance(text);
      utterance.lang = "en-US";
      utterance.rate = 0.9;
      window.speechSynthesis.speak(utterance);
    }
  };

  const playSfx = (_type?: string) => {
    if (!isSfxEnabled) return;
    playUnifiedAnswerSound();
  };

  // Popup modals states
  const [vocabBagModalData, setVocabBagModalData] = useState<{
    title: string;
    items: { word: string; ipa: string; meaning: string; example?: string }[];
  } | null>(null);

  const [theoryModalData, setTheoryModalData] = useState<{
    title: string;
    summary: string;
    rules: string[];
  } | null>(null);

  const [deleteConfirmTarget, setDeleteConfirmTarget] = useState<{
    type: "dictation" | "level";
    id: string;
    title: string;
  } | null>(null);

  const [showReviewQuestionsModal, setShowReviewQuestionsModal] = useState(false);

  // CRUD Dictation
  const [statusFilter, setStatusFilter] = useState<"ALL" | "PUBLISHED" | "DRAFT" | "MISSING_AUDIO">("ALL");
  const [brokenAudioUrlSet, setBrokenAudioUrlSet] = useState<Set<string>>(() => new Set());
  const [showDictationModal, setShowDictationModal] = useState(false);
  const [editingDictationCard, setEditingDictationCard] = useState<DictationCardData | null>(null);
  const [dictationFormTitle, setDictationFormTitle] = useState("");
  const [dictationFormAudioUrl, setDictationFormAudioUrl] = useState("");
  const [dictationFormTranscript, setDictationFormTranscript] = useState("");
  const [dictationFormTranslation, setDictationFormTranslation] = useState("");
  const [dictationFormTestNum, setDictationFormTestNum] = useState(1);
  const [dictationFormPart, setDictationFormPart] = useState<"ALL" | "Part 1" | "Part 2" | "Part 3" | "Part 4">("Part 1");
  const [dictationFormYear, setDictationFormYear] = useState<string>("2024");
  const [dictationFormQuestions, setDictationFormQuestions] = useState(1);
  const [dictationFormContentStatus, setDictationFormContentStatus] = useState<"DRAFT" | "PUBLISHED">("PUBLISHED");
  const [dictationQuestionsList, setDictationQuestionsList] = useState<DictationQuestion[]>([
    { ...EMPTY_LISTENING_QUESTION, id: 1 },
  ]);
  const [deleteDictationConfirm, setDeleteDictationConfirm] = useState<DictationCardData | null>(null);

  // CRUD Level / Category
  const [showLevelModal, setShowLevelModal] = useState(false);
  const [editingLevelCard, setEditingLevelCard] = useState<LevelCategoryCardData | null>(null);
  const [levelFormPart, setLevelFormPart] = useState<"Part 1" | "Part 2" | "Part 3" | "Part 4">("Part 1");
  const [levelFormType, setLevelFormType] = useState<"level" | "category">("level");
  const [levelFormTargetLevel, setLevelFormTargetLevel] = useState("Level 1 (0–350)");
  const [levelFormTitle, setLevelFormTitle] = useState("");
  const [levelFormQuestions, setLevelFormQuestions] = useState(1);
  const [levelFormTheory, setLevelFormTheory] = useState("");
  const [levelFormRules, setLevelFormRules] = useState("");
  const [levelFormContentStatus, setLevelFormContentStatus] = useState<"DRAFT" | "PUBLISHED">("PUBLISHED");
  const [levelFormQuestionsList, setLevelFormQuestionsList] = useState<DictationQuestion[]>([
    { ...EMPTY_LISTENING_QUESTION, id: 1 },
  ]);
  const [deleteLevelConfirm, setDeleteLevelConfirm] = useState<LevelCategoryCardData | null>(null);

  // Handlers
  const handleOpenAddDictation = () => {
    setEditingDictationCard(null);
    setDictationFormTitle("");
    setDictationFormAudioUrl("");
    setDictationFormTranscript("");
    setDictationFormTranslation("");
    setDictationFormTestNum(1);
    setDictationFormPart("Part 1");
    setDictationFormYear(selectedYear === "ALL" ? "2024" : selectedYear);
    setDictationFormQuestions(1);
    setDictationFormContentStatus("PUBLISHED");
    setDictationQuestionsList([{ ...EMPTY_LISTENING_QUESTION, id: 1, part: "Part 1" }]);
    setShowDictationModal(true);
  };

  const handleOpenEditDictation = (card: DictationCardData, e?: React.MouseEvent) => {
    if (e) e.stopPropagation();
    setEditingDictationCard(card);
    const q1 = card.questions?.[0];
    const list = card.questions && card.questions.length > 0
      ? card.questions.map((q, idx) => ({ ...q, id: q.id || idx + 1, part: card.part }))
      : [{ ...EMPTY_LISTENING_QUESTION, id: 1, part: card.part }];
    setDictationFormTitle(card.title || `Test ${card.testNumber} - ${card.part}`);
    setDictationFormAudioUrl(q1?.audioUrl || "");
    setDictationFormTranscript(q1?.fullTranscript || "");
    setDictationFormTranslation(q1?.vietnameseTranslation || "");
    setDictationFormTestNum(card.testNumber);
    setDictationFormPart(card.part);
    setDictationFormYear(card.year);
    setDictationFormQuestions(list.length);
    setDictationFormContentStatus(card.contentStatus === "DRAFT" ? "DRAFT" : "PUBLISHED");
    setDictationQuestionsList(list);
    setShowDictationModal(true);
  };

  const handleSaveDictation = async (e: React.FormEvent, statusOverride?: "DRAFT" | "PUBLISHED") => {
    e.preventDefault();
    const targetStatus = statusOverride || dictationFormContentStatus;
    if (!dictationFormTitle.trim()) {
      triggerToast("Vui lòng nhập tiêu đề bài luyện nghe! ⚠️");
      return;
    }

    const normalizedQuestions = dictationQuestionsList.map((q, idx) => {
      const resolvedPart: DictationCardData["part"] =
        dictationFormPart === "ALL"
          ? q.part || inferToeicPartByQuestionNumber(idx + 1)
          : editingDictationCard
          ? (dictationFormPart as DictationCardData["part"])
          : q.part || (dictationFormPart as DictationCardData["part"]);
      return {
        ...q,
        id: q.id && q.id > 0 ? q.id : idx + 1,
        part: resolvedPart,
        audioUrl: (q.audioUrl || "").trim(),
        fullTranscript: (q.fullTranscript || "").trim(),
        vietnameseTranslation: (q.vietnameseTranslation || "").trim(),
      };
    });

    const firstQ = normalizedQuestions[0];
    if (targetStatus === "PUBLISHED" && (!firstQ || !firstQ.fullTranscript || !firstQ.audioUrl)) {
      triggerToast("Để xuất bản, vui lòng nhập đầy đủ Audio MP3 và Transcript cho các câu! ⚠️");
      return;
    }

    const distinctParts = Array.from(new Set(normalizedQuestions.map((q) => q.part)));
    const shouldSplitByPart = !editingDictationCard && (dictationFormPart === "ALL" || distinctParts.length > 1);

    try {
      const statusLabel = targetStatus === "DRAFT" ? "Bản nháp" : "Đã xuất bản";
      if (shouldSplitByPart) {
        const partOrder: DictationCardData["part"][] = ["Part 1", "Part 2", "Part 3", "Part 4"];
        const createdCards: DictationCardData[] = [];
        const baseTitle = dictationFormTitle.trim().replace(/\s*-\s*Part\s*[1-4]\b/i, "").trim();

        for (const p of partOrder) {
          const partQuestions = normalizedQuestions
            .filter((q) => q.part === p)
            .map((q, i) => ({ ...q, id: i + 1, part: p }));
          if (partQuestions.length === 0) continue;

          const pFirst = partQuestions[0];
          const cardTitle = distinctParts.length === 1 ? dictationFormTitle.trim() : `${baseTitle} - ${p}`;
          const saved = await createListeningCard({
            title: cardTitle,
            testNumber: dictationFormTestNum,
            part: p,
            year: dictationFormYear,
            totalQuestions: partQuestions.length,
            audioUrl: pFirst?.audioUrl || "",
            fullTranscript: pFirst?.fullTranscript || "",
            vietnameseTranslation: pFirst?.vietnameseTranslation || "",
            questions: partQuestions,
            contentStatus: targetStatus,
          });
          createdCards.push(saved);
        }

        setDictationCards((prev) => [...createdCards, ...prev]);
        triggerToast(
          `Đã tự động tách & tạo ${createdCards.length} bài (${createdCards.map((c) => `${c.part}: ${c.totalQuestions} câu`).join(", ")} · ${statusLabel})! 🎉`
        );
        setShowDictationModal(false);
        return;
      }

      const targetSinglePart: DictationCardData["part"] =
        dictationFormPart === "ALL" ? firstQ?.part || "Part 1" : dictationFormPart;
      const singlePartQuestions = normalizedQuestions.map((q, idx) => ({
        ...q,
        id: q.id && q.id > 0 ? q.id : idx + 1,
        part: targetSinglePart,
      }));

      const request = {
        title: dictationFormTitle.trim(),
        testNumber: dictationFormTestNum,
        part: targetSinglePart,
        year: dictationFormYear,
        totalQuestions: singlePartQuestions.length,
        audioUrl: firstQ?.audioUrl || "",
        fullTranscript: firstQ?.fullTranscript || "",
        vietnameseTranslation: firstQ?.vietnameseTranslation || "",
        questions: singlePartQuestions,
        contentStatus: targetStatus,
      };

      const savedCard = editingDictationCard
        ? await updateListeningCard(editingDictationCard.id, request)
        : await createListeningCard(request);
      setDictationCards((prev) =>
        editingDictationCard
          ? prev.map((card) => (card.id === savedCard.id ? savedCard : card))
          : [savedCard, ...prev]
      );
      triggerToast(
        editingDictationCard
          ? `Đã cập nhật bài nghe "${dictationFormTitle}" (${singlePartQuestions.length} câu · ${statusLabel})! 💾`
          : `Đã tạo bài nghe "${dictationFormTitle}" (${singlePartQuestions.length} câu · ${statusLabel})! 🎉`
      );
      setShowDictationModal(false);
    } catch (error) {
      triggerToast(error instanceof Error ? error.message : "Không thể lưu bài nghe.");
    }
  };

  const handleToggleDictationStatus = async (card: DictationCardData, e?: React.MouseEvent) => {
    if (e) e.stopPropagation();
    const nextStatus: "DRAFT" | "PUBLISHED" = card.contentStatus === "DRAFT" ? "PUBLISHED" : "DRAFT";
    try {
      const updated = await updateListeningCardStatus(card.id, nextStatus);
      setDictationCards((prev) => prev.map((c) => (c.id === updated.id ? updated : c)));
      triggerToast(
        nextStatus === "PUBLISHED"
          ? `🚀 Đã xuất bản bài nghe "${card.title || card.part}" cho học viên!`
          : `📝 Đã chuyển bài nghe "${card.title || card.part}" về Bản nháp!`
      );
    } catch (error) {
      triggerToast(error instanceof Error ? error.message : "Không thể đổi trạng thái bài nghe.");
    }
  };

  const handleConfirmDeleteDictationCard = async () => {
    if (!deleteDictationConfirm) return;
    try {
      await deleteListeningCard(deleteDictationConfirm.id);
      setDictationCards((prev) => prev.filter((c) => c.id !== deleteDictationConfirm.id));
      triggerToast(`Đã xóa bài nghe ${deleteDictationConfirm.part} - Test ${deleteDictationConfirm.testNumber}! 🗑️`);
      setDeleteDictationConfirm(null);
    } catch (error) {
      triggerToast(error instanceof Error ? error.message : "Không thể xóa bài nghe.");
    }
  };

  const handleOpenAddLevel = (part: "Part 1" | "Part 2" | "Part 3" | "Part 4", type: "level" | "category" = "level") => {
    setEditingLevelCard(null);
    setLevelFormPart(part);
    setLevelFormType(type);
    setLevelFormTargetLevel(type === "level" ? "Level 1 (0–350)" : "");
    setLevelFormTitle("");
    setLevelFormQuestions(1);
    setLevelFormTheory("");
    setLevelFormRules("");
    setLevelFormContentStatus("PUBLISHED");
    setLevelFormQuestionsList([{ ...EMPTY_LISTENING_QUESTION, id: 1, part }]);
    setShowLevelModal(true);
  };

  const handleOpenEditLevel = (card: LevelCategoryCardData, e?: React.MouseEvent) => {
    if (e) e.stopPropagation();
    setEditingLevelCard(card);
    setLevelFormPart(card.part);
    setLevelFormType(card.type);
    setLevelFormTargetLevel(card.targetLevel || (card.type === "level" ? "Level 1 (0–350)" : ""));
    setLevelFormTitle(card.title);
    const list = card.questions && card.questions.length > 0
      ? card.questions.map((q, idx) => ({ ...q, id: q.id || idx + 1, part: card.part }))
      : [{ ...EMPTY_LISTENING_QUESTION, id: 1, part: card.part }];
    setLevelFormQuestions(list.length);
    setLevelFormTheory(card.theorySummary);
    setLevelFormRules(card.rules.join("\n"));
    setLevelFormContentStatus(card.contentStatus === "DRAFT" ? "DRAFT" : "PUBLISHED");
    setLevelFormQuestionsList(list);
    setShowLevelModal(true);
  };

  const handleSaveLevel = async (e: React.FormEvent, statusOverride?: "DRAFT" | "PUBLISHED") => {
    e.preventDefault();
    const targetStatus = statusOverride || levelFormContentStatus;
    if (!levelFormTitle.trim()) {
      triggerToast("Vui lòng nhập tên chủ điểm!");
      return;
    }
    const part = levelFormPart;
    const requiredKeys = part === "Part 2" ? ["A", "B", "C"] : ["A", "B", "C", "D"];
    if (targetStatus === "PUBLISHED") {
      for (let i = 0; i < levelFormQuestionsList.length; i++) {
        const q = levelFormQuestionsList[i];
        const options = q.options || {};
        if (
          !q.audioUrl?.trim() ||
          !q.fullTranscript?.trim() ||
          !requiredKeys.every((key) => options[key]?.trim()) ||
          !q.correctAnswer
        ) {
          triggerToast(`Câu ${i + 1}: Vui lòng nhập audio, transcript, đủ các lựa chọn (${requiredKeys.join(", ")}) và đáp án đúng.`);
          return;
        }
      }
    }
    const rulesArray = levelFormRules.split("\n").map((r) => r.trim()).filter(Boolean);
    const savedQuestions: DictationQuestion[] = levelFormQuestionsList.map((q, idx) => {
      const options = q.options || {};
      const savedOptions: { [key: string]: string } = {
        A: options.A || "",
        B: options.B || "",
        C: options.C || "",
      };
      if (part !== "Part 2" || options.D?.trim()) {
        savedOptions.D = options.D || "";
      }
      return {
        ...q,
        id: q.id || idx + 1,
        part,
        options: savedOptions,
      };
    });
    const request = {
      part,
      type: levelFormType,
      title: levelFormTitle.trim(),
      targetLevel: levelFormType === "level" ? (levelFormTargetLevel.trim() || "Level 1 (0–350)") : undefined,
      totalQuestions: savedQuestions.length,
      theorySummary: levelFormTheory.trim(),
      rules: rulesArray.length > 0 ? rulesArray : editingLevelCard?.rules || [],
      vocabBag: editingLevelCard?.vocabBag || [],
      questions: savedQuestions,
      contentStatus: targetStatus,
    };
    try {
      const savedUnit = editingLevelCard
        ? await updateListeningUnit(editingLevelCard.id, request)
        : await createListeningUnit(request);
      const syncUnitList = (
        targetPart: LevelCategoryCardData["part"],
        targetType: "level" | "category",
        updater: React.Dispatch<React.SetStateAction<LevelCategoryCardData[]>>
      ) => {
        const matches = savedUnit.part === targetPart && savedUnit.type === targetType;
        updater((prev) => {
          const exists = prev.some((unit) => unit.id === savedUnit.id);
          if (!matches) {
            return exists ? prev.filter((unit) => unit.id !== savedUnit.id) : prev;
          }
          return exists
            ? prev.map((unit) => (unit.id === savedUnit.id ? savedUnit : unit))
            : [savedUnit, ...prev];
        });
      };
      syncUnitList("Part 1", "level", setPart1Levels);
      syncUnitList("Part 1", "category", setPart1Categories);
      syncUnitList("Part 2", "level", setPart2Levels);
      syncUnitList("Part 2", "category", setPart2Categories);
      syncUnitList("Part 3", "level", setPart3Levels);
      syncUnitList("Part 3", "category", setPart3Categories);
      syncUnitList("Part 4", "level", setPart4Levels);
      syncUnitList("Part 4", "category", setPart4Categories);
      const statusLabel = targetStatus === "DRAFT" ? "Bản nháp" : "Đã xuất bản";
      triggerToast(editingLevelCard
        ? `Đã cập nhật chủ điểm "${levelFormTitle}" (${savedQuestions.length} câu · ${statusLabel})! 💾`
        : `Đã thêm chủ điểm "${savedUnit.title}" (${savedQuestions.length} câu · ${statusLabel})! 🎉`);
      setShowLevelModal(false);
    } catch (error) {
      triggerToast(error instanceof Error ? error.message : "Không thể lưu chủ điểm nghe.");
    }
  };

  const handleToggleLevelStatus = async (card: LevelCategoryCardData, e?: React.MouseEvent) => {
    if (e) e.stopPropagation();
    const nextStatus: "DRAFT" | "PUBLISHED" = card.contentStatus === "DRAFT" ? "PUBLISHED" : "DRAFT";
    try {
      const updated = await updateListeningUnitStatus(card.id, nextStatus);
      const replaceInList = (prev: LevelCategoryCardData[]) =>
        prev.map((u) => (u.id === updated.id ? updated : u));
      setPart1Levels(replaceInList);
      setPart1Categories(replaceInList);
      setPart2Levels(replaceInList);
      setPart2Categories(replaceInList);
      setPart3Levels(replaceInList);
      setPart3Categories(replaceInList);
      setPart4Levels(replaceInList);
      setPart4Categories(replaceInList);
      triggerToast(
        nextStatus === "PUBLISHED"
          ? `🚀 Đã xuất bản chủ điểm "${card.title}" cho học viên!`
          : `📝 Đã chuyển chủ điểm "${card.title}" về Bản nháp!`
      );
    } catch (error) {
      triggerToast(error instanceof Error ? error.message : "Không thể đổi trạng thái chủ điểm.");
    }
  };

  const handleConfirmDeleteLevelCard = async () => {
    if (!deleteLevelConfirm) return;
    const filterOut = (list: LevelCategoryCardData[]) => list.filter((c) => c.id !== deleteLevelConfirm.id);
    try {
      await deleteListeningUnit(deleteLevelConfirm.id);
      if (deleteLevelConfirm.part === "Part 1") {
        if (deleteLevelConfirm.type === "level") setPart1Levels(filterOut);
        else setPart1Categories(filterOut);
      } else if (deleteLevelConfirm.part === "Part 2") {
        if (deleteLevelConfirm.type === "level") setPart2Levels(filterOut);
        else setPart2Categories(filterOut);
      } else if (deleteLevelConfirm.part === "Part 3") {
        if (deleteLevelConfirm.type === "level") setPart3Levels(filterOut);
        else setPart3Categories(filterOut);
      } else if (deleteLevelConfirm.part === "Part 4") {
        if (deleteLevelConfirm.type === "level") setPart4Levels(filterOut);
        else setPart4Categories(filterOut);
      }
      triggerToast(`Đã xóa chủ điểm "${deleteLevelConfirm.title}"! 🗑️`);
      setDeleteLevelConfirm(null);
    } catch (error) {
      triggerToast(error instanceof Error ? error.message : "Không thể xóa chủ điểm nghe.");
    }
  };

  const handleOpenDictationPractice = (card: DictationCardData) => {
    setDictationModalCard(card);
    setActiveDictationQIndex(0);
    setDictationUserInputs({});
    setDictationChecked({});
    setIsPlayingAudio(false);
  };

  const handleOpenQuizPractice = (card: LevelCategoryCardData) => {
    setQuizModalCard(card);
    setActiveQuizQIndex(0);
    setQuizSelectedOption({});
    setQuizAnswerChecked({});
    setIsPlayingAudio(false);
  };

  const handleToggleSaveWord = (word: string) => {
    if (savedVocabBag.includes(word)) {
      setSavedVocabBag((prev) => prev.filter((w) => w !== word));
      triggerToast(`Đã bỏ từ "${word}" khỏi giỏ từ.`);
    } else {
      setSavedVocabBag((prev) => [...prev, word]);
      triggerToast(`✨ Đã lưu từ "${word}" vào giỏ từ vựng cá nhân!`);
    }
  };

  const handleToggleFlagReview = (qId: number) => {
    if (flaggedReviewIds.includes(qId)) {
      setFlaggedReviewIds((prev) => prev.filter((id) => id !== qId));
      triggerToast(`Đã gỡ câu ${qId} khỏi danh sách cần luyện lại.`);
    } else {
      setFlaggedReviewIds((prev) => [...prev, qId]);
      triggerToast(`Đã thêm câu ${qId} vào "Câu cần luyện lại"!`);
    }
  };

  const handleConfirmDeleteProgress = () => {
    if (!deleteConfirmTarget) return;
    if (deleteConfirmTarget.type === "dictation") {
      setDictationCards((prev) =>
        prev.map((c) => (c.id === deleteConfirmTarget.id ? { ...c, completedQuestions: 0, status: "Chưa bắt đầu" } : c))
      );
    } else {
      const reset = (c: LevelCategoryCardData) =>
        c.id === deleteConfirmTarget.id
          ? { ...c, completedQuestions: 0, correctCount: 0, wrongCount: 0, status: "Chưa luyện tập" as const }
          : c;
      setPart1Levels((prev) => prev.map(reset));
      setPart1Categories((prev) => prev.map(reset));
      setPart2Levels((prev) => prev.map(reset));
      setPart2Categories((prev) => prev.map(reset));
      setPart3Levels((prev) => prev.map(reset));
      setPart3Categories((prev) => prev.map(reset));
      setPart4Levels((prev) => prev.map(reset));
      setPart4Categories((prev) => prev.map(reset));
    }
    triggerToast(`Đã đặt lại tiến độ cho ${deleteConfirmTarget.title}!`);
    setDeleteConfirmTarget(null);
  };

  useEffect(() => {
    const allUrls: string[] = [];
    const collectFromQuestions = (questions?: DictationQuestion[]) => {
      if (!Array.isArray(questions)) return;
      for (const q of questions) {
        const clean = normalizeCleanMediaUrl(q.audioUrl);
        if (clean) allUrls.push(clean);
      }
    };
    dictationCards.forEach((c) => collectFromQuestions(c.questions));
    [
      ...part1Levels,
      ...part1Categories,
      ...part2Levels,
      ...part2Categories,
      ...part3Levels,
      ...part3Categories,
      ...part4Levels,
      ...part4Categories,
    ].forEach((u) => collectFromQuestions(u.questions));

    if (allUrls.length === 0) {
      setBrokenAudioUrlSet(new Set());
      return;
    }

    let cancelled = false;
    void verifyListeningMediaUrls(allUrls).then((broken) => {
      if (!cancelled) {
        setBrokenAudioUrlSet(new Set(broken));
      }
    });
    return () => {
      cancelled = true;
    };
  }, [
    dictationCards,
    part1Levels,
    part1Categories,
    part2Levels,
    part2Categories,
    part3Levels,
    part3Categories,
    part4Levels,
    part4Categories,
  ]);

  const isQuestionAudioProblematic = (rawUrl?: string): boolean => {
    const clean = normalizeCleanMediaUrl(rawUrl);
    if (!clean) return true;
    if (!isSyntacticallyValidMediaUrl(clean)) return true;
    return brokenAudioUrlSet.has(clean);
  };

  const countMissingAudioInCard = (card: {
    questions?: DictationQuestion[];
    totalQuestions?: number;
    audioUrl?: string;
  }): number => {
    const qList = Array.isArray(card.questions) ? card.questions : [];
    if (qList.length > 0) {
      return qList.filter((q) => isQuestionAudioProblematic(q.audioUrl)).length;
    }
    const total = card.totalQuestions || 0;
    if (total > 0 && isQuestionAudioProblematic(card.audioUrl)) {
      return total;
    }
    return 0;
  };

  const filterByPublicationStatus = <
    T extends { contentStatus?: string; questions?: DictationQuestion[]; totalQuestions?: number; audioUrl?: string }
  >(
    items: T[]
  ): T[] => {
    if (statusFilter === "ALL") return items;
    if (statusFilter === "MISSING_AUDIO") {
      return items.filter((item) => countMissingAudioInCard(item) > 0);
    }
    return items.filter((item) => {
      const norm = item.contentStatus === "DRAFT" ? "DRAFT" : "PUBLISHED";
      return norm === statusFilter;
    });
  };

  const missingAudioSummary = useMemo(() => {
    const allCards: Array<{
      id: string;
      title: string;
      tab: "dictation" | "part1" | "part2" | "part3" | "part4";
      missingCount: number;
    }> = [];

    dictationCards.forEach((c) => {
      const m = countMissingAudioInCard(c);
      if (m > 0) {
        allCards.push({
          id: c.id,
          title: c.title || `Test ${c.testNumber} - ${c.part}`,
          tab: "dictation",
          missingCount: m,
        });
      }
    });

    const checkUnits = (
      units: LevelCategoryCardData[],
      tab: "part1" | "part2" | "part3" | "part4"
    ) => {
      units.forEach((u) => {
        const m = countMissingAudioInCard(u);
        if (m > 0) {
          allCards.push({ id: u.id, title: u.title, tab, missingCount: m });
        }
      });
    };

    checkUnits([...part1Levels, ...part1Categories], "part1");
    checkUnits([...part2Levels, ...part2Categories], "part2");
    checkUnits([...part3Levels, ...part3Categories], "part3");
    checkUnits([...part4Levels, ...part4Categories], "part4");

    return {
      cardsCount: allCards.length,
      questionsCount: allCards.reduce((acc, item) => acc + item.missingCount, 0),
      firstTab: allCards[0]?.tab || null,
      sampleTitles: allCards.slice(0, 3).map((item) => `${item.title} (${item.missingCount} câu)`),
    };
  }, [
    dictationCards,
    part1Levels,
    part1Categories,
    part2Levels,
    part2Categories,
    part3Levels,
    part3Categories,
    part4Levels,
    part4Categories,
    brokenAudioUrlSet,
  ]);

  const availableSources = useMemo(() => {
    const base = ["2024", "2023", "2022"];
    const dynamic = dictationCards
      .map((c) => (c.year || "").trim())
      .filter((y) => Boolean(y) && !base.includes(y));
    return Array.from(new Set([...base, ...dynamic]));
  }, [dictationCards]);

  const filteredDictationCards = useMemo(() => {
    const bySource = selectedYear === "ALL" ? dictationCards : dictationCards.filter((c) => c.year === selectedYear);
    return filterByPublicationStatus(bySource);
  }, [dictationCards, selectedYear, statusFilter, brokenAudioUrlSet]);

  const testsGrouped = useMemo(() => {
    const groups: { [testNum: number]: DictationCardData[] } = {};
    filteredDictationCards.forEach((c) => {
      const tNum = Number.isFinite(c.testNumber) ? c.testNumber : 0;
      if (!groups[tNum]) groups[tNum] = [];
      groups[tNum].push(c);
    });
    return groups;
  }, [filteredDictationCards]);

  const handleExportCsv = () => {
    let stt = 1;
    const dataToExport = [
      ...dictationCards.map((c) => ({
        stt: stt++,
        type: "Nghe chép chính tả",
        part: c.part,
        title: `Test ${c.testNumber} - ${c.part} (${c.year})`,
        year: c.year,
        questionsCount: c.totalQuestions,
        status: "PUBLISHED",
      })),
      ...part1Levels.map((l) => ({
        stt: stt++,
        type: "Luyện nghe Part 1 theo cấp độ",
        part: l.part,
        title: l.title,
        year: l.targetLevel || "Mọi cấp độ",
        questionsCount: l.totalQuestions,
        status: "PUBLISHED",
      })),
      ...part2Levels.map((l) => ({
        stt: stt++,
        type: "Luyện nghe Part 2 theo cấp độ",
        part: l.part,
        title: l.title,
        year: l.targetLevel || "Mọi cấp độ",
        questionsCount: l.totalQuestions,
        status: "PUBLISHED",
      })),
      ...part3Levels.map((l) => ({
        stt: stt++,
        type: "Luyện nghe Part 3 theo cấp độ",
        part: l.part,
        title: l.title,
        year: l.targetLevel || "Mọi cấp độ",
        questionsCount: l.totalQuestions,
        status: "PUBLISHED",
      })),
      ...part4Levels.map((l) => ({
        stt: stt++,
        type: "Luyện nghe Part 4 theo cấp độ",
        part: l.part,
        title: l.title,
        year: l.targetLevel || "Mọi cấp độ",
        questionsCount: l.totalQuestions,
        status: "PUBLISHED",
      })),
    ];

    exportToExcel({
      filename: `chuong_trinh_listening_toeic_${new Date().toISOString().slice(0, 10)}`,
      sheetName: "Listening TOEIC",
      title: "HỆ THỐNG QUẢN LÝ BÀI LUYỆN TOEIC LISTENING COMPREHENSION",
      metadata: [
        { label: "Ngày xuất báo cáo", value: new Date().toLocaleDateString("vi-VN") },
        { label: "Năm lọc hiện tại", value: selectedYear },
        { label: "Tổng số bài học & chủ điểm", value: dataToExport.length },
      ],
      columns: [
        { header: "STT", key: "stt", width: 50, align: "center" },
        { header: "Hình thức luyện tập", key: "type", width: 180, align: "left" },
        { header: "Phần thi", key: "part", width: 90, align: "center" },
        { header: "Tên bài luyện / Chủ điểm", key: "title", width: 250, align: "left" },
        { header: "Năm / Target Level", key: "year", width: 140, align: "center" },
        { header: "Số câu hỏi", key: "questionsCount", width: 90, align: "center" },
        { header: "Trạng thái", key: "status", width: 110, align: "center" },
      ],
      data: dataToExport,
    });
    triggerToast("Đã xuất chương trình Listening ra file Excel (.xls) có cấu trúc cột rõ ràng! 📊");
  };

  return (
    <div className="space-y-6">
      {/* Toast notification */}
      {toastMessage && (
        <div className="fixed bottom-6 right-6 z-50 bg-blue-600 text-white px-5 py-3 rounded-2xl shadow-xl flex items-center gap-3 border border-blue-400 animate-bounce">
          <Sparkles className="w-5 h-5 text-amber-300" />
          <span className="font-semibold text-sm">{toastMessage}</span>
        </div>
      )}
      {dataLoadError ? (
        <div role="alert" className="rounded-xl border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-700">
          {dataLoadError}
        </div>
      ) : null}

      {/* HEADER BANNER & MAIN TABS */}
      <ListeningHeader
        activeAdminTab={activeAdminTab}
        setActiveAdminTab={setActiveAdminTab}
        activePartTab={activeTab}
        setActivePartTab={setActiveTab}
        onOpenCreate={() => {
          if (activeTab === "dictation") {
            handleOpenAddDictation();
          } else if (activeTab === "part1") {
            handleOpenAddLevel("Part 1");
          } else if (activeTab === "part2") {
            handleOpenAddLevel("Part 2");
          } else if (activeTab === "part3") {
            handleOpenAddLevel("Part 3");
          } else if (activeTab === "part4") {
            handleOpenAddLevel("Part 4");
          }
        }}
        onOpenBulkImport={() => setShowBulkImportModal(true)}
        onExportCsv={handleExportCsv}
      />

      {/* ADMIN TABS ROUTING */}
      {activeAdminTab === "listening_units" && (
        <>
          {missingAudioSummary.cardsCount > 0 && (
            <div className="rounded-2xl border border-rose-300 bg-rose-50/90 px-4 py-3 flex flex-wrap items-center justify-between gap-3 shadow-2xs">
              <div className="flex items-start gap-2.5">
                <AlertTriangle className="w-5 h-5 text-rose-600 shrink-0 mt-0.5" />
                <div className="text-xs text-rose-900 space-y-0.5">
                  <p className="font-extrabold">
                    Phát hiện {missingAudioSummary.cardsCount} bài luyện tập thiếu hoặc không tìm thấy tệp âm thanh ({missingAudioSummary.questionsCount} câu bị thiếu / lỗi đường dẫn Audio)
                  </p>
                  <p className="text-rose-700 font-medium">
                    Tiêu biểu: {missingAudioSummary.sampleTitles.join(" • ")}
                    {missingAudioSummary.cardsCount > 3 ? ` và ${missingAudioSummary.cardsCount - 3} bài khác...` : ""}
                  </p>
                </div>
              </div>
              <div className="flex items-center gap-2">
                {statusFilter === "MISSING_AUDIO" ? (
                  <button
                    type="button"
                    onClick={() => setStatusFilter("ALL")}
                    className="px-3.5 py-1.5 rounded-xl bg-white hover:bg-slate-100 text-slate-700 border border-slate-300 text-xs font-bold transition cursor-pointer"
                  >
                    Bỏ lọc thiếu Audio
                  </button>
                ) : (
                  <button
                    type="button"
                    onClick={() => {
                      setStatusFilter("MISSING_AUDIO");
                      if (missingAudioSummary.firstTab && missingAudioSummary.firstTab !== activeTab) {
                        setActiveTab(missingAudioSummary.firstTab);
                      }
                    }}
                    className="px-3.5 py-1.5 rounded-xl bg-rose-600 hover:bg-rose-700 text-white text-xs font-bold transition shadow-2xs cursor-pointer"
                  >
                    🔍 Lọc xem các bài thiếu Audio ({missingAudioSummary.cardsCount})
                  </button>
                )}
              </div>
            </div>
          )}

          {/* TAB CONTENT 1: NGHE CHÉP */}
          {activeTab === "dictation" && (
            <ListeningDictationTab
              selectedYear={selectedYear}
              setSelectedYear={setSelectedYear}
              availableSources={availableSources}
              statusFilter={statusFilter}
              setStatusFilter={setStatusFilter}
              brokenAudioUrlSet={brokenAudioUrlSet}
              flaggedReviewIds={flaggedReviewIds}
              testsGrouped={testsGrouped}
              handleOpenAddDictation={handleOpenAddDictation}
              handleOpenEditDictation={handleOpenEditDictation}
              handleToggleDictationStatus={handleToggleDictationStatus}
              setDeleteDictationConfirm={setDeleteDictationConfirm}
              setVocabBagModalData={setVocabBagModalData}
              setTheoryModalData={setTheoryModalData}
              handleOpenDictationPractice={handleOpenDictationPractice}
              setShowReviewQuestionsModal={setShowReviewQuestionsModal}
            />
          )}

          {/* TAB CONTENT 2: PART 1 */}
          {activeTab === "part1" && (
            <ListeningPartTab
              part="Part 1"
              levels={filterByPublicationStatus(part1Levels)}
              categories={filterByPublicationStatus(part1Categories)}
              statusFilter={statusFilter}
              setStatusFilter={setStatusFilter}
              brokenAudioUrlSet={brokenAudioUrlSet}
              categorySectionTitle="Theo dạng tranh"
              categorySectionSubtitle="Cùng bộ câu ở trên, chia theo bức tranh mô tả gì."
              handleOpenAddLevel={handleOpenAddLevel}
              handleOpenEditLevel={handleOpenEditLevel}
              handleToggleLevelStatus={handleToggleLevelStatus}
              setDeleteLevelConfirm={setDeleteLevelConfirm}
              setVocabBagModalData={setVocabBagModalData}
              setTheoryModalData={setTheoryModalData}
              handleOpenQuizPractice={handleOpenQuizPractice}
            />
          )}

          {/* TAB CONTENT 3: PART 2 */}
          {activeTab === "part2" && (
            <ListeningPartTab
              part="Part 2"
              levels={filterByPublicationStatus(part2Levels)}
              categories={filterByPublicationStatus(part2Categories)}
              statusFilter={statusFilter}
              setStatusFilter={setStatusFilter}
              brokenAudioUrlSet={brokenAudioUrlSet}
              categorySectionTitle="Theo dạng câu hỏi"
              categorySectionSubtitle="Phân loại câu hỏi Wh-, Yes/No, Lựa chọn và bẫy gián tiếp."
              handleOpenAddLevel={handleOpenAddLevel}
              handleOpenEditLevel={handleOpenEditLevel}
              handleToggleLevelStatus={handleToggleLevelStatus}
              setDeleteLevelConfirm={setDeleteLevelConfirm}
              setVocabBagModalData={setVocabBagModalData}
              setTheoryModalData={setTheoryModalData}
              handleOpenQuizPractice={handleOpenQuizPractice}
            />
          )}

          {/* TAB CONTENT 4: PART 3 */}
          {activeTab === "part3" && (
            <ListeningPartTab
              part="Part 3"
              levels={filterByPublicationStatus(part3Levels)}
              categories={filterByPublicationStatus(part3Categories)}
              statusFilter={statusFilter}
              setStatusFilter={setStatusFilter}
              brokenAudioUrlSet={brokenAudioUrlSet}
              categorySectionTitle="Theo chủ đề hội thoại"
              categorySectionSubtitle="Công sở, dịch vụ, hội thoại 3 người và bài đọc kèm sơ đồ."
              handleOpenAddLevel={handleOpenAddLevel}
              handleOpenEditLevel={handleOpenEditLevel}
              handleToggleLevelStatus={handleToggleLevelStatus}
              setDeleteLevelConfirm={setDeleteLevelConfirm}
              setVocabBagModalData={setVocabBagModalData}
              setTheoryModalData={setTheoryModalData}
              handleOpenQuizPractice={handleOpenQuizPractice}
            />
          )}

          {/* TAB CONTENT 5: PART 4 */}
          {activeTab === "part4" && (
            <ListeningPartTab
              part="Part 4"
              levels={filterByPublicationStatus(part4Levels)}
              categories={filterByPublicationStatus(part4Categories)}
              statusFilter={statusFilter}
              setStatusFilter={setStatusFilter}
              brokenAudioUrlSet={brokenAudioUrlSet}
              categorySectionTitle="Theo dạng bài nói"
              categorySectionSubtitle="Thông báo ga tàu, hộp thư thoại, bản tin thời tiết & bài phát biểu."
              handleOpenAddLevel={handleOpenAddLevel}
              handleOpenEditLevel={handleOpenEditLevel}
              handleToggleLevelStatus={handleToggleLevelStatus}
              setDeleteLevelConfirm={setDeleteLevelConfirm}
              setVocabBagModalData={setVocabBagModalData}
              setTheoryModalData={setTheoryModalData}
              handleOpenQuizPractice={handleOpenQuizPractice}
            />
          )}
        </>
      )}

      {activeAdminTab === "audio_assets" && (
        <ListeningAudioAssetsView />
      )}

      {activeAdminTab === "accent_matrix" && (
        <ListeningAccentMatrixView />
      )}

      {/* WORKSPACE MODALS */}
      {dictationModalCard && (
        <ListeningDictationModal
          dictationModalCard={dictationModalCard}
          setDictationModalCard={setDictationModalCard}
          activeDictationQIndex={activeDictationQIndex}
          setActiveDictationQIndex={setActiveDictationQIndex}
          dictationUserInputs={dictationUserInputs}
          dictationChecked={dictationChecked}
          dictationSubTab={dictationSubTab}
          setDictationSubTab={setDictationSubTab}
          fillPercentage={fillPercentage}
          setFillPercentage={setFillPercentage}
          revealedWordCount={revealedWordCount}
          setRevealedWordCount={setRevealedWordCount}
          replayCount={replayCount}
          setReplayCount={setReplayCount}
          isPlayingAudio={isPlayingAudio}
          setIsPlayingAudio={setIsPlayingAudio}
          audioSpeed={audioSpeed}
          setAudioSpeed={setAudioSpeed}
          flaggedReviewIds={flaggedReviewIds}
          handleToggleFlagReview={handleToggleFlagReview}
          setIsNotesModalOpen={setIsNotesModalOpen}
          setIsQuestionGridOpen={setIsQuestionGridOpen}
          playSfx={playSfx}
          playAudio={playAudio}
          triggerToast={triggerToast}
        />
      )}

      {quizModalCard && (
        <ListeningQuizModal
          quizModalCard={quizModalCard}
          setQuizModalCard={setQuizModalCard}
          activeQuizQIndex={activeQuizQIndex}
          setActiveQuizQIndex={setActiveQuizQIndex}
          quizSelectedOption={quizSelectedOption}
          setQuizSelectedOption={setQuizSelectedOption}
          quizAnswerChecked={quizAnswerChecked}
          setQuizAnswerChecked={setQuizAnswerChecked}
          showBilingualQuiz={showBilingualQuiz}
          setShowBilingualQuiz={setShowBilingualQuiz}
          isPlayingAudio={isPlayingAudio}
          setIsPlayingAudio={setIsPlayingAudio}
          isSfxEnabled={isSfxEnabled}
          setIsSfxEnabled={setIsSfxEnabled}
          flaggedReviewIds={flaggedReviewIds}
          handleToggleFlagReview={handleToggleFlagReview}
          playSfx={playSfx}
          playAudio={playAudio}
          triggerToast={triggerToast}
          setPart1Levels={setPart1Levels}
          setPart1Categories={setPart1Categories}
          setPart2Levels={setPart2Levels}
          setPart2Categories={setPart2Categories}
          setPart3Levels={setPart3Levels}
          setPart3Categories={setPart3Categories}
          setPart4Levels={setPart4Levels}
          setPart4Categories={setPart4Categories}
        />
      )}

      {/* POPUP MODALS */}
      <VocabBagModal
        vocabBagModalData={vocabBagModalData}
        setVocabBagModalData={setVocabBagModalData}
        savedVocabBag={savedVocabBag}
        handleToggleSaveWord={handleToggleSaveWord}
      />

      <TheoryModal
        theoryModalData={theoryModalData}
        setTheoryModalData={setTheoryModalData}
      />

      <DeleteProgressModal
        deleteConfirmTarget={deleteConfirmTarget}
        setDeleteConfirmTarget={setDeleteConfirmTarget}
        handleConfirmDeleteProgress={handleConfirmDeleteProgress}
      />

      <ReviewQuestionsModal
        showReviewQuestionsModal={showReviewQuestionsModal}
        setShowReviewQuestionsModal={setShowReviewQuestionsModal}
        flaggedReviewIds={flaggedReviewIds}
        questions={dictationCards.flatMap((card) => card.questions || [])}
        handleToggleFlagReview={handleToggleFlagReview}
      />

      <DictationFormModal
        showDictationModal={showDictationModal}
        setShowDictationModal={setShowDictationModal}
        editingDictationCard={editingDictationCard}
        dictationFormTitle={dictationFormTitle}
        setDictationFormTitle={setDictationFormTitle}
        dictationFormAudioUrl={dictationFormAudioUrl}
        setDictationFormAudioUrl={setDictationFormAudioUrl}
        dictationFormTranscript={dictationFormTranscript}
        setDictationFormTranscript={setDictationFormTranscript}
        dictationFormTranslation={dictationFormTranslation}
        setDictationFormTranslation={setDictationFormTranslation}
        dictationFormTestNum={dictationFormTestNum}
        setDictationFormTestNum={setDictationFormTestNum}
        dictationFormPart={dictationFormPart}
        setDictationFormPart={setDictationFormPart}
        dictationFormYear={dictationFormYear}
        setDictationFormYear={setDictationFormYear}
        dictationFormQuestions={dictationFormQuestions}
        setDictationFormQuestions={setDictationFormQuestions}
        dictationFormContentStatus={dictationFormContentStatus}
        setDictationFormContentStatus={setDictationFormContentStatus}
        dictationQuestionsList={dictationQuestionsList}
        setDictationQuestionsList={setDictationQuestionsList}
        handleSaveDictation={handleSaveDictation}
      />

      <DeleteDictationModal
        deleteDictationConfirm={deleteDictationConfirm}
        setDeleteDictationConfirm={setDeleteDictationConfirm}
        handleConfirmDeleteDictationCard={handleConfirmDeleteDictationCard}
      />

      <LevelFormModal
        showLevelModal={showLevelModal}
        setShowLevelModal={setShowLevelModal}
        editingLevelCard={editingLevelCard}
        levelFormPart={levelFormPart}
        setLevelFormPart={setLevelFormPart}
        levelFormType={levelFormType}
        setLevelFormType={setLevelFormType}
        levelFormTargetLevel={levelFormTargetLevel}
        setLevelFormTargetLevel={setLevelFormTargetLevel}
        levelFormTitle={levelFormTitle}
        setLevelFormTitle={setLevelFormTitle}
        levelFormQuestions={levelFormQuestions}
        setLevelFormQuestions={setLevelFormQuestions}
        levelFormTheory={levelFormTheory}
        setLevelFormTheory={setLevelFormTheory}
        levelFormRules={levelFormRules}
        setLevelFormRules={setLevelFormRules}
        levelFormContentStatus={levelFormContentStatus}
        setLevelFormContentStatus={setLevelFormContentStatus}
        levelFormQuestionsList={levelFormQuestionsList}
        setLevelFormQuestionsList={setLevelFormQuestionsList}
        handleSaveLevel={handleSaveLevel}
      />

      <DeleteLevelModal
        deleteLevelConfirm={deleteLevelConfirm}
        setDeleteLevelConfirm={setDeleteLevelConfirm}
        handleConfirmDeleteLevelCard={handleConfirmDeleteLevelCard}
      />

      <ListeningBulkImportModal
        isOpen={showBulkImportModal}
        onClose={() => setShowBulkImportModal(false)}
        onImported={reloadListeningData}
        triggerToast={triggerToast}
      />
    </div>
  );
}

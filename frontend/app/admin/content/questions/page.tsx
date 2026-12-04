"use client";

import React, { useCallback, useEffect, useMemo, useState } from "react";
import { QuestionItem, QuestionPart, QuestionDifficulty } from "./types";
import { DEFAULT_SKILLS } from "./constants";
import { QuestionFilterBar } from "@/components/admin/content/questions/QuestionFilterBar";
import { QuestionTableView } from "@/components/admin/content/questions/QuestionTableView";
import { QuestionCardGridView } from "@/components/admin/content/questions/QuestionCardGridView";
import { QuestionPreviewModal } from "@/components/admin/content/questions/QuestionPreviewModal";
import { QuestionEditModal } from "@/components/admin/content/questions/QuestionEditModal";
import { QuestionDeleteModal } from "@/components/admin/content/questions/QuestionDeleteModal";
import { ListeningBulkImportModal } from "@/components/admin/content/listening/ListeningBulkImportModal";
import { ReadingBulkImportModal } from "@/components/admin/content/reading/ReadingBulkImportModal";
import type { ExerciseCardData } from "@/app/admin/content/reading/types";
import { exportToExcel } from "@/lib/exportExcel";
import { playUnifiedAnswerSound } from "@/lib/sound";
import { ChevronLeft, ChevronRight, Download, Plus, Upload } from "lucide-react";
import { QuestionBankQuestionsTab } from "@/components/admin/content/questions/QuestionBankQuestionsTab";
import { QuestionBankStimuliTab } from "@/components/admin/content/questions/QuestionBankStimuliTab";
import { QuestionBankSourcesAndSyncTab } from "@/components/admin/content/questions/QuestionBankSourcesAndSyncTab";
import {
  QuestionBankDuplicatesTab,
  QuestionBankTrashTab,
} from "@/components/admin/content/questions/QuestionBankDuplicatesAndTrashTabs";
import {
  createQuestionBankQuestion,
  deleteQuestionBankQuestion,
  deleteQuestionBankQuestions,
  getQuestionBankQuestions,
  updateQuestionBankQuestion,
  type QuestionBankWrite,
} from "@/lib/api/questionBank";

const QUESTIONS_PER_PAGE = 10;

export default function QuestionsPage() {
  const [questions, setQuestions] = useState<QuestionItem[]>([]);
  const [isLoading, setIsLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [isSaving, setIsSaving] = useState(false);

  // Step 4 Admin Tabs
  type AdminTabKey = "questions" | "stimuli" | "sources" | "duplicates" | "trash";
  const [activeTab, setActiveTab] = useState<AdminTabKey>("questions");
  const [v2RefreshTrigger, setV2RefreshTrigger] = useState(0);
  const [initialLinkedVocabularyId, setInitialLinkedVocabularyId] = useState("");

  useEffect(() => {
    if (typeof window !== "undefined") {
      const sp = new URLSearchParams(window.location.search);
      const vocabId = sp.get("linkedVocabularyId") || "";
      if (vocabId) {
        setInitialLinkedVocabularyId(vocabId);
        setActiveTab("questions");
      }
    }
  }, []);

  // Toast Notification
  const [toastMessage, setToastMessage] = useState<string | null>(null);
  const showToast = useCallback((msg: string) => {
    setToastMessage(msg);
    setTimeout(() => setToastMessage(null), 2800);
  }, []);

  const loadQuestions = useCallback(async () => {
    try {
      setQuestions(await getQuestionBankQuestions());
      setLoadError(null);
    } catch (error) {
      const message = error instanceof Error ? error.message : "Không thể tải ngân hàng câu hỏi.";
      setLoadError(message);
      showToast(message);
    } finally {
      setIsLoading(false);
    }
  }, [showToast]);

  useEffect(() => {
    let active = true;
    getQuestionBankQuestions()
      .then((result) => {
        if (active) {
          setQuestions(result);
          setLoadError(null);
        }
      })
      .catch((error: unknown) => {
        if (active) {
          const message = error instanceof Error ? error.message : "Không thể tải ngân hàng câu hỏi.";
          setLoadError(message);
          showToast(message);
        }
      })
      .finally(() => {
        if (active) setIsLoading(false);
      });
    return () => {
      active = false;
    };
  }, [showToast]);

  // Web Audio SFX
  const playSfx = (type?: string) => {
    void type;
    playUnifiedAnswerSound();
  };

  // Audio Speech Synthesis
  const playAudio = (text: string) => {
    if (!text?.trim()) return;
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

  const [listeningImportOpen, setListeningImportOpen] = useState(false);
  const [readingImportOpen, setReadingImportOpen] = useState(false);

  // Filters & Views
  const [selectedPart, setSelectedPart] = useState<QuestionPart | "ALL">("ALL");
  const [searchQuery, setSearchQuery] = useState("");
  const [selectedSkill, setSelectedSkill] = useState<string>("");
  const [selectedDifficulty, setSelectedDifficulty] = useState<string>("");
  const [selectedStatus, setSelectedStatus] = useState<string>("");
  const [viewMode, setViewMode] = useState<"table" | "cards">("table");
  const [selectedIds, setSelectedIds] = useState<string[]>([]);
  const [currentPage, setCurrentPage] = useState(1);

  // Modals state
  const [previewQuestion, setPreviewQuestion] = useState<QuestionItem | null>(null);
  const previewQuestions = useMemo(() => {
    if (!previewQuestion) return [];
    if ((previewQuestion.part !== "Part 6" && previewQuestion.part !== "Part 7") || !previewQuestion.passage?.trim()) {
      return [previewQuestion];
    }
    const testKey = previewQuestion.code?.match(/^ETS\d{4}-T\d{2}/i)?.[0]?.toLowerCase();
    return questions
      .filter((candidate) => {
        if (candidate.part !== previewQuestion.part || candidate.passage?.trim() !== previewQuestion.passage?.trim()) return false;
        const candidateTestKey = candidate.code?.match(/^ETS\d{4}-T\d{2}/i)?.[0]?.toLowerCase();
        return !testKey || candidateTestKey === testKey;
      })
      .sort((left, right) => Number(left.id) - Number(right.id));
  }, [questions, previewQuestion]);
  const [editingQuestion, setEditingQuestion] = useState<QuestionItem | null>(null);
  const [editModalOpen, setEditModalOpen] = useState(false);
  const [deleteConfirmQuestion, setDeleteConfirmQuestion] = useState<QuestionItem | null>(null);
  const [bulkDeleteConfirm, setBulkDeleteConfirm] = useState(false);

  // Computed Filtered List
  const filteredQuestions = useMemo(() => {
    return questions.filter((q) => {
      if (selectedPart !== "ALL" && q.part !== selectedPart) return false;
      if (selectedSkill && q.skill !== selectedSkill) return false;
      if (selectedDifficulty && q.difficulty !== selectedDifficulty) return false;
      if (selectedStatus && q.status !== selectedStatus) return false;
      if (searchQuery.trim()) {
        const query = searchQuery.toLowerCase();
        const textMatch = q.questionText.toLowerCase().includes(query);
        const codeMatch = q.code?.toLowerCase().includes(query);
        const passageMatch = q.passage?.toLowerCase().includes(query);
        if (!textMatch && !codeMatch && !passageMatch) return false;
      }
      return true;
    });
  }, [questions, selectedPart, selectedSkill, selectedDifficulty, selectedStatus, searchQuery]);
  const availableSkills = useMemo(
    () => Array.from(new Set([...DEFAULT_SKILLS, ...questions.map((question) => question.skill).filter(Boolean)])).sort(),
    [questions],
  );
  const pageCount = Math.max(1, Math.ceil(filteredQuestions.length / QUESTIONS_PER_PAGE));
  const visiblePage = Math.min(currentPage, pageCount);
  const pageWindowSize = 11;
  const pageWindowStart = Math.max(1, Math.min(visiblePage - 5, pageCount - pageWindowSize + 1));
  const pageWindowEnd = Math.min(pageCount, pageWindowStart + pageWindowSize - 1);
  const pageNumbers = Array.from(
    { length: pageWindowEnd - pageWindowStart + 1 },
    (_, index) => pageWindowStart + index,
  );
  const paginatedQuestions = useMemo(() => {
    const start = (visiblePage - 1) * QUESTIONS_PER_PAGE;
    return filteredQuestions.slice(start, start + QUESTIONS_PER_PAGE);
  }, [filteredQuestions, visiblePage]);

  useEffect(() => {
    setCurrentPage(1);
  }, [selectedPart, selectedSkill, selectedDifficulty, selectedStatus, searchQuery, viewMode]);

  // Selection handlers
  const handleSelectAll = (selectAll: boolean) => {
    if (!selectAll) {
      setSelectedIds([]);
    } else {
      setSelectedIds(filteredQuestions.map((q) => q.id));
    }
  };

  const handleToggleSelect = (id: string) => {
    setSelectedIds((prev) => (prev.includes(id) ? prev.filter((item) => item !== id) : [...prev, id]));
  };

  // Modals Actions
  const openAddModal = () => {
    setEditingQuestion(null);
    setEditModalOpen(true);
  };

  const openEditModal = (q: QuestionItem) => {
    setEditingQuestion(q);
    setEditModalOpen(true);
  };

  const openPreviewModal = (q: QuestionItem) => {
    setPreviewQuestion(q);
  };

  const handleSaveModal = async (formData: {
    part: QuestionPart;
    skill: string;
    difficulty: QuestionDifficulty;
    questionText: string;
    passage: string;
    imageUrl: string;
    audioUrl: string;
    optA: string;
    optB: string;
    optC: string;
    optD: string;
    correctAnswer: string;
    explanation: string;
    status: "PUBLISHED" | "DRAFT";
  }) => {
    const newOptions = [
      { id: "A", text: formData.optA, isCorrect: formData.correctAnswer === "A" },
      { id: "B", text: formData.optB, isCorrect: formData.correctAnswer === "B" },
      { id: "C", text: formData.optC, isCorrect: formData.correctAnswer === "C" },
      { id: "D", text: formData.optD, isCorrect: formData.correctAnswer === "D" },
    ].filter((o) => o.text.trim() !== "");
    const request: QuestionBankWrite = {
      part: formData.part,
      skill: formData.skill,
      difficulty: formData.difficulty,
      questionText: formData.questionText,
      passage: formData.passage || undefined,
      imageUrl: formData.imageUrl || undefined,
      audioUrl: formData.audioUrl || undefined,
      options: newOptions,
      correctAnswer: formData.correctAnswer,
      explanation: formData.explanation,
      status: formData.status,
    };
    setIsSaving(true);
    try {
      if (editingQuestion) {
        const updated = await updateQuestionBankQuestion(editingQuestion.id, request);
        setQuestions((current) => current.map((question) => question.id === updated.id ? updated : question));
        setLoadError(null);
        showToast("Đã lưu thay đổi câu hỏi.");
      } else {
        const created = await createQuestionBankQuestion(request);
        setQuestions((current) => [created, ...current]);
        setLoadError(null);
        showToast("Đã thêm câu hỏi vào ngân hàng.");
      }
      setEditModalOpen(false);
    } catch (error) {
      showToast(error instanceof Error ? error.message : "Không thể lưu câu hỏi.");
    } finally {
      setIsSaving(false);
    }
  };

  const confirmDeleteSingle = async () => {
    if (!deleteConfirmQuestion) return;
    try {
      await deleteQuestionBankQuestion(deleteConfirmQuestion.id);
      setQuestions((prev) => prev.filter((q) => q.id !== deleteConfirmQuestion.id));
      setSelectedIds((prev) => prev.filter((id) => id !== deleteConfirmQuestion.id));
      setDeleteConfirmQuestion(null);
      showToast("Đã xóa câu hỏi.");
    } catch (error) {
      showToast(error instanceof Error ? error.message : "Không thể xóa câu hỏi.");
    }
  };

  const handleBulkDeleteConfirm = async () => {
    try {
      const result = await deleteQuestionBankQuestions(selectedIds);
      setQuestions((prev) => prev.filter((q) => !selectedIds.includes(q.id)));
      setSelectedIds([]);
      setBulkDeleteConfirm(false);
      showToast(`Đã xóa ${result.deletedCount} câu hỏi.`);
    } catch (error) {
      showToast(error instanceof Error ? error.message : "Không thể xóa các câu hỏi đã chọn.");
    }
  };

  const handleExportCsv = () => {
    const dataToExport = questions.map((q, index) => {
      const optA = q.options?.find(o => o.id === "A")?.text || "";
      const optB = q.options?.find(o => o.id === "B")?.text || "";
      const optC = q.options?.find(o => o.id === "C")?.text || "";
      const optD = q.options?.find(o => o.id === "D")?.text || "";

      return {
        stt: index + 1,
        code: q.code || `Q-${q.id}`,
        part: q.part,
        skill: q.skill,
        difficulty: q.difficulty,
        questionText: q.questionText,
        optA,
        optB,
        optC,
        optD,
        correctAnswer: q.correctAnswer,
        explanation: q.explanation || "",
        status: q.status || "PUBLISHED",
        passage: q.passage || "",
        imageUrl: q.imageUrl || "",
        audioUrl: q.audioUrl || "",
      };
    });

    exportToExcel({
      filename: `ngan_hang_cau_hoi_toeic_${new Date().toISOString().slice(0, 10)}`,
      sheetName: "Ngân hàng câu hỏi",
      title: "NGÂN HÀNG CÂU HỎI LUYỆN THI TOEIC CHUẨN ETS",
      metadata: [
        { label: "Ngày xuất báo cáo", value: new Date().toLocaleDateString("vi-VN") },
        { label: "Tổng số câu hỏi", value: questions.length },
      ],
      columns: [
        { header: "STT", key: "stt", width: 50, align: "center" },
        { header: "Mã câu", key: "code", width: 90, align: "center" },
        { header: "Phần thi", key: "part", width: 80, align: "center" },
        { header: "Kỹ năng", key: "skill", width: 90, align: "center" },
        { header: "Độ khó", key: "difficulty", width: 80, align: "center" },
        { header: "Nội dung câu hỏi", key: "questionText", width: 280, align: "left" },
        { header: "Đoạn văn", key: "passage", width: 280, align: "left" },
        { header: "Lựa chọn A", key: "optA", width: 160, align: "left" },
        { header: "Lựa chọn B", key: "optB", width: 160, align: "left" },
        { header: "Lựa chọn C", key: "optC", width: 160, align: "left" },
        { header: "Lựa chọn D", key: "optD", width: 160, align: "left" },
        { header: "Đáp án đúng", key: "correctAnswer", width: 90, align: "center" },
        { header: "Lời giải & Phân tích bẫy", key: "explanation", width: 280, align: "left" },
        { header: "Trạng thái", key: "status", width: 100, align: "center" },
        { header: "ImageURL", key: "imageUrl", width: 180, align: "left" },
        { header: "AudioURL", key: "audioUrl", width: 180, align: "left" },
      ],
      data: dataToExport,
    });
    showToast("Đã xuất ngân hàng câu hỏi ra file Excel (.xls) có cấu trúc cột rõ ràng! 📊");
  };

  const saveReadingImportToQuestionBank = async (imported: ExerciseCardData | ExerciseCardData[]) => {
    const cards = Array.isArray(imported) ? imported : [imported];
    let savedCount = 0;
    try {
      for (const card of cards) {
        const part: QuestionPart = card.category === "part6" ? "Part 6" : card.category === "part7" ? "Part 7" : card.category === "grammar" ? "Grammar" : "Part 5";
        const status = card.status === "published" ? "PUBLISHED" : "DRAFT";
        const sharedPassage = [card.passageText, ...(card.passages || []).map((passage) => passage.text)]
          .filter((text): text is string => Boolean(text?.trim())).join("\n\n");
        for (const [index, question] of card.sampleQuestions.entries()) {
          const options = question.options
            .map((text, optionIndex) => ({ id: String.fromCharCode(65 + optionIndex), text: text.trim(), isCorrect: optionIndex === question.correctIndex }))
            .filter((option) => option.text);
          if (!question.question.trim() || options.length < 2 || !options.some((option) => option.isCorrect)) continue;
          const passage = question.passageText || question.passages?.map((item) => item.text).filter(Boolean).join("\n\n") || sharedPassage;
          await createQuestionBankQuestion({
            code: `${card.id}-${question.questionNum || index + 1}`.replace(/[^a-zA-Z0-9_-]/g, "-").slice(-120),
            part,
            questionText: question.question,
            passage: passage || undefined,
            options,
            correctAnswer: options.find((option) => option.isCorrect)!.id,
            skill: part === "Grammar" || part === "Part 5" ? "Grammar (Ngữ pháp)" : "Reading (Đọc hiểu)",
            difficulty: "650-750",
            explanation: question.explanation || "",
            status,
          });
          savedCount += 1;
        }
      }
      await loadQuestions();
      setReadingImportOpen(false);
      showToast(`Đã nhập ${savedCount} câu Reading vào ngân hàng câu hỏi.`);
    } catch (error) {
      await loadQuestions();
      showToast(error instanceof Error ? `Đã lưu ${savedCount} câu; import gặp lỗi: ${error.message}` : `Đã lưu ${savedCount} câu trước khi import gặp lỗi.`);
    }
  };

  const handleImportListeningClick = () => setListeningImportOpen(true);
  const handleImportReadingClick = () => setReadingImportOpen(true);

  return (
    <div className="space-y-6">
      {/* Toast thông báo */}
      {toastMessage && (
        <div className="fixed top-5 right-5 z-50 bg-slate-900/95 text-white text-xs font-semibold px-4 py-2.5 rounded-2xl shadow-xl border border-slate-700 animate-in fade-in slide-in-from-top-3">
          {toastMessage}
        </div>
      )}

      {/* Step 4 Header & Navigation Tabs */}
      <div className="rounded-3xl border border-slate-200 bg-white p-5 space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h1 className="text-xl font-bold text-slate-900">Ngân hàng câu hỏi (Quản trị)</h1>
            <p className="text-xs text-slate-500 mt-0.5">
              Kho tổng hợp từ Reading, Listening, Đề thi thử & Từ vựng liên kết (chuẩn bị tạo đề).
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-2 text-xs">
            <button
              type="button"
              onClick={openAddModal}
              className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-blue-600 text-white font-semibold hover:bg-blue-700 cursor-pointer"
            >
              <Plus className="w-4 h-4" /> Thêm câu thủ công
            </button>
            <button
              type="button"
              onClick={handleImportListeningClick}
              className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl border border-slate-200 bg-white text-slate-700 font-semibold hover:bg-slate-50 cursor-pointer"
            >
              <Upload className="w-3.5 h-3.5" /> Nhập Listening
            </button>
            <button
              type="button"
              onClick={handleImportReadingClick}
              className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl border border-slate-200 bg-white text-slate-700 font-semibold hover:bg-slate-50 cursor-pointer"
            >
              <Upload className="w-3.5 h-3.5" /> Nhập Reading
            </button>
            <button
              type="button"
              onClick={handleExportCsv}
              className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl border border-slate-200 bg-white text-slate-700 font-semibold hover:bg-slate-50 cursor-pointer"
            >
              <Download className="w-3.5 h-3.5" /> Xuất Excel
            </button>
          </div>
        </div>

        <div className="flex flex-wrap gap-2 border-t border-slate-100 pt-3 text-xs font-semibold">
          {(
            [
              { key: "questions", label: "Câu hỏi" },
              { key: "stimuli", label: "Nhóm (Stimulus)" },
              { key: "sources", label: "Nguồn và đồng bộ" },
              { key: "duplicates", label: "Trùng lặp" },
              { key: "trash", label: "Thùng rác" },
            ] as const
          ).map((tab) => (
            <button
              key={tab.key}
              type="button"
              onClick={() => setActiveTab(tab.key)}
              className={`px-3.5 py-2 rounded-xl transition cursor-pointer ${
                activeTab === tab.key
                  ? "bg-slate-900 text-white"
                  : "bg-slate-100 text-slate-600 hover:bg-slate-200"
              }`}
            >
              {tab.label}
            </button>
          ))}
        </div>
      </div>

      {activeTab === "questions" && (
        <QuestionBankQuestionsTab
          refreshTrigger={v2RefreshTrigger}
          initialLinkedVocabularyId={initialLinkedVocabularyId}
          onNotify={showToast}
          onContentChanged={() => setV2RefreshTrigger((n) => n + 1)}
        />
      )}

      {activeTab === "stimuli" && (
        <QuestionBankStimuliTab
          refreshTrigger={v2RefreshTrigger}
          onNotify={showToast}
          onContentChanged={() => setV2RefreshTrigger((n) => n + 1)}
        />
      )}

      {activeTab === "sources" && (
        <QuestionBankSourcesAndSyncTab
          refreshTrigger={v2RefreshTrigger}
          onNotify={showToast}
          onContentChanged={() => setV2RefreshTrigger((n) => n + 1)}
        />
      )}

      {activeTab === "duplicates" && (
        <QuestionBankDuplicatesTab
          refreshTrigger={v2RefreshTrigger}
          onNotify={showToast}
          onContentChanged={() => setV2RefreshTrigger((n) => n + 1)}
        />
      )}

      {activeTab === "trash" && (
        <QuestionBankTrashTab
          refreshTrigger={v2RefreshTrigger}
          onNotify={showToast}
          onContentChanged={() => setV2RefreshTrigger((n) => n + 1)}
        />
      )}

      {/* Legacy client-side view kept hidden unless needed; modals below remain active */}
      {false && (
        <>
          {/* Header & Filter Bar */}
          <QuestionFilterBar
        selectedPartTab={selectedPart}
        setSelectedPartTab={setSelectedPart}
        keyword={searchQuery}
        setKeyword={setSearchQuery}
        selectedSkill={selectedSkill}
        setSelectedSkill={setSelectedSkill}
        availableSkills={availableSkills}
        selectedDifficulty={selectedDifficulty}
        setSelectedDifficulty={setSelectedDifficulty}
        selectedStatus={selectedStatus}
        setSelectedStatus={setSelectedStatus}
        viewMode={viewMode}
        setViewMode={setViewMode}
        selectedCount={selectedIds.length}
        onBulkDelete={() => setBulkDeleteConfirm(true)}
        onOpenCreateModal={openAddModal}
        onExportCsv={handleExportCsv}
        onImportListeningClick={handleImportListeningClick}
        onImportReadingClick={handleImportReadingClick}
        playSfx={playSfx}
        showToast={showToast}
      />

      {isLoading ? (
        <div className="rounded-3xl border border-slate-200 bg-white p-12 text-center text-sm text-slate-500">
          Đang tải ngân hàng câu hỏi...
        </div>
      ) : loadError ? (
        <div role="alert" className="rounded-3xl border border-rose-200 bg-rose-50 p-8 text-center">
          <p className="text-sm font-semibold text-rose-800">{loadError}</p>
          <button type="button" onClick={() => { setIsLoading(true); void loadQuestions(); }} className="mt-4 rounded-xl bg-rose-600 px-4 py-2 text-sm font-semibold text-white">
            Thử tải lại
          </button>
        </div>
      ) : viewMode === "table" ? (
        <QuestionTableView
          questions={paginatedQuestions}
          selectedIds={selectedIds}
          onToggleSelect={handleToggleSelect}
          onSelectAll={handleSelectAll}
          onPreview={openPreviewModal}
          onEdit={openEditModal}
          onDelete={(q) => setDeleteConfirmQuestion(q)}
          playSfx={playSfx}
        />
      ) : (
        <QuestionCardGridView
          questions={paginatedQuestions}
          selectedIds={selectedIds}
          onToggleSelect={handleToggleSelect}
          onPreview={openPreviewModal}
          onEdit={openEditModal}
          onDelete={(q) => setDeleteConfirmQuestion(q)}
          playSfx={playSfx}
        />
      )}

      {!isLoading && !loadError && filteredQuestions.length > 0 && (
        <nav aria-label="Phân trang ngân hàng câu hỏi" className="flex flex-col items-center gap-3 rounded-2xl border border-slate-200 bg-white px-4 py-3">
          <p className="text-center text-xs text-slate-500">
            {/* Hiển thị {(visiblePage - 1) * QUESTIONS_PER_PAGE + 1}–{Math.min(visiblePage * QUESTIONS_PER_PAGE, filteredQuestions.length)} trong {filteredQuestions.length} câu */}
          </p>
          <div className="flex items-center gap-1">
            <button
              type="button"
              aria-label="Trang trước"
              onClick={() => setCurrentPage((page) => Math.max(1, page - 1))}
              disabled={visiblePage === 1}
              className="flex h-9 min-w-9 items-center justify-center rounded-lg border border-slate-200 px-2 text-sm font-semibold text-slate-700 hover:bg-slate-50 disabled:cursor-not-allowed disabled:opacity-40"
            >
              <ChevronLeft size={16} />
            </button>
            {pageWindowStart > 1 && <span aria-hidden="true" className="px-1 text-slate-400">…</span>}
            {pageNumbers.map((page) => (
              <button
                key={page}
                type="button"
                aria-current={page === visiblePage ? "page" : undefined}
                onClick={() => setCurrentPage(page)}
                className={`h-9 min-w-9 rounded-lg px-2 text-sm font-semibold transition ${page === visiblePage ? "bg-blue-600 text-white shadow-sm" : "text-slate-600 hover:bg-slate-100"}`}
              >
                {page}
              </button>
            ))}
            {pageWindowEnd < pageCount && <span aria-hidden="true" className="px-1 text-slate-400">…</span>}
            <button
              type="button"
              aria-label="Trang sau"
              onClick={() => setCurrentPage((page) => Math.min(pageCount, page + 1))}
              disabled={visiblePage === pageCount}
              className="flex h-9 min-w-9 items-center justify-center rounded-lg border border-slate-200 px-2 text-sm font-semibold text-slate-700 hover:bg-slate-50 disabled:cursor-not-allowed disabled:opacity-40"
            >
              <ChevronRight size={16} />
            </button>
          </div>
        </nav>
      )}
        </>
      )}

      {/* Preview Fullscreen Quiz Modal */}
      <QuestionPreviewModal
        question={previewQuestion}
        questions={previewQuestions}
        onClose={() => setPreviewQuestion(null)}
        playSfx={playSfx}
        playAudio={playAudio}
        showToast={showToast}
      />

      {/* Add / Edit Question Modal */}
      <QuestionEditModal
        isOpen={editModalOpen}
        editingQuestion={editingQuestion}
        onClose={() => setEditModalOpen(false)}
        onSave={handleSaveModal}
        isSaving={isSaving}
        availableSkills={availableSkills}
      />

      {/* Delete Single & Bulk Confirmation Modals */}
      <QuestionDeleteModal
        deleteConfirmQuestion={deleteConfirmQuestion}
        bulkDeleteConfirm={bulkDeleteConfirm}
        selectedCount={selectedIds.length}
        onCloseSingle={() => setDeleteConfirmQuestion(null)}
        onConfirmSingle={confirmDeleteSingle}
        onCloseBulk={() => setBulkDeleteConfirm(false)}
        onConfirmBulk={handleBulkDeleteConfirm}
      />
      <ListeningBulkImportModal
        isOpen={listeningImportOpen}
        onClose={() => setListeningImportOpen(false)}
        onImported={() => void loadQuestions()}
        triggerToast={showToast}
        alsoSyncQuestionsToQuestionBank
      />
      <ReadingBulkImportModal
        isOpen={readingImportOpen}
        onClose={() => setReadingImportOpen(false)}
        existingCards={[]}
        onImportSuccess={(imported) => { void saveReadingImportToQuestionBank(imported); }}
      />
    </div>
  );
}

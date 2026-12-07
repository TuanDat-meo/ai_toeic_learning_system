"use client";

import React, { useCallback, useEffect, useMemo, useState } from "react";
import Link from "next/link";
import {
  AlertTriangle,
  CheckCircle2,
  Database,
  Download,
  FileSpreadsheet,
  Layers,
  Plus,
  ShieldAlert,
  Sparkles,
  Trash2,
  Upload,
} from "lucide-react";
import type { QuestionDifficulty, QuestionItem, QuestionPart } from "./types";
import { DEFAULT_SKILLS } from "./constants";
import { QuestionEditModal, type QuestionEditFormPayload } from "@/components/admin/content/questions/QuestionEditModal";
import { QuestionDeleteModal } from "@/components/admin/content/questions/QuestionDeleteModal";
import { QuestionBankQuestionsTab } from "@/components/admin/content/questions/QuestionBankQuestionsTab";
import { QuestionBankStimuliTab } from "@/components/admin/content/questions/QuestionBankStimuliTab";
import { QuestionBankSourcesAndSyncTab } from "@/components/admin/content/questions/QuestionBankSourcesAndSyncTab";
import { QuestionBankImportWorkflowPanel } from "@/components/admin/content/questions/QuestionBankImportWorkflowPanel";
import {
  QuestionBankDuplicatesTab,
  QuestionBankTrashTab,
} from "@/components/admin/content/questions/QuestionBankDuplicatesAndTrashTabs";
import { QuestionBankConflictsTab } from "@/components/admin/content/questions/QuestionBankConflictsTab";
import { QuestionBankVocabularyAiTab } from "@/components/admin/content/questions/QuestionBankVocabularyAiTab";
import {
  createQuestionBankQuestion,
  deleteQuestionBankQuestion,
  deleteQuestionBankQuestions,
  getQuestionBankQuestions,
  updateQuestionBankQuestion,
  type QuestionBankWrite,
} from "@/lib/api/questionBank";
import {
  getQuestionBankSummaryV2,
  listQuestionBankConflicts,
  listTrashQuestionsV2,
  type AdminQuestionRowDto,
  type QuestionBankSummaryDto,
} from "@/lib/api/question-bank-admin";

type WorkflowPillar = "warehouse" | "import-sync" | "quality" | "trash";
type WarehouseSubView = "list" | "stimuli";
type ImportSubView = "batch-import" | "sources-sync";
type QualitySubView = "conflicts" | "duplicates" | "vocabulary-ai";

function mapAdminRowToQuestionItem(row: AdminQuestionRowDto): QuestionItem {
  return {
    id: row.id,
    code: row.code ?? undefined,
    part: (row.part as QuestionPart) || "Part 5",
    questionText: row.questionText,
    passage: row.passage ?? undefined,
    bilingualPassage: row.bilingualPassage ?? undefined,
    imageUrl: row.imageUrl ?? undefined,
    audioUrl: row.audioUrl ?? undefined,
    options: row.options || [],
    correctAnswer: row.correctAnswer,
    skill: row.skill || DEFAULT_SKILLS[0],
    difficulty: (row.difficulty as QuestionDifficulty) || "650-750",
    explanation: row.explanation || "",
    status: row.status === "PUBLISHED" ? "PUBLISHED" : "DRAFT",
    createdAt: row.createdAt ?? undefined,
    translation: row.translation ?? undefined,
    questionTranslation: row.questionTranslation ?? undefined,
    transcript: row.transcript ?? undefined,
    optionTranslations: row.optionTranslations || {},
    tags: row.tags || [],
    stimulusId: row.stimulusId,
    groupOrder: row.groupOrder,
    locked: row.locked,
    lockReason: row.lockReason,
    version: row.version,
  };
}

export default function QuestionsPage() {
  const [pillar, setPillar] = useState<WorkflowPillar>("warehouse");
  const [warehouseView, setWarehouseView] = useState<WarehouseSubView>("list");
  const [importView, setImportView] = useState<ImportSubView>("batch-import");
  const [qualityView, setQualityView] = useState<QualitySubView>("conflicts");

  const [v2RefreshTrigger, setV2RefreshTrigger] = useState(0);
  const [initialLinkedVocabularyId, setInitialLinkedVocabularyId] = useState("");
  const [summary, setSummary] = useState<QuestionBankSummaryDto | null>(null);
  const [openConflictCount, setOpenConflictCount] = useState(0);
  const [trashCount, setTrashCount] = useState(0);

  const [toastMessage, setToastMessage] = useState<string | null>(null);
  const showToast = useCallback((msg: string) => {
    setToastMessage(msg);
    setTimeout(() => setToastMessage(null), 3200);
  }, []);

  // Editor & Delete Modal state
  const [editModalOpen, setEditModalOpen] = useState(false);
  const [editingQuestion, setEditingQuestion] = useState<QuestionItem | null>(null);
  const [isSaving, setIsSaving] = useState(false);
  const [deleteConfirmQuestion, setDeleteConfirmQuestion] = useState<QuestionItem | null>(null);
  const [bulkDeleteConfirm, setBulkDeleteConfirm] = useState(false);

  useEffect(() => {
    if (typeof window !== "undefined") {
      const sp = new URLSearchParams(window.location.search);
      const vocabId = sp.get("linkedVocabularyId") || "";
      if (vocabId) {
        setInitialLinkedVocabularyId(vocabId);
        setPillar("warehouse");
        setWarehouseView("list");
      }
    }
  }, []);

  const refreshCounts = useCallback(async () => {
    const [sumRes, confRes, trashRes] = await Promise.allSettled([
      getQuestionBankSummaryV2(),
      listQuestionBankConflicts({ status: "OPEN", page: 0, size: 1 }),
      listTrashQuestionsV2({ page: 0, size: 1 }),
    ]);
    if (sumRes.status === "fulfilled") setSummary(sumRes.value);
    if (confRes.status === "fulfilled") setOpenConflictCount(confRes.value.totalItems);
    if (trashRes.status === "fulfilled") setTrashCount(trashRes.value.totalItems);
  }, []);

  useEffect(() => {
    void refreshCounts();
  }, [refreshCounts, v2RefreshTrigger]);

  const handleContentChanged = useCallback(() => {
    setV2RefreshTrigger((n) => n + 1);
  }, []);

  const openCreateModal = () => {
    setEditingQuestion(null);
    setEditModalOpen(true);
  };

  const openEditFromV2Row = (row: AdminQuestionRowDto) => {
    setEditingQuestion(mapAdminRowToQuestionItem(row));
    setEditModalOpen(true);
  };

  const handleSaveModal = async (formData: QuestionEditFormPayload) => {
    setIsSaving(true);
    try {
      const options = [
        { id: "A", text: formData.optA, isCorrect: formData.correctAnswer === "A" },
        { id: "B", text: formData.optB, isCorrect: formData.correctAnswer === "B" },
        { id: "C", text: formData.optC, isCorrect: formData.correctAnswer === "C" },
        ...(formData.part === "Part 2" && !formData.optD.trim()
          ? []
          : [{ id: "D", text: formData.optD, isCorrect: formData.correctAnswer === "D" }]),
      ];

      const payload: QuestionBankWrite = {
        part: formData.part,
        skill: formData.skill,
        difficulty: formData.difficulty,
        questionText: formData.questionText,
        passage: formData.passage || undefined,
        bilingualPassage: formData.bilingualPassage || undefined,
        imageUrl: formData.imageUrl || undefined,
        audioUrl: formData.audioUrl || undefined,
        transcript: formData.transcript || undefined,
        options,
        correctAnswer: formData.correctAnswer,
        explanation: formData.explanation,
        translation: formData.translation || undefined,
        questionTranslation: formData.questionTranslation || undefined,
        trapNote: formData.trapNote || undefined,
        optionTranslations: formData.optionTranslations,
        tags: formData.tags,
        status: formData.status,
      };

      if (editingQuestion) {
        await updateQuestionBankQuestion(editingQuestion.id, payload);
        showToast(
          editingQuestion.locked
            ? "Đã tạo phiên bản mới cho câu hỏi đang khóa."
            : "Đã cập nhật câu hỏi thành công.",
        );
      } else {
        await createQuestionBankQuestion(payload);
        showToast("Đã tạo câu hỏi mới (ở trạng thái Nháp).");
      }
      setEditModalOpen(false);
      handleContentChanged();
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
      showToast("Đã chuyển câu hỏi vào thùng rác.");
      setDeleteConfirmQuestion(null);
      handleContentChanged();
    } catch (error) {
      showToast(error instanceof Error ? error.message : "Không thể xóa câu hỏi.");
    }
  };

  const handleExportCsv = async () => {
    try {
      const rows = await getQuestionBankQuestions();
      const headers = ["id", "code", "part", "skill", "difficulty", "questionText", "correctAnswer", "status"];
      const csvLines = [
        headers.join(","),
        ...rows.map((r) =>
          [
            r.id,
            r.code || "",
            r.part,
            r.skill,
            r.difficulty,
            r.questionText,
            r.correctAnswer,
            r.status,
          ]
            .map((v) => `"${String(v).replace(/"/g, '""')}"`)
            .join(","),
        ),
      ];
      const blob = new Blob(["\uFEFF" + csvLines.join("\n")], { type: "text/csv;charset=utf-8;" });
      const url = URL.createObjectURL(blob);
      const a = document.createElement("a");
      a.href = url;
      a.download = `question-bank-${new Date().toISOString().slice(0, 10)}.csv`;
      a.click();
      URL.revokeObjectURL(url);
      showToast(`Đã xuất ${rows.length} câu hỏi ra CSV.`);
    } catch (error) {
      showToast(error instanceof Error ? error.message : "Không thể xuất CSV.");
    }
  };

  const qualityBadgeCount = useMemo(
    () => (openConflictCount || 0) + (summary?.duplicateGroupCount || 0),
    [openConflictCount, summary?.duplicateGroupCount],
  );

  const navPillars: Array<{
    key: WorkflowPillar;
    label: string;
    description: string;
    icon: React.ReactNode;
    badge?: number;
    badgeTone?: string;
  }> = [
    {
      key: "warehouse",
      label: "Kho câu hỏi",
      description: "Danh sách, lọc & stimulus",
      icon: <Database className="h-4 w-4" />,
      badge: summary?.totalActive,
      badgeTone: "bg-indigo-100 text-indigo-800",
    },
    {
      key: "import-sync",
      label: "Nhập & đồng bộ",
      description: "Dry-run, batch & nguồn",
      icon: <Upload className="h-4 w-4" />,
    },
    {
      key: "quality",
      label: "Chất lượng",
      description: "Xung đột, trùng & AI",
      icon: <ShieldAlert className="h-4 w-4" />,
      badge: qualityBadgeCount,
      badgeTone: qualityBadgeCount > 0 ? "bg-amber-100 text-amber-800" : "bg-slate-100 text-slate-600",
    },
    {
      key: "trash",
      label: "Thùng rác",
      description: "Khôi phục câu đã xóa",
      icon: <Trash2 className="h-4 w-4" />,
      badge: trashCount,
      badgeTone: "bg-slate-100 text-slate-700",
    },
  ];

  return (
    <div className="space-y-5">
      {/* Toast */}
      {toastMessage && (
        <div
          role="status"
          aria-live="polite"
          className="fixed bottom-5 right-5 z-50 flex items-center gap-2 rounded-xl border border-slate-200 bg-slate-900 px-4 py-3 text-xs font-semibold text-white shadow-xl"
        >
          <CheckCircle2 className="h-4 w-4 text-emerald-400" />
          <span>{toastMessage}</span>
        </div>
      )}

      {/* Header */}
      <header className="flex flex-col gap-4 rounded-2xl border border-slate-200 bg-white p-5 shadow-sm lg:flex-row lg:items-center lg:justify-between">
        <div>
          <p className="text-[11px] font-bold uppercase tracking-wider text-indigo-600">
            Quản trị nội dung · Ngân hàng câu hỏi chuẩn hóa
          </p>
          <h1 className="mt-1 text-xl font-bold tracking-tight text-slate-900 sm:text-2xl">
            Ngân hàng câu hỏi TOEIC
          </h1>
          <p className="mt-1 text-xs text-slate-600">
            Quản lý tập trung câu hỏi Part 1–7, Grammar, Vocabulary theo lược đồ chuẩn, kiểm soát phiên bản, stimulus
            và liên kết từ vựng.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <Link
            href="/admin/data/import"
            className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200 bg-white px-3.5 py-2 text-xs font-semibold text-slate-700 hover:bg-slate-50"
          >
            <FileSpreadsheet className="h-4 w-4 text-slate-500" />
            Import tổng hợp
          </Link>
          <button
            type="button"
            onClick={() => void handleExportCsv()}
            className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200 bg-white px-3.5 py-2 text-xs font-semibold text-slate-700 hover:bg-slate-50"
          >
            <Download className="h-4 w-4 text-slate-500" />
            Xuất CSV
          </button>
          <button
            type="button"
            onClick={openCreateModal}
            className="inline-flex items-center gap-1.5 rounded-xl bg-indigo-600 px-4 py-2 text-xs font-semibold text-white shadow-sm hover:bg-indigo-700 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-indigo-600"
          >
            <Plus className="h-4 w-4" />
            Tạo câu hỏi mới
          </button>
        </div>
      </header>

      {/* Workflow Navigation (4 clear pillars) */}
      <nav aria-label="Điều hướng quy trình ngân hàng câu hỏi" className="grid gap-2.5 sm:grid-cols-2 lg:grid-cols-4">
        {navPillars.map((item) => {
          const active = pillar === item.key;
          return (
            <button
              key={item.key}
              type="button"
              aria-current={active ? "page" : undefined}
              onClick={() => setPillar(item.key)}
              className={`flex items-center justify-between gap-3 rounded-2xl border px-4 py-3 text-left transition ${
                active
                  ? "border-indigo-500 bg-indigo-50/70 text-indigo-950 shadow-xs"
                  : "border-slate-200 bg-white text-slate-700 hover:border-slate-300 hover:bg-slate-50"
              }`}
            >
              <div className="flex items-center gap-3">
                <div
                  className={`flex h-9 w-9 shrink-0 items-center justify-center rounded-xl ${
                    active ? "bg-indigo-600 text-white" : "bg-slate-100 text-slate-600"
                  }`}
                >
                  {item.icon}
                </div>
                <div>
                  <div className="text-sm font-bold">{item.label}</div>
                  <div className="text-[11px] text-slate-500">{item.description}</div>
                </div>
              </div>
              {typeof item.badge === "number" && (
                <span className={`rounded-full px-2.5 py-0.5 text-xs font-bold ${item.badgeTone}`}>
                  {item.badge}
                </span>
              )}
            </button>
          );
        })}
      </nav>

      {/* Pillar 1: Warehouse (Questions + Stimuli) */}
      {pillar === "warehouse" && (
        <div className="space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="inline-flex rounded-xl border border-slate-200 bg-white p-1 text-xs shadow-xs">
              <button
                type="button"
                onClick={() => setWarehouseView("list")}
                className={`inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 font-semibold transition ${
                  warehouseView === "list" ? "bg-indigo-600 text-white" : "text-slate-600 hover:bg-slate-50"
                }`}
              >
                <Database className="h-3.5 w-3.5" />
                Danh sách câu hỏi
              </button>
              <button
                type="button"
                onClick={() => setWarehouseView("stimuli")}
                className={`inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 font-semibold transition ${
                  warehouseView === "stimuli" ? "bg-indigo-600 text-white" : "text-slate-600 hover:bg-slate-50"
                }`}
              >
                <Layers className="h-3.5 w-3.5" />
                Nhóm stimulus dùng chung
              </button>
            </div>

            {summary && summary.draftPendingCount > 0 && (
              <div className="flex items-center gap-2 rounded-xl border border-amber-200 bg-amber-50 px-3 py-1.5 text-xs text-amber-800">
                <AlertTriangle className="h-3.5 w-3.5 text-amber-600" />
                <span>
                  Có <strong>{summary.draftPendingCount}</strong> câu đang chờ duyệt (DRAFT).
                </span>
              </div>
            )}
          </div>

          {warehouseView === "list" ? (
            <QuestionBankQuestionsTab
              refreshTrigger={v2RefreshTrigger}
              initialLinkedVocabularyId={initialLinkedVocabularyId}
              onNotify={showToast}
              onContentChanged={handleContentChanged}
              onEditQuestion={openEditFromV2Row}
            />
          ) : (
            <QuestionBankStimuliTab
              refreshTrigger={v2RefreshTrigger}
              onNotify={showToast}
              onContentChanged={handleContentChanged}
            />
          )}
        </div>
      )}

      {/* Pillar 2: Import & Sync */}
      {pillar === "import-sync" && (
        <div className="space-y-4">
          <div className="inline-flex rounded-xl border border-slate-200 bg-white p-1 text-xs shadow-xs">
            <button
              type="button"
              onClick={() => setImportView("batch-import")}
              className={`inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 font-semibold transition ${
                importView === "batch-import" ? "bg-indigo-600 text-white" : "text-slate-600 hover:bg-slate-50"
              }`}
            >
              <Upload className="h-3.5 w-3.5" />
              Import hàng loạt (Dry-run & Rollback)
            </button>
            <button
              type="button"
              onClick={() => setImportView("sources-sync")}
              className={`inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 font-semibold transition ${
                importView === "sources-sync" ? "bg-indigo-600 text-white" : "text-slate-600 hover:bg-slate-50"
              }`}
            >
              <Database className="h-3.5 w-3.5" />
              Nguồn, Đồng bộ & Backfill
            </button>
          </div>

          {importView === "batch-import" ? (
            <QuestionBankImportWorkflowPanel
              refreshTrigger={v2RefreshTrigger}
              onNotify={showToast}
              onContentChanged={handleContentChanged}
            />
          ) : (
            <QuestionBankSourcesAndSyncTab
              refreshTrigger={v2RefreshTrigger}
              onNotify={showToast}
              onContentChanged={handleContentChanged}
            />
          )}
        </div>
      )}

      {/* Pillar 3: Quality (Conflicts, Duplicates, Vocabulary AI) */}
      {pillar === "quality" && (
        <div className="space-y-4">
          <div className="inline-flex flex-wrap rounded-xl border border-slate-200 bg-white p-1 text-xs shadow-xs">
            <button
              type="button"
              onClick={() => setQualityView("conflicts")}
              className={`inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 font-semibold transition ${
                qualityView === "conflicts" ? "bg-indigo-600 text-white" : "text-slate-600 hover:bg-slate-50"
              }`}
            >
              <ShieldAlert className="h-3.5 w-3.5" />
              Xung đột ({openConflictCount})
            </button>
            <button
              type="button"
              onClick={() => setQualityView("duplicates")}
              className={`inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 font-semibold transition ${
                qualityView === "duplicates" ? "bg-indigo-600 text-white" : "text-slate-600 hover:bg-slate-50"
              }`}
            >
              Trùng lặp ({summary?.duplicateGroupCount ?? 0})
            </button>
            <button
              type="button"
              onClick={() => setQualityView("vocabulary-ai")}
              className={`inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 font-semibold transition ${
                qualityView === "vocabulary-ai" ? "bg-indigo-600 text-white" : "text-slate-600 hover:bg-slate-50"
              }`}
            >
              <Sparkles className="h-3.5 w-3.5" />
              AI sinh câu từ vựng
            </button>
          </div>

          {qualityView === "conflicts" && (
            <QuestionBankConflictsTab
              refreshTrigger={v2RefreshTrigger}
              onNotify={showToast}
              onContentChanged={handleContentChanged}
            />
          )}
          {qualityView === "duplicates" && (
            <QuestionBankDuplicatesTab
              refreshTrigger={v2RefreshTrigger}
              onNotify={showToast}
              onContentChanged={handleContentChanged}
            />
          )}
          {qualityView === "vocabulary-ai" && (
            <QuestionBankVocabularyAiTab
              onNotify={showToast}
              onContentChanged={handleContentChanged}
            />
          )}
        </div>
      )}

      {/* Pillar 4: Trash */}
      {pillar === "trash" && (
        <QuestionBankTrashTab
          refreshTrigger={v2RefreshTrigger}
          onNotify={showToast}
          onContentChanged={handleContentChanged}
        />
      )}

      {/* Canonical Part-aware Create/Edit Modal */}
      <QuestionEditModal
        isOpen={editModalOpen}
        editingQuestion={editingQuestion}
        onClose={() => setEditModalOpen(false)}
        onSave={handleSaveModal}
        isSaving={isSaving}
        availableSkills={DEFAULT_SKILLS}
      />

      {/* Delete Confirmation Modal */}
      <QuestionDeleteModal
        deleteConfirmQuestion={deleteConfirmQuestion}
        bulkDeleteConfirm={bulkDeleteConfirm}
        selectedCount={0}
        onCloseSingle={() => setDeleteConfirmQuestion(null)}
        onConfirmSingle={confirmDeleteSingle}
        onCloseBulk={() => setBulkDeleteConfirm(false)}
        onConfirmBulk={async () => {
          await deleteQuestionBankQuestions([]);
          setBulkDeleteConfirm(false);
        }}
      />
    </div>
  );
}

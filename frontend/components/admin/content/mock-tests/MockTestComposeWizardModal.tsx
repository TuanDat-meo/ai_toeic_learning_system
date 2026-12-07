"use client";

import React, { useCallback, useEffect, useMemo, useState } from "react";
import {
  CheckCheck,
  Database,
  Headphones,
  Image as ImageIcon,
  AlertTriangle,
  ArrowDown,
  ArrowUp,
  CheckCircle2,
  Copy,
  Eye,
  GitBranch,
  Layers,
  Lock,
  Plus,
  RefreshCw,
  Search,
  Sparkles,
  Trash2,
  Upload,
  X,
} from "lucide-react";
import { QUESTION_DIFFICULTY_BANDS } from "@/app/admin/content/questions/types";
import { QuestionBankImportWorkflowPanel } from "@/components/admin/content/questions/QuestionBankImportWorkflowPanel";
import {
  bulkApproveQuestions,
  getQuestionBankSummaryV2,
  listFilteredQuestionIdsV2,
  type QuestionBankSummaryDto,
} from "@/lib/api/question-bank-admin";
import {
  autoSuggestComposedQuestions,
  cloneComposedTestToDraft,
  createComposedDraft,
  getComposedTestDetail,
  publishComposedTest,
  searchComposeCandidates,
  updateComposedDraft,
  upgradeComposedQuestionVersion,
  validateComposedTest,
  type AutoSuggestResponseDto,
  type CandidateGroupDto,
  type CandidateQuestionDto,
  type ComposedTestDetailDto,
  type ValidationReportDto,
} from "@/lib/api/mock-test-compose";
import type { MockTestCollectionItem } from "@/lib/api/mockTests";
import { normalizeAdminApiError } from "@/lib/api/vocabulary-admin";
import {
  canPublishComposedTest,
  countSelectedQuestionsByPart,
  isCustomStructure,
  moveItemInList,
  STANDARD_TOEIC_STRUCTURE,
  TOEIC_PART_ORDER,
  type ToeicPartKey,
} from "@/lib/mock-test-compose-helpers";

interface SelectedComposeItem {
  questionId: string;
  part: string;
  questionText: string;
  passage: string | null;
  audioUrl: string | null;
  imageUrl: string | null;
  stimulusId: string | null;
  sourceStatus: string | null;
  hasNewerVersion?: boolean;
  latestVersion?: number | null;
  options?: Array<{ id: string; text: string }>;
}

interface MockTestComposeWizardModalProps {
  isOpen: boolean;
  initialTestId?: number | null;
  collections: MockTestCollectionItem[];
  onClose: () => void;
  onSaved: (message: string) => void;
}

type WizardStep = 1 | 2 | 3 | 4;

export const MockTestComposeWizardModal: React.FC<MockTestComposeWizardModalProps> = ({
  isOpen,
  initialTestId = null,
  collections,
  onClose,
  onSaved,
}) => {
  const [step, setStep] = useState<WizardStep>(1);
  const [loadingTest, setLoadingTest] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [dirty, setDirty] = useState(false);

  // Test metadata
  const [testId, setTestId] = useState<number | null>(initialTestId);
  const [expectedVersion, setExpectedVersion] = useState<number>(1);
  const [status, setStatus] = useState<string>("DRAFT");
  const [lockedForEditing, setLockedForEditing] = useState<boolean>(false);
  const [title, setTitle] = useState("");
  const [volId, setVolId] = useState("vol1");
  const [difficulty, setDifficulty] = useState("Trung bình");
  const [durationMinutes, setDurationMinutes] = useState(120);
  const [description, setDescription] = useState("");
  const [targetStructure, setTargetStructure] = useState<Record<ToeicPartKey, number>>({
    ...STANDARD_TOEIC_STRUCTURE,
  });

  // Selected items & validation
  const [selectedItems, setSelectedItems] = useState<SelectedComposeItem[]>([]);
  const [validation, setValidation] = useState<ValidationReportDto | null>(null);
  const [confirmCustomStructure, setConfirmCustomStructure] = useState(false);

  // Candidate search & Question Bank V2 sync
  const [candPart, setCandPart] = useState<string>("PART_1");
  const [candDifficulty, setCandDifficulty] = useState<string>("ALL");
  const [candSkill, setCandSkill] = useState<string>("ALL");
  const [candOrigin, setCandOrigin] = useState<string>("ALL");
  const [candUsage, setCandUsage] = useState<string>("");
  const [candKeyword, setCandKeyword] = useState<string>("");
  const [groupByStimulus, setGroupByStimulus] = useState<boolean>(false);
  const [candPage, setCandPage] = useState<number>(0);
  const [candTotalPages, setCandTotalPages] = useState<number>(1);
  const [candItems, setCandItems] = useState<CandidateQuestionDto[]>([]);
  const [candGroups, setCandGroups] = useState<CandidateGroupDto[]>([]);
  const [candLoading, setCandLoading] = useState<boolean>(false);
  const [bankSummary, setBankSummary] = useState<QuestionBankSummaryDto | null>(null);
  const [showBankImportPanel, setShowBankImportPanel] = useState<boolean>(false);
  const [bankImportTick, setBankImportTick] = useState<number>(0);
  const [approvingDrafts, setApprovingDrafts] = useState<boolean>(false);
  const [wizardNotice, setWizardNotice] = useState<string | null>(null);

  // Auto-suggest preview
  const [suggestPreview, setSuggestPreview] = useState<AutoSuggestResponseDto | null>(null);

  const hydrateFromDetail = useCallback((detail: ComposedTestDetailDto) => {
    setTestId(detail.test.id);
    setExpectedVersion(detail.test.version);
    setStatus(detail.test.status);
    setLockedForEditing(detail.test.lockedForEditing);
    setTitle(detail.test.title);
    setVolId(detail.test.volId || "vol1");
    setDifficulty(detail.test.difficulty || "Trung bình");
    setDurationMinutes(detail.test.durationMinutes || 120);
    setDescription(detail.test.description || "");
    const nextStruct = { ...STANDARD_TOEIC_STRUCTURE };
    for (const p of TOEIC_PART_ORDER) {
      if (typeof detail.test.targetStructure?.[p] === "number") {
        nextStruct[p] = detail.test.targetStructure[p];
      }
    }
    setTargetStructure(nextStruct);
    setSelectedItems(
      detail.items.map((it) => ({
        questionId: it.questionId,
        part: it.part,
        questionText: it.questionText,
        passage: it.passage,
        audioUrl: it.audioUrl,
        imageUrl: it.imageUrl,
        stimulusId: it.stimulusId,
        sourceStatus: it.sourceStatus,
        hasNewerVersion: it.hasNewerVersion,
        latestVersion: it.latestVersion,
        options: it.options,
      })),
    );
    setValidation(detail.validation);
    setDirty(false);
  }, []);

  const loadBankSummary = useCallback(async () => {
    try {
      const sum = await getQuestionBankSummaryV2();
      setBankSummary(sum);
    } catch {
      // Non-blocking: older sessions or restricted permissions still search candidates
    }
  }, []);

  useEffect(() => {
    if (!isOpen) return;
    setError(null);
    setWizardNotice(null);
    setSuggestPreview(null);
    setConfirmCustomStructure(false);
    setShowBankImportPanel(false);
    void loadBankSummary();
    if (initialTestId) {
      setLoadingTest(true);
      getComposedTestDetail(initialTestId)
        .then((d) => {
          hydrateFromDetail(d);
          setStep(d.test.lockedForEditing ? 3 : 2);
        })
        .catch((err) => setError(normalizeAdminApiError(err).message))
        .finally(() => setLoadingTest(false));
    } else {
      setTestId(null);
      setExpectedVersion(1);
      setStatus("DRAFT");
      setLockedForEditing(false);
      setTitle("");
      setVolId(collections[0]?.id || "vol1");
      setDifficulty("Trung bình");
      setDurationMinutes(120);
      setDescription("");
      setTargetStructure({ ...STANDARD_TOEIC_STRUCTURE });
      setSelectedItems([]);
      setValidation(null);
      setDirty(false);
      setStep(1);
    }
  }, [isOpen, initialTestId, collections, hydrateFromDetail]);

  const loadCandidates = useCallback(async () => {
    try {
      setCandLoading(true);
      const res = await searchComposeCandidates({
        part: candPart,
        difficulty: candDifficulty,
        skill: candSkill,
        origin: candOrigin,
        usage: candUsage,
        keyword: candKeyword,
        groupByStimulus,
        page: candPage,
        size: 12,
      });
      setCandItems(res.items);
      setCandGroups(res.groups);
      setCandTotalPages(Math.max(1, res.totalPages));
    } catch (err) {
      setError(normalizeAdminApiError(err).message);
    } finally {
      setCandLoading(false);
    }
  }, [candPart, candDifficulty, candSkill, candOrigin, candUsage, candKeyword, groupByStimulus, candPage]);

  useEffect(() => {
    if (isOpen && step === 2) {
      void loadCandidates();
    }
  }, [isOpen, step, loadCandidates]);

  useEffect(() => {
    const isStim = ["PART_3", "PART_4", "PART_6", "PART_7"].includes(candPart);
    setGroupByStimulus(isStim);
    setCandPage(0);
  }, [candPart]);

  const countsByPart = useMemo(
    () => countSelectedQuestionsByPart(selectedItems),
    [selectedItems],
  );
  const selectedIdSet = useMemo(
    () => new Set(selectedItems.map((i) => i.questionId)),
    [selectedItems],
  );
  const totalTarget = useMemo(
    () => TOEIC_PART_ORDER.reduce((sum, p) => sum + (targetStructure[p] || 0), 0),
    [targetStructure],
  );

  if (!isOpen) return null;

  const handleRequestClose = () => {
    if (dirty && !window.confirm("Bạn có thay đổi chưa lưu. Bạn chắc chắn muốn thoát?")) {
      return;
    }
    onClose();
  };

  const addQuestion = (q: CandidateQuestionDto) => {
    if (lockedForEditing || selectedIdSet.has(q.id)) return;
    setSelectedItems((prev) => [
      ...prev,
      {
        questionId: q.id,
        part: q.part,
        questionText: q.questionText,
        passage: q.passage,
        audioUrl: q.audioUrl,
        imageUrl: q.imageUrl,
        stimulusId: q.stimulusId,
        sourceStatus: q.sourceStatus,
      },
    ]);
    setDirty(true);
  };

  const addGroup = (g: CandidateGroupDto) => {
    if (lockedForEditing) return;
    const toAdd = g.questions.filter((q) => !selectedIdSet.has(q.id));
    if (toAdd.length === 0) return;
    setSelectedItems((prev) => [
      ...prev,
      ...toAdd.map((q) => ({
        questionId: q.id,
        part: q.part,
        questionText: q.questionText,
        passage: q.passage,
        audioUrl: q.audioUrl,
        imageUrl: q.imageUrl,
        stimulusId: q.stimulusId,
        sourceStatus: q.sourceStatus,
      })),
    ]);
    setDirty(true);
  };

  const removeQuestion = (qId: string, stimulusId: string | null) => {
    if (lockedForEditing) return;
    setSelectedItems((prev) =>
      stimulusId
        ? prev.filter((item) => item.stimulusId !== stimulusId)
        : prev.filter((item) => item.questionId !== qId),
    );
    setDirty(true);
  };

  const handleSaveDraft = async (): Promise<ComposedTestDetailDto | null> => {
    if (!title.trim()) {
      setError("Vui lòng nhập tên đề thi trước khi lưu.");
      return null;
    }
    try {
      setBusy(true);
      setError(null);
      const entries = selectedItems.map((it) => ({ questionId: Number(it.questionId) }));
      const saved = testId
        ? await updateComposedDraft(testId, {
            title: title.trim(),
            volId,
            difficulty,
            description,
            durationMinutes,
            expectedVersion,
            targetStructure,
            items: entries,
          })
        : await createComposedDraft({
            title: title.trim(),
            volId,
            difficulty,
            description,
            durationMinutes,
            targetStructure,
            items: entries,
          });
      hydrateFromDetail(saved);
      onSaved("Đã lưu bản nháp đề thi từ Ngân hàng câu hỏi.");
      return saved;
    } catch (err) {
      setError(normalizeAdminApiError(err).message);
      return null;
    } finally {
      setBusy(false);
    }
  };

  const handleValidateStep = async () => {
    let activeId = testId;
    if (!activeId || dirty) {
      const saved = await handleSaveDraft();
      if (!saved) return;
      activeId = saved.test.id;
    }
    try {
      setBusy(true);
      const report = await validateComposedTest(activeId);
      setValidation(report);
      setStep(3);
    } catch (err) {
      setError(normalizeAdminApiError(err).message);
    } finally {
      setBusy(false);
    }
  };

  const handlePublish = async () => {
    if (!testId) return;
    if (!canPublishComposedTest(validation, confirmCustomStructure)) return;
    if (!window.confirm("Xác nhận xuất bản đề thi này?")) return;
    try {
      setBusy(true);
      setError(null);
      const published = await publishComposedTest(testId, expectedVersion, confirmCustomStructure);
      hydrateFromDetail(published);
      onSaved("Đã xuất bản đề thi thành công!");
    } catch (err) {
      setError(normalizeAdminApiError(err).message);
    } finally {
      setBusy(false);
    }
  };

  const handleCloneToDraft = async () => {
    if (!testId) return;
    try {
      setBusy(true);
      setError(null);
      const cloned = await cloneComposedTestToDraft(testId);
      hydrateFromDetail(cloned);
      onSaved(`Đã nhân bản thành bản nháp mới #${cloned.test.id}.`);
      setStep(2);
    } catch (err) {
      setError(normalizeAdminApiError(err).message);
    } finally {
      setBusy(false);
    }
  };

  const handleUpgradeVersion = async (qId: string) => {
    if (!testId || lockedForEditing) return;
    try {
      setBusy(true);
      const updated = await upgradeComposedQuestionVersion(testId, qId, expectedVersion);
      hydrateFromDetail(updated);
      onSaved(`Đã cập nhật câu #${qId} lên phiên bản mới nhất.`);
    } catch (err) {
      setError(normalizeAdminApiError(err).message);
    } finally {
      setBusy(false);
    }
  };

  const handleQuickApprovePendingDrafts = async () => {
    if (approvingDrafts || lockedForEditing) return;
    setApprovingDrafts(true);
    setError(null);
    try {
      const matched = await listFilteredQuestionIdsV2({ approvalStatus: "DRAFT" });
      if (matched.ids.length === 0) {
        setWizardNotice("Không còn câu hỏi Nháp (DRAFT) nào cần duyệt trong Ngân hàng.");
        await loadBankSummary();
        return;
      }
      const res = await bulkApproveQuestions(matched.ids);
      setWizardNotice(
        `Đã duyệt nhanh ${res.successCount}/${matched.ids.length} câu hỏi Ngân hàng sang APPROVED để ghép đề ngay!`
      );
      await Promise.all([loadBankSummary(), loadCandidates()]);
    } catch (err) {
      setError(normalizeAdminApiError(err).message);
    } finally {
      setApprovingDrafts(false);
    }
  };

  const handleAutoSuggest = async () => {
    try {
      setBusy(true);
      setError(null);
      const res = await autoSuggestComposedQuestions({
        targetStructure,
        existingQuestionIds: selectedItems.map((i) => Number(i.questionId)),
        difficulty,
        preferUnused: true,
        seed: 42,
      });
      setSuggestPreview(res);
    } catch (err) {
      setError(normalizeAdminApiError(err).message);
    } finally {
      setBusy(false);
    }
  };

  const applySuggestPreview = () => {
    if (!suggestPreview) return;
    const toAdd = suggestPreview.suggestedQuestions.filter((q) => !selectedIdSet.has(q.id));
    setSelectedItems((prev) => [
      ...prev,
      ...toAdd.map((q) => ({
        questionId: q.id,
        part: q.part,
        questionText: q.questionText,
        passage: q.passage,
        audioUrl: q.audioUrl,
        imageUrl: q.imageUrl,
        stimulusId: q.stimulusId,
        sourceStatus: q.sourceStatus,
      })),
    ]);
    setSuggestPreview(null);
    setDirty(true);
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/50 p-3 md:p-6"
      role="dialog"
      aria-modal="true"
      aria-label="Trình soạn đề thi thử từ Ngân hàng câu hỏi"
    >
      <div className="flex h-[92vh] w-full max-w-7xl flex-col overflow-hidden rounded-3xl bg-white shadow-2xl border border-slate-200">
        {/* Top bar */}
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-200 px-6 py-4 bg-slate-50">
          <div>
            <div className="flex items-center gap-2">
              <h2 className="text-lg font-bold text-slate-900">
                {testId ? `Soạn đề #${testId}: ${title || "Bản nháp"}` : "Tạo đề thi thử từ Ngân hàng câu hỏi"}
              </h2>
              <span className="px-2 py-0.5 rounded-full text-xs font-bold bg-indigo-100 text-indigo-800">
                {status} · v{expectedVersion}
              </span>
              {lockedForEditing && (
                <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-xs font-bold bg-rose-100 text-rose-700">
                  <Lock className="w-3 h-3" /> Chỉ đọc (Đã xuất bản / có bài làm)
                </span>
              )}
            </div>
            <p className="text-xs text-indigo-800 mt-0.5 font-medium">
              Liên kết trực tiếp Ngân hàng câu hỏi đã duyệt (APPROVED) · Hỗ trợ Import V2 (Dry-run) &amp; tách nguyên nhóm Listening/Reading cho học viên thi ngay.
            </p>
          </div>
          <div className="flex items-center gap-2">
            {lockedForEditing && testId && (
              <button
                type="button"
                disabled={busy}
                onClick={() => void handleCloneToDraft()}
                className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-blue-600 text-white text-xs font-semibold hover:bg-blue-700 cursor-pointer"
              >
                <Copy className="w-3.5 h-3.5" /> Nhân bản thành bản nháp mới
              </button>
            )}
            <button
              type="button"
              onClick={handleRequestClose}
              aria-label="Đóng trình soạn đề"
              className="p-2 rounded-xl hover:bg-slate-200 text-slate-600 cursor-pointer"
            >
              <X className="w-5 h-5" />
            </button>
          </div>
        </div>

        {/* Stepper */}
        <div className="flex flex-wrap items-center gap-2 border-b border-slate-200 px-6 py-2.5 text-xs font-semibold bg-white">
          {(
            [
              { key: 1, label: "1. Thông tin & Cấu trúc" },
              { key: 2, label: `2. Chọn câu hỏi (${selectedItems.length}/${totalTarget})` },
              { key: 3, label: "3. Kiểm tra & Xuất bản" },
              { key: 4, label: "4. Xem trước học viên" },
            ] as const
          ).map((s) => (
            <button
              key={s.key}
              type="button"
              onClick={() => {
                if (s.key === 3) {
                  void handleValidateStep();
                } else {
                  setStep(s.key);
                }
              }}
              className={`px-3 py-1.5 rounded-xl cursor-pointer transition ${
                step === s.key
                  ? "bg-slate-900 text-white"
                  : "bg-slate-100 text-slate-600 hover:bg-slate-200"
              }`}
            >
              {s.label}
            </button>
          ))}
        </div>

        {wizardNotice && (
          <div className="mx-6 mt-3 rounded-xl border border-emerald-200 bg-emerald-50 px-4 py-2 text-xs text-emerald-900 flex items-center justify-between gap-2">
            <span>{wizardNotice}</span>
            <button
              type="button"
              onClick={() => setWizardNotice(null)}
              className="font-semibold underline cursor-pointer"
            >
              Đóng
            </button>
          </div>
        )}

        {error && (
          <div className="mx-6 mt-3 rounded-xl border border-rose-200 bg-rose-50 px-4 py-2.5 text-xs text-rose-800 flex items-center justify-between gap-2">
            <span>{error}</span>
            <button
              type="button"
              onClick={() => setError(null)}
              className="font-semibold underline cursor-pointer"
            >
              Đóng
            </button>
          </div>
        )}

        {/* Body */}
        <div className="flex-1 overflow-y-auto p-6">
          {loadingTest ? (
            <div className="py-16 text-center text-sm text-slate-500">Đang tải dữ liệu đề thi...</div>
          ) : step === 1 ? (
            <div className="w-full space-y-5 text-xs">
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
                <label className="block sm:col-span-2">
                  <span className="font-bold text-slate-700">Tên đề thi *</span>
                  <input
                    type="text"
                    disabled={lockedForEditing}
                    value={title}
                    onChange={(e) => {
                      setTitle(e.target.value);
                      setDirty(true);
                    }}
                    placeholder="Ví dụ: ETS 2024 - Đề tổng hợp #1"
                    className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 disabled:bg-slate-100"
                  />
                </label>
                <label className="block">
                  <span className="font-bold text-slate-700">Bộ sưu tập (Collection)</span>
                  <select
                    disabled={lockedForEditing}
                    value={volId}
                    onChange={(e) => {
                      setVolId(e.target.value);
                      setDirty(true);
                    }}
                    className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 disabled:bg-slate-100"
                  >
                    {collections.map((c) => (
                      <option key={c.id} value={c.id}>
                        {c.name}
                      </option>
                    ))}
                  </select>
                </label>
                <label className="block">
                  <span className="font-bold text-slate-700">Mức độ / Thời gian (phút)</span>
                  <div className="mt-1 flex gap-2">
                    <select
                      disabled={lockedForEditing}
                      value={difficulty}
                      onChange={(e) => {
                        setDifficulty(e.target.value);
                        setDirty(true);
                      }}
                      className="flex-1 rounded-xl border border-slate-200 px-3 py-2 disabled:bg-slate-100"
                    >
                      <option value="Dễ">Dễ</option>
                      <option value="Trung bình">Trung bình</option>
                      <option value="Khó">Khó</option>
                    </select>
                    <input
                      type="number"
                      min={1}
                      disabled={lockedForEditing}
                      value={durationMinutes}
                      onChange={(e) => {
                        setDurationMinutes(Number(e.target.value) || 120);
                        setDirty(true);
                      }}
                      className="w-24 rounded-xl border border-slate-200 px-3 py-2 disabled:bg-slate-100"
                    />
                  </div>
                </label>
                <label className="block sm:col-span-2">
                  <span className="font-bold text-slate-700">Mô tả</span>
                  <textarea
                    rows={2}
                    disabled={lockedForEditing}
                    value={description}
                    onChange={(e) => {
                      setDescription(e.target.value);
                      setDirty(true);
                    }}
                    className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 disabled:bg-slate-100"
                  />
                </label>
              </div>

              <div className="rounded-2xl border border-slate-200 p-4 space-y-3 bg-slate-50/70">
                <div className="flex items-center justify-between">
                  <h3 className="font-bold text-slate-900">
                    Cấu trúc số câu theo Part (Tổng: {totalTarget} câu)
                  </h3>
                  <button
                    type="button"
                    disabled={lockedForEditing}
                    onClick={() => {
                      setTargetStructure({ ...STANDARD_TOEIC_STRUCTURE });
                      setDirty(true);
                    }}
                    className="text-blue-600 font-semibold hover:underline cursor-pointer"
                  >
                    Khôi phục chuẩn 200 câu
                  </button>
                </div>
                <div className="grid grid-cols-2 sm:grid-cols-7 gap-2">
                  {TOEIC_PART_ORDER.map((p) => (
                    <label key={p} className="block">
                      <span className="font-semibold text-slate-600">{p.replace("_", " ")}</span>
                      <input
                        type="number"
                        min={0}
                        disabled={lockedForEditing}
                        value={targetStructure[p]}
                        onChange={(e) => {
                          setTargetStructure((prev) => ({
                            ...prev,
                            [p]: Math.max(0, Number(e.target.value) || 0),
                          }));
                          setDirty(true);
                        }}
                        className="mt-1 w-full rounded-xl border border-slate-200 bg-white px-2.5 py-1.5 disabled:bg-slate-100"
                      />
                    </label>
                  ))}
                </div>
                {isCustomStructure(targetStructure) && (
                  <p className="text-amber-800 font-medium flex items-center gap-1.5">
                    <AlertTriangle className="w-4 h-4 shrink-0" />
                    Cấu trúc tùy biến: thang điểm quy đổi hiện hành vẫn giả định 100 Listening + 100 Reading (cần xác nhận khi xuất bản).
                  </p>
                )}
              </div>
            </div>
          ) : step === 2 ? (
            <div className="grid grid-cols-1 lg:grid-cols-12 gap-5 text-xs">
              {/* Left: Candidate Pool */}
              <div className="lg:col-span-7 space-y-3">
                {/* Ngân hàng câu hỏi V2 Summary & Quick Import/Approve */}
                <div className="rounded-2xl border border-indigo-200 bg-indigo-50/60 p-3 space-y-2">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex flex-wrap items-center gap-2 text-[11px]">
                      <span className="inline-flex items-center gap-1 font-bold text-indigo-900">
                        <Database className="w-3.5 h-3.5 text-indigo-600" />
                        Kho Ngân hàng V2:
                      </span>
                      <span className="px-2 py-0.5 rounded-full bg-emerald-100 text-emerald-800 font-bold">
                        Đã duyệt: {bankSummary?.approvedCount ?? "..."} câu
                      </span>
                      {(bankSummary?.draftPendingCount ?? 0) > 0 && (
                        <span className="px-2 py-0.5 rounded-full bg-amber-100 text-amber-800 font-bold">
                          Chờ duyệt (DRAFT): {bankSummary?.draftPendingCount} câu
                        </span>
                      )}
                    </div>
                    <div className="flex flex-wrap items-center gap-1.5">
                      {(bankSummary?.draftPendingCount ?? 0) > 0 && !lockedForEditing && (
                        <button
                          type="button"
                          disabled={approvingDrafts}
                          onClick={() => void handleQuickApprovePendingDrafts()}
                          className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-emerald-600 hover:bg-emerald-700 text-white text-[11px] font-bold cursor-pointer disabled:opacity-50"
                        >
                          <CheckCheck className="w-3.5 h-3.5" />
                          {approvingDrafts ? "Đang duyệt..." : "Duyệt nhanh câu nháp"}
                        </button>
                      )}
                      {!lockedForEditing && (
                        <button
                          type="button"
                          onClick={() => setShowBankImportPanel((v) => !v)}
                          className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg border border-indigo-300 bg-white hover:bg-indigo-100 text-indigo-800 text-[11px] font-bold cursor-pointer"
                        >
                          <Upload className="w-3.5 h-3.5" />
                          {showBankImportPanel ? "Ẩn khung Import NH" : "Import vào Ngân hàng (Dry-run)"}
                        </button>
                      )}
                    </div>
                  </div>
                  {bankSummary?.byPart && (
                    <div className="flex flex-wrap gap-1.5 text-[10px]">
                      {TOEIC_PART_ORDER.map((p) => (
                        <span
                          key={p}
                          className="px-1.5 py-0.5 rounded bg-white border border-indigo-100 text-slate-700 font-mono font-semibold"
                        >
                          {p.replace("PART_", "P")}: {bankSummary.byPart[p] ?? 0}
                        </span>
                      ))}
                    </div>
                  )}
                </div>

                {showBankImportPanel && !lockedForEditing && (
                  <div className="rounded-2xl border border-indigo-200 bg-white p-3 max-h-[38vh] overflow-y-auto">
                    <QuestionBankImportWorkflowPanel
                      refreshTrigger={bankImportTick}
                      onNotify={(msg) => setWizardNotice(msg)}
                      onContentChanged={() => {
                        setBankImportTick((n) => n + 1);
                        void loadBankSummary();
                        void loadCandidates();
                      }}
                    />
                  </div>
                )}

                <div className="rounded-2xl border border-slate-200 p-3 space-y-2 bg-slate-50">
                  <div className="flex flex-wrap items-center gap-2">
                    <select
                      value={candPart}
                      onChange={(e) => setCandPart(e.target.value)}
                      aria-label="Lọc Part ứng viên"
                      className="rounded-xl border border-slate-200 bg-white px-2.5 py-1.5 font-semibold"
                    >
                      {TOEIC_PART_ORDER.map((p) => (
                        <option key={p} value={p}>
                          {p.replace("_", " ")} ({countsByPart[p]}/{targetStructure[p]})
                        </option>
                      ))}
                    </select>
                    <select
                      value={candDifficulty}
                      onChange={(e) => {
                        setCandDifficulty(e.target.value);
                        setCandPage(0);
                      }}
                      aria-label="Lọc band điểm"
                      className="rounded-xl border border-slate-200 bg-white px-2.5 py-1.5"
                    >
                      <option value="ALL">Mọi Band điểm</option>
                      {QUESTION_DIFFICULTY_BANDS.map((band) => (
                        <option key={band} value={band}>
                          Band {band}
                        </option>
                      ))}
                    </select>
                    <select
                      value={candSkill}
                      onChange={(e) => {
                        setCandSkill(e.target.value);
                        setCandPage(0);
                      }}
                      aria-label="Lọc kỹ năng"
                      className="rounded-xl border border-slate-200 bg-white px-2.5 py-1.5"
                    >
                      <option value="ALL">Mọi kỹ năng</option>
                      <option value="Listening">Listening</option>
                      <option value="Reading">Reading</option>
                      <option value="Grammar">Grammar</option>
                    </select>
                    <select
                      value={candOrigin}
                      onChange={(e) => {
                        setCandOrigin(e.target.value);
                        setCandPage(0);
                      }}
                      className="rounded-xl border border-slate-200 bg-white px-2.5 py-1.5"
                    >
                      <option value="ALL">Mọi nguồn</option>
                      <option value="READING">Reading</option>
                      <option value="LISTENING">Listening</option>
                      <option value="MOCK_TEST">Đề thi thử</option>
                      <option value="MANUAL">Nhập tay</option>
                    </select>
                    <select
                      value={candUsage}
                      onChange={(e) => {
                        setCandUsage(e.target.value);
                        setCandPage(0);
                      }}
                      className="rounded-xl border border-slate-200 bg-white px-2.5 py-1.5"
                    >
                      <option value="">Tất cả ứng viên</option>
                      <option value="unused">Chưa dùng trong đề nào</option>
                      <option value="used">Đã từng dùng</option>
                    </select>
                    <label className="inline-flex items-center gap-1 px-2 py-1 rounded-xl bg-white border border-slate-200 cursor-pointer">
                      <input
                        type="checkbox"
                        checked={groupByStimulus}
                        onChange={(e) => {
                          setGroupByStimulus(e.target.checked);
                          setCandPage(0);
                        }}
                      />
                      Theo nhóm
                    </label>
                  </div>
                  <div className="flex gap-2">
                    <div className="relative flex-1">
                      <Search className="w-3.5 h-3.5 text-slate-400 absolute left-3 top-2.5" />
                      <input
                        type="text"
                        value={candKeyword}
                        onChange={(e) => {
                          setCandKeyword(e.target.value);
                          setCandPage(0);
                        }}
                        placeholder="Tìm câu hỏi APPROVED..."
                        className="w-full pl-8 pr-3 py-1.5 rounded-xl border border-slate-200 bg-white"
                      />
                    </div>
                    <button
                      type="button"
                      disabled={busy || lockedForEditing}
                      onClick={() => void handleAutoSuggest()}
                      className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl bg-indigo-600 text-white font-semibold hover:bg-indigo-700 disabled:opacity-40 cursor-pointer"
                    >
                      <Sparkles className="w-3.5 h-3.5" /> Gợi ý tự động
                    </button>
                  </div>
                </div>

                {suggestPreview && (
                  <div className="rounded-2xl border border-indigo-200 bg-indigo-50 p-3 space-y-2">
                    <div className="flex items-center justify-between">
                      <strong className="text-indigo-900">
                        Xem trước gợi ý ({suggestPreview.suggestedQuestions.length} câu) — chưa lưu vào đề
                      </strong>
                      <div className="flex gap-2">
                        <button
                          type="button"
                          onClick={applySuggestPreview}
                          className="px-2.5 py-1 rounded-lg bg-indigo-600 text-white font-semibold cursor-pointer"
                        >
                          Chấp nhận gợi ý
                        </button>
                        <button
                          type="button"
                          onClick={() => setSuggestPreview(null)}
                          className="px-2 py-1 rounded-lg text-slate-600 cursor-pointer"
                        >
                          Hủy
                        </button>
                      </div>
                    </div>
                    <div className="grid grid-cols-1 sm:grid-cols-2 gap-1">
                      {suggestPreview.partSummaries.map((ps) => (
                        <div key={ps.part} className="text-[11px] text-indigo-900">
                          <strong>{ps.part}</strong>: +{ps.suggested}/{ps.needed} ({ps.note})
                        </div>
                      ))}
                    </div>
                  </div>
                )}

                {candLoading ? (
                  <div className="py-10 text-center text-slate-500">Đang tải ứng viên APPROVED...</div>
                ) : groupByStimulus ? (
                  <div className="space-y-2">
                    {candGroups.length === 0 ? (
                      <div className="py-8 text-center text-slate-500 border border-slate-200 rounded-2xl">
                        Không có nhóm ứng viên APPROVED nào khớp bộ lọc.
                      </div>
                    ) : (
                      candGroups.map((g) => {
                        const allAdded = g.questions.every((q) => selectedIdSet.has(q.id));
                        return (
                          <div key={g.stimulusId} className="rounded-2xl border border-slate-200 p-3 space-y-1.5">
                            <div className="flex items-center justify-between gap-2">
                              <span className="inline-flex items-center gap-1 font-bold text-slate-900">
                                <Layers className="w-3.5 h-3.5 text-blue-600" />
                                Nhóm #{g.stimulusId} · {g.part} ({g.questionCount} câu)
                              </span>
                              <button
                                type="button"
                                disabled={lockedForEditing || allAdded}
                                onClick={() => addGroup(g)}
                                className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-blue-600 text-white font-semibold disabled:opacity-40 cursor-pointer"
                              >
                                <Plus className="w-3.5 h-3.5" /> {allAdded ? "Đã chọn" : "Thêm cả nhóm"}
                              </button>
                            </div>
                            <p className="text-slate-600 line-clamp-2">
                              {g.passage || g.audioUrl || "(Nhóm media)"}
                            </p>
                          </div>
                        );
                      })
                    )}
                  </div>
                ) : (
                  <div className="space-y-1.5">
                    {candItems.length === 0 ? (
                      <div className="py-8 text-center text-slate-500 border border-slate-200 rounded-2xl">
                        Không có câu hỏi APPROVED nào khớp bộ lọc.
                      </div>
                    ) : (
                      candItems.map((q) => {
                        const added = selectedIdSet.has(q.id);
                        return (
                          <div
                            key={q.id}
                            className="rounded-xl border border-slate-200 p-2.5 flex items-start justify-between gap-2"
                          >
                            <div className="space-y-0.5">
                              <div className="flex flex-wrap items-center gap-1.5">
                                <span className="font-bold">#{q.id}</span>
                                <span className="px-1.5 py-0.5 rounded bg-slate-100 font-semibold">{q.part}</span>
                                {q.difficulty && (
                                  <span className="px-1.5 py-0.5 rounded bg-indigo-50 text-indigo-700 font-semibold">
                                    {q.difficulty}
                                  </span>
                                )}
                                {q.audioUrl && (
                                  <span className="inline-flex items-center gap-0.5 px-1.5 py-0.5 rounded bg-sky-50 text-sky-700 font-semibold">
                                    <Headphones className="w-3 h-3" /> Audio
                                  </span>
                                )}
                                {q.imageUrl && (
                                  <span className="inline-flex items-center gap-0.5 px-1.5 py-0.5 rounded bg-amber-50 text-amber-800 font-semibold">
                                    <ImageIcon className="w-3 h-3" /> Ảnh
                                  </span>
                                )}
                                {q.sourceStatus === "ORPHANED" && (
                                  <span className="px-1.5 py-0.5 rounded bg-orange-100 text-orange-800 font-semibold">
                                    ORPHANED
                                  </span>
                                )}
                                <span className="text-slate-500">Đã dùng: {q.usedInTestsCount}</span>
                              </div>
                              <p className="text-slate-700 line-clamp-2">{q.questionText}</p>
                            </div>
                            <button
                              type="button"
                              disabled={lockedForEditing || added}
                              onClick={() => addQuestion(q)}
                              className="shrink-0 inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-blue-600 text-white font-semibold disabled:opacity-40 cursor-pointer"
                            >
                              <Plus className="w-3.5 h-3.5" /> {added ? "Đã chọn" : "Thêm"}
                            </button>
                          </div>
                        );
                      })
                    )}
                  </div>
                )}

                <div className="flex items-center justify-between text-slate-600">
                  <span>
                    Trang {candPage + 1} / {candTotalPages}
                  </span>
                  <div className="flex gap-2">
                    <button
                      type="button"
                      disabled={candPage <= 0}
                      onClick={() => setCandPage((p) => Math.max(0, p - 1))}
                      className="px-3 py-1 rounded-xl border border-slate-200 disabled:opacity-40 cursor-pointer"
                    >
                      Trước
                    </button>
                    <button
                      type="button"
                      disabled={candPage + 1 >= candTotalPages}
                      onClick={() => setCandPage((p) => p + 1)}
                      className="px-3 py-1 rounded-xl border border-slate-200 disabled:opacity-40 cursor-pointer"
                    >
                      Sau
                    </button>
                  </div>
                </div>
              </div>

              {/* Right: Selected Questions */}
              <div className="lg:col-span-5 rounded-2xl border border-slate-200 p-3 flex flex-col max-h-[62vh]">
                <h3 className="font-bold text-slate-900 mb-2">
                  Danh sách đã chọn ({selectedItems.length}/{totalTarget} câu)
                </h3>
                <div className="flex flex-wrap gap-1 mb-3">
                  {TOEIC_PART_ORDER.map((p) => {
                    const actual = countsByPart[p];
                    const target = targetStructure[p];
                    const ok = actual === target;
                    return (
                      <span
                        key={p}
                        className={`px-2 py-0.5 rounded-full text-[11px] font-semibold ${
                          ok ? "bg-emerald-100 text-emerald-800" : "bg-amber-100 text-amber-800"
                        }`}
                      >
                        {p.replace("PART_", "P")}: {actual}/{target}
                      </span>
                    );
                  })}
                </div>
                <div className="flex-1 overflow-y-auto space-y-1.5 pr-1">
                  {selectedItems.length === 0 ? (
                    <p className="text-slate-500 text-center py-8">Chưa có câu nào được chọn.</p>
                  ) : (
                    selectedItems.map((it, idx) => (
                      <div
                        key={it.questionId}
                        className="rounded-xl border border-slate-200 p-2 flex items-start justify-between gap-2 bg-slate-50/60"
                      >
                        <div className="min-w-0">
                          <div className="flex flex-wrap items-center gap-1">
                            <span className="font-bold text-slate-900">Câu {idx + 1}</span>
                            <span className="text-slate-500">#{it.questionId}</span>
                            <span className="px-1.5 py-0.5 rounded bg-slate-200 font-semibold">{it.part}</span>
                            {it.stimulusId && (
                              <span className="px-1.5 py-0.5 rounded bg-blue-100 text-blue-800">
                                Nhóm #{it.stimulusId}
                              </span>
                            )}
                            {it.hasNewerVersion && !lockedForEditing && (
                              <button
                                type="button"
                                onClick={() => void handleUpgradeVersion(it.questionId)}
                                className="inline-flex items-center gap-0.5 px-1.5 py-0.5 rounded bg-indigo-100 text-indigo-800 font-semibold cursor-pointer"
                              >
                                <GitBranch className="w-3 h-3" /> Lên v{it.latestVersion}
                              </button>
                            )}
                          </div>
                          <p className="text-slate-700 truncate mt-0.5">{it.questionText}</p>
                        </div>
                        {!lockedForEditing && (
                          <div className="flex items-center gap-1 shrink-0">
                            <button
                              type="button"
                              disabled={idx === 0}
                              onClick={() => {
                                setSelectedItems((prev) => moveItemInList(prev, idx, idx - 1));
                                setDirty(true);
                              }}
                              aria-label="Di chuyển lên"
                              className="p-1 rounded hover:bg-slate-200 disabled:opacity-30 cursor-pointer"
                            >
                              <ArrowUp className="w-3.5 h-3.5" />
                            </button>
                            <button
                              type="button"
                              disabled={idx === selectedItems.length - 1}
                              onClick={() => {
                                setSelectedItems((prev) => moveItemInList(prev, idx, idx + 1));
                                setDirty(true);
                              }}
                              aria-label="Di chuyển xuống"
                              className="p-1 rounded hover:bg-slate-200 disabled:opacity-30 cursor-pointer"
                            >
                              <ArrowDown className="w-3.5 h-3.5" />
                            </button>
                            <button
                              type="button"
                              onClick={() => removeQuestion(it.questionId, it.stimulusId)}
                              aria-label="Gỡ câu hỏi"
                              className="p-1 rounded text-rose-600 hover:bg-rose-50 cursor-pointer"
                            >
                              <Trash2 className="w-3.5 h-3.5" />
                            </button>
                          </div>
                        )}
                      </div>
                    ))
                  )}
                </div>
              </div>
            </div>
          ) : step === 3 ? (
            <div className="w-full space-y-4 text-xs">
              <div className="flex items-center justify-between">
                <h3 className="text-sm font-bold text-slate-900">Báo cáo kiểm tra hợp lệ phía máy chủ</h3>
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => void handleValidateStep()}
                  className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl border border-slate-200 font-semibold hover:bg-slate-50 cursor-pointer"
                >
                  <RefreshCw className="w-3.5 h-3.5" /> Kiểm tra lại
                </button>
              </div>

              {validation && (
                <>
                  <div
                    className={`rounded-2xl border p-4 ${
                      validation.canPublish
                        ? "border-emerald-200 bg-emerald-50 text-emerald-900"
                        : "border-rose-200 bg-rose-50 text-rose-900"
                    }`}
                  >
                    <p className="font-bold flex items-center gap-1.5">
                      {validation.canPublish ? (
                        <>
                          <CheckCircle2 className="w-4 h-4" /> Đề đạt điều kiện xuất bản ({validation.totalQuestions}/{validation.expectedTotalQuestions} câu).
                        </>
                      ) : (
                        <>
                          <AlertTriangle className="w-4 h-4" /> Còn {validation.blockingErrors.length} lỗi chặn xuất bản.
                        </>
                      )}
                    </p>
                  </div>

                  {validation.blockingErrors.length > 0 && (
                    <div className="rounded-2xl border border-rose-200 bg-white p-4 space-y-2">
                      <h4 className="font-bold text-rose-800">Lỗi chặn xuất bản</h4>
                      {validation.blockingErrors.map((err, idx) => (
                        <div key={`${err.code}-${idx}`} className="flex items-center justify-between gap-2 text-rose-700">
                          <span>• {err.message}</span>
                          {err.part && (
                            <button
                              type="button"
                              onClick={() => {
                                setCandPart(err.part || "PART_1");
                                setStep(2);
                              }}
                              className="underline font-semibold shrink-0 cursor-pointer"
                            >
                              Tới {err.part}
                            </button>
                          )}
                        </div>
                      ))}
                    </div>
                  )}

                  {validation.warnings.length > 0 && (
                    <div className="rounded-2xl border border-amber-200 bg-amber-50/50 p-4 space-y-1.5">
                      <h4 className="font-bold text-amber-900">Cảnh báo ({validation.warnings.length})</h4>
                      {validation.warnings.map((w, idx) => (
                        <p key={`${w.code}-${idx}`} className="text-amber-800">
                          • {w.message}
                        </p>
                      ))}
                    </div>
                  )}

                  {validation.customStructure && !lockedForEditing && (
                    <label className="flex items-start gap-2 rounded-2xl border border-amber-300 bg-amber-50 p-3 cursor-pointer">
                      <input
                        type="checkbox"
                        checked={confirmCustomStructure}
                        onChange={(e) => setConfirmCustomStructure(e.target.checked)}
                        className="mt-0.5"
                      />
                      <span className="text-amber-900 font-medium">
                        Tôi xác nhận đề này sử dụng cấu trúc tùy biến (khác chuẩn 200 câu) và hiểu rằng thang điểm hiện hành vẫn giả định 100 Listening + 100 Reading.
                      </span>
                    </label>
                  )}
                </>
              )}
            </div>
          ) : (
            <div className="w-full space-y-3 text-xs">
              <div className="rounded-2xl border border-slate-200 bg-slate-50 p-3 flex items-center gap-2 text-slate-700">
                <Eye className="w-4 h-4 text-blue-600" />
                <span>Chế độ xem trước hiển thị đề như học viên thấy trong phòng thi (ẩn đáp án & metadata quản trị).</span>
              </div>
              {selectedItems.map((it, idx) => (
                <div key={it.questionId} className="rounded-2xl border border-slate-200 p-4 space-y-2">
                  <div className="font-bold text-slate-900">
                    Câu {idx + 1} · {it.part.replace("_", " ")}
                  </div>
                  {it.imageUrl && (
                    <img
                      src={it.imageUrl}
                      alt={`Ảnh minh họa câu ${idx + 1}`}
                      className="max-h-56 rounded-xl border border-slate-200 object-contain bg-white"
                    />
                  )}
                  {it.audioUrl && (
                    <audio controls preload="none" src={it.audioUrl} className="w-full h-9" />
                  )}
                  {it.passage && <div className="rounded-xl bg-slate-50 p-3 whitespace-pre-wrap text-slate-700">{it.passage}</div>}
                  <p className="font-medium text-slate-900">{it.questionText}</p>
                  {it.options && it.options.length > 0 && (
                    <div className="grid grid-cols-1 sm:grid-cols-2 gap-1.5">
                      {it.options.map((opt) => (
                        <div key={opt.id} className="rounded-lg border border-slate-200 px-3 py-1.5 text-slate-700">
                          <strong>{opt.id}.</strong> {opt.text}
                        </div>
                      ))}
                    </div>
                  )}
                </div>
              ))}
            </div>
          )}
        </div>

        {/* Footer */}
        <div className="flex flex-wrap items-center justify-between gap-2 border-t border-slate-200 px-6 py-3 bg-slate-50 text-xs">
          <button
            type="button"
            onClick={handleRequestClose}
            className="px-4 py-2 rounded-xl border border-slate-300 bg-white font-semibold text-slate-700 hover:bg-slate-100 cursor-pointer"
          >
            Đóng
          </button>
          <div className="flex items-center gap-2">
            {!lockedForEditing && (
              <>
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => void handleSaveDraft()}
                  className="px-4 py-2 rounded-xl border border-blue-300 bg-white text-blue-700 font-semibold hover:bg-blue-50 disabled:opacity-40 cursor-pointer"
                >
                  {busy ? "Đang lưu..." : "Lưu nháp"}
                </button>
                {step < 3 ? (
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => {
                      if (step === 1) setStep(2);
                      else void handleValidateStep();
                    }}
                    className="px-4 py-2 rounded-xl bg-slate-900 text-white font-semibold hover:bg-slate-800 cursor-pointer"
                  >
                    Tiếp tục
                  </button>
                ) : (
                  <button
                    type="button"
                    disabled={busy || !canPublishComposedTest(validation, confirmCustomStructure)}
                    onClick={() => void handlePublish()}
                    className="px-4 py-2 rounded-xl bg-emerald-600 text-white font-semibold hover:bg-emerald-700 disabled:opacity-40 cursor-pointer"
                  >
                    Xuất bản đề thi
                  </button>
                )}
              </>
            )}
          </div>
        </div>
      </div>
    </div>
  );
};

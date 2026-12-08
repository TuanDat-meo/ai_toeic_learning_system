"use client";

import React, { useCallback, useEffect, useMemo, useState } from "react";
import {
  ArrowDownUp,
  CheckCheck,
  Database,
  FileText,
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
  Maximize2,
  Minimize2,
  Plus,
  RefreshCw,
  Search,
  Sparkles,
  Trash2,
  Upload,
  X,
} from "lucide-react";
import { QUESTION_DIFFICULTY_BANDS } from "@/app/admin/content/questions/types";
import { QuestionBankDetailDrawer } from "@/components/admin/content/questions/QuestionBankDetailDrawer";
import { QuestionBankImportWorkflowPanel } from "@/components/admin/content/questions/QuestionBankImportWorkflowPanel";
import {
  QuestionEditModal,
  type QuestionEditFormPayload,
} from "@/components/admin/content/questions/QuestionEditModal";
import { createQuestionBankQuestion } from "@/lib/api/questionBank";
import {
  bulkApproveQuestions,
  getQuestionBankSummaryV2,
  listFilteredQuestionIdsV2,
  listQuestionBankImportBatches,
  type QuestionBankImportBatchDto,
  type QuestionBankImportReportDto,
  type QuestionBankSummaryDto,
} from "@/lib/api/question-bank-admin";
import {
  autoSuggestComposedQuestions,
  cloneComposedTestToDraft,
  createComposedDraft,
  getComposedTestDetail,
  publishComposedTest,
  searchComposeCandidates,
  unpublishComposedTest,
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
import { extractYearAndTestFromText, normalizeMockMediaUrl } from "@/lib/mockTestImportParser";
import {
  canPublishComposedTest,
  countSelectedQuestionsByPart,
  isCustomStructure,
  MINI_LISTENING_STRUCTURE,
  MINI_READING_STRUCTURE,
  moveItemInList,
  sortComposeItemsByPart,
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
  options?: Array<{ id: string; text: string; isCorrect?: boolean }>;
  correctAnswer?: string;
  transcript?: string | null;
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
  const [candImportBatchId, setCandImportBatchId] = useState<string>("");
  const [groupByStimulus, setGroupByStimulus] = useState<boolean>(false);
  const [candPage, setCandPage] = useState<number>(0);
  const [candTotalPages, setCandTotalPages] = useState<number>(1);
  const [candItems, setCandItems] = useState<CandidateQuestionDto[]>([]);
  const [candGroups, setCandGroups] = useState<CandidateGroupDto[]>([]);
  const [candLoading, setCandLoading] = useState<boolean>(false);
  const [bankSummary, setBankSummary] = useState<QuestionBankSummaryDto | null>(null);
  const [importBatches, setImportBatches] = useState<QuestionBankImportBatchDto[]>([]);
  const [recentCommittedBatch, setRecentCommittedBatch] = useState<{
    batchId: string;
    importedCount: number;
  } | null>(null);
  const [showBankImportPanel, setShowBankImportPanel] = useState<boolean>(false);
  const [bankImportTick, setBankImportTick] = useState<number>(0);
  const [approvingDrafts, setApprovingDrafts] = useState<boolean>(false);
  const [wizardNotice, setWizardNotice] = useState<string | null>(null);

  // Selected list filter & Question Bank Detail / Create integration
  const [selectedPartFilter, setSelectedPartFilter] = useState<string>("ALL");
  const [drawerQuestionId, setDrawerQuestionId] = useState<string | null>(null);
  const [createModalOpen, setCreateModalOpen] = useState<boolean>(false);
  const [creatingQuestion, setCreatingQuestion] = useState<boolean>(false);

  // Student Preview (Step 4) state
  const [previewPartFilter, setPreviewPartFilter] = useState<string>("ALL");
  const [previewAnswers, setPreviewAnswers] = useState<Record<string, string>>({});
  const [previewShowKeys, setPreviewShowKeys] = useState<boolean>(false);
  const [isMaximized, setIsMaximized] = useState<boolean>(false);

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
        correctAnswer: it.correctAnswer,
      })),
    );
    setValidation(detail.validation);
    setDirty(false);
  }, []);

  const loadBankSummary = useCallback(async () => {
    try {
      const [sum, batches] = await Promise.all([
        getQuestionBankSummaryV2(),
        listQuestionBankImportBatches().catch(() => []),
      ]);
      setBankSummary(sum);
      setImportBatches(batches.filter((b) => b.status === "COMMITTED"));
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
    setRecentCommittedBatch(null);
    setCandImportBatchId("");
    setSelectedPartFilter("ALL");
    setPreviewPartFilter("ALL");
    setPreviewAnswers({});
    setPreviewShowKeys(false);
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
  }, [isOpen, initialTestId, collections, hydrateFromDetail, loadBankSummary]);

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
        importBatchId: candImportBatchId || undefined,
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
  }, [candPart, candDifficulty, candSkill, candOrigin, candUsage, candKeyword, candImportBatchId, groupByStimulus, candPage]);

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
  const mediaCtx = useMemo(() => extractYearAndTestFromText(volId, title), [volId, title]);
  const visibleSelectedEntries = useMemo(
    () =>
      selectedItems
        .map((item, globalIndex) => ({ item, globalIndex }))
        .filter(
          ({ item }) =>
            selectedPartFilter === "ALL" ||
            item.part.toUpperCase().replace(" ", "_") === selectedPartFilter,
        ),
    [selectedItems, selectedPartFilter],
  );
  const previewGroups = useMemo(() => {
    const filtered = selectedItems.filter(
      (item) =>
        previewPartFilter === "ALL" ||
        item.part.toUpperCase().replace(" ", "_") === previewPartFilter,
    );
    const groups: Array<{
      key: string;
      stimulusId: string | null;
      part: string;
      passage: string | null;
      audioUrl: string | null;
      imageUrl: string | null;
      items: Array<SelectedComposeItem & { displayNumber: number }>;
    }> = [];
    const globalNumById = new Map<string, number>();
    selectedItems.forEach((item, idx) => globalNumById.set(item.questionId, idx + 1));

    for (const item of filtered) {
      const num = globalNumById.get(item.questionId) ?? 1;
      const last = groups[groups.length - 1];
      if (item.stimulusId && last && last.stimulusId === item.stimulusId) {
        last.items.push({ ...item, displayNumber: num });
        if (!last.passage && item.passage) last.passage = item.passage;
        if (!last.audioUrl && item.audioUrl) last.audioUrl = item.audioUrl;
        if (!last.imageUrl && item.imageUrl) last.imageUrl = item.imageUrl;
      } else {
        groups.push({
          key: item.stimulusId ? `stim-${item.stimulusId}-${num}` : `q-${item.questionId}`,
          stimulusId: item.stimulusId,
          part: item.part,
          passage: item.passage,
          audioUrl: item.audioUrl,
          imageUrl: item.imageUrl,
          items: [{ ...item, displayNumber: num }],
        });
      }
    }
    return groups;
  }, [selectedItems, previewPartFilter]);

  if (!isOpen) return null;

  const toSelectedComposeItem = (q: CandidateQuestionDto): SelectedComposeItem => ({
    questionId: q.id,
    part: q.part,
    questionText: q.questionText,
    passage: q.passage,
    audioUrl: q.audioUrl,
    imageUrl: q.imageUrl,
    stimulusId: q.stimulusId,
    sourceStatus: q.sourceStatus,
    options: q.options,
    correctAnswer: q.correctAnswer,
    transcript: q.transcript ?? null,
  });

  const handleRequestClose = () => {
    if (dirty && !window.confirm("Bạn có thay đổi chưa lưu. Bạn chắc chắn muốn thoát?")) {
      return;
    }
    onClose();
  };

  const handleStepNavigation = (targetStep: WizardStep) => {
    if (targetStep === 1) {
      setStep(1);
      return;
    }
    if (step === 1 && !title.trim()) {
      setError("Vui lòng nhập tên đề thi trước khi chuyển sang bước tiếp theo.");
      return;
    }
    if (targetStep === 3) {
      void handleValidateStep();
      return;
    }
    setError(null);
    setStep(targetStep);
  };

  const addQuestion = (q: CandidateQuestionDto) => {
    if (lockedForEditing || selectedIdSet.has(q.id)) return;
    setSelectedItems((prev) => [...prev, toSelectedComposeItem(q)]);
    setDirty(true);
  };

  const addGroup = (g: CandidateGroupDto) => {
    if (lockedForEditing) return;
    const toAdd = g.questions.filter((q) => !selectedIdSet.has(q.id));
    if (toAdd.length === 0) return;
    setSelectedItems((prev) => [...prev, ...toAdd.map(toSelectedComposeItem)]);
    setDirty(true);
  };

  const handleAddVisiblePage = () => {
    if (lockedForEditing) return;
    const incoming: CandidateQuestionDto[] = [];
    if (groupByStimulus) {
      for (const g of candGroups) {
        for (const q of g.questions) {
          if (!selectedIdSet.has(q.id)) incoming.push(q);
        }
      }
    } else {
      for (const q of candItems) {
        if (!selectedIdSet.has(q.id)) incoming.push(q);
      }
    }
    if (incoming.length === 0) {
      setWizardNotice("Tất cả câu ở trang hiện tại đã có trong danh sách đề.");
      return;
    }
    setSelectedItems((prev) => sortComposeItemsByPart([...prev, ...incoming.map(toSelectedComposeItem)]));
    setDirty(true);
    setWizardNotice(`Đã thêm ${incoming.length} câu từ trang hiện tại và sắp xếp theo chuẩn Part 1 → 7.`);
  };

  const handleSortSelectedByPart = () => {
    if (lockedForEditing || selectedItems.length === 0) return;
    setSelectedItems((prev) => sortComposeItemsByPart(prev));
    setDirty(true);
    setWizardNotice("Đã sắp xếp danh sách câu hỏi chuẩn Part 1 → Part 7 (giữ liền nhóm stimulus).");
  };

  const handleRemoveSelectedPart = () => {
    if (lockedForEditing || selectedPartFilter === "ALL") return;
    setSelectedItems((prev) =>
      prev.filter((item) => item.part.toUpperCase().replace(" ", "_") !== selectedPartFilter),
    );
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

  const handleSaveDraft = async (
    overrideItems?: SelectedComposeItem[],
  ): Promise<ComposedTestDetailDto | null> => {
    if (!title.trim()) {
      setError("Vui lòng nhập tên đề thi trước khi lưu.");
      return null;
    }
    try {
      setBusy(true);
      setError(null);
      const sourceItems = overrideItems ?? selectedItems;
      const entries = sourceItems.map((it) => ({ questionId: Number(it.questionId) }));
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

  const handleValidateStep = async (overrideItems?: SelectedComposeItem[]) => {
    let activeId = testId;
    if (!activeId || dirty || overrideItems) {
      const saved = await handleSaveDraft(overrideItems);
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
      onSaved("Đã xuất bản đề thi thành công! Học viên có thể làm bài ngay.");
    } catch (err) {
      setError(normalizeAdminApiError(err).message);
    } finally {
      setBusy(false);
    }
  };

  const handleUnpublish = async () => {
    if (!testId || status !== "PUBLISHED") return;
    if (!window.confirm("Đưa đề thi về bản nháp (DRAFT)? Học viên sẽ tạm ẩn đề này.")) return;
    try {
      setBusy(true);
      setError(null);
      const updated = await unpublishComposedTest(testId, expectedVersion);
      hydrateFromDetail(updated);
      onSaved("Đã đưa đề thi về trạng thái Bản nháp (DRAFT).");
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

  const handleUpgradeAllOutdated = async () => {
    if (!testId || lockedForEditing) return;
    const outdatedIds = selectedItems.filter((i) => i.hasNewerVersion).map((i) => i.questionId);
    if (outdatedIds.length === 0) return;
    try {
      setBusy(true);
      let currentDetail: ComposedTestDetailDto | null = null;
      let curVersion = expectedVersion;
      for (const qId of outdatedIds) {
        currentDetail = await upgradeComposedQuestionVersion(testId, qId, curVersion);
        curVersion = currentDetail.test.version;
      }
      if (currentDetail) {
        hydrateFromDetail(currentDetail);
        onSaved(`Đã nâng cấp ${outdatedIds.length} câu lên phiên bản Ngân hàng mới nhất.`);
      }
    } catch (err) {
      setError(normalizeAdminApiError(err).message);
    } finally {
      setBusy(false);
    }
  };

  const handleQuickApprovePendingDrafts = async (batchId?: string) => {
    if (approvingDrafts || lockedForEditing) return;
    setApprovingDrafts(true);
    setError(null);
    try {
      const matched = await listFilteredQuestionIdsV2({
        approvalStatus: "DRAFT",
        ...(batchId ? { sourceId: `IMPORT-${batchId}` } : {}),
      });
      if (matched.ids.length === 0) {
        setWizardNotice(
          batchId
            ? "Lô import này không còn câu DRAFT nào cần duyệt."
            : "Không còn câu hỏi Nháp (DRAFT) nào cần duyệt trong Ngân hàng.",
        );
        await loadBankSummary();
        return;
      }
      const res = await bulkApproveQuestions(matched.ids);
      setWizardNotice(
        `Đã duyệt nhanh ${res.successCount}/${matched.ids.length} câu hỏi sang APPROVED để ghép đề ngay!`,
      );
      await Promise.all([loadBankSummary(), loadCandidates()]);
    } catch (err) {
      setError(normalizeAdminApiError(err).message);
    } finally {
      setApprovingDrafts(false);
    }
  };

  const handlePullBatchIntoTest = async (batchId: string) => {
    if (lockedForEditing || approvingDrafts) return;
    setApprovingDrafts(true);
    setError(null);
    try {
      const draftIds = await listFilteredQuestionIdsV2({
        approvalStatus: "DRAFT",
        sourceId: `IMPORT-${batchId}`,
      });
      if (draftIds.ids.length > 0) {
        await bulkApproveQuestions(draftIds.ids);
      }

      const collected: CandidateQuestionDto[] = [];
      let pageIdx = 0;
      let totalP = 1;
      do {
        const res = await searchComposeCandidates({
          part: "ALL",
          importBatchId: batchId,
          groupByStimulus: false,
          page: pageIdx,
          size: 100,
        });
        collected.push(...res.items);
        totalP = res.totalPages;
        pageIdx += 1;
      } while (pageIdx < totalP && pageIdx < 10);

      const newItems = collected.filter((q) => !selectedIdSet.has(q.id));
      if (newItems.length > 0) {
        setSelectedItems((prev) =>
          sortComposeItemsByPart([...prev, ...newItems.map(toSelectedComposeItem)]),
        );
        setDirty(true);
      }
      setCandOrigin("IMPORT_FILE");
      setCandImportBatchId(batchId);
      setCandPage(0);
      setWizardNotice(
        `Đã duyệt & nạp ${newItems.length} câu từ lô import vào đề (tổng ${collected.length} câu hợp lệ trong lô).`,
      );
      await Promise.all([loadBankSummary(), loadCandidates()]);
    } catch (err) {
      setError(normalizeAdminApiError(err).message);
    } finally {
      setApprovingDrafts(false);
    }
  };

  const handleCreateBankQuestion = async (formData: QuestionEditFormPayload) => {
    setCreatingQuestion(true);
    setError(null);
    try {
      const options = [
        { id: "A", text: formData.optA, isCorrect: formData.correctAnswer === "A" },
        { id: "B", text: formData.optB, isCorrect: formData.correctAnswer === "B" },
        { id: "C", text: formData.optC, isCorrect: formData.correctAnswer === "C" },
        ...(formData.part === "Part 2" && !formData.optD.trim()
          ? []
          : [{ id: "D", text: formData.optD, isCorrect: formData.correctAnswer === "D" }]),
      ];
      const created = await createQuestionBankQuestion({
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
      });

      const approveRes = await bulkApproveQuestions([created.id]);
      if (approveRes.successCount > 0) {
        const normalizedPart = created.part.toUpperCase().replace(" ", "_");
        setSelectedItems((prev) =>
          sortComposeItemsByPart([
            ...prev,
            {
              questionId: created.id,
              part: normalizedPart,
              questionText: created.questionText,
              passage: created.passage ?? null,
              audioUrl: created.audioUrl ?? null,
              imageUrl: created.imageUrl ?? null,
              stimulusId: created.stimulusId ?? null,
              sourceStatus: "ACTIVE",
              options: created.options,
              correctAnswer: created.correctAnswer,
              transcript: created.transcript ?? null,
            },
          ]),
        );
        setDirty(true);
        setWizardNotice(`Đã tạo, duyệt APPROVED câu #${created.id} và tự động thêm vào đề!`);
      } else {
        setWizardNotice(
          `Đã tạo câu Nháp #${created.id}. Hãy kiểm tra điều kiện duyệt trong Chi tiết trước khi ghép đề.`,
        );
      }
      setCreateModalOpen(false);
      await Promise.all([loadBankSummary(), loadCandidates()]);
    } catch (err) {
      setError(normalizeAdminApiError(err).message);
    } finally {
      setCreatingQuestion(false);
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
    setSelectedItems((prev) =>
      sortComposeItemsByPart([...prev, ...toAdd.map(toSelectedComposeItem)]),
    );
    setSuggestPreview(null);
    setDirty(true);
  };

  return (
    <>
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/55 backdrop-blur-sm p-1.5 sm:p-3 lg:p-4"
      role="dialog"
      aria-modal="true"
      aria-label="Trình soạn đề thi thử từ Ngân hàng câu hỏi"
    >
      <div
        className={`flex flex-col overflow-hidden bg-white shadow-2xl border border-slate-200 transition-all duration-200 ${
          isMaximized
            ? "fixed inset-0 w-screen h-screen max-w-none max-h-none rounded-none z-50"
            : "w-full max-w-[98vw] xl:max-w-[96vw] 2xl:max-w-[1800px] h-[96vh] sm:h-[94vh] rounded-2xl sm:rounded-3xl"
        }`}
      >
        {/* Top bar */}
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-200 px-4 sm:px-6 py-3 sm:py-4 bg-slate-50 shrink-0">
          <div className="min-w-0 flex-1">
            <div className="flex flex-wrap items-center gap-2">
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
              Liên kết trực tiếp Ngân hàng câu hỏi đã duyệt (APPROVED) · Kế thừa Import V2 (Dry-run → Commit → Rollback), kiểm duyệt chi tiết &amp; tách nguyên nhóm Listening/Reading cho học viên thi ngay.
            </p>
          </div>
            <div className="flex items-center gap-1.5 shrink-0">
              {status === "PUBLISHED" && testId && (
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => void handleUnpublish()}
                  className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl border border-amber-300 bg-amber-50 text-amber-800 text-xs font-semibold hover:bg-amber-100 cursor-pointer"
                >
                  Đưa về bản nháp
                </button>
              )}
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
                onClick={() => setIsMaximized((prev) => !prev)}
                aria-label={isMaximized ? "Thu nhỏ cửa sổ" : "Phóng to toàn màn hình"}
                title={isMaximized ? "Thu nhỏ cửa sổ" : "Phóng to toàn màn hình"}
                className="p-2 rounded-xl hover:bg-slate-200 text-slate-600 cursor-pointer"
              >
                {isMaximized ? <Minimize2 className="w-5 h-5" /> : <Maximize2 className="w-5 h-5" />}
              </button>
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
          <div className="flex flex-wrap items-center gap-2 border-b border-slate-200 px-4 sm:px-6 py-2.5 text-xs font-semibold bg-white shrink-0">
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
              onClick={() => handleStepNavigation(s.key)}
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
        <div className="flex-1 min-w-0 overflow-y-auto overflow-x-hidden p-4 sm:p-6">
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
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h3 className="font-bold text-slate-900">
                    Cấu trúc số câu theo Part (Tổng: {totalTarget} câu · Nghe{" "}
                    {targetStructure.PART_1 + targetStructure.PART_2 + targetStructure.PART_3 + targetStructure.PART_4}{" "}
                    · Đọc {targetStructure.PART_5 + targetStructure.PART_6 + targetStructure.PART_7})
                  </h3>
                  <div className="flex flex-wrap items-center gap-2">
                    <button
                      type="button"
                      disabled={lockedForEditing}
                      onClick={() => {
                        setTargetStructure({ ...STANDARD_TOEIC_STRUCTURE });
                        setDurationMinutes(120);
                        setDirty(true);
                      }}
                      className="px-2.5 py-1 rounded-lg bg-blue-50 text-blue-700 font-semibold hover:bg-blue-100 cursor-pointer disabled:opacity-40"
                    >
                      Chuẩn 200 câu
                    </button>
                    <button
                      type="button"
                      disabled={lockedForEditing}
                      onClick={() => {
                        setTargetStructure({ ...MINI_LISTENING_STRUCTURE });
                        setDurationMinutes(45);
                        setDirty(true);
                      }}
                      className="px-2.5 py-1 rounded-lg bg-sky-50 text-sky-700 font-semibold hover:bg-sky-100 cursor-pointer disabled:opacity-40"
                    >
                      Listening 100 câu
                    </button>
                    <button
                      type="button"
                      disabled={lockedForEditing}
                      onClick={() => {
                        setTargetStructure({ ...MINI_READING_STRUCTURE });
                        setDurationMinutes(75);
                        setDirty(true);
                      }}
                      className="px-2.5 py-1 rounded-lg bg-emerald-50 text-emerald-700 font-semibold hover:bg-emerald-100 cursor-pointer disabled:opacity-40"
                    >
                      Reading 100 câu
                    </button>
                  </div>
                </div>
                <div className="grid grid-cols-2 sm:grid-cols-4 lg:grid-cols-7 gap-2.5">
                  {TOEIC_PART_ORDER.map((p) => {
                    const bankAvail = bankSummary?.byPart?.[p];
                    const insufficient = typeof bankAvail === "number" && bankAvail < targetStructure[p];
                    return (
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
                        {typeof bankAvail === "number" && (
                          <span
                            className={`mt-0.5 block text-[10px] font-semibold ${
                              insufficient ? "text-amber-700" : "text-emerald-700"
                            }`}
                          >
                            Kho: {bankAvail} câu
                          </span>
                        )}
                      </label>
                    );
                  })}
                </div>
                {bankSummary && (
                  <div className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-indigo-200 bg-indigo-50/70 px-3 py-2 text-[11px] text-indigo-900">
                    <span>
                      <strong>Ngân hàng câu hỏi hiện có:</strong> {bankSummary.approvedCount} câu đã duyệt (APPROVED) ·{" "}
                      {bankSummary.draftPendingCount} câu chờ duyệt (DRAFT)
                    </span>
                    <button
                      type="button"
                      onClick={() => handleStepNavigation(2)}
                      className="font-bold text-indigo-700 hover:underline cursor-pointer"
                    >
                      Sang Bước 2 Import / Chọn câu →
                    </button>
                  </div>
                )}
                {isCustomStructure(targetStructure) && (
                  <p className="text-amber-800 font-medium flex items-center gap-1.5">
                    <AlertTriangle className="w-4 h-4 shrink-0" />
                    Cấu trúc tùy biến: thang điểm quy đổi hiện hành vẫn giả định 100 Listening + 100 Reading (cần xác nhận khi xuất bản).
                  </p>
                )}
              </div>
            </div>
          ) : step === 2 ? (
            <div className="grid grid-cols-1 lg:grid-cols-12 gap-4 xl:gap-6 text-xs">
              {/* Left: Candidate Pool */}
              <div className="lg:col-span-7 xl:col-span-8 space-y-3 min-w-0">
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
                          onClick={() => setCreateModalOpen(true)}
                          className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-indigo-600 hover:bg-indigo-700 text-white text-[11px] font-bold cursor-pointer"
                        >
                          <Plus className="w-3.5 h-3.5" /> Tạo câu mới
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
                  {recentCommittedBatch && !lockedForEditing && (
                    <div className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-emerald-200 bg-emerald-50 px-3 py-2 text-[11px] text-emerald-900">
                      <span>
                        <strong>Lô vừa Import ({recentCommittedBatch.batchId.slice(0, 8)}…):</strong>{" "}
                        {recentCommittedBatch.importedCount} câu mới (ở trạng thái DRAFT).
                      </span>
                      <div className="flex flex-wrap items-center gap-1.5">
                        <button
                          type="button"
                          disabled={approvingDrafts}
                          onClick={() => void handleQuickApprovePendingDrafts(recentCommittedBatch.batchId)}
                          className="px-2.5 py-1 rounded-lg bg-white border border-emerald-300 text-emerald-800 font-bold hover:bg-emerald-100 cursor-pointer"
                        >
                          Duyệt riêng lô này
                        </button>
                        <button
                          type="button"
                          disabled={approvingDrafts}
                          onClick={() => void handlePullBatchIntoTest(recentCommittedBatch.batchId)}
                          className="px-2.5 py-1 rounded-lg bg-emerald-600 text-white font-bold hover:bg-emerald-700 cursor-pointer"
                        >
                          Duyệt &amp; Nạp thẳng vào đề
                        </button>
                      </div>
                    </div>
                  )}
                </div>

                {showBankImportPanel && !lockedForEditing && (
                  <div className="rounded-2xl border border-indigo-200 bg-white p-3 max-h-[45vh] xl:max-h-[50vh] overflow-y-auto">
                    <QuestionBankImportWorkflowPanel
                      refreshTrigger={bankImportTick}
                      onNotify={(msg) => setWizardNotice(msg)}
                      onContentChanged={() => {
                        setBankImportTick((n) => n + 1);
                        void loadBankSummary();
                        void loadCandidates();
                      }}
                      onBatchCommitted={(report: QuestionBankImportReportDto) => {
                        setRecentCommittedBatch({
                          batchId: report.batchId,
                          importedCount: report.importedCount,
                        });
                      }}
                    />
                  </div>
                )}

                <div className="rounded-2xl border border-slate-200 p-3 space-y-2 bg-slate-50">
                  <div className="flex flex-wrap items-center gap-2">
                    <select
                      value={candPart}
                      onChange={(e) => {
                        setCandPart(e.target.value);
                        setCandPage(0);
                      }}
                      aria-label="Lọc Part ứng viên"
                      className="rounded-xl border border-slate-200 bg-white px-2.5 py-1.5 font-semibold"
                    >
                      <option value="ALL">Tất cả Part ({selectedItems.length}/{totalTarget})</option>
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
                      <option value="IMPORT_FILE">Import V2 (File)</option>
                      <option value="MOCK_TEST">Đề thi thử</option>
                      <option value="READING">Reading</option>
                      <option value="LISTENING">Listening</option>
                      <option value="MANUAL">Nhập tay</option>
                    </select>
                    {importBatches.length > 0 && (
                      <select
                        value={candImportBatchId}
                        onChange={(e) => {
                          setCandImportBatchId(e.target.value);
                          setCandPage(0);
                        }}
                        aria-label="Lọc theo lô Import V2"
                        className="rounded-xl border border-slate-200 bg-white px-2.5 py-1.5 max-w-full sm:max-w-[260px]"
                      >
                        <option value="">Tất cả lô Import</option>
                        {importBatches.map((b) => (
                          <option key={b.id} value={b.id}>
                            Lô: {b.fileName} ({b.createdCount} câu)
                          </option>
                        ))}
                      </select>
                    )}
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
                  <div className="flex flex-wrap gap-2">
                    <div className="relative flex-1 min-w-[180px]">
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
                    {!lockedForEditing && (candItems.length > 0 || candGroups.length > 0) && (
                      <button
                        type="button"
                        onClick={handleAddVisiblePage}
                        className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl border border-blue-300 bg-blue-50 text-blue-800 font-semibold hover:bg-blue-100 cursor-pointer"
                      >
                        <Plus className="w-3.5 h-3.5" /> Thêm trang này
                      </button>
                    )}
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
                  <div className={`space-y-2 overflow-y-auto pr-1 ${isMaximized ? "max-h-[66vh]" : "max-h-[55vh] lg:max-h-[60vh]"}`}>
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
                  <div className={`space-y-1.5 overflow-y-auto pr-1 ${isMaximized ? "max-h-[66vh]" : "max-h-[55vh] lg:max-h-[60vh]"}`}>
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
                              <div className="space-y-0.5 min-w-0">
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
                                  {q.options && q.options.length > 0 && (
                                    <span className="text-emerald-700 font-semibold">
                                      · Đáp án {q.correctAnswer} ({q.options.length} lựa chọn)
                                    </span>
                                  )}
                                </div>
                                <p className="text-slate-700 line-clamp-2">{q.questionText}</p>
                              </div>
                              <div className="shrink-0 flex items-center gap-1.5">
                                <button
                                  type="button"
                                  onClick={() => setDrawerQuestionId(q.id)}
                                  aria-label={`Xem chi tiết câu ${q.id}`}
                                  className="inline-flex items-center gap-1 px-2 py-1 rounded-lg border border-slate-200 text-slate-700 hover:bg-slate-100 font-semibold cursor-pointer"
                                >
                                  <Eye className="w-3.5 h-3.5" />
                                </button>
                                <button
                                  type="button"
                                  disabled={lockedForEditing || added}
                                  onClick={() => addQuestion(q)}
                                  className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-blue-600 text-white font-semibold disabled:opacity-40 cursor-pointer"
                                >
                                  <Plus className="w-3.5 h-3.5" /> {added ? "Đã chọn" : "Thêm"}
                                </button>
                              </div>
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
                <div className={`lg:col-span-5 xl:col-span-4 rounded-2xl border border-slate-200 p-3 sm:p-4 flex flex-col min-w-0 ${isMaximized ? "max-h-[68vh] lg:max-h-[78vh]" : "max-h-[60vh] lg:max-h-[72vh]"}`}>
                  <div className="flex flex-wrap items-center justify-between gap-2 mb-2">
                    <h3 className="font-bold text-slate-900">
                      Danh sách đã chọn ({selectedItems.length}/{totalTarget} câu)
                    </h3>
                    {!lockedForEditing && selectedItems.length > 0 && (
                      <div className="flex flex-wrap items-center gap-1">
                        <button
                          type="button"
                          onClick={handleSortSelectedByPart}
                          className="inline-flex items-center gap-1 px-2 py-1 rounded-lg border border-indigo-200 bg-indigo-50 text-indigo-800 font-semibold hover:bg-indigo-100 cursor-pointer"
                        >
                          <ArrowDownUp className="w-3 h-3" /> Sắp xếp P1→P7
                        </button>
                        {selectedPartFilter !== "ALL" && (
                          <button
                            type="button"
                            onClick={handleRemoveSelectedPart}
                            className="px-2 py-1 rounded-lg border border-rose-200 bg-rose-50 text-rose-700 font-semibold hover:bg-rose-100 cursor-pointer"
                          >
                            Gỡ {selectedPartFilter.replace("_", " ")}
                          </button>
                        )}
                      </div>
                    )}
                  </div>
                  <div className="flex flex-wrap gap-1 mb-2.5">
                    <button
                      type="button"
                      onClick={() => setSelectedPartFilter("ALL")}
                      className={`px-2 py-0.5 rounded-full text-[11px] font-semibold cursor-pointer ${
                        selectedPartFilter === "ALL"
                          ? "bg-slate-900 text-white"
                          : "bg-slate-100 text-slate-700 hover:bg-slate-200"
                      }`}
                    >
                      Tất cả ({selectedItems.length})
                    </button>
                    {TOEIC_PART_ORDER.map((p) => {
                      const actual = countsByPart[p];
                      const target = targetStructure[p];
                      const ok = actual === target;
                      const activeFilter = selectedPartFilter === p;
                      return (
                        <button
                          type="button"
                          key={p}
                          onClick={() => setSelectedPartFilter(activeFilter ? "ALL" : p)}
                          className={`px-2 py-0.5 rounded-full text-[11px] font-semibold cursor-pointer ${
                            activeFilter
                              ? "ring-2 ring-slate-900 "
                              : ""
                          }${ok ? "bg-emerald-100 text-emerald-800" : "bg-amber-100 text-amber-800"}`}
                        >
                          {p.replace("PART_", "P")}: {actual}/{target}
                        </button>
                      );
                    })}
                  </div>
                  <div className="flex-1 overflow-y-auto space-y-1.5 pr-1">
                    {visibleSelectedEntries.length === 0 ? (
                      <p className="text-slate-500 text-center py-8">
                        {selectedItems.length === 0
                          ? "Chưa có câu nào được chọn."
                          : "Không có câu nào trong Part đang lọc."}
                      </p>
                    ) : (
                      visibleSelectedEntries.map(({ item: it, globalIndex: idx }) => (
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
                          <div className="flex items-center gap-1 shrink-0">
                            <button
                              type="button"
                              onClick={() => setDrawerQuestionId(it.questionId)}
                              aria-label="Xem chi tiết câu hỏi"
                              className="p-1 rounded text-slate-600 hover:bg-slate-200 cursor-pointer"
                            >
                              <Eye className="w-3.5 h-3.5" />
                            </button>
                            {!lockedForEditing && (
                              <>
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
                              </>
                            )}
                          </div>
                        </div>
                      ))
                    )}
                  </div>
                </div>
              </div>
          ) : step === 3 ? (
            <div className="w-full space-y-4 text-xs">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h3 className="text-sm font-bold text-slate-900">Báo cáo kiểm tra hợp lệ phía máy chủ</h3>
                <div className="flex flex-wrap items-center gap-2">
                  {validation?.blockingErrors.some((e) => e.code === "SPLIT_STIMULUS_GROUP") && !lockedForEditing && (
                    <button
                      type="button"
                      disabled={busy}
                      onClick={() => {
                        const sorted = sortComposeItemsByPart(selectedItems);
                        setSelectedItems(sorted);
                        void handleValidateStep(sorted);
                      }}
                      className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl bg-indigo-600 text-white font-semibold hover:bg-indigo-700 cursor-pointer"
                    >
                      <ArrowDownUp className="w-3.5 h-3.5" /> Tự sắp xếp Part 1→7 &amp; kiểm tra lại
                    </button>
                  )}
                  {validation?.warnings.some((w) => w.code === "NEWER_VERSION_AVAILABLE") && !lockedForEditing && (
                    <button
                      type="button"
                      disabled={busy}
                      onClick={() => void handleUpgradeAllOutdated()}
                      className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl bg-amber-600 text-white font-semibold hover:bg-amber-700 cursor-pointer"
                    >
                      <GitBranch className="w-3.5 h-3.5" /> Nâng cấp tất cả lên bản mới nhất
                    </button>
                  )}
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => void handleValidateStep()}
                    className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl border border-slate-200 font-semibold hover:bg-slate-50 cursor-pointer"
                  >
                    <RefreshCw className="w-3.5 h-3.5" /> Kiểm tra lại
                  </button>
                </div>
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
                    <div className="mt-2 flex flex-wrap gap-1.5 text-[11px]">
                      {TOEIC_PART_ORDER.map((p) => (
                        <span
                          key={p}
                          className="px-2 py-0.5 rounded-full bg-white/80 border border-slate-200 font-semibold text-slate-800"
                        >
                          {p.replace("PART_", "P")}: {validation.countsByPart?.[p] ?? 0}/{validation.targetByPart?.[p] ?? 0}
                        </span>
                      ))}
                    </div>
                  </div>

                  {validation.blockingErrors.length > 0 && (
                    <div className="rounded-2xl border border-rose-200 bg-white p-4 space-y-2">
                      <h4 className="font-bold text-rose-800">Lỗi chặn xuất bản</h4>
                      {validation.blockingErrors.map((err, idx) => (
                        <div key={`${err.code}-${idx}`} className="flex items-center justify-between gap-2 text-rose-700">
                          <span>• {err.message}</span>
                          <div className="flex items-center gap-2 shrink-0">
                            {err.questionId && (
                              <button
                                type="button"
                                onClick={() => setDrawerQuestionId(err.questionId)}
                                className="inline-flex items-center gap-1 px-2 py-0.5 rounded border border-rose-200 hover:bg-rose-50 font-semibold cursor-pointer"
                              >
                                <Eye className="w-3 h-3" /> Chi tiết #{err.questionId}
                              </button>
                            )}
                            {err.part && (
                              <button
                                type="button"
                                onClick={() => {
                                  setCandPart(err.part || "PART_1");
                                  setStep(2);
                                }}
                                className="underline font-semibold cursor-pointer"
                              >
                                Tới {err.part}
                              </button>
                            )}
                          </div>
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
            <div className="w-full space-y-4 text-xs">
              <div className="rounded-2xl border border-slate-200 bg-slate-50 p-3 flex flex-wrap items-center justify-between gap-2 text-slate-700">
                <div className="flex items-center gap-2">
                  <Eye className="w-4 h-4 text-blue-600" />
                  <span>
                    Chế độ xem trước phòng thi học viên ({selectedItems.length} câu · tự động gom nhóm Listening/Reading &amp; media chuẩn).
                  </span>
                </div>
                <div className="flex flex-wrap items-center gap-2">
                  <label className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg bg-white border border-slate-200 cursor-pointer font-semibold">
                    <input
                      type="checkbox"
                      checked={previewShowKeys}
                      onChange={(e) => setPreviewShowKeys(e.target.checked)}
                    />
                    Hiện đáp án kiểm tra
                  </label>
                  {Object.keys(previewAnswers).length > 0 && (
                    <button
                      type="button"
                      onClick={() => setPreviewAnswers({})}
                      className="px-2.5 py-1 rounded-lg border border-slate-200 bg-white hover:bg-slate-100 font-semibold cursor-pointer"
                    >
                      Xóa lựa chọn thử
                    </button>
                  )}
                </div>
              </div>

              <div className="flex flex-wrap gap-1.5">
                <button
                  type="button"
                  onClick={() => setPreviewPartFilter("ALL")}
                  className={`px-3 py-1 rounded-full font-semibold cursor-pointer ${
                    previewPartFilter === "ALL"
                      ? "bg-slate-900 text-white"
                      : "bg-slate-100 text-slate-700 hover:bg-slate-200"
                  }`}
                >
                  Tất cả ({selectedItems.length})
                </button>
                {TOEIC_PART_ORDER.filter((p) => countsByPart[p] > 0).map((p) => (
                  <button
                    type="button"
                    key={p}
                    onClick={() => setPreviewPartFilter(p)}
                    className={`px-3 py-1 rounded-full font-semibold cursor-pointer ${
                      previewPartFilter === p
                        ? "bg-blue-600 text-white"
                        : "bg-slate-100 text-slate-700 hover:bg-slate-200"
                    }`}
                  >
                    {p.replace("_", " ")} ({countsByPart[p]})
                  </button>
                ))}
              </div>

              {previewGroups.length === 0 ? (
                <div className="rounded-2xl border border-dashed border-slate-300 py-12 text-center text-slate-500">
                  Chưa có câu hỏi nào ở Bước 2 để xem trước. Hãy chọn câu hỏi hoặc chạy Import/Gợi ý tự động.
                </div>
              ) : (
                previewGroups.map((group) => {
                  const firstItem = group.items[0];
                  const lastItem = group.items[group.items.length - 1];
                  const normImage = group.imageUrl
                    ? normalizeMockMediaUrl(group.imageUrl, mediaCtx) || group.imageUrl
                    : null;
                  const normAudio = group.audioUrl
                    ? normalizeMockMediaUrl(group.audioUrl, mediaCtx) || group.audioUrl
                    : null;
                  return (
                    <div key={group.key} className="rounded-2xl border border-slate-200 bg-white p-4 space-y-3">
                      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-100 pb-2">
                        <span className="font-bold text-slate-900">
                          {group.items.length > 1
                            ? `Câu ${firstItem.displayNumber} – ${lastItem.displayNumber}`
                            : `Câu ${firstItem.displayNumber}`}{" "}
                          · {group.part.replace("_", " ")}
                        </span>
                        {group.stimulusId && (
                          <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full bg-blue-50 text-blue-700 text-[11px] font-semibold">
                            <FileText className="w-3 h-3" /> Nhóm ngữ liệu #{group.stimulusId} ({group.items.length} câu)
                          </span>
                        )}
                      </div>

                      {normImage && (
                        <img
                          src={normImage}
                          alt={`Ảnh minh họa câu ${firstItem.displayNumber}`}
                          className="max-h-60 sm:max-h-72 rounded-xl border border-slate-200 object-contain bg-white"
                        />
                      )}
                      {normAudio && (
                        <audio controls preload="none" src={normAudio} className="w-full h-9" />
                      )}
                      {group.passage && (
                        <div className="rounded-xl bg-slate-50 border border-slate-200 p-3.5 whitespace-pre-wrap leading-relaxed text-slate-800">
                          {group.passage}
                        </div>
                      )}

                      <div className="space-y-3">
                        {group.items.map((it) => {
                          const picked = previewAnswers[it.questionId];
                          return (
                            <div key={it.questionId} className="rounded-xl border border-slate-100 bg-slate-50/40 p-3 space-y-2">
                              <p className="font-semibold text-slate-900">
                                {group.items.length > 1 ? `Câu ${it.displayNumber}: ` : ""}
                                {it.questionText}
                              </p>
                              {it.options && it.options.length > 0 ? (
                                <div className="grid grid-cols-1 sm:grid-cols-2 gap-1.5">
                                  {it.options.map((opt) => {
                                    const isPicked = picked === opt.id;
                                    const isRightKey =
                                      previewShowKeys &&
                                      (opt.isCorrect || it.correctAnswer?.toUpperCase() === opt.id.toUpperCase());
                                    return (
                                      <button
                                        key={opt.id}
                                        type="button"
                                        onClick={() =>
                                          setPreviewAnswers((prev) => ({ ...prev, [it.questionId]: opt.id }))
                                        }
                                        className={`text-left rounded-lg border px-3 py-1.5 transition cursor-pointer ${
                                          isRightKey
                                            ? "border-emerald-500 bg-emerald-50 text-emerald-900 font-semibold"
                                            : isPicked
                                              ? "border-blue-500 bg-blue-50 text-blue-900 font-semibold"
                                              : "border-slate-200 bg-white text-slate-700 hover:bg-slate-50"
                                        }`}
                                      >
                                        <strong>{opt.id}.</strong> {opt.text}
                                      </button>
                                    );
                                  })}
                                </div>
                              ) : (
                                <p className="text-[11px] text-amber-700">
                                  Chưa tải đủ các lựa chọn A/B/C/D cho câu này.
                                </p>
                              )}
                            </div>
                          );
                        })}
                      </div>
                    </div>
                  );
                })
              )}
            </div>
          )}
        </div>

        {/* Footer */}
        <div className="flex flex-wrap items-center justify-between gap-2 border-t border-slate-200 px-4 sm:px-6 py-3 bg-slate-50 text-xs shrink-0">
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
                    onClick={() => handleStepNavigation(step === 1 ? 2 : 3)}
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

    <QuestionBankDetailDrawer
      questionId={drawerQuestionId}
      onClose={() => setDrawerQuestionId(null)}
      onSelectQuestionId={(id) => setDrawerQuestionId(id)}
      onNotify={(msg) => setWizardNotice(msg)}
      onChanged={() => {
        void loadBankSummary();
        void loadCandidates();
        if (testId) {
          void getComposedTestDetail(testId).then(hydrateFromDetail).catch(() => undefined);
        }
      }}
    />

    <QuestionEditModal
      isOpen={createModalOpen}
      editingQuestion={null}
      onClose={() => setCreateModalOpen(false)}
      onSave={handleCreateBankQuestion}
      isSaving={creatingQuestion}
    />
    </>
  );
};

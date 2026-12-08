"use client";

import React, { useEffect, useMemo, useRef, useState } from "react";
import {
  X,
  Upload,
  Maximize2,
  Minimize2,
  Headphones,
  BookOpen,
  Layers,
  CheckCircle2,
  AlertCircle,
  AlertTriangle,
  Loader2,
  FolderUp,
  Scissors,
  Sparkles,
  FileSpreadsheet,
  FileJson2,
  ClipboardPaste,
  Trash2,
  Search,
  RotateCcw,
  Check,
  Database,
  Clock,
  Image as ImageIcon,
  Volume2,
  Download,
  Eye,
  Plus,
  RefreshCw,
} from "lucide-react";
import {
  MockTestListeningAiStudioPanel,
  type MockAiStudioScope,
} from "./MockTestListeningAiStudioPanel";
import {
  buildVocabItemFromCandidate,
  extractReadingVocabCandidates,
} from "@/lib/readingVocabExtractor";
import {
  READING_CSV_TEMPLATE,
  normalizeSampleQuestionsToMockReading,
  parseReadingCsvText,
  parseReadingJsonForMock,
  parseReadingQuickPasteText,
  type ReadingPartTargetScope,
} from "@/lib/readingImportShared";
import {
  LISTENING_CSV_TEMPLATE,
  LISTENING_SAMPLE_JSON,
  buildListeningDraftQuestionsFromUploadedMedia,
  convertListeningRowsToMockQuestions,
  mergeAiDictationIntoMockQuestion,
  mockQuestionToDictationInput,
  parseListeningCsvText,
  parseListeningJsonForMock,
  parseListeningQuickPasteForMock,
  type ListeningPartTargetScope,
} from "@/lib/listeningImportShared";
import {
  executeFullAiListeningPipeline,
  reconcilePart1WithVisionAndAudio,
  rematchPart1MismatchedImages,
} from "@/lib/listeningAiPipeline";
import {
  buildFastAudioProbeUrl,
  compareHeardAudioWithQuestionContent,
  isListeningTranscriptMismatchedWithOptions,
  summarizeListeningAuditMap,
  type ListeningQuestionAiAudit,
} from "@/lib/listeningParsingCore";
import {
  assembleListeningFromQuestionBank,
  convertQuestionItemToMockInput,
  filterQuestionBankItems,
  parseExplicitQuestionBankPart,
  saveReadingCardsToQuestionBank,
} from "@/lib/questionBankImportShared";
import { ListeningBulkImportModal } from "@/components/admin/content/listening/ListeningBulkImportModal";
import { ReadingBulkImportModal } from "@/components/admin/content/reading/ReadingBulkImportModal";
import {
  deduplicateMockQuestions,
  displayPartLabel,
  extractYearAndTestFromText,
  MOCK_PART_SPECIFICATIONS,
  normalizeMockMediaUrl,
  PART_NUMBER_RANGES,
  PART_TARGET_COUNTS,
  parseJsonSevenParts,
  parseRawTextSevenParts,
  resolveCanonicalPart,
  type MockImportPartKey,
} from "@/lib/mockTestImportParser";
import {
  assembleListeningFromCards,
  assembleReadingFromCards,
  assembleReadingFromQuestionBank,
  checkDeleteMockQuestionAllowed,
  formatDeletePartBlockedError,
  formatDeleteQuestionNeedsReplacementError,
  formatMissingPartsError,
  validateSevenPartCompleteness,
  type MockTestDifficultyLabel,
} from "@/lib/mockTestAssembly";
import {
  checkMockTestImportDuplicates,
  importMockTest,
  MockTestDuplicateCheckResult,
  MockTestImportQuestionInput,
  MockTestImportResponse,
  type MockTestCollectionItem,
} from "@/lib/api/mockTests";
import {
  createQuestionBankQuestion,
  getQuestionBankQuestions,
} from "@/lib/api/questionBank";
import { QuestionBankImportWorkflowPanel } from "@/components/admin/content/questions/QuestionBankImportWorkflowPanel";
import { QuestionBankDetailDrawer } from "@/components/admin/content/questions/QuestionBankDetailDrawer";
import {
  QuestionEditModal,
  type QuestionEditFormPayload,
} from "@/components/admin/content/questions/QuestionEditModal";
import { DEFAULT_SKILLS } from "@/app/admin/content/questions/constants";
import {
  bulkApproveQuestions,
  getQuestionBankSummaryV2,
  listFilteredQuestionIdsV2,
  listQuestionBankImportBatches,
  runAggregationBackfill,
  type QuestionBankImportBatchDto,
  type QuestionBankImportReportDto,
  type QuestionBankSummaryDto,
} from "@/lib/api/question-bank-admin";
import {
  computeListeningLongAudioGroups,
  detectAudioSlicesInBrowser,
  fetchAdminListeningCards,
  fetchListeningCard,
  inferRelativeMediaUrlFromLocalPath,
  invalidateWhisperCache,
  isSyntacticallyValidMediaUrl,
  matchUploadedMediaForQuestion,
  normalizeCleanMediaUrl,
  requestBatchAiListeningSync,
  transcribeAudioWithWhisperInBrowser,
  uploadListeningMediaBatch,
  uploadListeningMediaFile,
  uploadListeningPackageOrExcel,
  verifyListeningMediaUrls,
  warmupPart1VisionModelInBrowser,
  warmupWhisperModelInBrowser,
  type UploadedMediaItem,
} from "@/lib/api/listening";
import {
  fetchAdminReadingCardDetails,
  fetchAdminReadingCards,
  parseAdminReadingFile,
} from "@/lib/api/reading";
import type { DictationCardData } from "@/app/admin/content/listening/types";
import type { ExerciseCardData } from "@/app/admin/content/reading/types";
import {
  QUESTION_DIFFICULTY_BANDS,
  type QuestionDifficulty,
  type QuestionItem,
} from "@/app/admin/content/questions/types";
import type { PracticeQuestion, TestItem } from "@/app/admin/content/mock-tests/types";

function hasVerifiedImportedListeningKey(
  item: MockTestImportQuestionInput,
  canonPart: MockImportPartKey
): boolean {
  const hasOpts = Boolean(
    item.options?.A?.trim() &&
      item.options?.B?.trim() &&
      item.options?.C?.trim() &&
      (canonPart === "PART_2" || item.options?.D?.trim())
  );
  if (!hasOpts) return false;
  const key = (item.correctAnswer || "").trim().toUpperCase();
  if (!key) return false;
  const validKey =
    canonPart === "PART_2"
      ? key === "A" || key === "B" || key === "C"
      : key === "A" || key === "B" || key === "C" || key === "D";
  if (!validKey) return false;
  // Đồng bộ với Listening Admin (shouldPreserveImportedAnswerKey):
  // chỉ khóa đáp án gốc khi có giải thích đi kèm; nếu chưa có giải thích (dán thô/CSV) thì để AI tự chấm lại theo nội dung.
  return Boolean(item.explanation?.trim());
}

async function runPart1VisionAndAudioSyncForItem(
  curItem: MockTestImportQuestionInput,
  qNum: number,
  preserveCuratedOnLowConfidence: boolean,
  onProgress?: (msg: string) => void,
  forceAudioSync = false,
  didAlreadyTranscribeAudio = false
) {
  const dictInput = mockQuestionToDictationInput(curItem, qNum - 1);
  const res = await reconcilePart1WithVisionAndAudio({
    targetQ: dictInput,
    qNum,
    prefixLabel: `[Câu ${qNum}] `,
    allowAudioRecovery: Boolean(curItem.audioUrl?.trim()),
    forceAudioSync,
    preserveCuratedOnLowConfidence,
    didAlreadyTranscribeAudio,
    onProgress,
  });
  return {
    ...res,
    updated: mergeAiDictationIntoMockQuestion(curItem, res.updated, "PART_1"),
  };
}

function buildQuestionAuditEntry(params: {
  item: MockTestImportQuestionInput;
  canonPart: MockImportPartKey;
  audioStatus: ListeningQuestionAiAudit["audioStatus"];
  audioSimilarityPercent?: number;
  imageStatus?: ListeningQuestionAiAudit["imageStatus"];
  imageConfidencePercent?: number;
  answerStatus?: ListeningQuestionAiAudit["answerStatus"];
  note?: string;
}): ListeningQuestionAiAudit {
  const {
    item,
    canonPart,
    audioStatus,
    audioSimilarityPercent,
    imageStatus,
    imageConfidencePercent,
    answerStatus,
    note,
  } = params;
  const hasCoreOpts = Boolean(
    item.options?.A?.trim() &&
      item.options?.B?.trim() &&
      item.options?.C?.trim() &&
      (canonPart === "PART_2" || item.options?.D?.trim())
  );
  const contentOk = Boolean(hasCoreOpts && (item.transcript?.trim() || item.translation?.trim()));
  const computedImageStatus: ListeningQuestionAiAudit["imageStatus"] =
    imageStatus ??
    (canonPart === "PART_1"
      ? item.imageUrl?.trim()
        ? "file_verified"
        : "missing"
      : item.imageUrl?.trim()
      ? "file_verified"
      : "na");
  const computedAnswerStatus: ListeningQuestionAiAudit["answerStatus"] =
    answerStatus ??
    (hasCoreOpts && Boolean(item.correctAnswer?.trim()) ? "verified" : "needs_review");

  return {
    audioStatus,
    audioSimilarityPercent,
    imageStatus: computedImageStatus,
    imageConfidencePercent,
    contentStatus: contentOk ? "matched" : "incomplete",
    answerStatus: computedAnswerStatus,
    note,
  };
}

interface MockTestBulkImportModalProps {
  isOpen: boolean;
  onClose: () => void;
  defaultVolId?: string;
  collections?: MockTestCollectionItem[];
  initialEditTest?: TestItem | null;
  initialQuestions?: PracticeQuestion[];
  onImportSuccess: (result: MockTestImportResponse) => void;
  triggerToast: (msg: string) => void;
}

type ImportSourceTab = "combined" | "from_library" | "from_question_bank" | "split_files";
type PartFilterTab =
  | "all"
  | "listening"
  | "reading"
  | "PART_1"
  | "PART_2"
  | "PART_3"
  | "PART_4"
  | "PART_5"
  | "PART_6"
  | "PART_7";

function normalizeOptionsRecord(rawOptions: unknown): Record<string, string> {
  if (Array.isArray(rawOptions)) {
    const out: Record<string, string> = {};
    ["A", "B", "C", "D"].forEach((letter, idx) => {
      const item = rawOptions[idx];
      if (typeof item === "string") out[letter] = item;
      else if (item && typeof item === "object") {
        const obj = item as Record<string, unknown>;
        out[letter] = String(obj.text ?? obj.value ?? obj.label ?? "");
      } else {
        out[letter] = "";
      }
    });
    return out;
  }
  if (rawOptions && typeof rawOptions === "object") {
    const obj = rawOptions as Record<string, unknown>;
    return {
      A: String(obj.A ?? obj.a ?? ""),
      B: String(obj.B ?? obj.b ?? ""),
      C: String(obj.C ?? obj.c ?? ""),
      D: String(obj.D ?? obj.d ?? ""),
    };
  }
  return { A: "", B: "", C: "", D: "" };
}

function convertPracticeQuestionToMockInput(
  q: PracticeQuestion,
  idx: number
): MockTestImportQuestionInput {
  const num = q.questionNum || q.orderIndex || idx + 1;
  const part = resolveCanonicalPart(q.part, num);
  return {
    questionNum: num,
    part,
    questionText: q.questionText || `Question ${num}`,
    passage: q.passage || null,
    bilingualPassage: q.bilingualPassage || null,
    audioUrl: q.audioUrl || null,
    imageUrl: q.imageUrl || null,
    options: normalizeOptionsRecord(q.options),
    optionTranslations: q.optionTranslations || null,
    correctAnswer: (q.correctAnswer || "A").toUpperCase(),
    explanation: q.explanation || "",
    transcript: q.transcript || null,
    translation: q.translation || null,
    trapNote: q.trapNote || null,
    vocabList: (q.vocabList as unknown as Record<string, unknown>[]) || [],
  };
}

export const MockTestBulkImportModal: React.FC<MockTestBulkImportModalProps> = ({
  isOpen,
  onClose,
  defaultVolId = "vol1",
  collections = [],
  initialEditTest = null,
  initialQuestions = [],
  onImportSuccess,
  triggerToast,
}) => {
  const [isMaximized, setIsMaximized] = useState(false);
  const [sourceTab, setSourceTab] = useState<ImportSourceTab>("combined");

  // Metadata
  const [title, setTitle] = useState("");
  const [volId, setVolId] = useState<string>(defaultVolId);
  const [difficulty, setDifficulty] = useState<MockTestDifficultyLabel>("Trung bình");
  const [durationMinutes, setDurationMinutes] = useState(120);
  const [status, setStatus] = useState<"DRAFT" | "PUBLISHED">("DRAFT");
  const [syncToReadingAndListening, setSyncToReadingAndListening] = useState(true);
  const [hasManuallyPickedVol, setHasManuallyPickedVol] = useState(false);

  // Questions & Media state
  const [questions, setQuestions] = useState<MockTestImportQuestionInput[]>([]);
  const [rawTextInput, setRawTextInput] = useState("");
  const [listeningPasteText, setListeningPasteText] = useState("");
  const [listeningPartScope, setListeningPartScope] = useState<ListeningPartTargetScope>("AUTO_ALL");
  const [readingPasteText, setReadingPasteText] = useState("");
  const [readingPartScope, setReadingPartScope] = useState<ReadingPartTargetScope>("AUTO_ALL");
  const [uploadedMedia, setUploadedMedia] = useState<UploadedMediaItem[]>([]);
  const [longAudioInfo, setLongAudioInfo] = useState<{ file: File; url: string } | null>(null);
  const [folderSlug, setFolderSlug] = useState("");
  const [uploadingMediaMode, setUploadingMediaMode] = useState<"batch" | "long" | null>(null);
  const [isParsingFile, setIsParsingFile] = useState(false);

  const enrichMockReadingVocab = <T extends MockTestImportQuestionInput>(
    items: T[]
  ): T[] => {
    return items.map((q) => {
      const part = resolveCanonicalPart(q.part, q.questionNum);
      if (part !== "PART_5" && part !== "PART_6" && part !== "PART_7") {
        return q;
      }
      if (Array.isArray(q.vocabList) && q.vocabList.length > 0) {
        return q;
      }
      const candidates = extractReadingVocabCandidates({
        passageText: part === "PART_5" ? undefined : q.passage || undefined,
        questions: [
          {
            questionNum: q.questionNum,
            questionText: q.questionText,
            options: ["A", "B", "C", "D"].map((k) => q.options?.[k] || ""),
          },
        ],
        maxCandidates: 2,
      });
      if (candidates.length === 0) return q;
      return {
        ...q,
        vocabList: candidates.map((c) => buildVocabItemFromCandidate(c)) as unknown as Record<string, unknown>[],
      } as T;
    });
  };

  // Reading / Listening / Question Bank library assembly state
  const [libraryListeningCards, setLibraryListeningCards] = useState<DictationCardData[]>([]);
  const [libraryReadingCards, setLibraryReadingCards] = useState<ExerciseCardData[]>([]);
  const [questionBankItems, setQuestionBankItems] = useState<QuestionItem[]>([]);
  const [loadingLibrary, setLoadingLibrary] = useState(false);
  const [randomizeAssembly, setRandomizeAssembly] = useState(false);
  const [assemblySummary, setAssemblySummary] = useState<string[]>([]);
  const [selectedListeningIds, setSelectedListeningIds] = useState<Record<string, string>>({
    "Part 1": "",
    "Part 2": "",
    "Part 3": "",
    "Part 4": "",
  });
  const [selectedReadingIds, setSelectedReadingIds] = useState<Record<string, string>>({
    part5: "",
    part6: "",
    part7: "",
  });

  // Question Bank filters & embedded import modals (đồng bộ chuẩn Ngân hàng câu hỏi V2 Admin)
  const [qbPartFilter, setQbPartFilter] = useState<MockImportPartKey | "ALL">("ALL");
  const [qbOriginFilter, setQbOriginFilter] = useState<string>("ALL");
  const [qbImportBatchId, setQbImportBatchId] = useState<string>("");
  const [qbImportBatches, setQbImportBatches] = useState<QuestionBankImportBatchDto[]>([]);
  const [recentCommittedQbBatch, setRecentCommittedQbBatch] = useState<{
    batchId: string;
    importedCount: number;
  } | null>(null);
  const [showQbQuestionList, setShowQbQuestionList] = useState(false);
  const [qbDrawerQuestionId, setQbDrawerQuestionId] = useState<string | null>(null);
  const [qbCreateModalOpen, setQbCreateModalOpen] = useState(false);
  const [qbCreatingQuestion, setQbCreatingQuestion] = useState(false);
  const [qbSyncingSources, setQbSyncingSources] = useState(false);
  const [qbDifficultyFilter, setQbDifficultyFilter] = useState<QuestionDifficulty | "ALL">("ALL");
  const [qbStatusFilter, setQbStatusFilter] = useState<"ALL" | "PUBLISHED" | "DRAFT">("ALL");
  const [qbApprovalFilter, setQbApprovalFilter] = useState<"ALL" | "APPROVED" | "DRAFT">("ALL");
  const [qbKeyword, setQbKeyword] = useState("");
  const [qbFallbackListening, setQbFallbackListening] = useState(true);
  const [qbListeningImportOpen, setQbListeningImportOpen] = useState(false);
  const [qbReadingImportOpen, setQbReadingImportOpen] = useState(false);
  const [qbSummaryV2, setQbSummaryV2] = useState<QuestionBankSummaryDto | null>(null);
  const [showQbV2ImportPanel, setShowQbV2ImportPanel] = useState(false);
  const [qbV2RefreshTick, setQbV2RefreshTick] = useState(0);
  const [approvingQbDrafts, setApprovingQbDrafts] = useState(false);

  // Duplicate check & Saving state
  const [duplicateInfo, setDuplicateInfo] = useState<MockTestDuplicateCheckResult | null>(null);
  const [checkingDuplicate, setCheckingDuplicate] = useState(false);
  const [saving, setSaving] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [successMsg, setSuccessMsg] = useState<string | null>(null);

  // Listening AI Auto-Transcript & Auto-Answer + Media Verification
  const [aiListeningStatus, setAiListeningStatus] = useState<string | null>(null);
  const [aiListeningBusy, setAiListeningBusy] = useState(false);
  const [aiSingleNum, setAiSingleNum] = useState<number | null>(null);
  const [rowUploadingKey, setRowUploadingKey] = useState<string | null>(null);
  const [aiStudioScope, setAiStudioScope] = useState<MockAiStudioScope>("ALL");
  const [aiForceRetranscribeAudio, setAiForceRetranscribeAudio] = useState(false);
  const [brokenMediaSet, setBrokenMediaSet] = useState<Set<string>>(() => new Set());
  const [aiAuditMap, setAiAuditMap] = useState<Record<string, ListeningQuestionAiAudit>>({});
  const [onlyShowAuditIssues, setOnlyShowAuditIssues] = useState(false);
  const [pendingReplaceDelete, setPendingReplaceDelete] = useState<{
    targetQuestion: MockTestImportQuestionInput;
    part: MockImportPartKey;
    qNum: number;
    reason: string;
    loadingCandidates: boolean;
    candidates: MockTestImportQuestionInput[];
  } | null>(null);
  const [mergingReading100, setMergingReading100] = useState(false);
  const aiAbortRef = useRef(false);
  const lastAiUiUpdateRef = useRef(0);

  const setAiStatusSmooth = (msg: string | null, forceImmediate = false) => {
    if (!msg) {
      lastAiUiUpdateRef.current = 0;
      setAiListeningStatus(null);
      return;
    }
    const now = typeof performance !== "undefined" ? performance.now() : Date.now();
    if (!forceImmediate && now - lastAiUiUpdateRef.current < 140) {
      return;
    }
    lastAiUiUpdateRef.current = now;
    setAiListeningStatus(msg);
  };

  const yieldToUiFrame = () =>
    new Promise<void>((resolve) => {
      if (typeof window !== "undefined" && typeof window.requestAnimationFrame === "function") {
        window.requestAnimationFrame(() => window.setTimeout(resolve, 0));
      } else {
        setTimeout(resolve, 16);
      }
    });

  // Preview filter, search & lightweight pagination / shared player
  const [partFilter, setPartFilter] = useState<PartFilterTab>("all");
  const [searchQuery, setSearchQuery] = useState("");
  const [previewLimit, setPreviewLimit] = useState(25);
  const [activePreviewAudio, setActivePreviewAudio] = useState<{ qNum: number; url: string } | null>(null);

  const combinedFileRef = useRef<HTMLInputElement | null>(null);
  const listeningFileRef = useRef<HTMLInputElement | null>(null);
  const readingFileRef = useRef<HTMLInputElement | null>(null);
  const modalBodyRef = useRef<HTMLDivElement | null>(null);

  const showErrorBanner = (msg: string) => {
    setErrorMsg(msg);
    setSuccessMsg(null);
    modalBodyRef.current?.scrollTo({ top: 0, behavior: "smooth" });
  };

  // Tự động chọn Bộ sưu tập (năm ETS) khớp theo tên file/tiêu đề nếu người dùng chưa tự đổi tay
  const resolveCollectionIdByTitle = (rawTitle: string): string | null => {
    if (!rawTitle.trim() || collections.length === 0) return null;
    const { year } = extractYearAndTestFromText(rawTitle);
    const byYear = collections.find((c) => String(c.releaseYear || "") === year || c.name.includes(year));
    return byYear ? byYear.id : null;
  };

  // Reset / hydrate form on open
  useEffect(() => {
    if (!isOpen) return;
    warmupPart1VisionModelInBrowser();
    warmupWhisperModelInBrowser();
    setIsMaximized(false);
    setSourceTab("combined");
    if (initialEditTest) {
      setTitle(initialEditTest.title || "");
      setVolId(initialEditTest.volId || defaultVolId);
      const rawDiff = initialEditTest.difficulty;
      setDifficulty(
        rawDiff === "Dễ" || rawDiff === "EASY"
          ? "Dễ"
          : rawDiff === "Khó" || rawDiff === "HARD"
            ? "Khó"
            : "Trung bình"
      );
      setDurationMinutes(initialEditTest.durationMinutes || 120);
      setStatus(initialEditTest.status === "PUBLISHED" ? "PUBLISHED" : "DRAFT");
      setQuestions(initialQuestions.map((q, idx) => convertPracticeQuestionToMockInput(q, idx)));
      setHasManuallyPickedVol(true);
    } else {
      setTitle("");
      setVolId(defaultVolId);
      setDifficulty("Trung bình");
      setDurationMinutes(120);
      setStatus("DRAFT");
      setQuestions([]);
      setHasManuallyPickedVol(false);
    }
    setSyncToReadingAndListening(true);
    setRawTextInput("");
    setListeningPasteText("");
    setListeningPartScope("AUTO_ALL");
    setReadingPasteText("");
    setReadingPartScope("AUTO_ALL");
    setQbDifficultyFilter("ALL");
    setQbStatusFilter("ALL");
    setQbKeyword("");
    setQbFallbackListening(true);
    setQbListeningImportOpen(false);
    setQbReadingImportOpen(false);
    setUploadedMedia([]);
    setLongAudioInfo(null);
    setFolderSlug("");
    setRandomizeAssembly(false);
    setAssemblySummary([]);
    setSelectedListeningIds({ "Part 1": "", "Part 2": "", "Part 3": "", "Part 4": "" });
    setSelectedReadingIds({ part5: "", part6: "", part7: "" });
    setDuplicateInfo(null);
    setErrorMsg(null);
    setSuccessMsg(null);
    setAiListeningStatus(null);
    setAiListeningBusy(false);
    setAiSingleNum(null);
    setAiStudioScope("ALL");
    setAiForceRetranscribeAudio(false);
    setBrokenMediaSet(new Set());
    setAiAuditMap({});
    setOnlyShowAuditIssues(false);
    setPendingReplaceDelete(null);
    setMergingReading100(false);
    aiAbortRef.current = false;
    setPartFilter("all");
    setSearchQuery("");
    setPreviewLimit(25);
    setActivePreviewAudio(null);
    setRecentCommittedQbBatch(null);
    setQbDrawerQuestionId(null);
    setQbCreateModalOpen(false);
  }, [isOpen, defaultVolId, initialEditTest, initialQuestions]);

  const handleSwitchSourceTab = (nextTab: ImportSourceTab) => {
    setSourceTab(nextTab);
    setErrorMsg(null);
    // Khi tạo đề từ kho có sẵn hoặc ngân hàng câu hỏi, mặc định tắt đồng bộ ngược để tránh nhân bản thẻ trùng lặp
    if (nextTab === "from_library" || nextTab === "from_question_bank") {
      setSyncToReadingAndListening(false);
    } else if (!initialEditTest) {
      setSyncToReadingAndListening(true);
    }
  };

  // Load Reading, Listening & Question Bank when switching to from_library or from_question_bank
  useEffect(() => {
    if (!isOpen || (sourceTab !== "from_library" && sourceTab !== "from_question_bank")) return;
    let active = true;
    setLoadingLibrary(true);
    const promises: [
      Promise<DictationCardData[]>,
      Promise<ExerciseCardData[]>,
      Promise<QuestionItem[]>,
      Promise<QuestionBankSummaryDto | null>,
      Promise<QuestionBankImportBatchDto[]>,
    ] = [
      fetchAdminListeningCards(),
      sourceTab === "from_library" ? fetchAdminReadingCards() : Promise.resolve([]),
      sourceTab === "from_question_bank" ? getQuestionBankQuestions() : Promise.resolve([]),
      sourceTab === "from_question_bank"
        ? getQuestionBankSummaryV2().catch(() => null)
        : Promise.resolve(null),
      sourceTab === "from_question_bank"
        ? listQuestionBankImportBatches().catch(() => [])
        : Promise.resolve([]),
    ];

    Promise.all(promises)
      .then(([lCards, rCards, qbItems, qbSum, qbBatches]) => {
        if (!active) return;
        setLibraryListeningCards(lCards);
        if (sourceTab === "from_library") setLibraryReadingCards(rCards);
        if (sourceTab === "from_question_bank") {
          setQuestionBankItems(qbItems);
          setQbSummaryV2(qbSum);
          setQbImportBatches(qbBatches);
        }
      })
      .catch((err) => {
        if (!active) return;
        showErrorBanner(
          err instanceof Error ? err.message : "Không thể tải dữ liệu từ kho Listening / Reading / Ngân hàng câu hỏi."
        );
      })
      .finally(() => {
        if (active) setLoadingLibrary(false);
      });
    return () => {
      active = false;
    };
  }, [isOpen, sourceTab]);

  // Live duplicate check whenever title / questions / sync flag changes (tạm dừng trong lúc AI đang chạy để chống giật lag)
  useEffect(() => {
    if (!isOpen || !title.trim() || aiListeningBusy || aiSingleNum !== null) {
      if (!isOpen || !title.trim()) setDuplicateInfo(null);
      return;
    }
    const timer = window.setTimeout(() => {
      setCheckingDuplicate(true);
      checkMockTestImportDuplicates({
        volId,
        title: title.trim(),
        difficulty,
        durationMinutes,
        status,
        syncToReadingAndListening,
        questions,
      })
        .then((res) => setDuplicateInfo(res))
        .catch(() => setDuplicateInfo(null))
        .finally(() => setCheckingDuplicate(false));
    }, 850);
    return () => window.clearTimeout(timer);
  }, [
    isOpen,
    title,
    volId,
    difficulty,
    durationMinutes,
    status,
    syncToReadingAndListening,
    questions,
    aiListeningBusy,
    aiSingleNum,
  ]);

  // Seven-part statistics & validation
  const sevenPartValidation = useMemo(
    () => validateSevenPartCompleteness(questions),
    [questions]
  );
  const partCounts = sevenPartValidation.partCounts;
  const listeningCount = partCounts.PART_1 + partCounts.PART_2 + partCounts.PART_3 + partCounts.PART_4;
  const readingCount = partCounts.PART_5 + partCounts.PART_6 + partCounts.PART_7;

  // Kiểm tra file Audio/Ảnh thực tế trên server giống Listening Admin (verifyListeningMediaUrls)
  const listeningMediaUrlsSignature = useMemo(
    () =>
      questions
        .filter((q) => resolveCanonicalPart(q.part, q.questionNum).match(/PART_[1-4]/))
        .map((q) => `${normalizeCleanMediaUrl(q.audioUrl || undefined)}|${normalizeCleanMediaUrl(q.imageUrl || undefined)}`)
        .join(";;"),
    [questions]
  );

  useEffect(() => {
    if (!isOpen || aiListeningBusy || aiSingleNum !== null) return;
    const pairs = listeningMediaUrlsSignature
      .split(";;")
      .flatMap((entry) => entry.split("|"))
      .map((u) => u.trim())
      .filter(Boolean);
    if (pairs.length === 0) {
      setBrokenMediaSet(new Set());
      return;
    }

    const { year } = extractYearAndTestFromText(title, volId);
    let cancelled = false;
    const timer = window.setTimeout(() => {
      void verifyListeningMediaUrls(pairs, year).then((serverBroken) => {
        if (cancelled) return;
        setBrokenMediaSet(new Set(serverBroken));
      });
    }, 350);

    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, [isOpen, listeningMediaUrlsSignature, title, volId, aiListeningBusy, aiSingleNum]);

  const isMockMediaBroken = (rawUrl?: string | null) => {
    const clean = normalizeCleanMediaUrl(rawUrl || undefined);
    if (!clean) return false;
    if (!isSyntacticallyValidMediaUrl(clean)) return true;
    return brokenMediaSet.has(clean);
  };

  const missingListeningAudioCount = useMemo(
    () =>
      questions.filter(
        (q) =>
          resolveCanonicalPart(q.part, q.questionNum).match(/PART_[1-4]/) &&
          !normalizeCleanMediaUrl(q.audioUrl || undefined)
      ).length,
    [questions]
  );

  const brokenListeningAudioCount = useMemo(
    () =>
      questions.filter(
        (q) =>
          resolveCanonicalPart(q.part, q.questionNum).match(/PART_[1-4]/) &&
          Boolean(normalizeCleanMediaUrl(q.audioUrl || undefined)) &&
          isMockMediaBroken(q.audioUrl)
      ).length,
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [questions, brokenMediaSet]
  );

  const missingPart1ImageCount = useMemo(
    () =>
      questions.filter(
        (q) =>
          resolveCanonicalPart(q.part, q.questionNum) === "PART_1" &&
          !normalizeCleanMediaUrl(q.imageUrl || undefined)
      ).length,
    [questions]
  );

  const brokenListeningImageCount = useMemo(
    () =>
      questions.filter(
        (q) =>
          resolveCanonicalPart(q.part, q.questionNum).match(/PART_[1-4]/) &&
          Boolean(normalizeCleanMediaUrl(q.imageUrl || undefined)) &&
          isMockMediaBroken(q.imageUrl)
      ).length,
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [questions, brokenMediaSet]
  );

  const mismatchedListeningCount = useMemo(
    () =>
      questions.filter(
        (q) =>
          resolveCanonicalPart(q.part, q.questionNum).match(/PART_[1-4]/) &&
          isListeningTranscriptMismatchedWithOptions(q.transcript, q.options)
      ).length,
    [questions]
  );

  // Lọc và thống kê câu hỏi trong Ngân hàng câu hỏi theo chuẩn Ngân hàng câu hỏi Admin
  const questionBankFilterResult = useMemo(
    () =>
      filterQuestionBankItems(questionBankItems, {
        part: qbPartFilter,
        origin: qbOriginFilter,
        sourceId: qbImportBatchId ? `IMPORT-${qbImportBatchId}` : undefined,
        difficultyBand: qbDifficultyFilter,
        status: qbStatusFilter,
        approvalStatus: qbApprovalFilter,
        keyword: qbKeyword,
      }),
    [
      questionBankItems,
      qbPartFilter,
      qbOriginFilter,
      qbImportBatchId,
      qbDifficultyFilter,
      qbStatusFilter,
      qbApprovalFilter,
      qbKeyword,
    ]
  );
  const filteredQuestionBankItems = questionBankFilterResult.filteredItems;
  const questionBankReadingStats = questionBankFilterResult.stats;

  const aiScopedTargets = useMemo(() => {
    return questions.filter((q) => {
      const canon = resolveCanonicalPart(q.part, q.questionNum);
      if (!canon.match(/PART_[1-4]/)) return false;
      if (aiStudioScope !== "ALL" && canon !== aiStudioScope) return false;
      return true;
    });
  }, [questions, aiStudioScope]);

  const aiScopedEligibleCount = useMemo(
    () =>
      aiScopedTargets.filter((q) =>
        Boolean(normalizeCleanMediaUrl(q.audioUrl || undefined) || q.transcript?.trim())
      ).length,
    [aiScopedTargets]
  );

  const aiAuditSummary = useMemo(() => summarizeListeningAuditMap(aiAuditMap), [aiAuditMap]);

  const filteredPreviewQuestions = useMemo(() => {
    return questions.filter((q) => {
      const p = resolveCanonicalPart(q.part, q.questionNum);
      if (partFilter === "listening" && !p.match(/PART_[1-4]/)) return false;
      if (partFilter === "reading" && !p.match(/PART_[5-7]/)) return false;
      if (partFilter.startsWith("PART_") && p !== partFilter) return false;
      if (onlyShowAuditIssues) {
        const audit = aiAuditMap[`${q.questionNum || 0}_${p}`];
        if (!audit) return false;
        const hasIssue =
          audit.audioStatus === "mismatch" ||
          audit.audioStatus === "missing" ||
          audit.imageStatus === "mismatch" ||
          audit.imageStatus === "missing" ||
          audit.contentStatus === "incomplete" ||
          audit.answerStatus !== "verified";
        if (!hasIssue) return false;
      }
      if (searchQuery.trim()) {
        const kw = searchQuery.trim().toLowerCase();
        const hit =
          String(q.questionNum || "").includes(kw) ||
          (q.questionText || "").toLowerCase().includes(kw) ||
          (q.transcript || "").toLowerCase().includes(kw) ||
          (q.passage || "").toLowerCase().includes(kw);
        if (!hit) return false;
      }
      return true;
    });
  }, [questions, partFilter, searchQuery, onlyShowAuditIssues, aiAuditMap]);

  const mergeUploadedMediaList = (
    prevList: UploadedMediaItem[],
    nextList: UploadedMediaItem[]
  ): UploadedMediaItem[] => {
    if (nextList.length === 0) return prevList;
    const merged = [...prevList];
    for (const item of nextList) {
      const idx = merged.findIndex(
        (x) =>
          x.fileName.toLowerCase() === item.fileName.toLowerCase() &&
          x.mediaType === item.mediaType
      );
      if (idx >= 0) merged[idx] = item;
      else merged.push(item);
    }
    return merged;
  };

  const markMediaUrlValidity = (rawUrl: string | null | undefined, isBroken: boolean) => {
    const clean = normalizeCleanMediaUrl(rawUrl || undefined);
    if (!clean) return;
    setBrokenMediaSet((prev) => {
      const has = prev.has(clean);
      if (isBroken === has) return prev;
      const next = new Set(prev);
      if (isBroken) next.add(clean);
      else next.delete(clean);
      return next;
    });
  };

  const handleReplaceSingleQuestionMedia = async (
    targetItem: MockTestImportQuestionInput,
    file: File | undefined,
    kind: "audio" | "image"
  ) => {
    if (!file) return;
    const qNum = targetItem.questionNum || 1;
    const canonPart = resolveCanonicalPart(targetItem.part, qNum);
    const key = `${qNum}_${kind}`;
    setRowUploadingKey(key);
    setErrorMsg(null);
    try {
      const item = await uploadListeningMediaFile(file, {
        folder: folderSlug.trim() || undefined,
        keepCleanName: Boolean(folderSlug.trim()),
      });
      const updatedUrl = item.url;
      invalidateWhisperCache(updatedUrl);
      if (targetItem.audioUrl) invalidateWhisperCache(targetItem.audioUrl);
      setUploadedMedia((prev) => mergeUploadedMediaList(prev, [item]));
      setQuestions((prev) =>
        prev.map((q) => {
          if (
            q.questionNum !== targetItem.questionNum ||
            resolveCanonicalPart(q.part, q.questionNum) !== canonPart
          ) {
            return q;
          }
          return kind === "audio"
            ? { ...q, audioUrl: updatedUrl }
            : { ...q, imageUrl: updatedUrl };
        })
      );
      markMediaUrlValidity(updatedUrl, false);
      triggerToast(
        `Câu ${qNum}: Đã cập nhật ${kind === "audio" ? "Audio" : "Ảnh"} "${file.name}"!`
      );
    } catch (err) {
      showErrorBanner(
        err instanceof Error
          ? err.message
          : `Lỗi tải ${kind === "audio" ? "Audio" : "Ảnh"} cho Câu ${qNum}.`
      );
    } finally {
      setRowUploadingKey(null);
    }
  };

  // Rebind audio/image media to listening questions (Part 1-4)
  const applyMediaToQuestions = async (
    baseQuestions: MockTestImportQuestionInput[],
    mediaList: UploadedMediaItem[],
    longAudio: { file: File; url: string } | null,
    slug: string,
    contextHint?: string
  ): Promise<MockTestImportQuestionInput[]> => {
    const listeningOnly = baseQuestions.filter((q) =>
      resolveCanonicalPart(q.part, q.questionNum).match(/PART_[1-4]/)
    );
    const slicePlan = computeListeningLongAudioGroups(listeningOnly);
    const slices =
      longAudio?.file && longAudio?.url && slicePlan.totalSlices > 0
        ? await detectAudioSlicesInBrowser(longAudio.file, slicePlan.totalSlices)
        : [];
    let lcCursor = 0;
    const { year, testNumber } = extractYearAndTestFromText(
      title,
      contextHint,
      hasManuallyPickedVol ? volId : undefined,
      volId
    );
    const mediaCtx = {
      year,
      testNumber,
      folderSlug: slug.trim() || undefined,
    };

    return baseQuestions.map((q) => {
      const part = resolveCanonicalPart(q.part, q.questionNum);
      if (!part.match(/PART_[1-4]/)) return q;
      const sliceGroupIdx = slicePlan.groupIndexPerItem[lcCursor];
      const matchedSlice = sliceGroupIdx !== undefined ? slices[sliceGroupIdx] : undefined;
      const sliceUrl =
        longAudio?.url && matchedSlice
          ? `${longAudio.url}#t=${matchedSlice.startTime},${matchedSlice.endTime}`
          : undefined;
      lcCursor++;
      const qNum = q.questionNum || lcCursor;
      const matched = matchUploadedMediaForQuestion(
        qNum,
        displayPartLabel(part) as "Part 1" | "Part 2" | "Part 3" | "Part 4",
        mediaList,
        sliceUrl
      );
      const normalizedAudio = normalizeMockMediaUrl(q.audioUrl, mediaCtx);
      const normalizedImage = normalizeMockMediaUrl(q.imageUrl, mediaCtx);
      const inferred =
        !normalizedAudio && slug.trim()
          ? inferRelativeMediaUrlFromLocalPath(`q${qNum}.mp3`, year, testNumber, slug.trim())
          : {};
      const finalAudio = matched.audioUrl || normalizedAudio || inferred.audioUrl || null;
      let finalImage = matched.imageUrl || normalizedImage || inferred.imageUrl || null;
      if (part === "PART_1" && !finalImage && finalAudio) {
        finalImage = finalAudio.replace(/\.(mp3|wav|ogg|m4a)(#.*)?$/i, ".jpg");
      }
      return {
        ...q,
        audioUrl: finalAudio,
        imageUrl: finalImage,
      };
    });
  };

  const handleAttachMediaFiles = async (fileList: FileList | null) => {
    if (!fileList || fileList.length === 0) return;
    setUploadingMediaMode("batch");
    setErrorMsg(null);
    try {
      const sorted = Array.from(fileList).sort((a, b) =>
        a.name.localeCompare(b.name, undefined, { numeric: true, sensitivity: "base" })
      );
      const items = await uploadListeningMediaBatch(sorted, {
        folder: folderSlug.trim() || undefined,
        keepCleanName: Boolean(folderSlug.trim()),
      });
      const mergedMedia = mergeUploadedMediaList(uploadedMedia, items);
      invalidateWhisperCache();
      setUploadedMedia(mergedMedia);
      setLongAudioInfo(null);
      if (questions.length > 0) {
        const rebound = await applyMediaToQuestions(questions, mergedMedia, null, folderSlug);
        setQuestions(rebound);
      }
      setSuccessMsg(`Đã tải lên & tự động ghép ${items.length} file Audio/Ảnh vào câu hỏi Part 1–4!`);
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : "Tải tệp Audio/Ảnh thất bại.");
    } finally {
      setUploadingMediaMode(null);
    }
  };

  const handleAttachLongAudio = async (audioFile: File | undefined) => {
    if (!audioFile) return;
    setUploadingMediaMode("long");
    setErrorMsg(null);
    try {
      const uploaded = await uploadListeningMediaFile(audioFile, {
        folder: folderSlug.trim() || undefined,
        keepCleanName: Boolean(folderSlug.trim()),
      });
      const nextLong = { file: audioFile, url: uploaded.url };
      invalidateWhisperCache();
      setLongAudioInfo(nextLong);
      if (questions.length > 0) {
        const rebound = await applyMediaToQuestions(questions, uploadedMedia, nextLong, folderSlug);
        setQuestions(rebound);
      }
      setSuccessMsg("Đã tải 1 Audio dài & tự động cắt mốc thời gian cho các câu Listening!");
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : "Tải file Audio dài thất bại.");
    } finally {
      setUploadingMediaMode(null);
    }
  };

  const mergeQuestionsByPart = (
    incoming: MockTestImportQuestionInput[],
    mode:
      | "replace_all"
      | "replace_listening"
      | "replace_listening_parts"
      | "replace_reading"
      | "replace_reading_parts"
  ) => {
    const incomingParts = new Set(
      incoming.map((q) => resolveCanonicalPart(q.part, q.questionNum))
    );
    setQuestions((prev) => {
      const kept =
        mode === "replace_all"
          ? []
          : prev.filter((q) => {
              const canon = resolveCanonicalPart(q.part, q.questionNum);
              const isLc = Boolean(canon.match(/PART_[1-4]/));
              if (mode === "replace_listening") return !isLc;
              if (mode === "replace_reading") return isLc;
              if (mode === "replace_listening_parts") {
                return !isLc || !incomingParts.has(canon);
              }
              // replace_reading_parts: giữ nguyên Listening + các Part Reading khác chưa nạp
              return isLc || !incomingParts.has(canon);
            });
      const combined = [...kept, ...incoming].map((q, idx) => ({
        ...q,
        questionNum: q.questionNum || idx + 1,
        part: resolveCanonicalPart(q.part, q.questionNum),
      }));
      return deduplicateMockQuestions(enrichMockReadingVocab(combined));
    });
  };

  const handleStopAiListening = () => {
    aiAbortRef.current = true;
    setAiListeningStatus("Đang dừng tiến trình AI Listening sau câu hiện tại...");
  };

  const handleRunAiForAllMockListening = async (
    overrideTargets?: MockTestImportQuestionInput[],
    forceRetranscribeAudio = false,
    deepVerifyPart234Audio = false
  ) => {
    if (aiListeningBusy) return;
    const sourceList = overrideTargets ?? questions;
    const effectiveScope =
      !overrideTargets && aiStudioScope !== "ALL"
        ? aiStudioScope
        : !overrideTargets &&
          (partFilter === "PART_1" ||
            partFilter === "PART_2" ||
            partFilter === "PART_3" ||
            partFilter === "PART_4")
        ? partFilter
        : null;
    const targets = sourceList.filter((q) => {
      const canon = resolveCanonicalPart(q.part, q.questionNum);
      if (!canon.match(/PART_[1-4]/)) return false;
      if (effectiveScope && canon !== effectiveScope) return false;
      return Boolean(q.audioUrl?.trim() || q.transcript?.trim());
    });

    if (targets.length === 0) {
      showErrorBanner(
        "Chưa có câu Listening nào có Audio hoặc Transcript để AI nghe & tạo đáp án. Hãy đính kèm MP3 hoặc dán câu hỏi trước!"
      );
      return;
    }

    const isSingleLongPartScope =
      effectiveScope === "PART_3" || effectiveScope === "PART_4";

    aiAbortRef.current = false;
    setAiListeningBusy(true);
    setErrorMsg(null);
    const startedAt = performance.now();

    let okCount = 0;
    let failCount = 0;
    const { year: yearHint } = extractYearAndTestFromText(title, hasManuallyPickedVol ? volId : undefined, volId);
    const updatedMap = new Map<string, MockTestImportQuestionInput>();
    const roundAuditMap: Record<string, ListeningQuestionAiAudit> = {};
    const initiallyCuratedKeys = new Set<string>(
      targets
        .map((t, idx) => {
          const qNum = t.questionNum || idx + 1;
          const canon = resolveCanonicalPart(t.part, qNum);
          return hasVerifiedImportedListeningKey(t, canon) ? `${qNum}_${canon}` : "";
        })
        .filter(Boolean)
    );

    const commitAuditEntries = (entries: Record<string, ListeningQuestionAiAudit>) => {
      Object.assign(roundAuditMap, entries);
      setAiAuditMap((prev) => ({ ...prev, ...entries }));
    };

    try {
      // 1. Chạy đồng loạt toàn bộ câu mục tiêu qua 1 HTTP Batch để sửa link MP3/Ảnh thật, chuẩn hóa A-D & dịch nghĩa trước
      if (targets.length > 0 && !aiAbortRef.current) {
        setAiListeningStatus(
          `⚡ Đang chuẩn hóa đồng loạt ${targets.length} câu qua máy chủ siêu tốc...`
        );
        const batchPayload = targets.map((item, idx) => {
          const qNum = item.questionNum || idx + 1;
          const canonPart = resolveCanonicalPart(item.part, qNum);
          const partLabel = displayPartLabel(canonPart);
          return {
            questionNum: qNum,
            part: partLabel,
            transcript: item.transcript || "",
            question: item.questionText || "",
            options: {
              A: item.options?.A || "",
              B: item.options?.B || "",
              C: item.options?.C || "",
              ...(canonPart === "PART_2" ? {} : { D: item.options?.D || "" }),
            },
            correctAnswer: item.correctAnswer,
            autoDetectAnswer: !hasVerifiedImportedListeningKey(item, canonPart),
            audioUrl: item.audioUrl || null,
            imageUrl: item.imageUrl || null,
            existingTranslation: item.translation || undefined,
            existingOptionTranslations: item.optionTranslations || undefined,
            existingExplanation: item.explanation || undefined,
            existingTrapNote: item.trapNote || undefined,
          };
        });

        const batchRes = await requestBatchAiListeningSync(batchPayload, yearHint);
        const byQNum = new Map(batchRes.items.map((r) => [r.questionNum, r]));
        const verifiedBrokenUrls: string[] = [];
        const verifiedOkUrls: string[] = [];

        for (const orig of targets) {
          const qNum = orig.questionNum || 0;
          const canon = resolveCanonicalPart(orig.part, qNum);
          const aiRes = byQNum.get(qNum);
          if (!aiRes) {
            failCount++;
            continue;
          }
          const finalAudioUrl = normalizeCleanMediaUrl(aiRes.audioUrl || orig.audioUrl || undefined);
          const finalImageUrl = normalizeCleanMediaUrl(aiRes.imageUrl || orig.imageUrl || undefined);
          if (finalAudioUrl && aiRes.mediaVerified) {
            if (aiRes.mediaVerified.audioOk) verifiedOkUrls.push(finalAudioUrl);
            else verifiedBrokenUrls.push(finalAudioUrl);
          }
          if (finalImageUrl && aiRes.mediaVerified) {
            if (aiRes.mediaVerified.imageOk) verifiedOkUrls.push(finalImageUrl);
            else verifiedBrokenUrls.push(finalImageUrl);
          }

          const mergedItem: MockTestImportQuestionInput = {
            ...orig,
            audioUrl: aiRes.audioUrl || orig.audioUrl || null,
            imageUrl: aiRes.imageUrl || orig.imageUrl || null,
            questionText: aiRes.question?.trim() || orig.questionText || `Question ${qNum}`,
            transcript: aiRes.transcript || orig.transcript || null,
            translation: aiRes.vietnameseTranslation || orig.translation || null,
            options: {
              A: aiRes.options?.A || orig.options?.A || "",
              B: aiRes.options?.B || orig.options?.B || "",
              C: aiRes.options?.C || orig.options?.C || "",
              ...(canon === "PART_2" ? {} : { D: aiRes.options?.D || orig.options?.D || "" }),
            },
            optionTranslations: aiRes.optionTranslations || orig.optionTranslations || null,
            correctAnswer: (aiRes.correctAnswer || orig.correctAnswer || "A").toUpperCase(),
            explanation: aiRes.explanation || orig.explanation || "",
            trapNote: aiRes.trapNote || orig.trapNote || null,
          };
          updatedMap.set(`${qNum}_${canon}`, mergedItem);
          const audioOkFlag = finalAudioUrl
            ? aiRes.mediaVerified
              ? aiRes.mediaVerified.audioOk
              : true
            : false;
          const imgOkFlag = finalImageUrl
            ? aiRes.mediaVerified
              ? aiRes.mediaVerified.imageOk
              : true
            : canon !== "PART_1";
          roundAuditMap[`${qNum}_${canon}`] = buildQuestionAuditEntry({
            item: mergedItem,
            canonPart: canon,
            audioStatus: !finalAudioUrl ? "missing" : audioOkFlag ? "file_verified" : "mismatch",
            imageStatus:
              canon === "PART_1"
                ? !finalImageUrl
                  ? "missing"
                  : imgOkFlag
                  ? "file_verified"
                  : "mismatch"
                : finalImageUrl
                ? imgOkFlag
                  ? "file_verified"
                  : "mismatch"
                : "na",
          });
          okCount++;
        }

        if (Object.keys(roundAuditMap).length > 0) {
          commitAuditEntries({ ...roundAuditMap });
        }

        if (verifiedBrokenUrls.length > 0 || verifiedOkUrls.length > 0) {
          setBrokenMediaSet((prev) => {
            const next = new Set(prev);
            for (const u of verifiedOkUrls) next.delete(u);
            for (const u of verifiedBrokenUrls) next.add(u);
            return next;
          });
        }

        // Cập nhật giao diện ngay lập tức trong 1 lần duy nhất (~1s!)
        if (updatedMap.size > 0) {
          setQuestions((prev) =>
            prev.map((item) => {
              const canon = resolveCanonicalPart(item.part, item.questionNum);
              return updatedMap.get(`${item.questionNum || 0}_${canon}`) ?? item;
            })
          );
        }
      }

      // 2. Nhóm câu cần Whisper nghe MP3 (gom nhóm theo audioUrl duy nhất để Part 3/4 chỉ nghe 1 lần cho 3 câu)
      const phase2TranscribedKeys = new Set<string>();
      const whisperTargets = targets
        .map((q) => {
          const canon = resolveCanonicalPart(q.part, q.questionNum);
          return updatedMap.get(`${q.questionNum || 0}_${canon}`) || q;
        })
        .filter((q) => {
          if (!q.audioUrl?.trim()) return false;
          const canon = resolveCanonicalPart(q.part, q.questionNum);
          const hasOpts = Boolean(q.options?.A?.trim() && q.options?.B?.trim() && q.options?.C?.trim());
          const hasTranscript = Boolean(q.transcript?.trim());
          const isPart1Or2 = canon === "PART_1" || canon === "PART_2";
          const isMismatched =
            isPart1Or2 && isListeningTranscriptMismatchedWithOptions(q.transcript, q.options);
          const allowLongMissingTranscript = isSingleLongPartScope || deepVerifyPart234Audio;
          return (
            forceRetranscribeAudio ||
            !hasOpts ||
            isMismatched ||
            (!hasTranscript && (isPart1Or2 || allowLongMissingTranscript))
          );
        });

      if (whisperTargets.length > 0 && !aiAbortRef.current) {
        const groupedByAudio = new Map<string, MockTestImportQuestionInput[]>();
        for (const item of whisperTargets) {
          const urlKey = (item.audioUrl || "").trim();
          const bucket = groupedByAudio.get(urlKey) || [];
          bucket.push(item);
          groupedByAudio.set(urlKey, bucket);
        }

        const uniqueAudioEntries = Array.from(groupedByAudio.entries());
        const transcribedItems: Array<{
          orig: MockTestImportQuestionInput;
          qNum: number;
          canonPart: MockImportPartKey;
          fullTranscript: string;
        }> = [];

        for (let gIdx = 0; gIdx < uniqueAudioEntries.length; gIdx++) {
          if (aiAbortRef.current) break;
          const [audioUrl, groupQs] = uniqueAudioEntries[gIdx];
          const nextAudioUrl = uniqueAudioEntries[gIdx + 1]?.[0];
          if (nextAudioUrl) {
            const cleanNext = nextAudioUrl.split("#")[0].trim();
            if (cleanNext) void fetch(cleanNext).catch(() => {});
          }
          const labelNums = groupQs.map((x) => x.questionNum || 0).filter(Boolean).join(", ");
          const prefix = `[Whisper ${gIdx + 1}/${uniqueAudioEntries.length} · Câu ${labelNums}] `;
          try {
            const stt = await transcribeAudioWithWhisperInBrowser(
              audioUrl,
              (msg) => setAiStatusSmooth(`${prefix}${msg}`)
            );
            const heard = stt.fullTranscript.trim();
            for (const orig of groupQs) {
              const qNum = orig.questionNum || 1;
              const canonPart = resolveCanonicalPart(orig.part, qNum);
              transcribedItems.push({
                orig,
                qNum,
                canonPart,
                fullTranscript: heard || orig.transcript || "",
              });
            }
          } catch (err) {
            failCount += groupQs.length;
            setAiStatusSmooth(
              `${prefix}Bỏ qua (${err instanceof Error ? err.message : "Lỗi đọc audio"})`,
              true
            );
          }
          await yieldToUiFrame();
        }

        if (transcribedItems.length > 0 && !aiAbortRef.current) {
          const wBatch = await requestBatchAiListeningSync(
            transcribedItems.map(({ orig, qNum, canonPart, fullTranscript }) => ({
              questionNum: qNum,
              part: displayPartLabel(canonPart),
              transcript: fullTranscript,
              question: canonPart === "PART_3" || canonPart === "PART_4" ? orig.questionText : undefined,
              options: canonPart === "PART_3" || canonPart === "PART_4" ? orig.options : undefined,
              correctAnswer: orig.correctAnswer,
              autoDetectAnswer: !initiallyCuratedKeys.has(`${qNum}_${canonPart}`),
              audioUrl: orig.audioUrl || null,
              imageUrl: orig.imageUrl || null,
            })),
            yearHint
          );
          const wByNum = new Map(wBatch.items.map((r) => [r.questionNum, r]));
          const wMap = new Map<string, MockTestImportQuestionInput>();

          for (const { orig, qNum, canonPart } of transcribedItems) {
            const aiRes = wByNum.get(qNum);
            if (!aiRes) {
              failCount++;
              continue;
            }
            const mergedWItem: MockTestImportQuestionInput = {
              ...orig,
              audioUrl: aiRes.audioUrl || orig.audioUrl || null,
              imageUrl: aiRes.imageUrl || orig.imageUrl || null,
              questionText: aiRes.question?.trim() || orig.questionText || `Question ${qNum}`,
              transcript: aiRes.transcript || orig.transcript || null,
              translation: aiRes.vietnameseTranslation || orig.translation || null,
              options: {
                A: aiRes.options?.A || orig.options?.A || "",
                B: aiRes.options?.B || orig.options?.B || "",
                C: aiRes.options?.C || orig.options?.C || "",
                ...(canonPart === "PART_2" ? {} : { D: aiRes.options?.D || orig.options?.D || "" }),
              },
              optionTranslations: aiRes.optionTranslations || orig.optionTranslations || null,
              correctAnswer: (aiRes.correctAnswer || orig.correctAnswer || "A").toUpperCase(),
              explanation: aiRes.explanation || orig.explanation || "",
              trapNote: aiRes.trapNote || orig.trapNote || null,
            };
            wMap.set(`${qNum}_${canonPart}`, mergedWItem);
            updatedMap.set(`${qNum}_${canonPart}`, mergedWItem);
            phase2TranscribedKeys.add(`${qNum}_${canonPart}`);
            commitAuditEntries({
              [`${qNum}_${canonPart}`]: buildQuestionAuditEntry({
                item: mergedWItem,
                canonPart,
                audioStatus: "repaired",
              }),
            });
          }

          if (wMap.size > 0) {
            setQuestions((prev) =>
              prev.map((item) => {
                const canon = resolveCanonicalPart(item.part, item.questionNum);
                return wMap.get(`${item.questionNum || 0}_${canon}`) ?? item;
              })
            );
          }
        }
      }

      // 3. Tự động Xem Ảnh + Nghe đối chiếu Âm thanh cho các câu Part 1 (kèm Tự ghép lại ảnh nếu bị tráo)
      let p1MatchedCount = 0;
      let p1RepairedFromAudioCount = 0;
      let p1SwappedFixedCount = 0;
      const p1MismatchNums: number[] = [];
      const p1ToolErrors: string[] = [];

      if (!aiAbortRef.current) {
        const p1Targets = targets.filter(
          (q) =>
            resolveCanonicalPart(q.part, q.questionNum) === "PART_1" &&
            Boolean(q.imageUrl?.trim()) &&
            Boolean(
              (q.options?.A?.trim() && q.options?.B?.trim() && q.options?.C?.trim()) ||
                q.audioUrl?.trim()
            )
        );
        const rematchEntries: Array<{
          qNum: number;
          question: ReturnType<typeof mockQuestionToDictationInput>;
          matchedCleanly: boolean;
          mismatched: boolean;
          curItem: MockTestImportQuestionInput;
        }> = [];

        let p1ChangedAny = false;
        const p1AuditBatch: Record<string, ListeningQuestionAiAudit> = {};

        for (let i = 0; i < p1Targets.length; i++) {
          if (aiAbortRef.current) break;
          const p1 = p1Targets[i];
          const qNum = p1.questionNum || i + 1;
          const canon = "PART_1";
          const curItem = updatedMap.get(`${qNum}_${canon}`) || p1;
          if (!curItem.imageUrl?.trim()) continue;
          const alreadyTranscribedInPhase2 = phase2TranscribedKeys.has(`${qNum}_PART_1`);
          const nextP1Img = p1Targets[i + 1]?.imageUrl?.split("#")[0]?.trim();
          if (nextP1Img) void fetch(nextP1Img).catch(() => {});
          const shouldAudioVerifyP1 = Boolean(
            !alreadyTranscribedInPhase2 &&
              curItem.audioUrl?.trim() &&
              (forceRetranscribeAudio || deepVerifyPart234Audio)
          );
          setAiStatusSmooth(
            `[Xem ảnh + Khớp Audio Part 1 (${i + 1}/${p1Targets.length}) · Câu ${qNum}] Đang đối chiếu...`,
            true
          );
          const syncRes = await runPart1VisionAndAudioSyncForItem(
            curItem,
            qNum,
            false,
            (msg) =>
              setAiStatusSmooth(
                `[Xem ảnh + Khớp Audio Part 1 (${i + 1}/${p1Targets.length}) · Câu ${qNum}] ${msg}`
              ),
            shouldAudioVerifyP1,
            alreadyTranscribedInPhase2
          );
          if (syncRes.visionError && !p1ToolErrors.includes(syncRes.visionError)) {
            p1ToolErrors.push(syncRes.visionError);
          }
          if (syncRes.audioError && !p1ToolErrors.includes(syncRes.audioError)) {
            p1ToolErrors.push(syncRes.audioError);
          }
          if (syncRes.matched) p1MatchedCount++;
          if (syncRes.repairedFromAudio) p1RepairedFromAudioCount++;
          if (syncRes.mismatched) p1MismatchNums.push(qNum);

          const nextRowItem =
            syncRes.matched || syncRes.mismatched || syncRes.repairedFromAudio
              ? syncRes.updated
              : curItem;
          if (syncRes.matched || syncRes.mismatched || syncRes.repairedFromAudio) {
            p1ChangedAny = true;
          }
          updatedMap.set(`${qNum}_PART_1`, nextRowItem);
          rematchEntries.push({
            qNum,
            question: mockQuestionToDictationInput(nextRowItem, qNum - 1),
            matchedCleanly: syncRes.matched && !syncRes.mismatched,
            mismatched: syncRes.mismatched,
            curItem: nextRowItem,
          });

          p1AuditBatch[`${qNum}_PART_1`] = buildQuestionAuditEntry({
            item: nextRowItem,
            canonPart: "PART_1",
            audioStatus:
              syncRes.repairedFromAudio || alreadyTranscribedInPhase2
                ? "repaired"
                : nextRowItem.audioUrl?.trim()
                ? syncRes.audioError
                  ? "mismatch"
                  : shouldAudioVerifyP1
                  ? "matched"
                  : "file_verified"
                : "missing",
            imageStatus: syncRes.mismatched
              ? "mismatch"
              : syncRes.matched
              ? "matched"
              : "file_verified",
            imageConfidencePercent: syncRes.confidencePercent || undefined,
            answerStatus: syncRes.mismatched
              ? "needs_review"
              : syncRes.matched
              ? "verified"
              : initiallyCuratedKeys.has(`${qNum}_PART_1`)
              ? "verified"
              : "low_confidence",
          });
          await yieldToUiFrame();
        }

        if (Object.keys(p1AuditBatch).length > 0) {
          commitAuditEntries(p1AuditBatch);
        }
        if (p1ChangedAny) {
          setQuestions((prev) =>
            prev.map((item) => {
              const canon = resolveCanonicalPart(item.part, item.questionNum);
              return canon === "PART_1"
                ? updatedMap.get(`${item.questionNum || 0}_PART_1`) ?? item
                : item;
            })
          );
        }

        // Thử ghép chéo lại ảnh giữa các câu Part 1 bị lệch (nếu ảnh bị tráo thứ tự trong đề)
        if (!aiAbortRef.current && rematchEntries.some((r) => r.mismatched)) {
          const extraImgs = uploadedMedia
            .filter((m) => m.mediaType === "image")
            .map((m) => m.url);
          const fixes = await rematchPart1MismatchedImages({
            entries: rematchEntries.map((r) => ({
              qNum: r.qNum,
              question: r.question,
              matchedCleanly: r.matchedCleanly,
              mismatched: r.mismatched,
            })),
            extraImagePool: extraImgs,
            onProgress: setAiListeningStatus,
          });
          for (const fix of fixes) {
            const matchEntry = rematchEntries.find((r) => r.qNum === fix.qNum);
            if (!matchEntry) continue;
            p1SwappedFixedCount++;
            p1MatchedCount++;
            const idxM = p1MismatchNums.indexOf(fix.qNum);
            if (idxM !== -1) p1MismatchNums.splice(idxM, 1);
            const fixedItem: MockTestImportQuestionInput = {
              ...matchEntry.curItem,
              imageUrl: fix.updatedImageUrl,
              correctAnswer: fix.bestKey,
              explanation: fix.explanation,
              trapNote: null,
            };
            updatedMap.set(`${fix.qNum}_PART_1`, fixedItem);
            setQuestions((prev) =>
              prev.map((item) =>
                item.questionNum === fix.qNum &&
                resolveCanonicalPart(item.part, item.questionNum) === "PART_1"
                  ? fixedItem
                  : item
              )
            );
            commitAuditEntries({
              [`${fix.qNum}_PART_1`]: buildQuestionAuditEntry({
                item: fixedItem,
                canonPart: "PART_1",
                audioStatus: "matched",
                imageStatus: "swapped_fixed",
                imageConfidencePercent: fix.confidencePercent,
                answerStatus: "verified",
                note: "Tự động tìm & ghép lại đúng ảnh khớp Audio",
              }),
            });
          }
        }
      }

      // 4. Test chéo MP3 thực tế cho Part 2, 3, 4 (gom nhóm theo audioUrl duy nhất để Part 3/4 kiểm tra siêu tốc, rồi batch sửa lỗi 1 lần)
      let p234MatchedCount = 0;
      let p234RepairedCount = 0;
      let p234MismatchCount = 0;

      if (deepVerifyPart234Audio && !aiAbortRef.current) {
        const p234Targets = targets.filter((q) => {
          const canon = resolveCanonicalPart(q.part, q.questionNum);
          return canon !== "PART_1" && Boolean(q.audioUrl?.trim());
        });

        const groupedP234 = new Map<
          string,
          Array<{ curItem: MockTestImportQuestionInput; qNum: number; canon: MockImportPartKey }>
        >();
        for (let i = 0; i < p234Targets.length; i++) {
          const rawQ = p234Targets[i];
          const qNum = rawQ.questionNum || i + 1;
          const canon = resolveCanonicalPart(rawQ.part, qNum);
          const curItem = updatedMap.get(`${qNum}_${canon}`) || rawQ;
          const cleanAudio = (curItem.audioUrl || "").trim();
          if (!cleanAudio) continue;
          const bucket = groupedP234.get(cleanAudio) || [];
          bucket.push({ curItem, qNum, canon });
          groupedP234.set(cleanAudio, bucket);
        }

        const p234Groups = Array.from(groupedP234.entries());
        const pendingRepairs: Array<{
          curItem: MockTestImportQuestionInput;
          qNum: number;
          canon: MockImportPartKey;
          fullHeard: string;
          similarityPercent: number;
        }> = [];

        for (let gIdx = 0; gIdx < p234Groups.length; gIdx++) {
          if (aiAbortRef.current) break;
          const [audioUrl, groupSiblings] = p234Groups[gIdx];
          const groupQNumsLabel = groupSiblings.map((s) => s.qNum).join(", ");
          const firstCanon = groupSiblings[0].canon;
          const pLabel = displayPartLabel(firstCanon) as "Part 2" | "Part 3" | "Part 4";
          const isLongPart = pLabel === "Part 3" || pLabel === "Part 4";
          const prefix = `[Test MP3 ${gIdx + 1}/${p234Groups.length} · Câu ${groupQNumsLabel} (${pLabel})] `;

          if (groupSiblings.every((s) => phase2TranscribedKeys.has(`${s.qNum}_${s.canon}`))) {
            const batchEntries: Record<string, ListeningQuestionAiAudit> = {};
            for (const s of groupSiblings) {
              p234RepairedCount++;
              batchEntries[`${s.qNum}_${s.canon}`] = buildQuestionAuditEntry({
                item: s.curItem,
                canonPart: s.canon,
                audioStatus: "repaired",
                audioSimilarityPercent: 100,
              });
            }
            commitAuditEntries(batchEntries);
            continue;
          }

          try {
            const nextGroupAudio = p234Groups[gIdx + 1]?.[0]?.split("#")[0]?.trim();
            if (nextGroupAudio) void fetch(nextGroupAudio).catch(() => {});
            const probeUrl = isLongPart ? buildFastAudioProbeUrl(audioUrl, 14) : audioUrl;
            setAiStatusSmooth(`${prefix}Đang kiểm tra MP3...`, true);
            const sttProbe = await transcribeAudioWithWhisperInBrowser(probeUrl, (msg) =>
              setAiStatusSmooth(`${prefix}${msg}`)
            );
            const heardProbe = sttProbe.fullTranscript.trim();

            const mismatchedSiblings: Array<{
              curItem: MockTestImportQuestionInput;
              qNum: number;
              canon: MockImportPartKey;
              similarityPercent: number;
            }> = [];
            const matchedAuditBatch: Record<string, ListeningQuestionAiAudit> = {};

            for (const s of groupSiblings) {
              const sLabel = displayPartLabel(s.canon) as "Part 2" | "Part 3" | "Part 4";
              const cmp = compareHeardAudioWithQuestionContent({
                part: sLabel,
                heardTranscript: heardProbe,
                importedTranscript: s.curItem.transcript || "",
                questionText: s.curItem.questionText,
                options: s.curItem.options,
              });
              if (cmp.status === "matched") {
                p234MatchedCount++;
                matchedAuditBatch[`${s.qNum}_${s.canon}`] = buildQuestionAuditEntry({
                  item: s.curItem,
                  canonPart: s.canon,
                  audioStatus: "matched",
                  audioSimilarityPercent: cmp.similarityPercent,
                });
              } else {
                mismatchedSiblings.push({
                  ...s,
                  similarityPercent: cmp.similarityPercent,
                });
              }
            }

            if (Object.keys(matchedAuditBatch).length > 0) {
              commitAuditEntries(matchedAuditBatch);
            }

            if (mismatchedSiblings.length > 0) {
              let fullHeard = heardProbe;
              if (isLongPart && probeUrl !== audioUrl) {
                const fullStt = await transcribeAudioWithWhisperInBrowser(audioUrl, (m) =>
                  setAiStatusSmooth(`${prefix}[Nghe đầy đủ đoạn lệch] ${m}`)
                );
                if (fullStt.fullTranscript.trim()) {
                  fullHeard = fullStt.fullTranscript.trim();
                }
              }

              if (!fullHeard) {
                const missBatch: Record<string, ListeningQuestionAiAudit> = {};
                for (const s of mismatchedSiblings) {
                  p234MismatchCount++;
                  missBatch[`${s.qNum}_${s.canon}`] = buildQuestionAuditEntry({
                    item: s.curItem,
                    canonPart: s.canon,
                    audioStatus: "mismatch",
                    audioSimilarityPercent: s.similarityPercent,
                    answerStatus: "needs_review",
                  });
                }
                commitAuditEntries(missBatch);
              } else {
                for (const s of mismatchedSiblings) {
                  pendingRepairs.push({
                    curItem: s.curItem,
                    qNum: s.qNum,
                    canon: s.canon,
                    fullHeard,
                    similarityPercent: s.similarityPercent,
                  });
                }
              }
            }
          } catch {
            const errBatch: Record<string, ListeningQuestionAiAudit> = {};
            for (const s of groupSiblings) {
              p234MismatchCount++;
              errBatch[`${s.qNum}_${s.canon}`] = buildQuestionAuditEntry({
                item: s.curItem,
                canonPart: s.canon,
                audioStatus: "mismatch",
                answerStatus: "needs_review",
              });
            }
            commitAuditEntries(errBatch);
          }
          await yieldToUiFrame();
        }

        if (pendingRepairs.length > 0 && !aiAbortRef.current) {
          setAiListeningStatus(
            `⚡ Đang chuẩn hóa & dịch đồng loạt ${pendingRepairs.length} câu phát hiện lệch MP3...`
          );
          const repairBatchRes = await requestBatchAiListeningSync(
            pendingRepairs.map(({ curItem, qNum, canon, fullHeard }) => {
              const sLabel = displayPartLabel(canon);
              const isLong = canon === "PART_3" || canon === "PART_4";
              const hasCurated = initiallyCuratedKeys.has(`${qNum}_${canon}`);
              return {
                questionNum: qNum,
                part: sLabel,
                transcript: fullHeard,
                question: isLong ? curItem.questionText : undefined,
                options: isLong ? curItem.options : undefined,
                correctAnswer: hasCurated ? curItem.correctAnswer : undefined,
                autoDetectAnswer: !(isLong && hasCurated),
                forceRedetectAnswer: !hasCurated || canon === "PART_2",
                audioUrl: curItem.audioUrl || null,
                imageUrl: curItem.imageUrl || null,
              };
            }),
            yearHint
          );

          const resByQNum = new Map(
            repairBatchRes.items.map((r) => [r.questionNum, r])
          );
          const repairedStateMap = new Map<string, MockTestImportQuestionInput>();
          const repairedAuditBatch: Record<string, ListeningQuestionAiAudit> = {};

          for (const { curItem, qNum, canon, similarityPercent } of pendingRepairs) {
            const aiRes = resByQNum.get(qNum);
            if (!aiRes) {
              p234MismatchCount++;
              repairedAuditBatch[`${qNum}_${canon}`] = buildQuestionAuditEntry({
                item: curItem,
                canonPart: canon,
                audioStatus: "mismatch",
                audioSimilarityPercent: similarityPercent,
                answerStatus: "needs_review",
              });
              continue;
            }
            p234RepairedCount++;
            const fixedItem: MockTestImportQuestionInput = {
              ...curItem,
              transcript: aiRes.transcript || curItem.transcript || null,
              translation: aiRes.vietnameseTranslation || curItem.translation || null,
              questionText:
                canon === "PART_2"
                  ? aiRes.question || curItem.questionText
                  : curItem.questionText,
              options: {
                A: aiRes.options?.A || curItem.options?.A || "",
                B: aiRes.options?.B || curItem.options?.B || "",
                C: aiRes.options?.C || curItem.options?.C || "",
                ...(canon === "PART_2"
                  ? {}
                  : { D: aiRes.options?.D || curItem.options?.D || "" }),
              },
              optionTranslations: aiRes.optionTranslations || curItem.optionTranslations || null,
              correctAnswer: (aiRes.correctAnswer || curItem.correctAnswer || "A").toUpperCase(),
              explanation: aiRes.explanation || curItem.explanation || "",
              trapNote: aiRes.trapNote || curItem.trapNote || null,
            };
            repairedStateMap.set(`${qNum}_${canon}`, fixedItem);
            updatedMap.set(`${qNum}_${canon}`, fixedItem);
            repairedAuditBatch[`${qNum}_${canon}`] = buildQuestionAuditEntry({
              item: fixedItem,
              canonPart: canon,
              audioStatus: "repaired",
              audioSimilarityPercent: similarityPercent,
            });
          }

          if (repairedStateMap.size > 0) {
            setQuestions((prev) =>
              prev.map((item) => {
                const canon = resolveCanonicalPart(item.part, item.questionNum);
                return repairedStateMap.get(`${item.questionNum || 0}_${canon}`) ?? item;
              })
            );
          }
          if (Object.keys(repairedAuditBatch).length > 0) {
            commitAuditEntries(repairedAuditBatch);
          }
        }
      }

      const elapsedSec = ((performance.now() - startedAt) / 1000).toFixed(1);
      const p1SummaryNote =
        p1MatchedCount > 0 || p1MismatchNums.length > 0 || p1RepairedFromAudioCount > 0
          ? ` · Part 1: ${p1MatchedCount} câu khớp Ảnh & Audio${
              p1RepairedFromAudioCount > 0
                ? ` (${p1RepairedFromAudioCount} câu tự nghe lại MP3 sửa khớp)`
                : ""
            }${
              p1SwappedFixedCount > 0
                ? `, tự ghép lại ${p1SwappedFixedCount} ảnh`
                : ""
            }${
              p1MismatchNums.length > 0
                ? `, ⚠️ lệch ảnh câu ${p1MismatchNums.join(", ")}`
                : ""
            }`
          : p1ToolErrors.length > 0
          ? ` · ⚠️ Chưa chạy được AI Vision/Whisper Part 1 (${p1ToolErrors[0]})`
          : "";
      const p234AuditNote = deepVerifyPart234Audio
        ? ` · P2–4 Test MP3: ${p234MatchedCount} khớp, ${p234RepairedCount} tự sửa theo MP3${
            p234MismatchCount > 0 ? `, ⚠️ ${p234MismatchCount} lệch MP3` : ""
          }`
        : "";
      let mergedReadingNote = "";
      if (!aiAbortRef.current && okCount > 0) {
        const curSnap = questions.map((item) => {
          const canon = resolveCanonicalPart(item.part, item.questionNum);
          return updatedMap.get(`${item.questionNum || 0}_${canon}`) ?? item;
        });
        const curCheck = validateSevenPartCompleteness(curSnap);
        const curRcCount =
          curCheck.partCounts.PART_5 + curCheck.partCounts.PART_6 + curCheck.partCounts.PART_7;
        const curLcCount =
          curCheck.partCounts.PART_1 +
          curCheck.partCounts.PART_2 +
          curCheck.partCounts.PART_3 +
          curCheck.partCounts.PART_4;

        if (curLcCount > 0 && curRcCount < 100) {
          const mergeRes = await autoAssembleMissingReadingParts(curSnap, true);
          if (mergeRes && mergeRes.addedCount > 0) {
            mergedReadingNote = ` · 🧩 Đã tự gộp ${mergeRes.listeningTotal} câu Nghe + ${mergeRes.readingTotal} câu Đọc (Part 5–7) = ${mergeRes.totalQuestions} câu`;
          }
        } else if (curLcCount >= 100 && curRcCount >= 100) {
          mergedReadingNote = ` · 🧩 Đủ bộ đề ${curLcCount} câu Nghe + ${curRcCount} câu Đọc (Part 5–7) = ${curCheck.totalQuestions} câu`;
        }
      }

      const summaryMsg = aiAbortRef.current
        ? `Đã dừng AI Listening sau ${elapsedSec}s: hoàn tất ${okCount}/${targets.length} câu (${failCount} lỗi).`
        : `⚡ Xong trong ${elapsedSec}s: AI đã test & đồng bộ ${okCount}/${targets.length} câu Listening${p1SummaryNote}${p234AuditNote}${mergedReadingNote}${
            failCount > 0 ? ` (${failCount} câu bị lỗi)` : ""
          }!`;
      setAiListeningStatus(summaryMsg);
      if ((p1MismatchNums.length > 0 && okCount === 0) || (p1ToolErrors.length > 0 && p1MatchedCount === 0 && okCount === 0)) {
        showErrorBanner(summaryMsg);
      } else if (p1ToolErrors.length > 0) {
        setSuccessMsg(summaryMsg);
        showErrorBanner(`Đồng bộ text xong, nhưng AI Vision/Whisper trình duyệt gặp lỗi: ${p1ToolErrors[0]}`);
      } else if (okCount > 0) {
        setSuccessMsg(summaryMsg);
        triggerToast(summaryMsg);
      } else if (failCount > 0) {
        showErrorBanner(summaryMsg);
      }
    } finally {
      setAiListeningBusy(false);
    }
  };

  const handleRunPart1VisionBatch = async () => {
    if (aiListeningBusy || aiSingleNum !== null) return;
    const p1Targets = questions.filter(
      (q) =>
        resolveCanonicalPart(q.part, q.questionNum) === "PART_1" &&
        Boolean(q.imageUrl?.trim()) &&
        Boolean(
          (q.options?.A?.trim() && q.options?.B?.trim() && q.options?.C?.trim()) ||
            q.audioUrl?.trim()
        )
    );
    if (p1Targets.length === 0) {
      showErrorBanner("Chưa có câu Part 1 nào có Ảnh kèm Audio hoặc A/B/C/D để AI xem ảnh & khớp âm thanh.");
      return;
    }

    aiAbortRef.current = false;
    setAiListeningBusy(true);
    setErrorMsg(null);
    const startedAt = performance.now();
    let matchedCount = 0;
    let repairedCount = 0;
    let swappedFixedCount = 0;
    const mismatchQuestions: number[] = [];
    const batchErrors: string[] = [];
    const rematchEntries: Array<{
      qNum: number;
      question: ReturnType<typeof mockQuestionToDictationInput>;
      matchedCleanly: boolean;
      mismatched: boolean;
      curItem: MockTestImportQuestionInput;
    }> = [];

    try {
      const p1UpdatedRows = new Map<number, MockTestImportQuestionInput>();
      const p1AuditBatch: Record<string, ListeningQuestionAiAudit> = {};

      for (let i = 0; i < p1Targets.length; i++) {
        if (aiAbortRef.current) break;
        const p1 = p1Targets[i];
        const qNum = p1.questionNum || i + 1;
        setAiStatusSmooth(
          `[Nghe MP3 + Soi tranh ${i + 1}/${p1Targets.length} · Câu ${qNum}] Đang đối chiếu...`,
          true
        );
        const syncRes = await runPart1VisionAndAudioSyncForItem(
          p1,
          qNum,
          false,
          (msg) => setAiStatusSmooth(`[Nghe MP3 + Soi tranh ${i + 1}/${p1Targets.length} · Câu ${qNum}] ${msg}`),
          Boolean(p1.audioUrl?.trim())
        );
        if (syncRes.visionError && !batchErrors.includes(syncRes.visionError)) {
          batchErrors.push(syncRes.visionError);
        }
        if (syncRes.audioError && !batchErrors.includes(syncRes.audioError)) {
          batchErrors.push(syncRes.audioError);
        }
        if (syncRes.matched) matchedCount++;
        if (syncRes.repairedFromAudio) repairedCount++;
        if (syncRes.mismatched) mismatchQuestions.push(qNum);
        const nextRow =
          syncRes.matched || syncRes.mismatched || syncRes.repairedFromAudio
            ? syncRes.updated
            : p1;
        if (syncRes.matched || syncRes.mismatched || syncRes.repairedFromAudio) {
          p1UpdatedRows.set(p1.questionNum || qNum, nextRow);
        }
        rematchEntries.push({
          qNum,
          question: mockQuestionToDictationInput(nextRow, qNum - 1),
          matchedCleanly: syncRes.matched && !syncRes.mismatched,
          mismatched: syncRes.mismatched,
          curItem: nextRow,
        });
        p1AuditBatch[`${qNum}_PART_1`] = buildQuestionAuditEntry({
          item: nextRow,
          canonPart: "PART_1",
          audioStatus: syncRes.repairedFromAudio
            ? "repaired"
            : nextRow.audioUrl?.trim()
            ? !syncRes.audioError
              ? "matched"
              : "mismatch"
            : "missing",
          imageStatus: syncRes.mismatched
            ? "mismatch"
            : syncRes.matched
            ? "matched"
            : "file_verified",
          imageConfidencePercent: syncRes.confidencePercent || undefined,
          answerStatus: syncRes.mismatched
            ? "needs_review"
            : syncRes.matched
            ? "verified"
            : "low_confidence",
        });
        await yieldToUiFrame();
      }

      if (p1UpdatedRows.size > 0) {
        setQuestions((prev) =>
          prev.map((item) => {
            const canon = resolveCanonicalPart(item.part, item.questionNum);
            if (canon !== "PART_1") return item;
            return p1UpdatedRows.get(item.questionNum || 0) ?? item;
          })
        );
      }
      if (Object.keys(p1AuditBatch).length > 0) {
        setAiAuditMap((prev) => ({ ...prev, ...p1AuditBatch }));
      }

      if (!aiAbortRef.current && rematchEntries.some((r) => r.mismatched)) {
        const extraImgs = uploadedMedia.filter((m) => m.mediaType === "image").map((m) => m.url);
        const fixes = await rematchPart1MismatchedImages({
          entries: rematchEntries.map((r) => ({
            qNum: r.qNum,
            question: r.question,
            matchedCleanly: r.matchedCleanly,
            mismatched: r.mismatched,
          })),
          extraImagePool: extraImgs,
          onProgress: setAiListeningStatus,
        });
        for (const fix of fixes) {
          const matchEntry = rematchEntries.find((r) => r.qNum === fix.qNum);
          if (!matchEntry) continue;
          swappedFixedCount++;
          matchedCount++;
          const idxM = mismatchQuestions.indexOf(fix.qNum);
          if (idxM !== -1) mismatchQuestions.splice(idxM, 1);
          const fixedItem: MockTestImportQuestionInput = {
            ...matchEntry.curItem,
            imageUrl: fix.updatedImageUrl,
            correctAnswer: fix.bestKey,
            explanation: fix.explanation,
            trapNote: null,
          };
          setQuestions((prev) =>
            prev.map((item) =>
              item.questionNum === fix.qNum &&
              resolveCanonicalPart(item.part, item.questionNum) === "PART_1"
                ? fixedItem
                : item
            )
          );
          setAiAuditMap((prev) => ({
            ...prev,
            [`${fix.qNum}_PART_1`]: buildQuestionAuditEntry({
              item: fixedItem,
              canonPart: "PART_1",
              audioStatus: "matched",
              imageStatus: "swapped_fixed",
              imageConfidencePercent: fix.confidencePercent,
              answerStatus: "verified",
            }),
          }));
        }
      }

      const elapsedSec = ((performance.now() - startedAt) / 1000).toFixed(1);
      if (batchErrors.length > 0 && matchedCount === 0 && mismatchQuestions.length === 0) {
        const errBanner = `⚠️ Không thể tải hoặc chạy AI Vision/Whisper Part 1 (${batchErrors[0]}). Hãy kiểm tra kết nối mạng tới CDN HuggingFace.`;
        setAiListeningStatus(errBanner);
        showErrorBanner(errBanner);
      } else if (mismatchQuestions.length > 0) {
        const warnMsg = `⚠️ Phát hiện ${mismatchQuestions.length} câu Part 1 (${mismatchQuestions
          .map((n) => `Câu ${n}`)
          .join(", ")}) có Ảnh KHÔNG KHỚP với 4 đáp án Audio${
          repairedCount > 0 ? ` (đã nghe lại MP3 cho ${repairedCount} câu)` : ""
        }${
          swappedFixedCount > 0 ? ` · đã tự ghép lại ${swappedFixedCount} ảnh` : ""
        } — vui lòng kiểm tra/đổi ảnh đúng (${matchedCount} câu khớp ảnh trong ${elapsedSec}s).`;
        setAiListeningStatus(warnMsg);
        showErrorBanner(warnMsg);
      } else {
        const doneMsg = `🖼️🎙️ AI đã nghe MP3 & xem ảnh đối chiếu xong ${matchedCount}/${p1Targets.length} câu Part 1 trong ${elapsedSec}s${
          repairedCount > 0 ? ` (tự nghe lại MP3 chỉnh khớp ${repairedCount} câu)` : ""
        }${swappedFixedCount > 0 ? ` · tự ghép lại ${swappedFixedCount} ảnh` : ""}!`;
        setAiListeningStatus(doneMsg);
        setSuccessMsg(doneMsg);
        triggerToast(doneMsg);
      }
    } catch (err) {
      showErrorBanner(err instanceof Error ? err.message : "Lỗi khi tải/chạy AI Vision Part 1.");
    } finally {
      setAiListeningBusy(false);
    }
  };

  const handleRunAiForSingleMockQuestion = async (
    targetItem: MockTestImportQuestionInput,
    forceRetranscribeAudio = true
  ) => {
    if (aiListeningBusy || aiSingleNum !== null) return;
    const qNum = targetItem.questionNum || 1;
    const canonPart = resolveCanonicalPart(targetItem.part, qNum);
    setAiSingleNum(qNum);
    setErrorMsg(null);
    try {
      const dictInput = mockQuestionToDictationInput(targetItem, qNum - 1);
      const { updated, source } = await executeFullAiListeningPipeline({
        qIdx: qNum - 1,
        targetQ: dictInput,
        defaultPart: "ALL",
        prefixLabel: `[Câu ${qNum}] `,
        forceRetranscribeAudio,
        forceVisionMatching: canonPart === "PART_1" && Boolean(targetItem.imageUrl?.trim()),
        onProgress: (msg) => setAiListeningStatus(msg),
        onPartialTranscript: (partialTranscript) => {
          setQuestions((prev) =>
            prev.map((item) =>
              item.questionNum === targetItem.questionNum &&
              resolveCanonicalPart(item.part, item.questionNum) === canonPart
                ? { ...item, transcript: partialTranscript }
                : item
            )
          );
        },
      });
      const mergedSingle = mergeAiDictationIntoMockQuestion(targetItem, updated, canonPart);
      setQuestions((prev) =>
        prev.map((item) =>
          item.questionNum === targetItem.questionNum &&
          resolveCanonicalPart(item.part, item.questionNum) === canonPart
            ? mergedSingle
            : item
        )
      );
      const isP1Mismatch = Boolean(mergedSingle.trapNote?.includes("⚠️") || mergedSingle.explanation?.includes("⚠️ Cảnh báo lệch"));
      setAiAuditMap((prev) => ({
        ...prev,
        [`${qNum}_${canonPart}`]: buildQuestionAuditEntry({
          item: mergedSingle,
          canonPart,
          audioStatus: forceRetranscribeAudio && targetItem.audioUrl?.trim() ? "repaired" : targetItem.audioUrl?.trim() ? "matched" : "missing",
          imageStatus:
            canonPart === "PART_1"
              ? isP1Mismatch
                ? "mismatch"
                : mergedSingle.imageUrl?.trim()
                ? "matched"
                : "missing"
              : mergedSingle.imageUrl?.trim()
              ? "file_verified"
              : "na",
          answerStatus: isP1Mismatch ? "needs_review" : "verified",
        }),
      }));
      const doneMsg = `Câu ${qNum}: AI (${source}) đã tự nghe, đối chiếu ảnh & điền Transcript, A/B/C/D và Đáp án đúng [${updated.correctAnswer}]!`;
      setAiListeningStatus(doneMsg);
      triggerToast(doneMsg);
    } catch (err) {
      const errMsg = err instanceof Error ? err.message : `Lỗi chấm AI Câu ${qNum}.`;
      setAiListeningStatus(errMsg);
      showErrorBanner(errMsg);
    } finally {
      setAiSingleNum(null);
    }
  };

  const handleRunPart1VisionForMockQuestion = async (targetItem: MockTestImportQuestionInput) => {
    if (aiListeningBusy || aiSingleNum !== null) return;
    const qNum = targetItem.questionNum || 1;
    if (!targetItem.imageUrl?.trim()) {
      showErrorBanner(`Câu ${qNum} chưa có ảnh để chạy Chấm tranh AI.`);
      return;
    }
    const optA = targetItem.options?.A?.trim() || "";
    const optB = targetItem.options?.B?.trim() || "";
    const optC = targetItem.options?.C?.trim() || "";
    if ((!optA || !optB || !optC) && !targetItem.audioUrl?.trim()) {
      showErrorBanner(`Câu ${qNum} cần có sẵn các phương án (A)-(C) hoặc file Audio MP3 để AI đối chiếu với ảnh.`);
      return;
    }

    const canonPart = resolveCanonicalPart(targetItem.part, qNum);
    setAiSingleNum(qNum);
    setErrorMsg(null);
    try {
      const syncRes = await runPart1VisionAndAudioSyncForItem(
        targetItem,
        qNum,
        false,
        (msg) => setAiListeningStatus(`[Câu ${qNum}] ${msg}`),
        Boolean(targetItem.audioUrl?.trim())
      );
      if (syncRes.matched || syncRes.mismatched || syncRes.repairedFromAudio) {
        setQuestions((prev) =>
          prev.map((item) =>
            item.questionNum === targetItem.questionNum &&
            resolveCanonicalPart(item.part, item.questionNum) === canonPart
              ? syncRes.updated
              : item
          )
        );
        setAiAuditMap((prev) => ({
          ...prev,
          [`${qNum}_${canonPart}`]: buildQuestionAuditEntry({
            item: syncRes.updated,
            canonPart,
            audioStatus: syncRes.repairedFromAudio ? "repaired" : targetItem.audioUrl?.trim() ? "matched" : "missing",
            imageStatus: syncRes.mismatched ? "mismatch" : syncRes.matched ? "matched" : "file_verified",
            imageConfidencePercent: syncRes.confidencePercent || undefined,
            answerStatus: syncRes.mismatched ? "needs_review" : "verified",
          }),
        }));
        if (syncRes.mismatched) {
          const warnMsg = `⚠️ Câu ${qNum}: ${
            syncRes.mismatchReason || "Ảnh không khớp với 4 đáp án Audio"
          }. Đã giữ nguyên đáp án [${syncRes.updated.correctAnswer}]!`;
          setAiListeningStatus(warnMsg);
          showErrorBanner(warnMsg);
        } else if (syncRes.matched) {
          const doneMsg = `Câu ${qNum}: AI đã xem ảnh & Audio -> chọn đáp án ${syncRes.updated.correctAnswer} (${syncRes.confidencePercent}%)${
            syncRes.repairedFromAudio ? " · Đã nghe lại MP3 khớp nội dung" : ""
          }.`;
          setAiListeningStatus(doneMsg);
          triggerToast(doneMsg);
        }
      } else if (syncRes.visionError || syncRes.audioError) {
        const errText = syncRes.visionError || syncRes.audioError || `Không thể chấm tranh Câu ${qNum}.`;
        setAiListeningStatus(errText);
        showErrorBanner(errText);
      }
    } catch (err) {
      showErrorBanner(err instanceof Error ? err.message : `Lỗi Vision AI Câu ${qNum}.`);
    } finally {
      setAiSingleNum(null);
    }
  };

  const handleCreateListeningDraftsFromMediaAndAi = async () => {
    const drafts = buildListeningDraftQuestionsFromUploadedMedia(uploadedMedia, listeningPartScope);
    if (drafts.length === 0) {
      showErrorBanner("Hãy upload các file Audio MP3 (.mp3/.wav) trước khi tạo khung Listening bằng AI!");
      return;
    }
    const mode = listeningPartScope === "AUTO_ALL" ? "replace_listening" : "replace_listening_parts";
    mergeQuestionsByPart(drafts, mode);
    setAssemblySummary((prev) => [
      ...prev.filter((x) => !x.startsWith("Listening Media + AI")),
      `Listening Media + AI (${drafts.length} câu từ ${uploadedMedia.filter((m) => m.mediaType === "audio").length} MP3)`,
    ]);
    await handleRunAiForAllMockListening(drafts, true);
  };

  const handleParseCombinedFile = async (file: File | undefined) => {
    if (!file) return;
    setIsParsingFile(true);
    setErrorMsg(null);
    setSuccessMsg(null);
    try {
      const lower = file.name.toLowerCase();
      let loadedTitle = file.name.replace(/\.[^.]+$/, "").replace(/[_-]+/g, " ").trim();
      let parsedList: MockTestImportQuestionInput[] = [];
      let activeMediaList = uploadedMedia;

      if (lower.endsWith(".json")) {
        const json = JSON.parse(await file.text());
        const explicitFromTitleOrFile =
          /\b(202[0-9])\b/.test(`${title} ${file.name}`) ||
          /ets[_\s-]*(202[0-9])/i.test(`${title} ${file.name}`);
        const { year, testNumber } = extractYearAndTestFromText(
          title,
          file.name,
          hasManuallyPickedVol ? volId : undefined
        );
        const res = parseJsonSevenParts(json, file.name, "ALL", {
          year: explicitFromTitleOrFile || hasManuallyPickedVol ? year : undefined,
          testNumber,
          folderSlug: folderSlug.trim() || undefined,
        });
        if (res.title) loadedTitle = res.title;
        parsedList = res.questions;
        if (parsedList.length === 0) {
          const lcOnly = parseListeningJsonForMock(json, file.name, "AUTO_ALL", {
            year: explicitFromTitleOrFile || hasManuallyPickedVol ? year : undefined,
            testNumber,
            folderSlug: folderSlug.trim() || undefined,
          });
          if (lcOnly.title) loadedTitle = lcOnly.title;
          parsedList = lcOnly.questions;
        }
        if (parsedList.length === 0) {
          const rcOnly = parseReadingJsonForMock(json, file.name, "AUTO_ALL");
          if (rcOnly.title) loadedTitle = rcOnly.title;
          parsedList = rcOnly.questions;
        }
      } else if (lower.endsWith(".zip") || lower.endsWith(".xlsx") || lower.endsWith(".xls")) {
        const { year, testNumber } = extractYearAndTestFromText(
          title,
          file.name,
          hasManuallyPickedVol ? volId : undefined
        );
        const pkg = await uploadListeningPackageOrExcel(file, folderSlug.trim() || undefined);
        const pkgMedia = Array.isArray(pkg.mediaItems) ? pkg.mediaItems : [];
        if (pkgMedia.length > 0) {
          activeMediaList = mergeUploadedMediaList(uploadedMedia, pkgMedia);
          setUploadedMedia(activeMediaList);
          setSuccessMsg(
            `Đã giải nén ${pkgMedia.length} tệp MP3/Ảnh từ "${file.name}" vào /ets_2024_lc/${folderSlug.trim() || "uploads"}.`
          );
        }

        if (pkg.structuredRows.length > 0) {
          const sevenRes = parseJsonSevenParts(
            { title: loadedTitle, questions: pkg.structuredRows },
            file.name,
            "ALL",
            {
              year,
              testNumber,
              folderSlug: folderSlug.trim() || undefined,
            }
          );
          const lcOut = convertListeningRowsToMockQuestions(pkg.structuredRows, "AUTO_ALL", {
            title: loadedTitle,
            year,
            testNumber,
            folderSlug: folderSlug.trim() || undefined,
          });
          const hasReadingRows = sevenRes.questions.some((q) =>
            resolveCanonicalPart(q.part, q.questionNum).match(/PART_[5-7]/)
          );
          if (hasReadingRows) {
            const lcByNum = new Map(lcOut.questions.map((q) => [q.questionNum, q]));
            parsedList = sevenRes.questions.map((q) => {
              const p = resolveCanonicalPart(q.part, q.questionNum);
              if (p.match(/PART_[1-4]/) && lcByNum.has(q.questionNum)) {
                const lcItem = lcByNum.get(q.questionNum)!;
                return {
                  ...q,
                  audioUrl: lcItem.audioUrl || q.audioUrl,
                  imageUrl: lcItem.imageUrl || q.imageUrl,
                  transcript: lcItem.transcript || q.transcript,
                  translation: lcItem.translation || q.translation,
                  trapNote: lcItem.trapNote || q.trapNote,
                  optionTranslations: lcItem.optionTranslations || q.optionTranslations,
                };
              }
              return q;
            });
          } else {
            parsedList = lcOut.questions;
          }
        }

        if (parsedList.length === 0 && pkg.rawTextContent?.trim()) {
          const rawPkgText = pkg.rawTextContent.trim();
          setRawTextInput(rawPkgText);
          if (rawPkgText.startsWith("{") || rawPkgText.startsWith("[")) {
            try {
              const rawJson = JSON.parse(rawPkgText);
              const res = parseJsonSevenParts(rawJson, file.name, "ALL", {
                year,
                testNumber,
                folderSlug: folderSlug.trim() || undefined,
              });
              if (res.title) loadedTitle = res.title;
              parsedList = res.questions;
              if (parsedList.length === 0) {
                const lcOnly = parseListeningJsonForMock(rawJson, file.name, "AUTO_ALL", {
                  year,
                  testNumber,
                  folderSlug: folderSlug.trim() || undefined,
                });
                if (lcOnly.title) loadedTitle = lcOnly.title;
                parsedList = lcOnly.questions;
              }
            } catch {
              // fall through to raw text parsing
            }
          }
          if (parsedList.length === 0) {
            const csvListening = parseListeningCsvText(rawPkgText, file.name, "AUTO_ALL");
            const csvReading = parseReadingCsvText(rawPkgText, file.name, "AUTO_ALL");
            parsedList = [...csvListening.questions, ...csvReading.questions];
          }
          if (parsedList.length === 0) {
            parsedList = parseRawTextSevenParts(rawPkgText, "ALL");
          }
        }

        if (parsedList.length === 0 && (lower.endsWith(".xlsx") || lower.endsWith(".xls"))) {
          const rCard = await parseAdminReadingFile(file);
          if (rCard.title) loadedTitle = rCard.title;
          const rOutcome = normalizeSampleQuestionsToMockReading(rCard.sampleQuestions || [], {
            title: rCard.title,
            cardPassage: rCard.passageText,
            cardPassageVi: rCard.passageTextVi,
            cardPassages: rCard.passages,
            preferredScope: "AUTO_ALL",
          });
          parsedList = rOutcome.questions;
        }

        if (parsedList.length === 0 && pkgMedia.length > 0) {
          if (questions.length > 0) {
            const rebound = await applyMediaToQuestions(
              questions,
              activeMediaList,
              longAudioInfo,
              folderSlug,
              title || loadedTitle
            );
            setQuestions(rebound);
            setSuccessMsg(
              `Đã giải nén & tự động khớp ${pkgMedia.length} tệp Audio/Ảnh từ "${file.name}" vào bộ đề hiện tại!`
            );
            return;
          }
          parsedList = buildListeningDraftQuestionsFromUploadedMedia(pkgMedia, "AUTO_ALL");
        }
      } else if (lower.endsWith(".pdf") || lower.endsWith(".docx") || lower.endsWith(".doc")) {
        const rCard = await parseAdminReadingFile(file);
        if (rCard.title) loadedTitle = rCard.title;
        const rOutcome = normalizeSampleQuestionsToMockReading(rCard.sampleQuestions || [], {
          title: rCard.title,
          cardPassage: rCard.passageText,
          cardPassageVi: rCard.passageTextVi,
          cardPassages: rCard.passages,
          preferredScope: "AUTO_ALL",
        });
        parsedList = rOutcome.questions;
      } else if (lower.endsWith(".csv")) {
        const content = await file.text();
        setRawTextInput(content);
        const csvReading = parseReadingCsvText(content, file.name, "AUTO_ALL");
        const csvListening = parseListeningCsvText(content, file.name, "AUTO_ALL");
        parsedList = [...csvListening.questions, ...csvReading.questions];
        if (parsedList.length === 0) {
          parsedList = parseRawTextSevenParts(content, "ALL");
        }
      } else {
        const content = await file.text();
        setRawTextInput(content);
        parsedList = parseRawTextSevenParts(content, "ALL");
      }

      if (parsedList.length === 0) {
        showErrorBanner("Không tìm thấy câu hỏi TOEIC hợp lệ (Part 1 – Part 7) trong file vừa chọn.");
        return;
      }

      const resolvedTitle = title.trim() || loadedTitle;
      if (!title.trim()) setTitle(loadedTitle);
      if (!hasManuallyPickedVol && !initialEditTest) {
        const matchedVol = resolveCollectionIdByTitle(resolvedTitle || file.name);
        if (matchedVol) setVolId(matchedVol);
      }

      const withMedia = await applyMediaToQuestions(
        parsedList,
        activeMediaList,
        longAudioInfo,
        folderSlug,
        resolvedTitle || file.name
      );
      mergeQuestionsByPart(withMedia, "replace_all");
      setAssemblySummary([]);
      const check = validateSevenPartCompleteness(withMedia);
      if (!check.isAllSevenPresent) {
        showErrorBanner(formatMissingPartsError(check.missingParts));
      } else {
        setSuccessMsg(
          `Đã bóc tách thành công ${withMedia.length} câu hỏi đủ 7 Part từ "${file.name}"!`
        );
      }
    } catch (err) {
      showErrorBanner(err instanceof Error ? err.message : "Không thể đọc file đề thi.");
    } finally {
      setIsParsingFile(false);
    }
  };

  const handleParseListeningFile = async (file: File | undefined) => {
    if (!file) return;
    setIsParsingFile(true);
    setErrorMsg(null);
    setSuccessMsg(null);
    try {
      const lower = file.name.toLowerCase();
      const explicitFromTitleOrFile =
        /\b(202[0-9])\b/.test(`${title} ${file.name}`) ||
        /ets[_\s-]*(202[0-9])/i.test(`${title} ${file.name}`);
      const { year, testNumber } = extractYearAndTestFromText(
        title,
        file.name,
        hasManuallyPickedVol ? volId : undefined,
        volId
      );
      const baseTitle = file.name.replace(/\.[^.]+$/, "").replace(/[_-]+/g, " ").trim();
      let outcome: {
        title?: string;
        detectedParts: string[];
        questions: MockTestImportQuestionInput[];
        warnings: string[];
      } = { detectedParts: [], questions: [], warnings: [] };
      let activeMediaList = uploadedMedia;
      const resolvedFolderSlug = folderSlug;

      if (lower.endsWith(".json")) {
        const rawJson = JSON.parse(await file.text());
        outcome = parseListeningJsonForMock(rawJson, file.name, listeningPartScope, {
          year: explicitFromTitleOrFile || hasManuallyPickedVol ? year : undefined,
          testNumber,
          folderSlug: folderSlug.trim() || undefined,
        });
      } else if (lower.endsWith(".zip") || lower.endsWith(".xlsx") || lower.endsWith(".xls")) {
        const pkg = await uploadListeningPackageOrExcel(file, folderSlug.trim() || undefined);
        const pkgMedia = Array.isArray(pkg.mediaItems) ? pkg.mediaItems : [];
        if (pkgMedia.length > 0) {
          activeMediaList = mergeUploadedMediaList(uploadedMedia, pkgMedia);
          setUploadedMedia(activeMediaList);
        }

        if (pkg.structuredRows && pkg.structuredRows.length > 0) {
          outcome = convertListeningRowsToMockQuestions(
            pkg.structuredRows,
            listeningPartScope,
            {
              title: baseTitle,
              year: explicitFromTitleOrFile || hasManuallyPickedVol ? year : undefined,
              testNumber,
              folderSlug: resolvedFolderSlug.trim() || undefined,
            }
          );
        } else if (pkg.rawTextContent?.trim()) {
          const pkgRaw = pkg.rawTextContent.trim();
          setListeningPasteText(pkgRaw);
          if (pkgRaw.startsWith("{") || pkgRaw.startsWith("[")) {
            try {
              const rawJson = JSON.parse(pkgRaw);
              outcome = parseListeningJsonForMock(rawJson, file.name, listeningPartScope, {
                year: explicitFromTitleOrFile || hasManuallyPickedVol ? year : undefined,
                testNumber,
                folderSlug: resolvedFolderSlug.trim() || undefined,
              });
            } catch {
              outcome = parseListeningQuickPasteForMock(pkgRaw, listeningPartScope);
            }
          } else {
            outcome = parseListeningCsvText(pkgRaw, file.name, listeningPartScope);
            if (outcome.questions.length === 0) {
              outcome = parseListeningQuickPasteForMock(pkgRaw, listeningPartScope);
            }
          }
        } else if (pkgMedia.length > 0) {
          const existingListening = questions.filter((q) =>
            resolveCanonicalPart(q.part, q.questionNum).match(/PART_[1-4]/)
          );
          if (existingListening.length > 0) {
            const rebound = await applyMediaToQuestions(
              questions,
              activeMediaList,
              longAudioInfo,
              resolvedFolderSlug,
              title.trim() || file.name
            );
            setQuestions(rebound);
            setSuccessMsg(
              `Đã giải nén ${pkgMedia.length} tệp MP3/Ảnh từ gói "${file.name}" và ghép khớp vào ${existingListening.length} câu Listening!`
            );
            return;
          }
          const drafts = buildListeningDraftQuestionsFromUploadedMedia(pkgMedia, listeningPartScope);
          outcome = {
            title: baseTitle,
            detectedParts: Array.from(
              new Set(drafts.map((d) => resolveCanonicalPart(d.part, d.questionNum)))
            ),
            questions: drafts,
            warnings: [
              "Gói ZIP chỉ chứa MP3/Ảnh — đã tạo khung câu hỏi, hãy bấm 'AI Nghe lại Audio' để sinh Transcript & đáp án!",
            ],
          };
        }
      } else if (lower.endsWith(".csv")) {
        const csvText = await file.text();
        setListeningPasteText(csvText);
        outcome = parseListeningCsvText(csvText, file.name, listeningPartScope);
        if (outcome.questions.length === 0) {
          outcome = parseListeningQuickPasteForMock(csvText, listeningPartScope);
        }
      } else {
        const text = await file.text();
        setListeningPasteText(text);
        outcome = parseListeningQuickPasteForMock(text, listeningPartScope);
      }

      if (outcome.questions.length === 0) {
        showErrorBanner(
          outcome.warnings[0] ||
            "Không tìm thấy câu hỏi Part 1–4 hợp lệ theo chuẩn Listening Admin trong file vừa chọn."
        );
        return;
      }
      if (!title.trim() && outcome.title) setTitle(outcome.title);
      if (!hasManuallyPickedVol && !initialEditTest) {
        const matchedVol = resolveCollectionIdByTitle(title.trim() || outcome.title || file.name);
        if (matchedVol) setVolId(matchedVol);
      }

      const withMedia = await applyMediaToQuestions(
        outcome.questions,
        activeMediaList,
        longAudioInfo,
        resolvedFolderSlug,
        title.trim() || outcome.title || file.name
      );
      const mergeMode =
        listeningPartScope === "AUTO_ALL" && outcome.detectedParts.length >= 2
          ? "replace_listening"
          : "replace_listening_parts";
      mergeQuestionsByPart(withMedia, mergeMode);
      setAssemblySummary([]);

      const partSummary = outcome.detectedParts.map((p) => displayPartLabel(p)).join(", ");
      const warnSuffix = outcome.warnings.length > 0 ? ` ⚠️ ${outcome.warnings.join(" ")}` : "";
      setSuccessMsg(
        `Đã bóc tách theo chuẩn Listening Admin: ${withMedia.length} câu (${partSummary || "Part 1–4"}) từ "${file.name}"!${warnSuffix}`
      );
    } catch (err) {
      showErrorBanner(err instanceof Error ? err.message : "Không thể đọc file Listening.");
    } finally {
      setIsParsingFile(false);
    }
  };

  const handleParseListeningQuickPaste = async () => {
    setErrorMsg(null);
    setSuccessMsg(null);
    if (!listeningPasteText.trim()) {
      showErrorBanner("Vui lòng dán nội dung câu hỏi / bảng Excel Listening (Part 1–4) vào ô Dán nhanh.");
      return;
    }

    const outcome = parseListeningQuickPasteForMock(listeningPasteText, listeningPartScope);
    if (outcome.questions.length === 0) {
      showErrorBanner(
        outcome.warnings[0] ||
          "Không bóc tách được câu hỏi Listening hợp lệ. Hỗ trợ dán bảng TSV từ Excel hoặc văn bản Câu 1.. (A).. Đáp án: A · Transcript: ..."
      );
      return;
    }

    const withMedia = await applyMediaToQuestions(
      outcome.questions,
      uploadedMedia,
      longAudioInfo,
      folderSlug
    );
    const mergeMode =
      listeningPartScope === "AUTO_ALL" && outcome.detectedParts.length >= 2
        ? "replace_listening"
        : "replace_listening_parts";
    mergeQuestionsByPart(withMedia, mergeMode);
    setAssemblySummary([]);

    const partSummary = outcome.detectedParts.map((p) => displayPartLabel(p)).join(", ");
    setSuccessMsg(
      `Đã bóc tách ${withMedia.length} câu Listening (${partSummary || "Part 1–4"}) theo chuẩn Listening Admin!`
    );
  };

  const handleDownloadListeningCsvTemplate = () => {
    const blob = new Blob(["\uFEFF" + LISTENING_CSV_TEMPLATE], {
      type: "text/csv;charset=utf-8;",
    });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = "mau_listening_part1_4_admin.csv";
    a.click();
    URL.revokeObjectURL(url);
  };

  const handleDownloadListeningJsonTemplate = () => {
    const blob = new Blob([JSON.stringify(LISTENING_SAMPLE_JSON, null, 2)], {
      type: "application/json",
    });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = "mau_listening_part1_4_admin.json";
    a.click();
    URL.revokeObjectURL(url);
  };

  const handleParseReadingFile = async (file: File | undefined) => {
    if (!file) return;
    setIsParsingFile(true);
    setErrorMsg(null);
    setSuccessMsg(null);
    try {
      const lower = file.name.toLowerCase();
      let outcome: {
        title?: string;
        detectedParts: string[];
        questions: MockTestImportQuestionInput[];
        warnings: string[];
      } = { detectedParts: [], questions: [], warnings: [] };

      if (
        lower.endsWith(".xlsx") ||
        lower.endsWith(".xls") ||
        lower.endsWith(".pdf") ||
        lower.endsWith(".docx") ||
        lower.endsWith(".doc")
      ) {
        const rCard = await parseAdminReadingFile(file);
        outcome = normalizeSampleQuestionsToMockReading(rCard.sampleQuestions || [], {
          title: rCard.title || file.name.replace(/\.[^.]+$/, ""),
          cardPassage: rCard.passageText,
          cardPassageVi: rCard.passageTextVi,
          cardPassages: rCard.passages,
          preferredScope: readingPartScope,
        });
      } else if (lower.endsWith(".json")) {
        const json = JSON.parse(await file.text());
        outcome = parseReadingJsonForMock(json, file.name, readingPartScope);
      } else if (lower.endsWith(".csv")) {
        const csvText = await file.text();
        outcome = parseReadingCsvText(csvText, file.name, readingPartScope);
        if (outcome.questions.length === 0) {
          const rCard = await parseAdminReadingFile(file);
          outcome = normalizeSampleQuestionsToMockReading(rCard.sampleQuestions || [], {
            title: rCard.title || file.name,
            cardPassage: rCard.passageText,
            cardPassageVi: rCard.passageTextVi,
            cardPassages: rCard.passages,
            preferredScope: readingPartScope,
          });
        }
      } else {
        const text = await file.text();
        setReadingPasteText(text);
        outcome = parseReadingQuickPasteText(text, readingPartScope);
        if (outcome.questions.length === 0) {
          const fallback = parseRawTextSevenParts(text, readingPartScope === "AUTO_ALL" ? "ALL" : readingPartScope).filter(
            (q) => resolveCanonicalPart(q.part, q.questionNum).match(/PART_[5-7]/)
          );
          outcome = {
            detectedParts: Array.from(new Set(fallback.map((q) => resolveCanonicalPart(q.part, q.questionNum)))),
            questions: fallback,
            warnings: [],
          };
        }
      }

      if (outcome.questions.length === 0) {
        showErrorBanner(
          "Không tìm thấy câu hỏi Reading hợp lệ (Part 5–7) trong file vừa chọn."
        );
        return;
      }

      if (!title.trim() && outcome.title) {
        setTitle(outcome.title);
      }

      const mergeMode =
        readingPartScope === "AUTO_ALL" && outcome.detectedParts.length >= 2
          ? "replace_reading"
          : "replace_reading_parts";
      mergeQuestionsByPart(outcome.questions, mergeMode);
      setAssemblySummary([]);

      const partSummary = outcome.detectedParts.map((p) => displayPartLabel(p)).join(", ");
      const warnSuffix =
        outcome.warnings.length > 0 ? ` ⚠️ ${outcome.warnings.join(" ")}` : "";
      setSuccessMsg(
        `Đã bóc tách theo chuẩn Reading Admin: ${outcome.questions.length} câu (${partSummary || "Part 5–7"}) từ "${file.name}"!${warnSuffix}`
      );
    } catch (err) {
      showErrorBanner(err instanceof Error ? err.message : "Không thể đọc file Reading.");
    } finally {
      setIsParsingFile(false);
    }
  };

  const handleParseReadingQuickPaste = () => {
    setErrorMsg(null);
    setSuccessMsg(null);
    if (!readingPasteText.trim()) {
      showErrorBanner("Vui lòng dán nội dung câu hỏi / bài đọc Reading (Part 5–7) vào ô Dán nhanh.");
      return;
    }

    let outcome = parseReadingQuickPasteText(readingPasteText, readingPartScope);
    if (outcome.questions.length === 0) {
      const fallback = parseRawTextSevenParts(
        readingPasteText,
        readingPartScope === "AUTO_ALL" ? "ALL" : readingPartScope
      ).filter((q) => resolveCanonicalPart(q.part, q.questionNum).match(/PART_[5-7]/));
      outcome = {
        detectedParts: Array.from(
          new Set(fallback.map((q) => resolveCanonicalPart(q.part, q.questionNum)))
        ),
        questions: fallback,
        warnings: [],
      };
    }

    if (outcome.questions.length === 0) {
      showErrorBanner(
        "Không bóc tách được câu hỏi Reading hợp lệ. Vui lòng kiểm tra định dạng (VD: 101. ... (A)... Đáp án: A, [Đoạn văn]...)."
      );
      return;
    }

    if (!title.trim() && outcome.title) {
      setTitle(outcome.title);
    }

    const mergeMode =
      readingPartScope === "AUTO_ALL" && outcome.detectedParts.length >= 2
        ? "replace_reading"
        : "replace_reading_parts";
    mergeQuestionsByPart(outcome.questions, mergeMode);
    setAssemblySummary([]);

    const partSummary = outcome.detectedParts.map((p) => displayPartLabel(p)).join(", ");
    if (outcome.warnings.length > 0) {
      showErrorBanner(
        `Đã nạp ${outcome.questions.length} câu (${partSummary}), nhưng cần lưu ý: ${outcome.warnings.join(" ")}`
      );
      return;
    }
    setSuccessMsg(
      `Đã bóc tách thành công ${outcome.questions.length} câu Reading (${partSummary || "Part 5–7"}) cùng từ vựng tự động!`
    );
  };

  const handleDownloadReadingCsvTemplate = () => {
    const blob = new Blob(["\uFEFF" + READING_CSV_TEMPLATE], {
      type: "text/csv;charset=utf-8;",
    });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = "mau_reading_part5_6_7_toeic.csv";
    a.click();
    URL.revokeObjectURL(url);
  };

  // Tải chi tiết các bài Listening cần thiết cho từng Part (dừng ngay khi đủ câu hoặc hết bài)
  const loadListeningCardsForParts = async (randomize: boolean): Promise<DictationCardData[]> => {
    const detailed: DictationCardData[] = [];
    const partTargets: Array<{ label: "Part 1" | "Part 2" | "Part 3" | "Part 4"; target: number }> = [
      { label: "Part 1", target: PART_TARGET_COUNTS.PART_1 },
      { label: "Part 2", target: PART_TARGET_COUNTS.PART_2 },
      { label: "Part 3", target: PART_TARGET_COUNTS.PART_3 },
      { label: "Part 4", target: PART_TARGET_COUNTS.PART_4 },
    ];
    for (const { label, target } of partTargets) {
      const preferredId = selectedListeningIds[label];
      let pool = libraryListeningCards.filter(
        (c) => (c.part || "").trim().toLowerCase() === label.toLowerCase()
      );
      if (randomize) {
        pool = [...pool].sort(() => Math.random() - 0.5);
      }
      if (preferredId) {
        pool.sort((a, b) => (a.id === preferredId ? -1 : b.id === preferredId ? 1 : 0));
      }
      let collectedCount = 0;
      for (const summary of pool) {
        if (collectedCount >= target) break;
        const full = summary.questions?.length ? summary : await fetchListeningCard(summary.id);
        detailed.push(full);
        collectedCount += full.questions?.length || 0;
      }
    }
    return detailed;
  };

  // Tải chi tiết các bài Reading cần thiết cho từng Part (dừng ngay khi đủ câu hoặc hết bài)
  const loadReadingCardsForParts = async (randomize: boolean): Promise<ExerciseCardData[]> => {
    const detailed: ExerciseCardData[] = [];
    const partTargets: Array<{ category: "part5" | "part6" | "part7"; target: number }> = [
      { category: "part5", target: PART_TARGET_COUNTS.PART_5 },
      { category: "part6", target: PART_TARGET_COUNTS.PART_6 },
      { category: "part7", target: PART_TARGET_COUNTS.PART_7 },
    ];
    for (const { category, target } of partTargets) {
      const preferredId = selectedReadingIds[category];
      let pool = libraryReadingCards.filter(
        (c) => (c.category || "").trim().toLowerCase() === category
      );
      if (randomize) {
        pool = [...pool].sort(() => Math.random() - 0.5);
      }
      pool.sort((a, b) => {
        if (preferredId) {
          if (a.id === preferredId) return -1;
          if (b.id === preferredId) return 1;
        }
        return (b.status === "published" ? 1 : 0) - (a.status === "published" ? 1 : 0);
      });
      let collectedCount = 0;
      for (const summary of pool) {
        if (collectedCount >= target) break;
        const full =
          summary.detailsLoaded && summary.sampleQuestions?.length
            ? summary
            : await fetchAdminReadingCardDetails(summary.id);
        if (full) {
          detailed.push(full);
          collectedCount += full.sampleQuestions?.length || 0;
        }
      }
    }
    return detailed;
  };

  // Tải lại kho Listening & Ngân hàng câu hỏi V2 sau khi Admin import/duyệt trực tiếp trong Tab 3
  const refreshQuestionBankAndListening = async () => {
    try {
      const [lCards, qbItems, qbSum, qbBatches] = await Promise.all([
        fetchAdminListeningCards(),
        getQuestionBankQuestions(),
        getQuestionBankSummaryV2().catch(() => null),
        listQuestionBankImportBatches().catch(() => []),
      ]);
      setLibraryListeningCards(lCards);
      setQuestionBankItems(qbItems);
      if (qbSum) setQbSummaryV2(qbSum);
      setQbImportBatches(qbBatches);
      return qbItems;
    } catch (err) {
      showErrorBanner(
        err instanceof Error ? err.message : "Không thể làm mới kho Listening & Ngân hàng câu hỏi."
      );
      return questionBankItems;
    }
  };

  const handleQuickApproveQbDraftsInTab3 = async (batchId?: string) => {
    if (approvingQbDrafts) return;
    setApprovingQbDrafts(true);
    setErrorMsg(null);
    try {
      const matched = await listFilteredQuestionIdsV2({
        approvalStatus: "DRAFT",
        ...(batchId ? { sourceId: `IMPORT-${batchId}` } : {}),
      });
      if (matched.ids.length === 0) {
        triggerToast(
          batchId
            ? "Lô import này không còn câu DRAFT nào cần duyệt."
            : "Không còn câu hỏi DRAFT nào cần duyệt trong Ngân hàng."
        );
        await refreshQuestionBankAndListening();
        return;
      }
      const res = await bulkApproveQuestions(matched.ids);
      await refreshQuestionBankAndListening();
      setSuccessMsg(
        `Đã duyệt nhanh ${res.successCount}/${matched.ids.length} câu hỏi Ngân hàng sang APPROVED để ghép đề chuẩn!`
      );
      triggerToast(`Đã duyệt ${res.successCount} câu sang APPROVED.`);
    } catch (err) {
      showErrorBanner(
        err instanceof Error ? err.message : "Không thể duyệt nhanh câu hỏi Nháp."
      );
    } finally {
      setApprovingQbDrafts(false);
    }
  };

  const appendBankItemsToDraft = (itemsToAdd: QuestionItem[]) => {
    const validItems = itemsToAdd.filter((item) => Boolean(parseExplicitQuestionBankPart(item.part)));
    if (validItems.length === 0) {
      showErrorBanner("Chỉ có thể nạp vào đề các câu hỏi đã gắn rõ Part 1 – Part 7.");
      return { addedCount: 0, skippedDuplicate: 0, skippedUntagged: itemsToAdd.length };
    }

    const nextByPartCount: Record<MockImportPartKey, number> = {
      PART_1: 0,
      PART_2: 0,
      PART_3: 0,
      PART_4: 0,
      PART_5: 0,
      PART_6: 0,
      PART_7: 0,
    };
    const seen = new Set<string>();
    questions.forEach((q) => {
      const p = resolveCanonicalPart(q.part, q.questionNum);
      nextByPartCount[p] += 1;
      const fp = `${p}||${(q.questionText || "").trim().toLowerCase()}||${(q.passage || "").trim().toLowerCase().slice(0, 120)}`;
      seen.add(fp);
    });

    const additions: MockTestImportQuestionInput[] = [];
    let skippedDuplicate = 0;
    for (const item of validItems) {
      const partKey = parseExplicitQuestionBankPart(item.part);
      if (!partKey) continue;
      const fp = `${partKey}||${(item.questionText || "").trim().toLowerCase()}||${(item.passage || "").trim().toLowerCase().slice(0, 120)}`;
      if (seen.has(fp)) {
        skippedDuplicate += 1;
        continue;
      }
      seen.add(fp);
      const qNum = PART_NUMBER_RANGES[partKey].start + nextByPartCount[partKey];
      nextByPartCount[partKey] += 1;
      additions.push(convertQuestionItemToMockInput(item, qNum));
    }

    if (additions.length > 0) {
      setQuestions((prev) =>
        enrichMockReadingVocab(
          [...prev, ...additions].sort((a, b) => (a.questionNum || 0) - (b.questionNum || 0))
        )
      );
    }

    return {
      addedCount: additions.length,
      skippedDuplicate,
      skippedUntagged: itemsToAdd.length - validItems.length,
    };
  };

  const handleAddSingleQbQuestionToDraft = (item: QuestionItem) => {
    setErrorMsg(null);
    const res = appendBankItemsToDraft([item]);
    if (res.addedCount > 0) {
      const msg = `Đã thêm câu ${item.code ? `#${item.code}` : `#${item.id}`} (${item.part}) vào danh sách soạn đề.`;
      setSuccessMsg(msg);
      triggerToast(msg);
    } else if (res.skippedDuplicate > 0) {
      triggerToast("Câu hỏi này đã có trong bản nháp đề thi.");
    }
  };

  const handleCreateQbQuestion = async (formData: QuestionEditFormPayload) => {
    setQbCreatingQuestion(true);
    setErrorMsg(null);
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
      setQbCreateModalOpen(false);
      await refreshQuestionBankAndListening();
      setQbV2RefreshTick((n) => n + 1);
      if (approveRes.successCount > 0) {
        const added = appendBankItemsToDraft([created]);
        const msg =
          added.addedCount > 0
            ? `Đã tạo, duyệt APPROVED câu #${created.id} (${created.part}) và tự động thêm vào đề!`
            : `Đã tạo & duyệt APPROVED câu #${created.id} (${created.part}) vào Ngân hàng câu hỏi.`;
        setSuccessMsg(msg);
        triggerToast(msg);
      } else {
        setSuccessMsg(
          `Đã tạo câu #${created.id} (${created.part}) vào Ngân hàng nhưng cần duyệt thủ công trước khi phát hành.`
        );
      }
    } catch (err) {
      showErrorBanner(
        err instanceof Error ? err.message : "Không thể tạo câu hỏi mới vào Ngân hàng."
      );
    } finally {
      setQbCreatingQuestion(false);
    }
  };

  const handlePullQbBatchIntoMock = async (batchId: string) => {
    if (approvingQbDrafts) return;
    setApprovingQbDrafts(true);
    setErrorMsg(null);
    try {
      const sourceKey = `IMPORT-${batchId}`;
      const draftIds = await listFilteredQuestionIdsV2({
        approvalStatus: "DRAFT",
        sourceId: sourceKey,
      });
      if (draftIds.ids.length > 0) {
        await bulkApproveQuestions(draftIds.ids);
      }
      const latestItems = await refreshQuestionBankAndListening();
      const batchItems = latestItems.filter((item) => (item.sourceId || "") === sourceKey);
      if (batchItems.length === 0) {
        setQbImportBatchId(batchId);
        setShowQbQuestionList(true);
        triggerToast("Đã duyệt lô import! Kiểm tra bộ lọc lô để chọn câu.");
        return;
      }
      const outcome = appendBankItemsToDraft(batchItems);
      setQbImportBatchId(batchId);
      setShowQbQuestionList(true);
      const msg = `Đã duyệt & nạp ${outcome.addedCount}/${batchItems.length} câu từ lô import vào đề thi.`;
      setSuccessMsg(msg);
      triggerToast(msg);
    } catch (err) {
      showErrorBanner(
        err instanceof Error ? err.message : "Không thể duyệt và nạp lô câu hỏi từ Ngân hàng."
      );
    } finally {
      setApprovingQbDrafts(false);
    }
  };

  const handleSyncSourcesToQuestionBank = async () => {
    if (qbSyncingSources) return;
    setQbSyncingSources(true);
    setErrorMsg(null);
    try {
      const res = await runAggregationBackfill({ dryRun: false, limit: 200, offset: 0 });
      await refreshQuestionBankAndListening();
      setQbV2RefreshTick((n) => n + 1);
      const msg = `Đã đồng bộ kho nguồn vào Ngân hàng: tạo mới ${res.createdCount}, cập nhật ${res.updatedCount} (hợp lệ ${res.validQuestionsCount} câu).`;
      setSuccessMsg(msg);
      triggerToast(msg);
    } catch (err) {
      showErrorBanner(
        err instanceof Error ? err.message : "Không thể đồng bộ dữ liệu nguồn sang Ngân hàng."
      );
    } finally {
      setQbSyncingSources(false);
    }
  };

  // Kế thừa luồng Import Reading -> Ngân hàng câu hỏi từ QuestionsPage
  const handleSaveReadingImportToQuestionBank = async (
    imported: ExerciseCardData | ExerciseCardData[]
  ) => {
    try {
      const targetBand =
        qbDifficultyFilter !== "ALL"
          ? qbDifficultyFilter
          : difficulty === "Dễ"
            ? "450-550"
            : difficulty === "Khó"
              ? "750-850"
              : "650-750";
      const res = await saveReadingCardsToQuestionBank(imported, {
        difficulty: targetBand,
      });
      await refreshQuestionBankAndListening();
      setQbReadingImportOpen(false);
      triggerToast(`Đã nhập ${res.savedCount} câu Reading vào Ngân hàng câu hỏi (${targetBand}).`);
      setSuccessMsg(
        `Đã import ${res.savedCount} câu Reading vào Ngân hàng câu hỏi và sẵn sàng ghép Part 5–7!`
      );
    } catch (err) {
      await refreshQuestionBankAndListening();
      showErrorBanner(
        err instanceof Error ? err.message : "Không thể lưu câu hỏi Reading vào Ngân hàng."
      );
    }
  };

  // Tách riêng 4 Part Listening (Part 1-4) từ kho Listening Admin theo đúng chuẩn Listening
  const handleAssembleListeningOnlyFromLibrary = async () => {
    setIsParsingFile(true);
    setErrorMsg(null);
    setSuccessMsg(null);
    try {
      const detailedListening = await loadListeningCardsForParts(randomizeAssembly);
      const lcRes = assembleListeningFromCards(detailedListening, {
        preferredCardIds: selectedListeningIds,
        randomize: randomizeAssembly,
      });
      if (lcRes.questions.length === 0) {
        showErrorBanner("Kho Listening hiện chưa có câu hỏi Part 1–4 để tách.");
        return;
      }
      mergeQuestionsByPart(lcRes.questions, "replace_listening");
      setAssemblySummary(lcRes.usedSources);
      const shortages = lcRes.shortages;
      const shortageNote =
        shortages.length > 0
          ? ` (Lưu ý một số Part Listening chưa đủ chuẩn: ${shortages.map((s) => `${displayPartLabel(s.part)} ${s.collected}/${s.target}`).join(", ")})`
          : " · Đủ chuẩn 100 câu Listening (P1: 6 · P2: 25 · P3: 39 · P4: 30)!";
      setSuccessMsg(
        `Đã tách ${lcRes.questions.length} câu Listening từ kho Listening Admin${shortageNote}`
      );
    } catch (err) {
      showErrorBanner(err instanceof Error ? err.message : "Không thể tách câu hỏi từ kho Listening.");
    } finally {
      setIsParsingFile(false);
    }
  };

  // Tách riêng 3 Part Reading (Part 5, 6, 7) từ kho Reading Admin theo đúng cơ chế Reading
  const handleAssembleReadingOnlyFromLibrary = async () => {
    setIsParsingFile(true);
    setErrorMsg(null);
    setSuccessMsg(null);
    try {
      const detailedReading = await loadReadingCardsForParts(randomizeAssembly);
      const rcRes = assembleReadingFromCards(detailedReading, {
        preferredCardIds: selectedReadingIds,
        randomize: randomizeAssembly,
      });
      if (rcRes.questions.length === 0) {
        showErrorBanner("Kho Reading hiện chưa có câu hỏi Part 5, 6, 7 để tách.");
        return;
      }
      mergeQuestionsByPart(rcRes.questions, "replace_reading");
      setAssemblySummary(rcRes.usedSources);
      const shortages = rcRes.shortages;
      const shortageNote =
        shortages.length > 0
          ? ` (Lưu ý một số Part trong kho Reading chưa đủ chuẩn: ${shortages.map((s) => `${displayPartLabel(s.part)} ${s.collected}/${s.target}`).join(", ")})`
          : " · Đủ chuẩn 100 câu Reading (P5: 30 · P6: 16 · P7: 54)!";
      setSuccessMsg(
        `Đã tách ${rcRes.questions.length} câu Reading từ kho Reading Admin${shortageNote}`
      );
    } catch (err) {
      showErrorBanner(err instanceof Error ? err.message : "Không thể tách câu hỏi từ kho Reading.");
    } finally {
      setIsParsingFile(false);
    }
  };

  // Chế độ 2: Tách từ Listening (đủ thì dừng) + Tách từ Reading (đủ thì dừng)
  const handleAssembleFromLibrary = async () => {
    setIsParsingFile(true);
    setErrorMsg(null);
    setSuccessMsg(null);
    try {
      const [detailedListening, detailedReading] = await Promise.all([
        loadListeningCardsForParts(randomizeAssembly),
        loadReadingCardsForParts(randomizeAssembly),
      ]);
      const lcRes = assembleListeningFromCards(detailedListening, {
        preferredCardIds: selectedListeningIds,
        randomize: randomizeAssembly,
      });
      const rcRes = assembleReadingFromCards(detailedReading, {
        preferredCardIds: selectedReadingIds,
        randomize: randomizeAssembly,
      });

      const assembled = enrichMockReadingVocab(
        [...lcRes.questions, ...rcRes.questions].sort(
          (a, b) => (a.questionNum || 0) - (b.questionNum || 0)
        )
      );
      if (assembled.length === 0) {
        showErrorBanner("Kho Listening & Reading hiện chưa có câu hỏi nào để tách và ghép đề.");
        return;
      }

      setQuestions(assembled);
      setAssemblySummary([...lcRes.usedSources, ...rcRes.usedSources]);
      if (!title.trim()) {
        setTitle(`Đề Thi Tổng Hợp (${difficulty}) - ${new Date().toLocaleDateString("vi-VN")}`);
      }
      const check = validateSevenPartCompleteness(assembled);
      if (!check.isAllSevenPresent) {
        showErrorBanner(formatMissingPartsError(check.missingParts));
      } else {
        const shortages = [...lcRes.shortages, ...rcRes.shortages];
        const shortageNote =
          shortages.length > 0
            ? ` (Lưu ý một số Part trong kho chưa đủ chuẩn ETS: ${shortages.map((s) => `${displayPartLabel(s.part)} ${s.collected}/${s.target}`).join(", ")})`
            : " · Đạt chuẩn 200 câu 7 Part!";
        setSuccessMsg(
          `Đã tách & ghép ${assembled.length} câu từ kho Listening + Reading${shortageNote}`
        );
      }
    } catch (err) {
      showErrorBanner(err instanceof Error ? err.message : "Không thể tách & ghép câu hỏi từ kho.");
    } finally {
      setIsParsingFile(false);
    }
  };

  // Tách riêng Part 5–7 từ Ngân hàng câu hỏi theo bộ lọc đang chọn (chỉ lấy câu có ghi rõ Part 5–7)
  const handleAssembleQuestionBankReadingOnly = () => {
    setErrorMsg(null);
    setSuccessMsg(null);
    const qbRes = assembleReadingFromQuestionBank(filteredQuestionBankItems, {
      difficulty,
      randomize: randomizeAssembly,
    });
    if (qbRes.questions.length === 0) {
      showErrorBanner(
        "Không có câu hỏi Reading nào có ghi rõ Part 5, Part 6 hoặc Part 7 khớp bộ lọc hiện tại."
      );
      return;
    }
    mergeQuestionsByPart(qbRes.questions, "replace_reading");
    setAssemblySummary(qbRes.usedSources);
    const shortages = qbRes.shortages;
    const shortageNote =
      shortages.length > 0
        ? ` (Lưu ý: ${shortages.map((s) => `${displayPartLabel(s.part)} mới có ${s.collected}/${s.target} câu`).join(", ")})`
        : " · Đủ chuẩn 100 câu Reading (P5: 30 · P6: 16 · P7: 54)!";
    setSuccessMsg(
      `Đã tách ${qbRes.questions.length} câu Reading từ Ngân hàng câu hỏi${shortageNote}`
    );
  };

  // Tách đủ cả 7 Part (Part 1–4 Listening + Part 5–7 Reading) trực tiếp từ Ngân hàng câu hỏi theo bộ lọc đang chọn
  const handleAssembleSevenPartsFromQuestionBankOnly = () => {
    setErrorMsg(null);
    setSuccessMsg(null);
    const qbLc = assembleListeningFromQuestionBank(filteredQuestionBankItems, {
      difficulty,
      randomize: randomizeAssembly,
    });
    const qbRc = assembleReadingFromQuestionBank(filteredQuestionBankItems, {
      difficulty,
      randomize: randomizeAssembly,
    });
    const assembled = enrichMockReadingVocab(
      [...qbLc.questions, ...qbRc.questions].sort(
        (a, b) => (a.questionNum || 0) - (b.questionNum || 0)
      )
    );
    if (assembled.length === 0) {
      showErrorBanner(
        "Ngân hàng câu hỏi hiện chưa có câu nào khớp bộ lọc có gắn Part 1–7 để tách đề."
      );
      return;
    }

    setQuestions(assembled);
    setAssemblySummary([...qbLc.usedSources, ...qbRc.usedSources]);
    if (!title.trim()) {
      setTitle(`Đề Thi Ngân Hàng 7 Part (${difficulty}) - ${new Date().toLocaleDateString("vi-VN")}`);
    }
    const check = validateSevenPartCompleteness(assembled);
    if (!check.isAllSevenPresent) {
      showErrorBanner(formatMissingPartsError(check.missingParts));
    } else {
      const shortages = [...qbLc.shortages, ...qbRc.shortages];
      const shortageNote =
        shortages.length > 0
          ? ` (Lưu ý: ${shortages.map((s) => `${displayPartLabel(s.part)} mới có ${s.collected}/${s.target} câu`).join(", ")})`
          : " · Đạt chuẩn 200 câu 7 Part!";
      setSuccessMsg(
        `Đã tách trực tiếp 7 Part từ Ngân hàng câu hỏi (${assembled.length} câu)${shortageNote}`
      );
    }
  };

  // Chế độ 3: Tách từ Listening (đủ thì dừng, có thể bù từ Ngân hàng Part 1-4) + Lấy từ Ngân hàng câu hỏi (chỉ câu có ghi Part 5–7)
  const handleAssembleFromListeningAndQuestionBank = async () => {
    setIsParsingFile(true);
    setErrorMsg(null);
    setSuccessMsg(null);
    try {
      const detailedListening = await loadListeningCardsForParts(randomizeAssembly);
      const lcRes = assembleListeningFromCards(detailedListening, {
        preferredCardIds: selectedListeningIds,
        randomize: randomizeAssembly,
      });

      const lcQuestions = [...lcRes.questions];
      const usedSources = [...lcRes.usedSources];
      let finalLcShortages = [...lcRes.shortages];

      if (qbFallbackListening && lcRes.shortages.length > 0) {
        const missingLcParts = lcRes.shortages.map((s) => s.part);
        const qbLcRes = assembleListeningFromQuestionBank(filteredQuestionBankItems, {
          difficulty,
          randomize: randomizeAssembly,
          neededParts: missingLcParts,
        });
        if (qbLcRes.questions.length > 0) {
          for (const partKey of missingLcParts) {
            const existingPartCount = lcQuestions.filter((q) => q.part === partKey).length;
            const target = PART_TARGET_COUNTS[partKey];
            const extraForPart = qbLcRes.questions
              .filter((q) => q.part === partKey)
              .slice(0, Math.max(0, target - existingPartCount))
              .map((q, idx) => ({
                ...q,
                questionNum: PART_NUMBER_RANGES[partKey].start + existingPartCount + idx,
              }));
            lcQuestions.push(...extraForPart);
          }
          usedSources.push(...qbLcRes.usedSources);
          finalLcShortages = (["PART_1", "PART_2", "PART_3", "PART_4"] as const)
            .map((p) => ({
              part: p,
              collected: lcQuestions.filter((q) => q.part === p).length,
              target: PART_TARGET_COUNTS[p],
            }))
            .filter((s) => s.collected < s.target);
        }
      }

      const qbRes = assembleReadingFromQuestionBank(filteredQuestionBankItems, {
        difficulty,
        randomize: randomizeAssembly,
      });

      const assembled = enrichMockReadingVocab(
        [...lcQuestions, ...qbRes.questions].sort(
          (a, b) => (a.questionNum || 0) - (b.questionNum || 0)
        )
      );
      if (assembled.length === 0) {
        showErrorBanner("Kho Listening hoặc Ngân hàng câu hỏi chưa có dữ liệu hợp lệ.");
        return;
      }

      setQuestions(assembled);
      setAssemblySummary([...usedSources, ...qbRes.usedSources]);
      if (!title.trim()) {
        setTitle(`Đề Thi Tổng Hợp Ngân Hàng (${difficulty}) - ${new Date().toLocaleDateString("vi-VN")}`);
      }
      const check = validateSevenPartCompleteness(assembled);
      if (!check.isAllSevenPresent) {
        showErrorBanner(formatMissingPartsError(check.missingParts));
      } else {
        const shortages = [...finalLcShortages, ...qbRes.shortages];
        const shortageNote =
          shortages.length > 0
            ? ` (Lưu ý: ${shortages.map((s) => `${displayPartLabel(s.part)} mới có ${s.collected}/${s.target} câu`).join(", ")})`
            : " · Đạt chuẩn 200 câu 7 Part!";
        setSuccessMsg(
          `Đã tách Listening + Ngân hàng câu hỏi (chỉ câu có ghi Part, cấp độ ${difficulty}): ${assembled.length} câu${shortageNote}`
        );
      }
    } catch (err) {
      showErrorBanner(err instanceof Error ? err.message : "Không thể ghép đề từ Listening và Ngân hàng câu hỏi.");
    } finally {
      setIsParsingFile(false);
    }
  };

  const autoAssembleMissingReadingParts = async (
    baseQuestions?: MockTestImportQuestionInput[],
    silentIfUnavailable = false
  ): Promise<{
    addedCount: number;
    listeningTotal: number;
    readingTotal: number;
    totalQuestions: number;
  } | null> => {
    const sourceList = baseQuestions ?? questions;
    const preCheck = validateSevenPartCompleteness(sourceList);
    const hasMissingReading =
      preCheck.partCounts.PART_5 < PART_TARGET_COUNTS.PART_5 ||
      preCheck.partCounts.PART_6 < PART_TARGET_COUNTS.PART_6 ||
      preCheck.partCounts.PART_7 < PART_TARGET_COUNTS.PART_7;

    if (!hasMissingReading) {
      const lcTot =
        preCheck.partCounts.PART_1 +
        preCheck.partCounts.PART_2 +
        preCheck.partCounts.PART_3 +
        preCheck.partCounts.PART_4;
      const rcTot =
        preCheck.partCounts.PART_5 +
        preCheck.partCounts.PART_6 +
        preCheck.partCounts.PART_7;
      if (!silentIfUnavailable) {
        setSuccessMsg(
          `✅ Bộ đề đã đủ ${lcTot} câu Nghe + ${rcTot} câu Đọc (Part 5–7) = ${sourceList.length} câu!`
        );
      }
      return null;
    }

    setMergingReading100(true);
    try {
      const [detailedReading, qbItems] = await Promise.all([
        loadReadingCardsForParts(randomizeAssembly),
        questionBankItems.length > 0 ? Promise.resolve(questionBankItems) : getQuestionBankQuestions(),
      ]);
      if (questionBankItems.length === 0 && qbItems.length > 0) setQuestionBankItems(qbItems);

      let candidateReading: MockTestImportQuestionInput[] = [];
      const usedNotes: string[] = [];

      if (detailedReading.length > 0) {
        const libRc = assembleReadingFromCards(detailedReading, {
          preferredCardIds: selectedReadingIds,
          randomize: randomizeAssembly,
        });
        candidateReading = libRc.questions;
        usedNotes.push(...libRc.usedSources);
      }

      const needMoreFromQb =
        candidateReading.filter((q) => resolveCanonicalPart(q.part, q.questionNum) === "PART_5").length <
          PART_TARGET_COUNTS.PART_5 ||
        candidateReading.filter((q) => resolveCanonicalPart(q.part, q.questionNum) === "PART_6").length <
          PART_TARGET_COUNTS.PART_6 ||
        candidateReading.filter((q) => resolveCanonicalPart(q.part, q.questionNum) === "PART_7").length <
          PART_TARGET_COUNTS.PART_7;

      if (needMoreFromQb && qbItems.length > 0) {
        const qbRc = assembleReadingFromQuestionBank(qbItems, {
          difficulty,
          randomize: randomizeAssembly,
        });
        candidateReading = [...candidateReading, ...qbRc.questions];
        usedNotes.push(...qbRc.usedSources);
      }

      const existingReadingByPart: Record<"PART_5" | "PART_6" | "PART_7", MockTestImportQuestionInput[]> = {
        PART_5: [],
        PART_6: [],
        PART_7: [],
      };
      const seenTexts = new Set<string>();
      for (const q of sourceList) {
        const cp = resolveCanonicalPart(q.part, q.questionNum);
        if (cp === "PART_5" || cp === "PART_6" || cp === "PART_7") {
          existingReadingByPart[cp].push(q);
          seenTexts.add(`${cp}|${(q.questionText || "").trim().toLowerCase()}`);
        }
      }

      let addedCount = 0;
      const readingOut: MockTestImportQuestionInput[] = [
        ...existingReadingByPart.PART_5,
        ...existingReadingByPart.PART_6,
        ...existingReadingByPart.PART_7,
      ];
      const countsNow: Record<"PART_5" | "PART_6" | "PART_7", number> = {
        PART_5: existingReadingByPart.PART_5.length,
        PART_6: existingReadingByPart.PART_6.length,
        PART_7: existingReadingByPart.PART_7.length,
      };

      for (const cand of candidateReading) {
        const cp = resolveCanonicalPart(cand.part, cand.questionNum);
        if (cp !== "PART_5" && cp !== "PART_6" && cp !== "PART_7") continue;
        if (countsNow[cp] >= PART_TARGET_COUNTS[cp]) continue;
        const fp = `${cp}|${(cand.questionText || "").trim().toLowerCase()}`;
        if (seenTexts.has(fp)) continue;
        seenTexts.add(fp);
        const startNum = PART_NUMBER_RANGES[cp].start;
        readingOut.push({
          ...cand,
          part: cp,
          questionNum: startNum + countsNow[cp],
        });
        countsNow[cp] += 1;
        addedCount += 1;
      }

      if (addedCount === 0) {
        if (!silentIfUnavailable) {
          showErrorBanner(
            "Kho Reading / Ngân hàng câu hỏi hiện chưa có câu hỏi Part 5–7 mới để gộp thêm cho đủ 100 câu Đọc."
          );
        }
        return null;
      }

      const keptListening = sourceList.filter((q) =>
        Boolean(resolveCanonicalPart(q.part, q.questionNum).match(/PART_[1-4]/))
      );
      const normalizedCombined = [...keptListening, ...readingOut].map((q, idx) => ({
        ...q,
        questionNum: q.questionNum || idx + 1,
        part: resolveCanonicalPart(q.part, q.questionNum || idx + 1),
      }));
      const mergedAll = deduplicateMockQuestions(
        enrichMockReadingVocab(normalizedCombined)
      );
      const afterCheck = validateSevenPartCompleteness(mergedAll);
      const listeningTotal =
        afterCheck.partCounts.PART_1 +
        afterCheck.partCounts.PART_2 +
        afterCheck.partCounts.PART_3 +
        afterCheck.partCounts.PART_4;
      const readingTotal =
        afterCheck.partCounts.PART_5 +
        afterCheck.partCounts.PART_6 +
        afterCheck.partCounts.PART_7;

      setQuestions(mergedAll);
      if (usedNotes.length > 0) {
        setAssemblySummary((prev) => Array.from(new Set([...prev, ...usedNotes])));
      }
      if (!silentIfUnavailable) {
        setSuccessMsg(
          `🧩 Đã gộp ${listeningTotal} câu Nghe + ${readingTotal} câu Đọc (Part 5: ${afterCheck.partCounts.PART_5}, Part 6: ${afterCheck.partCounts.PART_6}, Part 7: ${afterCheck.partCounts.PART_7}) = ${mergedAll.length} câu!`
        );
      }

      return {
        addedCount,
        listeningTotal,
        readingTotal,
        totalQuestions: mergedAll.length,
      };
    } catch {
      return null;
    } finally {
      setMergingReading100(false);
    }
  };

  const handleLoadReplacementCandidatesForPart = async (
    targetPart: MockImportPartKey,
    currentList: MockTestImportQuestionInput[]
  ) => {
    const existingKeys = new Set(
      currentList.map((q) => `${(q.questionText || "").trim().toLowerCase()}|${(q.transcript || "").trim().slice(0, 60).toLowerCase()}`)
    );
    try {
      const isLcPart = Boolean(targetPart.match(/PART_[1-4]/));
      const [qbItems, detailedLcCards, detailedRcCards] = await Promise.all([
        questionBankItems.length > 0 ? Promise.resolve(questionBankItems) : getQuestionBankQuestions(),
        isLcPart ? loadListeningCardsForParts(true) : Promise.resolve([]),
        !isLcPart ? loadReadingCardsForParts(true) : Promise.resolve([]),
      ]);
      if (questionBankItems.length === 0 && qbItems.length > 0) setQuestionBankItems(qbItems);

      let pool: MockTestImportQuestionInput[] = [];
      if (isLcPart) {
        if (detailedLcCards.length > 0) {
          const lcRes = assembleListeningFromCards(detailedLcCards, {
            preferredCardIds: selectedListeningIds,
            randomize: true,
          });
          pool.push(...lcRes.questions);
        }
        if (qbItems.length > 0) {
          const qbLc = assembleListeningFromQuestionBank(qbItems, {
            difficulty,
            randomize: true,
          });
          pool.push(...qbLc.questions);
        }
      } else {
        if (detailedRcCards.length > 0) {
          const rcRes = assembleReadingFromCards(detailedRcCards, {
            preferredCardIds: selectedReadingIds,
            randomize: true,
          });
          pool.push(...rcRes.questions);
        }
        if (qbItems.length > 0) {
          const qbRc = assembleReadingFromQuestionBank(qbItems, {
            difficulty,
            randomize: true,
          });
          pool.push(...qbRc.questions);
        }
      }

      pool = pool.filter((cand) => {
        const cp = resolveCanonicalPart(cand.part, cand.questionNum);
        if (cp !== targetPart) return false;
        const fp = `${(cand.questionText || "").trim().toLowerCase()}|${(cand.transcript || "").trim().slice(0, 60).toLowerCase()}`;
        return !existingKeys.has(fp);
      });

      setPendingReplaceDelete((prev) =>
        prev && prev.part === targetPart
          ? { ...prev, loadingCandidates: false, candidates: pool.slice(0, 8) }
          : prev
      );
    } catch {
      setPendingReplaceDelete((prev) =>
        prev && prev.part === targetPart
          ? { ...prev, loadingCandidates: false, candidates: [] }
          : prev
      );
    }
  };

  const handleDeletePreviewQuestion = (targetQuestion: MockTestImportQuestionInput) => {
    const check = checkDeleteMockQuestionAllowed(questions, targetQuestion);
    if (!check.allowed) {
      const qNum = targetQuestion.questionNum || 0;
      const reason =
        check.reason ||
        formatDeleteQuestionNeedsReplacementError(
          check.part,
          check.currentCount,
          check.targetCount,
          qNum
        );
      setPendingReplaceDelete({
        targetQuestion,
        part: check.part,
        qNum,
        reason,
        loadingCandidates: true,
        candidates: [],
      });
      void handleLoadReplacementCandidatesForPart(check.part, questions);
      return;
    }
    setQuestions((prev) => prev.filter((item) => item !== targetQuestion));
    setPendingReplaceDelete(null);
    setErrorMsg(null);
  };

  const handleConfirmReplaceAndDeleteQuestion = (replacement: MockTestImportQuestionInput) => {
    if (!pendingReplaceDelete) return;
    const { targetQuestion, part, qNum } = pendingReplaceDelete;
    const nextItem: MockTestImportQuestionInput = {
      ...replacement,
      part,
      questionNum: qNum || replacement.questionNum,
    };
    setQuestions((prev) =>
      prev.map((item) => (item === targetQuestion ? nextItem : item))
    );
    setPendingReplaceDelete(null);
    setErrorMsg(null);
    const okNotice = `✅ Đã thay thế Câu ${qNum || ""} bằng 1 câu khớp ${displayPartLabel(part)} và xóa câu cũ thành công!`;
    setSuccessMsg(okNotice);
    triggerToast(okNotice);
  };

  const handleSaveImport = async (overwriteExisting = false) => {
    if (!title.trim()) {
      showErrorBanner("Vui lòng nhập Tên đề thi trước khi lưu.");
      return;
    }
    if (questions.length === 0) {
      showErrorBanner("Đề thi chưa có câu hỏi nào. Hãy nạp file hoặc ghép đề từ 3 chế độ ở trên.");
      return;
    }
    if (!sevenPartValidation.isAllSevenPresent) {
      showErrorBanner(formatMissingPartsError(sevenPartValidation.missingParts));
      return;
    }
    const hasMockTestDuplicate = Boolean(duplicateInfo?.existingTestId);
    if (hasMockTestDuplicate && !overwriteExisting) {
      showErrorBanner(
        duplicateInfo?.message ||
          "Đề thi đã tồn tại trong Kho Đề thi thử! Bấm nút \"Cập nhật lại bản mới\" để ghi đè."
      );
      return;
    }

    setSaving(true);
    setErrorMsg(null);
    try {
      const result = await importMockTest({
        volId,
        title: title.trim(),
        difficulty,
        durationMinutes,
        status,
        overwriteExisting: overwriteExisting || Boolean(initialEditTest),
        syncToReadingAndListening,
        questions,
      });
      triggerToast(
        overwriteExisting || initialEditTest
          ? `✅ Đã cập nhật bộ đề mới "${result.test.title}" (${result.importedQuestions} câu đủ 7 Part)!`
          : `🎉 Đã tạo đề thi "${result.test.title}" (${result.importedQuestions} câu đủ 7 Part · Cấp độ ${difficulty})!`
      );
      onImportSuccess(result);
      onClose();
    } catch (err) {
      showErrorBanner(err instanceof Error ? err.message : "Không thể lưu đề thi.");
    } finally {
      setSaving(false);
    }
  };

  const downloadSampleJson = () => {
    const sample = {
      title: "ETS 2024 - Test 11",
      listening: {
        part1: [
          {
            questionNumber: 1,
            part: "Part 1",
            audioUrl: "/ets_2024_lc/test_1/q1.mp3",
            imageUrl: "/ets_2024_lc/test_1/q1.jpg",
            transcript: "She's sitting at a wooden table.",
            options: {
              A: "She's sitting at a wooden table.",
              B: "She's walking into a room.",
              C: "She's opening a window.",
              D: "She's holding a folder.",
            },
            correctAnswer: "A",
            explanation: "Người phụ nữ đang ngồi tại bàn gỗ.",
          },
        ],
      },
      reading: {
        part5: [
          {
            questionNum: "101",
            question: "Ms. Kim will review the quarterly budget _____ tomorrow morning.",
            options: ["careful", "carefully", "carefulness", "caring"],
            correctIndex: 1,
            explanation: "Cần trạng từ bổ nghĩa cho động từ review -> carefully.",
          },
        ],
      },
    };
    const blob = new Blob([JSON.stringify(sample, null, 2)], { type: "application/json" });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = "mau-de-thi-toeic-7-part.json";
    a.click();
    URL.revokeObjectURL(url);
  };

  if (!isOpen) return null;

  return (
    <>
      <div className="fixed inset-0 z-50 flex items-center justify-center p-1.5 sm:p-3 lg:p-4 bg-slate-900/60 backdrop-blur-sm animate-fade-in">
      <div
        className={`bg-white shadow-2xl border border-slate-200 flex flex-col overflow-hidden transition-all duration-200 ${
          isMaximized
            ? "fixed inset-0 w-screen h-screen max-w-none max-h-none rounded-none z-50"
            : "w-full max-w-[98vw] xl:max-w-[96vw] 2xl:max-w-[1800px] h-[96vh] sm:h-[94vh] rounded-2xl sm:rounded-3xl"
        }`}
      >
        {/* Header */}
        <div className="px-4 sm:px-6 py-3 sm:py-4 border-b border-slate-100 flex items-center justify-between gap-3 bg-slate-50/80 shrink-0">
          <div className="flex items-center gap-3 min-w-0 flex-1">
            <div className="w-10 h-10 rounded-2xl bg-blue-600 text-white flex items-center justify-center shadow-md shadow-blue-600/20 shrink-0">
              <Upload className="w-5 h-5" />
            </div>
            <div className="min-w-0">
              <div className="flex items-center gap-2 flex-wrap">
                <h2 className="text-lg font-bold text-slate-900">
                  {initialEditTest
                    ? "Cập Nhật Bộ Đề Thi Mới Đầy Đủ 7 Part"
                    : "Tạo / Import Đề Thi Thử TOEIC Đầy Đủ 7 Part (200 Câu)"}
                </h2>
                <span className="text-xs px-2.5 py-0.5 rounded-full font-bold bg-blue-100 text-blue-800 border border-blue-200">
                  Bắt buộc đủ 7 Part (P1–P4 Nghe + P5–P7 Đọc)
                </span>
              </div>
              <p className="text-xs text-slate-500 mt-0.5">
                Hỗ trợ 3 cách tạo đề theo cấp độ: Import Full bộ · Tách từ Listening &amp; Reading · Tách Listening &amp; Ngân hàng câu hỏi.
              </p>
            </div>
          </div>

          <div className="flex items-center gap-1.5 shrink-0">
            <button
              type="button"
              onClick={() => setIsMaximized((prev) => !prev)}
              className="p-2 rounded-xl text-slate-400 hover:text-slate-700 hover:bg-slate-200/60 transition cursor-pointer"
              title={isMaximized ? "Thu nhỏ cửa sổ" : "Phóng to toàn màn hình"}
            >
              {isMaximized ? <Minimize2 className="w-5 h-5" /> : <Maximize2 className="w-5 h-5" />}
            </button>
            <button
              type="button"
              onClick={onClose}
              className="p-2 rounded-xl text-slate-400 hover:text-slate-700 hover:bg-slate-200/60 transition cursor-pointer"
              title="Đóng"
            >
              <X className="w-5 h-5" />
            </button>
          </div>
        </div>

        {/* Body */}
        <div ref={modalBodyRef} className="flex-1 min-w-0 overflow-y-auto overflow-x-hidden p-4 sm:p-6 space-y-5">
          {/* Metadata Grid */}
          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-6 gap-3 p-4 rounded-2xl bg-slate-50 border border-slate-200">
            <div className="lg:col-span-2 min-w-0">
              <label className="block text-xs font-bold text-slate-700 mb-1">
                Tên đề thi thử <span className="text-rose-500">*</span>
              </label>
              <input
                type="text"
                value={title}
                onChange={(e) => {
                  const nextTitle = e.target.value;
                  setTitle(nextTitle);
                  if (!hasManuallyPickedVol && !initialEditTest) {
                    const matched = resolveCollectionIdByTitle(nextTitle);
                    if (matched) setVolId(matched);
                  }
                }}
                placeholder="VD: ETS 2024 - Test 11"
                className="w-full h-10 px-3 rounded-xl border border-slate-200 bg-white text-sm font-semibold text-slate-900 focus:outline-none focus:ring-2 focus:ring-blue-600"
              />
            </div>

            <div>
              <label className="block text-xs font-bold text-slate-700 mb-1">
                Cấp độ đề thi <span className="text-rose-500">*</span>
              </label>
              <select
                value={difficulty}
                onChange={(e) => setDifficulty(e.target.value as MockTestDifficultyLabel)}
                className="w-full h-10 px-3 rounded-xl border border-slate-200 bg-white text-sm font-semibold text-slate-900 focus:outline-none focus:ring-2 focus:ring-blue-600 cursor-pointer"
              >
                <option value="Dễ">Dễ (Cơ bản · 450–550)</option>
                <option value="Trung bình">Trung bình (550–750)</option>
                <option value="Khó">Khó (Nâng cao · 750–990)</option>
              </select>
            </div>

            <div>
              <label className="block text-xs font-bold text-slate-700 mb-1">Bộ đề (Collection)</label>
              <select
                value={volId}
                onChange={(e) => {
                  setHasManuallyPickedVol(true);
                  setVolId(e.target.value);
                }}
                className="w-full h-10 px-3 rounded-xl border border-slate-200 bg-white text-sm font-semibold text-slate-900 focus:outline-none focus:ring-2 focus:ring-blue-600"
              >
                {collections.length > 0 ? (
                  collections.map((c) => (
                    <option key={c.id} value={c.id}>
                      {c.name}
                    </option>
                  ))
                ) : (
                  <>
                    <option value="vol1">ETS 2024</option>
                    <option value="ets2023">ETS 2023</option>
                    <option value="ets2022">ETS 2022</option>
                  </>
                )}
              </select>
            </div>

            <div>
              <label className="block text-xs font-bold text-slate-700 mb-1">Thời lượng (phút)</label>
              <input
                type="number"
                min={10}
                max={300}
                value={durationMinutes}
                onChange={(e) => setDurationMinutes(Math.max(10, Number(e.target.value) || 120))}
                className="w-full h-10 px-3 rounded-xl border border-slate-200 bg-white text-sm font-bold text-slate-900"
                title="Tổng phút thi (120 = 45p Nghe + 75p Đọc)"
              />
            </div>

            <div>
              <label className="block text-xs font-bold text-slate-700 mb-1">Trạng thái phát hành</label>
              <div className="flex items-center gap-1.5 h-10">
                <button
                  type="button"
                  onClick={() => setStatus("DRAFT")}
                  className={`flex-1 h-full rounded-xl border text-xs font-bold transition cursor-pointer ${
                    status === "DRAFT"
                      ? "bg-amber-500 text-white border-amber-600 shadow-xs"
                      : "bg-white text-slate-600 border-slate-200 hover:bg-slate-100"
                  }`}
                >
                  Bản nháp
                </button>
                <button
                  type="button"
                  onClick={() => setStatus("PUBLISHED")}
                  className={`flex-1 h-full rounded-xl border text-xs font-bold transition cursor-pointer ${
                    status === "PUBLISHED"
                      ? "bg-emerald-600 text-white border-emerald-700 shadow-xs"
                      : "bg-white text-slate-600 border-slate-200 hover:bg-slate-100"
                  }`}
                >
                  Phát hành
                </button>
              </div>
            </div>
          </div>

          {/* Sync toggle + 7-Part breakdown & Strict 7-Part guard */}
          <div className="p-4 rounded-2xl bg-white border border-slate-200 shadow-xs space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div className="space-y-1">
                <label className="inline-flex items-center gap-2 text-xs font-bold text-slate-800 cursor-pointer">
                  <input
                    type="checkbox"
                    checked={syncToReadingAndListening}
                    onChange={(e) => setSyncToReadingAndListening(e.target.checked)}
                    className="w-4 h-4 rounded text-blue-600"
                  />
                  <span>Tự động tách &amp; xuất hiện Part 1–4 ở kho Listening và Part 5–7 ở kho Reading</span>
                </label>
                <p className="text-[11px] text-slate-500">
                  <strong>Quy tắc bắt buộc đủ 7 Part:</strong> Không được xóa riêng lẻ từng Part; chỉ được thay đổi khi cập nhật lại bộ đề mới có đủ cả 7 Part (Part 1 – Part 7).
                </p>
              </div>

              <div className="flex flex-wrap items-center gap-2 text-xs font-bold">
                <span className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-indigo-50 text-indigo-800 border border-indigo-200">
                  <Headphones className="w-3.5 h-3.5" />
                  Listening: {listeningCount}/100 (45 phút)
                </span>
                <span className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-emerald-50 text-emerald-800 border border-emerald-200">
                  <BookOpen className="w-3.5 h-3.5" />
                  Reading: {readingCount}/100 (75 phút)
                </span>
                <span
                  className={`inline-flex items-center gap-1 px-2.5 py-1 rounded-lg border ${
                    sevenPartValidation.isAllSevenPresent
                      ? "bg-emerald-50 text-emerald-800 border-emerald-300"
                      : "bg-amber-50 text-amber-800 border-amber-300"
                  }`}
                >
                  <Clock className="w-3.5 h-3.5" />
                  {sevenPartValidation.isAllSevenPresent
                    ? `Đủ 7 Part (${questions.length}/200 câu · ${durationMinutes}p)`
                    : questions.length > 0
                      ? `Thiếu ${sevenPartValidation.missingParts.length} Part (${questions.length}/200 câu)`
                      : `Chuẩn 200 câu · ${durationMinutes} phút`}
                </span>
                {listeningCount > 0 && readingCount < 100 && (
                  <button
                    type="button"
                    disabled={mergingReading100 || aiListeningBusy}
                    onClick={() => void autoAssembleMissingReadingParts(undefined, false)}
                    className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-emerald-600 hover:bg-emerald-700 disabled:opacity-50 text-white font-bold cursor-pointer shadow-2xs"
                    title="Tự động lấy đủ 100 câu Reading (Part 5: 30, Part 6: 16, Part 7: 54) từ kho/ngân hàng để gộp với Listening thành bộ đề 200 câu"
                  >
                    {mergingReading100 ? (
                      <Loader2 className="w-3 h-3 animate-spin" />
                    ) : (
                      <Sparkles className="w-3 h-3 text-amber-200" />
                    )}
                    <span>Gộp thêm cho đủ 100 Đọc (P5–7)</span>
                  </button>
                )}
              </div>
            </div>

            <div className="grid grid-cols-2 sm:grid-cols-4 lg:grid-cols-7 gap-2">
              {(["PART_1", "PART_2", "PART_3", "PART_4", "PART_5", "PART_6", "PART_7"] as const).map((pKey) => {
                const cnt = partCounts[pKey] || 0;
                const target = PART_TARGET_COUNTS[pKey];
                const isLc = pKey.match(/PART_[1-4]/);
                const isFiltered = partFilter === pKey;
                return (
                  <div
                    key={pKey}
                    className={`p-2 rounded-xl border text-center text-xs transition flex flex-col justify-between gap-1 ${
                      isFiltered
                        ? "ring-2 ring-blue-600 bg-blue-50 border-blue-400 text-blue-950 shadow-xs"
                        : cnt >= target
                        ? "bg-emerald-50 border-emerald-300 text-emerald-900"
                        : cnt > 0
                        ? "bg-blue-50/70 border-blue-200 text-blue-900"
                        : "bg-slate-50 border-slate-200 text-slate-500"
                    }`}
                  >
                    <button
                      type="button"
                      onClick={() => setPartFilter((prev) => (prev === pKey ? "all" : pKey))}
                      title={`Bấm để xem lọc câu hỏi ${displayPartLabel(pKey)}`}
                      className="w-full cursor-pointer"
                    >
                      <div className="font-extrabold">
                        {displayPartLabel(pKey)} {isLc ? "🎧" : "📖"}
                      </div>
                      <div className="font-mono text-[11px] font-bold mt-0.5">
                        {cnt}/{target}
                      </div>
                    </button>
                    {cnt > 0 && (
                      <button
                        type="button"
                        onClick={() => showErrorBanner(formatDeletePartBlockedError(pKey))}
                        title={`Part bắt buộc phải có đủ 7 Part — không thể xóa riêng ${displayPartLabel(pKey)}`}
                        className="inline-flex items-center justify-center gap-1 text-[10px] font-semibold text-rose-600 hover:text-rose-800 hover:bg-rose-50 rounded-md py-0.5 cursor-pointer"
                      >
                        <Trash2 className="w-3 h-3" />
                        <span>Xóa Part</span>
                      </button>
                    )}
                  </div>
                );
              })}
            </div>
          </div>

          {/* Duplicate Error Alert (chỉ hiện khung đỏ khi Kho Đề thi thử thật sự đã có bộ đề trùng) */}
          {Boolean(duplicateInfo?.existingTestId) ? (
            <div className="p-4 rounded-2xl bg-rose-50 border-2 border-rose-400 text-rose-950 text-xs flex flex-col sm:flex-row sm:items-center justify-between gap-3 shadow-sm">
              <div className="flex items-start gap-2.5">
                <AlertTriangle className="w-5 h-5 text-rose-600 shrink-0 mt-0.5" />
                <div className="space-y-1">
                  <p className="font-extrabold text-sm text-rose-900">
                    {initialEditTest
                      ? "Đang chỉnh sửa / cập nhật đề thi hiện có:"
                      : "Lỗi trùng lặp: Bộ đề này đã tồn tại trong Kho Đề thi thử!"}
                  </p>
                  {duplicateInfo?.existingTestTitle && (
                    <p>
                      • Đề thi thử: <strong>{duplicateInfo.existingTestTitle}</strong> (#{duplicateInfo.existingTestId} · {duplicateInfo.existingTestStatus})
                    </p>
                  )}
                  {(duplicateInfo?.duplicateListeningTitles.length || 0) > 0 && (
                    <p>
                      • Kho Listening: <strong>{duplicateInfo?.duplicateListeningTitles.join(", ")}</strong>
                    </p>
                  )}
                  {(duplicateInfo?.duplicateReadingTitles.length || 0) > 0 && (
                    <p>
                      • Kho Reading: <strong>{duplicateInfo?.duplicateReadingTitles.join(", ")}</strong>
                    </p>
                  )}
                  <p className="text-rose-700 font-semibold pt-0.5">
                    {sevenPartValidation.isAllSevenPresent
                      ? "Bấm nút \"Cập nhật lại bản mới\" để thay thế bằng bộ đề 7 Part mới."
                      : "Muốn cập nhật bản mới, đề phải có đủ cả 7 Part (Part 1 – Part 7)."}
                  </p>
                </div>
              </div>
              <button
                type="button"
                disabled={saving || questions.length === 0 || !sevenPartValidation.isAllSevenPresent}
                onClick={() => void handleSaveImport(true)}
                className="inline-flex items-center gap-2 px-4 py-2.5 rounded-xl bg-amber-600 hover:bg-amber-700 disabled:opacity-50 text-white font-extrabold text-xs sm:text-sm shadow-md transition cursor-pointer shrink-0"
              >
                {saving ? <Loader2 className="w-4 h-4 animate-spin" /> : <RotateCcw className="w-4 h-4" />}
                <span>Cập nhật lại bản mới</span>
              </button>
            </div>
          ) : ((duplicateInfo?.duplicateListeningTitles.length || 0) > 0 ||
              (duplicateInfo?.duplicateReadingTitles.length || 0) > 0) ? (
            <div className="p-3.5 rounded-2xl bg-sky-50 border border-sky-200 text-sky-950 text-xs flex items-start gap-2.5">
              <Sparkles className="w-4 h-4 text-sky-600 shrink-0 mt-0.5" />
              <div className="space-y-0.5">
                <p className="font-bold text-sky-900">
                  Kho Đề thi thử chưa có bộ đề này (không bị trùng — bạn có thể bấm Lưu Đề Thi bình thường).
                </p>
                <p className="text-sky-800">
                  Các thẻ Part cùng tên còn lưu ở Kho Listening ({duplicateInfo?.duplicateListeningTitles.length || 0} bài) / Kho Reading ({duplicateInfo?.duplicateReadingTitles.length || 0} bài) sẽ tự động được cập nhật mới theo lần lưu này.
                </p>
              </div>
            </div>
          ) : null}

          {/* Source Mode Switcher — 3 Chế độ tạo đề chính + Ghép file lẻ */}
          <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-200 pb-3">
            <div className="flex flex-wrap items-center gap-2">
              <button
                type="button"
                onClick={() => handleSwitchSourceTab("combined")}
                className={`px-3.5 py-2 rounded-xl text-xs font-bold flex items-center gap-1.5 transition cursor-pointer ${
                  sourceTab === "combined" ? "bg-blue-600 text-white shadow-sm" : "bg-slate-100 text-slate-600 hover:bg-slate-200"
                }`}
              >
                <FileSpreadsheet className="w-4 h-4" />
                <span>1. Import chuẩn Full bộ (7 Part)</span>
              </button>
              <button
                type="button"
                onClick={() => handleSwitchSourceTab("from_library")}
                className={`px-3.5 py-2 rounded-xl text-xs font-bold flex items-center gap-1.5 transition cursor-pointer ${
                  sourceTab === "from_library" ? "bg-blue-600 text-white shadow-sm" : "bg-slate-100 text-slate-600 hover:bg-slate-200"
                }`}
              >
                <Database className="w-4 h-4" />
                <span>2. Tách Listening + Reading (đủ 7 Part)</span>
              </button>
              <button
                type="button"
                onClick={() => handleSwitchSourceTab("from_question_bank")}
                className={`px-3.5 py-2 rounded-xl text-xs font-bold flex items-center gap-1.5 transition cursor-pointer ${
                  sourceTab === "from_question_bank" ? "bg-blue-600 text-white shadow-sm" : "bg-slate-100 text-slate-600 hover:bg-slate-200"
                }`}
              >
                <Sparkles className="w-4 h-4" />
                <span>3. Tách Listening + Ngân hàng câu hỏi</span>
              </button>
              <button
                type="button"
                onClick={() => handleSwitchSourceTab("split_files")}
                className={`px-3.5 py-2 rounded-xl text-xs font-bold flex items-center gap-1.5 transition cursor-pointer ${
                  sourceTab === "split_files" ? "bg-blue-600 text-white shadow-sm" : "bg-slate-100 text-slate-600 hover:bg-slate-200"
                }`}
              >
                <Layers className="w-4 h-4" />
                <span>Ghép File Lis + Read lẻ</span>
              </button>
            </div>

            <button
              type="button"
              onClick={downloadSampleJson}
              className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-white border border-slate-200 hover:border-blue-400 text-slate-700 text-xs font-bold transition cursor-pointer"
            >
              <FileJson2 className="w-3.5 h-3.5 text-blue-600" />
              <span>Tải mẫu JSON 7 Part</span>
            </button>
          </div>

          {errorMsg && (
            <div className="p-3.5 rounded-xl bg-rose-50 border border-rose-200 text-rose-800 text-xs font-semibold flex items-center gap-2">
              <AlertCircle className="w-4 h-4 text-rose-600 shrink-0" />
              <span>{errorMsg}</span>
            </div>
          )}

          {successMsg && (
            <div className="p-3.5 rounded-xl bg-emerald-50 border border-emerald-200 text-emerald-800 text-xs font-semibold flex items-center gap-2">
              <CheckCircle2 className="w-4 h-4 text-emerald-600 shrink-0" />
              <span>{successMsg}</span>
            </div>
          )}

          {/* TAB 1: COMBINED FILE / TEXT + LISTENING MEDIA */}
          {sourceTab === "combined" && (
            <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
              <div className="space-y-3">
                <input
                  ref={combinedFileRef}
                  type="file"
                  accept=".zip,.json,.csv,.xlsx,.xls,.txt,.pdf,.docx,.doc"
                  onChange={(e) => {
                    void handleParseCombinedFile(e.target.files?.[0]);
                    e.target.value = "";
                  }}
                  className="hidden"
                />
                <button
                  type="button"
                  onClick={() => combinedFileRef.current?.click()}
                  disabled={isParsingFile}
                  className="w-full py-5 px-4 rounded-2xl border-2 border-dashed border-blue-300 bg-blue-50/40 hover:bg-blue-50 flex flex-col items-center justify-center gap-2 transition cursor-pointer"
                >
                  {isParsingFile ? (
                    <Loader2 className="w-6 h-6 text-blue-600 animate-spin" />
                  ) : (
                    <Upload className="w-6 h-6 text-blue-600" />
                  )}
                  <span className="text-xs font-extrabold text-slate-800">
                    Bấm chọn File Import Full 7 Part (.ZIP / .JSON / .XLSX / .CSV / .TXT / .PDF / .DOCX)
                  </span>
                  <span className="text-[11px] text-slate-500">
                    {MOCK_PART_SPECIFICATIONS.ALL.rangeLabel} (200 câu chuẩn ETS) · Hoặc dùng khung Dán nhanh bên dưới
                  </span>
                </button>

                <div className="space-y-1.5">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <span className="text-xs font-bold text-slate-700 flex items-center gap-1.5">
                      <ClipboardPaste className="w-3.5 h-3.5 text-blue-600" />
                      Dán nhanh (Quick Paste) — Đủ 7 Part (Câu 1 – 200):
                    </span>
                    <button
                      type="button"
                      onClick={() => {
                        const parsed = parseRawTextSevenParts(rawTextInput, "ALL");
                        if (parsed.length === 0) {
                          showErrorBanner("Không bóc tách được câu hỏi hợp lệ từ văn bản đã dán.");
                          return;
                        }
                        void applyMediaToQuestions(parsed, uploadedMedia, longAudioInfo, folderSlug).then((res) => {
                          mergeQuestionsByPart(res, "replace_all");
                          setAssemblySummary([]);
                          const check = validateSevenPartCompleteness(res);
                          if (!check.isAllSevenPresent) {
                            showErrorBanner(formatMissingPartsError(check.missingParts));
                          } else {
                            setSuccessMsg(`Đã bóc tách ${res.length}/200 câu hỏi đủ 7 Part từ Dán nhanh!`);
                          }
                        });
                      }}
                      className="px-3 py-1.5 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-xs font-bold cursor-pointer shadow-xs"
                    >
                      <Sparkles className="w-3 h-3 inline mr-1" />
                      Phân tích &amp; Bóc tách
                    </button>
                  </div>
                  <textarea
                    rows={6}
                    value={rawTextInput}
                    onChange={(e) => setRawTextInput(e.target.value)}
                    placeholder={MOCK_PART_SPECIFICATIONS.ALL.pastePlaceholder}
                    className="w-full p-3 rounded-xl border border-slate-200 text-xs font-mono bg-slate-50 focus:bg-white focus:outline-none focus:ring-2 focus:ring-blue-600"
                  />
                </div>
              </div>

              {/* Listening Media Attachment Card */}
              <div className="rounded-2xl border border-indigo-200 bg-indigo-50/40 p-4 space-y-3 flex flex-col justify-between">
                <div className="space-y-2">
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-xs font-extrabold uppercase tracking-wider text-indigo-800 flex items-center gap-1.5">
                      <Headphones className="w-4 h-4" />
                      Đính kèm Audio &amp; Ảnh cho Part 1–4
                    </span>
                    <div className="flex items-center gap-1.5 bg-white px-2.5 py-1 rounded-lg border border-slate-200">
                      <span className="text-[11px] font-semibold text-slate-500">Thư mục:</span>
                      <input
                        type="text"
                        placeholder="test_11"
                        value={folderSlug}
                        onChange={(e) => setFolderSlug(e.target.value)}
                        className="w-20 text-xs font-mono text-slate-800 focus:outline-hidden"
                      />
                    </div>
                  </div>
                  <p className="text-xs text-slate-600 leading-relaxed">
                    Áp dụng y hệt cơ chế ghép Audio/Ảnh của khung Listening: upload hàng loạt MP3 + JPG/PNG (VD <code className="font-mono">q1.mp3</code>, <code className="font-mono">q1.jpg</code>, <code className="font-mono">c1.mp3</code>, <code className="font-mono">talk1.mp3</code>) hoặc 1 file Audio dài 45 phút để tự cắt mốc thời gian!
                  </p>
                </div>

                <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                  <label className="flex items-center justify-center gap-2 py-3 px-3 rounded-xl bg-indigo-600 hover:bg-indigo-700 text-white text-xs font-bold cursor-pointer transition shadow-xs">
                    {uploadingMediaMode === "batch" ? (
                      <Loader2 className="w-4 h-4 animate-spin" />
                    ) : (
                      <FolderUp className="w-4 h-4" />
                    )}
                    <span>
                      {uploadingMediaMode === "batch"
                        ? "Đang tải media..."
                        : uploadedMedia.length > 0
                        ? `Đã gắn ${uploadedMedia.length} file`
                        : "Chọn nhiều MP3 / Ảnh"}
                    </span>
                    <input
                      type="file"
                      multiple
                      accept=".mp3,.wav,.ogg,.m4a,.png,.jpg,.jpeg,.webp,audio/*,image/*"
                      className="hidden"
                      disabled={uploadingMediaMode !== null}
                      onChange={(e) => {
                        void handleAttachMediaFiles(e.target.files);
                        e.target.value = "";
                      }}
                    />
                  </label>

                  <label className="flex items-center justify-center gap-2 py-3 px-3 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-bold cursor-pointer transition shadow-xs">
                    {uploadingMediaMode === "long" ? (
                      <Loader2 className="w-4 h-4 animate-spin" />
                    ) : (
                      <Scissors className="w-4 h-4" />
                    )}
                    <span>
                      {uploadingMediaMode === "long"
                        ? "Đang cắt Audio..."
                        : longAudioInfo
                        ? "Đã cắt 1 Audio dài"
                        : "Hoặc 1 Audio dài (tự cắt)"}
                    </span>
                    <input
                      type="file"
                      accept=".mp3,.wav,.ogg,.m4a,audio/*"
                      className="hidden"
                      disabled={uploadingMediaMode !== null}
                      onChange={(e) => {
                        void handleAttachLongAudio(e.target.files?.[0]);
                        e.target.value = "";
                      }}
                    />
                  </label>
                </div>
              </div>
            </div>
          )}

          {/* TAB 2: TÁCH TỪ KHO LISTENING + TÁCH TỪ KHO READING (ĐỦ HẾT THÌ DỪNG) */}
          {sourceTab === "from_library" && (
            <div className="p-4 rounded-2xl border border-slate-200 bg-slate-50/60 space-y-4">
              {loadingLibrary ? (
                <div className="py-8 text-center text-xs text-slate-500 flex items-center justify-center gap-2">
                  <Loader2 className="w-4 h-4 animate-spin text-blue-600" />
                  <span>Đang tải danh sách bài nghe Listening &amp; bài đọc Reading...</span>
                </div>
              ) : (
                <>
                  <div className="p-3 rounded-xl bg-blue-50/80 border border-blue-200 text-xs text-blue-900 flex flex-wrap items-center justify-between gap-2">
                    <span>
                      Hệ thống tự động tách câu từ các bài <strong>Listening</strong> (đủ P1: 6, P2: 25, P3: 39, P4: 30 thì dừng) và các bài <strong>Reading</strong> (đủ P5: 30, P6: 16, P7: 54 thì dừng) rồi ghép đúng cấu trúc 7 Part vào đề mới.
                    </span>
                    <label className="inline-flex items-center gap-1.5 font-bold cursor-pointer shrink-0">
                      <input
                        type="checkbox"
                        checked={randomizeAssembly}
                        onChange={(e) => setRandomizeAssembly(e.target.checked)}
                        className="w-4 h-4 rounded text-blue-600"
                      />
                      <span>Trộn ngẫu nhiên bài nguồn</span>
                    </label>
                  </div>

                  <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
                    <div className="min-w-0 overflow-hidden space-y-2.5 bg-white p-3.5 rounded-2xl border border-indigo-200 flex flex-col justify-between">
                      <div className="space-y-2.5">
                        <div className="flex items-center justify-between gap-2 flex-wrap">
                          <p className="text-xs font-extrabold text-indigo-800 flex items-center gap-1.5">
                            <Headphones className="w-4 h-4 shrink-0" />
                            <span>Kho Listening (Kế thừa chuẩn Part 1–4):</span>
                          </p>
                          <button
                            type="button"
                            onClick={() => void handleAssembleListeningOnlyFromLibrary()}
                            disabled={isParsingFile || libraryListeningCards.length === 0}
                            className="px-2.5 py-1 rounded-lg bg-indigo-600 hover:bg-indigo-700 disabled:opacity-50 text-white text-[11px] font-bold transition cursor-pointer"
                          >
                            Chỉ tách Listening (P1–4)
                          </button>
                        </div>
                        {(
                          [
                            { partName: "Part 1", need: 6 },
                            { partName: "Part 2", need: 25 },
                            { partName: "Part 3", need: 39 },
                            { partName: "Part 4", need: 30 },
                          ] as const
                        ).map(({ partName, need }) => {
                          const candidates = libraryListeningCards.filter((c) => c.part === partName);
                          const totalAvail = candidates.reduce((acc, c) => acc + (c.totalQuestions || 0), 0);
                          return (
                            <div key={partName} className="space-y-1">
                              <div className="flex items-center gap-2 min-w-0">
                                <span className="w-14 text-xs font-bold text-slate-700 shrink-0">{partName}</span>
                                <select
                                  value={selectedListeningIds[partName] || ""}
                                  onChange={(e) =>
                                    setSelectedListeningIds((prev) => ({ ...prev, [partName]: e.target.value }))
                                  }
                                  className="min-w-0 flex-1 w-full max-w-full h-9 px-2.5 rounded-xl border border-slate-200 text-xs bg-slate-50 truncate"
                                >
                                  <option value="">Tự động tách từ kho {partName} ({candidates.length} bài · {totalAvail} câu)</option>
                                  {candidates.map((c) => (
                                    <option key={c.id} value={c.id}>
                                      {c.title || c.id} ({c.totalQuestions} câu)
                                    </option>
                                  ))}
                                </select>
                              </div>
                              <div className="pl-16 text-[10px] font-semibold text-slate-500">
                                Kho {partName} hiện có{" "}
                                <span className={totalAvail >= need ? "text-emerald-700 font-bold" : "text-amber-700 font-bold"}>
                                  {totalAvail}/{need} câu chuẩn
                                </span>
                                {totalAvail < need ? ` (Cần thêm ${need - totalAvail} câu hoặc nạp ở tab Ghép File lẻ)` : " ✓"}
                              </div>
                            </div>
                          );
                        })}
                      </div>
                    </div>

                    <div className="min-w-0 overflow-hidden space-y-2.5 bg-white p-3.5 rounded-2xl border border-emerald-200 flex flex-col justify-between">
                      <div className="space-y-2.5">
                        <div className="flex items-center justify-between gap-2 flex-wrap">
                          <p className="text-xs font-extrabold text-emerald-800 flex items-center gap-1.5">
                            <BookOpen className="w-4 h-4 shrink-0" />
                            <span>Kho Reading (Kế thừa chuẩn Part 5–7):</span>
                          </p>
                          <button
                            type="button"
                            onClick={() => void handleAssembleReadingOnlyFromLibrary()}
                            disabled={isParsingFile || libraryReadingCards.length === 0}
                            className="px-2.5 py-1 rounded-lg bg-emerald-600 hover:bg-emerald-700 disabled:opacity-50 text-white text-[11px] font-bold transition cursor-pointer"
                          >
                            Chỉ tách Reading (P5–7)
                          </button>
                        </div>
                        {(
                          [
                            { key: "part5", label: "Part 5", need: 30 },
                            { key: "part6", label: "Part 6", need: 16 },
                            { key: "part7", label: "Part 7", need: 54 },
                          ] as const
                        ).map(({ key, label, need }) => {
                          const candidates = libraryReadingCards.filter((c) => c.category === key);
                          const totalAvail = candidates.reduce((acc, c) => acc + (c.totalQuestions || 0), 0);
                          return (
                            <div key={key} className="space-y-1">
                              <div className="flex items-center gap-2 min-w-0">
                                <span className="w-14 text-xs font-bold text-slate-700 shrink-0">{label}</span>
                                <select
                                  value={selectedReadingIds[key] || ""}
                                  onChange={(e) =>
                                    setSelectedReadingIds((prev) => ({ ...prev, [key]: e.target.value }))
                                  }
                                  className="min-w-0 flex-1 w-full max-w-full h-9 px-2.5 rounded-xl border border-slate-200 text-xs bg-slate-50 truncate"
                                >
                                  <option value="">Tự động tách từ kho {label} ({candidates.length} bài · {totalAvail} câu)</option>
                                  {candidates.map((c) => (
                                    <option key={c.id} value={c.id}>
                                      {c.title} ({c.totalQuestions} câu · {c.status === "draft" ? "Nháp" : "Đã phát hành"})
                                    </option>
                                  ))}
                                </select>
                              </div>
                              <div className="pl-16 text-[10px] font-semibold text-slate-500">
                                Kho {label} hiện có{" "}
                                <span className={totalAvail >= need ? "text-emerald-700 font-bold" : "text-amber-700 font-bold"}>
                                  {totalAvail}/{need} câu chuẩn
                                </span>
                                {totalAvail < need ? ` (Cần thêm ${need - totalAvail} câu hoặc bổ sung ở tab Ghép File lẻ)` : " ✓"}
                              </div>
                            </div>
                          );
                        })}
                      </div>
                    </div>
                  </div>

                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <span className="text-[11px] text-slate-500">
                      Cấp độ đề đang chọn: <strong className="text-slate-800">{difficulty}</strong>
                    </span>
                    <button
                      type="button"
                      onClick={() => void handleAssembleFromLibrary()}
                      disabled={isParsingFile}
                      className="inline-flex items-center gap-2 px-4 py-2.5 rounded-xl bg-blue-600 hover:bg-blue-700 text-white text-xs font-extrabold shadow-xs cursor-pointer"
                    >
                      {isParsingFile ? <Loader2 className="w-4 h-4 animate-spin" /> : <Sparkles className="w-4 h-4" />}
                      <span>Tách Listening &amp; Reading đủ 7 Part rồi ghép đề</span>
                    </button>
                  </div>
                </>
              )}
            </div>
          )}

          {/* TAB 3: TÁCH TỪ LISTENING + NGÂN HÀNG CÂU HỎI (CHỈ CÂU CÓ GHI PART 5-7) */}
          {sourceTab === "from_question_bank" && (
            <div className="p-4 rounded-2xl border border-slate-200 bg-slate-50/60 space-y-4">
              {loadingLibrary ? (
                <div className="py-8 text-center text-xs text-slate-500 flex items-center justify-center gap-2">
                  <Loader2 className="w-4 h-4 animate-spin text-blue-600" />
                  <span>Đang tải kho Listening &amp; Ngân hàng câu hỏi...</span>
                </div>
              ) : (
                <>
                  <div className="p-3 rounded-xl bg-indigo-50/80 border border-indigo-200 text-xs text-indigo-950 flex flex-wrap items-center justify-between gap-2">
                    <span>
                      Lấy tách từ kho <strong>Listening</strong> (đủ P1–P4: 100 câu thì dừng) + lấy từ <strong>Ngân hàng câu hỏi</strong> (<strong>chỉ lấy câu có ghi rõ Part 5, Part 6, Part 7</strong>, bỏ qua câu Grammar/Vocabulary không ghi Part; ưu tiên câu khớp cấp độ <strong>{difficulty}</strong>).
                    </span>
                    <label className="inline-flex items-center gap-1.5 font-bold cursor-pointer shrink-0">
                      <input
                        type="checkbox"
                        checked={randomizeAssembly}
                        onChange={(e) => setRandomizeAssembly(e.target.checked)}
                        className="w-4 h-4 rounded text-blue-600"
                      />
                      <span>Trộn ngẫu nhiên câu hỏi</span>
                    </label>
                  </div>

                  <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
                    <div className="min-w-0 overflow-hidden space-y-2.5 bg-white p-3.5 rounded-2xl border border-indigo-200 flex flex-col justify-between">
                      <div className="space-y-2.5">
                        <div className="flex items-center justify-between gap-2 flex-wrap">
                          <p className="text-xs font-extrabold text-indigo-800 flex items-center gap-1.5">
                            <Headphones className="w-4 h-4 shrink-0" />
                            <span>Phần Listening (Kho Listening P1–4):</span>
                          </p>
                          <button
                            type="button"
                            onClick={() => void handleAssembleListeningOnlyFromLibrary()}
                            disabled={isParsingFile || libraryListeningCards.length === 0}
                            className="px-2.5 py-1 rounded-lg bg-indigo-600 hover:bg-indigo-700 disabled:opacity-50 text-white text-[11px] font-bold transition cursor-pointer"
                          >
                            Chỉ tách Listening (P1–4)
                          </button>
                        </div>
                        {(
                          [
                            { partName: "Part 1", need: 6 },
                            { partName: "Part 2", need: 25 },
                            { partName: "Part 3", need: 39 },
                            { partName: "Part 4", need: 30 },
                          ] as const
                        ).map(({ partName, need }) => {
                          const candidates = libraryListeningCards.filter((c) => c.part === partName);
                          const totalAvail = candidates.reduce((acc, c) => acc + (c.totalQuestions || 0), 0);
                          return (
                            <div key={partName} className="space-y-1">
                              <div className="flex items-center gap-2 min-w-0">
                                <span className="w-14 text-xs font-bold text-slate-700 shrink-0">{partName}</span>
                                <select
                                  value={selectedListeningIds[partName] || ""}
                                  onChange={(e) =>
                                    setSelectedListeningIds((prev) => ({ ...prev, [partName]: e.target.value }))
                                  }
                                  className="min-w-0 flex-1 w-full max-w-full h-9 px-2.5 rounded-xl border border-slate-200 text-xs bg-slate-50 truncate"
                                >
                                  <option value="">Tự động tách từ kho {partName} ({candidates.length} bài · {totalAvail} câu)</option>
                                  {candidates.map((c) => (
                                    <option key={c.id} value={c.id}>
                                      {c.title || c.id} ({c.totalQuestions} câu)
                                    </option>
                                  ))}
                                </select>
                              </div>
                              <div className="pl-16 text-[10px] font-semibold text-slate-500">
                                Kho {partName} có{" "}
                                <span className={totalAvail >= need ? "text-emerald-700 font-bold" : "text-amber-700 font-bold"}>
                                  {totalAvail}/{need} câu
                                </span>
                              </div>
                            </div>
                          );
                        })}
                      </div>

                      <label className="flex items-start gap-2 pt-2 border-t border-slate-100 text-[11px] font-semibold text-slate-700 cursor-pointer">
                        <input
                          type="checkbox"
                          checked={qbFallbackListening}
                          onChange={(e) => setQbFallbackListening(e.target.checked)}
                          className="w-3.5 h-3.5 mt-0.5 rounded text-indigo-600"
                        />
                        <span>
                          Tự động bù Part 1–4 từ <strong>Ngân hàng câu hỏi</strong> nếu kho Listening thiếu (hiện có{" "}
                          <strong className="text-indigo-700">{questionBankReadingStats.listeningTotal}</strong> câu Part 1–4 trong Ngân hàng)
                        </span>
                      </label>
                    </div>

                    <div className="min-w-0 overflow-hidden space-y-3 bg-white p-3.5 rounded-2xl border border-emerald-200 flex flex-col justify-between">
                      <div className="space-y-2.5">
                        <div className="flex items-center justify-between gap-2 flex-wrap">
                          <p className="text-xs font-extrabold text-emerald-800 flex items-center gap-1.5">
                            <Database className="w-4 h-4 shrink-0" />
                            <span>Ngân hàng câu hỏi Admin (kế thừa đầy đủ cơ chế V2):</span>
                          </p>
                          <div className="flex items-center gap-1.5 flex-wrap">
                            <button
                              type="button"
                              onClick={() => setQbCreateModalOpen(true)}
                              className="px-2 py-1 rounded-lg border border-blue-200 bg-blue-50 hover:bg-blue-100 text-blue-800 text-[11px] font-bold inline-flex items-center gap-1 cursor-pointer transition"
                              title="Tạo câu hỏi mới trực tiếp vào Ngân hàng (tự động duyệt APPROVED)"
                            >
                              <Plus className="w-3 h-3" />
                              <span>Tạo câu mới</span>
                            </button>
                            <button
                              type="button"
                              onClick={() => void handleSyncSourcesToQuestionBank()}
                              disabled={qbSyncingSources}
                              className="px-2 py-1 rounded-lg border border-amber-200 bg-amber-50 hover:bg-amber-100 disabled:opacity-50 text-amber-800 text-[11px] font-bold inline-flex items-center gap-1 cursor-pointer transition"
                              title="Đồng bộ câu hỏi từ Listening / Reading / Mock Test vào Ngân hàng"
                            >
                              <RefreshCw className={`w-3 h-3 ${qbSyncingSources ? "animate-spin" : ""}`} />
                              <span>{qbSyncingSources ? "Đang đồng bộ..." : "Đồng bộ nguồn → NH"}</span>
                            </button>
                            <button
                              type="button"
                              onClick={handleAssembleQuestionBankReadingOnly}
                              disabled={isParsingFile || questionBankReadingStats.readingTotal === 0}
                              className="px-2.5 py-1 rounded-lg bg-emerald-600 hover:bg-emerald-700 disabled:opacity-50 text-white text-[11px] font-bold transition cursor-pointer"
                            >
                              Chỉ tách P5–7
                            </button>
                            <button
                              type="button"
                              onClick={handleAssembleSevenPartsFromQuestionBankOnly}
                              disabled={
                                isParsingFile ||
                                questionBankReadingStats.listeningTotal + questionBankReadingStats.readingTotal === 0
                              }
                              className="px-2.5 py-1 rounded-lg bg-indigo-600 hover:bg-indigo-700 disabled:opacity-50 text-white text-[11px] font-bold transition cursor-pointer"
                              title="Tách cả Part 1–4 Listening & Part 5–7 Reading trực tiếp từ Ngân hàng câu hỏi"
                            >
                              Tách cả 7 Part NH
                            </button>
                          </div>
                        </div>

                        {/* Đồng bộ Ngân hàng V2: trạng thái APPROVED/DRAFT + Import File (Dry-run + Rollback) */}
                        <div className="rounded-xl border border-indigo-100 bg-indigo-50/50 p-2.5 space-y-2">
                          <div className="flex flex-wrap items-center justify-between gap-2 text-[11px]">
                            <div className="flex flex-wrap items-center gap-1.5">
                              <span className="px-2 py-0.5 rounded-full bg-emerald-100 text-emerald-800 font-bold">
                                APPROVED: {qbSummaryV2?.approvedCount ?? questionBankReadingStats.readingTotal}
                              </span>
                              {(qbSummaryV2?.draftPendingCount ?? 0) > 0 && (
                                <span className="px-2 py-0.5 rounded-full bg-amber-100 text-amber-800 font-bold">
                                  Chờ duyệt DRAFT: {qbSummaryV2?.draftPendingCount}
                                </span>
                              )}
                              {qbImportBatchId && (
                                <button
                                  type="button"
                                  onClick={() => setQbImportBatchId("")}
                                  className="px-2 py-0.5 rounded-full bg-indigo-100 text-indigo-800 font-bold hover:bg-indigo-200 cursor-pointer"
                                >
                                  Đang lọc Lô {qbImportBatchId.slice(0, 8)}… ×
                                </button>
                              )}
                            </div>
                            <div className="flex flex-wrap items-center gap-1.5">
                              {(qbSummaryV2?.draftPendingCount ?? 0) > 0 && (
                                <button
                                  type="button"
                                  disabled={approvingQbDrafts}
                                  onClick={() => void handleQuickApproveQbDraftsInTab3()}
                                  className="px-2 py-0.5 rounded-lg bg-emerald-600 hover:bg-emerald-700 text-white font-bold cursor-pointer disabled:opacity-50"
                                >
                                  {approvingQbDrafts ? "Đang duyệt..." : "Duyệt nhanh nháp"}
                                </button>
                              )}
                              <button
                                type="button"
                                onClick={() => setShowQbV2ImportPanel((v) => !v)}
                                className="px-2 py-0.5 rounded-lg border border-indigo-300 bg-white hover:bg-indigo-100 text-indigo-800 font-bold cursor-pointer"
                              >
                                {showQbV2ImportPanel ? "Ẩn Import File V2" : "+ Import File V2 (Dry-run)"}
                              </button>
                            </div>
                          </div>

                          {recentCommittedQbBatch && (
                            <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-emerald-300 bg-emerald-50 px-2.5 py-2 text-[11px] text-emerald-950">
                              <span>
                                <strong>Lô vừa Import ({recentCommittedQbBatch.batchId.slice(0, 8)}…):</strong>{" "}
                                Đã ghi {recentCommittedQbBatch.importedCount} câu vào Ngân hàng ở trạng thái DRAFT.
                              </span>
                              <div className="flex items-center gap-1.5 flex-wrap">
                                <button
                                  type="button"
                                  disabled={approvingQbDrafts}
                                  onClick={() => void handleQuickApproveQbDraftsInTab3(recentCommittedQbBatch.batchId)}
                                  className="px-2 py-1 rounded-md border border-emerald-300 bg-white hover:bg-emerald-100 font-bold text-emerald-800 cursor-pointer disabled:opacity-50"
                                >
                                  Duyệt riêng lô này
                                </button>
                                <button
                                  type="button"
                                  disabled={approvingQbDrafts}
                                  onClick={() => void handlePullQbBatchIntoMock(recentCommittedQbBatch.batchId)}
                                  className="px-2 py-1 rounded-md bg-emerald-600 hover:bg-emerald-700 font-bold text-white cursor-pointer disabled:opacity-50"
                                >
                                  Duyệt &amp; Nạp lô vào đề
                                </button>
                              </div>
                            </div>
                          )}

                          {showQbV2ImportPanel && (
                            <div className="rounded-xl border border-indigo-200 bg-white p-2.5 sm:p-3 max-h-[42vh] overflow-y-auto">
                              <QuestionBankImportWorkflowPanel
                                refreshTrigger={qbV2RefreshTick}
                                onNotify={(msg) => setSuccessMsg(msg)}
                                onBatchCommitted={(report: QuestionBankImportReportDto) => {
                                  setRecentCommittedQbBatch({
                                    batchId: report.batchId,
                                    importedCount: report.importedCount,
                                  });
                                  setQbV2RefreshTick((n) => n + 1);
                                  void refreshQuestionBankAndListening();
                                }}
                                onContentChanged={() => {
                                  setQbV2RefreshTick((n) => n + 1);
                                  void refreshQuestionBankAndListening();
                                }}
                              />
                            </div>
                          )}
                        </div>

                        {/* Bộ lọc kế thừa đầy đủ từ QuestionFilterBar của Ngân hàng câu hỏi Admin */}
                        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-2">
                          <select
                            value={qbPartFilter}
                            onChange={(e) => setQbPartFilter(e.target.value as MockImportPartKey | "ALL")}
                            className="h-8 px-2 rounded-lg border border-slate-200 text-[11px] font-semibold bg-slate-50 text-slate-700"
                            aria-label="Lọc theo Part Ngân hàng câu hỏi"
                          >
                            <option value="ALL">Tất cả Part (1–7)</option>
                            <option value="PART_1">Part 1 · Mô tả tranh</option>
                            <option value="PART_2">Part 2 · Hỏi đáp</option>
                            <option value="PART_3">Part 3 · Hội thoại</option>
                            <option value="PART_4">Part 4 · Bài nói</option>
                            <option value="PART_5">Part 5 · Điền câu</option>
                            <option value="PART_6">Part 6 · Điền đoạn</option>
                            <option value="PART_7">Part 7 · Đọc hiểu</option>
                          </select>

                          <select
                            value={qbOriginFilter}
                            onChange={(e) => setQbOriginFilter(e.target.value)}
                            className="h-8 px-2 rounded-lg border border-slate-200 text-[11px] font-semibold bg-slate-50 text-slate-700"
                            aria-label="Lọc theo nguồn gốc câu hỏi"
                          >
                            <option value="ALL">Mọi nguồn gốc (Origin)</option>
                            <option value="MANUAL">Tạo thủ công (MANUAL)</option>
                            <option value="IMPORT_FILE">Import file V2</option>
                            <option value="MOCK_TEST">Từ Đề thi thử</option>
                            <option value="LISTENING_ITEM">Từ kho Listening</option>
                            <option value="READING_ITEM">Từ kho Reading</option>
                            <option value="VOCABULARY_AI">AI Từ vựng</option>
                          </select>

                          <select
                            value={qbImportBatchId}
                            onChange={(e) => setQbImportBatchId(e.target.value)}
                            className="h-8 px-2 rounded-lg border border-slate-200 text-[11px] font-semibold bg-slate-50 text-slate-700"
                            aria-label="Lọc theo lô Import V2"
                          >
                            <option value="">Tất cả Lô Import V2 ({qbImportBatches.length})</option>
                            {qbImportBatches
                              .filter((b) => b.status === "COMMITTED")
                              .map((b) => (
                                <option key={b.id} value={b.id}>
                                  Lô {b.id.slice(0, 8)} · {b.fileName} ({b.createdCount})
                                </option>
                              ))}
                          </select>

                          <select
                            value={qbApprovalFilter}
                            onChange={(e) =>
                              setQbApprovalFilter(e.target.value as "ALL" | "APPROVED" | "DRAFT")
                            }
                            className="h-8 px-2 rounded-lg border border-slate-200 text-[11px] font-semibold bg-slate-50 text-slate-700"
                            aria-label="Lọc trạng thái duyệt Ngân hàng câu hỏi"
                          >
                            <option value="ALL">Mọi trạng thái duyệt</option>
                            <option value="APPROVED">Chỉ đã duyệt (APPROVED)</option>
                            <option value="DRAFT">Chờ duyệt (DRAFT)</option>
                          </select>

                          <select
                            value={qbDifficultyFilter}
                            onChange={(e) =>
                              setQbDifficultyFilter(e.target.value as QuestionDifficulty | "ALL")
                            }
                            className="h-8 px-2 rounded-lg border border-slate-200 text-[11px] font-semibold bg-slate-50 text-slate-700"
                            aria-label="Lọc theo band điểm Ngân hàng câu hỏi"
                          >
                            <option value="ALL">Tất cả Band điểm</option>
                            {QUESTION_DIFFICULTY_BANDS.map((band) => (
                              <option key={band} value={band}>
                                Band {band}
                              </option>
                            ))}
                          </select>

                          <select
                            value={qbStatusFilter}
                            onChange={(e) =>
                              setQbStatusFilter(e.target.value as "ALL" | "PUBLISHED" | "DRAFT")
                            }
                            className="h-8 px-2 rounded-lg border border-slate-200 text-[11px] font-semibold bg-slate-50 text-slate-700"
                            aria-label="Lọc theo trạng thái Ngân hàng câu hỏi"
                          >
                            <option value="ALL">Tất cả trạng thái</option>
                            <option value="PUBLISHED">Đã xuất bản</option>
                            <option value="DRAFT">Bản nháp</option>
                          </select>

                          <input
                            type="text"
                            value={qbKeyword}
                            onChange={(e) => setQbKeyword(e.target.value)}
                            placeholder="Lọc mã / câu hỏi / transcript / đoạn văn..."
                            className="h-8 sm:col-span-2 px-2.5 rounded-lg border border-slate-200 text-[11px] bg-slate-50 focus:bg-white focus:outline-none focus:border-emerald-500"
                          />
                        </div>

                        {/* Thống kê đầy đủ cả 7 Part trong Ngân hàng câu hỏi khớp bộ lọc */}
                        <div className="space-y-1.5">
                          <div className="grid grid-cols-4 gap-1.5 text-center text-[11px]">
                            <div className="p-1.5 rounded-xl bg-indigo-50/70 border border-indigo-200">
                              <div className="font-bold text-indigo-800">Part 1</div>
                              <div className="font-mono font-extrabold text-indigo-700">
                                {questionBankReadingStats.PART_1} / 6
                              </div>
                            </div>
                            <div className="p-1.5 rounded-xl bg-indigo-50/70 border border-indigo-200">
                              <div className="font-bold text-indigo-800">Part 2</div>
                              <div className="font-mono font-extrabold text-indigo-700">
                                {questionBankReadingStats.PART_2} / 25
                              </div>
                            </div>
                            <div className="p-1.5 rounded-xl bg-indigo-50/70 border border-indigo-200">
                              <div className="font-bold text-indigo-800">Part 3</div>
                              <div className="font-mono font-extrabold text-indigo-700">
                                {questionBankReadingStats.PART_3} / 39
                              </div>
                            </div>
                            <div className="p-1.5 rounded-xl bg-indigo-50/70 border border-indigo-200">
                              <div className="font-bold text-indigo-800">Part 4</div>
                              <div className="font-mono font-extrabold text-indigo-700">
                                {questionBankReadingStats.PART_4} / 30
                              </div>
                            </div>
                          </div>
                          <div className="grid grid-cols-3 gap-2 text-center text-xs">
                            <div className="p-1.5 rounded-xl bg-slate-50 border border-slate-200">
                              <div className="font-bold text-slate-700">Part 5</div>
                              <div className="font-mono font-extrabold text-blue-700">
                                {questionBankReadingStats.PART_5} / 30
                              </div>
                            </div>
                            <div className="p-1.5 rounded-xl bg-slate-50 border border-slate-200">
                              <div className="font-bold text-slate-700">Part 6</div>
                              <div className="font-mono font-extrabold text-blue-700">
                                {questionBankReadingStats.PART_6} / 16
                              </div>
                            </div>
                            <div className="p-1.5 rounded-xl bg-slate-50 border border-slate-200">
                              <div className="font-bold text-slate-700">Part 7</div>
                              <div className="font-mono font-extrabold text-blue-700">
                                {questionBankReadingStats.PART_7} / 54
                              </div>
                            </div>
                          </div>
                        </div>

                        <div className="flex flex-wrap items-center justify-between gap-2 text-[11px] text-slate-500">
                          <span>
                            Tự động bỏ qua{" "}
                            <strong>{questionBankReadingStats.ignoredUntagged}</strong> câu Grammar / Vocabulary / không ghi Part.
                          </span>
                          <button
                            type="button"
                            onClick={() => setShowQbQuestionList((v) => !v)}
                            className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg border border-slate-300 bg-slate-50 hover:bg-slate-100 text-slate-700 font-bold cursor-pointer"
                          >
                            <Eye className="w-3 h-3" />
                            <span>
                              {showQbQuestionList
                                ? "Ẩn danh sách chọn lẻ"
                                : `Xem & chọn từng câu (${filteredQuestionBankItems.length})`}
                            </span>
                          </button>
                        </div>

                        {showQbQuestionList && (
                          <div className="rounded-xl border border-slate-200 bg-slate-50/70 p-2 max-h-[38vh] overflow-y-auto space-y-1.5">
                            {filteredQuestionBankItems.length === 0 ? (
                              <p className="text-[11px] text-slate-500 text-center py-4">
                                Không có câu hỏi nào khớp bộ lọc hiện tại.
                              </p>
                            ) : (
                              <>
                                {filteredQuestionBankItems.slice(0, 40).map((item) => {
                                  const hasExplicitPart = Boolean(parseExplicitQuestionBankPart(item.part));
                                  return (
                                    <div
                                      key={item.id}
                                      className="flex items-start justify-between gap-2 rounded-lg border border-slate-200 bg-white px-2.5 py-2 text-[11px]"
                                    >
                                      <div className="min-w-0 flex-1 space-y-0.5">
                                        <div className="flex items-center gap-1.5 flex-wrap">
                                          <span className="font-mono font-bold text-blue-700">
                                            #{item.code || item.id}
                                          </span>
                                          <span className="px-1.5 py-0.5 rounded bg-indigo-50 text-indigo-800 font-bold text-[10px]">
                                            {item.part}
                                          </span>
                                          {item.origin && (
                                            <span className="px-1.5 py-0.5 rounded bg-slate-100 text-slate-600 font-semibold text-[10px]">
                                              {item.origin}
                                            </span>
                                          )}
                                          <span
                                            className={`px-1.5 py-0.5 rounded font-bold text-[10px] ${
                                              (item.approvalStatus || "DRAFT").toUpperCase() === "APPROVED"
                                                ? "bg-emerald-50 text-emerald-700"
                                                : "bg-amber-50 text-amber-700"
                                            }`}
                                          >
                                            {item.approvalStatus || "DRAFT"}
                                          </span>
                                          <span className="text-[10px] text-slate-500">
                                            {item.difficulty}
                                          </span>
                                        </div>
                                        <p className="text-slate-700 line-clamp-1">
                                          {item.questionText || item.transcript || item.passage || "(Chưa có nội dung)"}
                                        </p>
                                      </div>
                                      <div className="flex items-center gap-1 shrink-0">
                                        <button
                                          type="button"
                                          onClick={() => setQbDrawerQuestionId(item.id)}
                                          className="p-1.5 rounded-lg border border-slate-200 hover:bg-slate-100 text-slate-700 cursor-pointer"
                                          title="Xem chi tiết, lịch sử version & từ vựng (QuestionBankDetailDrawer)"
                                        >
                                          <Eye className="w-3.5 h-3.5" />
                                        </button>
                                        <button
                                          type="button"
                                          disabled={!hasExplicitPart}
                                          onClick={() => handleAddSingleQbQuestionToDraft(item)}
                                          className="px-2 py-1 rounded-lg bg-emerald-600 hover:bg-emerald-700 disabled:opacity-40 text-white font-bold inline-flex items-center gap-1 cursor-pointer"
                                          title={
                                            hasExplicitPart
                                              ? "Thêm câu hỏi này vào bản nháp đề thi"
                                              : "Câu Grammar/Vocabulary chưa gắn Part 1–7 không thể nạp trực tiếp"
                                          }
                                        >
                                          <Plus className="w-3 h-3" />
                                          <span>Thêm</span>
                                        </button>
                                      </div>
                                    </div>
                                  );
                                })}
                                {filteredQuestionBankItems.length > 40 && (
                                  <p className="text-[10px] text-slate-500 text-center pt-1">
                                    Đang hiển thị 40/{filteredQuestionBankItems.length} câu khớp. Hãy dùng bộ lọc Part/Nguồn/Từ khóa để thu hẹp thêm.
                                  </p>
                                )}
                              </>
                            )}
                          </div>
                        )}

                        {/* Kế thừa 2 luồng Import trực tiếp vào Ngân hàng câu hỏi Admin */}
                        <div className="grid grid-cols-2 gap-2 pt-1">
                          <button
                            type="button"
                            onClick={() => setQbListeningImportOpen(true)}
                            className="py-1.5 px-2.5 rounded-lg border border-indigo-200 bg-indigo-50/70 hover:bg-indigo-100 text-indigo-800 text-[11px] font-bold flex items-center justify-center gap-1 cursor-pointer transition"
                          >
                            <Upload className="w-3 h-3" />
                            <span>Import Listening → Ngân hàng</span>
                          </button>
                          <button
                            type="button"
                            onClick={() => setQbReadingImportOpen(true)}
                            className="py-1.5 px-2.5 rounded-lg border border-emerald-200 bg-emerald-50/70 hover:bg-emerald-100 text-emerald-800 text-[11px] font-bold flex items-center justify-center gap-1 cursor-pointer transition"
                          >
                            <Upload className="w-3 h-3" />
                            <span>Import Reading → Ngân hàng</span>
                          </button>
                        </div>
                      </div>

                      <button
                        type="button"
                        onClick={() => void handleAssembleFromListeningAndQuestionBank()}
                        disabled={isParsingFile}
                        className="w-full inline-flex items-center justify-center gap-2 px-4 py-2.5 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-extrabold shadow-xs cursor-pointer"
                      >
                        {isParsingFile ? <Loader2 className="w-4 h-4 animate-spin" /> : <Sparkles className="w-4 h-4" />}
                        <span>Tách Listening + Ngân hàng câu hỏi đủ 7 Part</span>
                      </button>
                    </div>
                  </div>
                </>
              )}
            </div>
          )}

          {/* TAB 4: SEPARATE LISTENING (PART 1-4) + READING (PART 5-7) FILES */}
          {sourceTab === "split_files" && (
            <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
              {/* Listening half — Kế thừa cơ chế Import 4 Part 1–4 của Listening Admin */}
              <div className="p-4 rounded-2xl border border-indigo-200 bg-indigo-50/40 space-y-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span className="text-xs font-extrabold text-indigo-800 flex items-center gap-1.5">
                    <Headphones className="w-4 h-4" />
                    1. Phần Listening (Kế thừa chuẩn Listening Admin)
                  </span>
                  <div className="flex items-center gap-1 text-[11px] font-bold flex-wrap">
                    <span className="px-1.5 py-0.5 rounded-md bg-white border border-indigo-200 text-indigo-800">
                      P1: {partCounts.PART_1}/6
                    </span>
                    <span className="px-1.5 py-0.5 rounded-md bg-white border border-indigo-200 text-indigo-800">
                      P2: {partCounts.PART_2}/25
                    </span>
                    <span className="px-1.5 py-0.5 rounded-md bg-white border border-indigo-200 text-indigo-800">
                      P3: {partCounts.PART_3}/39
                    </span>
                    <span className="px-1.5 py-0.5 rounded-md bg-white border border-indigo-200 text-indigo-800">
                      P4: {partCounts.PART_4}/30
                    </span>
                    {listeningCount > 0 && (
                      <button
                        type="button"
                        onClick={() =>
                          setQuestions((prev) =>
                            prev.filter((q) => !resolveCanonicalPart(q.part, q.questionNum).match(/PART_[1-4]/))
                          )
                        }
                        className="px-2 py-0.5 rounded-md bg-rose-50 hover:bg-rose-100 text-rose-700 border border-rose-200 cursor-pointer"
                        title="Xóa riêng phần Listening đã nạp"
                      >
                        Xóa Listening
                      </button>
                    )}
                  </div>
                </div>

                {/* Chọn phạm vi Part Listening giống Listening Admin (đủ 4 Part hoặc nạp từng Part 1..4) */}
                <div className="grid grid-cols-2 sm:grid-cols-5 gap-1.5">
                  {(
                    [
                      { id: "AUTO_ALL", label: "Đủ 4 Part (1–4)" },
                      { id: "PART_1", label: "Part 1 (6)" },
                      { id: "PART_2", label: "Part 2 (25)" },
                      { id: "PART_3", label: "Part 3 (39)" },
                      { id: "PART_4", label: "Part 4 (30)" },
                    ] as const
                  ).map((opt) => (
                    <button
                      key={opt.id}
                      type="button"
                      onClick={() => setListeningPartScope(opt.id)}
                      className={`py-1.5 px-1.5 rounded-lg text-[11px] font-bold border transition cursor-pointer ${
                        listeningPartScope === opt.id
                          ? "bg-indigo-600 text-white border-indigo-700 shadow-2xs"
                          : "bg-white text-slate-600 border-indigo-200 hover:bg-indigo-100/60"
                      }`}
                    >
                      {opt.label}
                    </button>
                  ))}
                </div>

                <input
                  ref={listeningFileRef}
                  type="file"
                  accept=".zip,.json,.csv,.xlsx,.xls,.txt"
                  onChange={(e) => {
                    void handleParseListeningFile(e.target.files?.[0]);
                    e.target.value = "";
                  }}
                  className="hidden"
                />

                <div className="flex flex-wrap items-center gap-2">
                  <button
                    type="button"
                    onClick={() => listeningFileRef.current?.click()}
                    disabled={isParsingFile}
                    className="flex-1 py-2.5 px-3 rounded-xl bg-white hover:bg-indigo-50 border border-indigo-200 text-xs font-bold text-slate-800 flex items-center justify-center gap-2 cursor-pointer"
                  >
                    {isParsingFile ? (
                      <Loader2 className="w-4 h-4 animate-spin text-indigo-600" />
                    ) : (
                      <Upload className="w-4 h-4 text-indigo-600" />
                    )}
                    <span>Chọn File / Gói ZIP Listening (ZIP / JSON / Excel / CSV / TXT)</span>
                  </button>
                  <button
                    type="button"
                    onClick={handleDownloadListeningCsvTemplate}
                    className="py-2.5 px-2.5 rounded-xl bg-white hover:bg-indigo-50 border border-indigo-200 text-xs font-bold text-indigo-700 inline-flex items-center gap-1 cursor-pointer"
                    title="Tải file mẫu CSV đúng chuẩn Listening Admin"
                  >
                    <Download className="w-3.5 h-3.5" />
                    <span>Mẫu CSV</span>
                  </button>
                  <button
                    type="button"
                    onClick={handleDownloadListeningJsonTemplate}
                    className="py-2.5 px-2.5 rounded-xl bg-white hover:bg-indigo-50 border border-indigo-200 text-xs font-bold text-indigo-700 inline-flex items-center gap-1 cursor-pointer"
                    title="Tải file mẫu JSON đúng chuẩn Listening Admin"
                  >
                    <FileJson2 className="w-3.5 h-3.5" />
                    <span>Mẫu JSON</span>
                  </button>
                </div>

                <div className="flex flex-wrap items-center gap-2">
                  <div className="flex items-center gap-1.5 bg-white px-2.5 py-1.5 rounded-xl border border-indigo-200">
                    <span className="text-[11px] font-semibold text-slate-500">Thư mục:</span>
                    <input
                      type="text"
                      placeholder="test_11"
                      value={folderSlug}
                      onChange={(e) => setFolderSlug(e.target.value)}
                      className="w-20 text-xs font-mono text-slate-800 focus:outline-hidden"
                    />
                  </div>
                  <label className="flex-1 flex items-center justify-center gap-1.5 py-2 px-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-700 text-white text-xs font-bold cursor-pointer">
                    <FolderUp className="w-3.5 h-3.5" />
                    <span>{uploadedMedia.length > 0 ? `${uploadedMedia.length} Media` : "Chọn MP3 / Ảnh"}</span>
                    <input
                      type="file"
                      multiple
                      accept=".mp3,.wav,.ogg,.m4a,.png,.jpg,.jpeg,.webp,audio/*,image/*"
                      className="hidden"
                      disabled={uploadingMediaMode !== null}
                      onChange={(e) => {
                        void handleAttachMediaFiles(e.target.files);
                        e.target.value = "";
                      }}
                    />
                  </label>
                  <label className="flex-1 flex items-center justify-center gap-1.5 py-2 px-2.5 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-bold cursor-pointer">
                    <Scissors className="w-3.5 h-3.5" />
                    <span>{longAudioInfo ? "Đã cắt Audio" : "1 Audio dài"}</span>
                    <input
                      type="file"
                      accept=".mp3,.wav,.ogg,.m4a,audio/*"
                      className="hidden"
                      disabled={uploadingMediaMode !== null}
                      onChange={(e) => {
                        void handleAttachLongAudio(e.target.files?.[0]);
                        e.target.value = "";
                      }}
                    />
                  </label>
                </div>

                {/* Dán nhanh (Quick Paste) chuẩn Listening Admin */}
                <div className="space-y-1.5 pt-1">
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-[11px] font-bold text-indigo-900 flex items-center gap-1">
                      <ClipboardPaste className="w-3.5 h-3.5 text-indigo-600" />
                      Hoặc Dán nhanh Listening (Bảng Excel TSV / Word Part 1–4):
                    </span>
                    <button
                      type="button"
                      onClick={() => void handleParseListeningQuickPaste()}
                      className="px-2.5 py-1 rounded-lg bg-indigo-600 hover:bg-indigo-700 text-white text-[11px] font-bold cursor-pointer inline-flex items-center gap-1"
                    >
                      <Sparkles className="w-3 h-3" />
                      <span>Phân tích Listening</span>
                    </button>
                  </div>
                  <textarea
                    rows={4}
                    value={listeningPasteText}
                    onChange={(e) => setListeningPasteText(e.target.value)}
                    placeholder="Dán bảng copy từ Excel/Google Sheets (Tab) hoặc khối văn bản Câu 1.. (A)..(D) Đáp án: A · Transcript: ..."
                    className="w-full p-2.5 rounded-xl border border-indigo-200 text-xs font-mono bg-white focus:outline-none focus:ring-2 focus:ring-indigo-600"
                  />
                </div>

                <p className="text-[11px] text-slate-600 leading-relaxed">
                  Hỗ trợ đầy đủ định dạng Listening Admin: JSON mảng bài / <code className="font-mono">audioUnits</code>, gói <code className="font-mono">.ZIP</code>, Excel <code className="font-mono">.xlsx</code>, CSV &amp; dán nhanh — tự ghép MP3/Ảnh (<code className="font-mono">q1.mp3</code>, <code className="font-mono">c1.mp3</code>, <code className="font-mono">talk1.mp3</code>) hoặc cắt 1 Audio dài; dùng khung <strong>AI Studio Listening (Part 1–4)</strong> ngay bên dưới để cho AI tự nghe đối chiếu âm thanh!
                </p>
              </div>

              {/* Reading half — Kế thừa cơ chế Import 3 Part 5, 6, 7 của Reading Admin */}
              <div className="p-4 rounded-2xl border border-emerald-200 bg-emerald-50/40 space-y-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span className="text-xs font-extrabold text-emerald-800 flex items-center gap-1.5">
                    <BookOpen className="w-4 h-4" />
                    2. Phần Reading (Kế thừa chuẩn Reading Admin)
                  </span>
                  <div className="flex items-center gap-1.5 text-[11px] font-bold">
                    <span className="px-2 py-0.5 rounded-md bg-white border border-emerald-200 text-emerald-800">
                      P5: {partCounts.PART_5}/30
                    </span>
                    <span className="px-2 py-0.5 rounded-md bg-white border border-emerald-200 text-emerald-800">
                      P6: {partCounts.PART_6}/16
                    </span>
                    <span className="px-2 py-0.5 rounded-md bg-white border border-emerald-200 text-emerald-800">
                      P7: {partCounts.PART_7}/54
                    </span>
                    {readingCount > 0 && (
                      <button
                        type="button"
                        onClick={() =>
                          setQuestions((prev) =>
                            prev.filter((q) => !resolveCanonicalPart(q.part, q.questionNum).match(/PART_[5-7]/))
                          )
                        }
                        className="px-2 py-0.5 rounded-md bg-rose-50 hover:bg-rose-100 text-rose-700 border border-rose-200 cursor-pointer"
                        title="Xóa riêng phần Reading đã nạp"
                      >
                        Xóa Reading
                      </button>
                    )}
                  </div>
                </div>

                {/* Chọn phạm vi Part Reading giống Reading Admin (tự động tách cả 3 Part hoặc nạp riêng từng Part) */}
                <div className="grid grid-cols-2 sm:grid-cols-4 gap-1.5">
                  {(
                    [
                      { id: "AUTO_ALL", label: "Đủ 3 Part (5–7)" },
                      { id: "PART_5", label: "Part 5 (30 câu)" },
                      { id: "PART_6", label: "Part 6 (16 câu)" },
                      { id: "PART_7", label: "Part 7 (54 câu)" },
                    ] as const
                  ).map((opt) => (
                    <button
                      key={opt.id}
                      type="button"
                      onClick={() => setReadingPartScope(opt.id)}
                      className={`py-1.5 px-2 rounded-lg text-[11px] font-bold border transition cursor-pointer ${
                        readingPartScope === opt.id
                          ? "bg-emerald-600 text-white border-emerald-700 shadow-2xs"
                          : "bg-white text-slate-600 border-emerald-200 hover:bg-emerald-100/60"
                      }`}
                    >
                      {opt.label}
                    </button>
                  ))}
                </div>

                <input
                  ref={readingFileRef}
                  type="file"
                  accept=".json,.csv,.xlsx,.xls,.txt,.pdf,.docx,.doc"
                  onChange={(e) => {
                    void handleParseReadingFile(e.target.files?.[0]);
                    e.target.value = "";
                  }}
                  className="hidden"
                />

                <div className="flex flex-wrap items-center gap-2">
                  <button
                    type="button"
                    onClick={() => readingFileRef.current?.click()}
                    disabled={isParsingFile}
                    className="flex-1 py-2.5 px-3 rounded-xl bg-white hover:bg-emerald-50 border border-emerald-200 text-xs font-bold text-slate-800 flex items-center justify-center gap-2 cursor-pointer"
                  >
                    {isParsingFile ? (
                      <Loader2 className="w-4 h-4 animate-spin text-emerald-600" />
                    ) : (
                      <Upload className="w-4 h-4 text-emerald-600" />
                    )}
                    <span>Chọn File Reading (PDF / DOCX / XLSX / CSV / JSON / TXT)</span>
                  </button>
                  <button
                    type="button"
                    onClick={handleDownloadReadingCsvTemplate}
                    className="py-2.5 px-3 rounded-xl bg-white hover:bg-emerald-50 border border-emerald-200 text-xs font-bold text-emerald-700 inline-flex items-center gap-1.5 cursor-pointer"
                    title="Tải file mẫu CSV đúng chuẩn Reading Admin"
                  >
                    <Download className="w-3.5 h-3.5" />
                    <span>Mẫu CSV</span>
                  </button>
                </div>

                {/* Dán nhanh (Quick Paste) chuẩn Reading Admin */}
                <div className="space-y-1.5 pt-1">
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-[11px] font-bold text-emerald-900 flex items-center gap-1">
                      <ClipboardPaste className="w-3.5 h-3.5 text-emerald-600" />
                      Hoặc Dán nhanh văn bản Reading (Part 5–7):
                    </span>
                    <button
                      type="button"
                      onClick={handleParseReadingQuickPaste}
                      className="px-2.5 py-1 rounded-lg bg-emerald-600 hover:bg-emerald-700 text-white text-[11px] font-bold cursor-pointer inline-flex items-center gap-1"
                    >
                      <Sparkles className="w-3 h-3" />
                      <span>Phân tích Reading</span>
                    </button>
                  </div>
                  <textarea
                    rows={4}
                    value={readingPasteText}
                    onChange={(e) => setReadingPasteText(e.target.value)}
                    placeholder={
                      readingPartScope === "PART_5"
                        ? "Dán câu đơn Part 5 (101..130): 101. ... (A)... (B)... Đáp án: A"
                        : readingPartScope === "PART_6"
                        ? "Dán Part 6 (131..146): [Đoạn văn]... sau đó Câu 131. ... (A)..(D) Đáp án: B"
                        : readingPartScope === "PART_7"
                        ? "Dán Part 7 (147..200): [Đoạn văn]... [Bản dịch đoạn văn]... Câu 147. ... Đáp án: C"
                        : "Hỗ trợ cả [Part 5], [Part 6], [Part 7], [Đoạn văn], [Bản dịch đoạn văn], (A)..(D), Đáp án:, Từ vựng:..."
                    }
                    className="w-full p-2.5 rounded-xl border border-emerald-200 text-xs font-mono bg-white focus:outline-none focus:ring-2 focus:ring-emerald-600"
                  />
                </div>

                <p className="text-[11px] text-slate-600 leading-relaxed">
                  Tự động tách đúng chuẩn <strong>Part 5 (101–130, câu đơn)</strong>, <strong>Part 6 (131–146, kèm đoạn văn)</strong>, <strong>Part 7 (147–200, đọc hiểu)</strong> &amp; tự trích xuất từ vựng giống khung Reading Admin. Bạn có thể nạp 1 file gộp cả 3 Part hoặc nạp lần lượt từng Part mà không làm mất Part khác!
                </p>
              </div>
            </div>
          )}

          {(listeningCount > 0 ||
            uploadedMedia.some((m) => m.mediaType === "audio") ||
            sourceTab === "combined" ||
            sourceTab === "split_files") && (
            <MockTestListeningAiStudioPanel
              aiScope={aiStudioScope}
              onChangeAiScope={(next) => {
                setAiStudioScope(next);
                if (next !== "ALL") setPartFilter(next);
                else if (partFilter.startsWith("PART_")) setPartFilter("listening");
              }}
              partCounts={{
                PART_1: partCounts.PART_1,
                PART_2: partCounts.PART_2,
                PART_3: partCounts.PART_3,
                PART_4: partCounts.PART_4,
              }}
              scopedEligibleAiCount={aiScopedEligibleCount}
              part1VisionEligibleCount={
                questions.filter(
                  (q) =>
                    resolveCanonicalPart(q.part, q.questionNum) === "PART_1" &&
                    Boolean(q.imageUrl?.trim()) &&
                    Boolean(q.options?.A?.trim() && q.options?.B?.trim() && q.options?.C?.trim())
                ).length
              }
              hasUploadedAudioMedia={uploadedMedia.some((m) => m.mediaType === "audio")}
              aiBusy={aiListeningBusy}
              aiSingleBusy={aiSingleNum !== null}
              aiStatusText={aiListeningStatus}
              aiForceRetranscribeAudio={aiForceRetranscribeAudio}
              onToggleForceRetranscribe={setAiForceRetranscribeAudio}
              missingAudioCount={missingListeningAudioCount}
              brokenAudioCount={brokenListeningAudioCount}
              missingPart1ImageCount={missingPart1ImageCount}
              brokenImageCount={brokenListeningImageCount}
              onRunAiSyncAll={() => void handleRunAiForAllMockListening(undefined, aiForceRetranscribeAudio, false)}
              onRunFullAudioAuditAll={() => void handleRunAiForAllMockListening(undefined, aiForceRetranscribeAudio, true)}
              onRunPart1VisionAll={() => void handleRunPart1VisionBatch()}
              onCreateDraftsAndAi={() => void handleCreateListeningDraftsFromMediaAndAi()}
              onStopAi={handleStopAiListening}
              auditSummary={aiAuditSummary}
              onlyShowAuditIssues={onlyShowAuditIssues}
              onToggleOnlyShowAuditIssues={() => {
                setOnlyShowAuditIssues((prev) => !prev);
                setPreviewLimit(25);
              }}
            />
          )}

          {assemblySummary.length > 0 && (
            <div className="p-3 rounded-xl bg-slate-50 border border-slate-200 text-[11px] text-slate-600 space-y-1">
              <p className="font-bold text-slate-700">Nguồn đã tách &amp; ghép đề:</p>
              <div className="flex flex-wrap gap-1.5">
                {assemblySummary.map((item, idx) => (
                  <span key={`${item}-${idx}`} className="px-2 py-0.5 rounded-md bg-white border border-slate-200 text-slate-700">
                    {item}
                  </span>
                ))}
              </div>
            </div>
          )}

          {/* QUESTION PREVIEW TABLE */}
          {questions.length > 0 && (
            <div className="space-y-3 border border-slate-200 rounded-2xl p-4 bg-white">
              <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2.5">
                <div className="flex items-center gap-1.5 flex-wrap">
                  {(
                    [
                      { id: "all", label: `Tất cả (${questions.length})` },
                      { id: "listening", label: `Listening (${listeningCount})` },
                      { id: "reading", label: `Reading (${readingCount})` },
                      { id: "PART_1", label: `P1 (${partCounts.PART_1})` },
                      { id: "PART_2", label: `P2 (${partCounts.PART_2})` },
                      { id: "PART_3", label: `P3 (${partCounts.PART_3})` },
                      { id: "PART_4", label: `P4 (${partCounts.PART_4})` },
                      { id: "PART_5", label: `P5 (${partCounts.PART_5})` },
                      { id: "PART_6", label: `P6 (${partCounts.PART_6})` },
                      { id: "PART_7", label: `P7 (${partCounts.PART_7})` },
                    ] as const
                  ).map((tab) => (
                    <button
                      key={tab.id}
                      type="button"
                      onClick={() => {
                        setPartFilter(tab.id);
                        setPreviewLimit(25);
                      }}
                      className={`px-2.5 py-1 rounded-lg text-[11px] font-bold transition cursor-pointer ${
                        partFilter === tab.id
                          ? "bg-blue-600 text-white"
                          : "bg-slate-100 text-slate-600 hover:bg-slate-200"
                      }`}
                    >
                      {tab.label}
                    </button>
                  ))}
                </div>

                <div className="relative w-full sm:w-56">
                  <Search className="w-3.5 h-3.5 absolute left-3 top-1/2 -translate-y-1/2 text-slate-400" />
                  <input
                    type="text"
                    value={searchQuery}
                    onChange={(e) => {
                      setSearchQuery(e.target.value);
                      setPreviewLimit(25);
                    }}
                    placeholder="Lọc câu hỏi..."
                    className="w-full pl-8 pr-3 py-1.5 rounded-xl border border-slate-200 text-xs"
                  />
                </div>
              </div>

              {activePreviewAudio && (
                <div className="flex flex-wrap items-center justify-between gap-2 px-3 py-2 rounded-xl bg-indigo-50 border border-indigo-200 text-xs">
                  <div className="flex items-center gap-2 font-bold text-indigo-900">
                    <Volume2 className="w-4 h-4 text-indigo-600 shrink-0" />
                    <span>Đang phát Audio Câu {activePreviewAudio.qNum}</span>
                  </div>
                  <div className="flex items-center gap-2 w-full sm:flex-1 sm:max-w-md justify-end">
                    <audio
                      key={activePreviewAudio.url}
                      controls
                      autoPlay
                      src={activePreviewAudio.url}
                      className="h-8 w-full"
                    />
                    <button
                      type="button"
                      onClick={() => setActivePreviewAudio(null)}
                      className="px-2 py-1 rounded-lg bg-white hover:bg-slate-100 border border-slate-200 text-[11px] font-bold text-slate-600 cursor-pointer shrink-0"
                    >
                      Đóng
                    </button>
                  </div>
                </div>
              )}

              {pendingReplaceDelete && (
                <div className="p-3.5 rounded-2xl bg-rose-50 border-2 border-rose-400 text-rose-950 text-xs space-y-2.5 shadow-sm">
                  <div className="flex items-start justify-between gap-2">
                    <div className="flex items-start gap-2">
                      <AlertTriangle className="w-4 h-4 text-rose-600 shrink-0 mt-0.5" />
                      <div className="space-y-1">
                        <p className="font-extrabold text-rose-900">
                          {pendingReplaceDelete.reason}
                        </p>
                        <p className="text-[11px] text-rose-800">
                          Chọn 1 câu hỏi khớp <strong>{displayPartLabel(pendingReplaceDelete.part)}</strong> bên dưới để thay thế vào vị trí <strong>Câu {pendingReplaceDelete.qNum}</strong> (hoặc nạp thêm câu cho {displayPartLabel(pendingReplaceDelete.part)} trước rồi mới xóa).
                        </p>
                      </div>
                    </div>
                    <button
                      type="button"
                      onClick={() => setPendingReplaceDelete(null)}
                      className="px-2 py-1 rounded-lg bg-white hover:bg-rose-100 border border-rose-200 text-[11px] font-bold text-rose-700 cursor-pointer shrink-0"
                    >
                      Đóng
                    </button>
                  </div>

                  {pendingReplaceDelete.loadingCandidates ? (
                    <div className="flex items-center gap-2 text-[11px] text-rose-800 font-semibold py-1">
                      <Loader2 className="w-3.5 h-3.5 animate-spin text-rose-600 shrink-0" />
                      <span>
                        Đang tìm câu hỏi khớp {displayPartLabel(pendingReplaceDelete.part)} trong Kho / Ngân hàng câu hỏi...
                      </span>
                    </div>
                  ) : pendingReplaceDelete.candidates.length > 0 ? (
                    <div className="grid grid-cols-1 gap-1.5 max-h-64 overflow-y-auto pr-1">
                      {pendingReplaceDelete.candidates.map((cand, cIdx) => (
                        <div
                          key={`repl-${cIdx}`}
                          className="p-2.5 rounded-xl bg-white border border-rose-200 flex items-center justify-between gap-3"
                        >
                          <div className="min-w-0 flex-1">
                            <p className="font-bold text-slate-800 truncate">
                              {cand.questionText || cand.transcript || `Câu thay thế ${displayPartLabel(pendingReplaceDelete.part)}`}
                            </p>
                            <p className="text-[10px] text-slate-500 truncate">
                              Đáp án: {cand.correctAnswer}
                              {cand.audioUrl ? ` · Audio: ${cand.audioUrl}` : ""}
                              {cand.imageUrl ? ` · Ảnh: ${cand.imageUrl}` : ""}
                            </p>
                          </div>
                          <button
                            type="button"
                            onClick={() => handleConfirmReplaceAndDeleteQuestion(cand)}
                            className="px-2.5 py-1.5 rounded-lg bg-emerald-600 hover:bg-emerald-700 text-white text-[11px] font-extrabold shrink-0 cursor-pointer"
                          >
                            Thay thế &amp; Xóa Câu {pendingReplaceDelete.qNum}
                          </button>
                        </div>
                      ))}
                    </div>
                  ) : (
                    <p className="text-[11px] font-semibold text-rose-800 bg-white/80 px-2.5 py-2 rounded-lg border border-rose-200">
                      Hiện chưa có câu dư khác của {displayPartLabel(pendingReplaceDelete.part)} trong Kho/Ngân hàng câu hỏi để thay thế tự động. Bạn hãy nạp/dán thêm ít nhất 1 câu {displayPartLabel(pendingReplaceDelete.part)} vào bộ đề trước rồi mới xóa câu này.
                    </p>
                  )}
                </div>
              )}

              <div className={`${isMaximized ? "max-h-[64vh]" : "max-h-[55vh]"} min-h-[280px] overflow-y-auto divide-y divide-slate-100 border border-slate-200 rounded-xl`}>
                {filteredPreviewQuestions.slice(0, previewLimit).map((q, idx) => {
                  const canonPart = resolveCanonicalPart(q.part, q.questionNum);
                  const pLabel = displayPartLabel(canonPart);
                  const isListeningQ = Boolean(canonPart.match(/PART_[1-4]/));
                  const qNum = q.questionNum || idx + 1;
                  const audioBroken = isListeningQ && Boolean(q.audioUrl) && isMockMediaBroken(q.audioUrl);
                  const imageBroken = isListeningQ && Boolean(q.imageUrl) && isMockMediaBroken(q.imageUrl);
                  const canVisionPart1 =
                    canonPart === "PART_1" &&
                    Boolean(q.imageUrl?.trim()) &&
                    Boolean(
                      (q.options?.A?.trim() && q.options?.B?.trim() && q.options?.C?.trim()) ||
                        q.audioUrl?.trim()
                    );
                  const hasVisionMismatch =
                    Boolean(q.trapNote?.includes("⚠️") || q.explanation?.includes("⚠️ Cảnh báo lệch"));
                  const hasVisionAudioVerified =
                    !hasVisionMismatch &&
                    canonPart === "PART_1" &&
                    Boolean(
                      q.explanation?.includes("AI đã xem ảnh") ||
                        q.explanation?.includes("AI Vision đối chiếu")
                    );
                  const rowAudit = aiAuditMap[`${qNum}_${canonPart}`];
                  const optionKeys = (canonPart === "PART_2"
                    ? ["A", "B", "C"]
                    : ["A", "B", "C", "D"]) as readonly ("A" | "B" | "C" | "D")[];
                  const isThisRowAiBusy = aiSingleNum === qNum;
                  return (
                    <div key={`${q.questionNum}-${idx}`} className="p-3.5 hover:bg-slate-50/70 flex flex-col gap-2 text-xs">
                      <div className="flex items-start justify-between gap-3">
                        <div className="space-y-1.5 flex-1 min-w-0">
                          <div className="flex items-center gap-2 flex-wrap">
                            <span className="px-2 py-0.5 rounded bg-blue-100 text-blue-800 font-extrabold text-[10px]">
                              Câu {qNum} · {pLabel}
                            </span>
                            <span className="px-2 py-0.5 rounded bg-emerald-100 text-emerald-800 font-extrabold text-[10px]">
                              Đáp án đúng: {q.correctAnswer}
                            </span>
                            {rowAudit && isListeningQ && (
                              <span
                                className={`px-2 py-0.5 rounded font-extrabold text-[10px] border ${
                                  rowAudit.audioStatus === "mismatch" || rowAudit.audioStatus === "missing"
                                    ? "bg-rose-50 text-rose-700 border-rose-200"
                                    : "bg-indigo-50 text-indigo-700 border-indigo-200"
                                }`}
                              >
                                {rowAudit.audioStatus === "matched"
                                  ? `🎙️ Audio khớp${rowAudit.audioSimilarityPercent ? ` (${rowAudit.audioSimilarityPercent}%)` : ""}`
                                  : rowAudit.audioStatus === "repaired"
                                  ? "🎙️ Đã nghe MP3 sửa khớp"
                                  : rowAudit.audioStatus === "file_verified"
                                  ? "🎙️ File Audio OK"
                                  : "⚠️ Audio lệch / thiếu"}
                              </span>
                            )}
                            {hasVisionMismatch && (
                              <span className="px-2 py-0.5 rounded bg-rose-100 text-rose-800 border border-rose-300 font-extrabold text-[10px]">
                                ⚠️ Lệch Ảnh–Audio
                              </span>
                            )}
                            {(hasVisionAudioVerified ||
                              rowAudit?.imageStatus === "swapped_fixed" ||
                              rowAudit?.imageStatus === "matched") &&
                              !hasVisionMismatch && (
                                <span className="px-2 py-0.5 rounded bg-sky-100 text-sky-800 border border-sky-200 font-extrabold text-[10px]">
                                  {rowAudit?.imageStatus === "swapped_fixed"
                                    ? `🔄 Tự ghép đúng ảnh (${rowAudit.imageConfidencePercent || 0}%)`
                                    : `👁️ Khớp Ảnh & Audio${
                                        rowAudit?.imageConfidencePercent
                                          ? ` (${rowAudit.imageConfidencePercent}%)`
                                          : ""
                                      }`}
                                </span>
                              )}
                            {q.audioUrl ? (
                              <span
                                className={`inline-flex items-center gap-1 px-2 py-0.5 rounded text-[10px] font-mono truncate max-w-[180px] sm:max-w-xs lg:max-w-sm ${
                                  audioBroken
                                    ? "bg-rose-50 text-rose-700 border border-rose-200"
                                    : "bg-indigo-50 text-indigo-700"
                                }`}
                              >
                                <Volume2 className="w-3 h-3 shrink-0" />
                                {audioBroken ? `❌ Không thấy file: ${q.audioUrl}` : q.audioUrl}
                              </span>
                            ) : isListeningQ ? (
                              <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded bg-amber-50 text-amber-700 text-[10px] font-bold">
                                ⚠️ Chưa có Audio
                              </span>
                            ) : null}
                            {q.imageUrl ? (
                              <span
                                className={`inline-flex items-center gap-1 px-2 py-0.5 rounded text-[10px] font-mono truncate max-w-[180px] sm:max-w-xs lg:max-w-sm ${
                                  imageBroken
                                    ? "bg-rose-50 text-rose-700 border border-rose-200"
                                    : "bg-amber-50 text-amber-800"
                                }`}
                              >
                                <ImageIcon className="w-3 h-3 shrink-0" />
                                {imageBroken ? `❌ Ảnh lỗi: ${q.imageUrl}` : q.imageUrl}
                              </span>
                            ) : canonPart === "PART_1" ? (
                              <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded bg-amber-50 text-amber-700 text-[10px] font-bold">
                                ⚠️ Part 1 chưa có ảnh
                              </span>
                            ) : null}
                          </div>

                          {isListeningQ && q.audioUrl && !audioBroken && (
                            <div className="pt-0.5">
                              <button
                                type="button"
                                onClick={() =>
                                  setActivePreviewAudio(
                                    activePreviewAudio?.qNum === qNum &&
                                      activePreviewAudio?.url === q.audioUrl
                                      ? null
                                      : { qNum, url: q.audioUrl! }
                                  )
                                }
                                className={`inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg text-[11px] font-bold border transition cursor-pointer ${
                                  activePreviewAudio?.qNum === qNum
                                    ? "bg-indigo-600 text-white border-indigo-600"
                                    : "bg-indigo-50 hover:bg-indigo-100 text-indigo-700 border-indigo-200"
                                }`}
                              >
                                <Volume2 className="w-3.5 h-3.5" />
                                <span>
                                  {activePreviewAudio?.qNum === qNum ? "Đang phát Audio" : "Nghe Audio"}
                                </span>
                              </button>
                            </div>
                          )}

                          <div className="flex items-start gap-3">
                            {isListeningQ && q.imageUrl && !imageBroken && (
                              <img
                                src={q.imageUrl}
                                alt={`Câu ${qNum}`}
                                onError={() => markMediaUrlValidity(q.imageUrl, true)}
                                onLoad={() => markMediaUrlValidity(q.imageUrl, false)}
                                className="w-24 h-20 rounded-xl border border-slate-200 object-contain bg-white shrink-0 p-1"
                              />
                            )}
                            <div className="min-w-0 flex-1 space-y-1">
                              <p className="font-semibold text-slate-800">{q.questionText}</p>
                              {q.transcript && (
                                <p className="text-[11px] text-indigo-800 bg-indigo-50/70 px-2.5 py-1.5 rounded-lg border border-indigo-100 leading-relaxed">
                                  <span className="font-bold">Transcript:</span> {q.transcript}
                                </p>
                              )}
                              {isListeningQ && q.translation && (
                                <p className="text-[11px] text-slate-600 bg-slate-50 px-2.5 py-1 rounded-lg border border-slate-200/80 leading-relaxed">
                                  <span className="font-semibold">Dịch:</span> {q.translation}
                                </p>
                              )}
                              {isListeningQ &&
                                (q.options?.A || q.options?.B || q.options?.C || q.options?.D) && (
                                  <div className="grid grid-cols-1 sm:grid-cols-2 gap-1.5 pt-1">
                                    {optionKeys.map((k) => {
                                      const optVal = q.options?.[k] || "";
                                      const optVi = q.optionTranslations?.[k] || "";
                                      const isCorrect =
                                        (q.correctAnswer || "A").toUpperCase() === k;
                                      return (
                                        <div
                                          key={k}
                                          className={`px-2.5 py-1.5 rounded-lg border text-[11px] ${
                                            isCorrect
                                              ? "bg-emerald-50 border-emerald-300 text-emerald-950 font-semibold"
                                              : "bg-white border-slate-200 text-slate-700"
                                          }`}
                                        >
                                          <div className="flex items-center justify-between gap-1">
                                            <span>
                                              <strong>({k})</strong> {optVal || "—"}
                                            </span>
                                            {isCorrect && (
                                              <span className="text-[9px] font-black text-emerald-700 shrink-0">
                                                ĐÚNG ✓
                                              </span>
                                            )}
                                          </div>
                                          {optVi && (
                                            <p className="text-[10px] italic text-slate-500 mt-0.5">
                                              ↳ {optVi}
                                            </p>
                                          )}
                                        </div>
                                      );
                                    })}
                                  </div>
                                )}
                              {isListeningQ && q.explanation && (
                                <p
                                  className={`text-[11px] px-2.5 py-1.5 rounded-lg border leading-relaxed ${
                                    hasVisionMismatch
                                      ? "bg-rose-50 border-rose-200 text-rose-800 font-semibold"
                                      : "bg-emerald-50/60 border-emerald-200/80 text-emerald-900"
                                  }`}
                                >
                                  <span className="font-bold">Giải thích AI:</span> {q.explanation}
                                </p>
                              )}
                              {q.passage && (
                                <p className="text-[11px] text-slate-500 line-clamp-1 italic">Đoạn văn: {q.passage}</p>
                              )}
                            </div>
                          </div>
                        </div>

                      <div className="flex items-center gap-1 shrink-0 flex-wrap justify-end">
                        {isListeningQ && (
                          <>
                            <label
                              className="px-2 py-1 rounded-lg bg-slate-100 hover:bg-slate-200 text-slate-700 text-[11px] font-bold inline-flex items-center gap-1 cursor-pointer"
                              title={`Tải/thay file Audio riêng cho Câu ${qNum}`}
                            >
                              {rowUploadingKey === `${qNum}_audio` ? (
                                <Loader2 className="w-3 h-3 animate-spin" />
                              ) : (
                                <Volume2 className="w-3 h-3" />
                              )}
                              <span>Đổi MP3</span>
                              <input
                                type="file"
                                accept=".mp3,.wav,.m4a,.ogg,audio/*"
                                className="hidden"
                                disabled={rowUploadingKey !== null}
                                onChange={(e) => {
                                  const f = e.target.files?.[0];
                                  void handleReplaceSingleQuestionMedia(q, f, "audio");
                                  e.target.value = "";
                                }}
                              />
                            </label>
                            <label
                              className="px-2 py-1 rounded-lg bg-slate-100 hover:bg-slate-200 text-slate-700 text-[11px] font-bold inline-flex items-center gap-1 cursor-pointer"
                              title={`Tải/thay file Ảnh riêng cho Câu ${qNum}`}
                            >
                              {rowUploadingKey === `${qNum}_image` ? (
                                <Loader2 className="w-3 h-3 animate-spin" />
                              ) : (
                                <ImageIcon className="w-3 h-3" />
                              )}
                              <span>Đổi Ảnh</span>
                              <input
                                type="file"
                                accept=".png,.jpg,.jpeg,.webp,image/*"
                                className="hidden"
                                disabled={rowUploadingKey !== null}
                                onChange={(e) => {
                                  const f = e.target.files?.[0];
                                  void handleReplaceSingleQuestionMedia(q, f, "image");
                                  e.target.value = "";
                                }}
                              />
                            </label>
                            <button
                              type="button"
                              disabled={aiListeningBusy || aiSingleNum !== null || (!q.audioUrl && !q.transcript)}
                              onClick={() =>
                                void handleRunAiForSingleMockQuestion(q, Boolean(q.audioUrl?.trim()))
                              }
                              className="px-2.5 py-1 rounded-lg bg-violet-600 hover:bg-violet-700 disabled:opacity-45 text-white text-[11px] font-bold inline-flex items-center gap-1 cursor-pointer shadow-2xs"
                              title="AI Whisper tự nghe trọn vẹn Audio, viết lại Transcript chuẩn âm thanh, điền A/B/C/D, dịch tiếng Việt và soi tranh Part 1 chọn đáp án đúng"
                            >
                              {isThisRowAiBusy ? (
                                <Loader2 className="w-3 h-3 animate-spin" />
                              ) : (
                                <Sparkles className="w-3 h-3 text-amber-200" />
                              )}
                              <span>AI Tự nghe cả Audio &amp; Điền A/B/C/D</span>
                            </button>
                            {canVisionPart1 && (
                              <button
                                type="button"
                                disabled={aiListeningBusy || aiSingleNum !== null}
                                onClick={() => void handleRunPart1VisionForMockQuestion(q)}
                                className="px-2 py-1 rounded-lg bg-amber-50 hover:bg-amber-100 disabled:opacity-45 text-amber-800 text-[11px] font-bold inline-flex items-center gap-1 cursor-pointer"
                                title="AI Vision (CLIP) đối chiếu bức tranh Part 1 với 4 phương án A/B/C/D"
                              >
                                <ImageIcon className="w-3 h-3" />
                                <span>Chấm tranh</span>
                              </button>
                            )}
                          </>
                        )}
                        <button
                          type="button"
                          onClick={() => handleDeletePreviewQuestion(q)}
                          className="p-1.5 rounded-lg text-slate-400 hover:text-rose-600 hover:bg-rose-50 cursor-pointer"
                          title="Xóa câu này (phải có câu khớp Part thay thế nếu xóa làm thiếu chuẩn Part)"
                        >
                          <Trash2 className="w-3.5 h-3.5" />
                        </button>
                      </div>
                    </div>
                    {pendingReplaceDelete?.targetQuestion === q && (
                      <div className="mt-1 px-3 py-2 rounded-xl bg-rose-50 border border-rose-300 text-rose-900 text-[11px] font-bold flex flex-wrap items-center justify-between gap-2">
                        <span>
                          ⚠️ Cần 1 câu khác khớp {pLabel} thay thế vào (xem khung chọn câu thay thế ngay phía trên) mới xóa được Câu {qNum}!
                        </span>
                        <button
                          type="button"
                          onClick={() => setPendingReplaceDelete(null)}
                          className="px-2 py-0.5 rounded bg-white border border-rose-200 text-rose-700 cursor-pointer"
                        >
                          Đóng
                        </button>
                      </div>
                    )}
                  </div>
                  );
                })}
                {filteredPreviewQuestions.length > previewLimit && (
                  <div className="p-3 bg-slate-50 flex items-center justify-center">
                    <button
                      type="button"
                      onClick={() => setPreviewLimit((prev) => prev + 25)}
                      className="px-4 py-1.5 rounded-xl bg-white hover:bg-indigo-50 border border-indigo-200 text-indigo-700 text-xs font-extrabold cursor-pointer transition"
                    >
                      Hiển thị thêm 25 câu (đang hiện {previewLimit}/{filteredPreviewQuestions.length} câu)
                    </button>
                  </div>
                )}
              </div>
            </div>
          )}
        </div>

        {/* Footer */}
        <div className="px-4 sm:px-6 py-3 sm:py-4 border-t border-slate-100 bg-slate-50/80 flex flex-wrap items-center justify-between gap-3 shrink-0">
          <div className="text-xs text-slate-500">
            {checkingDuplicate ? (
              <span>Đang kiểm tra trùng lặp với kho đề thi / Reading / Listening...</span>
            ) : !sevenPartValidation.isAllSevenPresent && questions.length > 0 ? (
              <span className="text-rose-600 font-bold">
                Thiếu {sevenPartValidation.missingParts.map((p) => displayPartLabel(p)).join(", ")} — Bắt buộc đủ 7 Part mới lưu được!
              </span>
            ) : (
              <span>
                Đề thi <strong>7 Part</strong> · Cấp độ <strong>{difficulty}</strong> (Listening 45p + Reading 75p · Thang 5 điểm/câu)
              </span>
            )}
          </div>

          <div className="flex flex-wrap items-center gap-2.5">
            <button
              type="button"
              onClick={onClose}
              className="px-4 py-2.5 rounded-xl border border-slate-200 text-xs font-bold text-slate-700 hover:bg-slate-100 cursor-pointer"
            >
              Hủy bỏ
            </button>

            {Boolean(duplicateInfo?.existingTestId) && (
              <button
                type="button"
                disabled={saving || questions.length === 0 || !sevenPartValidation.isAllSevenPresent}
                onClick={() => void handleSaveImport(true)}
                className="inline-flex items-center gap-2 px-5 py-2.5 rounded-xl bg-amber-600 hover:bg-amber-700 disabled:opacity-50 text-white text-xs font-extrabold shadow-md cursor-pointer"
              >
                {saving ? <Loader2 className="w-4 h-4 animate-spin" /> : <RotateCcw className="w-4 h-4" />}
                <span>Cập nhật lại bản mới</span>
              </button>
            )}

            <button
              type="button"
              disabled={
                saving ||
                questions.length === 0 ||
                !sevenPartValidation.isAllSevenPresent ||
                (Boolean(duplicateInfo?.existingTestId) && !initialEditTest)
              }
              onClick={() => void handleSaveImport(Boolean(initialEditTest))}
              className={`inline-flex items-center gap-2 px-5 py-2.5 rounded-xl text-xs font-extrabold text-white shadow-md transition ${
                saving ||
                questions.length === 0 ||
                !sevenPartValidation.isAllSevenPresent ||
                (Boolean(duplicateInfo?.existingTestId) && !initialEditTest)
                  ? "bg-slate-300 cursor-not-allowed opacity-75"
                  : "bg-blue-600 hover:bg-blue-700 cursor-pointer"
              }`}
            >
              {saving ? <Loader2 className="w-4 h-4 animate-spin" /> : <Check className="w-4 h-4" />}
              <span>
                {!sevenPartValidation.isAllSevenPresent && questions.length > 0
                  ? `Chưa đủ 7 Part (Thiếu ${sevenPartValidation.missingParts.length} Part)`
                  : Boolean(duplicateInfo?.existingTestId) && !initialEditTest
                    ? "Đang trùng dữ liệu (Chọn Cập nhật bản mới)"
                    : initialEditTest
                      ? `Cập nhật Đề 7 Part (${questions.length} câu)`
                      : `Lưu Đề Thi (${questions.length} câu · ${difficulty} · ${status === "DRAFT" ? "Bản nháp" : "Phát hành"})`}
              </span>
            </button>
          </div>
        </div>
      </div>
    </div>

      <ListeningBulkImportModal
        isOpen={qbListeningImportOpen}
        onClose={() => setQbListeningImportOpen(false)}
        onImported={() => void refreshQuestionBankAndListening()}
        triggerToast={triggerToast}
        alsoSyncQuestionsToQuestionBank={true}
      />

      <ReadingBulkImportModal
        isOpen={qbReadingImportOpen}
        onClose={() => setQbReadingImportOpen(false)}
        onImportSuccess={(imported) => {
          void handleSaveReadingImportToQuestionBank(imported);
        }}
      />

      <QuestionBankDetailDrawer
        questionId={qbDrawerQuestionId}
        onClose={() => setQbDrawerQuestionId(null)}
        onSelectQuestionId={(id) => setQbDrawerQuestionId(id)}
        onNotify={(msg) => {
          setSuccessMsg(msg);
          triggerToast(msg);
        }}
        onChanged={() => {
          setQbV2RefreshTick((n) => n + 1);
          void refreshQuestionBankAndListening();
        }}
      />

      <QuestionEditModal
        isOpen={qbCreateModalOpen}
        editingQuestion={null}
        onClose={() => setQbCreateModalOpen(false)}
        onSave={handleCreateQbQuestion}
        isSaving={qbCreatingQuestion}
        availableSkills={DEFAULT_SKILLS}
      />
    </>
  );
};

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
} from "lucide-react";
import {
  applyScopeFilterAndRemap,
  deduplicateMockQuestions,
  displayPartLabel,
  extractYearAndTestFromText,
  MOCK_PART_SPECIFICATIONS,
  normalizeMockMediaUrl,
  PART_TARGET_COUNTS,
  parseJsonSevenParts,
  parseRawTextSevenParts,
  resolveCanonicalPart,
} from "@/lib/mockTestImportParser";
import {
  assembleListeningFromCards,
  assembleReadingFromCards,
  assembleReadingFromQuestionBank,
  convertSampleQuestionToMockInput,
  formatDeletePartBlockedError,
  formatMissingPartsError,
  parseExplicitReadingPart,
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
import { getQuestionBankQuestions } from "@/lib/api/questionBank";
import {
  detectAudioSlicesInBrowser,
  fetchAdminListeningCards,
  fetchListeningCard,
  inferRelativeMediaUrlFromLocalPath,
  mapStructuredRowsToQuestions,
  matchUploadedMediaForQuestion,
  uploadListeningMediaBatch,
  uploadListeningMediaFile,
  uploadListeningPackageOrExcel,
  type UploadedMediaItem,
} from "@/lib/api/listening";
import {
  fetchAdminReadingCardDetails,
  fetchAdminReadingCards,
  parseAdminReadingFile,
} from "@/lib/api/reading";
import type { DictationCardData } from "@/app/admin/content/listening/types";
import type { ExerciseCardData } from "@/app/admin/content/reading/types";
import type { QuestionItem } from "@/app/admin/content/questions/types";
import type { PracticeQuestion, TestItem } from "@/app/admin/content/mock-tests/types";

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
  const [uploadedMedia, setUploadedMedia] = useState<UploadedMediaItem[]>([]);
  const [longAudioInfo, setLongAudioInfo] = useState<{ file: File; url: string } | null>(null);
  const [folderSlug, setFolderSlug] = useState("");
  const [uploadingMediaMode, setUploadingMediaMode] = useState<"batch" | "long" | null>(null);
  const [isParsingFile, setIsParsingFile] = useState(false);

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

  // Duplicate check & Saving state
  const [duplicateInfo, setDuplicateInfo] = useState<MockTestDuplicateCheckResult | null>(null);
  const [checkingDuplicate, setCheckingDuplicate] = useState(false);
  const [saving, setSaving] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [successMsg, setSuccessMsg] = useState<string | null>(null);

  // Preview filter & search
  const [partFilter, setPartFilter] = useState<PartFilterTab>("all");
  const [searchQuery, setSearchQuery] = useState("");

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
    setPartFilter("all");
    setSearchQuery("");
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
    ] = [
      fetchAdminListeningCards(),
      sourceTab === "from_library" ? fetchAdminReadingCards() : Promise.resolve([]),
      sourceTab === "from_question_bank" ? getQuestionBankQuestions() : Promise.resolve([]),
    ];

    Promise.all(promises)
      .then(([lCards, rCards, qbItems]) => {
        if (!active) return;
        setLibraryListeningCards(lCards);
        if (sourceTab === "from_library") setLibraryReadingCards(rCards);
        if (sourceTab === "from_question_bank") setQuestionBankItems(qbItems);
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

  // Live duplicate check whenever title / questions / sync flag changes
  useEffect(() => {
    if (!isOpen || !title.trim()) {
      setDuplicateInfo(null);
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
    }, 350);
    return () => window.clearTimeout(timer);
  }, [isOpen, title, volId, difficulty, durationMinutes, status, syncToReadingAndListening, questions]);

  // Seven-part statistics & validation
  const sevenPartValidation = useMemo(
    () => validateSevenPartCompleteness(questions),
    [questions]
  );
  const partCounts = sevenPartValidation.partCounts;
  const listeningCount = partCounts.PART_1 + partCounts.PART_2 + partCounts.PART_3 + partCounts.PART_4;
  const readingCount = partCounts.PART_5 + partCounts.PART_6 + partCounts.PART_7;

  // Thống kê câu hỏi hợp lệ có ghi rõ Part 5–7 trong Ngân hàng câu hỏi
  const questionBankReadingStats = useMemo(() => {
    const counts = { PART_5: 0, PART_6: 0, PART_7: 0, ignoredUntagged: 0 };
    questionBankItems.forEach((q) => {
      const explicitPart = parseExplicitReadingPart(q.part);
      if (explicitPart === "PART_5") counts.PART_5 += 1;
      else if (explicitPart === "PART_6") counts.PART_6 += 1;
      else if (explicitPart === "PART_7") counts.PART_7 += 1;
      else counts.ignoredUntagged += 1;
    });
    return counts;
  }, [questionBankItems]);

  const filteredPreviewQuestions = useMemo(() => {
    return questions.filter((q) => {
      const p = resolveCanonicalPart(q.part, q.questionNum);
      if (partFilter === "listening" && !p.match(/PART_[1-4]/)) return false;
      if (partFilter === "reading" && !p.match(/PART_[5-7]/)) return false;
      if (partFilter.startsWith("PART_") && p !== partFilter) return false;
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
  }, [questions, partFilter, searchQuery]);

  // Rebind audio/image media to listening questions (Part 1-4)
  const applyMediaToQuestions = async (
    baseQuestions: MockTestImportQuestionInput[],
    mediaList: UploadedMediaItem[],
    longAudio: { file: File; url: string } | null,
    slug: string
  ): Promise<MockTestImportQuestionInput[]> => {
    const listeningOnly = baseQuestions.filter((q) =>
      resolveCanonicalPart(q.part, q.questionNum).match(/PART_[1-4]/)
    );
    const slices =
      longAudio?.file && longAudio?.url && listeningOnly.length > 0
        ? await detectAudioSlicesInBrowser(longAudio.file, listeningOnly.length)
        : [];
    let lcCursor = 0;
    const { year, testNumber } = extractYearAndTestFromText(title, volId);
    const mediaCtx = {
      year,
      testNumber,
      folderSlug: slug.trim() || undefined,
    };

    return baseQuestions.map((q) => {
      const part = resolveCanonicalPart(q.part, q.questionNum);
      if (!part.match(/PART_[1-4]/)) return q;
      const sliceUrl =
        longAudio?.url && slices[lcCursor]
          ? `${longAudio.url}#t=${slices[lcCursor].startTime},${slices[lcCursor].endTime}`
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
      const mergedMedia = [...uploadedMedia, ...items];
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
    mode: "replace_all" | "replace_listening" | "replace_reading"
  ) => {
    setQuestions((prev) => {
      const kept =
        mode === "replace_all"
          ? []
          : prev.filter((q) => {
              const isLc = resolveCanonicalPart(q.part, q.questionNum).match(/PART_[1-4]/);
              return mode === "replace_listening" ? !isLc : Boolean(isLc);
            });
      const combined = [...kept, ...incoming].map((q, idx) => ({
        ...q,
        questionNum: q.questionNum || idx + 1,
        part: resolveCanonicalPart(q.part, q.questionNum),
      }));
      return deduplicateMockQuestions(combined);
    });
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

      if (lower.endsWith(".json")) {
        const json = JSON.parse(await file.text());
        const { year, testNumber } = extractYearAndTestFromText(title, volId, file.name);
        const res = parseJsonSevenParts(json, file.name, "ALL", {
          year,
          testNumber,
          folderSlug: folderSlug.trim() || undefined,
        });
        if (res.title) loadedTitle = res.title;
        parsedList = res.questions;
      } else if (lower.endsWith(".xlsx") || lower.endsWith(".xls")) {
        const pkg = await uploadListeningPackageOrExcel(file, folderSlug.trim() || undefined);
        if (pkg.structuredRows.length > 0) {
          const lQs = mapStructuredRowsToQuestions(pkg.structuredRows, "ALL", true);
          parsedList = applyScopeFilterAndRemap(
            lQs.map((q, idx) => ({
              questionNum: idx + 1,
              part: resolveCanonicalPart(q.part, idx + 1),
              questionText: q.question || q.fullTranscript || `Question ${idx + 1}`,
              audioUrl: q.audioUrl || null,
              imageUrl: q.imageUrl || null,
              options: q.options || { A: "", B: "", C: "", D: "" },
              correctAnswer: q.correctAnswer || "A",
              explanation: q.explanation || "",
              transcript: q.fullTranscript || null,
              translation: q.vietnameseTranslation || null,
            })),
            "ALL"
          );
        }
        if (parsedList.length === 0) {
          const rCard = await parseAdminReadingFile(file);
          if (rCard.title) loadedTitle = rCard.title;
          const mappedReading = (rCard.sampleQuestions || []).map((sq, idx) => {
            const fallbackNum = 101 + idx;
            const num = parseInt(String(sq.questionNum || "").replace(/\D+/g, ""), 10) || fallbackNum;
            const part = resolveCanonicalPart(undefined, num);
            return {
              ...convertSampleQuestionToMockInput(
                sq,
                num,
                part,
                rCard.passageText,
                rCard.passageTextVi
              ),
              questionNum: num,
              part,
            };
          });
          parsedList = applyScopeFilterAndRemap(mappedReading, "ALL");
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

      const withMedia = await applyMediaToQuestions(parsedList, uploadedMedia, longAudioInfo, folderSlug);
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
    try {
      const lower = file.name.toLowerCase();
      let listeningQs: MockTestImportQuestionInput[] = [];
      if (lower.endsWith(".json")) {
        const { year, testNumber } = extractYearAndTestFromText(title, volId, file.name);
        const res = parseJsonSevenParts(JSON.parse(await file.text()), file.name, "ALL", {
          year,
          testNumber,
          folderSlug: folderSlug.trim() || undefined,
        });
        listeningQs = res.questions.filter((q) =>
          resolveCanonicalPart(q.part, q.questionNum).match(/PART_[1-4]/)
        );
        if (!title.trim() && res.title) setTitle(res.title);
      } else if (lower.endsWith(".xlsx") || lower.endsWith(".xls")) {
        const pkg = await uploadListeningPackageOrExcel(file, folderSlug.trim() || undefined);
        const mapped = mapStructuredRowsToQuestions(pkg.structuredRows, "ALL", true);
        listeningQs = mapped.map((q, idx) => ({
          questionNum: idx + 1,
          part: resolveCanonicalPart(q.part, idx + 1),
          questionText: q.question || q.fullTranscript || `Question ${idx + 1}`,
          audioUrl: q.audioUrl || null,
          imageUrl: q.imageUrl || null,
          options: q.options || { A: "", B: "", C: "", D: "" },
          correctAnswer: q.correctAnswer || "A",
          explanation: q.explanation || "",
          transcript: q.fullTranscript || null,
          translation: q.vietnameseTranslation || null,
        }));
      } else {
        listeningQs = parseRawTextSevenParts(await file.text(), "ALL").filter((q) =>
          resolveCanonicalPart(q.part, q.questionNum).match(/PART_[1-4]/)
        );
      }
      if (listeningQs.length === 0) {
        showErrorBanner("Không tìm thấy câu hỏi Part 1–4 trong file Listening vừa chọn.");
        return;
      }
      const withMedia = await applyMediaToQuestions(listeningQs, uploadedMedia, longAudioInfo, folderSlug);
      mergeQuestionsByPart(withMedia, "replace_listening");
      setSuccessMsg(`Đã nạp ${withMedia.length} câu Listening (Part 1–4)!`);
    } catch (err) {
      showErrorBanner(err instanceof Error ? err.message : "Không thể đọc file Listening.");
    } finally {
      setIsParsingFile(false);
    }
  };

  const handleParseReadingFile = async (file: File | undefined) => {
    if (!file) return;
    setIsParsingFile(true);
    setErrorMsg(null);
    try {
      const lower = file.name.toLowerCase();
      let readingQs: MockTestImportQuestionInput[] = [];
      if (lower.endsWith(".xlsx") || lower.endsWith(".xls")) {
        const rCard = await parseAdminReadingFile(file);
        if (!title.trim() && rCard.title) setTitle(rCard.title);
        readingQs = (rCard.sampleQuestions || []).map((sq, idx) => {
          const fallbackNum = 101 + idx;
          const num = parseInt(String(sq.questionNum || "").replace(/\D+/g, ""), 10) || fallbackNum;
          return convertSampleQuestionToMockInput(
            sq,
            num,
            resolveCanonicalPart(undefined, num),
            rCard.passageText,
            rCard.passageTextVi
          );
        });
      } else if (lower.endsWith(".json")) {
        const res = parseJsonSevenParts(JSON.parse(await file.text()), file.name, "ALL");
        readingQs = res.questions.filter((q) =>
          resolveCanonicalPart(q.part, q.questionNum).match(/PART_[5-7]/)
        );
        if (!title.trim() && res.title) setTitle(res.title);
      } else {
        readingQs = parseRawTextSevenParts(await file.text(), "ALL").filter((q) =>
          resolveCanonicalPart(q.part, q.questionNum).match(/PART_[5-7]/)
        );
      }
      if (readingQs.length === 0) {
        showErrorBanner("Không tìm thấy câu hỏi Reading (Part 5–7) trong file vừa chọn.");
        return;
      }
      mergeQuestionsByPart(readingQs, "replace_reading");
      setSuccessMsg(`Đã nạp ${readingQs.length} câu Reading (Part 5–7)!`);
    } catch (err) {
      showErrorBanner(err instanceof Error ? err.message : "Không thể đọc file Reading.");
    } finally {
      setIsParsingFile(false);
    }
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
      if (preferredId) {
        pool.sort((a, b) => (a.id === preferredId ? -1 : b.id === preferredId ? 1 : 0));
      }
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

      const assembled = [...lcRes.questions, ...rcRes.questions].sort(
        (a, b) => (a.questionNum || 0) - (b.questionNum || 0)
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

  // Chế độ 3: Tách từ Listening (đủ thì dừng) + Lấy từ Ngân hàng câu hỏi (chỉ câu có ghi Part 5–7)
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
      const qbRes = assembleReadingFromQuestionBank(questionBankItems, {
        difficulty,
        randomize: randomizeAssembly,
      });

      const assembled = [...lcRes.questions, ...qbRes.questions].sort(
        (a, b) => (a.questionNum || 0) - (b.questionNum || 0)
      );
      if (assembled.length === 0) {
        showErrorBanner("Kho Listening hoặc Ngân hàng câu hỏi chưa có dữ liệu hợp lệ.");
        return;
      }

      setQuestions(assembled);
      setAssemblySummary([...lcRes.usedSources, ...qbRes.usedSources]);
      if (!title.trim()) {
        setTitle(`Đề Thi Tổng Hợp Ngân Hàng (${difficulty}) - ${new Date().toLocaleDateString("vi-VN")}`);
      }
      const check = validateSevenPartCompleteness(assembled);
      if (!check.isAllSevenPresent) {
        showErrorBanner(formatMissingPartsError(check.missingParts));
      } else {
        const shortages = [...lcRes.shortages, ...qbRes.shortages];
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

  const handleDeletePreviewQuestion = (targetQuestion: MockTestImportQuestionInput) => {
    const part = resolveCanonicalPart(targetQuestion.part, targetQuestion.questionNum);
    if ((partCounts[part] || 0) <= 1) {
      showErrorBanner(formatDeletePartBlockedError(part));
      return;
    }
    setQuestions((prev) => prev.filter((item) => item !== targetQuestion));
    setErrorMsg(null);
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
    if (duplicateInfo?.hasDuplicate && !overwriteExisting) {
      showErrorBanner(
        duplicateInfo.message ||
          "Đề thi hoặc bài thành phần đã tồn tại! Bấm nút \"Cập nhật lại bản mới\" để ghi đè."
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
    <div className="fixed inset-0 z-50 flex items-center justify-center p-2 sm:p-4 bg-slate-900/60 backdrop-blur-sm animate-fade-in">
      <div
        className={`bg-white shadow-2xl border border-slate-200 flex flex-col overflow-hidden transition-all duration-200 ${
          isMaximized
            ? "fixed inset-0 w-screen h-screen max-w-none max-h-none rounded-none z-50"
            : "w-full max-w-4xl lg:max-w-5xl xl:max-w-6xl max-h-[96vh] sm:max-h-[92vh] rounded-3xl"
        }`}
      >
        {/* Header */}
        <div className="px-6 py-4 border-b border-slate-100 flex items-center justify-between bg-slate-50/80 shrink-0">
          <div className="flex items-center gap-3">
            <div className="w-10 h-10 rounded-2xl bg-blue-600 text-white flex items-center justify-center shadow-md shadow-blue-600/20">
              <Upload className="w-5 h-5" />
            </div>
            <div>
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

          <div className="flex items-center gap-1.5">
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

          {/* Duplicate Error Alert & "Cập nhật lại bản mới" Button */}
          {duplicateInfo?.hasDuplicate && (
            <div className="p-4 rounded-2xl bg-rose-50 border-2 border-rose-400 text-rose-950 text-xs flex flex-col sm:flex-row sm:items-center justify-between gap-3 shadow-sm">
              <div className="flex items-start gap-2.5">
                <AlertTriangle className="w-5 h-5 text-rose-600 shrink-0 mt-0.5" />
                <div className="space-y-1">
                  <p className="font-extrabold text-sm text-rose-900">
                    {initialEditTest
                      ? "Đang chỉnh sửa / cập nhật đề thi hiện có:"
                      : "Lỗi trùng lặp: Đã tồn tại dữ liệu trùng trong hệ thống!"}
                  </p>
                  {duplicateInfo.existingTestTitle && (
                    <p>
                      • Đề thi thử: <strong>{duplicateInfo.existingTestTitle}</strong> (#{duplicateInfo.existingTestId} · {duplicateInfo.existingTestStatus})
                    </p>
                  )}
                  {duplicateInfo.duplicateListeningTitles.length > 0 && (
                    <p>
                      • Kho Listening: <strong>{duplicateInfo.duplicateListeningTitles.join(", ")}</strong>
                    </p>
                  )}
                  {duplicateInfo.duplicateReadingTitles.length > 0 && (
                    <p>
                      • Kho Reading: <strong>{duplicateInfo.duplicateReadingTitles.join(", ")}</strong>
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
          )}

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
                  accept=".json,.csv,.xlsx,.xls,.txt"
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
                    Bấm chọn File Import Full 7 Part (.JSON / .XLSX / .CSV / .TXT)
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
                    <div className="min-w-0 overflow-hidden space-y-2.5 bg-white p-3.5 rounded-2xl border border-slate-200">
                      <p className="text-xs font-extrabold text-indigo-800 flex items-center gap-1.5">
                        <Headphones className="w-4 h-4 shrink-0" />
                        <span>Ưu tiên chọn bài Listening (hoặc để tự động tách cho đủ):</span>
                      </p>
                      {(["Part 1", "Part 2", "Part 3", "Part 4"] as const).map((partName) => {
                        const candidates = libraryListeningCards.filter((c) => c.part === partName);
                        return (
                          <div key={partName} className="flex items-center gap-2 min-w-0">
                            <span className="w-14 text-xs font-bold text-slate-700 shrink-0">{partName}</span>
                            <select
                              value={selectedListeningIds[partName] || ""}
                              onChange={(e) =>
                                setSelectedListeningIds((prev) => ({ ...prev, [partName]: e.target.value }))
                              }
                              className="min-w-0 flex-1 w-full max-w-full h-9 px-2.5 rounded-xl border border-slate-200 text-xs bg-slate-50 truncate"
                            >
                              <option value="">Tự động tách từ kho {partName} ({candidates.length} bài)</option>
                              {candidates.map((c) => (
                                <option key={c.id} value={c.id}>
                                  {c.title || c.id} ({c.totalQuestions} câu)
                                </option>
                              ))}
                            </select>
                          </div>
                        );
                      })}
                    </div>

                    <div className="min-w-0 overflow-hidden space-y-2.5 bg-white p-3.5 rounded-2xl border border-slate-200">
                      <p className="text-xs font-extrabold text-emerald-800 flex items-center gap-1.5">
                        <BookOpen className="w-4 h-4 shrink-0" />
                        <span>Ưu tiên chọn bài Reading (hoặc để tự động tách cho đủ):</span>
                      </p>
                      {(
                        [
                          { key: "part5", label: "Part 5" },
                          { key: "part6", label: "Part 6" },
                          { key: "part7", label: "Part 7" },
                        ] as const
                      ).map(({ key, label }) => {
                        const candidates = libraryReadingCards.filter((c) => c.category === key);
                        return (
                          <div key={key} className="flex items-center gap-2 min-w-0">
                            <span className="w-14 text-xs font-bold text-slate-700 shrink-0">{label}</span>
                            <select
                              value={selectedReadingIds[key] || ""}
                              onChange={(e) =>
                                setSelectedReadingIds((prev) => ({ ...prev, [key]: e.target.value }))
                              }
                              className="min-w-0 flex-1 w-full max-w-full h-9 px-2.5 rounded-xl border border-slate-200 text-xs bg-slate-50 truncate"
                            >
                              <option value="">Tự động tách từ kho {label} ({candidates.length} bài)</option>
                              {candidates.map((c) => (
                                <option key={c.id} value={c.id}>
                                  {c.title} ({c.totalQuestions} câu)
                                </option>
                              ))}
                            </select>
                          </div>
                        );
                      })}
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
                    <div className="min-w-0 overflow-hidden space-y-2.5 bg-white p-3.5 rounded-2xl border border-slate-200">
                      <p className="text-xs font-extrabold text-indigo-800 flex items-center gap-1.5">
                        <Headphones className="w-4 h-4 shrink-0" />
                        <span>Phần Listening (lấy tách từ kho Listening cho đến khi đủ):</span>
                      </p>
                      {(["Part 1", "Part 2", "Part 3", "Part 4"] as const).map((partName) => {
                        const candidates = libraryListeningCards.filter((c) => c.part === partName);
                        return (
                          <div key={partName} className="flex items-center gap-2 min-w-0">
                            <span className="w-14 text-xs font-bold text-slate-700 shrink-0">{partName}</span>
                            <select
                              value={selectedListeningIds[partName] || ""}
                              onChange={(e) =>
                                setSelectedListeningIds((prev) => ({ ...prev, [partName]: e.target.value }))
                              }
                              className="min-w-0 flex-1 w-full max-w-full h-9 px-2.5 rounded-xl border border-slate-200 text-xs bg-slate-50 truncate"
                            >
                              <option value="">Tự động tách từ kho {partName} ({candidates.length} bài)</option>
                              {candidates.map((c) => (
                                <option key={c.id} value={c.id}>
                                  {c.title || c.id} ({c.totalQuestions} câu)
                                </option>
                              ))}
                            </select>
                          </div>
                        );
                      })}
                    </div>

                    <div className="min-w-0 overflow-hidden space-y-3 bg-white p-3.5 rounded-2xl border border-slate-200 flex flex-col justify-between">
                      <div className="space-y-2">
                        <p className="text-xs font-extrabold text-emerald-800 flex items-center gap-1.5">
                          <Database className="w-4 h-4" />
                          Nguồn Ngân hàng câu hỏi (chỉ lấy câu có ghi Part 5–7):
                        </p>
                        <div className="grid grid-cols-3 gap-2 text-center text-xs">
                          <div className="p-2.5 rounded-xl bg-slate-50 border border-slate-200">
                            <div className="font-bold text-slate-700">Part 5</div>
                            <div className="font-mono font-extrabold text-blue-700 mt-0.5">
                              {questionBankReadingStats.PART_5} / 30
                            </div>
                          </div>
                          <div className="p-2.5 rounded-xl bg-slate-50 border border-slate-200">
                            <div className="font-bold text-slate-700">Part 6</div>
                            <div className="font-mono font-extrabold text-blue-700 mt-0.5">
                              {questionBankReadingStats.PART_6} / 16
                            </div>
                          </div>
                          <div className="p-2.5 rounded-xl bg-slate-50 border border-slate-200">
                            <div className="font-bold text-slate-700">Part 7</div>
                            <div className="font-mono font-extrabold text-blue-700 mt-0.5">
                              {questionBankReadingStats.PART_7} / 54
                            </div>
                          </div>
                        </div>
                        <p className="text-[11px] text-slate-500 leading-relaxed">
                          Tự động bỏ qua{" "}
                          <strong>{questionBankReadingStats.ignoredUntagged}</strong> câu thuộc mục Grammar / Vocabulary / không ghi Part Reading.
                        </p>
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
              {/* Listening half */}
              <div className="p-4 rounded-2xl border border-indigo-200 bg-indigo-50/40 space-y-3">
                <div className="flex items-center justify-between">
                  <span className="text-xs font-extrabold text-indigo-800 flex items-center gap-1.5">
                    <Headphones className="w-4 h-4" />
                    1. Phần Listening (Part 1–4 · Câu 1–100)
                  </span>
                  <span className="text-[11px] font-bold text-indigo-700">{listeningCount} câu đã nạp</span>
                </div>
                <input
                  ref={listeningFileRef}
                  type="file"
                  accept=".json,.csv,.xlsx,.xls,.txt"
                  onChange={(e) => {
                    void handleParseListeningFile(e.target.files?.[0]);
                    e.target.value = "";
                  }}
                  className="hidden"
                />
                <button
                  type="button"
                  onClick={() => listeningFileRef.current?.click()}
                  disabled={isParsingFile}
                  className="w-full py-3 px-4 rounded-xl bg-white hover:bg-indigo-50 border border-indigo-200 text-xs font-bold text-slate-800 flex items-center justify-center gap-2 cursor-pointer"
                >
                  <Upload className="w-4 h-4 text-indigo-600" />
                  <span>Chọn File Listening (JSON / Excel / CSV)</span>
                </button>
                <div className="grid grid-cols-2 gap-2">
                  <label className="flex items-center justify-center gap-1.5 py-2.5 px-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-700 text-white text-xs font-bold cursor-pointer">
                    <FolderUp className="w-3.5 h-3.5" />
                    <span>{uploadedMedia.length > 0 ? `${uploadedMedia.length} Media` : "Chọn MP3 / Ảnh"}</span>
                    <input
                      type="file"
                      multiple
                      accept=".mp3,.wav,.ogg,.m4a,.png,.jpg,.jpeg,.webp,audio/*,image/*"
                      className="hidden"
                      onChange={(e) => {
                        void handleAttachMediaFiles(e.target.files);
                        e.target.value = "";
                      }}
                    />
                  </label>
                  <label className="flex items-center justify-center gap-1.5 py-2.5 px-2.5 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-bold cursor-pointer">
                    <Scissors className="w-3.5 h-3.5" />
                    <span>{longAudioInfo ? "Đã cắt Audio" : "1 Audio dài"}</span>
                    <input
                      type="file"
                      accept=".mp3,.wav,.ogg,.m4a,audio/*"
                      className="hidden"
                      onChange={(e) => {
                        void handleAttachLongAudio(e.target.files?.[0]);
                        e.target.value = "";
                      }}
                    />
                  </label>
                </div>
              </div>

              {/* Reading half */}
              <div className="p-4 rounded-2xl border border-emerald-200 bg-emerald-50/40 space-y-3">
                <div className="flex items-center justify-between">
                  <span className="text-xs font-extrabold text-emerald-800 flex items-center gap-1.5">
                    <BookOpen className="w-4 h-4" />
                    2. Phần Reading (Part 5–7 · Câu 101–200)
                  </span>
                  <span className="text-[11px] font-bold text-emerald-700">{readingCount} câu đã nạp</span>
                </div>
                <input
                  ref={readingFileRef}
                  type="file"
                  accept=".json,.csv,.xlsx,.xls,.txt"
                  onChange={(e) => {
                    void handleParseReadingFile(e.target.files?.[0]);
                    e.target.value = "";
                  }}
                  className="hidden"
                />
                <button
                  type="button"
                  onClick={() => readingFileRef.current?.click()}
                  disabled={isParsingFile}
                  className="w-full py-3 px-4 rounded-xl bg-white hover:bg-emerald-50 border border-emerald-200 text-xs font-bold text-slate-800 flex items-center justify-center gap-2 cursor-pointer"
                >
                  <Upload className="w-4 h-4 text-emerald-600" />
                  <span>Chọn File Reading (JSON / Excel / CSV / TXT)</span>
                </button>
                <p className="text-[11px] text-slate-600">
                  Dùng đúng bộ đọc file của khung Reading Admin để tách câu 101–130 (Part 5), 131–146 (Part 6) và 147–200 (Part 7).
                </p>
              </div>
            </div>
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
                      onClick={() => setPartFilter(tab.id)}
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
                    onChange={(e) => setSearchQuery(e.target.value)}
                    placeholder="Lọc câu hỏi..."
                    className="w-full pl-8 pr-3 py-1.5 rounded-xl border border-slate-200 text-xs"
                  />
                </div>
              </div>

              <div className="max-h-72 overflow-y-auto divide-y divide-slate-100 border border-slate-200 rounded-xl">
                {filteredPreviewQuestions.map((q, idx) => {
                  const pLabel = displayPartLabel(resolveCanonicalPart(q.part, q.questionNum));
                  return (
                    <div key={`${q.questionNum}-${idx}`} className="p-3 hover:bg-slate-50/70 flex items-start justify-between gap-3 text-xs">
                      <div className="space-y-1 flex-1 min-w-0">
                        <div className="flex items-center gap-2 flex-wrap">
                          <span className="px-2 py-0.5 rounded bg-blue-100 text-blue-800 font-extrabold text-[10px]">
                            Câu {q.questionNum || idx + 1} · {pLabel}
                          </span>
                          <span className="px-2 py-0.5 rounded bg-emerald-100 text-emerald-800 font-bold text-[10px]">
                            Đáp án: {q.correctAnswer}
                          </span>
                          {q.audioUrl && (
                            <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded bg-indigo-50 text-indigo-700 text-[10px] font-mono truncate max-w-xs">
                              <Volume2 className="w-3 h-3 shrink-0" />
                              {q.audioUrl}
                            </span>
                          )}
                          {q.imageUrl && (
                            <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded bg-amber-50 text-amber-800 text-[10px] font-mono truncate max-w-xs">
                              <ImageIcon className="w-3 h-3 shrink-0" />
                              {q.imageUrl}
                            </span>
                          )}
                        </div>
                        <p className="font-semibold text-slate-800 line-clamp-2">{q.questionText}</p>
                        {q.passage && (
                          <p className="text-[11px] text-slate-500 line-clamp-1 italic">Đoạn văn: {q.passage}</p>
                        )}
                      </div>

                      <button
                        type="button"
                        onClick={() => handleDeletePreviewQuestion(q)}
                        className="p-1.5 rounded-lg text-slate-400 hover:text-rose-600 hover:bg-rose-50 cursor-pointer shrink-0"
                        title="Xóa câu này khỏi danh sách (chỉ xóa khi Part vẫn còn câu)"
                      >
                        <Trash2 className="w-3.5 h-3.5" />
                      </button>
                    </div>
                  );
                })}
              </div>
            </div>
          )}
        </div>

        {/* Footer */}
        <div className="px-6 py-4 border-t border-slate-100 bg-slate-50/80 flex flex-wrap items-center justify-between gap-3 shrink-0">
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

            {duplicateInfo?.hasDuplicate && (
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
                (Boolean(duplicateInfo?.hasDuplicate) && !initialEditTest)
              }
              onClick={() => void handleSaveImport(Boolean(initialEditTest))}
              className={`inline-flex items-center gap-2 px-5 py-2.5 rounded-xl text-xs font-extrabold text-white shadow-md transition ${
                saving ||
                questions.length === 0 ||
                !sevenPartValidation.isAllSevenPresent ||
                (duplicateInfo?.hasDuplicate && !initialEditTest)
                  ? "bg-slate-300 cursor-not-allowed opacity-75"
                  : "bg-blue-600 hover:bg-blue-700 cursor-pointer"
              }`}
            >
              {saving ? <Loader2 className="w-4 h-4 animate-spin" /> : <Check className="w-4 h-4" />}
              <span>
                {!sevenPartValidation.isAllSevenPresent && questions.length > 0
                  ? `Chưa đủ 7 Part (Thiếu ${sevenPartValidation.missingParts.length} Part)`
                  : duplicateInfo?.hasDuplicate && !initialEditTest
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
  );
};

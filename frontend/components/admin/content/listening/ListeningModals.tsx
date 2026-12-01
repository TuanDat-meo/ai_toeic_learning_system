import React, { useState } from "react";
import {
  ShoppingBag,
  Bookmark,
  FileText,
  Trash2,
  X,
  Plus,
  Upload,
  Copy,
  Layers,
  Loader2,
  CheckCircle2,
  Image as ImageIcon,
  Scissors,
  FolderUp,
  Sparkles,
  FileArchive,
  ClipboardPaste,
  Bot,
  FileSpreadsheet,
} from "lucide-react";
import {
  DictationCardData,
  LevelCategoryCardData,
  DictationQuestion,
  TranscriptSegment,
  LISTENING_SOURCE_PRESETS,
} from "@/app/admin/content/listening/types";
import {
  uploadListeningMediaFile,
  uploadListeningMediaBatch,
  detectAudioSlicesInBrowser,
  buildTranscriptSegmentsFromText,
  uploadListeningPackageOrExcel,
  requestAiListeningAssist,
  transcribeAudioWithWhisperInBrowser,
  parseQuickPastedListeningQuestions,
  mapStructuredRowsToQuestions,
  buildSampleExcelXlsxBlob,
  inferToeicPartByQuestionNumber,
} from "@/lib/api/listening";

interface SmartMediaAssistantProps {
  part: "ALL" | "Part 1" | "Part 2" | "Part 3" | "Part 4";
  defaultFolderSlug?: string;
  questionsList: DictationQuestion[];
  setQuestionsList: React.Dispatch<React.SetStateAction<DictationQuestion[]>>;
  onTotalQuestionsChange?: (count: number) => void;
  onAutoDetectMultiPart?: () => void;
  isDictation?: boolean;
  activeIdx?: number;
}

const SmartListeningMediaAssistant: React.FC<SmartMediaAssistantProps> = ({
  part,
  defaultFolderSlug = "",
  questionsList,
  setQuestionsList,
  onTotalQuestionsChange,
  onAutoDetectMultiPart,
  isDictation = false,
  activeIdx = 0,
}) => {
  const [folderSlug, setFolderSlug] = useState(defaultFolderSlug);
  const [groupThreeForPart34, setGroupThreeForPart34] = useState(!isDictation && (part === "Part 3" || part === "Part 4"));
  const [busyMode, setBusyMode] = useState<"batch" | "slice" | "zip" | "ai" | null>(null);
  const [aiProgressText, setAiProgressText] = useState<string>("");
  const [showQuickPasteBox, setShowQuickPasteBox] = useState(false);
  const [quickPasteText, setQuickPasteText] = useState("");
  const [statusMessage, setStatusMessage] = useState<{ type: "ok" | "err"; text: string } | null>(null);

  const isPart34 = part === "Part 3" || part === "Part 4";
  const effectiveGroupSize = !isDictation && isPart34 && groupThreeForPart34 ? 3 : 1;
  const safeCurrentIdx = Math.min(activeIdx, Math.max(0, questionsList.length - 1));

  const createBlankQuestion = (id: number): DictationQuestion => {
    const resolvedPart: DictationQuestion["part"] =
      part === "ALL" ? inferToeicPartByQuestionNumber(id) : part;
    return isDictation
      ? {
          id,
          part: resolvedPart,
          audioUrl: "",
          fullTranscript: "",
          vietnameseTranslation: "",
          explanation: "",
        }
      : {
          id,
          part: resolvedPart,
          audioUrl: "",
          fullTranscript: "",
          vietnameseTranslation: "",
          question: "",
          options: { A: "", B: "", C: "", D: "" },
          optionTranslations: { A: "", B: "", C: "", D: "" },
          correctAnswer: "A",
          explanation: "",
          trapNote: "",
        };
  };

  // Trích xuất chỉ số câu (0-based) hoặc khoảng câu từ tên file (VD: q1.mp3 -> [0], g62_64.jpg -> [61,62,63], c1.mp3 -> cụm 1)
  const extractTargetIndices = (fileName: string, totalExisting: number, fallbackIdx: number): number[] => {
    const base = fileName.replace(/\.[^.]+$/, "").toLowerCase();
    const isFullTestMode = part === "ALL" || totalExisting > 40;
    // Dạng g62_64 hoặc 32-34
    const rangeMatch = base.match(/(?:q|g|c|cau|_|-|^)(\d{1,3})[_-](\d{1,3})$/i);
    if (rangeMatch) {
      const startNum = Number(rangeMatch[1]);
      const endNum = Number(rangeMatch[2]);
      if (startNum >= 1 && endNum >= startNum && endNum - startNum <= 5) {
        const offset = startNum > 100 ? 100 : !isFullTestMode && startNum >= 71 && part === "Part 4" ? 70 : !isFullTestMode && startNum >= 32 && part === "Part 3" ? 31 : !isFullTestMode && startNum >= 7 && part === "Part 2" ? 6 : 0;
        const normalizedStart = !isFullTestMode && offset > 0 ? startNum - offset : startNum;
        const normalizedEnd = !isFullTestMode && offset > 0 ? endNum - offset : endNum;
        const indices: number[] = [];
        for (let n = normalizedStart; n <= normalizedEnd; n++) {
          if (n >= 1) indices.push(n - 1);
        }
        if (indices.length > 0) return indices;
      }
    }

    // Dạng talk1..talk10 hoặc p4_t1..p4_t10 (bài nói Part 4 -> câu 71..100 khi ở chế độ Cả đề)
    const talkMatch = base.match(/(?:^|[_-])(?:talk|p4_t)(\d{1,2})$/i);
    if (talkMatch) {
      const groupNum = Number(talkMatch[1]);
      if (groupNum >= 1) {
        if (isFullTestMode) {
          const baseIdx = 70 + (groupNum - 1) * 3;
          return [baseIdx, baseIdx + 1, baseIdx + 2];
        }
        if (effectiveGroupSize === 3) {
          const baseIdx = (groupNum - 1) * 3;
          return [baseIdx, baseIdx + 1, baseIdx + 2];
        }
        return [groupNum - 1];
      }
    }

    // Dạng c1..c13 hoặc conv1..conv13 (hội thoại Part 3 -> câu 32..70 khi ở chế độ Cả đề)
    const convMatch = base.match(/(?:^|[_-])(?:c|conv|group)(\d{1,2})$/i);
    if (convMatch) {
      const groupNum = Number(convMatch[1]);
      if (groupNum >= 1) {
        if (isFullTestMode) {
          const baseIdx = 31 + (groupNum - 1) * 3;
          return [baseIdx, baseIdx + 1, baseIdx + 2];
        }
        if (effectiveGroupSize === 3) {
          const baseIdx = (groupNum - 1) * 3;
          return [baseIdx, baseIdx + 1, baseIdx + 2];
        }
        return [groupNum - 1];
      }
    }

    // Dạng q1, cau1, test1_q12, hoặc 01.mp3
    const singleMatch = base.match(/(?:q|cau|question|_)(\d{1,3})$/i) || base.match(/^(\d{1,3})$/);
    if (singleMatch) {
      const rawNum = Number(singleMatch[1]);
      if (rawNum >= 1) {
        const offset =
          totalExisting <= 40
            ? rawNum >= 71 && part === "Part 4"
              ? 70
              : rawNum >= 32 && part === "Part 3"
              ? 31
              : rawNum >= 7 && part === "Part 2"
              ? 6
              : 0
            : 0;
        const norm = Math.max(1, rawNum - offset);
        if (effectiveGroupSize === 3 && !base.includes("q")) {
          const baseIdx = (norm - 1) * 3;
          return [baseIdx, baseIdx + 1, baseIdx + 2];
        }
        return [norm - 1];
      }
    }

    if (effectiveGroupSize === 3) {
      const baseIdx = fallbackIdx * 3;
      return [baseIdx, baseIdx + 1, baseIdx + 2];
    }
    return [fallbackIdx];
  };

  // CÔNG CỤ 1: Tải lên hàng loạt file Audio + Ảnh và tự động ghép vào Câu 1..N
  const handleBatchFilesUpload = async (fileList: FileList | null) => {
    if (!fileList || fileList.length === 0) return;
    setBusyMode("batch");
    setStatusMessage(null);
    try {
      const files = Array.from(fileList).sort((a, b) =>
        a.name.localeCompare(b.name, undefined, { numeric: true, sensitivity: "base" })
      );
      const uploaded = await uploadListeningMediaBatch(files, {
        folder: folderSlug.trim() || undefined,
        keepCleanName: Boolean(folderSlug.trim()),
      });

      const audioItems = uploaded.filter((u) => u.mediaType === "audio");
      const imageItems = uploaded.filter((u) => u.mediaType === "image");

      let updatedCount = 0;
      setQuestionsList((prev) => {
        const next = prev.length > 0 ? [...prev] : [createBlankQuestion(1)];
        const ensureIndex = (idx: number) => {
          while (next.length <= idx) {
            next.push(createBlankQuestion(next.length + 1));
          }
        };

        audioItems.forEach((item, idx) => {
          const targets = extractTargetIndices(item.fileName, next.length, idx);
          targets.forEach((tIdx) => {
            if (tIdx >= 0 && tIdx < 200) {
              ensureIndex(tIdx);
              next[tIdx] = { ...next[tIdx], audioUrl: item.url };
            }
          });
        });

        imageItems.forEach((item, idx) => {
          const targets = extractTargetIndices(item.fileName, next.length, idx);
          targets.forEach((tIdx) => {
            if (tIdx >= 0 && tIdx < 200) {
              ensureIndex(tIdx);
              next[tIdx] = { ...next[tIdx], imageUrl: item.url };
            }
          });
        });

        const reindexed = next.map((q, i) => ({
          ...q,
          id: i + 1,
          part:
            part === "ALL" || next.length >= 45
              ? q.part || inferToeicPartByQuestionNumber(i + 1)
              : q.part || part,
        }));
        updatedCount = reindexed.length;
        const distinctParts = new Set(reindexed.map((q) => q.part));
        if (distinctParts.size > 1 || reindexed.length >= 45) {
          onAutoDetectMultiPart?.();
        }
        return reindexed;
      });

      if (updatedCount > 0) {
        onTotalQuestionsChange?.(updatedCount);
      }
      setStatusMessage({
        type: "ok",
        text: `Đã tải lên và tự động ghép ${audioItems.length} file Audio & ${imageItems.length} file Ảnh vào danh sách câu hỏi!`,
      });
    } catch (err) {
      setStatusMessage({
        type: "err",
        text: err instanceof Error ? err.message : "Tải lên hàng loạt thất bại.",
      });
    } finally {
      setBusyMode(null);
    }
  };

  // CÔNG CỤ 2: Tải 1 file Audio dài chưa cắt -> Web Audio API tự dò khoảng lặng và gán #t=start,end cho từng câu
  const handleSingleLongAudioAutoSlice = async (file: File | undefined) => {
    if (!file) return;
    setBusyMode("slice");
    setStatusMessage(null);
    try {
      const currentTotalQuestions = Math.max(1, questionsList.length);
      const targetSliceCount =
        effectiveGroupSize === 3
          ? Math.max(1, Math.ceil(currentTotalQuestions / 3))
          : currentTotalQuestions;

      const [uploaded, slices] = await Promise.all([
        uploadListeningMediaFile(file, {
          folder: folderSlug.trim() || undefined,
          keepCleanName: Boolean(folderSlug.trim()),
        }),
        detectAudioSlicesInBrowser(file, targetSliceCount),
      ]);

      setQuestionsList((prev) => {
        const baseList = prev.length > 0 ? [...prev] : [createBlankQuestion(1)];
        return baseList.map((q, idx) => {
          const sliceIdx =
            effectiveGroupSize === 3
              ? Math.min(slices.length - 1, Math.floor(idx / 3))
              : Math.min(slices.length - 1, idx);
          const slice = slices[sliceIdx] || { startTime: 0, endTime: 15 };
          const slicedUrl = `${uploaded.url}#t=${slice.startTime},${slice.endTime}`;
          return {
            ...q,
            audioUrl: slicedUrl,
          };
        });
      });

      const previewRanges = slices
        .slice(0, 4)
        .map((s, i) => `#${i + 1} (${s.startTime}s–${s.endTime}s)`)
        .join(", ");

      setStatusMessage({
        type: "ok",
        text: `Đã tải file Audio gốc và tự động cắt ảo thành ${slices.length} đoạn cho ${currentTotalQuestions} câu: ${previewRanges}${slices.length > 4 ? "..." : ""}`,
      });
    } catch (err) {
      setStatusMessage({
        type: "err",
        text: err instanceof Error ? err.message : "Không thể phân tích và chia mốc file Audio.",
      });
    } finally {
      setBusyMode(null);
    }
  };

  // CÔNG CỤ 3: Tải gói nén .ZIP (All-in-One: Excel/JSON + Audio + Ảnh) hoặc file bảng Excel .XLSX
  const handlePackageOrExcelUpload = async (file: File | undefined) => {
    if (!file) return;
    setBusyMode("zip");
    setStatusMessage(null);
    try {
      const pkg = await uploadListeningPackageOrExcel(file, folderSlug.trim() || undefined);
      let baseQuestions: DictationQuestion[] = [];
      if (pkg.structuredRows && pkg.structuredRows.length > 0) {
        baseQuestions = mapStructuredRowsToQuestions(pkg.structuredRows, part, isDictation);
      } else if (pkg.rawTextContent) {
        baseQuestions = parseQuickPastedListeningQuestions(pkg.rawTextContent, part, isDictation);
      }

      const audioItems = (pkg.mediaItems || [])
        .filter((u) => u.mediaType === "audio")
        .sort((a, b) => a.fileName.localeCompare(b.fileName, undefined, { numeric: true }));
      const imageItems = (pkg.mediaItems || [])
        .filter((u) => u.mediaType === "image")
        .sort((a, b) => a.fileName.localeCompare(b.fileName, undefined, { numeric: true }));

      let finalCount = 0;
      setQuestionsList((prev) => {
        const next =
          baseQuestions.length > 0
            ? [...baseQuestions]
            : prev.length > 0
            ? [...prev]
            : [createBlankQuestion(1)];
        const ensureIndex = (idx: number) => {
          while (next.length <= idx) {
            next.push(createBlankQuestion(next.length + 1));
          }
        };

        audioItems.forEach((item, idx) => {
          const targets = extractTargetIndices(item.fileName, next.length, idx);
          targets.forEach((tIdx) => {
            if (tIdx >= 0 && tIdx < 200) {
              ensureIndex(tIdx);
              next[tIdx] = { ...next[tIdx], audioUrl: item.url };
            }
          });
        });

        imageItems.forEach((item, idx) => {
          const targets = extractTargetIndices(item.fileName, next.length, idx);
          targets.forEach((tIdx) => {
            if (tIdx >= 0 && tIdx < 200) {
              ensureIndex(tIdx);
              next[tIdx] = { ...next[tIdx], imageUrl: item.url };
            }
          });
        });

        const reindexed = next.map((q, i) => ({ ...q, id: i + 1 }));
        finalCount = reindexed.length;
        return reindexed;
      });

      if (finalCount > 0) {
        onTotalQuestionsChange?.(finalCount);
      }
      const distinctImportedParts = new Set(baseQuestions.map((q) => q.part));
      if (distinctImportedParts.size > 1 || finalCount >= 45) {
        onAutoDetectMultiPart?.();
      }
      setStatusMessage({
        type: "ok",
        text:
          pkg.mode === "xlsx"
            ? `Đã đọc bảng Excel (.xlsx) thành công và nạp ${baseQuestions.length} câu hỏi vào bài!`
            : `Đã giải nén gói .ZIP: nạp ${baseQuestions.length} câu hỏi cấu trúc, ghép ${audioItems.length} file Audio & ${imageItems.length} file Ảnh!`,
      });
    } catch (err) {
      setStatusMessage({
        type: "err",
        text: err instanceof Error ? err.message : "Không thể xử lý gói .zip hoặc tệp .xlsx.",
      });
    } finally {
      setBusyMode(null);
    }
  };

  // Tải file Excel (.xlsx) mẫu ngay tại modal (có sẵn cột part riêng cho từng câu hỏi)
  const handleDownloadListeningExcelSample = () => {
    const headers = isDictation
      ? ["part", "transcript", "vietnameseTranslation", "audioUrl", "imageUrl"]
      : [
          "part",
          "question",
          "optionA",
          "optionB",
          "optionC",
          "optionD",
          "correctAnswer",
          "transcript",
          "vietnameseTranslation",
          "explanation",
          "trapNote",
          "audioUrl",
          "imageUrl",
        ];
    const sampleRow = isDictation
      ? [
          "Part 1",
          "Some workers are setting up a conference room for the annual shareholders meeting.",
          "Một số công nhân đang sắp xếp phòng hội thảo cho cuộc họp cổ đông thường niên.",
          "/ets_2024_lc/test_1/q1.mp3",
          "/ets_2024_lc/test_1/q1.jpg",
        ]
      : [
          "Part 1",
          "Look at the picture marked number 1 in your test book.",
          "She's eating in a picnic area.",
          "She's waiting in line at a food truck.",
          "She's wiping off a bench.",
          "She's throwing away a plate.",
          "A",
          "(A) She's eating in a picnic area. (B) She's waiting in line at a food truck. (C) She's wiping off a bench. (D) She's throwing away a plate.",
          "Cô ấy đang ăn ở một khu vực dã ngoại.",
          "Người phụ nữ đang ngồi ăn đồ ăn tại bàn đá dã ngoại ngoài trời.",
          "Bẫy danh từ liên quan: food truck không xuất hiện trong tranh.",
          "/ets_2024_lc/test_1/q1.mp3",
          "/ets_2024_lc/test_1/q1.jpg",
        ];
    const blob = buildSampleExcelXlsxBlob(headers, sampleRow);
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = isDictation ? "mau-excel-dictation.xlsx" : "mau-excel-listening-part.xlsx";
    a.click();
    URL.revokeObjectURL(url);
  };

  // CÔNG CỤ 4: Áp dụng văn bản dán nhanh (Quick Paste từ Word / Excel)
  const handleApplyQuickPaste = () => {
    const parsed = parseQuickPastedListeningQuestions(quickPasteText, part, isDictation);
    if (parsed.length === 0) {
      setStatusMessage({
        type: "err",
        text: "Không tìm thấy nội dung câu hỏi hợp lệ trong đoạn văn bản đã dán.",
      });
      return;
    }
    const distinctParts = new Set(parsed.map((q) => q.part));
    if (distinctParts.size > 1 || parsed.length >= 45) {
      onAutoDetectMultiPart?.();
    }
    setQuestionsList((prev) => {
      // Giữ lại audioUrl / imageUrl đã upload trước đó nếu có
      const merged = parsed.map((newQ, idx) => ({
        ...newQ,
        id: idx + 1,
        audioUrl: newQ.audioUrl?.trim() || prev[idx]?.audioUrl || "",
        imageUrl: newQ.imageUrl?.trim() || prev[idx]?.imageUrl || "",
      }));
      onTotalQuestionsChange?.(merged.length);
      return merged;
    });
    setShowQuickPasteBox(false);
    setQuickPasteText("");
    setStatusMessage({
      type: "ok",
      text: `Đã tách và điền tự động ${parsed.length} câu hỏi từ văn bản/bảng Excel vừa dán!`,
    });
  };

  // CÔNG CỤ 5 (CÁCH 4): AI Whisper tự nghe file Audio (.mp3) -> viết Transcript + Timestamp -> AI Ollama/Dịch máy tự dịch tiếng Việt & viết Giải thích bẫy
  const handleRunAiSpeechAndEditorForCurrentQuestion = async () => {
    const targetQ = questionsList[safeCurrentIdx];
    if (!targetQ) return;
    if (!targetQ.audioUrl?.trim() && !targetQ.fullTranscript?.trim()) {
      setStatusMessage({
        type: "err",
        text: `Câu ${safeCurrentIdx + 1} chưa có Audio URL và cũng chưa có Transcript. Hãy tải file Audio lên trước để AI nghe và soạn bài!`,
      });
      return;
    }

    setBusyMode("ai");
    setStatusMessage(null);
    try {
      let transcriptText = (targetQ.fullTranscript || "").trim();
      let detectedSegments: TranscriptSegment[] | undefined = targetQ.segments;
      let audioDuration: number | undefined;

      // TẦNG 1: Nếu chưa có Transcript (hoặc người dùng muốn AI nghe trực tiếp từ file Audio)
      if (!transcriptText && targetQ.audioUrl?.trim()) {
        const sttResult = await transcribeAudioWithWhisperInBrowser(targetQ.audioUrl, (msg) =>
          setAiProgressText(msg)
        );
        transcriptText = sttResult.fullTranscript;
        detectedSegments = sttResult.segments;
        audioDuration = sttResult.durationSeconds;
      }

      if (!transcriptText) {
        throw new Error("AI không nhận diện được lời thoại từ tệp âm thanh này.");
      }

      // TẦNG 2: Gọi AI Biên tập sư TOEIC (Ollama / Dịch tự động) để dịch tiếng Việt, tách đáp án A/B/C/D và viết giải thích + bẫy
      setAiProgressText("AI Biên tập sư đang dịch tiếng Việt, tách đáp án & phân tích bẫy TOEIC...");
      const effectiveQPart = targetQ.part || (part === "ALL" ? inferToeicPartByQuestionNumber(safeCurrentIdx + 1) : part);
      const aiEdit = await requestAiListeningAssist({
        part: effectiveQPart,
        transcript: transcriptText,
        question: targetQ.question,
        options: targetQ.options,
        correctAnswer: targetQ.correctAnswer,
      });

      const finalSegments =
        detectedSegments && detectedSegments.length > 0
          ? buildTranscriptSegmentsFromText(transcriptText, aiEdit.vietnameseTranslation, audioDuration).map(
              (seg, sIdx) => ({
                ...seg,
                startTime: detectedSegments?.[sIdx]?.startTime ?? seg.startTime,
                endTime: detectedSegments?.[sIdx]?.endTime ?? seg.endTime,
              })
            )
          : buildTranscriptSegmentsFromText(transcriptText, aiEdit.vietnameseTranslation, audioDuration);

      setQuestionsList((prev) =>
        prev.map((item, idx) => {
          if (idx !== safeCurrentIdx) return item;
          const nextOpts = {
            A: item.options?.A || aiEdit.options?.A || "",
            B: item.options?.B || aiEdit.options?.B || "",
            C: item.options?.C || aiEdit.options?.C || "",
            D: item.options?.D || aiEdit.options?.D || "",
          };
          return {
            ...item,
            fullTranscript: transcriptText,
            vietnameseTranslation: aiEdit.vietnameseTranslation || item.vietnameseTranslation,
            question: item.question || aiEdit.question || "",
            options: isDictation ? item.options : nextOpts,
            optionTranslations: isDictation
              ? item.optionTranslations
              : {
                  A: aiEdit.optionTranslations?.A || item.optionTranslations?.A || "",
                  B: aiEdit.optionTranslations?.B || item.optionTranslations?.B || "",
                  C: aiEdit.optionTranslations?.C || item.optionTranslations?.C || "",
                  D: aiEdit.optionTranslations?.D || item.optionTranslations?.D || "",
                },
            explanation: aiEdit.explanation || item.explanation || "",
            trapNote: aiEdit.trapNote || item.trapNote || "",
            segments: finalSegments,
          };
        })
      );

      setStatusMessage({
        type: "ok",
        text: `🤖 Đã hoàn tất AI tự soạn cho Câu ${safeCurrentIdx + 1} (${aiEdit.source}): điền Transcript, Dịch tiếng Việt, Chia ${finalSegments.length} đoạn Timestamp & Giải thích bẫy!`,
      });
    } catch (err) {
      setStatusMessage({
        type: "err",
        text: err instanceof Error ? err.message : "AI không thể xử lý câu hỏi này.",
      });
    } finally {
      setBusyMode(null);
      setAiProgressText("");
    }
  };

  return (
    <div className="rounded-2xl border border-indigo-200/90 bg-gradient-to-r from-indigo-50/80 via-blue-50/70 to-sky-50/80 p-3.5 space-y-2.5">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <div className="w-7 h-7 rounded-xl bg-indigo-600 text-white flex items-center justify-center shadow-2xs">
            <Sparkles className="w-4 h-4" />
          </div>
          <div>
            <p className="text-xs font-extrabold text-slate-900">
              Bộ 5 Công cụ Import &amp; AI Soạn bài Thông minh
            </p>
            <p className="text-[11px] text-slate-600">
              Ghép file tự động • Cắt Audio dài • Gói <code className="font-mono text-indigo-700">.ZIP / .XLSX</code> • Dán nhanh Word/Excel • AI Whisper tự nghe &amp; dịch
            </p>
          </div>
        </div>

        <div className="flex items-center gap-2 flex-wrap">
          <button
            type="button"
            onClick={handleDownloadListeningExcelSample}
            className="inline-flex items-center gap-1 bg-white hover:bg-emerald-50 text-emerald-800 px-2.5 py-1 rounded-xl border border-emerald-200 text-[11px] font-bold cursor-pointer transition"
            title="Tải file Excel (.xlsx) mẫu để điền danh sách câu hỏi trên Microsoft Excel"
          >
            <FileSpreadsheet className="w-3.5 h-3.5 text-emerald-600" />
            <span>Tải mẫu Excel (.xlsx)</span>
          </button>

          <div className="flex items-center gap-1 bg-white px-2.5 py-1 rounded-xl border border-slate-200">
            <span className="text-[10px] font-bold text-slate-500">Thư mục lưu:</span>
            <input
              type="text"
              placeholder="test_11 (tùy chọn)"
              value={folderSlug}
              onChange={(e) => setFolderSlug(e.target.value)}
              className="w-24 text-[11px] font-mono text-slate-800 focus:outline-hidden"
              title="Nếu nhập tên thư mục (VD: test_11), file sẽ lưu gọn vào /ets_2024_lc/test_11/audio/..."
            />
          </div>

          {!isDictation && isPart34 && (
            <label className="inline-flex items-center gap-1.5 bg-white px-2.5 py-1 rounded-xl border border-slate-200 text-[11px] font-semibold text-slate-700 cursor-pointer">
              <input
                type="checkbox"
                checked={groupThreeForPart34}
                onChange={(e) => setGroupThreeForPart34(e.target.checked)}
                className="rounded text-indigo-600"
              />
              <span>Ghép 1 Audio / cụm 3 câu</span>
            </label>
          )}
        </div>
      </div>

      <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
        {/* NÚT 1: TẢI HÀNG LOẠT FILE ĐÃ CẮT */}
        <label className="flex items-center justify-between gap-2 p-2.5 rounded-xl bg-white hover:bg-indigo-50/60 border border-indigo-200/90 cursor-pointer transition shadow-2xs">
          <div className="flex items-center gap-2 min-w-0">
            <div className="w-8 h-8 rounded-lg bg-indigo-100 text-indigo-700 flex items-center justify-center shrink-0">
              {busyMode === "batch" ? <Loader2 className="w-4 h-4 animate-spin" /> : <FolderUp className="w-4 h-4" />}
            </div>
            <div className="min-w-0">
              <p className="text-xs font-bold text-slate-900 truncate">
                1. Tải hàng loạt Audio &amp; Ảnh (Tự ghép câu)
              </p>
              <p className="text-[10px] text-slate-500 truncate">
                Chọn nhiều file .mp3, .jpg, .png để tự điền vào Câu 1..N
              </p>
            </div>
          </div>
          <span className="px-2.5 py-1 rounded-lg bg-indigo-600 text-white text-[11px] font-bold shrink-0">
            {busyMode === "batch" ? "Đang ghép..." : "Chọn nhiều file"}
          </span>
          <input
            type="file"
            multiple
            accept=".mp3,.wav,.ogg,.m4a,.png,.jpg,.jpeg,.webp,audio/*,image/*"
            className="hidden"
            disabled={busyMode !== null}
            onChange={(e) => {
              void handleBatchFilesUpload(e.target.files);
              e.target.value = "";
            }}
          />
        </label>

        {/* NÚT 2: TẢI 1 FILE AUDIO DÀI CHƯA CẮT */}
        <label className="flex items-center justify-between gap-2 p-2.5 rounded-xl bg-white hover:bg-emerald-50/60 border border-emerald-200/90 cursor-pointer transition shadow-2xs">
          <div className="flex items-center gap-2 min-w-0">
            <div className="w-8 h-8 rounded-lg bg-emerald-100 text-emerald-700 flex items-center justify-center shrink-0">
              {busyMode === "slice" ? <Loader2 className="w-4 h-4 animate-spin" /> : <Scissors className="w-4 h-4" />}
            </div>
            <div className="min-w-0">
              <p className="text-xs font-bold text-slate-900 truncate">
                2. Dùng 1 File Audio dài chưa cắt ({questionsList.length} câu)
              </p>
              <p className="text-[10px] text-slate-500 truncate">
                Tự dò khoảng lặng &amp; chia mốc <code className="font-mono">#t=start,end</code>
              </p>
            </div>
          </div>
          <span className="px-2.5 py-1 rounded-lg bg-emerald-600 text-white text-[11px] font-bold shrink-0">
            {busyMode === "slice" ? "Đang tách..." : "Chọn 1 Audio dài"}
          </span>
          <input
            type="file"
            accept=".mp3,.wav,.ogg,.m4a,audio/*"
            className="hidden"
            disabled={busyMode !== null}
            onChange={(e) => {
              const f = e.target.files?.[0];
              void handleSingleLongAudioAutoSlice(f);
              e.target.value = "";
            }}
          />
        </label>

        {/* NÚT 3 (CÁCH 1 & CÁCH 2): TẢI GÓI .ZIP TRỌN BỘ (ĐỀ + AUDIO + ẢNH) HOẶC FILE EXCEL .XLSX */}
        <label className="flex items-center justify-between gap-2 p-2.5 rounded-xl bg-white hover:bg-amber-50/60 border border-amber-200/90 cursor-pointer transition shadow-2xs">
          <div className="flex items-center gap-2 min-w-0">
            <div className="w-8 h-8 rounded-lg bg-amber-100 text-amber-800 flex items-center justify-center shrink-0">
              {busyMode === "zip" ? <Loader2 className="w-4 h-4 animate-spin" /> : <FileArchive className="w-4 h-4" />}
            </div>
            <div className="min-w-0">
              <p className="text-xs font-bold text-slate-900 truncate">
                3. Tải gói .ZIP trọn bộ hoặc bảng Excel .XLSX
              </p>
              <p className="text-[10px] text-slate-500 truncate">
                1 file .zip chứa cả Excel/JSON + Audio + Ảnh (hoặc 1 file .xlsx)
              </p>
            </div>
          </div>
          <span className="px-2.5 py-1 rounded-lg bg-amber-600 text-white text-[11px] font-bold shrink-0">
            {busyMode === "zip" ? "Đang nạp..." : "Chọn .ZIP / .XLSX"}
          </span>
          <input
            type="file"
            accept=".zip,.xlsx"
            className="hidden"
            disabled={busyMode !== null}
            onChange={(e) => {
              const f = e.target.files?.[0];
              void handlePackageOrExcelUpload(f);
              e.target.value = "";
            }}
          />
        </label>

        {/* NÚT 4 (CÁCH 3 & CÁCH 4): DÁN NHANH VĂN BẢN/EXCEL & AI WHISPER TỰ NGHE + DỊCH */}
        <div className="grid grid-cols-2 gap-1.5">
          <button
            type="button"
            disabled={busyMode !== null}
            onClick={() => setShowQuickPasteBox((v) => !v)}
            className="flex items-center gap-2 p-2.5 rounded-xl bg-white hover:bg-sky-50 border border-sky-200/90 cursor-pointer transition shadow-2xs text-left"
            title="Copy văn bản từ Word/PDF hoặc bảng Excel rồi dán trực tiếp để tách thành danh sách câu hỏi"
          >
            <div className="w-7 h-7 rounded-lg bg-sky-100 text-sky-700 flex items-center justify-center shrink-0">
              <ClipboardPaste className="w-3.5 h-3.5" />
            </div>
            <div className="min-w-0">
              <p className="text-[11px] font-bold text-slate-900 truncate">4. Dán nhanh</p>
              <p className="text-[10px] text-slate-500 truncate">Từ Word / Excel</p>
            </div>
          </button>

          <button
            type="button"
            disabled={busyMode !== null}
            onClick={() => void handleRunAiSpeechAndEditorForCurrentQuestion()}
            className="flex items-center gap-2 p-2.5 rounded-xl bg-gradient-to-r from-violet-600 to-indigo-600 hover:from-violet-700 hover:to-indigo-700 text-white cursor-pointer transition shadow-2xs text-left disabled:opacity-50"
            title="AI Whisper tự nghe file Audio để viết Transcript + Timestamp và gọi AI Ollama dịch tiếng Việt + Giải thích bẫy"
          >
            <div className="w-7 h-7 rounded-lg bg-white/20 text-white flex items-center justify-center shrink-0">
              {busyMode === "ai" ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <Bot className="w-3.5 h-3.5" />}
            </div>
            <div className="min-w-0">
              <p className="text-[11px] font-bold truncate">
                5. AI Tự nghe &amp; Dịch
              </p>
              <p className="text-[10px] text-violet-100 truncate">
                {busyMode === "ai" ? "Đang xử lý..." : `Cho Câu ${safeCurrentIdx + 1}`}
              </p>
            </div>
          </button>
        </div>
      </div>

      {/* HỘP THOẠI DÁN NHANH VĂN BẢN / BẢNG EXCEL (CÁCH 3) */}
      {showQuickPasteBox && (
        <div className="rounded-xl bg-white border border-sky-200 p-3 space-y-2 animate-in fade-in duration-150">
          <div className="flex items-center justify-between">
            <span className="text-xs font-bold text-slate-800">
              📋 Dán nhanh danh sách câu hỏi từ Word / PDF hoặc Bảng Excel (Ctrl + V)
            </span>
            <button
              type="button"
              onClick={() => setShowQuickPasteBox(false)}
              className="text-[11px] text-slate-400 hover:text-slate-700 font-semibold cursor-pointer"
            >
              Đóng
            </button>
          </div>
          <textarea
            rows={4}
            value={quickPasteText}
            onChange={(e) => setQuickPasteText(e.target.value)}
            placeholder={
              isDictation
                ? "Cách 1 (Copy từ Excel): Cột 1 = Transcript tiếng Anh | Cột 2 = Dịch tiếng Việt\nCách 2 (Copy từ Word): Mỗi câu cách nhau 1 dòng trống hoặc bắt đầu bằng 'Câu 1:', '1.'"
                : "Cách 1 (Copy các dòng từ bảng Excel): Câu hỏi | Đáp án A | Đáp án B | Đáp án C | Đáp án D | Đáp án đúng (A/B/C/D) | Dịch/Giải thích\nCách 2 (Copy từ Word):1. What is the conversation about?\n(A) ...\n(B) ...\n(C) ...\n(D) ...\nAnswer: B"
            }
            className="w-full px-3 py-2 rounded-xl border border-slate-200 text-xs font-mono bg-slate-50 focus:bg-white focus:outline-hidden focus:border-sky-500 resize-none"
          />
          <div className="flex justify-end gap-2">
            <button
              type="button"
              onClick={() => setShowQuickPasteBox(false)}
              className="px-3 py-1.5 rounded-lg bg-slate-100 hover:bg-slate-200 text-slate-700 text-xs font-semibold cursor-pointer"
            >
              Hủy
            </button>
            <button
              type="button"
              onClick={handleApplyQuickPaste}
              className="px-3.5 py-1.5 rounded-lg bg-sky-600 hover:bg-sky-700 text-white text-xs font-bold cursor-pointer"
            >
              ⚡ Tách câu hỏi tự động
            </button>
          </div>
        </div>
      )}

      {busyMode === "ai" && aiProgressText && (
        <div className="px-3 py-2 rounded-xl text-[11px] font-semibold bg-violet-50 text-violet-900 border border-violet-200 flex items-center gap-2">
          <Loader2 className="w-3.5 h-3.5 animate-spin text-violet-600 shrink-0" />
          <span>{aiProgressText}</span>
        </div>
      )}

      {statusMessage && (
        <div
          className={`px-3 py-2 rounded-xl text-[11px] font-semibold border ${
            statusMessage.type === "ok"
              ? "bg-emerald-50 text-emerald-800 border-emerald-200"
              : "bg-rose-50 text-rose-800 border-rose-200"
          }`}
        >
          {statusMessage.type === "ok" ? "✅ " : "⚠️ "}
          {statusMessage.text}
        </div>
      )}
    </div>
  );
};

// --- 1. MODAL GIỎ TỪ VỰNG ---
interface VocabBagModalProps {
  vocabBagModalData: {
    title: string;
    items: { word: string; ipa: string; meaning: string; example?: string }[];
  } | null;
  setVocabBagModalData: (data: null) => void;
  savedVocabBag: string[];
  handleToggleSaveWord: (word: string) => void;
}

export const VocabBagModal: React.FC<VocabBagModalProps> = ({
  vocabBagModalData,
  setVocabBagModalData,
  savedVocabBag,
  handleToggleSaveWord,
}) => {
  if (!vocabBagModalData) return null;

  return (
    <div className="fixed inset-0 z-50 bg-slate-900/60 backdrop-blur-xs flex items-center justify-center p-4">
      <div className="bg-white rounded-3xl max-w-lg w-full max-h-[85vh] flex flex-col p-6 shadow-2xl border border-slate-200 space-y-4 animate-in fade-in duration-150">
        <div className="flex items-center justify-between pb-3 border-b border-slate-200">
          <div className="flex items-center gap-2.5">
            <div className="w-9 h-9 rounded-xl bg-blue-100 text-blue-600 flex items-center justify-center">
              <ShoppingBag className="w-5 h-5" />
            </div>
            <div>
              <h3 className="font-bold text-base text-slate-900">{vocabBagModalData.title}</h3>
              <p className="text-[11px] text-slate-500">Từ vựng trọng điểm cần ghi nhớ</p>
            </div>
          </div>
          <button
            type="button"
            onClick={() => setVocabBagModalData(null)}
            className="w-8 h-8 rounded-lg bg-slate-100 hover:bg-slate-200 text-slate-600 flex items-center justify-center cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="flex-1 overflow-y-auto custom-scrollbar space-y-3 pr-2">
          {vocabBagModalData.items.length === 0 ? (
            <p className="text-xs text-slate-400 text-center py-6">Chưa có từ vựng nào trong danh mục này.</p>
          ) : (
            vocabBagModalData.items.map((it, idx) => {
              const isSaved = savedVocabBag.includes(it.word);

              return (
                <div
                  key={idx}
                  className="bg-slate-50 rounded-2xl p-3.5 border border-slate-200/90 flex items-start justify-between gap-3"
                >
                  <div>
                    <div className="flex items-center gap-2">
                      <span className="font-bold text-xs text-slate-900">{it.word}</span>
                      <span className="text-[11px] font-mono text-blue-600 font-semibold">{it.ipa}</span>
                    </div>
                    <p className="text-xs text-slate-600 mt-1">{it.meaning}</p>
                    {it.example && (
                      <p className="text-[11px] text-slate-500 italic mt-0.5">&quot;{it.example}&quot;</p>
                    )}
                  </div>

                  <button
                    type="button"
                    onClick={() => handleToggleSaveWord(it.word)}
                    className={`p-1.5 rounded-lg border transition cursor-pointer shrink-0 ${
                      isSaved
                        ? "bg-amber-100 text-amber-700 border-amber-300"
                        : "bg-white text-slate-400 border-slate-200 hover:text-blue-600"
                    }`}
                  >
                    <Bookmark className={`w-3.5 h-3.5 ${isSaved ? "fill-amber-600" : ""}`} />
                  </button>
                </div>
              );
            })
          )}
        </div>

        <button
          type="button"
          onClick={() => setVocabBagModalData(null)}
          className="w-full py-2.5 rounded-xl bg-slate-900 text-white font-bold text-xs hover:bg-slate-800 transition cursor-pointer"
        >
          Đóng
        </button>
      </div>
    </div>
  );
};

// --- 2. MODAL LÝ THUYẾT & MẸO ---
interface TheoryModalProps {
  theoryModalData: {
    title: string;
    summary: string;
    rules: string[];
  } | null;
  setTheoryModalData: (data: null) => void;
}

export const TheoryModal: React.FC<TheoryModalProps> = ({ theoryModalData, setTheoryModalData }) => {
  if (!theoryModalData) return null;

  return (
    <div className="fixed inset-0 z-50 bg-slate-900/60 backdrop-blur-xs flex items-center justify-center p-4">
      <div className="bg-white rounded-3xl max-w-lg w-full max-h-[85vh] flex flex-col p-6 shadow-2xl border border-slate-200 space-y-4 animate-in fade-in duration-150">
        <div className="flex items-center justify-between pb-3 border-b border-slate-200">
          <div className="flex items-center gap-2.5">
            <div className="w-9 h-9 rounded-xl bg-blue-100 text-blue-600 flex items-center justify-center">
              <FileText className="w-5 h-5" />
            </div>
            <div>
              <h3 className="font-bold text-base text-slate-900">{theoryModalData.title}</h3>
              <p className="text-[11px] text-slate-500">Mẹo tránh bẫy và quy tắc làm bài</p>
            </div>
          </div>
          <button
            type="button"
            onClick={() => setTheoryModalData(null)}
            className="w-8 h-8 rounded-lg bg-slate-100 hover:bg-slate-200 text-slate-600 flex items-center justify-center cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="flex-1 overflow-y-auto custom-scrollbar space-y-3.5 text-xs pr-2">
          <div className="bg-blue-50 border border-blue-200 rounded-xl p-3.5 text-blue-900 leading-relaxed">
            <p className="font-bold mb-1">Tóm tắt kỹ năng:</p>
            <p>{theoryModalData.summary}</p>
          </div>

          <div className="space-y-2">
            <p className="font-bold text-slate-800 uppercase tracking-wider text-[11px]">
              Quy tắc & Bẫy thường gặp:
            </p>
            <ul className="space-y-1.5 list-disc pl-4 text-slate-600 leading-relaxed">
              {theoryModalData.rules.map((rule, idx) => (
                <li key={idx}>{rule}</li>
              ))}
            </ul>
          </div>
        </div>

        <button
          type="button"
          onClick={() => setTheoryModalData(null)}
          className="w-full py-2.5 rounded-xl bg-slate-900 text-white font-bold text-xs hover:bg-slate-800 transition cursor-pointer"
        >
          Đã hiểu
        </button>
      </div>
    </div>
  );
};

// --- 3. MODAL XÓA TIẾN ĐỘ ---
interface DeleteProgressModalProps {
  deleteConfirmTarget: {
    type: "dictation" | "level";
    id: string;
    title: string;
  } | null;
  setDeleteConfirmTarget: (target: null) => void;
  handleConfirmDeleteProgress: () => void;
}

export const DeleteProgressModal: React.FC<DeleteProgressModalProps> = ({
  deleteConfirmTarget,
  setDeleteConfirmTarget,
  handleConfirmDeleteProgress,
}) => {
  if (!deleteConfirmTarget) return null;

  return (
    <div className="fixed inset-0 z-50 bg-slate-900/60 backdrop-blur-xs flex items-center justify-center p-4">
      <div className="bg-white rounded-3xl max-w-md w-full p-6 shadow-2xl border border-slate-200 space-y-4 animate-in fade-in duration-150">
        <div className="w-12 h-12 rounded-2xl bg-rose-100 text-rose-600 flex items-center justify-center mx-auto">
          <Trash2 className="w-6 h-6" />
        </div>

        <div className="text-center space-y-2">
          <h3 className="text-lg font-bold text-slate-900">
            Xóa tiến độ {deleteConfirmTarget.title}?
          </h3>
          <p className="text-xs text-slate-600 leading-relaxed">
            Thao tác này sẽ đặt lại toàn bộ số câu đã làm, số câu đúng/sai về trạng thái &quot;Chưa luyện tập&quot;.
          </p>
        </div>

        <div className="flex items-center gap-3">
          <button
            type="button"
            onClick={() => setDeleteConfirmTarget(null)}
            className="flex-1 py-2.5 rounded-xl border border-slate-200 text-slate-700 text-xs font-semibold hover:bg-slate-50 transition cursor-pointer"
          >
            Hủy bỏ
          </button>
          <button
            type="button"
            onClick={handleConfirmDeleteProgress}
            className="flex-1 py-2.5 rounded-xl bg-rose-600 hover:bg-rose-700 text-white text-xs font-bold transition shadow-sm cursor-pointer"
          >
            Xác nhận xóa
          </button>
        </div>
      </div>
    </div>
  );
};

// --- 4. MODAL CÂU CẦN LUYỆN LẠI ---
interface ReviewQuestionsModalProps {
  showReviewQuestionsModal: boolean;
  setShowReviewQuestionsModal: (show: boolean) => void;
  flaggedReviewIds: number[];
  questions: DictationQuestion[];
  handleToggleFlagReview: (qId: number) => void;
}

export const ReviewQuestionsModal: React.FC<ReviewQuestionsModalProps> = ({
  showReviewQuestionsModal,
  setShowReviewQuestionsModal,
  flaggedReviewIds,
  questions,
  handleToggleFlagReview,
}) => {
  if (!showReviewQuestionsModal) return null;
  const flaggedQuestions = questions.filter((question) => flaggedReviewIds.includes(question.id));

  return (
    <div className="fixed inset-0 z-50 bg-slate-900/60 backdrop-blur-xs flex items-center justify-center p-4">
      <div className="bg-white rounded-3xl max-w-xl w-full max-h-[85vh] flex flex-col p-6 shadow-2xl border border-slate-200 space-y-4 animate-in fade-in duration-150">
        <div className="flex items-center justify-between pb-3 border-b border-slate-200">
          <div className="flex items-center gap-2.5">
            <div className="w-9 h-9 rounded-xl bg-amber-100 text-amber-700 flex items-center justify-center">
              <Bookmark className="w-5 h-5 fill-amber-600 text-amber-600" />
            </div>
            <div>
              <h3 className="font-bold text-base text-slate-900">Danh sách câu cần luyện lại</h3>
              <p className="text-[11px] text-slate-500">Các câu hỏi bạn đã đánh dấu để ôn tập thêm</p>
            </div>
          </div>
          <button
            type="button"
            onClick={() => setShowReviewQuestionsModal(false)}
            className="w-8 h-8 rounded-lg bg-slate-100 hover:bg-slate-200 text-slate-600 flex items-center justify-center cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="flex-1 overflow-y-auto custom-scrollbar space-y-3 pr-2">
          {flaggedQuestions.length === 0 ? (
            <p className="text-xs text-slate-400 text-center py-6">
              Hiện không có câu hỏi thực tế nào được đánh dấu cần luyện lại.
            </p>
          ) : (
            flaggedQuestions.map((q) => (
              <div key={q.id} className="bg-slate-50 rounded-2xl p-4 border border-slate-200/90 space-y-2">
                <div className="flex items-center justify-between">
                  <span className="font-bold text-xs text-blue-700 bg-blue-100 px-2.5 py-0.5 rounded-full">
                    {q.part} • Câu {q.id}
                  </span>
                  <button
                    type="button"
                    onClick={() => handleToggleFlagReview(q.id)}
                    className="text-xs text-rose-500 hover:underline font-semibold"
                  >
                    Bỏ đánh dấu
                  </button>
                </div>

                <p className="text-sm font-semibold text-slate-900 leading-relaxed">{q.fullTranscript}</p>
                <p className="text-sm text-slate-600 italic leading-relaxed">{q.vietnameseTranslation}</p>
              </div>
            ))
          )}
        </div>

        <button
          type="button"
          onClick={() => setShowReviewQuestionsModal(false)}
          className="w-full py-2.5 rounded-xl bg-slate-900 text-white font-bold text-xs hover:bg-slate-800 transition cursor-pointer"
        >
          Đóng
        </button>
      </div>
    </div>
  );
};

// --- 5. MODAL THÊM / SỬA BÀI NGHE CHÉP ---
interface DictationFormModalProps {
  showDictationModal: boolean;
  setShowDictationModal: (show: boolean) => void;
  editingDictationCard: DictationCardData | null;
  dictationFormTitle: string;
  setDictationFormTitle: (val: string) => void;
  dictationFormAudioUrl: string;
  setDictationFormAudioUrl: (val: string) => void;
  dictationFormTranscript: string;
  setDictationFormTranscript: (val: string) => void;
  dictationFormTranslation: string;
  setDictationFormTranslation: (val: string) => void;
  dictationFormTestNum: number;
  setDictationFormTestNum: (val: number) => void;
  dictationFormPart: "ALL" | "Part 1" | "Part 2" | "Part 3" | "Part 4";
  setDictationFormPart: (val: "ALL" | "Part 1" | "Part 2" | "Part 3" | "Part 4") => void;
  dictationFormYear: string;
  setDictationFormYear: (val: string) => void;
  dictationFormQuestions: number;
  setDictationFormQuestions: (val: number) => void;
  dictationFormContentStatus: "DRAFT" | "PUBLISHED";
  setDictationFormContentStatus: (val: "DRAFT" | "PUBLISHED") => void;
  dictationQuestionsList: DictationQuestion[];
  setDictationQuestionsList: React.Dispatch<React.SetStateAction<DictationQuestion[]>>;
  handleSaveDictation: (e: React.FormEvent, statusOverride?: "DRAFT" | "PUBLISHED") => void;
}

export const DictationFormModal: React.FC<DictationFormModalProps> = ({
  showDictationModal,
  setShowDictationModal,
  editingDictationCard,
  dictationFormTitle,
  setDictationFormTitle,
  dictationFormTestNum,
  setDictationFormTestNum,
  dictationFormPart,
  setDictationFormPart,
  dictationFormYear,
  setDictationFormYear,
  setDictationFormQuestions,
  dictationFormContentStatus,
  setDictationFormContentStatus,
  dictationQuestionsList,
  setDictationQuestionsList,
  handleSaveDictation,
}) => {
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [activeIdx, setActiveIdx] = useState(0);
  const [uploadingField, setUploadingField] = useState<"audio" | "image" | null>(null);
  const [customSourceMode, setCustomSourceMode] = useState(false);

  if (!showDictationModal) return null;

  const isPresetSource = LISTENING_SOURCE_PRESETS.some((p) => p.value === dictationFormYear);
  const showCustomSourceInput = customSourceMode || (!isPresetSource && Boolean(dictationFormYear));

  const safeIdx = Math.min(activeIdx, Math.max(0, dictationQuestionsList.length - 1));
  const defaultNewQPart: DictationQuestion["part"] =
    dictationFormPart === "ALL" ? inferToeicPartByQuestionNumber(safeIdx + 1) : dictationFormPart;
  const currentQ: DictationQuestion = dictationQuestionsList[safeIdx] || {
    id: 1,
    part: defaultNewQPart,
    audioUrl: "",
    fullTranscript: "",
    vietnameseTranslation: "",
    explanation: "",
  };
  const currentQPart: DictationQuestion["part"] =
    dictationFormPart === "ALL"
      ? currentQ.part || inferToeicPartByQuestionNumber(safeIdx + 1)
      : dictationFormPart;
  const hasMultiplePartsInList = new Set(dictationQuestionsList.map((q) => q.part)).size > 1;
  const isMultiPartMode = dictationFormPart === "ALL" || hasMultiplePartsInList;

  const updateCurrentQuestion = (patch: Partial<DictationQuestion>) => {
    setDictationQuestionsList((prev) => {
      if (prev.length === 0) {
        return [{ id: 1, part: defaultNewQPart, audioUrl: "", fullTranscript: "", vietnameseTranslation: "", explanation: "", ...patch }];
      }
      return prev.map((item, idx) => (idx === safeIdx ? { ...item, ...patch } : item));
    });
  };

  const handleAddQuestion = () => {
    const nextIdx1Based = dictationQuestionsList.length + 1;
    const nextPart: DictationQuestion["part"] =
      dictationFormPart === "ALL" ? inferToeicPartByQuestionNumber(nextIdx1Based) : dictationFormPart;
    const nextList: DictationQuestion[] = [
      ...dictationQuestionsList,
      {
        id: nextIdx1Based,
        part: nextPart,
        audioUrl: currentQ.audioUrl || "",
        fullTranscript: "",
        vietnameseTranslation: "",
        explanation: "",
      },
    ];
    setDictationQuestionsList(nextList);
    setDictationFormQuestions(nextList.length);
    setActiveIdx(nextList.length - 1);
  };

  const handleDuplicateQuestion = () => {
    const cloned: DictationQuestion = {
      ...currentQ,
      id: dictationQuestionsList.length + 1,
    };
    const nextList = [...dictationQuestionsList];
    nextList.splice(safeIdx + 1, 0, cloned);
    const reindexed = nextList.map((q, idx) => ({ ...q, id: idx + 1 }));
    setDictationQuestionsList(reindexed);
    setDictationFormQuestions(reindexed.length);
    setActiveIdx(safeIdx + 1);
  };

  const handleRemoveQuestion = (idxToRemove: number) => {
    if (dictationQuestionsList.length <= 1) return;
    const nextList = dictationQuestionsList
      .filter((_, idx) => idx !== idxToRemove)
      .map((q, idx) => ({ ...q, id: idx + 1 }));
    setDictationQuestionsList(nextList);
    setDictationFormQuestions(nextList.length);
    setActiveIdx(Math.max(0, Math.min(safeIdx, nextList.length - 1)));
  };

  const handleFileUpload = async (file: File | undefined, kind: "audio" | "image") => {
    if (!file) return;
    setUploadingField(kind);
    setErrorMsg(null);
    try {
      const uploaded = await uploadListeningMediaFile(file);
      if (kind === "audio") {
        updateCurrentQuestion({ audioUrl: uploaded.url });
      } else {
        updateCurrentQuestion({ imageUrl: uploaded.url });
      }
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : "Tải tệp lên thất bại.");
    } finally {
      setUploadingField(null);
    }
  };

  const triggerSubmitWithStatus = (e: React.FormEvent, targetStatus: "DRAFT" | "PUBLISHED") => {
    e.preventDefault();
    setDictationFormContentStatus(targetStatus);
    if (!dictationFormTitle.trim()) {
      setErrorMsg("Vui lòng nhập tiêu đề bài nghe chép chính tả.");
      return;
    }
    if (targetStatus === "PUBLISHED") {
      const invalidIdx = dictationQuestionsList.findIndex(
        (q) => !q.audioUrl?.trim() || !q.fullTranscript?.trim()
      );
      if (invalidIdx !== -1) {
        setActiveIdx(invalidIdx);
        setErrorMsg(`Để xuất bản, câu số ${invalidIdx + 1} cần có đủ Audio URL và Transcript tiếng Anh (hoặc chọn "Lưu bản nháp").`);
        return;
      }
    }
    setErrorMsg(null);
    handleSaveDictation(e, targetStatus);
  };

  return (
    <div className="fixed inset-0 z-50 bg-slate-900/60 backdrop-blur-xs flex items-center justify-center p-4">
      <div className="bg-white rounded-3xl max-w-2xl w-full p-6 sm:p-7 shadow-2xl border border-slate-200 space-y-4 animate-in zoom-in-95 duration-150 max-h-[92vh] overflow-y-auto custom-scrollbar">
        <div className="flex items-center justify-between pb-3 border-b border-slate-100">
          <div>
            <span className="text-xs font-bold text-blue-600 uppercase tracking-wider">
              Listening Studio • Luyện nghe &amp; Chép chính tả
            </span>
            <h3 className="text-lg font-bold text-slate-900 mt-0.5">
              {editingDictationCard ? "Chỉnh sửa bài luyện nghe TOEIC" : "Tạo bài luyện nghe TOEIC mới"}
            </h3>
          </div>
          <button
            type="button"
            onClick={() => setShowDictationModal(false)}
            className="w-8 h-8 rounded-full bg-slate-100 hover:bg-slate-200 text-slate-500 flex items-center justify-center transition cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <form onSubmit={(e) => triggerSubmitWithStatus(e, dictationFormContentStatus)} className="space-y-3.5 text-xs font-medium">
          <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
            <div className="sm:col-span-2">
              <label className="block text-slate-700 font-bold mb-1">
                Tiêu đề bài nghe <span className="text-red-500">*</span>
              </label>
              <input
                type="text"
                placeholder="Ví dụ: Test 1 - Part 1: Bối cảnh văn phòng hoặc Hacker Test 2"
                value={dictationFormTitle}
                onChange={(e) => {
                  setDictationFormTitle(e.target.value);
                  if (errorMsg) setErrorMsg(null);
                }}
                className="w-full px-3.5 py-2.5 rounded-xl border border-slate-200 text-xs font-medium focus:outline-hidden focus:border-blue-500 bg-white"
              />
            </div>
            <div>
              <label className="block text-slate-700 font-bold mb-1">Trạng thái hiển thị</label>
              <select
                value={dictationFormContentStatus}
                onChange={(e) => setDictationFormContentStatus(e.target.value as "DRAFT" | "PUBLISHED")}
                className={`w-full px-3 py-2.5 rounded-xl border text-xs font-bold focus:outline-hidden ${
                  dictationFormContentStatus === "PUBLISHED"
                    ? "border-emerald-300 bg-emerald-50 text-emerald-800"
                    : "border-amber-300 bg-amber-50 text-amber-800"
                }`}
              >
                <option value="PUBLISHED">🟢 Đã xuất bản</option>
                <option value="DRAFT">🟡 Bản nháp (Ẩn)</option>
              </select>
            </div>
          </div>

          <div className="grid grid-cols-2 sm:grid-cols-4 gap-2.5">
            <div>
              <label className="block text-slate-700 font-bold mb-1" title="Nhập 0 nếu là bài nghe bổ trợ theo chủ đề không gắn Test số">
                Test số <span className="text-[10px] font-normal text-slate-400">(0 = chủ đề)</span>
              </label>
              <input
                type="number"
                min={0}
                max={999}
                value={dictationFormTestNum}
                onChange={(e) => setDictationFormTestNum(Math.max(0, Number(e.target.value) || 0))}
                className="w-full px-2.5 py-2 rounded-xl border border-slate-200 text-xs font-medium focus:outline-hidden focus:border-blue-500 bg-white"
              />
            </div>
            <div>
              <label className="block text-slate-700 font-bold mb-1">Phần thi</label>
              <select
                value={dictationFormPart}
                onChange={(e) => {
                  const nextVal = e.target.value as "ALL" | "Part 1" | "Part 2" | "Part 3" | "Part 4";
                  setDictationFormPart(nextVal);
                  if (nextVal === "ALL") {
                    setDictationQuestionsList((prev) =>
                      prev.map((q, idx) => ({
                        ...q,
                        part: q.part || inferToeicPartByQuestionNumber(idx + 1),
                      }))
                    );
                  } else {
                    setDictationQuestionsList((prev) => prev.map((q) => ({ ...q, part: nextVal })));
                  }
                }}
                className="w-full px-2.5 py-2 rounded-xl border border-slate-200 text-xs font-medium focus:outline-hidden focus:border-blue-500 bg-white"
              >
                {!editingDictationCard && (
                  <option value="ALL">📚 Cả đề (Part 1–4 · Tự tách)</option>
                )}
                <option value="Part 1">Part 1 (Tranh)</option>
                <option value="Part 2">Part 2 (Hỏi đáp)</option>
                <option value="Part 3">Part 3 (Hội thoại)</option>
                <option value="Part 4">Part 4 (Bài nói)</option>
              </select>
            </div>
            <div>
              <label className="block text-slate-700 font-bold mb-1">Nguồn / Bộ đề</label>
              <select
                value={showCustomSourceInput ? "__custom__" : dictationFormYear}
                onChange={(e) => {
                  const val = e.target.value;
                  if (val === "__custom__") {
                    setCustomSourceMode(true);
                    if (isPresetSource) setDictationFormYear("");
                  } else {
                    setCustomSourceMode(false);
                    setDictationFormYear(val);
                  }
                }}
                className="w-full px-2.5 py-2 rounded-xl border border-slate-200 text-xs font-medium focus:outline-hidden focus:border-blue-500 bg-white"
              >
                {LISTENING_SOURCE_PRESETS.map((src) => (
                  <option key={src.value} value={src.value}>
                    {src.label}
                  </option>
                ))}
                <option value="__custom__">✏️ Nhập nguồn khác...</option>
              </select>
            </div>
            <div>
              <label className="block text-slate-700 font-bold mb-1">Tổng số câu</label>
              <input
                type="number"
                readOnly
                value={dictationQuestionsList.length}
                className="w-full px-2.5 py-2 rounded-xl border border-slate-200 text-xs font-bold text-blue-700 bg-slate-50"
              />
            </div>
          </div>

          {showCustomSourceInput && (
            <div>
              <label className="block text-slate-700 font-bold mb-1">
                Tên nguồn / bộ đề tự nhập (VD: ETS 2025, New Economy, Giao tiếp công sở...)
              </label>
              <input
                type="text"
                placeholder="Nhập tên bộ đề hoặc chủ đề..."
                value={dictationFormYear}
                onChange={(e) => setDictationFormYear(e.target.value)}
                className="w-full px-3.5 py-2 rounded-xl border border-blue-300 text-xs font-medium focus:outline-hidden focus:border-blue-500 bg-blue-50/30"
              />
            </div>
          )}

          {/* TRỢ LÝ MEDIA THÔNG MINH CHO BÀI LUYỆN NGHE */}
          <SmartListeningMediaAssistant
            part={dictationFormPart}
            defaultFolderSlug=""
            questionsList={dictationQuestionsList}
            setQuestionsList={setDictationQuestionsList}
            onTotalQuestionsChange={setDictationFormQuestions}
            onAutoDetectMultiPart={() => {
              if (!editingDictationCard) setDictationFormPart("ALL");
            }}
            isDictation={true}
            activeIdx={safeIdx}
          />

          {isMultiPartMode && !editingDictationCard && (
            <div className="rounded-xl border border-indigo-200 bg-indigo-50/70 px-3.5 py-2.5 flex flex-wrap items-center justify-between gap-2 text-xs">
              <div className="text-indigo-900 font-medium">
                <span className="font-bold">📚 Chế độ Cả đề (Tự động tách từng Part khi Lưu): </span>
                {(["Part 1", "Part 2", "Part 3", "Part 4"] as const)
                  .map((p) => {
                    const cnt = dictationQuestionsList.filter(
                      (q, i) => (q.part || inferToeicPartByQuestionNumber(i + 1)) === p
                    ).length;
                    return `${p}: ${cnt} câu`;
                  })
                  .join(" • ")}
              </div>
              <button
                type="button"
                onClick={() =>
                  setDictationQuestionsList((prev) =>
                    prev.map((q, idx) => ({ ...q, part: inferToeicPartByQuestionNumber(idx + 1) }))
                  )
                }
                className="px-2.5 py-1 rounded-lg bg-white hover:bg-indigo-100 text-indigo-700 border border-indigo-300 text-[11px] font-bold cursor-pointer transition"
                title="Gán tự động Câu 1–6: Part 1, Câu 7–31: Part 2, Câu 32–70: Part 3, Câu 71+: Part 4"
              >
                ⚡ Tự gán chuẩn 100 câu TOEIC (1–6 · 7–31 · 32–70 · 71+)
              </button>
            </div>
          )}

          {/* DANH SÁCH CÂU HỎI TRONG BÀI CHÉP CHÍNH TẢ */}
          <div className="rounded-2xl border border-slate-200 bg-slate-50 p-4 space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-2 pb-2 border-b border-slate-200">
              <div className="flex items-center gap-1.5 flex-wrap max-h-36 overflow-y-auto pr-1">
                {dictationQuestionsList.map((qItem, idx) => {
                  const isReady = Boolean(qItem.audioUrl?.trim() && qItem.fullTranscript?.trim());
                  const qShortPart = (
                    dictationFormPart === "ALL"
                      ? qItem.part || inferToeicPartByQuestionNumber(idx + 1)
                      : dictationFormPart
                  ).replace("Part ", "P");
                  return (
                    <button
                      key={idx}
                      type="button"
                      onClick={() => setActiveIdx(idx)}
                      className={`px-2.5 py-1 rounded-lg text-xs font-bold transition cursor-pointer inline-flex items-center gap-1 ${
                        idx === safeIdx
                          ? "bg-blue-600 text-white shadow-2xs"
                          : "bg-white border border-slate-200 text-slate-700 hover:bg-slate-100"
                      }`}
                    >
                      <span>Câu {idx + 1}</span>
                      {isMultiPartMode && (
                        <span
                          className={`text-[10px] px-1 rounded ${
                            idx === safeIdx ? "bg-blue-500 text-white" : "bg-slate-100 text-slate-500"
                          }`}
                        >
                          {qShortPart}
                        </span>
                      )}
                      {isReady && <CheckCircle2 className={`w-3 h-3 ${idx === safeIdx ? "text-emerald-200" : "text-emerald-600"}`} />}
                    </button>
                  );
                })}
                <button
                  type="button"
                  onClick={handleAddQuestion}
                  className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-bold transition cursor-pointer"
                >
                  <Plus className="w-3.5 h-3.5" />
                  <span>Thêm câu</span>
                </button>
                <button
                  type="button"
                  onClick={handleDuplicateQuestion}
                  className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-indigo-50 hover:bg-indigo-100 text-indigo-700 border border-indigo-200 text-xs font-bold transition cursor-pointer"
                  title="Nhân bản câu hiện tại"
                >
                  <Copy className="w-3.5 h-3.5" />
                  <span>Nhân bản</span>
                </button>
              </div>

              {dictationQuestionsList.length > 1 && (
                <div className="flex items-center gap-2">
                  {isMultiPartMode && (
                    <div className="inline-flex items-center gap-1 bg-white px-2 py-1 rounded-lg border border-slate-200">
                      <span className="text-[11px] font-semibold text-slate-500">Phần của Câu {safeIdx + 1}:</span>
                      <select
                        value={currentQPart}
                        onChange={(e) =>
                          updateCurrentQuestion({
                            part: e.target.value as DictationQuestion["part"],
                          })
                        }
                        className="text-xs font-bold text-blue-700 bg-transparent focus:outline-hidden cursor-pointer"
                      >
                        <option value="Part 1">Part 1</option>
                        <option value="Part 2">Part 2</option>
                        <option value="Part 3">Part 3</option>
                        <option value="Part 4">Part 4</option>
                      </select>
                    </div>
                  )}
                  <button
                    type="button"
                    onClick={() => handleRemoveQuestion(safeIdx)}
                    className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-rose-50 hover:bg-rose-100 text-rose-600 border border-rose-200 text-xs font-bold transition cursor-pointer"
                  >
                    <Trash2 className="w-3.5 h-3.5" />
                    <span>Xóa câu {safeIdx + 1}</span>
                  </button>
                </div>
              )}
            </div>

            <div className="space-y-1.5">
              <div className="flex items-center justify-between">
                <label className="block text-slate-700 font-bold">
                  Tệp âm thanh Audio MP3/WAV (Câu {safeIdx + 1}) <span className="text-red-500">*</span>
                </label>
                <label className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg bg-blue-50 hover:bg-blue-100 text-blue-700 border border-blue-200 text-[11px] font-bold cursor-pointer transition">
                  {uploadingField === "audio" ? (
                    <Loader2 className="w-3.5 h-3.5 animate-spin" />
                  ) : (
                    <Upload className="w-3.5 h-3.5" />
                  )}
                  <span>{uploadingField === "audio" ? "Đang tải lên..." : "Tải file Audio lên"}</span>
                  <input
                    type="file"
                    accept=".mp3,.wav,.ogg,.m4a,audio/*"
                    className="hidden"
                    disabled={uploadingField !== null}
                    onChange={(e) => {
                      const f = e.target.files?.[0];
                      void handleFileUpload(f, "audio");
                      e.target.value = "";
                    }}
                  />
                </label>
              </div>
              <input
                type="text"
                placeholder="/ets_2024_lc/test_1/audio/test1_q1.mp3 hoặc bấm 'Tải file Audio lên'"
                value={currentQ.audioUrl || ""}
                onChange={(e) => {
                  updateCurrentQuestion({ audioUrl: e.target.value });
                  if (errorMsg) setErrorMsg(null);
                }}
                className="w-full px-3.5 py-2.5 rounded-xl border border-slate-200 text-xs font-medium focus:outline-hidden focus:border-blue-500 bg-white"
              />
              {currentQ.audioUrl?.trim() && (
                <audio key={currentQ.audioUrl} controls src={currentQ.audioUrl} className="w-full h-8 mt-1" preload="metadata" />
              )}
            </div>

            <div className="space-y-1.5">
              <div className="flex items-center justify-between">
                <label className="block text-slate-700 font-bold">
                  Hình ảnh minh họa (Part 1 / Sơ đồ nếu có)
                </label>
                <label className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg bg-slate-100 hover:bg-slate-200 text-slate-700 border border-slate-200 text-[11px] font-bold cursor-pointer transition">
                  {uploadingField === "image" ? (
                    <Loader2 className="w-3.5 h-3.5 animate-spin" />
                  ) : (
                    <ImageIcon className="w-3.5 h-3.5" />
                  )}
                  <span>{uploadingField === "image" ? "Đang tải ảnh..." : "Tải ảnh lên"}</span>
                  <input
                    type="file"
                    accept=".png,.jpg,.jpeg,.webp,image/*"
                    className="hidden"
                    disabled={uploadingField !== null}
                    onChange={(e) => {
                      const f = e.target.files?.[0];
                      void handleFileUpload(f, "image");
                      e.target.value = "";
                    }}
                  />
                </label>
              </div>
              <input
                type="text"
                placeholder="/ets_2024_lc/test_1/images/test1_q1.png hoặc bấm 'Tải ảnh lên'"
                value={currentQ.imageUrl || ""}
                onChange={(e) => updateCurrentQuestion({ imageUrl: e.target.value })}
                className="w-full px-3.5 py-2 rounded-xl border border-slate-200 text-xs font-medium focus:outline-hidden focus:border-blue-500 bg-white"
              />
              {currentQ.imageUrl?.trim() && (
                <div className="pt-1">
                  <img
                    src={currentQ.imageUrl}
                    alt="Preview"
                    className="h-24 w-auto rounded-xl border border-slate-200 object-contain bg-white p-1"
                  />
                </div>
              )}
            </div>

            <div>
              <label className="block text-slate-700 font-bold mb-1">
                Đoạn Transcript Tiếng Anh (Câu {safeIdx + 1}) <span className="text-red-500">*</span>
              </label>
              <textarea
                rows={3}
                placeholder="Ví dụ: Some workers are setting up a conference room for the annual shareholders meeting."
                value={currentQ.fullTranscript || ""}
                onChange={(e) => {
                  updateCurrentQuestion({ fullTranscript: e.target.value });
                  if (errorMsg) setErrorMsg(null);
                }}
                className="w-full px-3.5 py-2.5 rounded-xl border border-slate-200 text-xs font-medium focus:outline-hidden focus:border-blue-500 bg-white resize-none"
              />
            </div>

            <div>
              <label className="block text-slate-700 font-bold mb-1">Bản dịch nghĩa Tiếng Việt (Câu {safeIdx + 1})</label>
              <textarea
                rows={2}
                placeholder="Ví dụ: Một số công nhân đang sắp xếp phòng hội thảo cho cuộc họp cổ đông thường niên."
                value={currentQ.vietnameseTranslation || ""}
                onChange={(e) => updateCurrentQuestion({ vietnameseTranslation: e.target.value })}
                className="w-full px-3.5 py-2.5 rounded-xl border border-slate-200 text-xs font-medium focus:outline-hidden focus:border-blue-500 bg-white resize-none"
              />
            </div>

            {/* ĐÁP ÁN TRẮC NGHIỆM A/B/C/D & ĐÁP ÁN ĐÚNG (CHO CHẾ ĐỘ CHỌN ĐÁP ÁN + CHÉP CHÍNH TẢ) */}
            <div className="rounded-xl border border-emerald-200/80 bg-white p-3.5 space-y-2.5">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div>
                  <span className="font-bold text-slate-800 text-xs">
                    ✅ Đáp án trắc nghiệm A / B / C / D (Tùy chọn cho chế độ chọn đáp án)
                  </span>
                  <p className="text-[11px] text-slate-500">
                    Nếu điền các phương án bên dưới, học viên sẽ vừa luyện chọn đáp án chuẩn TOEIC vừa luyện chép chính tả
                  </p>
                </div>
                <div className="flex items-center gap-1.5">
                  <span className="text-[11px] font-bold text-slate-600">Đáp án đúng:</span>
                  <select
                    value={currentQ.correctAnswer || "A"}
                    onChange={(e) =>
                      updateCurrentQuestion({
                        correctAnswer: e.target.value as DictationQuestion["correctAnswer"],
                      })
                    }
                    className="px-2.5 py-1 rounded-lg border border-emerald-300 bg-emerald-50 text-emerald-800 text-xs font-bold focus:outline-hidden"
                  >
                    {(currentQPart === "Part 2" ? ["A", "B", "C"] : ["A", "B", "C", "D"]).map((ans) => (
                      <option key={ans} value={ans}>{ans}</option>
                    ))}
                  </select>
                </div>
              </div>

              {(currentQPart === "Part 3" || currentQPart === "Part 4") && (
                <input
                  type="text"
                  placeholder="Câu dẫn câu hỏi (Part 3 / Part 4), VD: What is the conversation mainly about?"
                  value={currentQ.question || ""}
                  onChange={(e) => updateCurrentQuestion({ question: e.target.value })}
                  className="w-full px-3 py-1.5 rounded-lg border border-slate-200 bg-slate-50/70 text-xs"
                />
              )}

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                {((currentQPart === "Part 2" ? ["A", "B", "C"] : ["A", "B", "C", "D"]) as readonly ("A" | "B" | "C" | "D")[]).map((key) => (
                  <div key={key} className="space-y-1 bg-slate-50/70 p-2 rounded-xl border border-slate-200/80">
                    <div className="flex items-center justify-between">
                      <span className="text-[11px] font-bold text-slate-700">Phương án {key}</span>
                      {currentQ.correctAnswer === key && (
                        <span className="text-[10px] font-bold text-emerald-700 bg-emerald-100 px-1.5 py-0.5 rounded">
                          Đáp án đúng
                        </span>
                      )}
                    </div>
                    <input
                      type="text"
                      placeholder={`Nội dung tiếng Anh phương án ${key}...`}
                      value={currentQ.options?.[key] || ""}
                      onChange={(e) =>
                        updateCurrentQuestion({
                          options: { ...(currentQ.options || { A: "", B: "", C: "", D: "" }), [key]: e.target.value },
                        })
                      }
                      className="w-full px-2.5 py-1.5 rounded-lg border border-slate-200 bg-white text-xs"
                    />
                    <input
                      type="text"
                      placeholder={`Dịch nghĩa tiếng Việt phương án ${key} (tùy chọn)...`}
                      value={currentQ.optionTranslations?.[key] || ""}
                      onChange={(e) =>
                        updateCurrentQuestion({
                          optionTranslations: {
                            ...(currentQ.optionTranslations || { A: "", B: "", C: "", D: "" }),
                            [key]: e.target.value,
                          },
                        })
                      }
                      className="w-full px-2.5 py-1 rounded-lg border border-slate-200 bg-white text-[11px] text-slate-600"
                    />
                  </div>
                ))}
              </div>
            </div>

            {/* CHIA CÂU KÈM TIMESTAMP CHO DICTATION */}
            <div className="rounded-xl border border-blue-200/80 bg-white p-3.5 space-y-2.5">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div>
                  <span className="font-bold text-slate-800 text-xs">
                    ⏱ Chia câu kèm Timestamp ({(currentQ.segments || []).length} đoạn câu)
                  </span>
                  <p className="text-[11px] text-slate-500">
                    Tách đoạn nghe thành từng câu nhỏ kèm giây bắt đầu – kết thúc để học viên luyện chép theo từng câu
                  </p>
                </div>
                <div className="flex items-center gap-1.5">
                  <button
                    type="button"
                    onClick={() => {
                      const autoSegs = buildTranscriptSegmentsFromText(
                        currentQ.fullTranscript || "",
                        currentQ.vietnameseTranslation || ""
                      );
                      updateCurrentQuestion({ segments: autoSegs });
                    }}
                    className="px-2.5 py-1 rounded-lg bg-blue-50 hover:bg-blue-100 text-blue-700 border border-blue-200 text-[11px] font-bold cursor-pointer transition"
                  >
                    ⚡ Tự động chia câu &amp; Timestamp
                  </button>
                  <button
                    type="button"
                    onClick={() => {
                      const prevSegs = currentQ.segments || [];
                      const lastEnd = prevSegs.length > 0 ? prevSegs[prevSegs.length - 1].endTime : 0;
                      const nextSeg: TranscriptSegment = {
                        id: prevSegs.length + 1,
                        startTime: lastEnd,
                        endTime: Math.round((lastEnd + 3.0) * 10) / 10,
                        text: "",
                        translation: "",
                      };
                      updateCurrentQuestion({ segments: [...prevSegs, nextSeg] });
                    }}
                    className="px-2.5 py-1 rounded-lg bg-emerald-50 hover:bg-emerald-100 text-emerald-700 border border-emerald-200 text-[11px] font-bold cursor-pointer transition"
                  >
                    + Thêm đoạn
                  </button>
                </div>
              </div>

              {(currentQ.segments || []).length > 0 && (
                <div className="space-y-2 max-h-52 overflow-y-auto pr-1">
                  {(currentQ.segments || []).map((seg, sIdx) => (
                    <div
                      key={seg.id || sIdx}
                      className="p-2.5 rounded-xl bg-slate-50 border border-slate-200/90 space-y-1.5"
                    >
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <div className="flex items-center gap-2">
                          <span className="px-2 py-0.5 rounded bg-blue-600 text-white font-bold text-[10px]">
                            Đoạn {sIdx + 1}
                          </span>
                          <div className="flex items-center gap-1">
                            <span className="text-[11px] text-slate-500">Từ (s):</span>
                            <input
                              type="number"
                              step="0.1"
                              min="0"
                              value={seg.startTime}
                              onChange={(e) => {
                                const val = Number(e.target.value) || 0;
                                const next = (currentQ.segments || []).map((item, i) =>
                                  i === sIdx ? { ...item, startTime: val } : item
                                );
                                updateCurrentQuestion({ segments: next });
                              }}
                              className="w-16 px-2 py-1 rounded-lg border border-slate-200 bg-white text-xs font-mono"
                            />
                          </div>
                          <div className="flex items-center gap-1">
                            <span className="text-[11px] text-slate-500">Đến (s):</span>
                            <input
                              type="number"
                              step="0.1"
                              min="0"
                              value={seg.endTime}
                              onChange={(e) => {
                                const val = Number(e.target.value) || 0;
                                const next = (currentQ.segments || []).map((item, i) =>
                                  i === sIdx ? { ...item, endTime: val } : item
                                );
                                updateCurrentQuestion({ segments: next });
                              }}
                              className="w-16 px-2 py-1 rounded-lg border border-slate-200 bg-white text-xs font-mono"
                            />
                          </div>
                        </div>

                        <button
                          type="button"
                          onClick={() => {
                            const next = (currentQ.segments || [])
                              .filter((_, i) => i !== sIdx)
                              .map((item, i) => ({ ...item, id: i + 1 }));
                            updateCurrentQuestion({ segments: next });
                          }}
                          className="text-rose-500 hover:text-rose-700 text-[11px] font-bold cursor-pointer"
                        >
                          Xóa
                        </button>
                      </div>

                      <input
                        type="text"
                        placeholder="Câu tiếng Anh của đoạn này..."
                        value={seg.text}
                        onChange={(e) => {
                          const next = (currentQ.segments || []).map((item, i) =>
                            i === sIdx ? { ...item, text: e.target.value } : item
                          );
                          updateCurrentQuestion({ segments: next });
                        }}
                        className="w-full px-2.5 py-1.5 rounded-lg border border-slate-200 bg-white text-xs"
                      />
                      <input
                        type="text"
                        placeholder="Dịch nghĩa tiếng Việt của đoạn này (tùy chọn)..."
                        value={seg.translation || ""}
                        onChange={(e) => {
                          const next = (currentQ.segments || []).map((item, i) =>
                            i === sIdx ? { ...item, translation: e.target.value } : item
                          );
                          updateCurrentQuestion({ segments: next });
                        }}
                        className="w-full px-2.5 py-1 rounded-lg border border-slate-200 bg-white text-[11px] text-slate-600"
                      />
                    </div>
                  ))}
                </div>
              )}
            </div>
          </div>

          {errorMsg && (
            <div className="p-3 rounded-xl bg-red-50 border border-red-200 text-xs font-semibold text-red-700">
              ⚠️ {errorMsg}
            </div>
          )}

          <div className="flex flex-wrap items-center justify-between gap-2 pt-3 border-t border-slate-100">
            <span className="text-[11px] text-slate-500">
              Tổng cộng <strong>{dictationQuestionsList.length} câu</strong> trong bài luyện nghe này
            </span>
            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={() => setShowDictationModal(false)}
                className="px-4 py-2 rounded-xl bg-slate-100 hover:bg-slate-200 text-slate-700 text-xs font-semibold cursor-pointer"
              >
                Hủy
              </button>
              <button
                type="button"
                onClick={(e) => triggerSubmitWithStatus(e, "DRAFT")}
                className="px-4 py-2 rounded-xl bg-amber-100 hover:bg-amber-200 text-amber-900 border border-amber-300 text-xs font-bold cursor-pointer"
              >
                📝 Lưu bản nháp
              </button>
              <button
                type="button"
                onClick={(e) => triggerSubmitWithStatus(e, "PUBLISHED")}
                className="px-5 py-2 rounded-xl bg-blue-600 hover:bg-blue-700 text-white text-xs font-bold shadow-xs cursor-pointer"
              >
                🚀 {editingDictationCard ? "Lưu & Xuất bản" : "Tạo & Xuất bản"}
              </button>
            </div>
          </div>
        </form>
      </div>
    </div>
  );
};

// --- 6. MODAL XÁC NHẬN XÓA BÀI NGHE CHÉP ---
interface DeleteDictationModalProps {
  deleteDictationConfirm: DictationCardData | null;
  setDeleteDictationConfirm: (card: DictationCardData | null) => void;
  handleConfirmDeleteDictationCard: () => void;
}

export const DeleteDictationModal: React.FC<DeleteDictationModalProps> = ({
  deleteDictationConfirm,
  setDeleteDictationConfirm,
  handleConfirmDeleteDictationCard,
}) => {
  if (!deleteDictationConfirm) return null;

  return (
    <div className="fixed inset-0 z-50 bg-slate-900/60 backdrop-blur-xs flex items-center justify-center p-4">
      <div className="bg-white rounded-3xl max-w-sm w-full p-6 shadow-2xl border border-slate-200 space-y-4 animate-in zoom-in-95 duration-150">
        <div className="w-12 h-12 rounded-2xl bg-rose-50 text-rose-600 flex items-center justify-center mx-auto">
          <Trash2 className="w-6 h-6" />
        </div>
        <div className="text-center space-y-1">
          <h3 className="text-base font-bold text-slate-900">Xóa bài nghe chép?</h3>
          <p className="text-xs text-slate-500">
            Bạn có chắc chắn muốn xóa bài {deleteDictationConfirm.part} (Test {deleteDictationConfirm.testNumber}) năm {deleteDictationConfirm.year}? Dữ liệu sẽ không thể khôi phục.
          </p>
        </div>
        <div className="flex gap-2.5 pt-2">
          <button
            type="button"
            onClick={() => setDeleteDictationConfirm(null)}
            className="flex-1 py-2.5 rounded-xl bg-slate-100 hover:bg-slate-200 text-slate-700 text-xs font-semibold cursor-pointer"
          >
            Hủy
          </button>
          <button
            type="button"
            onClick={handleConfirmDeleteDictationCard}
            className="flex-1 py-2.5 rounded-xl bg-rose-600 hover:bg-rose-700 text-white text-xs font-bold shadow-xs cursor-pointer"
          >
            Xóa ngay
          </button>
        </div>
      </div>
    </div>
  );
};

// --- 7. MODAL THÊM / SỬA CHỦ ĐIỂM ---
const TARGET_LEVEL_PRESETS: { value: string; label: string }[] = [
  { value: "Level 1 (0–350)", label: "Level 1 · 0–350 (Nền tảng)" },
  { value: "Level 2 (350–550)", label: "Level 2 · 350–550 (Cơ bản)" },
  { value: "Level 3 (550–750)", label: "Level 3 · 550–750 (Trung cấp)" },
  { value: "Level 4 (750–900+)", label: "Level 4 · 750–900+ (Nâng cao)" },
];

const CATEGORY_TITLE_SUGGESTIONS: Record<"Part 1" | "Part 2" | "Part 3" | "Part 4", string[]> = {
  "Part 1": ["Tranh tả 1 người", "Tranh tả nhiều người", "Tranh tả vật & phong cảnh", "Tranh người & vật"],
  "Part 2": ["Câu hỏi Wh- (Who/When/Where)", "Câu hỏi Yes/No", "Câu hỏi lựa chọn (Or)", "Câu hỏi đuôi & gián tiếp"],
  "Part 3": ["Hội thoại công sở", "Dịch vụ & Mua sắm", "Hội thoại 3 người", "Hội thoại kèm bảng biểu"],
  "Part 4": ["Thông báo & Quảng cáo", "Tin nhắn thoại", "Hướng dẫn & Tham quan", "Bài nói kèm đồ họa"],
};

const CATEGORY_GROUP_LABELS: Record<"Part 1" | "Part 2" | "Part 3" | "Part 4", string> = {
  "Part 1": "🖼️ Theo dạng tranh",
  "Part 2": "❓ Theo dạng câu hỏi",
  "Part 3": "💬 Theo chủ đề hội thoại",
  "Part 4": "🎙️ Theo loại bài nói",
};

interface LevelFormModalProps {
  showLevelModal: boolean;
  setShowLevelModal: (show: boolean) => void;
  editingLevelCard: LevelCategoryCardData | null;
  levelFormPart: "Part 1" | "Part 2" | "Part 3" | "Part 4";
  setLevelFormPart: (part: "Part 1" | "Part 2" | "Part 3" | "Part 4") => void;
  levelFormType: "level" | "category";
  setLevelFormType: (type: "level" | "category") => void;
  levelFormTargetLevel: string;
  setLevelFormTargetLevel: (val: string) => void;
  levelFormTitle: string;
  setLevelFormTitle: (title: string) => void;
  levelFormQuestions: number;
  setLevelFormQuestions: (num: number) => void;
  levelFormTheory: string;
  setLevelFormTheory: (theory: string) => void;
  levelFormRules: string;
  setLevelFormRules: (rules: string) => void;
  levelFormContentStatus: "DRAFT" | "PUBLISHED";
  setLevelFormContentStatus: (status: "DRAFT" | "PUBLISHED") => void;
  levelFormQuestionsList: DictationQuestion[];
  setLevelFormQuestionsList: React.Dispatch<React.SetStateAction<DictationQuestion[]>>;
  handleSaveLevel: (e: React.FormEvent, statusOverride?: "DRAFT" | "PUBLISHED") => void;
}

export const LevelFormModal: React.FC<LevelFormModalProps> = ({
  showLevelModal,
  setShowLevelModal,
  editingLevelCard,
  levelFormPart,
  setLevelFormPart,
  levelFormType,
  setLevelFormType,
  levelFormTargetLevel,
  setLevelFormTargetLevel,
  levelFormTitle,
  setLevelFormTitle,
  setLevelFormQuestions,
  levelFormTheory,
  setLevelFormTheory,
  levelFormRules,
  setLevelFormRules,
  levelFormContentStatus,
  setLevelFormContentStatus,
  levelFormQuestionsList,
  setLevelFormQuestionsList,
  handleSaveLevel,
}) => {
  const [activeIdx, setActiveIdx] = useState(0);
  const [uploadingField, setUploadingField] = useState<"audio" | "image" | null>(null);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  if (!showLevelModal) return null;

  const safeIdx = Math.min(activeIdx, Math.max(0, levelFormQuestionsList.length - 1));
  const currentQ: DictationQuestion = levelFormQuestionsList[safeIdx] || {
    id: 1,
    part: levelFormPart,
    audioUrl: "",
    fullTranscript: "",
    vietnameseTranslation: "",
    options: { A: "", B: "", C: "", D: "" },
    optionTranslations: { A: "", B: "", C: "", D: "" },
    correctAnswer: "A",
    explanation: "",
    trapNote: "",
  };

  const updateCurrentQuestion = (patch: Partial<DictationQuestion>) => {
    setLevelFormQuestionsList((prev) => {
      if (prev.length === 0) {
        return [{
          id: 1,
          part: levelFormPart,
          audioUrl: "",
          fullTranscript: "",
          vietnameseTranslation: "",
          options: { A: "", B: "", C: "", D: "" },
          optionTranslations: { A: "", B: "", C: "", D: "" },
          correctAnswer: "A",
          explanation: "",
          trapNote: "",
          ...patch,
        }];
      }
      return prev.map((item, idx) => (idx === safeIdx ? { ...item, ...patch } : item));
    });
  };

  const handleAddQuestion = () => {
    const nextList: DictationQuestion[] = [
      ...levelFormQuestionsList,
      {
        id: levelFormQuestionsList.length + 1,
        part: levelFormPart,
        audioUrl: currentQ.audioUrl || "",
        fullTranscript: levelFormPart === "Part 3" || levelFormPart === "Part 4" ? currentQ.fullTranscript || "" : "",
        vietnameseTranslation: levelFormPart === "Part 3" || levelFormPart === "Part 4" ? currentQ.vietnameseTranslation || "" : "",
        question: "",
        options: { A: "", B: "", C: "", D: "" },
        optionTranslations: { A: "", B: "", C: "", D: "" },
        correctAnswer: "A",
        explanation: "",
        trapNote: "",
      },
    ];
    setLevelFormQuestionsList(nextList);
    setLevelFormQuestions(nextList.length);
    setActiveIdx(nextList.length - 1);
  };

  const handleAddGroupOfThree = () => {
    const sharedAudio = currentQ.audioUrl || "";
    const sharedTranscript = currentQ.fullTranscript || "";
    const sharedTranslation = currentQ.vietnameseTranslation || "";
    const baseId = levelFormQuestionsList.length;
    const newThree: DictationQuestion[] = [1, 2, 3].map((offset) => ({
      id: baseId + offset,
      part: levelFormPart,
      audioUrl: sharedAudio,
      fullTranscript: sharedTranscript,
      vietnameseTranslation: sharedTranslation,
      question: "",
      options: { A: "", B: "", C: "", D: "" },
      optionTranslations: { A: "", B: "", C: "", D: "" },
      correctAnswer: "A",
      explanation: "",
      trapNote: "",
    }));
    const nextList = [...levelFormQuestionsList, ...newThree];
    setLevelFormQuestionsList(nextList);
    setLevelFormQuestions(nextList.length);
    setActiveIdx(baseId);
  };

  const handleDuplicateQuestion = () => {
    const cloned: DictationQuestion = {
      ...currentQ,
      id: levelFormQuestionsList.length + 1,
      options: { ...(currentQ.options || { A: "", B: "", C: "", D: "" }) },
      optionTranslations: { ...(currentQ.optionTranslations || { A: "", B: "", C: "", D: "" }) },
    };
    const nextList = [...levelFormQuestionsList];
    nextList.splice(safeIdx + 1, 0, cloned);
    const reindexed = nextList.map((q, idx) => ({ ...q, id: idx + 1 }));
    setLevelFormQuestionsList(reindexed);
    setLevelFormQuestions(reindexed.length);
    setActiveIdx(safeIdx + 1);
  };

  const handleApplyAudioToGroupOfThree = () => {
    const groupStart = Math.floor(safeIdx / 3) * 3;
    setLevelFormQuestionsList((prev) =>
      prev.map((q, idx) =>
        idx >= groupStart && idx < groupStart + 3
          ? {
              ...q,
              audioUrl: currentQ.audioUrl,
              fullTranscript: currentQ.fullTranscript,
              vietnameseTranslation: currentQ.vietnameseTranslation,
            }
          : q
      )
    );
  };

  const handleRemoveQuestion = (idxToRemove: number) => {
    if (levelFormQuestionsList.length <= 1) return;
    const nextList = levelFormQuestionsList
      .filter((_, idx) => idx !== idxToRemove)
      .map((q, idx) => ({ ...q, id: idx + 1 }));
    setLevelFormQuestionsList(nextList);
    setLevelFormQuestions(nextList.length);
    setActiveIdx(Math.max(0, Math.min(safeIdx, nextList.length - 1)));
  };

  const handleFileUpload = async (file: File | undefined, kind: "audio" | "image") => {
    if (!file) return;
    setUploadingField(kind);
    setErrorMsg(null);
    try {
      const uploaded = await uploadListeningMediaFile(file);
      if (kind === "audio") {
        updateCurrentQuestion({ audioUrl: uploaded.url });
      } else {
        updateCurrentQuestion({ imageUrl: uploaded.url });
      }
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : "Tải tệp lên thất bại.");
    } finally {
      setUploadingField(null);
    }
  };

  const triggerSubmitWithStatus = (e: React.FormEvent, targetStatus: "DRAFT" | "PUBLISHED") => {
    e.preventDefault();
    setLevelFormContentStatus(targetStatus);
    if (!levelFormTitle.trim()) {
      setErrorMsg("Vui lòng nhập tiêu đề chủ điểm luyện nghe.");
      return;
    }
    if (targetStatus === "PUBLISHED") {
      const requiredKeys = levelFormPart === "Part 2" ? ["A", "B", "C"] : ["A", "B", "C", "D"];
      const invalidIdx = levelFormQuestionsList.findIndex((q) => {
        const opts = q.options || {};
        return !q.audioUrl?.trim() || !q.fullTranscript?.trim() || !requiredKeys.every((k) => opts[k]?.trim());
      });
      if (invalidIdx !== -1) {
        setActiveIdx(invalidIdx);
        setErrorMsg(`Để xuất bản, câu số ${invalidIdx + 1} cần có đủ Audio, Transcript và các đáp án ${requiredKeys.join(", ")} (hoặc bấm "Lưu bản nháp").`);
        return;
      }
    }
    setErrorMsg(null);
    handleSaveLevel(e, targetStatus);
  };

  return (
    <div className="fixed inset-0 z-50 bg-slate-900/60 backdrop-blur-xs flex items-center justify-center p-4">
      <div className="bg-white rounded-3xl max-w-2xl w-full p-6 shadow-2xl border border-slate-200 space-y-4 animate-in zoom-in-95 duration-150 max-h-[90vh] overflow-y-auto custom-scrollbar">
        <div className="flex items-center justify-between">
          <div>
            <span className="text-xs font-bold text-blue-600 uppercase tracking-wider">{levelFormPart}</span>
            <h3 className="text-lg font-bold text-slate-900">
              {editingLevelCard ? "Chỉnh sửa chủ điểm" : "Thêm chủ điểm luyện nghe mới"}
            </h3>
          </div>
          <button
            type="button"
            onClick={() => setShowLevelModal(false)}
            className="w-8 h-8 rounded-full bg-slate-100 hover:bg-slate-200 text-slate-500 flex items-center justify-center transition cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <form onSubmit={(e) => triggerSubmitWithStatus(e, levelFormContentStatus)} className="space-y-3.5">
          <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
            <div className="sm:col-span-2">
              <label className="block text-xs font-bold text-slate-700 mb-1">Tiêu đề chủ điểm *</label>
              <input
                type="text"
                required
                placeholder={
                  levelFormType === "level"
                    ? "Ví dụ: Level 1 – Làm quen câu đơn giản (0–350)"
                    : `Ví dụ: ${CATEGORY_TITLE_SUGGESTIONS[levelFormPart][0]}`
                }
                value={levelFormTitle}
                onChange={(e) => setLevelFormTitle(e.target.value)}
                className="w-full px-3.5 py-2.5 rounded-xl border border-slate-200 text-xs font-medium focus:outline-hidden focus:border-blue-500"
              />
            </div>
            <div>
              <label className="block text-xs font-bold text-slate-700 mb-1">Trạng thái hiển thị</label>
              <select
                value={levelFormContentStatus}
                onChange={(e) => setLevelFormContentStatus(e.target.value as "DRAFT" | "PUBLISHED")}
                className={`w-full px-3 py-2.5 rounded-xl border text-xs font-bold focus:outline-hidden ${
                  levelFormContentStatus === "PUBLISHED"
                    ? "border-emerald-300 bg-emerald-50 text-emerald-800"
                    : "border-amber-300 bg-amber-50 text-amber-800"
                }`}
              >
                <option value="PUBLISHED">🟢 Đã xuất bản</option>
                <option value="DRAFT">🟡 Bản nháp (Ẩn)</option>
              </select>
            </div>
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
            <div>
              <label className="block text-xs font-bold text-slate-700 mb-1">Phần thi</label>
              <select
                value={levelFormPart}
                onChange={(e) => setLevelFormPart(e.target.value as "Part 1" | "Part 2" | "Part 3" | "Part 4")}
                className="w-full px-3 py-2 rounded-xl border border-slate-200 text-xs font-medium focus:outline-hidden focus:border-blue-500 bg-white"
              >
                <option value="Part 1">Part 1</option>
                <option value="Part 2">Part 2</option>
                <option value="Part 3">Part 3</option>
                <option value="Part 4">Part 4</option>
              </select>
            </div>
            <div>
              <label className="block text-xs font-bold text-slate-700 mb-1">Nhóm phân loại</label>
              <select
                value={levelFormType}
                onChange={(e) => {
                  const nextType = e.target.value as "level" | "category";
                  setLevelFormType(nextType);
                  if (nextType === "level" && !levelFormTargetLevel.trim()) {
                    setLevelFormTargetLevel("Level 1 (0–350)");
                  }
                }}
                className="w-full px-3 py-2 rounded-xl border border-slate-200 text-xs font-semibold focus:outline-hidden focus:border-blue-500 bg-white"
              >
                <option value="level">📊 Theo 4 Cấp độ điểm</option>
                <option value="category">{CATEGORY_GROUP_LABELS[levelFormPart]}</option>
              </select>
            </div>
            <div>
              <label className="block text-xs font-bold text-slate-700 mb-1">Tổng số câu hỏi</label>
              <input
                type="number"
                readOnly
                value={levelFormQuestionsList.length}
                className="w-full px-3 py-2 rounded-xl border border-slate-200 text-xs font-bold text-blue-700 bg-slate-50"
              />
            </div>
          </div>

          {levelFormType === "level" ? (
            <div className="rounded-xl border border-blue-100 bg-blue-50/40 p-3 space-y-1.5">
              <label className="block text-xs font-bold text-slate-700">Cấp độ điểm mục tiêu</label>
              <select
                value={levelFormTargetLevel || "Level 1 (0–350)"}
                onChange={(e) => setLevelFormTargetLevel(e.target.value)}
                className="w-full px-3 py-2 rounded-xl border border-slate-200 text-xs font-semibold focus:outline-hidden focus:border-blue-500 bg-white"
              >
                {TARGET_LEVEL_PRESETS.map((preset) => (
                  <option key={preset.value} value={preset.value}>
                    {preset.label}
                  </option>
                ))}
                {levelFormTargetLevel &&
                  !TARGET_LEVEL_PRESETS.some((preset) => preset.value === levelFormTargetLevel) && (
                    <option value={levelFormTargetLevel}>{levelFormTargetLevel}</option>
                  )}
              </select>
            </div>
          ) : (
            <div className="rounded-xl border border-slate-200 bg-slate-50/80 p-3 space-y-2">
              <span className="block text-[11px] font-bold text-slate-600">
                Gợi ý nhanh dạng bài cho {levelFormPart} (bấm để điền vào Tiêu đề chủ điểm):
              </span>
              <div className="flex flex-wrap gap-1.5">
                {CATEGORY_TITLE_SUGGESTIONS[levelFormPart].map((suggestion) => (
                  <button
                    key={suggestion}
                    type="button"
                    onClick={() => setLevelFormTitle(suggestion)}
                    className={`px-2.5 py-1 rounded-full text-[11px] font-semibold border transition cursor-pointer ${
                      levelFormTitle === suggestion
                        ? "bg-blue-600 text-white border-blue-600"
                        : "bg-white text-slate-700 border-slate-200 hover:border-blue-300 hover:bg-blue-50"
                    }`}
                  >
                    {suggestion}
                  </button>
                ))}
              </div>
            </div>
          )}

          <div>
            <label className="block text-xs font-bold text-slate-700 mb-1">Lý thuyết kỹ năng / Tóm tắt</label>
            <textarea
              rows={2}
              placeholder="Mô tả kỹ năng cần thiết để xử lý dạng câu hỏi này..."
              value={levelFormTheory}
              onChange={(e) => setLevelFormTheory(e.target.value)}
              className="w-full px-3.5 py-2.5 rounded-xl border border-slate-200 text-xs font-medium focus:outline-hidden focus:border-blue-500 resize-none"
            />
          </div>

          <div>
            <label className="block text-xs font-bold text-slate-700 mb-1">Quy tắc / Mẹo làm bài (mỗi dòng 1 mẹo)</label>
            <textarea
              rows={2}
              placeholder="Bẫy từ vựng cần tránh...&#10;Cấu trúc thường gặp..."
              value={levelFormRules}
              onChange={(e) => setLevelFormRules(e.target.value)}
              className="w-full px-3.5 py-2.5 rounded-xl border border-slate-200 text-xs font-medium focus:outline-hidden focus:border-blue-500 resize-none"
            />
          </div>

          {/* TRỢ LÝ MEDIA THÔNG MINH CHO CHỦ ĐIỂM LUYỆN NGHE */}
          <SmartListeningMediaAssistant
            part={levelFormPart}
            questionsList={levelFormQuestionsList}
            setQuestionsList={setLevelFormQuestionsList}
            onTotalQuestionsChange={setLevelFormQuestions}
            isDictation={false}
            activeIdx={safeIdx}
          />

          <div className="space-y-3 rounded-2xl border border-slate-200 bg-slate-50 p-4">
            <div className="flex flex-wrap items-center justify-between gap-2 pb-2 border-b border-slate-200">
              <div className="flex items-center gap-1.5 flex-wrap">
                {levelFormQuestionsList.map((qItem, idx) => {
                  const reqKeys = levelFormPart === "Part 2" ? ["A", "B", "C"] : ["A", "B", "C", "D"];
                  const isReady = Boolean(
                    qItem.audioUrl?.trim() &&
                      qItem.fullTranscript?.trim() &&
                      reqKeys.every((k) => qItem.options?.[k]?.trim())
                  );
                  return (
                    <button
                      key={idx}
                      type="button"
                      onClick={() => setActiveIdx(idx)}
                      className={`px-2.5 py-1 rounded-lg text-xs font-bold transition cursor-pointer inline-flex items-center gap-1 ${
                        idx === safeIdx
                          ? "bg-blue-600 text-white shadow-2xs"
                          : "bg-white border border-slate-200 text-slate-700 hover:bg-slate-100"
                      }`}
                    >
                      <span>Câu {idx + 1}</span>
                      {isReady && <CheckCircle2 className={`w-3 h-3 ${idx === safeIdx ? "text-emerald-200" : "text-emerald-600"}`} />}
                    </button>
                  );
                })}
                <button
                  type="button"
                  onClick={handleAddQuestion}
                  className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-bold transition cursor-pointer"
                >
                  <Plus className="w-3.5 h-3.5" />
                  <span>Thêm câu</span>
                </button>
                {(levelFormPart === "Part 3" || levelFormPart === "Part 4") && (
                  <button
                    type="button"
                    onClick={handleAddGroupOfThree}
                    className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-blue-100 hover:bg-blue-200 text-blue-800 border border-blue-300 text-xs font-bold transition cursor-pointer"
                    title="Thêm nhanh nhóm 3 câu dùng chung Audio hội thoại/bài nói"
                  >
                    <Layers className="w-3.5 h-3.5" />
                    <span>+ Cụm 3 câu</span>
                  </button>
                )}
                <button
                  type="button"
                  onClick={handleDuplicateQuestion}
                  className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-indigo-50 hover:bg-indigo-100 text-indigo-700 border border-indigo-200 text-xs font-bold transition cursor-pointer"
                  title="Nhân bản câu hiện tại"
                >
                  <Copy className="w-3.5 h-3.5" />
                  <span>Nhân bản</span>
                </button>
              </div>

              {levelFormQuestionsList.length > 1 && (
                <button
                  type="button"
                  onClick={() => handleRemoveQuestion(safeIdx)}
                  className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-rose-50 hover:bg-rose-100 text-rose-600 border border-rose-200 text-xs font-bold transition cursor-pointer"
                >
                  <Trash2 className="w-3.5 h-3.5" />
                  <span>Xóa câu {safeIdx + 1}</span>
                </button>
              )}
            </div>

            <div className="space-y-1.5">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <label className="block text-xs font-semibold text-slate-700">
                  Audio URL (Câu {safeIdx + 1}) *
                </label>
                <div className="flex items-center gap-2">
                  {(levelFormPart === "Part 3" || levelFormPart === "Part 4") && levelFormQuestionsList.length >= 3 && (
                    <button
                      type="button"
                      onClick={handleApplyAudioToGroupOfThree}
                      className="px-2 py-1 rounded-lg bg-amber-100 hover:bg-amber-200 text-amber-900 border border-amber-300 text-[11px] font-bold cursor-pointer transition"
                      title="Sao chép Audio & Transcript của câu này sang 3 câu trong cùng nhóm hội thoại"
                    >
                      🔗 Đồng bộ cho nhóm 3 câu ({Math.floor(safeIdx / 3) * 3 + 1}–{Math.min(levelFormQuestionsList.length, Math.floor(safeIdx / 3) * 3 + 3)})
                    </button>
                  )}
                  <label className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg bg-blue-50 hover:bg-blue-100 text-blue-700 border border-blue-200 text-[11px] font-bold cursor-pointer transition">
                    {uploadingField === "audio" ? (
                      <Loader2 className="w-3.5 h-3.5 animate-spin" />
                    ) : (
                      <Upload className="w-3.5 h-3.5" />
                    )}
                    <span>{uploadingField === "audio" ? "Đang tải lên..." : "Tải file Audio lên"}</span>
                    <input
                      type="file"
                      accept=".mp3,.wav,.ogg,.m4a,audio/*"
                      className="hidden"
                      disabled={uploadingField !== null}
                      onChange={(e) => {
                        const f = e.target.files?.[0];
                        void handleFileUpload(f, "audio");
                        e.target.value = "";
                      }}
                    />
                  </label>
                </div>
              </div>
              <input
                type="text"
                placeholder="/ets_2024_lc/test_1/audio/test1_q1.mp3 hoặc bấm 'Tải file Audio lên'"
                value={currentQ.audioUrl || ""}
                onChange={(e) => updateCurrentQuestion({ audioUrl: e.target.value })}
                className="w-full rounded-xl border border-slate-200 bg-white px-3 py-2 text-xs"
              />
              {currentQ.audioUrl?.trim() && (
                <audio key={currentQ.audioUrl} controls src={currentQ.audioUrl} className="w-full h-8 mt-1" preload="metadata" />
              )}
            </div>

            <div className="space-y-1.5">
              <div className="flex items-center justify-between">
                <label className="block text-xs font-semibold text-slate-700">
                  Image URL (Part 1 / Bảng biểu nếu có)
                </label>
                <label className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg bg-slate-100 hover:bg-slate-200 text-slate-700 border border-slate-200 text-[11px] font-bold cursor-pointer transition">
                  {uploadingField === "image" ? (
                    <Loader2 className="w-3.5 h-3.5 animate-spin" />
                  ) : (
                    <ImageIcon className="w-3.5 h-3.5" />
                  )}
                  <span>{uploadingField === "image" ? "Đang tải ảnh..." : "Tải ảnh lên"}</span>
                  <input
                    type="file"
                    accept=".png,.jpg,.jpeg,.webp,image/*"
                    className="hidden"
                    disabled={uploadingField !== null}
                    onChange={(e) => {
                      const f = e.target.files?.[0];
                      void handleFileUpload(f, "image");
                      e.target.value = "";
                    }}
                  />
                </label>
              </div>
              <input
                type="text"
                placeholder="/ets_2024_lc/test_1/images/test1_q1.png hoặc bấm 'Tải ảnh lên'"
                value={currentQ.imageUrl || ""}
                onChange={(e) => updateCurrentQuestion({ imageUrl: e.target.value })}
                className="w-full rounded-xl border border-slate-200 bg-white px-3 py-2 text-xs"
              />
              {currentQ.imageUrl?.trim() && (
                <div className="pt-1">
                  <img
                    src={currentQ.imageUrl}
                    alt="Preview"
                    className="h-24 w-auto rounded-xl border border-slate-200 object-contain bg-white p-1"
                  />
                </div>
              )}
            </div>

            <div>
              <label className="mb-1 block text-xs font-semibold text-slate-700">Transcript (Câu {safeIdx + 1}) *</label>
              <textarea
                rows={2}
                value={currentQ.fullTranscript || ""}
                onChange={(e) => updateCurrentQuestion({ fullTranscript: e.target.value })}
                className="w-full resize-none rounded-xl border border-slate-200 bg-white px-3 py-2 text-xs"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-semibold text-slate-700">Câu dẫn (Câu {safeIdx + 1})</label>
              <input
                type="text"
                value={currentQ.question || ""}
                onChange={(e) => updateCurrentQuestion({ question: e.target.value })}
                className="w-full rounded-xl border border-slate-200 bg-white px-3 py-2 text-xs"
              />
            </div>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
              {((levelFormPart === "Part 2" ? ["A", "B", "C"] : ["A", "B", "C", "D"]) as readonly ("A" | "B" | "C" | "D")[]).map((key) => (
                <div key={key} className="space-y-1 bg-white p-2.5 rounded-xl border border-slate-200/80">
                  <label className="block text-xs font-bold text-slate-700">Lựa chọn {key} *</label>
                  <input
                    type="text"
                    placeholder={`Nội dung tiếng Anh đáp án ${key}`}
                    value={currentQ.options?.[key] || ""}
                    onChange={(e) =>
                      updateCurrentQuestion({
                        options: { ...(currentQ.options || { A: "", B: "", C: "", D: "" }), [key]: e.target.value },
                      })
                    }
                    className="w-full rounded-lg border border-slate-200 bg-slate-50/60 px-2.5 py-1.5 text-xs"
                  />
                  <input
                    type="text"
                    placeholder={`Dịch nghĩa tiếng Việt đáp án ${key} (tùy chọn)`}
                    value={currentQ.optionTranslations?.[key] || ""}
                    onChange={(e) =>
                      updateCurrentQuestion({
                        optionTranslations: {
                          ...(currentQ.optionTranslations || { A: "", B: "", C: "", D: "" }),
                          [key]: e.target.value,
                        },
                      })
                    }
                    className="w-full rounded-lg border border-slate-200 bg-white px-2.5 py-1 text-[11px] text-slate-600"
                  />
                </div>
              ))}
            </div>
            <div className="grid grid-cols-2 gap-2">
              <div>
                <label className="mb-1 block text-xs font-semibold text-slate-700">Đáp án đúng *</label>
                <select
                  value={currentQ.correctAnswer || "A"}
                  onChange={(e) =>
                    updateCurrentQuestion({
                      correctAnswer: e.target.value as DictationQuestion["correctAnswer"],
                    })
                  }
                  className="w-full rounded-xl border border-slate-200 bg-white px-3 py-2 text-xs font-bold text-emerald-700"
                >
                  {(levelFormPart === "Part 2" ? ["A", "B", "C"] : ["A", "B", "C", "D"]).map((answer) => <option key={answer}>{answer}</option>)}
                </select>
              </div>
              <div>
                <label className="mb-1 block text-xs font-semibold text-slate-700">Dịch nghĩa toàn bài / lời thoại</label>
                <input
                  type="text"
                  value={currentQ.vietnameseTranslation || ""}
                  onChange={(e) => updateCurrentQuestion({ vietnameseTranslation: e.target.value })}
                  className="w-full rounded-xl border border-slate-200 bg-white px-3 py-2 text-xs"
                />
              </div>
            </div>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
              <div>
                <label className="mb-1 block text-xs font-semibold text-slate-700">Giải thích chi tiết</label>
                <textarea
                  rows={2}
                  value={currentQ.explanation || ""}
                  onChange={(e) => updateCurrentQuestion({ explanation: e.target.value })}
                  className="w-full resize-none rounded-xl border border-slate-200 bg-white px-3 py-2 text-xs"
                />
              </div>
              <div>
                <label className="mb-1 block text-xs font-semibold text-slate-700">Bẫy đề thi cần tránh (Trap Note)</label>
                <textarea
                  rows={2}
                  placeholder="Ví dụ: Bẫy đồng âm 'coffee' vs 'copy'..."
                  value={currentQ.trapNote || ""}
                  onChange={(e) => updateCurrentQuestion({ trapNote: e.target.value })}
                  className="w-full resize-none rounded-xl border border-slate-200 bg-white px-3 py-2 text-xs"
                />
              </div>
            </div>
          </div>

          {errorMsg && (
            <div className="p-3 rounded-xl bg-red-50 border border-red-200 text-xs font-semibold text-red-700">
              ⚠️ {errorMsg}
            </div>
          )}

          <div className="flex flex-wrap items-center justify-between gap-2 pt-2 border-t border-slate-100">
            <span className="text-[11px] text-slate-500">
              Tổng cộng <strong>{levelFormQuestionsList.length} câu hỏi</strong> trong chủ điểm này
            </span>
            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={() => setShowLevelModal(false)}
                className="px-4 py-2 rounded-xl bg-slate-100 hover:bg-slate-200 text-slate-700 text-xs font-semibold cursor-pointer"
              >
                Hủy
              </button>
              <button
                type="button"
                onClick={(e) => triggerSubmitWithStatus(e, "DRAFT")}
                className="px-4 py-2 rounded-xl bg-amber-100 hover:bg-amber-200 text-amber-900 border border-amber-300 text-xs font-bold cursor-pointer"
              >
                📝 Lưu bản nháp
              </button>
              <button
                type="button"
                onClick={(e) => triggerSubmitWithStatus(e, "PUBLISHED")}
                className="px-5 py-2 rounded-xl bg-blue-600 hover:bg-blue-700 text-white text-xs font-bold shadow-xs cursor-pointer"
              >
                🚀 {editingLevelCard ? "Lưu & Xuất bản" : "Tạo & Xuất bản"}
              </button>
            </div>
          </div>
        </form>
      </div>
    </div>
  );
};

// --- 8. MODAL XÁC NHẬN XÓA CHỦ ĐIỂM ---
interface DeleteLevelModalProps {
  deleteLevelConfirm: LevelCategoryCardData | null;
  setDeleteLevelConfirm: (card: LevelCategoryCardData | null) => void;
  handleConfirmDeleteLevelCard: () => void;
}

export const DeleteLevelModal: React.FC<DeleteLevelModalProps> = ({
  deleteLevelConfirm,
  setDeleteLevelConfirm,
  handleConfirmDeleteLevelCard,
}) => {
  if (!deleteLevelConfirm) return null;

  return (
    <div className="fixed inset-0 z-50 bg-slate-900/60 backdrop-blur-xs flex items-center justify-center p-4">
      <div className="bg-white rounded-3xl max-w-sm w-full p-6 shadow-2xl border border-slate-200 space-y-4 animate-in zoom-in-95 duration-150">
        <div className="w-12 h-12 rounded-2xl bg-rose-50 text-rose-600 flex items-center justify-center mx-auto">
          <Trash2 className="w-6 h-6" />
        </div>
        <div className="text-center space-y-1">
          <h3 className="text-base font-bold text-slate-900">Xóa chủ điểm luyện nghe?</h3>
          <p className="text-xs text-slate-500">
            Bạn có chắc chắn muốn xóa &quot;{deleteLevelConfirm.title}&quot;? Mọi tiến độ và câu hỏi trong chủ điểm này sẽ bị xóa.
          </p>
        </div>
        <div className="flex gap-2.5 pt-2">
          <button
            type="button"
            onClick={() => setDeleteLevelConfirm(null)}
            className="flex-1 py-2.5 rounded-xl bg-slate-100 hover:bg-slate-200 text-slate-700 text-xs font-semibold cursor-pointer"
          >
            Hủy
          </button>
          <button
            type="button"
            onClick={handleConfirmDeleteLevelCard}
            className="flex-1 py-2.5 rounded-xl bg-rose-600 hover:bg-rose-700 text-white text-xs font-bold shadow-xs cursor-pointer"
          >
            Xóa ngay
          </button>
        </div>
      </div>
    </div>
  );
};

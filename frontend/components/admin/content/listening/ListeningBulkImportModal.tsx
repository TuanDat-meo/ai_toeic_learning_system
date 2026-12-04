"use client";

import React, { useState, useRef } from "react";
import {
  X,
  Upload,
  FileSpreadsheet,
  FileJson2,
  CheckCircle2,
  AlertCircle,
  Loader2,
  Headphones,
  FolderUp,
  Scissors,
  Sparkles,
} from "lucide-react";
import {
  previewContentImport,
  publishContentImport,
  type ImportBatchDetails,
} from "@/lib/api/content-import";
import {
  uploadListeningMediaBatch,
  uploadListeningMediaFile,
  prepareBulkListeningImportFile,
  normalizeCleanMediaUrl,
  verifyListeningMediaUrls,
  type UploadedMediaItem,
} from "@/lib/api/listening";

interface ListeningBulkImportModalProps {
  isOpen: boolean;
  onClose: () => void;
  onImported: () => void;
  triggerToast: (msg: string) => void;
  alsoSyncQuestionsToQuestionBank?: boolean;
}

const SAMPLE_DICTATION_JSON = [
  {
    recordType: "DICTATION",
    title: "ETS 2024 - Test 1 - Part 1",
    part: "Part 1",
    testNumber: 1,
    year: "2024",
    totalQuestions: 2,
    audioUrl: "/ets_2024_lc/test_1/q1.mp3",
    transcript: "She's eating in a picnic area.",
    vietnameseTranslation: "Cô ấy đang ăn ở một khu vực dã ngoại.",
    questions: [
      {
        id: 101,
        part: "Part 1",
        audioUrl: "/ets_2024_lc/test_1/q1.mp3",
        imageUrl: "/ets_2024_lc/test_1/q1.jpg",
        fullTranscript: "She's eating in a picnic area.",
        vietnameseTranslation: "Cô ấy đang ăn ở một khu vực dã ngoại.",
        options: {
          A: "She's eating in a picnic area.",
          B: "She's waiting in line at a food truck.",
          C: "She's wiping off a bench.",
          D: "She's throwing away a plate.",
        },
        correctAnswer: "A",
        explanation: "Người phụ nữ đang ngồi ăn tại bàn đá dã ngoại ngoài trời.",
        trapNote: "Bẫy danh từ liên quan: food truck không xuất hiện trong tranh.",
      },
      {
        id: 102,
        part: "Part 1",
        audioUrl: "/ets_2024_lc/test_1/q2.mp3",
        imageUrl: "/ets_2024_lc/test_1/q2.jpg",
        fullTranscript: "The man is standing in the snow beside a car.",
        vietnameseTranslation: "Người đàn ông đang đứng trong tuyết cạnh xe ô tô.",
        options: {
          A: "The man is brushing snow off the roof of a car.",
          B: "The man is standing in the snow beside a car.",
          C: "The man is shoveling a driveway.",
          D: "The man is putting on a winter coat.",
        },
        correctAnswer: "B",
        explanation: "Người đàn ông đang đứng cạnh xe, xung quanh phủ tuyết.",
      },
    ],
  },
];

const SAMPLE_UNIT_JSON = [
  {
    recordType: "UNIT",
    unitType: "level",
    part: "Part 2",
    title: "Level 2 – Cơ bản (350–550)",
    targetLevel: "Level 2 (350–550)",
    totalQuestions: 1,
    theorySummary: "Nắm chắc từ để hỏi Wh- (Who, Where, When, How) và loại trừ bẫy đồng âm.",
    rules: [
      "Nghe thật kỹ 1–2 từ đầu tiên của câu hỏi.",
      "Loại ngay phương án Yes/No nếu câu hỏi bắt đầu bằng từ để hỏi Wh-.",
    ],
    vocabBag: [
      { word: "schedule", ipa: "/ˈʃedjuːl/", meaning: "Lên lịch, lịch trình" },
    ],
    audioUrl: "/ets_2024_lc/test_1/q7.mp3",
    transcript: "How old is this building? (A) To ship some materials. (B) About 10 years old. (C) Company offices I think.",
    questions: [
      {
        id: 107,
        part: "Part 2",
        question: "How old is this building?",
        audioUrl: "/ets_2024_lc/test_1/q7.mp3",
        fullTranscript: "How old is this building? (A) To ship some materials. (B) About 10 years old. (C) Company offices I think.",
        vietnameseTranslation: "Tòa nhà này bao nhiêu tuổi? (A) Để vận chuyển một số vật liệu. (B) Khoảng 10 tuổi. (C) Tôi nghĩ là văn phòng công ty.",
        options: {
          A: "To ship some materials.",
          B: "About 10 years old.",
          C: "Company offices I think.",
        },
        correctAnswer: "B",
        explanation: "Câu hỏi How old hỏi tuổi thọ công trình -> About 10 years old.",
      },
    ],
  },
];

const SAMPLE_CSV = `recordType,unitType,title,part,testNumber,year,targetLevel,audioUrl,imageUrl,question,transcript,vietnameseTranslation,optionA,optionB,optionC,optionD,correctAnswer,explanation,trapNote
"DICTATION","","ETS 2024 - Test 1 - Part 1","Part 1","1","2024","","/ets_2024_lc/test_1/q1.mp3","/ets_2024_lc/test_1/q1.jpg","","She's eating in a picnic area.","Cô ấy đang ăn ở một khu vực dã ngoại.","She's eating in a picnic area.","She's waiting in line at a food truck.","She's wiping off a bench.","She's throwing away a plate.","A","Người phụ nữ đang ngồi ăn đồ ăn tại bàn đá ngoài trời.","Bẫy danh từ liên quan"
"UNIT","category","Câu hỏi Thời gian & Địa điểm (When / Where)","Part 2","1","2024","Level 2 (350–550)","/ets_2024_lc/test_1/q7.mp3","","How old is this building?","How old is this building? (A) To ship some materials. (B) About 10 years old. (C) Company offices I think.","Tòa nhà này bao nhiêu tuổi?","To ship some materials.","About 10 years old.","Company offices I think.","","B","Câu hỏi How old -> About 10 years old.","Bẫy từ đồng âm"`;

export const ListeningBulkImportModal: React.FC<ListeningBulkImportModalProps> = ({
  isOpen,
  onClose,
  onImported,
  triggerToast,
  alsoSyncQuestionsToQuestionBank = false,
}) => {
  const [rawFile, setRawFile] = useState<File | null>(null);
  const [uploadedMedia, setUploadedMedia] = useState<UploadedMediaItem[]>([]);
  const [longAudioInfo, setLongAudioInfo] = useState<{ file: File; url: string } | null>(null);
  const [folderSlug, setFolderSlug] = useState("");
  const [autoBindBanner, setAutoBindBanner] = useState<string | null>(null);

  const [preview, setPreview] = useState<ImportBatchDetails | null>(null);
  const [brokenAudioSet, setBrokenAudioSet] = useState<Set<string>>(() => new Set());
  const [loading, setLoading] = useState(false);
  const [uploadingMediaMode, setUploadingMediaMode] = useState<"batch" | "long" | null>(null);
  const [publishing, setPublishing] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  if (!isOpen) return null;

  const downloadFile = (filename: string, content: string, mime: string) => {
    const blob = new Blob([content], { type: mime });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = filename;
    a.click();
    URL.revokeObjectURL(url);
  };

  const runSmartPreview = async (
    targetFile: File,
    mediaList: UploadedMediaItem[],
    longAudio: { file: File; url: string } | null,
    slug: string
  ) => {
    setError(null);
    setLoading(true);
    try {
      const prepared = await prepareBulkListeningImportFile(targetFile, {
        uploadedMedia: mediaList,
        longAudioBaseUrl: longAudio?.url,
        longAudioFile: longAudio?.file,
        folderSlug: slug,
      });

      if (prepared.autoBoundAudioCount > 0 || prepared.convertedRawFormat) {
        setAutoBindBanner(
          prepared.autoBoundAudioCount > 0
            ? `✨ Hệ thống đã tự động chuẩn hóa định dạng & ghép đường dẫn Audio/Ảnh cho ${prepared.autoBoundAudioCount} mục (không cần sửa file JSON/Excel tay)!`
            : "✨ Đã tự động chuẩn hóa cấu trúc đề thi và tách thành các bài Part 1–4 chuẩn!"
        );
      } else {
        setAutoBindBanner(null);
      }

      const details = await previewContentImport("LISTENING", prepared.preparedFile);
      const urlsToVerify: string[] = [];
      for (const item of details.items) {
        const norm = item.normalizedData || {};
        if (typeof norm.audioUrl === "string" && norm.audioUrl.trim()) {
          urlsToVerify.push(norm.audioUrl);
        }
        if (Array.isArray(norm.questions)) {
          for (const q of norm.questions) {
            const qa = String((q as Record<string, unknown>)?.audioUrl || "").trim();
            if (qa) urlsToVerify.push(qa);
          }
        }
      }
      const brokenList = await verifyListeningMediaUrls(urlsToVerify);
      setBrokenAudioSet(new Set(brokenList));
      setPreview(details);
    } catch (err) {
      setPreview(null);
      setError(err instanceof Error ? err.message : "Không thể phân tích file import.");
    } finally {
      setLoading(false);
    }
  };

  const handleSelectFile = async (selected: File | null) => {
    if (!selected) return;
    setRawFile(selected);
    await runSmartPreview(selected, uploadedMedia, longAudioInfo, folderSlug);
  };

  const handleAttachMediaFiles = async (fileList: FileList | null) => {
    if (!fileList || fileList.length === 0) return;
    setUploadingMediaMode("batch");
    setError(null);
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
      if (rawFile) {
        await runSmartPreview(rawFile, mergedMedia, null, folderSlug);
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : "Tải tệp Audio/Ảnh lên thất bại.");
    } finally {
      setUploadingMediaMode(null);
    }
  };

  const handleAttachSingleLongAudio = async (audioFile: File | undefined) => {
    if (!audioFile) return;
    setUploadingMediaMode("long");
    setError(null);
    try {
      const uploaded = await uploadListeningMediaFile(audioFile, {
        folder: folderSlug.trim() || undefined,
        keepCleanName: Boolean(folderSlug.trim()),
      });
      const nextLong = { file: audioFile, url: uploaded.url };
      setLongAudioInfo(nextLong);
      if (rawFile) {
        await runSmartPreview(rawFile, uploadedMedia, nextLong, folderSlug);
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : "Tải tệp Audio dài lên thất bại.");
    } finally {
      setUploadingMediaMode(null);
    }
  };

  const handlePublish = async (overwriteDuplicates = false) => {
    if (!preview) return;
    setPublishing(true);
    setError(null);
    try {
      const summary = await publishContentImport(preview.batch.id, {
        alsoSyncListeningQuestionsToBank: alsoSyncQuestionsToQuestionBank,
        overwriteDuplicates,
      });
      triggerToast(
        overwriteDuplicates
          ? `🎉 Đã cập nhật lại bản mới thành công cho ${summary.publishedCount} mục Listening!`
          : alsoSyncQuestionsToQuestionBank
          ? `🎉 Đã import ${summary.publishedCount} mục Listening và đồng bộ câu hỏi vào ngân hàng!`
          : `🎉 Đã import & xuất bản thành công ${summary.publishedCount} mục bài nghe vào PostgreSQL!`
      );
      onImported();
      setRawFile(null);
      setUploadedMedia([]);
      setLongAudioInfo(null);
      setAutoBindBanner(null);
      setPreview(null);
      onClose();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không thể publish dữ liệu.");
    } finally {
      setPublishing(false);
    }
  };

  const hasMissingAudioErrors = Boolean(
    preview?.items.some((it) => {
      if ((it.errors || []).some((e) => e.includes("audioUrl"))) return true;
      const topUrl = normalizeCleanMediaUrl(String(it.normalizedData?.audioUrl || ""));
      if (topUrl && brokenAudioSet.has(topUrl)) return true;
      const qList = Array.isArray(it.normalizedData?.questions)
        ? (it.normalizedData.questions as Array<Record<string, unknown>>)
        : [];
      return qList.some((q) => {
        const qa = normalizeCleanMediaUrl(String(q?.audioUrl || ""));
        return !qa || brokenAudioSet.has(qa);
      });
    })
  );
  const duplicatePreviewItems = (preview?.items || []).filter((it) => it.status === "DUPLICATE");
  const updatableDuplicateCount = duplicatePreviewItems.filter(
    (it) => !it.errors || it.errors.length === 0
  ).length;
  const duplicateTitles = duplicatePreviewItems
    .map((it) => String(it.duplicateOfTitle || (it.normalizedData?.title as string) || `#${it.rowNumber}`))
    .filter(Boolean);

  return (
    <div className="fixed inset-0 z-50 bg-slate-900/60 backdrop-blur-xs flex items-center justify-center p-4">
      <div className="bg-white rounded-3xl max-w-4xl w-full max-h-[92vh] flex flex-col p-6 shadow-2xl border border-slate-200 space-y-4 animate-in zoom-in-95 duration-150 overflow-y-auto">
        {/* Header */}
        <div className="flex items-center justify-between pb-3 border-b border-slate-100">
          <div className="flex items-center gap-3">
            <div className="w-10 h-10 rounded-2xl bg-blue-100 text-blue-600 flex items-center justify-center">
              <Headphones className="w-5 h-5" />
            </div>
            <div>
              <h3 className="text-lg font-bold text-slate-900">
                Import Hàng Loạt Đề Nghe &amp; Tự Động Ghép Audio / Ảnh
              </h3>
              <p className="text-xs text-slate-500">
                Chấp nhận cả file JSON / Excel tải trên mạng <strong>chưa có sẵn <code className="font-mono">audioUrl</code></strong> — hệ thống tự ghép file âm thanh &amp; chia Part 1–4
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="w-8 h-8 rounded-full bg-slate-100 hover:bg-slate-200 text-slate-500 flex items-center justify-center cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {/* Sample Templates Bar */}
        <div className="p-3.5 rounded-2xl bg-slate-50 border border-slate-200/80 flex flex-wrap items-center justify-between gap-2.5">
          <div className="text-xs text-slate-600">
            <span className="font-bold text-slate-800">Tải file mẫu (nếu tự soạn): </span>
            <span>Không bắt buộc tự điền <code className="font-mono text-blue-700">audioUrl</code> nếu chọn kèm file âm thanh ở Bước 2 bên dưới.</span>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={() =>
                downloadFile(
                  "mau-listening-dictation.json",
                  JSON.stringify(SAMPLE_DICTATION_JSON, null, 2),
                  "application/json"
                )
              }
              className="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-xl bg-white border border-slate-200 hover:border-blue-400 text-slate-700 text-xs font-bold transition cursor-pointer shadow-2xs"
            >
              <FileJson2 className="w-3.5 h-3.5 text-blue-600" />
              <span>Mẫu JSON Đề nghe</span>
            </button>
            <button
              type="button"
              onClick={() =>
                downloadFile(
                  "mau-listening-part-unit.json",
                  JSON.stringify(SAMPLE_UNIT_JSON, null, 2),
                  "application/json"
                )
              }
              className="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-xl bg-white border border-slate-200 hover:border-blue-400 text-slate-700 text-xs font-bold transition cursor-pointer shadow-2xs"
            >
              <FileJson2 className="w-3.5 h-3.5 text-indigo-600" />
              <span>Mẫu JSON Chủ điểm</span>
            </button>
            <button
              type="button"
              onClick={() =>
                downloadFile("mau-listening-import.csv", "\uFEFF" + SAMPLE_CSV, "text/csv;charset=utf-8")
              }
              className="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-xl bg-white border border-slate-200 hover:border-emerald-400 text-slate-700 text-xs font-bold transition cursor-pointer shadow-2xs"
            >
              <FileSpreadsheet className="w-3.5 h-3.5 text-emerald-600" />
              <span>Mẫu CSV</span>
            </button>
          </div>
        </div>

        {/* 2-STEP CUSTOMER-FRIENDLY UPLOAD GRID */}
        <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
          {/* BƯỚC 1: CHỌN FILE CÂU HỎI / TRANSCRIPT */}
          <div className="rounded-2xl border-2 border-dashed border-blue-300 bg-blue-50/40 p-4 flex flex-col justify-between gap-2">
            <div>
              <span className="text-[11px] font-extrabold uppercase tracking-wider text-blue-700">
                Bước 1 · Chọn file nội dung đề (JSON / XLSX / CSV)
              </span>
              <p className="text-[11px] text-slate-600 mt-0.5">
                Chọn file tải trên mạng về (kể cả file chưa có <code className="font-mono">audioUrl</code> hoặc file OCR thô).
              </p>
            </div>
            <input
              ref={fileInputRef}
              type="file"
              accept=".csv,.xlsx,.xls,.json"
              onChange={(e) => {
                void handleSelectFile(e.target.files?.[0] || null);
                e.target.value = "";
              }}
              className="hidden"
            />
            <button
              type="button"
              onClick={() => fileInputRef.current?.click()}
              disabled={loading || publishing || uploadingMediaMode !== null}
              className="w-full py-3 px-3 rounded-xl bg-white hover:bg-blue-50 border border-blue-200 text-center transition cursor-pointer flex items-center justify-center gap-2 shadow-2xs"
            >
              {loading ? (
                <>
                  <Loader2 className="w-4 h-4 text-blue-600 animate-spin" />
                  <span className="text-xs font-bold text-blue-700">Đang chuẩn hóa &amp; kiểm tra...</span>
                </>
              ) : (
                <>
                  <Upload className="w-4 h-4 text-blue-600 shrink-0" />
                  <span className="text-xs font-bold text-slate-800 truncate">
                    {rawFile ? `Đã chọn: ${rawFile.name}` : "Bấm chọn file JSON / Excel / CSV"}
                  </span>
                </>
              )}
            </button>
          </div>

          {/* BƯỚC 2: ĐÍNH KÈM FILE AUDIO & ẢNH TỪ MÁY TÍNH (TÙY CHỌN KHI FILE CHƯA CÓ AUDIOURL) */}
          <div className="rounded-2xl border border-indigo-200 bg-indigo-50/40 p-4 space-y-2.5">
            <div className="flex items-center justify-between gap-2">
              <span className="text-[11px] font-extrabold uppercase tracking-wider text-indigo-700">
                Bước 2 · Đính kèm Audio &amp; Ảnh từ máy tính
              </span>
              <div className="flex items-center gap-1 bg-white px-2 py-0.5 rounded-lg border border-slate-200">
                <span className="text-[10px] font-semibold text-slate-500">Thư mục:</span>
                <input
                  type="text"
                  placeholder="test_11"
                  value={folderSlug}
                  onChange={(e) => setFolderSlug(e.target.value)}
                  onBlur={() => {
                    if (rawFile) void runSmartPreview(rawFile, uploadedMedia, longAudioInfo, folderSlug);
                  }}
                  className="w-16 text-[11px] font-mono text-slate-800 focus:outline-hidden"
                  title="Tùy chọn: Tên thư mục lưu trên server (hoặc thư mục có sẵn trong /ets_2024_lc/...)"
                />
              </div>
            </div>
            <p className="text-[11px] text-slate-600">
              Dành cho khách hàng tải đề trên mạng chưa có link âm thanh — chọn file từ máy để hệ thống tự upload &amp; ghép vào đề:
            </p>
            <div className="grid grid-cols-2 gap-2">
              <label className="flex items-center justify-center gap-1.5 py-2 px-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-700 text-white text-[11px] font-bold cursor-pointer transition shadow-2xs text-center">
                {uploadingMediaMode === "batch" ? (
                  <Loader2 className="w-3.5 h-3.5 animate-spin shrink-0" />
                ) : (
                  <FolderUp className="w-3.5 h-3.5 shrink-0" />
                )}
                <span className="truncate">
                  {uploadingMediaMode === "batch"
                    ? "Đang tải..."
                    : uploadedMedia.length > 0
                    ? `Đã ghép ${uploadedMedia.length} file`
                    : "Chọn nhiều MP3 / Ảnh"}
                </span>
                <input
                  type="file"
                  multiple
                  accept=".mp3,.wav,.ogg,.m4a,.png,.jpg,.jpeg,.webp,audio/*,image/*"
                  className="hidden"
                  disabled={uploadingMediaMode !== null || loading || publishing}
                  onChange={(e) => {
                    void handleAttachMediaFiles(e.target.files);
                    e.target.value = "";
                  }}
                />
              </label>

              <label className="flex items-center justify-center gap-1.5 py-2 px-2.5 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white text-[11px] font-bold cursor-pointer transition shadow-2xs text-center">
                {uploadingMediaMode === "long" ? (
                  <Loader2 className="w-3.5 h-3.5 animate-spin shrink-0" />
                ) : (
                  <Scissors className="w-3.5 h-3.5 shrink-0" />
                )}
                <span className="truncate">
                  {uploadingMediaMode === "long"
                    ? "Đang cắt..."
                    : longAudioInfo
                    ? "Đã gắn 1 Audio dài"
                    : "Hoặc 1 Audio dài"}
                </span>
                <input
                  type="file"
                  accept=".mp3,.wav,.ogg,.m4a,audio/*"
                  className="hidden"
                  disabled={uploadingMediaMode !== null || loading || publishing}
                  onChange={(e) => {
                    void handleAttachSingleLongAudio(e.target.files?.[0]);
                    e.target.value = "";
                  }}
                />
              </label>
            </div>
          </div>
        </div>

        {autoBindBanner && (
          <div className="p-3 rounded-2xl bg-indigo-50 border border-indigo-200 text-xs font-semibold text-indigo-900 flex items-center gap-2">
            <Sparkles className="w-4 h-4 text-indigo-600 shrink-0" />
            <span>{autoBindBanner}</span>
          </div>
        )}

        {hasMissingAudioErrors && (
          <div className="p-3.5 rounded-2xl bg-amber-50 border border-amber-300 text-xs font-semibold text-amber-900 space-y-1">
            <p>
              💡 File nội dung bạn vừa chọn chưa có đường dẫn âm thanh (<code className="font-mono">audioUrl</code>).
            </p>
            <p className="font-normal text-amber-800">
              Bạn chỉ cần bấm nút <strong>&quot;Chọn nhiều MP3 / Ảnh&quot;</strong> (nếu đã có các file câu lẻ) hoặc <strong>&quot;Hoặc 1 Audio dài&quot;</strong> ở <strong>Bước 2</strong> ngay phía trên — hệ thống sẽ tự động tải lên và điền <code className="font-mono">audioUrl</code> cho toàn bộ các câu!
            </p>
          </div>
        )}

        {duplicatePreviewItems.length > 0 && (
          <div className="p-4 rounded-2xl bg-rose-50 border-2 border-rose-300 text-xs text-rose-950 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
            <div className="flex items-start gap-2.5">
              <AlertCircle className="w-5 h-5 text-rose-600 shrink-0 mt-0.5" />
              <div className="space-y-1">
                <p className="font-extrabold text-sm text-rose-900">
                  Lỗi trùng lặp: Phát hiện {duplicatePreviewItems.length} bài nghe đã có trong hệ thống!
                </p>
                <p className="text-rose-800">
                  Mục đã tồn tại: <strong>{duplicateTitles.join(", ")}</strong>. Không thể tạo thêm bản sao trùng lặp — bấm nút bên cạnh nếu bạn muốn cập nhật lại bản mới.
                </p>
              </div>
            </div>
            {updatableDuplicateCount > 0 && (
              <button
                type="button"
                onClick={() => void handlePublish(true)}
                disabled={publishing}
                className="inline-flex items-center gap-2 px-4 py-2.5 rounded-xl bg-amber-600 hover:bg-amber-700 text-white text-xs font-extrabold shadow-md transition cursor-pointer shrink-0 disabled:opacity-60"
              >
                {publishing ? (
                  <Loader2 className="w-4 h-4 animate-spin" />
                ) : (
                  <CheckCircle2 className="w-4 h-4" />
                )}
                <span>Cập nhật lại bản mới</span>
              </button>
            )}
          </div>
        )}

        {error && (
          <div className="p-3.5 rounded-2xl bg-red-50 border border-red-200 text-xs font-semibold text-red-700 flex items-center gap-2">
            <AlertCircle className="w-4 h-4 shrink-0" />
            <span>{error}</span>
          </div>
        )}

        {/* Preview Summary & Rows */}
        {preview && (
          <div className="flex-1 min-h-0 flex flex-col space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-2 bg-slate-100/80 px-4 py-2.5 rounded-2xl text-xs font-bold">
              <div className="flex items-center gap-4">
                <span className="text-slate-700">
                  Tổng số mục: <strong className="text-slate-950">{preview.batch.totalRecords}</strong>
                </span>
                <span className="text-emerald-700">
                  Hợp lệ: <strong>{preview.batch.validCount}</strong>
                </span>
                <span className="text-amber-700">
                  Trùng lặp: <strong>{preview.batch.duplicateCount}</strong>
                </span>
                <span className="text-rose-700">
                  Lỗi: <strong>{preview.batch.invalidCount}</strong>
                </span>
              </div>
              <span className="text-[11px] text-slate-500">
                Hiển thị {preview.items.length} dòng xem trước
              </span>
            </div>

            <div className="max-h-64 overflow-y-auto border border-slate-200 rounded-2xl">
              <table className="w-full text-left border-collapse text-xs">
                <thead>
                  <tr className="bg-slate-50 border-b border-slate-200 text-slate-500 font-bold text-[11px] uppercase">
                    <th className="py-2.5 px-3">#</th>
                    <th className="py-2.5 px-3">Phân loại</th>
                    <th className="py-2.5 px-3">Tiêu đề</th>
                    <th className="py-2.5 px-3">Part</th>
                    <th className="py-2.5 px-3">Số câu / Nội dung</th>
                    <th className="py-2.5 px-3">Trạng thái</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {preview.items.map((item) => {
                    const norm = item.normalizedData || {};
                    const isUnit =
                      String(norm.recordType || "").toUpperCase() === "UNIT" ||
                      Boolean(norm.unitType) ||
                      Boolean(norm.theorySummary);
                    const qList = Array.isArray(norm.questions) ? norm.questions : [];
                    const brokenSubAudioCount =
                      qList.length > 0
                        ? qList.filter((q) => {
                            const qa = normalizeCleanMediaUrl(String((q as Record<string, unknown>)?.audioUrl || ""));
                            return Boolean(qa && brokenAudioSet.has(qa));
                          }).length
                        : (() => {
                            const top = normalizeCleanMediaUrl(String(norm.audioUrl || ""));
                            return top && brokenAudioSet.has(top) ? 1 : 0;
                          })();
                    const missingSubAudioCount =
                      qList.length > 0
                        ? qList.filter((q) => !String((q as Record<string, unknown>)?.audioUrl || "").trim()).length
                        : !String(norm.audioUrl || "").trim()
                        ? 1
                        : 0;
                    const hasAudioIssue = brokenSubAudioCount > 0 || missingSubAudioCount > 0;
                    return (
                      <tr
                        key={item.id}
                        className={hasAudioIssue ? "bg-rose-50/35 hover:bg-rose-50/60" : "hover:bg-slate-50/70"}
                      >
                        <td className="py-2.5 px-3 font-mono text-slate-400">{item.rowNumber}</td>
                        <td className="py-2.5 px-3">
                          <span
                            className={`px-2 py-0.5 rounded-md text-[10px] font-bold ${
                              isUnit
                                ? "bg-emerald-50 text-emerald-700 border border-emerald-200"
                                : "bg-blue-50 text-blue-700 border border-blue-200"
                            }`}
                          >
                            {isUnit ? `Chủ điểm (${String(norm.unitType || "category")})` : "Bài luyện nghe"}
                          </span>
                        </td>
                        <td className="py-2.5 px-3 font-bold text-slate-900">
                          {String(norm.title || "Chưa có tiêu đề")}
                        </td>
                        <td className="py-2.5 px-3 font-semibold text-slate-700">
                          {String(norm.part || "")}
                        </td>
                        <td className="py-2.5 px-3 max-w-xs truncate text-slate-600">
                          {qList.length > 0 ? `${qList.length} câu hỏi • ` : ""}
                          {String(norm.transcript || norm.theorySummary || "")}
                        </td>
                        <td className="py-2.5 px-3">
                          <div className="flex flex-col gap-1">
                            {item.status === "VALID" ? (
                              <span className="text-emerald-700 font-bold">Hợp lệ</span>
                            ) : item.status === "DUPLICATE" ? (
                              <span className="text-amber-700 font-bold">Đã có (Cập nhật)</span>
                            ) : (
                              <span className="text-rose-600 font-bold" title={(item.errors || []).join(", ")}>
                                Lỗi: {(item.errors || [])[0] || "Không hợp lệ"}
                              </span>
                            )}
                            {brokenSubAudioCount > 0 && (
                              <span className="inline-flex items-center gap-1 w-fit px-2 py-0.5 rounded-md bg-rose-100 text-rose-800 border border-rose-300 text-[10px] font-bold">
                                ❌ Không tìm thấy file Audio{" "}
                                {qList.length > 0 ? `(${brokenSubAudioCount}/${qList.length} câu)` : ""}
                              </span>
                            )}
                            {missingSubAudioCount > 0 && (
                              <span className="inline-flex items-center gap-1 w-fit px-2 py-0.5 rounded-md bg-amber-100 text-amber-800 border border-amber-300 text-[10px] font-bold">
                                ⚠️ Chưa điền Audio{" "}
                                {qList.length > 0 ? `${missingSubAudioCount}/${qList.length} câu` : "bài nghe"}
                              </span>
                            )}
                          </div>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          </div>
        )}

        {/* Footer */}
        <div className="flex flex-wrap items-center justify-end gap-3 pt-3 border-t border-slate-100">
          <button
            type="button"
            onClick={onClose}
            className="px-4 py-2.5 rounded-xl bg-slate-100 hover:bg-slate-200 text-slate-700 text-xs font-bold cursor-pointer"
          >
            Đóng
          </button>
          {preview && updatableDuplicateCount > 0 && (
            <button
              type="button"
              onClick={() => void handlePublish(true)}
              disabled={publishing}
              className="inline-flex items-center gap-2 px-5 py-2.5 rounded-xl bg-amber-600 hover:bg-amber-700 text-white text-xs font-extrabold shadow-sm cursor-pointer disabled:opacity-60"
            >
              {publishing ? (
                <>
                  <Loader2 className="w-4 h-4 animate-spin" />
                  <span>Đang cập nhật bản mới...</span>
                </>
              ) : (
                <>
                  <CheckCircle2 className="w-4 h-4" />
                  <span>Cập nhật lại bản mới ({preview.batch.validCount + updatableDuplicateCount} mục)</span>
                </>
              )}
            </button>
          )}
          {preview && preview.batch.validCount > 0 && (
            <button
              type="button"
              onClick={() => void handlePublish(false)}
              disabled={publishing}
              className="inline-flex items-center gap-2 px-5 py-2.5 rounded-xl bg-blue-600 hover:bg-blue-700 text-white text-xs font-bold shadow-sm cursor-pointer disabled:opacity-60"
            >
              {publishing ? (
                <>
                  <Loader2 className="w-4 h-4 animate-spin" />
                  <span>Đang xuất bản vào DB...</span>
                </>
              ) : (
                <>
                  <CheckCircle2 className="w-4 h-4" />
                  <span>Xác nhận Import ({preview.batch.validCount} mục hợp lệ)</span>
                </>
              )}
            </button>
          )}
        </div>
      </div>
    </div>
  );
};

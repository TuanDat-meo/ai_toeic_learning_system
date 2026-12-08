"use client";

import React, { useEffect, useMemo, useState } from "react";
import {
  AlertTriangle,
  Eye,
  FileQuestion,
  Image as ImageIcon,
  Layers,
  Lock,
  Pencil,
  Volume2,
  X,
} from "lucide-react";
import {
  QUESTION_DIFFICULTY_BANDS,
  type QuestionDifficulty,
  type QuestionItem,
  type QuestionPart,
} from "@/app/admin/content/questions/types";
import { DEFAULT_SKILLS } from "@/app/admin/content/questions/constants";
import { uploadQuestionBankMedia } from "@/lib/api/questionBank";
import { resolveQuestionMediaUrl } from "@/lib/mediaUrl";
import {
  formatTagsInput,
  getPartFieldRequirements,
  parseTagsInput,
  validateCanonicalQuestionForm,
} from "@/lib/question-bank-canonical";

export interface QuestionEditFormPayload {
  part: QuestionPart;
  skill: string;
  difficulty: QuestionDifficulty;
  questionText: string;
  passage: string;
  bilingualPassage: string;
  imageUrl: string;
  audioUrl: string;
  transcript: string;
  optA: string;
  optB: string;
  optC: string;
  optD: string;
  correctAnswer: string;
  explanation: string;
  translation: string;
  questionTranslation: string;
  trapNote: string;
  optionTranslations: Record<string, string>;
  tags: string[];
  status: "PUBLISHED" | "DRAFT";
}

interface QuestionEditModalProps {
  isOpen: boolean;
  editingQuestion: QuestionItem | null;
  onClose: () => void;
  onSave: (formData: QuestionEditFormPayload) => void | Promise<void>;
  isSaving: boolean;
  availableSkills?: string[];
}

const ALL_PARTS: QuestionPart[] = [
  "Part 1",
  "Part 2",
  "Part 3",
  "Part 4",
  "Part 5",
  "Part 6",
  "Part 7",
  "Grammar",
  "Vocabulary",
];

export const QuestionEditModal: React.FC<QuestionEditModalProps> = ({
  isOpen,
  editingQuestion,
  onClose,
  onSave,
  isSaving,
  availableSkills = DEFAULT_SKILLS,
}) => {
  const [mode, setMode] = useState<"edit" | "preview">("edit");
  const [formPart, setFormPart] = useState<QuestionPart>("Part 5");
  const [formSkill, setFormSkill] = useState<string>(DEFAULT_SKILLS[0]);
  const [formDifficulty, setFormDifficulty] = useState<QuestionDifficulty>("650-750");
  const [formQuestionText, setFormQuestionText] = useState("");
  const [formPassage, setFormPassage] = useState("");
  const [formBilingualPassage, setFormBilingualPassage] = useState("");
  const [formImageUrl, setFormImageUrl] = useState("");
  const [formAudioUrl, setFormAudioUrl] = useState("");
  const [formTranscript, setFormTranscript] = useState("");
  const [imageFile, setImageFile] = useState<File | null>(null);
  const [audioFile, setAudioFile] = useState<File | null>(null);
  const [formOptA, setFormOptA] = useState("");
  const [formOptB, setFormOptB] = useState("");
  const [formOptC, setFormOptC] = useState("");
  const [formOptD, setFormOptD] = useState("");
  const [optTransA, setOptTransA] = useState("");
  const [optTransB, setOptTransB] = useState("");
  const [optTransC, setOptTransC] = useState("");
  const [optTransD, setOptTransD] = useState("");
  const [formCorrectAnswer, setFormCorrectAnswer] = useState<string>("A");
  const [formExplanation, setFormExplanation] = useState("");
  const [formTranslation, setFormTranslation] = useState("");
  const [formQuestionTranslation, setFormQuestionTranslation] = useState("");
  const [formTrapNote, setFormTrapNote] = useState("");
  const [formTagsRaw, setFormTagsRaw] = useState("");
  const [formStatus, setFormStatus] = useState<"PUBLISHED" | "DRAFT">("DRAFT");

  const [submitted, setSubmitted] = useState(false);
  const [touched, setTouched] = useState<Record<string, boolean>>({});
  const [uploadErrors, setUploadErrors] = useState<Record<string, string>>({});
  const [isUploading, setIsUploading] = useState(false);
  const [showTranslations, setShowTranslations] = useState(false);

  useEffect(() => {
    setMode("edit");
    if (editingQuestion) {
      setFormPart(editingQuestion.part);
      setFormSkill(editingQuestion.skill || getPartFieldRequirements(editingQuestion.part).defaultSkill);
      setFormDifficulty(editingQuestion.difficulty || "650-750");
      setFormQuestionText(editingQuestion.questionText || "");
      setFormPassage(editingQuestion.passage || "");
      setFormBilingualPassage(editingQuestion.bilingualPassage || "");
      setFormImageUrl(editingQuestion.imageUrl || "");
      setFormAudioUrl(editingQuestion.audioUrl || "");
      setFormTranscript(editingQuestion.transcript || "");
      setImageFile(null);
      setAudioFile(null);
      setFormOptA(editingQuestion.options?.find((o) => o.id === "A")?.text || "");
      setFormOptB(editingQuestion.options?.find((o) => o.id === "B")?.text || "");
      setFormOptC(editingQuestion.options?.find((o) => o.id === "C")?.text || "");
      setFormOptD(editingQuestion.options?.find((o) => o.id === "D")?.text || "");
      const ot = editingQuestion.optionTranslations || {};
      setOptTransA(ot.A || "");
      setOptTransB(ot.B || "");
      setOptTransC(ot.C || "");
      setOptTransD(ot.D || "");
      setFormCorrectAnswer(editingQuestion.correctAnswer || "A");
      setFormExplanation(editingQuestion.explanation || "");
      setFormTranslation(editingQuestion.translation || "");
      setFormQuestionTranslation(editingQuestion.questionTranslation || "");
      setFormTrapNote(editingQuestion.trapNote || "");
      setFormTagsRaw(formatTagsInput(editingQuestion.tags));
      setFormStatus(editingQuestion.status || "DRAFT");
      setShowTranslations(
        Boolean(
          editingQuestion.questionTranslation ||
            editingQuestion.translation ||
            editingQuestion.trapNote ||
            Object.keys(ot).length > 0,
        ),
      );
    } else {
      setFormPart("Part 5");
      setFormSkill(getPartFieldRequirements("Part 5").defaultSkill);
      setFormDifficulty("650-750");
      setFormQuestionText("");
      setFormPassage("");
      setFormBilingualPassage("");
      setFormImageUrl("");
      setFormAudioUrl("");
      setFormTranscript("");
      setImageFile(null);
      setAudioFile(null);
      setFormOptA("");
      setFormOptB("");
      setFormOptC("");
      setFormOptD("");
      setOptTransA("");
      setOptTransB("");
      setOptTransC("");
      setOptTransD("");
      setFormCorrectAnswer("A");
      setFormExplanation("");
      setFormTranslation("");
      setFormQuestionTranslation("");
      setFormTrapNote("");
      setFormTagsRaw("");
      setFormStatus("DRAFT");
      setShowTranslations(false);
    }
    setSubmitted(false);
    setTouched({});
    setUploadErrors({});
  }, [editingQuestion, isOpen]);

  useEffect(() => {
    if (!isOpen) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape" && !isSaving && !isUploading) {
        onClose();
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [isOpen, isSaving, isUploading, onClose]);

  const partReq = useMemo(() => getPartFieldRequirements(formPart), [formPart]);

  const fieldErrors = useMemo(
    () =>
      validateCanonicalQuestionForm({
        part: formPart,
        skill: formSkill,
        questionText: formQuestionText,
        passage: formPassage,
        imageUrl: formImageUrl,
        audioUrl: formAudioUrl,
        hasSharedStimulusPassage: Boolean(editingQuestion?.stimulusId && formPassage.trim()),
        optA: formOptA,
        optB: formOptB,
        optC: formOptC,
        optD: formOptD,
        correctAnswer: formCorrectAnswer,
      }),
    [
      formPart,
      formSkill,
      formQuestionText,
      formPassage,
      formImageUrl,
      formAudioUrl,
      editingQuestion?.stimulusId,
      formOptA,
      formOptB,
      formOptC,
      formOptD,
      formCorrectAnswer,
    ],
  );

  if (!isOpen) return null;

  const showError = (key: string) => (submitted || touched[key] ? fieldErrors[key] : undefined);

  const handlePartChange = (nextPart: QuestionPart) => {
    setFormPart(nextPart);
    if (!editingQuestion) {
      setFormSkill(getPartFieldRequirements(nextPart).defaultSkill);
    }
  };

  const handleMediaFileUpload = async (kind: "image" | "audio", file: File | null) => {
    if (!file) return;
    setUploadErrors((prev) => ({ ...prev, [kind]: "" }));
    setIsUploading(true);
    try {
      const uploaded = await uploadQuestionBankMedia(file);
      if (kind === "image") {
        setImageFile(file);
        setFormImageUrl(uploaded.url);
      } else {
        setAudioFile(file);
        setFormAudioUrl(uploaded.url);
      }
    } catch (err) {
      setUploadErrors((prev) => ({
        ...prev,
        [kind]: err instanceof Error ? err.message : "Không thể tải file media lên máy chủ.",
      }));
    } finally {
      setIsUploading(false);
    }
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setSubmitted(true);
    if (Object.keys(fieldErrors).length > 0 || isUploading) {
      return;
    }

    const optionTranslations: Record<string, string> = {};
    if (optTransA.trim()) optionTranslations.A = optTransA.trim();
    if (optTransB.trim()) optionTranslations.B = optTransB.trim();
    if (optTransC.trim()) optionTranslations.C = optTransC.trim();
    if (optTransD.trim()) optionTranslations.D = optTransD.trim();

    await onSave({
      part: formPart,
      skill: formSkill.trim(),
      difficulty: formDifficulty,
      questionText: formQuestionText.trim(),
      passage: formPassage.trim(),
      bilingualPassage: formBilingualPassage.trim(),
      imageUrl: formImageUrl.trim(),
      audioUrl: formAudioUrl.trim(),
      transcript: formTranscript.trim(),
      optA: formOptA.trim(),
      optB: formOptB.trim(),
      optC: formOptC.trim(),
      optD: formOptD.trim(),
      correctAnswer: formCorrectAnswer,
      explanation: formExplanation.trim(),
      translation: formTranslation.trim(),
      questionTranslation: formQuestionTranslation.trim(),
      trapNote: formTrapNote.trim(),
      optionTranslations,
      tags: parseTagsInput(formTagsRaw),
      status: formStatus,
    });
  };

  const optionPreviewRows = [
    { id: "A", text: formOptA, trans: optTransA },
    { id: "B", text: formOptB, trans: optTransB },
    { id: "C", text: formOptC, trans: optTransC },
    ...(formPart === "Part 2" && !formOptD.trim() ? [] : [{ id: "D", text: formOptD, trans: optTransD }]),
  ];

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-labelledby="qb-edit-modal-title"
      className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/50 p-3 sm:p-5"
    >
      <div className="flex max-h-[92vh] w-full max-w-4xl flex-col overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-2xl">
        {/* Header */}
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-200 bg-slate-50 px-5 py-3.5">
          <div className="flex items-center gap-2.5">
            <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-indigo-100 text-indigo-700">
              <FileQuestion className="h-5 w-5" />
            </div>
            <div>
              <h2 id="qb-edit-modal-title" className="text-base font-bold text-slate-900">
                {editingQuestion ? `Chỉnh sửa câu hỏi #${editingQuestion.id}` : "Tạo câu hỏi mới theo chuẩn Part"}
              </h2>
              <p className="text-xs text-slate-500">{partReq.helperText}</p>
            </div>
          </div>

          <div className="flex items-center gap-2">
            <div className="inline-flex rounded-xl border border-slate-200 bg-white p-0.5 text-xs">
              <button
                type="button"
                onClick={() => setMode("edit")}
                className={`inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 font-semibold transition ${
                  mode === "edit" ? "bg-indigo-600 text-white" : "text-slate-600 hover:bg-slate-50"
                }`}
              >
                <Pencil className="h-3.5 w-3.5" />
                Soạn thảo
              </button>
              <button
                type="button"
                onClick={() => setMode("preview")}
                className={`inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 font-semibold transition ${
                  mode === "preview" ? "bg-indigo-600 text-white" : "text-slate-600 hover:bg-slate-50"
                }`}
              >
                <Eye className="h-3.5 w-3.5" />
                Xem trước học viên
              </button>
            </div>

            <button
              type="button"
              aria-label="Đóng cửa sổ"
              onClick={onClose}
              disabled={isSaving}
              className="rounded-xl p-2 text-slate-400 hover:bg-slate-200/60 hover:text-slate-700"
            >
              <X className="h-5 w-5" />
            </button>
          </div>
        </div>

        {/* Warnings */}
        {(editingQuestion?.locked || editingQuestion?.stimulusId) && (
          <div className="space-y-1.5 border-b border-slate-200 bg-amber-50/70 px-5 py-2.5 text-xs">
            {editingQuestion.locked && (
              <div className="flex items-center gap-2 font-medium text-amber-900">
                <Lock className="h-4 w-4 shrink-0 text-amber-600" />
                <span>
                  Câu hỏi đang bị khóa ({editingQuestion.lockReason || "đã dùng trong đề thi"}). Sửa nội dung lõi sẽ
                  tạo <strong>Phiên bản mới (v{(editingQuestion.version || 1) + 1})</strong> và giữ nguyên bản cũ trong đề.
                </span>
              </div>
            )}
            {editingQuestion.stimulusId && (
              <div className="flex items-center gap-2 font-medium text-indigo-900">
                <Layers className="h-4 w-4 shrink-0 text-indigo-600" />
                <span>
                  Câu hỏi thuộc nhóm stimulus #{editingQuestion.stimulusId}. Để sửa đoạn văn/audio dùng chung cho toàn
                  bộ nhóm, hãy chỉnh ở mục <strong>Nhóm stimulus dùng chung</strong>.
                </span>
              </div>
            )}
          </div>
        )}

        {/* Body */}
        {mode === "preview" && (
          <div className="flex-1 space-y-4 overflow-y-auto bg-slate-50 p-5">
            <div className="mx-auto max-w-2xl space-y-4 rounded-2xl border border-slate-200 bg-white p-5 shadow-sm">
              <div className="flex flex-wrap items-center gap-2 text-xs">
                <span className="rounded-full bg-indigo-100 px-2.5 py-0.5 font-semibold text-indigo-800">{formPart}</span>
                <span className="rounded-full bg-slate-100 px-2.5 py-0.5 font-medium text-slate-700">{formDifficulty}</span>
                <span className="rounded-full bg-slate-100 px-2.5 py-0.5 font-medium text-slate-700">{formSkill}</span>
              </div>

              {formAudioUrl && (
                <div className="rounded-xl border border-slate-200 bg-slate-50 p-3">
                  <div className="mb-1 flex items-center gap-1.5 text-xs font-semibold text-slate-700">
                    <Volume2 className="h-4 w-4 text-indigo-600" /> Âm thanh câu hỏi
                  </div>
                  <audio controls src={resolveQuestionMediaUrl(formAudioUrl)} className="w-full" />
                </div>
              )}

              {formImageUrl && (
                <div className="overflow-hidden rounded-xl border border-slate-200 bg-slate-50 p-2 text-center">
                  {/* eslint-disable-next-line @next/next/no-img-element */}
                  <img src={resolveQuestionMediaUrl(formImageUrl)} alt="Hình minh họa câu hỏi" className="mx-auto max-h-64 rounded-lg object-contain" />
                </div>
              )}

              {formPassage && (
                <div className="rounded-xl border border-slate-200 bg-slate-50 p-4 text-sm leading-relaxed text-slate-800 whitespace-pre-wrap">
                  {formPassage}
                </div>
              )}

              <div>
                <p className="text-sm font-semibold text-slate-900">{formQuestionText || "(Chưa nhập câu hỏi)"}</p>
                {formQuestionTranslation && (
                  <p className="mt-1 text-xs italic text-slate-500">Dịch: {formQuestionTranslation}</p>
                )}
              </div>

              <div className="space-y-2">
                {optionPreviewRows.map((opt) => {
                  const isAns = opt.id === formCorrectAnswer;
                  return (
                    <div
                      key={opt.id}
                      className={`rounded-xl border px-3.5 py-2.5 text-sm ${
                        isAns
                          ? "border-emerald-300 bg-emerald-50 text-emerald-950"
                          : "border-slate-200 bg-white text-slate-800"
                      }`}
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span>
                          <strong className="mr-2">{opt.id}.</strong>
                          {opt.text || "—"}
                        </span>
                        {isAns && <span className="text-xs font-bold text-emerald-700">Đáp án đúng</span>}
                      </div>
                      {opt.trans && <div className="mt-0.5 text-xs text-slate-500">Dịch: {opt.trans}</div>}
                    </div>
                  );
                })}
              </div>

              {(formExplanation || formTranscript || formTrapNote) && (
                <div className="space-y-2 rounded-xl border border-indigo-100 bg-indigo-50/50 p-4 text-xs text-slate-700">
                  {formExplanation && (
                    <div>
                      <strong className="text-indigo-900">Giải thích:</strong> {formExplanation}
                    </div>
                  )}
                  {formTrapNote && (
                    <div>
                      <strong className="text-amber-800">Lưu ý bẫy:</strong> {formTrapNote}
                    </div>
                  )}
                  {formTranscript && (
                    <div>
                      <strong className="text-slate-900">Transcript:</strong> {formTranscript}
                    </div>
                  )}
                </div>
              )}
            </div>
          </div>
        )}
        <form id="qb-edit-form" onSubmit={(e) => void handleSubmit(e)} className={mode === "preview" ? "hidden" : "flex-1 space-y-5 overflow-y-auto p-5"}>
            {submitted && Object.keys(fieldErrors).length > 0 && (
              <div role="alert" className="flex items-start gap-2 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-xs text-rose-800">
                <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0 text-rose-600" />
                <div>
                  <strong>Vui lòng kiểm tra lại các trường bắt buộc theo {formPart}:</strong>
                  <ul className="mt-1 list-disc pl-4">
                    {Object.values(fieldErrors).map((msg, i) => (
                      <li key={i}>{msg}</li>
                    ))}
                  </ul>
                </div>
              </div>
            )}

            {/* Row 1: Part, Skill, Difficulty, Status */}
            <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
              <div>
                <label htmlFor="qb-part" className="block text-xs font-semibold text-slate-700">
                  Phần thi (Part) <span className="text-rose-600">*</span>
                </label>
                <select
                  id="qb-part"
                  value={formPart}
                  onChange={(e) => handlePartChange(e.target.value as QuestionPart)}
                  className="mt-1 w-full rounded-xl border border-slate-300 bg-white px-3 py-2 text-xs font-medium text-slate-800 focus:border-indigo-500 focus:outline-none"
                >
                  {ALL_PARTS.map((p) => (
                    <option key={p} value={p}>
                      {p}
                    </option>
                  ))}
                </select>
              </div>

              <div>
                <label htmlFor="qb-skill" className="block text-xs font-semibold text-slate-700">
                  Kỹ năng <span className="text-rose-600">*</span>
                </label>
                <input
                  id="qb-skill"
                  list="qb-skill-options"
                  value={formSkill}
                  onChange={(e) => setFormSkill(e.target.value)}
                  onBlur={() => setTouched((t) => ({ ...t, skill: true }))}
                  className="mt-1 w-full rounded-xl border border-slate-300 px-3 py-2 text-xs text-slate-800 focus:border-indigo-500 focus:outline-none"
                />
                <datalist id="qb-skill-options">
                  {availableSkills.map((s) => (
                    <option key={s} value={s} />
                  ))}
                </datalist>
                {showError("skill") && <p className="mt-1 text-[11px] text-rose-600">{showError("skill")}</p>}
              </div>

              <div>
                <label htmlFor="qb-difficulty" className="block text-xs font-semibold text-slate-700">
                  Mức độ TOEIC
                </label>
                <select
                  id="qb-difficulty"
                  value={formDifficulty}
                  onChange={(e) => setFormDifficulty(e.target.value as QuestionDifficulty)}
                  className="mt-1 w-full rounded-xl border border-slate-300 bg-white px-3 py-2 text-xs font-medium text-slate-800 focus:border-indigo-500 focus:outline-none"
                >
                  {QUESTION_DIFFICULTY_BANDS.map((band) => (
                    <option key={band} value={band}>
                      {band}
                    </option>
                  ))}
                </select>
              </div>

              <div>
                <label htmlFor="qb-status" className="block text-xs font-semibold text-slate-700">
                  Trạng thái xuất bản
                </label>
                <select
                  id="qb-status"
                  value={formStatus}
                  onChange={(e) => setFormStatus(e.target.value as "PUBLISHED" | "DRAFT")}
                  className="mt-1 w-full rounded-xl border border-slate-300 bg-white px-3 py-2 text-xs font-medium text-slate-800 focus:border-indigo-500 focus:outline-none"
                >
                  <option value="DRAFT">Bản nháp (DRAFT)</option>
                  <option value="PUBLISHED">Đã xuất bản (PUBLISHED)</option>
                </select>
              </div>
            </div>

            {/* Part-specific Media Section */}
            {(partReq.requiresImage || partReq.allowsOptionalImage || partReq.requiresAudio) && (
              <div className="grid gap-4 rounded-2xl border border-slate-200 bg-slate-50/70 p-4 sm:grid-cols-2">
                {(partReq.requiresImage || partReq.allowsOptionalImage) && (
                  <div>
                    <label htmlFor="qb-image-url" className="flex items-center gap-1.5 text-xs font-semibold text-slate-700">
                      <ImageIcon className="h-3.5 w-3.5 text-indigo-600" />
                      Hình ảnh {partReq.requiresImage ? <span className="text-rose-600">*</span> : "(tùy chọn)"}
                    </label>
                    <input
                      id="qb-image-url"
                      type="text"
                      value={formImageUrl}
                      onChange={(e) => setFormImageUrl(e.target.value)}
                      onBlur={() => setTouched((t) => ({ ...t, imageUrl: true }))}
                      placeholder="https://... hoặc /api/media-assets/..."
                      className="mt-1 w-full rounded-xl border border-slate-300 bg-white px-3 py-2 text-xs text-slate-800 focus:border-indigo-500 focus:outline-none"
                    />
                    <input
                      type="file"
                      accept="image/png,image/jpeg,image/webp"
                      aria-label="Tải ảnh lên"
                      onChange={(e) => void handleMediaFileUpload("image", e.target.files?.[0] ?? null)}
                      className="mt-1.5 block w-full text-[11px] text-slate-600 file:mr-2 file:rounded-lg file:border-0 file:bg-indigo-50 file:px-2.5 file:py-1 file:text-[11px] file:font-semibold file:text-indigo-700"
                    />
                    {imageFile && <p className="mt-0.5 text-[11px] text-emerald-700">Đã tải: {imageFile.name}</p>}
                    {uploadErrors.image && <p className="mt-0.5 text-[11px] text-rose-600">{uploadErrors.image}</p>}
                    {showError("imageUrl") && <p className="mt-0.5 text-[11px] text-rose-600">{showError("imageUrl")}</p>}
                  </div>
                )}

                {partReq.requiresAudio && (
                  <div>
                    <label htmlFor="qb-audio-url" className="flex items-center gap-1.5 text-xs font-semibold text-slate-700">
                      <Volume2 className="h-3.5 w-3.5 text-indigo-600" />
                      Âm thanh <span className="text-rose-600">*</span>
                    </label>
                    <input
                      id="qb-audio-url"
                      type="text"
                      value={formAudioUrl}
                      onChange={(e) => setFormAudioUrl(e.target.value)}
                      onBlur={() => setTouched((t) => ({ ...t, audioUrl: true }))}
                      placeholder="https://... hoặc /api/media-assets/..."
                      className="mt-1 w-full rounded-xl border border-slate-300 bg-white px-3 py-2 text-xs text-slate-800 focus:border-indigo-500 focus:outline-none"
                    />
                    <input
                      type="file"
                      accept="audio/mpeg,audio/wav,audio/mp4"
                      aria-label="Tải âm thanh lên"
                      onChange={(e) => void handleMediaFileUpload("audio", e.target.files?.[0] ?? null)}
                      className="mt-1.5 block w-full text-[11px] text-slate-600 file:mr-2 file:rounded-lg file:border-0 file:bg-indigo-50 file:px-2.5 file:py-1 file:text-[11px] file:font-semibold file:text-indigo-700"
                    />
                    {audioFile && <p className="mt-0.5 text-[11px] text-emerald-700">Đã tải: {audioFile.name}</p>}
                    {uploadErrors.audio && <p className="mt-0.5 text-[11px] text-rose-600">{uploadErrors.audio}</p>}
                    {showError("audioUrl") && <p className="mt-0.5 text-[11px] text-rose-600">{showError("audioUrl")}</p>}
                  </div>
                )}
              </div>
            )}

            {/* Passage / Bilingual Passage (Part 6 & 7) */}
            {partReq.requiresPassage && (
              <div className="grid gap-4 sm:grid-cols-2">
                <div>
                  <label htmlFor="qb-passage" className="block text-xs font-semibold text-slate-700">
                    Đoạn văn tiếng Anh (Passage) <span className="text-rose-600">*</span>
                  </label>
                  <textarea
                    id="qb-passage"
                    rows={4}
                    value={formPassage}
                    onChange={(e) => setFormPassage(e.target.value)}
                    onBlur={() => setTouched((t) => ({ ...t, passage: true }))}
                    className="mt-1 w-full rounded-xl border border-slate-300 px-3 py-2 text-xs text-slate-800 focus:border-indigo-500 focus:outline-none"
                  />
                  {showError("passage") && <p className="mt-1 text-[11px] text-rose-600">{showError("passage")}</p>}
                </div>
                <div>
                  <label htmlFor="qb-bilingual-passage" className="block text-xs font-semibold text-slate-700">
                    Bản dịch đoạn văn (Song ngữ)
                  </label>
                  <textarea
                    id="qb-bilingual-passage"
                    rows={4}
                    value={formBilingualPassage}
                    onChange={(e) => setFormBilingualPassage(e.target.value)}
                    className="mt-1 w-full rounded-xl border border-slate-300 px-3 py-2 text-xs text-slate-800 focus:border-indigo-500 focus:outline-none"
                  />
                </div>
              </div>
            )}

            {/* Transcript (Listening Parts 1-4) */}
            {partReq.allowsTranscript && (
              <div>
                <label htmlFor="qb-transcript" className="block text-xs font-semibold text-slate-700">
                  Lời thoại (Transcript)
                </label>
                <textarea
                  id="qb-transcript"
                  rows={2}
                  value={formTranscript}
                  onChange={(e) => setFormTranscript(e.target.value)}
                  placeholder="Nội dung audio để học viên đối chiếu sau khi làm bài..."
                  className="mt-1 w-full rounded-xl border border-slate-300 px-3 py-2 text-xs text-slate-800 focus:border-indigo-500 focus:outline-none"
                />
              </div>
            )}

            {/* Question Stem */}
            <div>
              <label htmlFor="qb-question-text" className="block text-xs font-semibold text-slate-700">
                Nội dung câu hỏi <span className="text-rose-600">*</span>
              </label>
              <textarea
                id="qb-question-text"
                rows={2}
                value={formQuestionText}
                onChange={(e) => setFormQuestionText(e.target.value)}
                onBlur={() => setTouched((t) => ({ ...t, questionText: true }))}
                className="mt-1 w-full rounded-xl border border-slate-300 px-3 py-2 text-xs text-slate-800 focus:border-indigo-500 focus:outline-none"
              />
              {showError("questionText") && <p className="mt-1 text-[11px] text-rose-600">{showError("questionText")}</p>}
            </div>

            {/* Options A-D + Correct Answer */}
            <div className="space-y-2.5">
              <div className="flex items-center justify-between">
                <span className="text-xs font-semibold text-slate-700">Các phương án trả lời & Đáp án đúng</span>
                <button
                  type="button"
                  onClick={() => setShowTranslations((v) => !v)}
                  className="text-xs font-semibold text-indigo-600 hover:underline"
                >
                  {showTranslations ? "Ẩn trường dịch thuật & bẫy" : "+ Hiện trường dịch thuật & bẫy"}
                </button>
              </div>

              <div className="grid gap-3 sm:grid-cols-2">
                {[
                  { key: "A", val: formOptA, setVal: setFormOptA, errKey: "optA", tr: optTransA, setTr: setOptTransA },
                  { key: "B", val: formOptB, setVal: setFormOptB, errKey: "optB", tr: optTransB, setTr: setOptTransB },
                  { key: "C", val: formOptC, setVal: setFormOptC, errKey: "optC", tr: optTransC, setTr: setOptTransC },
                  { key: "D", val: formOptD, setVal: setFormOptD, errKey: "optD", tr: optTransD, setTr: setOptTransD },
                ].map((opt) => (
                  <div
                    key={opt.key}
                    className={`rounded-xl border p-3 ${
                      formCorrectAnswer === opt.key ? "border-emerald-300 bg-emerald-50/40" : "border-slate-200 bg-white"
                    }`}
                  >
                    <div className="mb-1.5 flex items-center justify-between">
                      <label htmlFor={`qb-opt-${opt.key}`} className="text-xs font-bold text-slate-800">
                        Phương án {opt.key} {opt.key === "D" && formPart === "Part 2" ? "(tùy chọn)" : "*"}
                      </label>
                      <label className="inline-flex cursor-pointer items-center gap-1.5 text-xs font-medium text-emerald-800">
                        <input
                          type="radio"
                          name="qb-correct-answer"
                          checked={formCorrectAnswer === opt.key}
                          onChange={() => setFormCorrectAnswer(opt.key)}
                        />
                        Đáp án đúng
                      </label>
                    </div>
                    <input
                      id={`qb-opt-${opt.key}`}
                      type="text"
                      value={opt.val}
                      onChange={(e) => opt.setVal(e.target.value)}
                      onBlur={() => setTouched((t) => ({ ...t, [opt.errKey]: true }))}
                      className="w-full rounded-lg border border-slate-300 px-2.5 py-1.5 text-xs text-slate-800 focus:border-indigo-500 focus:outline-none"
                    />
                    {showError(opt.errKey) && <p className="mt-1 text-[11px] text-rose-600">{showError(opt.errKey)}</p>}
                    {showTranslations && (
                      <input
                        type="text"
                        value={opt.tr}
                        onChange={(e) => opt.setTr(e.target.value)}
                        placeholder={`Dịch phương án ${opt.key}...`}
                        className="mt-1.5 w-full rounded-lg border border-slate-200 bg-slate-50 px-2.5 py-1 text-[11px] text-slate-700 focus:border-indigo-400 focus:outline-none"
                      />
                    )}
                  </div>
                ))}
              </div>
              {showError("correctAnswer") && <p className="text-[11px] text-rose-600">{showError("correctAnswer")}</p>}
            </div>

            {/* Explanation + Tags */}
            <div className="grid gap-4 sm:grid-cols-2">
              <div>
                <label htmlFor="qb-explanation" className="block text-xs font-semibold text-slate-700">
                  Giải thích tiếng Việt
                </label>
                <textarea
                  id="qb-explanation"
                  rows={2}
                  value={formExplanation}
                  onChange={(e) => setFormExplanation(e.target.value)}
                  className="mt-1 w-full rounded-xl border border-slate-300 px-3 py-2 text-xs text-slate-800 focus:border-indigo-500 focus:outline-none"
                />
              </div>
              <div>
                <label htmlFor="qb-tags" className="block text-xs font-semibold text-slate-700">
                  Thẻ phân loại (phân cách bằng dấu phẩy)
                </label>
                <input
                  id="qb-tags"
                  type="text"
                  value={formTagsRaw}
                  onChange={(e) => setFormTagsRaw(e.target.value)}
                  placeholder="Ví dụ: grammar, passive-voice, ets-2022"
                  className="mt-1 w-full rounded-xl border border-slate-300 px-3 py-2 text-xs text-slate-800 focus:border-indigo-500 focus:outline-none"
                />
              </div>
            </div>

            {/* Translations & Trap Note */}
            {showTranslations && (
              <div className="grid gap-3 rounded-2xl border border-indigo-100 bg-indigo-50/40 p-4 sm:grid-cols-3">
                <div>
                  <label htmlFor="qb-q-trans" className="block text-xs font-semibold text-slate-700">
                    Dịch câu hỏi
                  </label>
                  <input
                    id="qb-q-trans"
                    type="text"
                    value={formQuestionTranslation}
                    onChange={(e) => setFormQuestionTranslation(e.target.value)}
                    className="mt-1 w-full rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs text-slate-800"
                  />
                </div>
                <div>
                  <label htmlFor="qb-trans" className="block text-xs font-semibold text-slate-700">
                    Dịch ngữ cảnh / tổng thể
                  </label>
                  <input
                    id="qb-trans"
                    type="text"
                    value={formTranslation}
                    onChange={(e) => setFormTranslation(e.target.value)}
                    className="mt-1 w-full rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs text-slate-800"
                  />
                </div>
                <div>
                  <label htmlFor="qb-trap" className="block text-xs font-semibold text-slate-700">
                    Lưu ý bẫy thường gặp
                  </label>
                  <input
                    id="qb-trap"
                    type="text"
                    value={formTrapNote}
                    onChange={(e) => setFormTrapNote(e.target.value)}
                    className="mt-1 w-full rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs text-slate-800"
                  />
                </div>
              </div>
            )}
          </form>

        {/* Footer */}
        <div className="flex items-center justify-end gap-2.5 border-t border-slate-200 bg-slate-50 px-5 py-3.5">
          <button
            type="button"
            onClick={onClose}
            disabled={isSaving}
            className="rounded-xl border border-slate-200 bg-white px-4 py-2 text-xs font-semibold text-slate-700 hover:bg-slate-100"
          >
            Hủy
          </button>
          <button
            type="submit"
            form="qb-edit-form"
            disabled={isSaving || isUploading}
            onClick={() => {
              if (mode === "preview") setMode("edit");
            }}
            className="rounded-xl bg-indigo-600 px-5 py-2 text-xs font-semibold text-white shadow-sm hover:bg-indigo-700 disabled:cursor-not-allowed disabled:opacity-50"
          >
            {isSaving ? "Đang lưu..." : isUploading ? "Đang tải media..." : editingQuestion ? "Lưu thay đổi" : "Tạo câu hỏi"}
          </button>
        </div>
      </div>
    </div>
  );
};

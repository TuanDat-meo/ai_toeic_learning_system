"use client";

import React, { useCallback, useEffect, useState } from "react";
import {
  AlertTriangle,
  CheckCircle2,
  GitBranch,
  Link2,
  Lock,
  Plus,
  Search,
  Trash2,
  X,
} from "lucide-react";
import {
  addQuestionVocabularyLink,
  bulkApproveQuestions,
  bulkUnapproveQuestions,
  createQuestionNewVersion,
  decideQuestionVocabularyLink,
  getQuestionDetailV2,
  getQuestionLinksV2,
  removeQuestionVocabularyLink,
  updateBankQuestion,
  type AdminQuestionRowDto,
  type QuestionDetailDto,
  type QuestionOptionDto,
  type QuestionSourceLinkDto,
} from "@/lib/api/question-bank-admin";
import {
  listAdminVocabWords,
  normalizeAdminApiError,
  type AdminVocabWordDto,
} from "@/lib/api/vocabulary-admin";
import {
  collectGroupQuestionIds,
  getApprovalBadgeMeta,
  getOriginDisplayLabel,
  getSourceStatusBadgeMeta,
  isQuestionLockConflictError,
  compareQuestionSourceValues,
  parseQuestionSourceMetadata,
} from "@/lib/question-bank-admin-helpers";

interface QuestionBankDetailDrawerProps {
  questionId: string | null;
  onClose: () => void;
  onSelectQuestionId: (id: string) => void;
  onNotify: (message: string) => void;
  onChanged: () => void;
}

function displaySourceValue(value: unknown): string {
  if (value == null) return "—";
  if (typeof value === "string") return value || "—";
  try {
    return JSON.stringify(value, null, 2) ?? "—";
  } catch {
    return String(value);
  }
}

function comparisonLabel(status: ReturnType<typeof compareQuestionSourceValues>, field: string): string {
  if (status === "MATCH") return "Khớp snapshot import";
  if (status === "FORMAT_ONLY") return "Khác dấu câu/định dạng — cần rà soát";
  if (status === "CONTENT_MISMATCH") return field === "correctAnswer" ? "Sai đáp án" : "Sai nội dung";
  return "Không thể xác minh";
}

const SourceComparisonPanel: React.FC<{
  source: QuestionSourceLinkDto;
  question: AdminQuestionRowDto;
}> = ({ source, question }) => {
  const metadata = parseQuestionSourceMetadata(source.sourceMetadata);
  const rawSnapshot = metadata?.originalSnapshot;
  const snapshot = rawSnapshot && typeof rawSnapshot === "object" && !Array.isArray(rawSnapshot)
    ? rawSnapshot as Record<string, unknown>
    : null;
  const currentOptions = Object.fromEntries(question.options.map((option) => [option.id, option.text]));
  const fields: Array<{ key: string; label: string; original?: unknown; current?: unknown }> = [
    { key: "questionText", label: "Nội dung câu hỏi", original: snapshot?.questionText, current: question.questionText },
    { key: "options", label: "Các phương án", original: snapshot?.options, current: currentOptions },
    { key: "correctAnswer", label: "Đáp án đúng", original: snapshot?.correctAnswer, current: question.correctAnswer },
    { key: "explanation", label: "Giải thích", original: snapshot?.explanation, current: question.explanation },
    { key: "translation", label: "Bản dịch", original: snapshot?.translation, current: question.questionTranslation || question.translation },
    { key: "transcript", label: "Transcript", original: snapshot?.transcript, current: question.transcript },
    { key: "passage", label: "Đoạn văn", original: snapshot?.passage, current: question.passage },
    { key: "audioFile", label: "Audio", original: snapshot?.audioFile ?? snapshot?.audioUrl, current: question.audioUrl },
    { key: "imageFile", label: "Hình ảnh", original: snapshot?.imageFile ?? snapshot?.imageUrl, current: question.imageUrl },
  ];

  return (
    <div className="mt-2 space-y-2 rounded-lg bg-slate-50 p-2.5">
      <div className="text-[11px] text-slate-600">
        <p><strong>Tài liệu:</strong> {String(metadata?.sourceDocumentTitle || metadata?.sourceDocumentName || "Chưa ghi nhận")}</p>
        <p><strong>Phiên bản:</strong> {String(metadata?.sourceDocumentVersion || "Không ghi nhận")} ·{" "}
          <strong>Part:</strong> {String(metadata?.sourcePart || question.part)} ·{" "}
          <strong>Câu:</strong> {String(metadata?.sourceQuestionNumber || source.sourceQuestionKey)} ·{" "}
          <strong>Trang/vị trí:</strong> {String(metadata?.sourcePage || metadata?.sourceLocation || "Không ghi nhận")}
        </p>
      </div>
      {!snapshot ? (
        <p className="text-[11px] text-amber-800">
          Không có snapshot nội dung gốc cho nguồn này; chưa thể đối chiếu độc lập với tài liệu gốc.
        </p>
      ) : (
        <>
          <p className="text-[11px] font-semibold text-amber-800">
            Snapshot chỉ ghi lại dữ liệu lúc import, không phải xác nhận đã đối chiếu với tài liệu gốc.
            Dấu câu khác biệt vẫn cần kiểm tra ngữ nghĩa.
          </p>
          <div className="space-y-2">
            {fields.map((field) => {
              const status = compareQuestionSourceValues(field.original, field.current);
              const isMedia = field.key === "audioFile" || field.key === "imageFile";
              return (
                <div key={field.key} className="rounded border border-slate-200 bg-white p-2">
                  <div className="mb-1 flex flex-wrap items-center justify-between gap-2 text-[10px]">
                    <strong>{field.label}</strong>
                    <span className={status === "CONTENT_MISMATCH" ? "text-rose-700" : status === "FORMAT_ONLY" || status === "UNVERIFIABLE" ? "text-amber-700" : "text-emerald-700"}>
                      {isMedia ? "Liên kết hiện tại — chưa xác minh tệp" : comparisonLabel(status, field.key)}
                    </span>
                  </div>
                  <div className="grid gap-2 md:grid-cols-2">
                    <div className="min-w-0">
                      <p className="text-[10px] font-semibold text-slate-500">Nguồn lúc import</p>
                      <pre className="whitespace-pre-wrap break-words text-[11px] text-slate-700">{displaySourceValue(field.original)}</pre>
                    </div>
                    <div className="min-w-0">
                      <p className="text-[10px] font-semibold text-slate-500">Question Bank hiện tại</p>
                      <pre className="whitespace-pre-wrap break-words text-[11px] text-slate-700">{displaySourceValue(field.current)}</pre>
                    </div>
                  </div>
                </div>
              );
            })}
          </div>
        </>
      )}
    </div>
  );
};

export const QuestionBankDetailDrawer: React.FC<QuestionBankDetailDrawerProps> = ({
  questionId,
  onClose,
  onSelectQuestionId,
  onNotify,
  onChanged,
}) => {
  const [detail, setDetail] = useState<QuestionDetailDto | null>(null);
  const [sourceLinks, setSourceLinks] = useState<QuestionSourceLinkDto[]>([]);
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [lockConflict, setLockConflict] = useState(false);

  // Form state
  const [questionText, setQuestionText] = useState("");
  const [passage, setPassage] = useState("");
  const [audioUrl, setAudioUrl] = useState("");
  const [imageUrl, setImageUrl] = useState("");
  const [correctAnswer, setCorrectAnswer] = useState("A");
  const [difficulty, setDifficulty] = useState("450-650");
  const [skill, setSkill] = useState("");
  const [explanation, setExplanation] = useState("");
  const [options, setOptions] = useState<QuestionOptionDto[]>([]);

  // Vocab search/add
  const [vocabKeyword, setVocabKeyword] = useState("");
  const [vocabResults, setVocabResults] = useState<AdminVocabWordDto[]>([]);
  const [vocabSearching, setVocabSearching] = useState(false);

  useEffect(() => {
    if (!questionId) return;
    const prevFocus = document.activeElement as HTMLElement | null;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose();
    };
    window.addEventListener("keydown", onKeyDown);
    return () => {
      window.removeEventListener("keydown", onKeyDown);
      prevFocus?.focus?.();
    };
  }, [questionId, onClose]);

  const loadDetail = useCallback(async (id: string) => {
    try {
      setLoading(true);
      setError(null);
      setLockConflict(false);
      const [res, links] = await Promise.all([
        getQuestionDetailV2(id),
        getQuestionLinksV2(id),
      ]);
      setDetail(res);
      setSourceLinks(links.sources);
      const q = res.question;
      setQuestionText(q.questionText || "");
      setPassage(q.passage || "");
      setAudioUrl(q.audioUrl || "");
      setImageUrl(q.imageUrl || "");
      setCorrectAnswer(q.correctAnswer || "A");
      setDifficulty(q.difficulty || "450-650");
      setSkill(q.skill || "");
      setExplanation(q.explanation || "");
      setOptions(q.options || []);
    } catch (err) {
      setError(normalizeAdminApiError(err).message);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (questionId) {
      void loadDetail(questionId);
    } else {
      setDetail(null);
      setSourceLinks([]);
    }
  }, [questionId, loadDetail]);

  if (!questionId) return null;

  const handleSave = async () => {
    if (!detail) return;
    try {
      setSaving(true);
      setError(null);
      setLockConflict(false);
      await updateBankQuestion(detail.question.id, {
        part: detail.question.part,
        questionText,
        status: detail.question.status,
        passage: passage.trim() || null,
        audioUrl: audioUrl.trim() || null,
        imageUrl: imageUrl.trim() || null,
        options: options.map((opt) => ({
          ...opt,
          isCorrect: opt.id.toUpperCase() === correctAnswer.toUpperCase(),
        })),
        correctAnswer,
        skill: skill.trim() || null,
        difficulty: difficulty.trim() || null,
        explanation: explanation.trim() || null,
      });
      onNotify("Đã lưu thay đổi câu hỏi.");
      onChanged();
      await loadDetail(detail.question.id);
    } catch (err) {
      const normalized = normalizeAdminApiError(err);
      setError(normalized.message);
      if (isQuestionLockConflictError(normalized.status, normalized.message)) {
        setLockConflict(true);
      }
    } finally {
      setSaving(false);
    }
  };

  const handleCreateNewVersion = async () => {
    if (!detail) return;
    try {
      setSaving(true);
      const created = await createQuestionNewVersion(detail.question.id);
      onNotify(`Đã tạo phiên bản mới #${created.id} (v${created.version}).`);
      onChanged();
      onSelectQuestionId(created.id);
    } catch (err) {
      setError(normalizeAdminApiError(err).message);
    } finally {
      setSaving(false);
    }
  };

  const handleApproveReject = async (approve: boolean, ids: string[]) => {
    const action = approve ? "duyệt" : "đưa về nháp";
    if (!window.confirm(
      `Bạn sắp ${action} ${ids.length} câu hỏi. ` +
      (approve
        ? "Câu thiếu nội dung/đáp án/options/media, câu trùng hoặc phiên bản cũ sẽ bị từ chối."
        : "Câu đang bị khóa không thể chuyển về nháp.") +
      " Tiếp tục?",
    )) return;
    try {
      setSaving(true);
      const res = approve ? await bulkApproveQuestions(ids) : await bulkUnapproveQuestions(ids);
      onNotify(
        `${approve ? "Đã duyệt" : "Đã đưa về nháp"}: ${res.successCount} thành công, ${res.skippedCount} bỏ qua, ${res.failedCount} lỗi.`,
      );
      onChanged();
      if (detail) await loadDetail(detail.question.id);
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    } finally {
      setSaving(false);
    }
  };

  const handleSearchVocab = async () => {
    if (!vocabKeyword.trim()) return;
    try {
      setVocabSearching(true);
      const res = await listAdminVocabWords({ keyword: vocabKeyword.trim(), page: 0, size: 8 });
      setVocabResults(res.items);
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    } finally {
      setVocabSearching(false);
    }
  };

  const handleAddVocab = async (vocabularyId: string) => {
    if (!detail) return;
    try {
      await addQuestionVocabularyLink(detail.question.id, vocabularyId);
      onNotify("Đã gắn liên kết từ vựng thủ công.");
      onChanged();
      await loadDetail(detail.question.id);
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    }
  };

  const handleRemoveVocab = async (vocabularyId: string) => {
    if (!detail) return;
    try {
      await removeQuestionVocabularyLink(detail.question.id, vocabularyId);
      onNotify("Đã gỡ liên kết từ vựng (không tự hồi sinh).");
      onChanged();
      await loadDetail(detail.question.id);
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    }
  };

  const handleDecideVocab = async (vocabularyId: string, decision: "confirm" | "reject") => {
    if (!detail) return;
    try {
      await decideQuestionVocabularyLink(detail.question.id, vocabularyId, decision);
      onNotify(decision === "confirm" ? "Đã xác nhận liên kết từ vựng." : "Đã từ chối liên kết từ vựng.");
      onChanged();
      await loadDetail(detail.question.id);
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    }
  };

  const q = detail?.question;
  const approvalMeta = getApprovalBadgeMeta(q?.approvalStatus);
  const sourceMeta = getSourceStatusBadgeMeta(q?.sourceStatus);

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-labelledby="qb-drawer-title"
      className="fixed inset-0 z-50 flex justify-end bg-slate-900/40 backdrop-blur-[1px]"
    >
      <div className="h-full w-full max-w-3xl overflow-y-auto bg-white shadow-2xl border-l border-slate-200 p-6 pb-24 space-y-5">
        <div className="flex items-start justify-between gap-3 border-b border-slate-200 pb-4">
          <div>
            <p className="text-xs font-mono text-slate-500">
              #{questionId} {q?.code ? `· ${q.code}` : ""}
            </p>
            <h2 id="qb-drawer-title" className="text-lg font-bold text-slate-900 mt-0.5">
              Chi tiết câu hỏi {q ? `(${q.part})` : ""}
            </h2>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="p-2 rounded-xl hover:bg-slate-100 text-slate-500 cursor-pointer"
            aria-label="Đóng"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {loading && <div className="text-sm text-slate-500 py-8 text-center">Đang tải chi tiết...</div>}

        {!loading && detail && q && (
          <>
            {/* Badges & quick actions */}
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex flex-wrap items-center gap-1.5 text-xs font-semibold">
                <span className={`px-2.5 py-1 rounded-full ${approvalMeta.className}`}>
                  {approvalMeta.label}
                </span>
                <span className="px-2.5 py-1 rounded-full bg-slate-100 text-slate-700">
                  {getOriginDisplayLabel(q.origin)}
                </span>
                <span className={`px-2.5 py-1 rounded-full ${sourceMeta.className}`}>
                  {sourceMeta.label}
                </span>
                <span className="px-2.5 py-1 rounded-full bg-indigo-50 text-indigo-700">
                  v{q.version} {q.isCurrent ? "(Hiện hành)" : "(Cũ)"}
                </span>
                {q.editedByAdmin && (
                  <span className="px-2.5 py-1 rounded-full bg-purple-100 text-purple-700">
                    Admin đã chỉnh
                  </span>
                )}
                {q.locked && (
                  <span
                    className="inline-flex items-center gap-1 px-2.5 py-1 rounded-full bg-rose-100 text-rose-700"
                    title={q.lockReason || "Câu hỏi đang bị khóa"}
                  >
                    <Lock className="w-3.5 h-3.5" /> Đang khóa
                  </span>
                )}
              </div>

              <div className="flex items-center gap-2">
                {q.approvalStatus !== "APPROVED" ? (
                  <button
                    type="button"
                    disabled={saving}
                    onClick={() => void handleApproveReject(true, [q.id])}
                    className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl bg-emerald-600 text-white text-xs font-semibold hover:bg-emerald-700 cursor-pointer"
                  >
                    <CheckCircle2 className="w-3.5 h-3.5" /> Duyệt câu này
                  </button>
                ) : (
                  <button
                    type="button"
                    disabled={saving}
                    onClick={() => void handleApproveReject(false, [q.id])}
                    className="px-3 py-1.5 rounded-xl border border-amber-300 bg-amber-50 text-amber-800 text-xs font-semibold hover:bg-amber-100 cursor-pointer"
                  >
                    Đưa về nháp
                  </button>
                )}
                <button
                  type="button"
                  disabled={saving}
                  onClick={() => void handleCreateNewVersion()}
                  className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl border border-slate-300 bg-white text-slate-700 text-xs font-semibold hover:bg-slate-50 cursor-pointer"
                >
                  <GitBranch className="w-3.5 h-3.5" /> Tạo phiên bản mới
                </button>
              </div>
            </div>

            {/* Lock warning */}
            {(q.locked || lockConflict) && (
              <div className="rounded-xl border border-rose-200 bg-rose-50 p-3 text-xs text-rose-800 space-y-1.5">
                <p className="font-semibold flex items-center gap-1.5">
                  <Lock className="w-4 h-4" />
                  Câu hỏi đang bị khóa (thuộc đề đã xuất bản hoặc đã có bài làm học viên).
                </p>
                <p>
                  Không thể sửa nội dung trực tiếp hoặc xóa mềm. Hãy bấm{" "}
                  <strong>Tạo phiên bản mới</strong> để chỉnh sửa trên bản mới mà không làm sai lệch
                  kết quả thi cũ.
                </p>
              </div>
            )}

            {error && (
              <div className="rounded-xl border border-rose-200 bg-rose-50 p-3 text-xs text-rose-700 font-medium">
                {error}
              </div>
            )}

            {/* Edit Form */}
            <div className="space-y-3 rounded-2xl border border-slate-200 p-4 bg-slate-50/50 text-xs">
              <label className="block">
                <span className="font-semibold text-slate-700">Nội dung câu hỏi</span>
                <textarea
                  rows={3}
                  disabled={q.locked}
                  value={questionText}
                  onChange={(e) => setQuestionText(e.target.value)}
                  className="mt-1 w-full rounded-xl border border-slate-200 bg-white px-3 py-2 disabled:bg-slate-100"
                />
              </label>

              {(passage || q.part === "Part 6" || q.part === "Part 7") && (
                <label className="block">
                  <span className="font-semibold text-slate-700">Đoạn văn (Passage)</span>
                  <textarea
                    rows={4}
                    disabled={q.locked}
                    value={passage}
                    onChange={(e) => setPassage(e.target.value)}
                    className="mt-1 w-full rounded-xl border border-slate-200 bg-white px-3 py-2 disabled:bg-slate-100"
                  />
                </label>
              )}

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                {options.map((opt, idx) => (
                  <label key={opt.id} className="block">
                    <span className="font-semibold text-slate-700">Đáp án {opt.id}</span>
                    <input
                      type="text"
                      disabled={q.locked}
                      value={opt.text}
                      onChange={(e) => {
                        const next = [...options];
                        next[idx] = { ...opt, text: e.target.value };
                        setOptions(next);
                      }}
                      className="mt-1 w-full rounded-xl border border-slate-200 bg-white px-3 py-1.5 disabled:bg-slate-100"
                    />
                  </label>
                ))}
              </div>

              <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                <label className="block">
                  <span className="font-semibold text-slate-700">Đáp án đúng</span>
                  <select
                    disabled={q.locked}
                    value={correctAnswer}
                    onChange={(e) => setCorrectAnswer(e.target.value)}
                    className="mt-1 w-full rounded-xl border border-slate-200 bg-white px-3 py-1.5 disabled:bg-slate-100"
                  >
                    {options.map((opt) => (
                      <option key={opt.id} value={opt.id}>
                        {opt.id}
                      </option>
                    ))}
                  </select>
                </label>
                <label className="block">
                  <span className="font-semibold text-slate-700">Mức độ</span>
                  <input
                    type="text"
                    disabled={q.locked}
                    value={difficulty}
                    onChange={(e) => setDifficulty(e.target.value)}
                    className="mt-1 w-full rounded-xl border border-slate-200 bg-white px-3 py-1.5 disabled:bg-slate-100"
                  />
                </label>
                <label className="block">
                  <span className="font-semibold text-slate-700">Kỹ năng</span>
                  <input
                    type="text"
                    disabled={q.locked}
                    value={skill}
                    onChange={(e) => setSkill(e.target.value)}
                    className="mt-1 w-full rounded-xl border border-slate-200 bg-white px-3 py-1.5 disabled:bg-slate-100"
                  />
                </label>
              </div>

              <label className="block">
                <span className="font-semibold text-slate-700">Giải thích</span>
                <textarea
                  rows={2}
                  disabled={q.locked}
                  value={explanation}
                  onChange={(e) => setExplanation(e.target.value)}
                  className="mt-1 w-full rounded-xl border border-slate-200 bg-white px-3 py-2 disabled:bg-slate-100"
                />
              </label>

              {!q.locked && (
                <div className="flex justify-end">
                  <button
                    type="button"
                    disabled={saving}
                    onClick={() => void handleSave()}
                    className="px-4 py-2 rounded-xl bg-blue-600 text-white font-semibold hover:bg-blue-700 disabled:opacity-50 cursor-pointer"
                  >
                    {saving ? "Đang lưu..." : "Lưu thay đổi"}
                  </button>
                </div>
              )}
            </div>

            {/* Source & Lock Tests */}
            <div className="grid grid-cols-1 md:grid-cols-2 gap-4 text-xs">
              <div className="rounded-2xl border border-slate-200 p-4 space-y-2">
                <h3 className="font-bold text-slate-800">Nguồn & Chuỗi phiên bản</h3>
                <p className="text-slate-600">
                  Nguồn: <span className="font-mono">{q.sourceType || "N/A"}</span> /{" "}
                  <span className="font-mono break-all">{q.sourceId || "N/A"}</span> (item:{" "}
                  <span className="font-mono">{q.sourceItemKey || "N/A"}</span>)
                </p>
                <div className="space-y-1">
                  <p className="font-semibold text-slate-700">Các nguồn gắn với câu ({sourceLinks.length})</p>
                  {sourceLinks.length === 0 ? (
                    <p className="text-slate-500">Không có bản ghi nguồn mở rộng.</p>
                  ) : sourceLinks.map((source) => (
                    <div key={`${source.sourceType}:${source.sourceId}:${source.sourceQuestionKey}`}
                      className="rounded-lg border border-slate-200 px-2.5 py-1.5">
                      <p className="font-mono break-all">{source.sourceType} · {source.sourceId}</p>
                      <p className="text-slate-500">
                        {source.origin} / {source.sourceQuestionKey} · {source.sourceStatus}
                      </p>
                      <p className="text-[10px] text-slate-400">Đồng bộ: {source.syncedAt}</p>
                      <SourceComparisonPanel source={source} question={q} />
                    </div>
                  ))}
                </div>
                <div className="space-y-1">
                  {detail.versionChain.map((v) => (
                    <button
                      key={v.id}
                      type="button"
                      onClick={() => onSelectQuestionId(v.id)}
                      className={`w-full text-left px-2.5 py-1.5 rounded-lg border flex items-center justify-between cursor-pointer ${
                        v.id === q.id
                          ? "border-blue-400 bg-blue-50 text-blue-800 font-semibold"
                          : "border-slate-200 hover:bg-slate-50"
                      }`}
                    >
                      <span>
                        #{v.id} · v{v.version} {v.current ? "(hiện hành)" : ""}
                      </span>
                      <span>{v.approvalStatus}</span>
                    </button>
                  ))}
                </div>
              </div>

              <div className="rounded-2xl border border-slate-200 p-4 space-y-2">
                <h3 className="font-bold text-slate-800">
                  Đề thi thử đang dùng ({detail.lockTests.length})
                </h3>
                {detail.lockTests.length === 0 ? (
                  <p className="text-slate-500">Chưa gắn vào đề thi thử nào.</p>
                ) : (
                  <div className="space-y-1.5">
                    {detail.lockTests.map((t) => (
                      <div
                        key={t.id}
                        className="rounded-lg border border-slate-200 px-2.5 py-1.5 flex items-center justify-between"
                      >
                        <div>
                          <p className="font-semibold text-slate-800">{t.title}</p>
                          <p className="text-[11px] text-slate-500">
                            Đề #{t.id} · {t.attemptCount} lượt làm
                          </p>
                        </div>
                        <span className="px-2 py-0.5 rounded bg-slate-100 font-semibold">
                          {t.status}
                        </span>
                      </div>
                    ))}
                  </div>
                )}
              </div>
            </div>

            {/* Stimulus Group */}
            {detail.stimulus && detail.groupQuestions.length > 0 && (
              <div className="rounded-2xl border border-slate-200 p-4 space-y-2 text-xs">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h3 className="font-bold text-slate-800">
                    Nhóm Stimulus #{detail.stimulus.id} ({detail.groupQuestions.length} câu)
                  </h3>
                  <div className="flex items-center gap-2">
                    <button
                      type="button"
                      disabled={saving}
                      onClick={() =>
                        void handleApproveReject(true, collectGroupQuestionIds(detail.groupQuestions))
                      }
                      className="px-2.5 py-1 rounded-lg bg-emerald-600 text-white font-semibold hover:bg-emerald-700 cursor-pointer"
                    >
                      Duyệt cả nhóm
                    </button>
                    <button
                      type="button"
                      disabled={saving}
                      onClick={() =>
                        void handleApproveReject(false, collectGroupQuestionIds(detail.groupQuestions))
                      }
                      className="px-2.5 py-1 rounded-lg border border-amber-300 bg-amber-50 text-amber-800 font-semibold hover:bg-amber-100 cursor-pointer"
                    >
                      Đưa nhóm về nháp
                    </button>
                  </div>
                </div>
                <div className="grid grid-cols-1 gap-1.5">
                  {detail.groupQuestions.map((gq) => (
                    <button
                      key={gq.id}
                      type="button"
                      onClick={() => onSelectQuestionId(gq.id)}
                      className={`text-left px-3 py-1.5 rounded-lg border flex items-center justify-between cursor-pointer ${
                        gq.id === q.id
                          ? "border-blue-400 bg-blue-50 font-semibold"
                          : "border-slate-200 hover:bg-slate-50"
                      }`}
                    >
                      <span className="truncate pr-2">
                        #{gq.id} · {gq.questionText}
                      </span>
                      <span className="shrink-0 text-[11px]">{gq.approvalStatus}</span>
                    </button>
                  ))}
                </div>
              </div>
            )}

            {/* Vocabulary Links */}
            <div className="rounded-2xl border border-slate-200 p-4 space-y-3 text-xs">
              <div className="flex items-center justify-between">
                <h3 className="font-bold text-slate-800 flex items-center gap-1.5">
                  <Link2 className="w-4 h-4 text-blue-600" />
                  Từ vựng liên kết ({detail.vocabularyLinks.length})
                </h3>
              </div>

              {detail.vocabularyLinks.length === 0 ? (
                <p className="text-slate-500">Chưa có từ vựng nào liên kết với câu hỏi này.</p>
              ) : (
                <div className="space-y-1.5">
                  {detail.vocabularyLinks.map((vl) => (
                    <div
                      key={vl.vocabularyId}
                      className="rounded-xl border border-slate-200 px-3 py-2 flex items-center justify-between gap-2"
                    >
                      <div className="space-y-0.5">
                        <div className="flex flex-wrap items-center gap-1.5">
                          <a
                            href={`/admin/content/vocabulary?keyword=${encodeURIComponent(vl.word)}`}
                            className="font-bold text-blue-700 hover:underline"
                          >
                            {vl.word}
                          </a>
                          {vl.partOfSpeech && (
                            <span className="text-slate-500">({vl.partOfSpeech})</span>
                          )}
                          <span className="px-1.5 py-0.5 rounded bg-indigo-50 text-indigo-700 font-semibold">
                            {vl.linkSource}
                          </span>
                          {vl.approvalStatus !== "APPROVED" && (
                            <span className="px-1.5 py-0.5 rounded bg-amber-100 text-amber-800 font-semibold">
                              Từ {vl.approvalStatus}
                            </span>
                          )}
                        </div>
                        {vl.meaning && <p className="text-slate-600">{vl.meaning}</p>}
                      </div>
                      <div className="flex items-center gap-1">
                        {!vl.confirmedByAdmin && (
                          <>
                            <button type="button"
                              onClick={() => void handleDecideVocab(vl.vocabularyId, "confirm")}
                              className="p-1.5 rounded-lg text-emerald-700 hover:bg-emerald-50 cursor-pointer"
                              title="Xác nhận liên kết từ vựng">
                              <CheckCircle2 className="w-4 h-4" />
                            </button>
                            <button type="button"
                              onClick={() => void handleDecideVocab(vl.vocabularyId, "reject")}
                              className="p-1.5 rounded-lg text-amber-700 hover:bg-amber-50 cursor-pointer"
                              title="Từ chối liên kết từ vựng">
                              <X className="w-4 h-4" />
                            </button>
                          </>
                        )}
                        <button
                          type="button"
                          onClick={() => void handleRemoveVocab(vl.vocabularyId)}
                          className="p-1.5 rounded-lg text-rose-600 hover:bg-rose-50 cursor-pointer"
                          title="Gỡ liên kết (sẽ không tự hồi sinh)"
                        >
                          <Trash2 className="w-4 h-4" />
                        </button>
                      </div>
                    </div>
                  ))}
                </div>
              )}

              {/* Search & Add Manual Vocab */}
              <div className="pt-2 border-t border-slate-200 space-y-2">
                <div className="flex gap-2">
                  <div className="relative flex-1">
                    <Search className="w-3.5 h-3.5 text-slate-400 absolute left-3 top-2.5" />
                    <input
                      type="text"
                      value={vocabKeyword}
                      onChange={(e) => setVocabKeyword(e.target.value)}
                      onKeyDown={(e) => {
                        if (e.key === "Enter") void handleSearchVocab();
                      }}
                      placeholder="Tìm từ vựng để gắn thủ công..."
                      className="w-full pl-8 pr-3 py-1.5 rounded-xl border border-slate-200"
                    />
                  </div>
                  <button
                    type="button"
                    disabled={vocabSearching}
                    onClick={() => void handleSearchVocab()}
                    className="px-3 py-1.5 rounded-xl bg-slate-800 text-white font-semibold hover:bg-slate-900 cursor-pointer"
                  >
                    {vocabSearching ? "Đang tìm..." : "Tìm từ"}
                  </button>
                </div>
                {vocabResults.length > 0 && (
                  <div className="grid grid-cols-1 sm:grid-cols-2 gap-1.5">
                    {vocabResults.map((w) => (
                      <button
                        key={w.id}
                        type="button"
                        onClick={() => void handleAddVocab(w.id)}
                        className="flex items-center justify-between px-2.5 py-1.5 rounded-lg border border-slate-200 hover:bg-blue-50 text-left cursor-pointer"
                      >
                        <span className="truncate">
                          <strong>{w.word}</strong> · {w.meaning}
                        </span>
                        <Plus className="w-3.5 h-3.5 text-blue-600 shrink-0" />
                      </button>
                    ))}
                  </div>
                )}
              </div>
            </div>

            {/* Same-hash Duplicates */}
            {detail.sameHashQuestions.length > 0 && (
              <div className="rounded-2xl border border-amber-200 bg-amber-50/50 p-4 space-y-2 text-xs">
                <h3 className="font-bold text-amber-900 flex items-center gap-1.5">
                  <AlertTriangle className="w-4 h-4" />
                  Câu hỏi khác có cùng content_hash ({detail.sameHashQuestions.length})
                </h3>
                <div className="space-y-1">
                  {detail.sameHashQuestions.map((sq) => (
                    <button
                      key={sq.id}
                      type="button"
                      onClick={() => onSelectQuestionId(sq.id)}
                      className="w-full text-left px-3 py-1.5 rounded-lg border border-amber-200 bg-white hover:bg-amber-50 flex items-center justify-between cursor-pointer"
                    >
                      <span className="truncate pr-2">
                        #{sq.id} · {getOriginDisplayLabel(sq.origin)} · {sq.questionText}
                      </span>
                      <span className="shrink-0 font-semibold">{sq.approvalStatus}</span>
                    </button>
                  ))}
                </div>
              </div>
            )}
          </>
        )}
      </div>
    </div>
  );
};

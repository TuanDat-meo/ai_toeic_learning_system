"use client";

import React, { useCallback, useEffect, useState } from "react";
import { CheckCircle2, Info, Layers, Lock, Save } from "lucide-react";
import {
  bulkApproveQuestions,
  bulkUnapproveQuestions,
  getStimulusDetailV2,
  listStimuliV2,
  updateStimulusGroup,
  type StimulusDetailDto,
  type StimulusGroupSummaryDto,
} from "@/lib/api/question-bank-admin";
import { normalizeAdminApiError } from "@/lib/api/vocabulary-admin";
import {
  collectGroupQuestionIds,
  isQuestionLockConflictError,
} from "@/lib/question-bank-admin-helpers";

interface QuestionBankStimuliTabProps {
  refreshTrigger: number;
  onNotify: (message: string) => void;
  onContentChanged: () => void;
}

export const QuestionBankStimuliTab: React.FC<QuestionBankStimuliTabProps> = ({
  refreshTrigger,
  onNotify,
  onContentChanged,
}) => {
  const [part, setPart] = useState("ALL");
  const [page, setPage] = useState(0);
  const [items, setItems] = useState<StimulusGroupSummaryDto[]>([]);
  const [totalPages, setTotalPages] = useState(1);
  const [totalItems, setTotalItems] = useState(0);
  const [loading, setLoading] = useState(true);

  const [selectedDetail, setSelectedDetail] = useState<StimulusDetailDto | null>(null);
  const [editPassage, setEditPassage] = useState("");
  const [editPassages, setEditPassages] = useState<{ label?: string; content: string; textVi?: string }[]>([]);
  const [editAudioUrl, setEditAudioUrl] = useState("");
  const [editTranscript, setEditTranscript] = useState("");
  const [saving, setSaving] = useState(false);

  const loadStimuli = useCallback(async () => {
    try {
      setLoading(true);
      const res = await listStimuliV2({ part, page, size: 12 });
      setItems(res.items);
      setTotalPages(Math.max(1, res.totalPages));
      setTotalItems(res.totalItems);
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    } finally {
      setLoading(false);
    }
  }, [part, page, onNotify]);

  useEffect(() => {
    void loadStimuli();
  }, [loadStimuli, refreshTrigger]);

  const openGroup = async (stimulusId: string) => {
    try {
      const d = await getStimulusDetailV2(stimulusId);
      setSelectedDetail(d);
      setEditPassage(d.stimulus.passage || "");
      setEditPassages(d.stimulus.passages || []);
      setEditAudioUrl(d.stimulus.audioUrl || "");
      setEditTranscript(d.stimulus.transcript || "");
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    }
  };

  const handleSaveStimulus = async () => {
    if (!selectedDetail) return;
    try {
      setSaving(true);
      const passageText = editPassages.length > 0
        ? editPassages.map((passage, index) =>
            `${passage.label || `Văn bản ${index + 1}`}\n${passage.content}`,
          ).join("\n\n")
        : editPassage.trim();
      await updateStimulusGroup(selectedDetail.stimulus.id, {
        passage: passageText || null,
        passages: editPassages.length > 0 ? editPassages : null,
        audioUrl: editAudioUrl.trim() || null,
        imageUrl: selectedDetail.stimulus.imageUrl,
        transcript: editTranscript.trim() || null,
      });
      onNotify("Đã cập nhật nội dung dùng chung của nhóm.");
      onContentChanged();
      await openGroup(selectedDetail.stimulus.id);
      await loadStimuli();
    } catch (err) {
      const normalized = normalizeAdminApiError(err);
      if (isQuestionLockConflictError(normalized.status, normalized.message)) {
        onNotify("Nhóm có câu hỏi đang bị khóa — không thể cập nhật trực tiếp.");
      } else {
        onNotify(normalized.message);
      }
    } finally {
      setSaving(false);
    }
  };

  const handleGroupApproval = async (approve: boolean) => {
    if (!selectedDetail) return;
    const ids = collectGroupQuestionIds(selectedDetail.questions);
    if (ids.length === 0) return;
    try {
      setSaving(true);
      const res = approve ? await bulkApproveQuestions(ids) : await bulkUnapproveQuestions(ids);
      onNotify(
        `${approve ? "Đã duyệt cả nhóm" : "Đã đưa cả nhóm về nháp"}: ${res.successCount}/${res.total} câu.`,
      );
      onContentChanged();
      await openGroup(selectedDetail.stimulus.id);
      await loadStimuli();
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between gap-2">
        <select
          value={part}
          onChange={(e) => {
            setPart(e.target.value);
            setPage(0);
          }}
          className="text-xs rounded-xl border border-slate-200 bg-white px-3 py-2"
        >
          <option value="ALL">Tất cả Part có nhóm</option>
          <option value="PART_3">Part 3</option>
          <option value="PART_4">Part 4</option>
          <option value="PART_6">Part 6</option>
          <option value="PART_7">Part 7</option>
        </select>
        <span className="text-xs text-slate-500">{totalItems} nhóm stimulus</span>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        {/* List */}
        <div className="space-y-2">
          {loading ? (
            <div className="p-6 text-center text-xs text-slate-500 rounded-2xl border border-slate-200 bg-white">
              Đang tải danh sách nhóm...
            </div>
          ) : items.length === 0 ? (
            <div className="p-6 text-center text-xs text-slate-500 rounded-2xl border border-slate-200 bg-white">
              Chưa có nhóm stimulus nào.
            </div>
          ) : (
            items.map((s) => (
              <button
                key={s.id}
                type="button"
                onClick={() => void openGroup(s.id)}
                className={`w-full text-left rounded-2xl border p-3.5 text-xs space-y-1.5 cursor-pointer ${
                  selectedDetail?.stimulus.id === s.id
                    ? "border-blue-500 bg-blue-50/40"
                    : "border-slate-200 bg-white hover:bg-slate-50"
                }`}
              >
                <div className="flex items-center justify-between gap-2">
                  <span className="inline-flex items-center gap-1 font-bold text-slate-900">
                    <Layers className="w-3.5 h-3.5 text-blue-600" />
                    Nhóm #{s.id} · {s.part}
                  </span>
                  <div className="flex items-center gap-1.5">
                    {s.anyLocked && (
                      <span className="inline-flex items-center gap-0.5 px-2 py-0.5 rounded-full bg-rose-100 text-rose-700 font-semibold">
                        <Lock className="w-3 h-3" /> Khóa
                      </span>
                    )}
                    <span className="px-2 py-0.5 rounded-full bg-slate-100 text-slate-700 font-semibold">
                      {s.approvedCount}/{s.questionCount} đã duyệt
                    </span>
                  </div>
                </div>
                <p className="text-slate-600 line-clamp-2">
                  {s.passages?.length
                    ? `${s.passages.length} đoạn văn · ${s.passages[0].content}`
                    : s.passage || s.transcript || s.audioUrl || "(Nhóm media)"}
                </p>
              </button>
            ))
          )}

          <div className="flex items-center justify-between text-xs text-slate-600 pt-1">
            <span>
              Trang {page + 1} / {totalPages}
            </span>
            <div className="flex gap-2">
              <button
                type="button"
                disabled={page <= 0}
                onClick={() => setPage((p) => Math.max(0, p - 1))}
                className="px-3 py-1 rounded-xl border border-slate-200 bg-white disabled:opacity-40 cursor-pointer"
              >
                Trước
              </button>
              <button
                type="button"
                disabled={page + 1 >= totalPages}
                onClick={() => setPage((p) => p + 1)}
                className="px-3 py-1 rounded-xl border border-slate-200 bg-white disabled:opacity-40 cursor-pointer"
              >
                Sau
              </button>
            </div>
          </div>
        </div>

        {/* Detail */}
        <div className="rounded-2xl border border-slate-200 bg-white p-4 text-xs space-y-3">
          {!selectedDetail ? (
            <div className="py-12 text-center text-slate-500">
              Chọn một nhóm bên trái để xem câu hỏi con và chỉnh sửa ngữ liệu dùng chung.
            </div>
          ) : (
            <>
              <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-200 pb-3">
                <h3 className="font-bold text-slate-900">
                  Nhóm #{selectedDetail.stimulus.id} ({selectedDetail.questions.length} câu con)
                </h3>
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    disabled={saving}
                    onClick={() => void handleGroupApproval(true)}
                    className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-emerald-600 text-white font-semibold hover:bg-emerald-700 cursor-pointer"
                  >
                    <CheckCircle2 className="w-3.5 h-3.5" /> Duyệt cả nhóm
                  </button>
                  <button
                    type="button"
                    disabled={saving}
                    onClick={() => void handleGroupApproval(false)}
                    className="px-2.5 py-1 rounded-lg border border-amber-300 bg-amber-50 text-amber-800 font-semibold hover:bg-amber-100 cursor-pointer"
                  >
                    Đưa về nháp
                  </button>
                </div>
              </div>

              {selectedDetail.stimulus.anyLocked && (
                <div className="rounded-xl border border-rose-200 bg-rose-50 p-3 text-rose-800 flex items-start gap-2">
                  <Info className="w-4 h-4 shrink-0 mt-0.5" />
                  <p>
                    <strong>Đang khóa:</strong> câu thuộc đề đã xuất bản hoặc đã có bài làm. Đây là khóa bảo vệ
                    dữ liệu, không phải trạng thái duyệt; không thể sửa ngữ liệu nhóm trực tiếp. Khi sửa câu hỏi,
                    hệ thống tạo phiên bản mới để giữ nguyên đề và lịch sử làm bài.
                  </p>
                </div>
              )}

              {editPassages.length > 0 ? (
                <div className="space-y-2">
                  <span className="font-semibold text-slate-700">Các đoạn văn của stimulus</span>
                  {editPassages.map((passage, index) => (
                    <label className="block" key={`${passage.label || "passage"}-${index}`}>
                      <span className="text-slate-600">
                        {passage.label || `Văn bản ${index + 1}`}
                      </span>
                      <textarea
                        rows={4}
                        disabled={selectedDetail.stimulus.anyLocked}
                        value={passage.content}
                        onChange={(event) => {
                          const content = event.target.value;
                          setEditPassages((current) =>
                            current.map((item, itemIndex) =>
                              itemIndex === index ? { ...item, content } : item,
                            ),
                          );
                        }}
                        className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 disabled:bg-slate-100"
                      />
                    </label>
                  ))}
                </div>
              ) : (
                <label className="block">
                  <span className="font-semibold text-slate-700">Đoạn văn dùng chung</span>
                  <textarea
                    rows={5}
                    disabled={selectedDetail.stimulus.anyLocked}
                    value={editPassage}
                    onChange={(e) => setEditPassage(e.target.value)}
                    className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 disabled:bg-slate-100"
                  />
                </label>
              )}

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                <label className="block">
                  <span className="font-semibold text-slate-700">Audio URL</span>
                  <input
                    type="text"
                    disabled={selectedDetail.stimulus.anyLocked}
                    value={editAudioUrl}
                    onChange={(e) => setEditAudioUrl(e.target.value)}
                    className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-1.5 disabled:bg-slate-100"
                  />
                </label>
                <label className="block">
                  <span className="font-semibold text-slate-700">Transcript</span>
                  <input
                    type="text"
                    disabled={selectedDetail.stimulus.anyLocked}
                    value={editTranscript}
                    onChange={(e) => setEditTranscript(e.target.value)}
                    className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-1.5 disabled:bg-slate-100"
                  />
                </label>
              </div>

              {!selectedDetail.stimulus.anyLocked && (
                <div className="flex justify-end">
                  <button
                    type="button"
                    disabled={saving}
                    onClick={() => void handleSaveStimulus()}
                    className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl bg-blue-600 text-white font-semibold hover:bg-blue-700 cursor-pointer"
                  >
                    <Save className="w-3.5 h-3.5" /> Lưu ngữ liệu nhóm
                  </button>
                </div>
              )}

              <div className="border-t border-slate-200 pt-3 space-y-1.5">
                <h4 className="font-bold text-slate-800">Danh sách câu con theo thứ tự</h4>
                {selectedDetail.questions.map((gq, i) => (
                  <div
                    key={gq.id}
                    className="rounded-xl border border-slate-200 p-2.5 flex items-start justify-between gap-2"
                  >
                    <div>
                      <span className="font-semibold text-slate-900">
                        {i + 1}. #{gq.id}
                      </span>{" "}
                      <span className="text-slate-700">{gq.questionText}</span>
                    </div>
                    <span className="shrink-0 px-2 py-0.5 rounded bg-slate-100 font-semibold">
                      {gq.approvalStatus}
                    </span>
                  </div>
                ))}
              </div>
            </>
          )}
        </div>
      </div>
    </div>
  );
};

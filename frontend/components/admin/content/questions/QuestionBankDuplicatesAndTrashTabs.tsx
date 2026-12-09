"use client";

import React, { useCallback, useEffect, useState } from "react";
import { Ban, Lock, RotateCcw, Search, Trash2 } from "lucide-react";
import {
  excludeDuplicatePairV2,
  listDuplicateGroupsV2,
  listTrashQuestionsV2,
  restoreQuestionsV2,
  softDeleteDuplicateQuestionsV2,
  type DuplicateGroupDto,
  type TrashQuestionDto,
} from "@/lib/api/question-bank-admin";
import { normalizeAdminApiError } from "@/lib/api/vocabulary-admin";

interface TabCommonProps {
  refreshTrigger: number;
  onNotify: (message: string) => void;
  onContentChanged: () => void;
}

export const QuestionBankDuplicatesTab: React.FC<TabCommonProps> = ({
  refreshTrigger,
  onNotify,
  onContentChanged,
}) => {
  const [groups, setGroups] = useState<DuplicateGroupDto[]>([]);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);

  const loadDuplicates = useCallback(async () => {
    try {
      setLoading(true);
      const data = await listDuplicateGroupsV2();
      setGroups(data);
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    } finally {
      setLoading(false);
    }
  }, [onNotify]);

  useEffect(() => {
    void loadDuplicates();
  }, [loadDuplicates, refreshTrigger]);

  const handleSoftDeleteNonKeep = async (group: DuplicateGroupDto) => {
    const idsToDelete = group.items
      .filter((i) => !i.recommendedKeep && !i.locked)
      .map((i) => i.id);
    if (idsToDelete.length === 0) {
      onNotify("Không có bản trùng nào đủ điều kiện xóa mềm (các bản còn lại đang bị khóa).");
      return;
    }
    try {
      setBusy(true);
      const res = await softDeleteDuplicateQuestionsV2(idsToDelete);
      onNotify(
        `Đã xóa mềm ${res.successCount} bản trùng (bỏ qua ${res.skippedCount}, lỗi ${res.failedCount}).`,
      );
      onContentChanged();
      await loadDuplicates();
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    } finally {
      setBusy(false);
    }
  };

  const handleExcludePair = async (keepId: string, otherId: string, contentHash: string) => {
    try {
      setBusy(true);
      await excludeDuplicatePairV2({
        questionIdA: keepId,
        questionIdB: otherId,
        contentHash,
      });
      onNotify(`Đã đánh dấu #${keepId} và #${otherId} không phải trùng lặp.`);
      await loadDuplicates();
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    } finally {
      setBusy(false);
    }
  };

  if (loading) {
    return (
      <div className="p-8 text-center text-xs text-slate-500 rounded-2xl border border-slate-200 bg-white">
        Đang quét các nhóm trùng lặp...
      </div>
    );
  }

  if (groups.length === 0) {
    return (
      <div className="p-8 text-center text-xs text-slate-500 rounded-2xl border border-slate-200 bg-white">
        Không có nhóm câu hỏi trùng lặp nào.
      </div>
    );
  }

  return (
    <div className="space-y-3 text-xs">
      {groups.map((g) => (
        <div key={g.contentHash} className="rounded-2xl border border-slate-200 bg-white p-4 space-y-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <span className="font-bold text-slate-900">
                Nhóm trùng ({g.items.length} câu)
              </span>
              <span className="ml-2 font-mono text-[11px] text-slate-500">
                hash: {g.contentHash.slice(0, 14)}...
              </span>
            </div>
            <button
              type="button"
              disabled={busy}
              onClick={() => void handleSoftDeleteNonKeep(g)}
              className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl bg-rose-600 text-white font-semibold hover:bg-rose-700 disabled:opacity-40 cursor-pointer"
            >
              <Trash2 className="w-3.5 h-3.5" /> Xóa mềm bản trùng (trừ bản giữ lại)
            </button>
          </div>

          <div className="space-y-1.5">
            {g.items.map((item) => (
              <div
                key={item.id}
                className={`rounded-xl border p-2.5 flex flex-wrap items-center justify-between gap-2 ${
                  item.recommendedKeep
                    ? "border-emerald-300 bg-emerald-50/40"
                    : "border-slate-200 bg-slate-50/60"
                }`}
              >
                <div className="space-y-0.5 max-w-2xl">
                  <div className="flex flex-wrap items-center gap-1.5">
                    <span className="font-bold text-slate-900">#{item.id}</span>
                    <span className="px-1.5 py-0.5 rounded bg-slate-200 font-semibold">
                      {item.part}
                    </span>
                    {item.recommendedKeep && (
                      <span className="px-2 py-0.5 rounded-full bg-emerald-100 text-emerald-800 font-semibold">
                        Khuyên giữ lại
                      </span>
                    )}
                    {item.locked && (
                      <span className="inline-flex items-center gap-0.5 px-2 py-0.5 rounded-full bg-rose-100 text-rose-700 font-semibold">
                        <Lock className="w-3 h-3" /> Đang khóa
                      </span>
                    )}
                    <span className="text-slate-500">Dùng trong {item.usedInTestsCount} đề</span>
                  </div>
                  <p className="text-slate-700 line-clamp-2">{item.questionText}</p>
                </div>

                {!item.recommendedKeep && (
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() =>
                      void handleExcludePair(g.recommendedKeepId, item.id, g.contentHash)
                    }
                    className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg border border-slate-300 bg-white text-slate-700 font-semibold hover:bg-slate-100 cursor-pointer"
                  >
                    <Ban className="w-3.5 h-3.5" /> Không phải trùng
                  </button>
                )}
              </div>
            ))}
          </div>
        </div>
      ))}
    </div>
  );
};

export const QuestionBankTrashTab: React.FC<TabCommonProps> = ({
  refreshTrigger,
  onNotify,
  onContentChanged,
}) => {
  const [keyword, setKeyword] = useState("");
  const [page, setPage] = useState(0);
  const [items, setItems] = useState<TrashQuestionDto[]>([]);
  const [totalPages, setTotalPages] = useState(1);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);

  const loadTrash = useCallback(async () => {
    try {
      setLoading(true);
      const res = await listTrashQuestionsV2({ keyword, page, size: 20 });
      setItems(res.items);
      setTotalPages(Math.max(1, res.totalPages));
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    } finally {
      setLoading(false);
    }
  }, [keyword, page, onNotify]);

  useEffect(() => {
    void loadTrash();
  }, [loadTrash, refreshTrigger]);

  const handleRestore = async (id: string) => {
    try {
      setBusy(true);
      const res = await restoreQuestionsV2([id]);
      const first = res.items[0];
      if (first && first.status !== "SUCCESS") {
        onNotify(`Không thể khôi phục #${id}: ${first.reason}`);
      } else {
        onNotify(`Đã khôi phục câu hỏi #${id}.`);
        onContentChanged();
        await loadTrash();
      }
    } catch (err) {
      onNotify(normalizeAdminApiError(err).message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="space-y-3 text-xs">
      <div className="relative max-w-md">
        <Search className="w-4 h-4 text-slate-400 absolute left-3 top-2.5" />
        <input
          type="text"
          value={keyword}
          onChange={(e) => {
            setKeyword(e.target.value);
            setPage(0);
          }}
          placeholder="Tìm câu hỏi trong thùng rác..."
          className="w-full pl-9 pr-3 py-2 rounded-xl border border-slate-200 bg-white"
        />
      </div>

      <div className="rounded-2xl border border-slate-200 bg-white overflow-x-auto">
        <table className="w-full text-left">
          <thead className="bg-slate-50 border-b border-slate-200 text-slate-600 font-semibold">
            <tr>
              <th className="p-3">ID / Mã</th>
              <th className="p-3">Part</th>
              <th className="p-3">Nội dung</th>
              <th className="p-3">Đã xóa lúc</th>
              <th className="p-3 text-right">Thao tác</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100">
            {loading ? (
              <tr>
                <td colSpan={5} className="p-6 text-center text-slate-500">
                  Đang tải thùng rác...
                </td>
              </tr>
            ) : items.length === 0 ? (
              <tr>
                <td colSpan={5} className="p-6 text-center text-slate-500">
                  Thùng rác trống.
                </td>
              </tr>
            ) : (
              items.map((item) => (
                <tr key={item.id} className="hover:bg-slate-50/70">
                  <td className="p-3">
                    <div className="font-bold">#{item.id}</div>
                    {item.code && <div className="font-mono text-[11px] text-slate-500">{item.code}</div>}
                  </td>
                  <td className="p-3">{item.part}</td>
                  <td className="p-3 max-w-md line-clamp-2">{item.questionText}</td>
                  <td className="p-3 text-slate-500">{item.deletedAt || "ARCHIVED"}</td>
                  <td className="p-3 text-right">
                    <button
                      type="button"
                      disabled={busy}
                      onClick={() => void handleRestore(item.id)}
                      className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg bg-blue-600 text-white font-semibold hover:bg-blue-700 disabled:opacity-40 cursor-pointer"
                    >
                      <RotateCcw className="w-3.5 h-3.5" /> Khôi phục
                    </button>
                  </td>
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>

      <div className="flex items-center justify-between text-slate-600">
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
  );
};

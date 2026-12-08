"use client";

import React, { useState, useEffect, useMemo, useCallback } from "react";
import {
  Users,
  Search,
  CheckCircle2,
  Sliders,
  Layers,
  ArrowUpRight,
  Download,
  Award,
  Eye,
  X,
  BarChart3,
  Filter,
  Trash2,
  RefreshCw,
  Plus,
  Pencil,
  EyeOff,
  RotateCcw,
  Save,
  Calculator,
  Headphones,
  BookOpen,
} from "lucide-react";
import { TestItem, StudentSubmission } from "@/app/admin/content/mock-tests/types";
import {
  fetchMockTestSubmissions,
  deleteMockTestSubmission,
  createCollection,
  updateCollection,
  deleteCollection,
  fetchMockTestScoringConfig,
  updateMockTestScoringConfig,
  type MockTestCollectionItem,
} from "@/lib/api/mockTests";
import {
  DEFAULT_ETS_LISTENING_CONVERSION,
  DEFAULT_ETS_READING_CONVERSION,
  DEFAULT_SCORING_CONFIG,
  roundToeicScoreTo5,
  type MockTestScoringConfig,
} from "@/lib/mockTestScoring";

function formatSubmissionDate(iso?: string): string {
  if (!iso) return "—";
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  return new Intl.DateTimeFormat("vi-VN", {
    day: "2-digit",
    month: "2-digit",
    year: "numeric",
    hour: "2-digit",
    minute: "2-digit",
  }).format(d);
}

function formatDurationReadable(seconds?: number): string {
  const s = Math.max(0, Number(seconds || 0));
  const m = Math.floor(s / 60);
  const rem = s % 60;
  if (m === 0) return `${rem} giây`;
  return rem > 0 ? `${m} phút ${rem} giây` : `${m} phút`;
}

function getCollectionDisplayName(
  volId: string | undefined,
  collections: MockTestCollectionItem[]
): string {
  if (!volId) return "Chưa phân loại";
  const found = collections.find((c) => c.id === volId);
  if (found) return found.name;
  if (volId === "vol1" || volId === "ets2024") return "ETS 2024";
  if (volId === "vol2" || volId === "ets2023") return "ETS 2023";
  if (volId === "vol3" || volId === "ets2022") return "ETS 2022";
  return volId.toUpperCase();
}

function classifyToeicBand(score: number): { label: string; colorClass: string } {
  if (score >= 900) return { label: "C1+ Thành thạo xuất sắc", colorClass: "bg-emerald-50 text-emerald-700 border-emerald-200" };
  if (score >= 785) return { label: "B2–C1 Rất khá", colorClass: "bg-blue-50 text-blue-700 border-blue-200" };
  if (score >= 550) return { label: "B1 Trung cấp khá", colorClass: "bg-indigo-50 text-indigo-700 border-indigo-200" };
  if (score >= 350) return { label: "A2 Cơ bản", colorClass: "bg-amber-50 text-amber-700 border-amber-200" };
  return { label: "A1 Nhập môn", colorClass: "bg-slate-100 text-slate-700 border-slate-200" };
}

// ==========================================
// 1. NHẬT KÝ NỘP BÀI HỌC VIÊN & ĐIỂM TRUNG BÌNH BỘ ĐỀ
// ==========================================
interface SubmissionsViewProps {
  tests: TestItem[];
  collections: MockTestCollectionItem[];
  scoringConfig?: MockTestScoringConfig | null;
  onSubmissionsChanged?: () => void;
  triggerToast?: (msg: string) => void;
}

export const MockTestSubmissionsView: React.FC<SubmissionsViewProps> = ({
  tests,
  collections,
  scoringConfig,
  onSubmissionsChanged,
  triggerToast,
}) => {
  const [submissions, setSubmissions] = useState<StudentSubmission[]>([]);
  const [isLoading, setIsLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [search, setSearch] = useState("");
  const [filterScoreRange, setFilterScoreRange] = useState("ALL");
  const [selectedVolFilter, setSelectedVolFilter] = useState<string>("ALL");
  const [selectedTestId, setSelectedTestId] = useState<number | "ALL">("ALL");
  const [detailSubmission, setDetailSubmission] = useState<StudentSubmission | null>(null);
  const [deletingId, setDeletingId] = useState<string | null>(null);

  const totalMaxScore = scoringConfig?.totalMaxScore || 990;
  const lcMaxScore = scoringConfig?.listeningMaxScore || 495;
  const rcMaxScore = scoringConfig?.readingMaxScore || 495;
  const scoreUnitHint =
    scoringConfig?.scoringMode === "ETS_CONVERSION_TABLE"
      ? "Thang quy đổi ETS"
      : `${scoringConfig?.pointsPerCorrect || 5}đ / câu`;

  const loadSubmissions = useCallback(async () => {
    setIsLoading(true);
    try {
      const data = await fetchMockTestSubmissions();
      setSubmissions(data);
      setLoadError(null);
    } catch (error) {
      setSubmissions([]);
      setLoadError(error instanceof Error ? error.message : "Không thể tải bài nộp.");
    } finally {
      setIsLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadSubmissions();
  }, [loadSubmissions]);

  const availableTestsInCollection = useMemo(() => {
    if (selectedVolFilter === "ALL") return tests;
    return tests.filter((t) => t.volId === selectedVolFilter);
  }, [tests, selectedVolFilter]);

  const testFilteredSubs = useMemo(() => {
    return submissions.filter((s) => {
      if (selectedVolFilter !== "ALL" && s.volId !== selectedVolFilter) return false;
      if (selectedTestId !== "ALL" && s.testId !== selectedTestId) return false;
      return true;
    });
  }, [submissions, selectedVolFilter, selectedTestId]);

  const stats = useMemo(() => {
    if (testFilteredSubs.length === 0) {
      return {
        total: 0,
        uniqueStudents: 0,
        avgScore: 0,
        avgListening: 0,
        avgReading: 0,
        avgCorrect: 0,
        avgAccuracy: 0,
        maxScore: 0,
        minScore: 0,
      };
    }
    const total = testFilteredSubs.length;
    const uniqueStudents = new Set(
      testFilteredSubs.map((s) => s.userId || s.studentEmail || s.studentName || s.id)
    ).size;
    const totalScoreSum = testFilteredSubs.reduce((acc, s) => acc + (s.score || 0), 0);
    const listeningSum = testFilteredSubs.reduce((acc, s) => acc + (s.listeningScore || 0), 0);
    const readingSum = testFilteredSubs.reduce((acc, s) => acc + (s.readingScore || 0), 0);
    const correctSum = testFilteredSubs.reduce((acc, s) => acc + (s.correctCount || 0), 0);
    const totalQSum = testFilteredSubs.reduce((acc, s) => acc + Math.max(1, s.totalCount || 0), 0);
    const maxScore = Math.max(...testFilteredSubs.map((s) => s.score || 0));
    const minScore = Math.min(...testFilteredSubs.map((s) => s.score || 0));

    return {
      total,
      uniqueStudents,
      avgScore: roundToeicScoreTo5(totalScoreSum / total, totalMaxScore),
      avgListening: roundToeicScoreTo5(listeningSum / total, lcMaxScore),
      avgReading: roundToeicScoreTo5(readingSum / total, rcMaxScore),
      avgCorrect: Math.round((correctSum / total) * 10) / 10,
      avgAccuracy: totalQSum > 0 ? Math.round((correctSum / totalQSum) * 100) : 0,
      maxScore: roundToeicScoreTo5(maxScore, totalMaxScore),
      minScore: roundToeicScoreTo5(minScore, totalMaxScore),
    };
  }, [testFilteredSubs, totalMaxScore, lcMaxScore, rcMaxScore]);

  const filteredSubmissions = useMemo(() => {
    const q = search.trim().toLowerCase();
    return testFilteredSubs.filter((s) => {
      const matchSearch =
        !q ||
        (s.studentName || "").toLowerCase().includes(q) ||
        (s.studentEmail || "").toLowerCase().includes(q) ||
        (s.testTitle || "").toLowerCase().includes(q);

      const matchScore =
        filterScoreRange === "ALL"
          ? true
          : filterScoreRange === "800+"
          ? s.score >= 800
          : filterScoreRange === "600-800"
          ? s.score >= 600 && s.score < 800
          : filterScoreRange === "450-600"
          ? s.score >= 450 && s.score < 600
          : s.score < 450;

      return matchSearch && matchScore;
    });
  }, [testFilteredSubs, search, filterScoreRange]);

  const handleDeleteSubmission = async (sub: StudentSubmission) => {
    setDeletingId(sub.id);
    try {
      await deleteMockTestSubmission(sub.id);
      setSubmissions((prev) => prev.filter((item) => item.id !== sub.id));
      if (detailSubmission?.id === sub.id) {
        setDetailSubmission(null);
      }
      if (onSubmissionsChanged) onSubmissionsChanged();
      triggerToast?.(`Đã xóa lượt nộp bài của ${sub.studentName || "học viên"}.`);
    } catch (error) {
      triggerToast?.(error instanceof Error ? error.message : "Không thể xóa lượt nộp bài.");
    } finally {
      setDeletingId(null);
    }
  };

  const handleExportSubmissionsCsv = () => {
    const headers = [
      "Học viên",
      "Email",
      "Bộ sưu tập",
      "Đề thi",
      "Thời gian nộp",
      "Thời lượng (giây)",
      "Listening",
      "Reading",
      "Tổng điểm",
      "Số câu đúng",
      "Tổng số câu",
      "Trạng thái",
    ];
    const rows = filteredSubmissions.map((s) => [
      `"${(s.studentName || "Học viên").replace(/"/g, '""')}"`,
      `"${(s.studentEmail || "").replace(/"/g, '""')}"`,
      `"${getCollectionDisplayName(s.volId, collections).replace(/"/g, '""')}"`,
      `"${(s.testTitle || "").replace(/"/g, '""')}"`,
      `"${formatSubmissionDate(s.completedAt)}"`,
      s.durationSeconds,
      s.listeningScore,
      s.readingScore,
      s.score,
      s.correctCount,
      s.totalCount,
      `"${s.status}"`,
    ]);
    const csvContent =
      "data:text/csv;charset=utf-8,\uFEFF" +
      [headers.join(","), ...rows.map((r) => r.join(","))].join("\n");
    const link = document.createElement("a");
    link.setAttribute("href", encodeURI(csvContent));
    link.setAttribute("download", `nhat_ky_nop_bai_toeic_${new Date().toISOString().slice(0, 10)}.csv`);
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
  };

  return (
    <div className="space-y-6 animate-in fade-in duration-150">
      {/* 4 THẺ THỐNG KÊ TỔNG QUAN (MAX 990) */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <div className="p-5 rounded-3xl bg-gradient-to-br from-blue-600 via-indigo-600 to-blue-700 text-white shadow-md relative overflow-hidden">
          <div className="flex items-center justify-between">
            <p className="text-xs font-bold uppercase tracking-wider text-blue-200">
              {selectedTestId === "ALL" ? "Điểm TB Toàn Bộ Đề" : "Điểm TB Đề Đang Chọn"}
            </p>
            <BarChart3 className="w-5 h-5 text-blue-200" />
          </div>
          <div className="mt-3">
            <p className="text-3xl font-black tracking-tight text-amber-300">
              {stats.avgScore} <span className="text-lg text-white font-bold">/ {totalMaxScore} điểm</span>
            </p>
            <p className="text-xs text-blue-100 font-medium mt-1">
              Listening TB: {stats.avgListening}đ • Reading TB: {stats.avgReading}đ ({scoreUnitHint})
            </p>
          </div>
        </div>

        <div className="p-5 rounded-3xl bg-white border border-slate-200/90 shadow-xs flex flex-col justify-between">
          <div className="flex items-center justify-between text-slate-500">
            <p className="text-xs font-bold uppercase tracking-wider">Lượt Học Viên Làm</p>
            <Users className="w-5 h-5 text-indigo-600" />
          </div>
          <div className="mt-3">
            <p className="text-3xl font-black text-slate-900 tracking-tight">
              {stats.total} <span className="text-sm font-semibold text-slate-500">lượt thi</span>
            </p>
            <p className="text-xs text-emerald-600 font-bold mt-1 flex items-center gap-1">
              <CheckCircle2 className="w-3.5 h-3.5" />
              <span>{stats.uniqueStudents} học viên đã tham gia</span>
            </p>
          </div>
        </div>

        <div className="p-5 rounded-3xl bg-white border border-slate-200/90 shadow-xs flex flex-col justify-between">
          <div className="flex items-center justify-between text-slate-500">
            <p className="text-xs font-bold uppercase tracking-wider">Điểm Cao Nhất (Kỷ lục)</p>
            <Award className="w-5 h-5 text-amber-500" />
          </div>
          <div className="mt-3">
            <p className="text-3xl font-black text-amber-600 tracking-tight">
              {stats.maxScore} <span className="text-sm font-semibold text-slate-500">/ {totalMaxScore} điểm</span>
            </p>
            <p className="text-xs text-slate-500 font-medium mt-1">
              Điểm thấp nhất: {stats.minScore} điểm
            </p>
          </div>
        </div>

        <div className="p-5 rounded-3xl bg-white border border-slate-200/90 shadow-xs flex flex-col justify-between">
          <div className="flex items-center justify-between text-slate-500">
            <p className="text-xs font-bold uppercase tracking-wider">Độ Chính Xác Trung Bình</p>
            <CheckCircle2 className="w-5 h-5 text-emerald-600" />
          </div>
          <div className="mt-3">
            <p className="text-3xl font-black text-emerald-700 tracking-tight">
              {stats.avgCorrect} <span className="text-sm font-semibold text-slate-500">câu đúng/lượt</span>
            </p>
            <p className="text-xs text-slate-500 font-medium mt-1">
              Tỷ lệ đúng trung bình: <strong className="text-emerald-700">{stats.avgAccuracy}%</strong>
            </p>
          </div>
        </div>
      </div>

      {/* FILTER TOOLBAR */}
      <div className="p-4 rounded-3xl bg-white border border-slate-200/80 shadow-xs flex flex-col xl:flex-row items-stretch xl:items-center justify-between gap-3">
        <div className="flex flex-wrap items-center gap-2.5">
          <div className="flex items-center gap-1.5">
            <Layers className="w-4 h-4 text-indigo-600 shrink-0" />
            <select
              value={selectedVolFilter}
              onChange={(e) => {
                setSelectedVolFilter(e.target.value);
                setSelectedTestId("ALL");
              }}
              className="px-3 py-2 rounded-2xl border border-slate-200 bg-slate-50 font-bold text-xs text-slate-800 outline-none cursor-pointer"
            >
              <option value="ALL">Tất cả bộ sưu tập</option>
              {collections.map((c) => (
                <option key={c.id} value={c.id}>
                  {c.name}
                </option>
              ))}
            </select>
          </div>

          <div className="flex items-center gap-1.5">
            <Filter className="w-4 h-4 text-blue-600 shrink-0" />
            <select
              value={selectedTestId}
              onChange={(e) => {
                const val = e.target.value;
                setSelectedTestId(val === "ALL" ? "ALL" : Number(val));
              }}
              className="px-3 py-2 rounded-2xl border border-blue-200 bg-blue-50/60 font-bold text-xs text-blue-900 outline-none cursor-pointer focus:ring-2 focus:ring-blue-400 max-w-[260px]"
            >
              <option value="ALL">Tất cả đề thi ({availableTestsInCollection.length})</option>
              {availableTestsInCollection.map((t) => (
                <option key={t.id} value={t.id}>
                  {t.title} ({getCollectionDisplayName(t.volId, collections)})
                </option>
              ))}
            </select>
          </div>

          <div className="relative w-full sm:w-64">
            <Search className="w-4 h-4 absolute left-3.5 top-1/2 -translate-y-1/2 text-slate-400" />
            <input
              type="text"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder="Tìm tên học viên, email, đề..."
              className="w-full pl-10 pr-4 py-2 rounded-2xl border border-slate-200 text-xs font-medium bg-slate-50 focus:bg-white focus:border-blue-500 outline-none"
            />
          </div>
        </div>

        <div className="flex flex-wrap items-center gap-2 justify-between xl:justify-end">
          <select
            value={filterScoreRange}
            onChange={(e) => setFilterScoreRange(e.target.value)}
            className="px-3 py-2 rounded-2xl border border-slate-200 text-xs font-bold text-slate-700 bg-slate-50 focus:bg-white outline-none cursor-pointer"
          >
            <option value="ALL">Tất cả phổ điểm</option>
            <option value="800+">Xuất sắc (800 – {totalMaxScore})</option>
            <option value="600-800">Khá (600 – 795)</option>
            <option value="450-600">Trung bình (450 – 595)</option>
            <option value="<450">Cần cải thiện (&lt; 450)</option>
          </select>

          <button
            type="button"
            onClick={() => void loadSubmissions()}
            disabled={isLoading}
            className="inline-flex items-center gap-1.5 px-3 py-2 rounded-2xl border border-slate-200 bg-white hover:bg-slate-50 text-xs font-bold text-slate-700 cursor-pointer disabled:opacity-60"
            title="Tải lại nhật ký nộp bài mới nhất"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${isLoading ? "animate-spin" : ""}`} />
            <span>Làm mới</span>
          </button>

          <button
            type="button"
            onClick={handleExportSubmissionsCsv}
            disabled={filteredSubmissions.length === 0}
            className="inline-flex items-center gap-1.5 px-3 py-2 rounded-2xl border border-slate-200 bg-white hover:bg-slate-50 text-xs font-bold text-slate-700 cursor-pointer disabled:opacity-50"
          >
            <Download className="w-3.5 h-3.5 text-slate-500" />
            <span>Xuất CSV ({filteredSubmissions.length})</span>
          </button>
        </div>
      </div>

      {loadError && (
        <div role="alert" className="rounded-2xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
          {loadError}
        </div>
      )}

      {/* BẢNG KẾT QUẢ NỘP BÀI */}
      <div className="bg-white rounded-3xl border border-slate-200/80 shadow-xs overflow-hidden">
        <div className="overflow-x-auto">
          <table className="w-full text-left border-collapse text-xs">
            <thead>
              <tr className="bg-slate-50/80 border-b border-slate-200/80 text-slate-500 font-bold uppercase tracking-wider text-[11px] whitespace-nowrap">
                <th className="py-3.5 px-4">Học viên</th>
                <th className="py-3.5 px-4">Đề thi TOEIC</th>
                <th className="py-3.5 px-4">Thời gian nộp</th>
                <th className="py-3.5 px-4 text-center">Listening (/{lcMaxScore})</th>
                <th className="py-3.5 px-4 text-center">Reading (/{rcMaxScore})</th>
                <th className="py-3.5 px-4 text-center">Tổng điểm (/{totalMaxScore})</th>
                <th className="py-3.5 px-4 text-center">Số câu Đúng / Sai</th>
                <th className="py-3.5 px-4 text-right">Thao tác</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100 font-medium text-slate-700">
              {isLoading && submissions.length === 0 ? (
                <tr>
                  <td colSpan={8} className="py-12 text-center text-slate-400">
                    Đang tải nhật ký nộp bài của học viên...
                  </td>
                </tr>
              ) : filteredSubmissions.length === 0 ? (
                <tr>
                  <td colSpan={8} className="py-12 text-center text-slate-400">
                    <p className="text-sm font-semibold">Chưa có bài nộp nào phù hợp với bộ lọc.</p>
                    <p className="text-xs mt-1">
                      Khi học viên nộp bài ở trang Thi thử, kết quả sẽ đồng bộ trực tiếp về đây.
                    </p>
                  </td>
                </tr>
              ) : (
                filteredSubmissions.map((s) => {
                  const totalQ = Math.max(0, s.totalCount || 0);
                  const correctQ = Math.max(0, s.correctCount || 0);
                  const wrongQ = Math.max(0, totalQ - correctQ);
                  const acc = totalQ > 0 ? Math.round((correctQ / totalQ) * 100) : 0;
                  return (
                    <tr key={s.id} className="hover:bg-slate-50/70 transition">
                      <td className="py-3.5 px-4 whitespace-nowrap">
                        <p className="font-bold text-slate-900">{s.studentName || "Học viên"}</p>
                        <p className="text-[11px] text-slate-400">{s.studentEmail || "Chưa cập nhật email"}</p>
                      </td>
                      <td className="py-3.5 px-4 whitespace-nowrap">
                        <div className="flex items-center gap-1.5">
                          <span className="font-semibold text-slate-800">{s.testTitle || `Đề #${s.testId}`}</span>
                          <span className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-blue-50 text-blue-700 border border-blue-100">
                            {getCollectionDisplayName(s.volId, collections)}
                          </span>
                        </div>
                        <span className="text-[11px] text-slate-500 block mt-0.5">
                          Thời gian làm: {formatDurationReadable(s.durationSeconds)}
                        </span>
                      </td>
                      <td className="py-3.5 px-4 text-slate-600 whitespace-nowrap font-mono text-[11px]">
                        {formatSubmissionDate(s.completedAt)}
                      </td>
                      <td className="py-3.5 px-4 text-center font-bold text-blue-600 whitespace-nowrap">
                        {s.listeningScore} điểm
                      </td>
                      <td className="py-3.5 px-4 text-center font-bold text-indigo-600 whitespace-nowrap">
                        {s.readingScore} điểm
                      </td>
                      <td className="py-3.5 px-4 text-center whitespace-nowrap">
                        <span className="inline-flex items-center px-3 py-1 rounded-full text-xs font-black bg-amber-50 text-amber-800 border border-amber-200 shadow-xs">
                          {s.score} / {totalMaxScore}
                        </span>
                      </td>
                      <td className="py-3.5 px-4 text-center whitespace-nowrap">
                        <div className="inline-flex items-center gap-1.5 text-[11px] font-bold">
                          <span className="text-emerald-700">{correctQ} đúng</span>
                          <span className="text-slate-300">·</span>
                          <span className="text-rose-600">{wrongQ} sai</span>
                          <span className="text-slate-400 font-normal">({acc}%)</span>
                        </div>
                      </td>
                      <td className="py-3.5 px-4 whitespace-nowrap text-right">
                        <div className="inline-flex items-center gap-1.5">
                          <button
                            type="button"
                            onClick={() => setDetailSubmission(s)}
                            className="p-2 rounded-xl border border-slate-200 bg-white hover:bg-blue-50 hover:border-blue-200 text-slate-600 hover:text-blue-700 transition cursor-pointer"
                            title="Xem chi tiết bài nộp"
                          >
                            <Eye className="w-3.5 h-3.5" />
                          </button>
                          <button
                            type="button"
                            disabled={deletingId === s.id}
                            onClick={() => void handleDeleteSubmission(s)}
                            className="p-2 rounded-xl border border-slate-200 bg-white hover:bg-rose-50 hover:border-rose-200 text-slate-500 hover:text-rose-600 transition cursor-pointer disabled:opacity-50"
                            title="Xóa lượt nộp bài này"
                          >
                            <Trash2 className="w-3.5 h-3.5" />
                          </button>
                        </div>
                      </td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>
      </div>

      {/* MODAL CHI TIẾT BÀI NỘP HỌC VIÊN */}
      {detailSubmission && (() => {
        const totalQ = Math.max(0, detailSubmission.totalCount || 0);
        const correctQ = Math.max(0, detailSubmission.correctCount || 0);
        const wrongQ = Math.max(0, totalQ - correctQ);
        const acc = totalQ > 0 ? Math.round((correctQ / totalQ) * 100) : 0;
        const band = classifyToeicBand(detailSubmission.score || 0);
        return (
          <div className="fixed inset-0 z-50 bg-slate-900/60 backdrop-blur-xs flex items-center justify-center p-4">
            <div className="bg-white rounded-3xl max-w-lg w-full p-6 shadow-2xl border border-slate-200 space-y-5 animate-in zoom-in-95 duration-150">
              <div className="flex items-start justify-between border-b border-slate-100 pb-3">
                <div>
                  <span className="text-[11px] font-extrabold text-blue-700 bg-blue-50 px-2.5 py-0.5 rounded-full border border-blue-200">
                    CHI TIẾT BÀI NỘP HỌC VIÊN
                  </span>
                  <h3 className="text-lg font-bold text-slate-900 mt-1.5">
                    {detailSubmission.studentName || "Học viên"}
                  </h3>
                  <p className="text-xs text-slate-500">
                    {detailSubmission.studentEmail || "Chưa cập nhật email"}
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => setDetailSubmission(null)}
                  className="w-8 h-8 rounded-full bg-slate-100 hover:bg-slate-200 text-slate-500 flex items-center justify-center cursor-pointer"
                >
                  <X className="w-4 h-4" />
                </button>
              </div>

              <div className="p-4 rounded-2xl bg-slate-50 border border-slate-200/80 space-y-2 text-xs">
                <div className="flex justify-between gap-3">
                  <span className="text-slate-500 font-semibold">Đề thi:</span>
                  <span className="font-bold text-slate-900 text-right">{detailSubmission.testTitle}</span>
                </div>
                <div className="flex justify-between gap-3">
                  <span className="text-slate-500 font-semibold">Bộ sưu tập:</span>
                  <span className="font-bold text-blue-700">{getCollectionDisplayName(detailSubmission.volId, collections)}</span>
                </div>
                <div className="flex justify-between gap-3">
                  <span className="text-slate-500 font-semibold">Thời điểm nộp:</span>
                  <span className="font-mono font-semibold text-slate-800">{formatSubmissionDate(detailSubmission.completedAt)}</span>
                </div>
                <div className="flex justify-between gap-3">
                  <span className="text-slate-500 font-semibold">Thời gian làm bài:</span>
                  <span className="font-bold text-slate-800">{formatDurationReadable(detailSubmission.durationSeconds)}</span>
                </div>
              </div>

              <div className="grid grid-cols-3 gap-3 text-center">
                <div className="p-3.5 rounded-2xl bg-blue-50 border border-blue-200">
                  <p className="text-[11px] font-bold text-blue-700 uppercase">Listening</p>
                  <p className="text-2xl font-black text-blue-900 mt-1">{detailSubmission.listeningScore}</p>
                  <p className="text-[10px] text-blue-600">/ {lcMaxScore} điểm</p>
                </div>
                <div className="p-3.5 rounded-2xl bg-indigo-50 border border-indigo-200">
                  <p className="text-[11px] font-bold text-indigo-700 uppercase">Reading</p>
                  <p className="text-2xl font-black text-indigo-900 mt-1">{detailSubmission.readingScore}</p>
                  <p className="text-[10px] text-indigo-600">/ {rcMaxScore} điểm</p>
                </div>
                <div className="p-3.5 rounded-2xl bg-amber-50 border border-amber-200">
                  <p className="text-[11px] font-bold text-amber-800 uppercase">Tổng điểm</p>
                  <p className="text-2xl font-black text-amber-900 mt-1">{detailSubmission.score}</p>
                  <p className="text-[10px] text-amber-700">/ {totalMaxScore} điểm</p>
                </div>
              </div>

              <div className="flex flex-wrap items-center justify-between gap-3 p-3.5 rounded-2xl bg-emerald-50/70 border border-emerald-200 text-xs">
                <div>
                  <span className="font-bold text-emerald-800">{correctQ} câu đúng</span>
                  <span className="mx-1.5 text-slate-400">•</span>
                  <span className="font-bold text-rose-600">{wrongQ} câu sai</span>
                  <span className="ml-1.5 text-slate-500">({acc}% trên {totalQ} câu)</span>
                </div>
                <span className={`px-2.5 py-1 rounded-full text-[11px] font-extrabold border ${band.colorClass}`}>
                  {band.label}
                </span>
              </div>

              <div className="flex items-center justify-end gap-2 pt-1">
                <button
                  type="button"
                  onClick={() => setDetailSubmission(null)}
                  className="px-4 py-2 rounded-xl bg-slate-900 hover:bg-slate-800 text-white text-xs font-bold cursor-pointer"
                >
                  Đóng
                </button>
              </div>
            </div>
          </div>
        );
      })()}
    </div>
  );
};

// ==========================================
// 2. BẢNG QUY ĐỔI ĐIỂM TOEIC (RAW TO 990) & ĐỒNG BỘ USER
// ==========================================
interface ScoreConversionViewProps {
  initialConfig?: MockTestScoringConfig | null;
  onConfigSaved?: (config: MockTestScoringConfig) => void;
  triggerToast?: (msg: string) => void;
}

export const MockTestScoreConversionView: React.FC<ScoreConversionViewProps> = ({
  initialConfig,
  onConfigSaved,
  triggerToast,
}) => {
  const [config, setConfig] = useState<MockTestScoringConfig>(
    initialConfig || DEFAULT_SCORING_CONFIG
  );
  const [isLoading, setIsLoading] = useState(!initialConfig);
  const [isSaving, setIsSaving] = useState(false);
  const [rangeFilter, setRangeFilter] = useState<"ALL" | "0-25" | "26-50" | "51-75" | "76-100">("ALL");
  const [simListeningRaw, setSimListeningRaw] = useState<number>(75);
  const [simReadingRaw, setSimReadingRaw] = useState<number>(70);

  useEffect(() => {
    if (initialConfig) {
      setConfig(initialConfig);
      setIsLoading(false);
      return;
    }
    let mounted = true;
    (async () => {
      try {
        const fetched = await fetchMockTestScoringConfig();
        if (mounted && fetched) {
          setConfig(fetched);
        }
      } catch {
        // Fallback default config
      } finally {
        if (mounted) setIsLoading(false);
      }
    })();
    return () => {
      mounted = false;
    };
  }, [initialConfig]);

  const computeSectionPreview = (raw: number, isListening: boolean): number => {
    const safeRaw = Math.max(0, Math.min(100, raw));
    const maxCap = isListening ? config.listeningMaxScore : config.readingMaxScore;
    if (config.scoringMode === "ETS_CONVERSION_TABLE") {
      const table = isListening ? config.listeningConversion : config.readingConversion;
      return Math.min(maxCap, table[safeRaw] ?? 5);
    }
    return Math.min(maxCap, safeRaw * (config.pointsPerCorrect || 5));
  };

  const simLcScore = computeSectionPreview(simListeningRaw, true);
  const simRcScore = computeSectionPreview(simReadingRaw, false);
  const simTotalScore = Math.min(config.totalMaxScore || 990, simLcScore + simRcScore);
  const simBand = classifyToeicBand(simTotalScore);

  const visibleRawIndices = useMemo(() => {
    const all = Array.from({ length: 101 }, (_, idx) => idx);
    if (rangeFilter === "0-25") return all.filter((i) => i <= 25);
    if (rangeFilter === "26-50") return all.filter((i) => i >= 26 && i <= 50);
    if (rangeFilter === "51-75") return all.filter((i) => i >= 51 && i <= 75);
    if (rangeFilter === "76-100") return all.filter((i) => i >= 76);
    return all;
  }, [rangeFilter]);

  const handleCellChange = (section: "listening" | "reading", rawIndex: number, nextValue: number) => {
    const clamped = Math.max(5, Math.min(495, Math.round((Number.isNaN(nextValue) ? 5 : nextValue) / 5) * 5));
    setConfig((prev) => {
      const key = section === "listening" ? "listeningConversion" : "readingConversion";
      const nextArr = [...prev[key]];
      nextArr[rawIndex] = clamped;
      return { ...prev, [key]: nextArr };
    });
  };

  const handleResetEtsDefaults = () => {
    setConfig((prev) => ({
      ...prev,
      pointsPerCorrect: 5,
      listeningMaxScore: 495,
      readingMaxScore: 495,
      totalMaxScore: 990,
      listeningConversion: [...DEFAULT_ETS_LISTENING_CONVERSION],
      readingConversion: [...DEFAULT_ETS_READING_CONVERSION],
    }));
    triggerToast?.("Đã khôi phục bảng quy đổi chuẩn ETS 0–100 → 5–495 (bấm Lưu để áp dụng).");
  };

  const handleSaveConfig = async () => {
    setIsSaving(true);
    try {
      const saved = await updateMockTestScoringConfig(config);
      setConfig(saved);
      onConfigSaved?.(saved);
      triggerToast?.(
        saved.scoringMode === "ETS_CONVERSION_TABLE"
          ? "Đã lưu cấu hình: Áp dụng Thang quy đổi ETS chuẩn cho toàn bộ Admin & Học viên!"
          : `Đã lưu cấu hình: Tính ${saved.pointsPerCorrect} điểm/câu đúng (tối đa ${saved.totalMaxScore}đ) cho toàn bộ Admin & Học viên!`
      );
    } catch (error) {
      triggerToast?.(error instanceof Error ? error.message : "Không thể lưu cấu hình thang điểm.");
    } finally {
      setIsSaving(false);
    }
  };

  const handleExportConversionCsv = () => {
    const headers = ["Số câu đúng (Raw)", "Listening (5đ/câu)", "Listening (ETS)", "Reading (5đ/câu)", "Reading (ETS)"];
    const rows = Array.from({ length: 101 }, (_, i) => [
      i,
      Math.min(config.listeningMaxScore, i * config.pointsPerCorrect),
      config.listeningConversion[i] ?? 5,
      Math.min(config.readingMaxScore, i * config.pointsPerCorrect),
      config.readingConversion[i] ?? 5,
    ]);
    const csv = "data:text/csv;charset=utf-8,\uFEFF" + [headers.join(","), ...rows.map((r) => r.join(","))].join("\n");
    const a = document.createElement("a");
    a.href = encodeURI(csv);
    a.download = "thang_quy_doi_diem_toeic_990.csv";
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
  };

  if (isLoading) {
    return (
      <div className="p-10 text-center rounded-3xl bg-white border border-slate-200 text-xs text-slate-500">
        Đang tải cấu hình thang quy đổi điểm từ máy chủ...
      </div>
    );
  }

  return (
    <div className="space-y-6 animate-in fade-in duration-150">
      {/* KHỐI 1: CHỌN CHẾ ĐỘ CHẤM ĐIỂM ĐỒNG BỘ SANG USER */}
      <div className="rounded-3xl border border-slate-200/80 bg-white p-6 shadow-xs space-y-5">
        <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-4 border-b border-slate-100 pb-4">
          <div>
            <div className="inline-flex items-center gap-1.5 text-[11px] font-extrabold text-blue-700 bg-blue-50 px-2.5 py-0.5 rounded-full border border-blue-200">
              <Sliders className="w-3.5 h-3.5" />
              <span>CẤU HÌNH ĐỒNG BỘ ADMIN ↔ HỌC VIÊN</span>
            </div>
            <h3 className="text-lg font-extrabold text-slate-900 mt-1.5">
              Chế độ chấm điểm đề thi thử TOEIC (Tối đa 990 điểm)
            </h3>
            <p className="text-xs text-slate-500 mt-0.5">
              Thay đổi tại đây sẽ tự động áp dụng khi chấm bài thi thử trên giao diện Học viên và Admin Preview.
            </p>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={handleResetEtsDefaults}
              className="inline-flex items-center gap-1.5 px-3.5 py-2.5 rounded-xl border border-slate-200 bg-white hover:bg-slate-50 text-xs font-bold text-slate-700 cursor-pointer"
            >
              <RotateCcw className="w-3.5 h-3.5" />
              <span>Khôi phục chuẩn ETS</span>
            </button>
            <button
              type="button"
              onClick={handleExportConversionCsv}
              className="inline-flex items-center gap-1.5 px-3.5 py-2.5 rounded-xl border border-slate-200 bg-white hover:bg-slate-50 text-xs font-bold text-slate-700 cursor-pointer"
            >
              <Download className="w-3.5 h-3.5" />
              <span>Xuất bảng CSV</span>
            </button>
            <button
              type="button"
              disabled={isSaving}
              onClick={() => void handleSaveConfig()}
              className="inline-flex items-center gap-1.5 px-4 py-2.5 rounded-xl bg-blue-600 hover:bg-blue-700 text-white text-xs font-extrabold shadow-sm shadow-blue-600/20 cursor-pointer disabled:opacity-60"
            >
              <Save className="w-4 h-4" />
              <span>{isSaving ? "Đang lưu..." : "Lưu & Áp dụng ngay"}</span>
            </button>
          </div>
        </div>

        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          <button
            type="button"
            onClick={() => setConfig((prev) => ({ ...prev, scoringMode: "FIXED_5_PT" }))}
            className={`text-left p-5 rounded-2xl border-2 transition cursor-pointer space-y-2 ${
              config.scoringMode === "FIXED_5_PT"
                ? "border-blue-600 bg-blue-50/70 shadow-xs"
                : "border-slate-200 bg-white hover:border-slate-300"
            }`}
          >
            <div className="flex items-center justify-between">
              <span className="text-sm font-extrabold text-slate-900">
                Quy chuẩn tuyến tính: 5 điểm / mỗi câu đúng
              </span>
              <span
                className={`px-2.5 py-0.5 rounded-full text-[10px] font-extrabold ${
                  config.scoringMode === "FIXED_5_PT"
                    ? "bg-blue-600 text-white"
                    : "bg-slate-100 text-slate-600"
                }`}
              >
                {config.scoringMode === "FIXED_5_PT" ? "ĐANG ÁP DỤNG" : "Chọn chế độ này"}
              </span>
            </div>
            <p className="text-xs text-slate-600 leading-relaxed">
              Mỗi câu đúng Listening hoặc Reading cộng thẳng <strong>{config.pointsPerCorrect} điểm</strong>.
              Điểm Listening tối đa <strong>{config.listeningMaxScore}</strong>, Reading tối đa{" "}
              <strong>{config.readingMaxScore}</strong>, Tổng điểm tối đa{" "}
              <strong>{config.totalMaxScore}</strong>.
            </p>
          </button>

          <button
            type="button"
            onClick={() => setConfig((prev) => ({ ...prev, scoringMode: "ETS_CONVERSION_TABLE" }))}
            className={`text-left p-5 rounded-2xl border-2 transition cursor-pointer space-y-2 ${
              config.scoringMode === "ETS_CONVERSION_TABLE"
                ? "border-indigo-600 bg-indigo-50/70 shadow-xs"
                : "border-slate-200 bg-white hover:border-slate-300"
            }`}
          >
            <div className="flex items-center justify-between">
              <span className="text-sm font-extrabold text-slate-900">
                Thang quy đổi ETS chuẩn (Raw 0–100 → 5–495)
              </span>
              <span
                className={`px-2.5 py-0.5 rounded-full text-[10px] font-extrabold ${
                  config.scoringMode === "ETS_CONVERSION_TABLE"
                    ? "bg-indigo-600 text-white"
                    : "bg-slate-100 text-slate-600"
                }`}
              >
                {config.scoringMode === "ETS_CONVERSION_TABLE" ? "ĐANG ÁP DỤNG" : "Chọn chế độ này"}
              </span>
            </div>
            <p className="text-xs text-slate-600 leading-relaxed">
              Tra cứu số câu trả lời đúng thực tế của Listening &amp; Reading theo bảng quy đổi điểm chuẩn
              ETS bên dưới (có thể chỉnh sửa từng mức điểm từ 5 đến 495).
            </p>
          </button>
        </div>

        {/* KHỐI 2: CÔNG CỤ THỬ QUY ĐỔI ĐIỂM NHANH */}
        <div className="p-4 sm:p-5 rounded-2xl bg-slate-50 border border-slate-200/80 grid grid-cols-1 lg:grid-cols-12 gap-4 items-center">
          <div className="lg:col-span-4 space-y-1">
            <div className="flex items-center gap-2 text-xs font-extrabold text-slate-800">
              <Calculator className="w-4 h-4 text-blue-600" />
              <span>Mô phỏng tính điểm trực tiếp</span>
            </div>
            <p className="text-[11px] text-slate-500">
              Nhập thử số câu đúng Listening &amp; Reading (0–100) để kiểm tra kết quả theo cấu hình đang chọn.
            </p>
          </div>

          <div className="lg:col-span-4 grid grid-cols-2 gap-3">
            <div>
              <label className="block text-[11px] font-bold text-slate-700 mb-1">
                Đúng Listening (0–100)
              </label>
              <input
                type="number"
                min={0}
                max={100}
                value={simListeningRaw}
                onChange={(e) => setSimListeningRaw(Math.max(0, Math.min(100, Number(e.target.value) || 0)))}
                className="w-full px-3 py-2 rounded-xl border border-slate-200 bg-white text-xs font-bold text-blue-700"
              />
            </div>
            <div>
              <label className="block text-[11px] font-bold text-slate-700 mb-1">
                Đúng Reading (0–100)
              </label>
              <input
                type="number"
                min={0}
                max={100}
                value={simReadingRaw}
                onChange={(e) => setSimReadingRaw(Math.max(0, Math.min(100, Number(e.target.value) || 0)))}
                className="w-full px-3 py-2 rounded-xl border border-slate-200 bg-white text-xs font-bold text-indigo-700"
              />
            </div>
          </div>

          <div className="lg:col-span-4 flex items-center justify-between gap-3 bg-white p-3.5 rounded-2xl border border-slate-200">
            <div>
              <p className="text-[11px] text-slate-500 font-semibold">
                LC: <strong className="text-blue-700">{simLcScore}</strong> • RC:{" "}
                <strong className="text-indigo-700">{simRcScore}</strong>
              </p>
              <p className="text-xl font-black text-slate-900">
                {simTotalScore} <span className="text-xs font-bold text-slate-400">/ {config.totalMaxScore} điểm</span>
              </p>
            </div>
            <span className={`px-2.5 py-1 rounded-full text-[10px] font-extrabold border ${simBand.colorClass}`}>
              {simBand.label}
            </span>
          </div>
        </div>
      </div>

      {/* KHỐI 3: BẢNG QUY ĐỔI CHI TIẾT 0–100 CÂU ĐÚNG */}
      <div className="rounded-3xl border border-slate-200/80 bg-white shadow-xs overflow-hidden">
        <div className="p-4 sm:p-5 border-b border-slate-100 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <div>
            <h4 className="text-sm font-extrabold text-slate-900">
              Bảng quy đổi chi tiết (0 – 100 câu đúng)
            </h4>
            <p className="text-xs text-slate-500 mt-0.5">
              {config.scoringMode === "ETS_CONVERSION_TABLE"
                ? "Bạn có thể chỉnh trực tiếp ô điểm ở cột Listening (ETS) và Reading (ETS), sau đó bấm \"Lưu & Áp dụng ngay\"."
                : "Đang dùng công thức 5 điểm/câu. Chuyển sang chế độ Thang quy đổi ETS phía trên nếu muốn chỉnh sửa điểm từng mốc câu."}
            </p>
          </div>

          <div className="flex items-center gap-1 p-1 rounded-2xl bg-slate-100 border border-slate-200">
            {(["ALL", "0-25", "26-50", "51-75", "76-100"] as const).map((range) => (
              <button
                key={range}
                type="button"
                onClick={() => setRangeFilter(range)}
                className={`px-3 py-1 rounded-xl text-[11px] font-bold transition cursor-pointer ${
                  rangeFilter === range
                    ? "bg-white text-blue-600 shadow-xs"
                    : "text-slate-600 hover:text-slate-900"
                }`}
              >
                {range === "ALL" ? "Tất cả (0–100)" : `${range} câu`}
              </button>
            ))}
          </div>
        </div>

        <div className="max-h-[480px] overflow-y-auto overflow-x-auto">
          <table className="w-full text-left border-collapse text-xs">
            <thead className="sticky top-0 z-10 bg-slate-50 border-b border-slate-200 text-slate-500 font-bold uppercase text-[11px]">
              <tr>
                <th className="py-3 px-4">Số câu đúng (Raw)</th>
                <th className="py-3 px-4 text-center">
                  <span className="inline-flex items-center gap-1">
                    <Headphones className="w-3.5 h-3.5 text-blue-600" />
                    Listening (5đ/câu)
                  </span>
                </th>
                <th className="py-3 px-4 text-center text-blue-700">Listening (Bảng ETS)</th>
                <th className="py-3 px-4 text-center">
                  <span className="inline-flex items-center gap-1">
                    <BookOpen className="w-3.5 h-3.5 text-indigo-600" />
                    Reading (5đ/câu)
                  </span>
                </th>
                <th className="py-3 px-4 text-center text-indigo-700">Reading (Bảng ETS)</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {visibleRawIndices.map((raw) => {
                const fixedLc = Math.min(config.listeningMaxScore, raw * config.pointsPerCorrect);
                const fixedRc = Math.min(config.readingMaxScore, raw * config.pointsPerCorrect);
                const etsLc = config.listeningConversion[raw] ?? 5;
                const etsRc = config.readingConversion[raw] ?? 5;
                return (
                  <tr key={raw} className="hover:bg-slate-50/80">
                    <td className="py-2.5 px-4 font-mono font-bold text-slate-900">{raw} câu đúng</td>
                    <td className="py-2.5 px-4 text-center font-semibold text-slate-700">{fixedLc}</td>
                    <td className="py-2.5 px-4 text-center">
                      {config.scoringMode === "ETS_CONVERSION_TABLE" ? (
                        <input
                          type="number"
                          min={5}
                          max={495}
                          step={5}
                          value={etsLc}
                          onChange={(e) => handleCellChange("listening", raw, Number(e.target.value))}
                          className="w-20 px-2 py-1 text-center rounded-lg border border-blue-200 bg-blue-50/40 font-bold text-blue-800 focus:outline-none focus:ring-2 focus:ring-blue-400"
                        />
                      ) : (
                        <span className="font-bold text-blue-700">{etsLc}</span>
                      )}
                    </td>
                    <td className="py-2.5 px-4 text-center font-semibold text-slate-700">{fixedRc}</td>
                    <td className="py-2.5 px-4 text-center">
                      {config.scoringMode === "ETS_CONVERSION_TABLE" ? (
                        <input
                          type="number"
                          min={5}
                          max={495}
                          step={5}
                          value={etsRc}
                          onChange={(e) => handleCellChange("reading", raw, Number(e.target.value))}
                          className="w-20 px-2 py-1 text-center rounded-lg border border-indigo-200 bg-indigo-50/40 font-bold text-indigo-800 focus:outline-none focus:ring-2 focus:ring-indigo-400"
                        />
                      ) : (
                        <span className="font-bold text-indigo-700">{etsRc}</span>
                      )}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
};

// ==========================================
// 3. QUẢN LÝ BỘ SƯU TẬP ĐỀ THI (COLLECTIONS CRUD + ĐỒNG BỘ USER)
// ==========================================
interface CollectionsViewProps {
  collections: MockTestCollectionItem[];
  onCollectionsChanged: () => Promise<void> | void;
  onNavigateToTests?: (volId: string) => void;
  triggerToast?: (msg: string) => void;
}

const BADGE_COLOR_STYLES: Record<string, string> = {
  blue: "bg-blue-50 text-blue-700 border-blue-200",
  indigo: "bg-indigo-50 text-indigo-700 border-indigo-200",
  emerald: "bg-emerald-50 text-emerald-700 border-emerald-200",
  amber: "bg-amber-50 text-amber-800 border-amber-200",
  rose: "bg-rose-50 text-rose-700 border-rose-200",
  violet: "bg-violet-50 text-violet-700 border-violet-200",
  slate: "bg-slate-100 text-slate-700 border-slate-200",
};

export const MockTestCollectionsView: React.FC<CollectionsViewProps> = ({
  collections,
  onCollectionsChanged,
  onNavigateToTests,
  triggerToast,
}) => {
  const [modalOpen, setModalOpen] = useState(false);
  const [editingCol, setEditingCol] = useState<MockTestCollectionItem | null>(null);
  const [formId, setFormId] = useState("");
  const [formName, setFormName] = useState("");
  const [formDesc, setFormDesc] = useState("");
  const [formYear, setFormYear] = useState<string>("2025");
  const [formColor, setFormColor] = useState("blue");
  const [formOrder, setFormOrder] = useState<number>(collections.length + 1);
  const [formVisible, setFormVisible] = useState(true);
  const [saving, setSaving] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);

  const [deleteTarget, setDeleteTarget] = useState<MockTestCollectionItem | null>(null);
  const [moveToVolId, setMoveToVolId] = useState<string>("");
  const [deleting, setDeleting] = useState(false);

  const openCreateModal = () => {
    setEditingCol(null);
    setFormId("");
    setFormName("");
    setFormDesc("");
    setFormYear(String(new Date().getFullYear()));
    setFormColor("blue");
    setFormOrder(collections.length + 1);
    setFormVisible(true);
    setFormError(null);
    setModalOpen(true);
  };

  const openEditModal = (col: MockTestCollectionItem) => {
    setEditingCol(col);
    setFormId(col.id);
    setFormName(col.name);
    setFormDesc(col.description || "");
    setFormYear(col.releaseYear ? String(col.releaseYear) : "");
    setFormColor(col.badgeColor || "blue");
    setFormOrder(col.displayOrder || 1);
    setFormVisible(col.visibleToStudents);
    setFormError(null);
    setModalOpen(true);
  };

  const handleSaveCollection = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!formName.trim()) {
      setFormError("Vui lòng nhập tên bộ sưu tập.");
      return;
    }
    setSaving(true);
    setFormError(null);
    try {
      const payload = {
        id: editingCol ? editingCol.id : formId.trim() || undefined,
        name: formName.trim(),
        description: formDesc.trim(),
        releaseYear: formYear.trim() ? Number(formYear.trim()) : null,
        badgeColor: formColor,
        displayOrder: formOrder,
        visibleToStudents: formVisible,
      };
      if (editingCol) {
        await updateCollection(editingCol.id, payload);
        triggerToast?.(`Đã cập nhật bộ sưu tập "${formName.trim()}" và đồng bộ sang trang Học viên.`);
      } else {
        await createCollection(payload);
        triggerToast?.(`Đã tạo bộ sưu tập mới "${formName.trim()}".`);
      }
      await onCollectionsChanged();
      setModalOpen(false);
    } catch (error) {
      setFormError(error instanceof Error ? error.message : "Không thể lưu bộ sưu tập.");
    } finally {
      setSaving(false);
    }
  };

  const handleToggleStudentVisibility = async (col: MockTestCollectionItem) => {
    try {
      await updateCollection(col.id, {
        name: col.name,
        description: col.description,
        releaseYear: col.releaseYear,
        badgeColor: col.badgeColor,
        displayOrder: col.displayOrder,
        visibleToStudents: !col.visibleToStudents,
      });
      await onCollectionsChanged();
      triggerToast?.(
        !col.visibleToStudents
          ? `Đã MỞ tab danh mục "${col.name}" ở trang Thi thử Học viên (chỉ hiển thị các đề Đã xuất bản).`
          : `Đã ẨN tab danh mục "${col.name}" khỏi trang Thi thử Học viên.`
      );
    } catch (error) {
      triggerToast?.(error instanceof Error ? error.message : "Không thể đổi trạng thái hiển thị.");
    }
  };

  const handleConfirmDeleteCollection = async () => {
    if (!deleteTarget) return;
    setDeleting(true);
    try {
      await deleteCollection(
        deleteTarget.id,
        deleteTarget.totalTests > 0 ? moveToVolId : undefined
      );
      await onCollectionsChanged();
      triggerToast?.(`Đã xóa bộ sưu tập "${deleteTarget.name}".`);
      setDeleteTarget(null);
    } catch (error) {
      triggerToast?.(error instanceof Error ? error.message : "Không thể xóa bộ sưu tập.");
    } finally {
      setDeleting(false);
    }
  };

  return (
    <div className="space-y-6 animate-in fade-in duration-150">
      <div className="p-5 rounded-3xl bg-white border border-slate-200/80 shadow-xs flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h3 className="text-base font-extrabold text-slate-900">
            Quản lý danh mục bộ sưu tập đề thi ({collections.length} bộ)
          </h3>
          <p className="text-xs text-slate-500 mt-0.5">
            Tạo, đổi tên, sắp xếp thứ tự hoặc bật/tắt tab danh mục ở trang Học viên (chỉ các đề Đã xuất bản mới hiện bên trong).
          </p>
        </div>

        <button
          type="button"
          onClick={openCreateModal}
          className="inline-flex items-center gap-2 px-4 py-2.5 rounded-xl bg-blue-600 hover:bg-blue-700 text-white text-xs font-extrabold shadow-sm shadow-blue-600/20 cursor-pointer shrink-0"
        >
          <Plus className="w-4 h-4" />
          <span>Tạo bộ sưu tập mới</span>
        </button>
      </div>

      <div className="grid grid-cols-1 gap-4 md:grid-cols-3">
        {collections.map((collection) => {
          const badgeStyle = BADGE_COLOR_STYLES[collection.badgeColor] || BADGE_COLOR_STYLES.blue;
          return (
            <section
              key={collection.id}
              className="flex flex-col justify-between rounded-3xl border border-slate-200/90 bg-white p-5 shadow-xs hover:border-blue-300 transition"
            >
              <div className="space-y-3">
                <div className="flex items-start justify-between gap-2">
                  <div className="flex flex-wrap items-center gap-1.5">
                    <span className={`px-2.5 py-0.5 rounded-full text-[11px] font-extrabold border ${badgeStyle}`}>
                      {collection.name}
                    </span>
                    <span className="px-2 py-0.5 rounded-md bg-slate-100 text-slate-600 font-mono text-[10px] font-bold">
                      #{collection.id}
                    </span>
                    {collection.releaseYear && (
                      <span className="px-2 py-0.5 rounded-md bg-slate-50 border border-slate-200 text-slate-500 text-[10px] font-bold">
                        {collection.releaseYear}
                      </span>
                    )}
                  </div>

                  <button
                    type="button"
                    onClick={() => void handleToggleStudentVisibility(collection)}
                    className={`inline-flex items-center gap-1 px-2.5 py-1 rounded-full text-[10px] font-extrabold border cursor-pointer shrink-0 ${
                      collection.visibleToStudents
                        ? "bg-emerald-50 text-emerald-700 border-emerald-200"
                        : "bg-slate-100 text-slate-600 border-slate-200"
                    }`}
                    title={
                      collection.visibleToStudents
                        ? "Tab danh mục này đang mở ở trang Học viên (chỉ hiện các đề Đã xuất bản). Bấm để ẩn tab."
                        : "Tab danh mục này đang bị ẩn khỏi trang Học viên. Bấm để mở lại."
                    }
                  >
                    {collection.visibleToStudents ? (
                      <>
                        <Eye className="w-3 h-3" />
                        <span>Hiện tab User</span>
                      </>
                    ) : (
                      <>
                        <EyeOff className="w-3 h-3" />
                        <span>Ẩn tab User</span>
                      </>
                    )}
                  </button>
                </div>

                <div>
                  <h4 className="text-base font-extrabold text-slate-900">{collection.name}</h4>
                  <p className="mt-1 text-xs text-slate-500 line-clamp-2 min-h-[32px]">
                    {collection.description || "Chưa có mô tả cho bộ sưu tập này."}
                  </p>
                </div>

                <div className="grid grid-cols-3 gap-2 pt-2 border-t border-slate-100 text-center">
                  <div className="p-2 rounded-xl bg-slate-50">
                    <p className="text-sm font-black text-slate-900">{collection.totalTests}</p>
                    <p className="text-[10px] font-semibold text-slate-500">Tổng đề</p>
                  </div>
                  <div className="p-2 rounded-xl bg-emerald-50/70">
                    <p className="text-sm font-black text-emerald-700">{collection.publishedTests}</p>
                    <p className="text-[10px] font-semibold text-emerald-700">Đã xuất bản</p>
                  </div>
                  <div className="p-2 rounded-xl bg-blue-50/70">
                    <p className="text-sm font-black text-blue-700">{collection.attemptCount}</p>
                    <p className="text-[10px] font-semibold text-blue-700">Lượt thi</p>
                  </div>
                </div>
              </div>

              <div className="mt-5 pt-3 border-t border-slate-100 flex items-center justify-between gap-2">
                {onNavigateToTests ? (
                  <button
                    type="button"
                    onClick={() => onNavigateToTests(collection.id)}
                    className="inline-flex items-center gap-1 rounded-xl px-3 py-1.5 text-xs font-bold text-blue-600 bg-blue-50/70 hover:bg-blue-100 transition cursor-pointer"
                  >
                    <span>Xem đề thi</span>
                    <ArrowUpRight className="h-3.5 w-3.5" />
                  </button>
                ) : (
                  <span />
                )}

                <div className="flex items-center gap-1.5">
                  <button
                    type="button"
                    onClick={() => openEditModal(collection)}
                    className="p-2 rounded-xl border border-slate-200 hover:bg-slate-50 text-slate-600 hover:text-slate-900 transition cursor-pointer"
                    title="Chỉnh sửa bộ sưu tập"
                  >
                    <Pencil className="w-3.5 h-3.5" />
                  </button>
                  <button
                    type="button"
                    onClick={() => {
                      const other = collections.find((c) => c.id !== collection.id);
                      setMoveToVolId(other ? other.id : "");
                      setDeleteTarget(collection);
                    }}
                    className="p-2 rounded-xl border border-slate-200 hover:bg-rose-50 text-slate-500 hover:text-rose-600 transition cursor-pointer"
                    title="Xóa bộ sưu tập"
                  >
                    <Trash2 className="w-3.5 h-3.5" />
                  </button>
                </div>
              </div>
            </section>
          );
        })}
      </div>

      {/* MODAL THÊM / SỬA BỘ SƯU TẬP */}
      {modalOpen && (
        <div className="fixed inset-0 z-50 bg-slate-900/60 backdrop-blur-xs flex items-center justify-center p-4">
          <form
            onSubmit={handleSaveCollection}
            className="bg-white rounded-3xl max-w-md w-full p-6 shadow-2xl border border-slate-200 space-y-4 animate-in zoom-in-95 duration-150"
          >
            <div className="flex items-center justify-between border-b border-slate-100 pb-3">
              <h3 className="text-base font-extrabold text-slate-900">
                {editingCol ? `Chỉnh sửa bộ "${editingCol.name}"` : "Tạo bộ sưu tập đề thi mới"}
              </h3>
              <button
                type="button"
                onClick={() => setModalOpen(false)}
                className="w-8 h-8 rounded-full bg-slate-100 hover:bg-slate-200 text-slate-500 flex items-center justify-center cursor-pointer"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            {formError && (
              <div className="rounded-xl border border-rose-200 bg-rose-50 px-3 py-2 text-xs font-semibold text-rose-700">
                {formError}
              </div>
            )}

            <div className="space-y-3 text-xs">
              <div>
                <label className="block font-bold text-slate-700 mb-1">
                  Tên bộ sưu tập <span className="text-rose-500">*</span>
                </label>
                <input
                  type="text"
                  value={formName}
                  onChange={(e) => setFormName(e.target.value)}
                  placeholder="Ví dụ: ETS 2025 hoặc Đề ôn cấp tốc 600+"
                  className="w-full px-3.5 py-2.5 rounded-xl border border-slate-200 focus:border-blue-500 outline-none font-medium"
                />
              </div>

              {!editingCol && (
                <div>
                  <label className="block font-bold text-slate-700 mb-1">
                    Mã bộ đề (tùy chọn)
                  </label>
                  <input
                    type="text"
                    value={formId}
                    onChange={(e) => setFormId(e.target.value)}
                    placeholder="Ví dụ: ets2025 (tự sinh nếu bỏ trống)"
                    className="w-full px-3.5 py-2.5 rounded-xl border border-slate-200 focus:border-blue-500 outline-none font-mono"
                  />
                </div>
              )}

              <div className="grid grid-cols-3 gap-2.5">
                <div>
                  <label className="block font-bold text-slate-700 mb-1">Năm phát hành</label>
                  <input
                    type="number"
                    value={formYear}
                    onChange={(e) => setFormYear(e.target.value)}
                    placeholder="2025"
                    className="w-full px-3 py-2 rounded-xl border border-slate-200 focus:border-blue-500 outline-none"
                  />
                </div>
                <div>
                  <label className="block font-bold text-slate-700 mb-1">Thứ tự</label>
                  <input
                    type="number"
                    min={1}
                    value={formOrder}
                    onChange={(e) => setFormOrder(Math.max(1, Number(e.target.value) || 1))}
                    className="w-full px-3 py-2 rounded-xl border border-slate-200 focus:border-blue-500 outline-none"
                  />
                </div>
                <div>
                  <label className="block font-bold text-slate-700 mb-1">Màu nhãn</label>
                  <select
                    value={formColor}
                    onChange={(e) => setFormColor(e.target.value)}
                    className="w-full px-2.5 py-2 rounded-xl border border-slate-200 focus:border-blue-500 outline-none font-semibold"
                  >
                    <option value="blue">Xanh dương</option>
                    <option value="indigo">Tím chàm</option>
                    <option value="emerald">Xanh ngọc</option>
                    <option value="amber">Vàng cam</option>
                    <option value="rose">Đỏ hồng</option>
                    <option value="violet">Tím</option>
                  </select>
                </div>
              </div>

              <div>
                <label className="block font-bold text-slate-700 mb-1">Mô tả bộ sưu tập</label>
                <textarea
                  rows={2}
                  value={formDesc}
                  onChange={(e) => setFormDesc(e.target.value)}
                  placeholder="Mô tả ngắn hiển thị cho quản trị và học viên..."
                  className="w-full px-3.5 py-2 rounded-xl border border-slate-200 focus:border-blue-500 outline-none"
                />
              </div>

              <label className="flex items-center gap-2 pt-1 cursor-pointer select-none">
                <input
                  type="checkbox"
                  checked={formVisible}
                  onChange={(e) => setFormVisible(e.target.checked)}
                  className="rounded border-slate-300 text-blue-600 focus:ring-blue-500"
                />
                <span className="font-bold text-slate-700">
                  Mở tab danh mục này ở trang Thi thử Học viên (chỉ hiện đề Đã xuất bản)
                </span>
              </label>
            </div>

            <div className="flex items-center justify-end gap-2 pt-2 border-t border-slate-100">
              <button
                type="button"
                onClick={() => setModalOpen(false)}
                className="px-4 py-2 rounded-xl border border-slate-200 text-xs font-bold text-slate-600 hover:bg-slate-50 cursor-pointer"
              >
                Hủy
              </button>
              <button
                type="submit"
                disabled={saving}
                className="px-4 py-2 rounded-xl bg-blue-600 hover:bg-blue-700 text-white text-xs font-extrabold cursor-pointer disabled:opacity-60"
              >
                {saving ? "Đang lưu..." : editingCol ? "Cập nhật bộ sưu tập" : "Tạo bộ sưu tập"}
              </button>
            </div>
          </form>
        </div>
      )}

      {/* MODAL XÁC NHẬN XÓA & CHUYỂN ĐỀ SANG BỘ KHÁC */}
      {deleteTarget && (
        <div className="fixed inset-0 z-50 bg-slate-900/60 backdrop-blur-xs flex items-center justify-center p-4">
          <div className="bg-white rounded-3xl max-w-md w-full p-6 shadow-2xl border border-slate-200 space-y-4">
            <h3 className="text-base font-extrabold text-slate-900">
              Xóa bộ sưu tập &ldquo;{deleteTarget.name}&rdquo;?
            </h3>
            {deleteTarget.totalTests > 0 ? (
              <div className="space-y-3 text-xs">
                <p className="text-amber-800 bg-amber-50 border border-amber-200 rounded-xl p-3 font-medium">
                  Bộ sưu tập này đang chứa <strong>{deleteTarget.totalTests} đề thi</strong>. Hệ thống sẽ
                  chuyển toàn bộ đề sang bộ sưu tập đích trước khi xóa để không làm mất dữ liệu đề thi.
                </p>
                {collections.filter((c) => c.id !== deleteTarget.id).length > 0 ? (
                  <div>
                    <label className="block font-bold text-slate-700 mb-1">
                      Chọn bộ sưu tập đích nhận {deleteTarget.totalTests} đề thi:
                    </label>
                    <select
                      value={moveToVolId}
                      onChange={(e) => setMoveToVolId(e.target.value)}
                      className="w-full px-3 py-2 rounded-xl border border-slate-200 font-bold text-slate-800"
                    >
                      {collections
                        .filter((c) => c.id !== deleteTarget.id)
                        .map((c) => (
                          <option key={c.id} value={c.id}>
                            {c.name} (#{c.id})
                          </option>
                        ))}
                    </select>
                  </div>
                ) : (
                  <p className="text-rose-700 font-semibold">
                    Cần ít nhất 1 bộ sưu tập khác để chuyển đề trước khi xóa bộ này.
                  </p>
                )}
              </div>
            ) : (
              <p className="text-xs text-slate-600">
                Bộ sưu tập chưa có đề thi nào nên có thể xóa ngay.
              </p>
            )}

            <div className="flex items-center justify-end gap-2 pt-2">
              <button
                type="button"
                onClick={() => setDeleteTarget(null)}
                className="px-4 py-2 rounded-xl border border-slate-200 text-xs font-bold text-slate-600 hover:bg-slate-50 cursor-pointer"
              >
                Hủy
              </button>
              <button
                type="button"
                disabled={deleting || (deleteTarget.totalTests > 0 && !moveToVolId)}
                onClick={() => void handleConfirmDeleteCollection()}
                className="px-4 py-2 rounded-xl bg-rose-600 hover:bg-rose-700 text-white text-xs font-extrabold cursor-pointer disabled:opacity-50"
              >
                {deleting ? "Đang xóa..." : "Xác nhận xóa"}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};

"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import {
  Activity,
  AlertCircle,
  AlertTriangle,
  ArrowDownToLine,
  ArrowRight,
  BookOpen,
  CheckCircle2,
  Database,
  RefreshCw,
  Server,
  Users,
} from "lucide-react";
import { getAdminDashboard, type AdminDashboard } from "@/lib/api/admin";
import { getReports, type SupportReport } from "@/lib/api/support";

const reportStatusLabel: Record<SupportReport["status"], string> = {
  PENDING: "Chờ xử lý",
  IN_PROGRESS: "Đang xử lý",
  RESOLVED: "Đã xử lý",
  REJECTED: "Đã từ chối",
};

const priorityStyle: Record<SupportReport["priority"], string> = {
  LOW: "bg-slate-100 text-slate-700",
  MEDIUM: "bg-sky-100 text-sky-800",
  HIGH: "bg-amber-100 text-amber-800",
  URGENT: "bg-rose-100 text-rose-800",
};

const priorityLabel: Record<SupportReport["priority"], string> = {
  LOW: "Thấp",
  MEDIUM: "Trung bình",
  HIGH: "Cao",
  URGENT: "Khẩn cấp",
};

const importStatusText: Record<string, string> = {
  COMPLETED: "Hoàn thành",
  COMPLETE: "Hoàn thành",
  SUCCESS: "Hoàn thành",
  SUCCEEDED: "Hoàn thành",
  DONE: "Hoàn thành",
  FINISHED: "Hoàn thành",
  OK: "Hoàn thành",
  COMPLETED_WITH_ERRORS: "Hoàn tất (có lỗi)",
  IMPORTED: "Đã nhập dữ liệu",
  READY: "Sẵn sàng",
  ACTIVE: "Đang hoạt động",
  APPROVED: "Đã duyệt",
  PUBLISHED: "Đã xuất bản",
  PREVIEW: "Chờ xuất bản",
  SCHEDULED: "Đã lên lịch",
  DRAFT: "Bản nháp",
  PARTIAL: "Xuất bản một phần",
  PARTIAL_SUCCESS: "Hoàn thành một phần",
  PARTIAL_DELETED: "Đã xóa một phần",
  DELETED: "Đã xóa dữ liệu",
  VALID: "Hợp lệ",
  INVALID: "Không hợp lệ",
  DUPLICATE: "Trùng lặp",
  SKIPPED: "Đã bỏ qua",
  WARNING: "Cảnh báo",
  PROCESSING: "Đang xử lý",
  IN_PROGRESS: "Đang xử lý",
  RUNNING: "Đang xử lý",
  UPLOADING: "Đang tải lên",
  ANALYZING: "Đang phân tích",
  PARSING: "Đang đọc dữ liệu",
  PENDING: "Chờ xử lý",
  QUEUED: "Chờ xử lý",
  WAITING: "Đang chờ",
  FAILED: "Thất bại",
  FAIL: "Thất bại",
  ERROR: "Thất bại",
  NO_VALID_ROWS: "Không có dòng hợp lệ",
  EMPTY: "Không có dữ liệu",
  NO_DATA: "Không có dữ liệu",
  CANCELLED: "Đã hủy",
  CANCELED: "Đã hủy",
  ABORTED: "Đã hủy",
  REJECTED: "Đã từ chối",
  ARCHIVED: "Đã lưu trữ",
};

const ERROR_IMPORT_STATUSES = new Set([
  "FAILED",
  "FAIL",
  "ERROR",
  "NO_VALID_ROWS",
  "INVALID",
  "DELETED",
  "REJECTED",
  "CANCELLED",
  "CANCELED",
  "ABORTED",
  "EMPTY",
  "NO_DATA",
]);

const PENDING_IMPORT_STATUSES = new Set([
  "PROCESSING",
  "IN_PROGRESS",
  "RUNNING",
  "UPLOADING",
  "ANALYZING",
  "PARSING",
  "PENDING",
  "QUEUED",
  "WAITING",
  "PREVIEW",
  "SCHEDULED",
  "DRAFT",
]);

const WARNING_IMPORT_STATUSES = new Set([
  "COMPLETED_WITH_ERRORS",
  "PARTIAL",
  "PARTIAL_SUCCESS",
  "PARTIAL_DELETED",
  "DUPLICATE",
  "SKIPPED",
  "WARNING",
]);

function normalizeImportStatusKey(status?: string): string {
  return (status ?? "").trim().toUpperCase().replace(/[\s-]+/g, "_");
}

function getImportStatusLabel(status: string, failedCount: number): string {
  const key = normalizeImportStatusKey(status);
  if (!key) {
    return failedCount > 0 ? "Hoàn tất (có lỗi)" : "Đang cập nhật";
  }
  if (key === "COMPLETED" && failedCount > 0) {
    return "Hoàn tất (có lỗi)";
  }
  if (importStatusText[key]) {
    return importStatusText[key];
  }
  // Nếu chuỗi gốc đã có dấu tiếng Việt thì giữ nguyên; nếu là mã tiếng Anh lạ thì luôn chuyển sang nhãn tiếng Việt an toàn
  if (/[^\u0000-\u007f]/.test(status)) {
    return status.trim();
  }
  return failedCount > 0 ? "Hoàn tất (có lỗi)" : "Chờ xử lý";
}

function isAlertImportStatus(status: string, failedCount: number): boolean {
  const key = normalizeImportStatusKey(status);
  return failedCount > 0 || ERROR_IMPORT_STATUSES.has(key) || WARNING_IMPORT_STATUSES.has(key);
}

function getImportStatusStyle(status: string, failedCount: number): string {
  const key = normalizeImportStatusKey(status);
  if (ERROR_IMPORT_STATUSES.has(key)) {
    return "bg-rose-50 text-rose-700";
  }
  if (PENDING_IMPORT_STATUSES.has(key)) {
    return "bg-blue-50 text-blue-700";
  }
  if (failedCount > 0 || WARNING_IMPORT_STATUSES.has(key)) {
    return "bg-amber-50 text-amber-800";
  }
  return "bg-emerald-50 text-emerald-700";
}

const formatDate = (value: string) => {
  const date = new Date(value);
  return Number.isNaN(date.getTime())
    ? "Không rõ ngày"
    : new Intl.DateTimeFormat("vi-VN", { day: "2-digit", month: "2-digit", hour: "2-digit", minute: "2-digit" }).format(date);
};

const formatShortDayMonth = (value: string) => {
  const date = new Date(`${value}T00:00:00`);
  return Number.isNaN(date.getTime())
    ? value
    : new Intl.DateTimeFormat("vi-VN", { day: "2-digit", month: "2-digit" }).format(date);
};

export function AdminOverviewDashboard() {
  const [dashboard, setDashboard] = useState<AdminDashboard | null>(null);
  const [reports, setReports] = useState<SupportReport[] | null>(null);
  const [dashboardError, setDashboardError] = useState("");
  const [reportsError, setReportsError] = useState("");
  const [loading, setLoading] = useState(true);
  const [attemptRange, setAttemptRange] = useState<"7d" | "30d">("7d");

  const loadData = useCallback(async () => {
    setLoading(true);
    setDashboardError("");
    setReportsError("");
    const [dashboardResult, reportsResult] = await Promise.allSettled([
      getAdminDashboard(),
      getReports(),
    ]);

    if (dashboardResult.status === "fulfilled") setDashboard(dashboardResult.value);
    else setDashboardError(dashboardResult.reason instanceof Error ? dashboardResult.reason.message : "Không tải được số liệu tổng quan.");

    if (reportsResult.status === "fulfilled") setReports(reportsResult.value);
    else setReportsError(reportsResult.reason instanceof Error ? reportsResult.reason.message : "Không tải được báo cáo của người dùng.");

    setLoading(false);
  }, []);

  useEffect(() => {
    void Promise.resolve().then(loadData);
    const handleUpdated = () => void Promise.resolve().then(loadData);
    window.addEventListener("support-reports-updated", handleUpdated);
    window.addEventListener("support-report-created", handleUpdated);
    return () => {
      window.removeEventListener("support-reports-updated", handleUpdated);
      window.removeEventListener("support-report-created", handleUpdated);
    };
  }, [loadData]);

  const summary = dashboard?.summary;
  const openReports = reports?.filter((report) => report.status === "PENDING" || report.status === "IN_PROGRESS") ?? [];
  const openSystemBugs = openReports.filter((report) => report.category === "SYSTEM_BUG");
  const urgentReports = openReports.filter((report) => report.priority === "URGENT" || report.priority === "HIGH");
  const recentReports = [...(reports ?? [])]
    .sort((left, right) => new Date(right.createdAt).getTime() - new Date(left.createdAt).getTime())
    .slice(0, 5);
  const is30Days = attemptRange === "30d";
  const testAttempts = is30Days
    ? (summary?.monthlyTestAttempts ?? summary?.weeklyTestAttempts ?? [])
    : (summary?.weeklyTestAttempts ?? summary?.weeklyRegistrations ?? []);
  const maxAttempts = Math.max(1, ...testAttempts.map((day) => day.count));
  const recentImports = summary?.recentImports ?? [];

  return (
    <div className="w-full space-y-5 lg:space-y-6">
      <header className="overflow-hidden rounded-2xl sm:rounded-3xl border border-slate-200/90 bg-gradient-to-r from-blue-50/80 via-indigo-50/40 to-white shadow-xs">
        <div className="relative grid gap-5 px-4 py-5 sm:px-6 sm:py-6 lg:grid-cols-[minmax(0,1fr)_auto] lg:items-center lg:px-8 lg:py-7">
          <div className="pointer-events-none absolute -right-12 -top-28 h-72 w-72 rounded-full bg-blue-100/60 blur-3xl" />
          <div className="relative min-w-0">
            <span className="inline-flex items-center gap-1.5 rounded-full border border-blue-200/80 bg-blue-100/70 px-3 py-1 text-xs font-bold uppercase tracking-[0.14em] text-blue-700 shadow-2xs">
              <Activity className="h-3.5 w-3.5" /> Tổng quan vận hành
            </span>
            <h1 className="mt-2.5 text-xl font-black tracking-tight text-slate-900 sm:text-2xl lg:text-3xl">Bảng điều khiển</h1>
            <p className="mt-1.5 max-w-3xl text-xs font-medium leading-5 text-slate-600 sm:mt-2 sm:text-sm sm:leading-6">
              Theo dõi học viên, nội dung, báo lỗi và tình trạng dịch vụ từ dữ liệu hệ thống thời gian thực.
            </p>
          </div>
          <div className="relative flex flex-wrap items-center gap-2.5 sm:gap-3 lg:justify-end">
            <SystemStatus label="API" status={dashboard?.system.api} />
            <SystemStatus label="Cơ sở dữ liệu" status={dashboard?.system.database} />
            <button
              type="button"
              onClick={() => void loadData()}
              disabled={loading}
              className="inline-flex h-9 sm:h-10 items-center justify-center gap-2 rounded-xl bg-blue-600 px-3.5 sm:px-4 text-xs sm:text-sm font-bold text-white shadow-xs transition hover:bg-blue-700 active:scale-95 disabled:opacity-60 cursor-pointer"
            >
              <RefreshCw className={`h-4 w-4 ${loading ? "animate-spin" : ""}`} aria-hidden="true" />
              Làm mới
            </button>
          </div>
        </div>
      </header>

      {dashboardError ? <LoadError message={dashboardError} onRetry={() => void loadData()} /> : null}

      <section aria-label="Chỉ số chính" className="grid grid-cols-1 gap-3.5 sm:grid-cols-2 lg:gap-4 xl:grid-cols-4">
        <MetricCard
          label="Học viên đang hoạt động"
          value={summary ? summary.activeStudents.toLocaleString("vi-VN") : "—"}
          detail={summary ? `+${summary.newStudentsLast7Days.toLocaleString("vi-VN")} đăng ký trong 7 ngày` : "Chưa có dữ liệu"}
          icon={<Users className="h-5 w-5" aria-hidden="true" />}
          tone="blue"
        />
        <MetricCard
          label="Báo cáo chưa đóng"
          value={reports ? openReports.length.toLocaleString("vi-VN") : "—"}
          detail={reports ? `${openSystemBugs.length} báo lỗi hệ thống đang mở` : "Chưa có dữ liệu"}
          icon={<AlertCircle className="h-5 w-5" aria-hidden="true" />}
          tone="amber"
        />
        <MetricCard
          label="Ưu tiên cao / khẩn cấp"
          value={reports ? urgentReports.length.toLocaleString("vi-VN") : "—"}
          detail={reports ? "Báo cáo cần được chú ý sớm" : "Chưa có dữ liệu"}
          icon={<AlertTriangle className="h-5 w-5" aria-hidden="true" />}
          tone={urgentReports.length > 0 ? "rose" : "green"}
        />
        <MetricCard
          label="Nội dung chờ kiểm duyệt"
          value={summary ? summary.pendingReviews.toLocaleString("vi-VN") : "—"}
          detail={summary ? `${summary.failedImportBatchesLast7Days} lô nhập lỗi trong 7 ngày` : "Chưa có dữ liệu"}
          icon={<BookOpen className="h-5 w-5" aria-hidden="true" />}
          tone="violet"
        />
      </section>

      {reportsError ? <LoadError message={reportsError} onRetry={() => void loadData()} /> : null}

      <section className="grid grid-cols-1 gap-4 sm:gap-5 xl:grid-cols-[minmax(0,1.45fr)_minmax(22rem,0.95fr)] 2xl:grid-cols-[minmax(0,1.5fr)_minmax(26rem,1fr)]">
        <article className="flex min-w-0 flex-col justify-between rounded-2xl border border-slate-200 bg-white p-4 shadow-xs sm:p-6">
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div className="min-w-0">
              <div className="flex items-center gap-2">
                <BookOpen className="h-5 w-5 shrink-0 text-blue-600" aria-hidden="true" />
                <h2 className="text-base font-bold text-slate-900">Số lượt học viên làm bài</h2>
              </div>
              <p className="mt-1 text-xs sm:text-sm text-slate-500">
                Số lượt làm đề thi & bài tập theo ngày · {is30Days ? "30 ngày gần nhất" : "7 ngày gần nhất"}
              </p>
            </div>
            <div className="flex flex-wrap items-center gap-2 sm:gap-3">
              <div className="inline-flex rounded-xl border border-slate-200 bg-slate-50 p-0.5" role="group" aria-label="Chọn khoảng thời gian biểu đồ">
                <button
                  type="button"
                  onClick={() => setAttemptRange("7d")}
                  className={`rounded-lg px-2.5 py-1 text-xs font-semibold transition cursor-pointer ${
                    attemptRange === "7d" ? "bg-white text-blue-700 shadow-2xs" : "text-slate-600 hover:text-slate-900"
                  }`}
                >
                  7 ngày
                </button>
                <button
                  type="button"
                  onClick={() => setAttemptRange("30d")}
                  className={`rounded-lg px-2.5 py-1 text-xs font-semibold transition cursor-pointer ${
                    attemptRange === "30d" ? "bg-white text-blue-700 shadow-2xs" : "text-slate-600 hover:text-slate-900"
                  }`}
                >
                  30 ngày
                </button>
              </div>
              <Link href="/admin/content/mock-tests" className="inline-flex shrink-0 items-center gap-1 text-xs sm:text-sm font-semibold text-blue-700 hover:text-blue-800">
                Quản lý đề thi <ArrowRight size={15} aria-hidden="true" />
              </Link>
            </div>
          </div>
          {summary ? testAttempts.length > 0 ? (
            <div className="my-auto flex flex-1 flex-col justify-end py-5">
              <div
                className={`flex w-full items-end ${is30Days ? "gap-0.5 sm:gap-1" : "gap-1.5 sm:gap-3 lg:gap-4"}`}
                role="img"
                aria-label={`Biểu đồ số lượt học viên làm bài trong ${is30Days ? "30" : "7"} ngày`}
              >
                {testAttempts.map((day) => {
                  const height = Math.max(8, (day.count / maxAttempts) * 100);
                  const shortDate = formatShortDayMonth(day.date);
                  const isPeak = is30Days && day.count === maxAttempts && day.count > 0;
                  return (
                    <div key={day.date} className="group relative flex min-w-0 flex-1 flex-col items-center justify-end gap-1.5 sm:gap-2">
                      {is30Days ? (
                        <div className="pointer-events-none absolute -top-7 left-1/2 z-10 hidden -translate-x-1/2 whitespace-nowrap rounded-md bg-slate-900 px-2 py-0.5 text-[10px] font-semibold text-white shadow-sm group-hover:block">
                          {shortDate}: {day.count} lượt
                        </div>
                      ) : null}
                      {!is30Days ? (
                        <span className="text-[11px] sm:text-xs font-bold tabular-nums text-blue-700">{day.count}</span>
                      ) : (
                        <span className={`text-[10px] font-bold tabular-nums ${isPeak ? "text-blue-700" : "text-transparent"}`}>
                          {day.count}
                        </span>
                      )}
                      <div className={`mx-auto flex h-36 sm:h-44 xl:h-48 w-full items-end rounded-t-lg sm:rounded-t-xl bg-slate-100/80 p-0.5 ${is30Days ? "max-w-5 sm:max-w-6" : "max-w-14"}`}>
                        <div
                          className={`w-full rounded-t-md sm:rounded-t-lg bg-gradient-to-t transition-all duration-300 group-hover:brightness-110 ${
                            isPeak ? "from-indigo-600 to-blue-500 ring-2 ring-blue-300/60" : "from-blue-600 to-indigo-500 shadow-2xs"
                          }`}
                          style={{ height: `${height}%` }}
                          title={`${shortDate}: ${day.count} lượt làm bài`}
                        />
                      </div>
                      {!is30Days ? (
                        <span className="w-full truncate text-center text-[10px] sm:text-xs font-medium text-slate-600">{shortDate}</span>
                      ) : null}
                    </div>
                  );
                })}
              </div>
              {is30Days ? (
                <div className="mt-2.5 flex items-center justify-between text-[10px] sm:text-xs font-medium text-slate-500">
                  {testAttempts
                    .filter((_, index) => index === 0 || index === testAttempts.length - 1 || index % 5 === 0)
                    .map((day) => (
                      <span key={day.date}>{formatShortDayMonth(day.date)}</span>
                    ))}
                </div>
              ) : null}
            </div>
          ) : (
            <EmptyPanel message={`Chưa có lượt làm bài nào trong ${is30Days ? "30" : "7"} ngày gần nhất.`} />
          ) : loading ? (
            <LoadingPanel />
          ) : (
            <EmptyPanel message="Không thể hiển thị biểu đồ khi chưa tải được dữ liệu tổng quan." />
          )}
          {summary ? (
            <div className="mt-auto grid grid-cols-2 gap-3 border-t border-slate-100 pt-4 sm:grid-cols-4">
              <SmallStat label="Tổng lượt làm bài" value={(summary.totalTestAttempts ?? summary.activeStudents).toLocaleString("vi-VN")} />
              <SmallStat
                label={is30Days ? "Làm bài trong 30 ngày" : "Làm bài trong 7 ngày"}
                value={(is30Days
                  ? (summary.testAttemptsLast30Days ?? testAttempts.reduce((sum, item) => sum + item.count, 0))
                  : (summary.testAttemptsLast7Days ?? summary.newStudentsLast7Days)
                ).toLocaleString("vi-VN")}
              />
              <SmallStat label="Đề thi đã xuất bản" value={`${summary.publishedMockTests ?? 0} đề`} />
              <SmallStat label="Bài đọc luyện tập" value={`${summary.publishedReadingPassages}/${summary.totalReadingPassages}`} />
            </div>
          ) : null}
        </article>

        <article className="flex min-w-0 flex-col rounded-2xl border border-slate-200 bg-white p-4 shadow-xs sm:p-6">
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div className="min-w-0">
              <div className="flex items-center gap-2">
                <AlertCircle className="h-5 w-5 shrink-0 text-amber-600" aria-hidden="true" />
                <h2 className="font-semibold text-slate-900">Hàng đợi hỗ trợ</h2>
              </div>
              <p className="mt-1 text-xs sm:text-sm text-slate-500">Phản hồi và lỗi do học viên gửi</p>
            </div>
            <Link href="/admin/support/reports" className="inline-flex shrink-0 items-center gap-1 text-xs sm:text-sm font-semibold text-blue-700 hover:text-blue-800">
              Mở hàng đợi <ArrowRight size={15} aria-hidden="true" />
            </Link>
          </div>
          {reports ? (
            <div className="mt-5 space-y-3">
              <div className="grid grid-cols-3 gap-2">
                <TicketCount label="Đang mở" count={openReports.length} style="bg-amber-50 text-amber-800 border border-amber-200/50" />
                <TicketCount label="Lỗi hệ thống" count={openSystemBugs.length} style="bg-rose-50 text-rose-800 border border-rose-200/50" />
                <TicketCount label="Cần ưu tiên" count={urgentReports.length} style="bg-violet-50 text-violet-800 border border-violet-200/50" />
              </div>
              {recentReports.length > 0 ? (
                <ul className="divide-y divide-slate-100">
                  {recentReports.slice(0, 4).map((report) => (
                    <li key={report.id} className="py-3 first:pt-1">
                      <Link href="/admin/support/reports" className="group block min-w-0">
                        <div className="flex items-start justify-between gap-3">
                          <span className="min-w-0 break-words text-sm font-semibold text-slate-800 group-hover:text-blue-700">{report.title}</span>
                          <span className={`shrink-0 rounded-full px-2 py-1 text-[10px] font-bold ${priorityStyle[report.priority]}`}>{priorityLabel[report.priority]}</span>
                        </div>
                        <div className="mt-1.5 flex flex-wrap items-center gap-x-2 gap-y-1 text-xs text-slate-500">
                          <span>{report.userName}</span>
                          <span aria-hidden="true">·</span>
                          <span>{reportStatusLabel[report.status]}</span>
                          <span aria-hidden="true">·</span>
                          <time dateTime={report.createdAt}>{formatDate(report.createdAt)}</time>
                        </div>
                      </Link>
                    </li>
                  ))}
                </ul>
              ) : (
                <EmptyPanel message="Chưa có báo cáo nào từ học viên." />
              )}
            </div>
          ) : loading ? (
            <LoadingPanel />
          ) : (
            <EmptyPanel message="Không thể hiển thị hàng đợi hỗ trợ." />
          )}
        </article>
      </section>

      <section className="grid grid-cols-1 gap-4 sm:gap-5 xl:grid-cols-[minmax(0,1.45fr)_minmax(22rem,0.95fr)] 2xl:grid-cols-[minmax(0,1.5fr)_minmax(26rem,1fr)]">
        <article className="flex min-w-0 flex-col rounded-2xl border border-slate-200 bg-white p-4 shadow-xs sm:p-6">
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div>
              <div className="flex items-center gap-2">
                <ArrowDownToLine className="h-5 w-5 text-violet-600" aria-hidden="true" />
                <h2 className="font-semibold text-slate-900">Nhập dữ liệu gần đây</h2>
              </div>
              <p className="mt-1 text-xs sm:text-sm text-slate-500">Tình trạng các lô nhập nội dung mới nhất</p>
            </div>
            <Link href="/admin/data/import" className="inline-flex shrink-0 items-center gap-1 text-xs sm:text-sm font-semibold text-blue-700 hover:text-blue-800">
              Quản lý dữ liệu <ArrowRight size={15} aria-hidden="true" />
            </Link>
          </div>
          {summary ? recentImports.length > 0 ? (
            <div className="mt-4 overflow-x-auto">
              <table className="w-full min-w-[28rem] text-left text-sm">
                <thead className="text-xs text-slate-500">
                  <tr>
                    <th className="pb-2 text-center font-medium">Tệp</th>
                    <th className="pb-2 text-center font-medium">Trạng thái</th>
                    <th className="pb-2 text-center font-medium">Thành công / tổng</th>
                    <th className="pb-2 text-right font-medium">Ngày tạo</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {recentImports.slice(0, 5).map((item) => (
                    <tr key={`${item.fileName}-${item.createdAt}`}>
                      <td className="max-w-[12rem] sm:max-w-[18rem] lg:max-w-[24rem] xl:max-w-none truncate py-3 pr-4 font-medium text-slate-800" title={item.fileName}>{item.fileName}</td>
                      <td className="whitespace-nowrap py-3 px-2 text-center">
                        <span className={`inline-flex items-center gap-1 rounded-full px-2.5 py-1 text-xs font-semibold ${getImportStatusStyle(item.status, item.failedCount)}`}>
                          {isAlertImportStatus(item.status, item.failedCount) ? (
                            <AlertTriangle size={12} aria-hidden="true" />
                          ) : (
                            <CheckCircle2 size={12} aria-hidden="true" />
                          )}
                          {getImportStatusLabel(item.status, item.failedCount)}
                        </span>
                      </td>
                      <td className="whitespace-nowrap py-3 px-2 text-center tabular-nums text-slate-600">{item.successCount}/{item.totalRecords}</td>
                      <td className="whitespace-nowrap py-3 text-right text-xs text-slate-500">{formatDate(item.createdAt)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          ) : (
            <EmptyPanel message="Chưa có lô nhập dữ liệu gần đây." />
          ) : loading ? (
            <LoadingPanel />
          ) : (
            <EmptyPanel message="Không thể tải lịch sử nhập dữ liệu." />
          )}
        </article>

        <article className="flex min-w-0 flex-col justify-between rounded-2xl border border-blue-200/70 bg-gradient-to-br from-blue-50/80 via-white to-indigo-50/50 p-4 shadow-xs sm:p-6">
          <div>
            <div className="flex items-center gap-2">
              <Activity className="h-5 w-5 text-blue-700" aria-hidden="true" />
              <h2 className="font-bold text-slate-900">Hoạt động luyện thi & Bài tập</h2>
            </div>
            <p className="mt-2 text-xs sm:text-sm leading-6 text-slate-600">
              Hệ thống đang phục vụ đồng bộ dữ liệu thi thử Full Test và bài tập giữa học viên và ban quản trị. Kết quả nộp bài được ghi nhận và phân tích tức thì.
            </p>
            <div className="mt-4 rounded-xl border border-blue-100 bg-white/90 p-3.5 sm:p-4 shadow-2xs">
              <p className="text-xs font-bold uppercase tracking-wide text-blue-800">Tình trạng hệ thống học tập</p>
              <ul className="mt-3 space-y-2.5 text-xs sm:text-sm text-slate-700">
                <li className="flex items-center justify-between gap-2">
                  <span className="flex items-center gap-2 text-slate-600"><span className="h-2 w-2 shrink-0 rounded-full bg-emerald-500" />Bộ đề Full Test TOEIC</span>
                  <span className="shrink-0 font-bold text-slate-900">{summary ? `${summary.publishedMockTests ?? 0} đề thi` : "—"}</span>
                </li>
                <li className="flex items-center justify-between gap-2">
                  <span className="flex items-center gap-2 text-slate-600"><span className="h-2 w-2 shrink-0 rounded-full bg-blue-500" />Kho bài tập đọc Part 5-7</span>
                  <span className="shrink-0 font-bold text-slate-900">{summary ? `${summary.publishedReadingPassages} bài` : "—"}</span>
                </li>
                <li className="flex items-center justify-between gap-2">
                  <span className="flex items-center gap-2 text-slate-600"><span className="h-2 w-2 shrink-0 rounded-full bg-indigo-500" />Luyện nghe Dictation</span>
                  <span className="shrink-0 font-bold text-slate-900">Sẵn sàng 24/7</span>
                </li>
              </ul>
            </div>
          </div>
          <div className="mt-auto flex flex-wrap gap-3 pt-4">
            <Link href="/admin/content/mock-tests" className="inline-flex items-center gap-1 text-xs font-bold text-blue-700 hover:text-blue-900">
              Quản lý đề thi <ArrowRight size={14} aria-hidden="true" />
            </Link>
            <Link href="/admin/users" className="inline-flex items-center gap-1 text-xs font-bold text-slate-600 hover:text-slate-900">
              Tài khoản học viên <ArrowRight size={14} aria-hidden="true" />
            </Link>
          </div>
        </article>
      </section>

      <footer className="flex flex-wrap items-center justify-between gap-2 text-xs text-slate-500">
        <span>Dữ liệu thống kê được tổng hợp thời gian thực từ hoạt động của học viên trên toàn hệ thống.</span>
        {dashboard?.generatedAt ? <span>Cập nhật lúc {formatDate(dashboard.generatedAt)}</span> : null}
      </footer>
    </div>
  );
}

function MetricCard({ label, value, detail, icon, tone }: {
  label: string;
  value: string;
  detail: string;
  icon: React.ReactNode;
  tone: "blue" | "amber" | "rose" | "green" | "violet";
}) {
  const tones = {
    blue: "bg-blue-50 text-blue-700",
    amber: "bg-amber-50 text-amber-700",
    rose: "bg-rose-50 text-rose-700",
    green: "bg-emerald-50 text-emerald-700",
    violet: "bg-violet-50 text-violet-700",
  };
  return (
    <article className="flex min-w-0 flex-col justify-between rounded-2xl border border-slate-200 bg-white p-4 shadow-sm sm:p-5">
      <div className="flex items-start justify-between gap-3">
        <div className="min-w-0">
          <p className="text-[11px] sm:text-xs font-semibold uppercase tracking-wide text-slate-500">{label}</p>
          <p className="mt-2 sm:mt-3 break-words text-2xl sm:text-3xl font-bold tracking-tight text-slate-950">{value}</p>
        </div>
        <span className={`flex h-9 w-9 sm:h-10 sm:w-10 shrink-0 items-center justify-center rounded-xl ${tones[tone]}`}>{icon}</span>
      </div>
      <p className="mt-3 text-xs leading-5 text-slate-500">{detail}</p>
    </article>
  );
}

function SystemStatus({ label, status }: { label: string; status?: "UP" | "DOWN" }) {
  const connected = status === "UP";
  return (
    <span className="inline-flex items-center gap-2 rounded-xl border border-slate-200/90 bg-white px-3 py-2 text-xs font-bold text-slate-700 shadow-2xs">
      {label === "API" ? <Server size={14} className="text-blue-600" aria-hidden="true" /> : <Database size={14} className="text-emerald-600" aria-hidden="true" />}
      <span>{label}</span>
      <span className={`h-2.5 w-2.5 rounded-full ${status ? (connected ? "bg-emerald-500 ring-2 ring-emerald-200" : "bg-rose-500 ring-2 ring-rose-200") : "bg-slate-300"}`} />
      <span className="text-[11px] font-semibold text-slate-500">{connected ? "Sẵn sàng" : "Chưa kết nối"}</span>
    </span>
  );
}

function TicketCount({ label, count, style }: { label: string; count: number; style: string }) {
  return (
    <div className={`min-w-0 rounded-xl px-2.5 py-2.5 sm:px-3 sm:py-3 ${style}`}>
      <p className="break-words text-[10px] sm:text-[11px] font-semibold leading-4">{label}</p>
      <p className="mt-1 text-lg sm:text-xl font-bold tabular-nums">{count}</p>
    </div>
  );
}

function SmallStat({ label, value }: { label: string; value: string }) {
  return (
    <div className="min-w-0">
      <p className="truncate text-[11px] text-slate-500">{label}</p>
      <p className="mt-1 truncate text-sm font-semibold tabular-nums text-slate-800">{value}</p>
    </div>
  );
}

function LoadingPanel() {
  return (
    <div role="status" className="mt-5 flex min-h-24 items-center justify-center gap-2 text-sm text-slate-500">
      <RefreshCw className="h-4 w-4 animate-spin" aria-hidden="true" /> Đang tải dữ liệu…
    </div>
  );
}

function EmptyPanel({ message }: { message: string }) {
  return <p className="mt-5 rounded-xl bg-slate-50 px-4 py-5 text-center text-sm text-slate-500">{message}</p>;
}

function LoadError({ message, onRetry }: { message: string; onRetry: () => void }) {
  return (
    <div role="alert" className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-800">
      <span className="break-words">{message}</span>
      <button type="button" onClick={onRetry} className="shrink-0 font-semibold underline">Thử tải lại</button>
    </div>
  );
}

"use client";

import { startTransition, useEffect, useRef, useState, type FormEvent } from "react";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import {
  Bell,
  ChevronDown,
  Clock3,
  LogOut,
  KeyRound,
  Menu,
  Mail,
  Search,
  Save,
  UserRound,
  X,
} from "lucide-react";
import {
  changePassword,
  getAccountActivity,
  getCurrentUser,
  logoutAllSessions,
  logout as logoutSession,
  updateCurrentUserProfile,
  type AccountActivity,
} from "@/lib/api/auth";
import {
  getNotifications,
  getUnreadNotificationCount,
  markNotificationRead,
  markAllNotificationsRead,
  getReports,
  updateSupportReport,
  broadcastSupportReportChange,
  type AppNotification,
  type SupportReport,
} from "@/lib/api/support";
import {
  computeAdminAlertBreakdown,
  findUnreadSupportNotificationIds,
  formatBadgeCount,
} from "@/lib/notification-helpers";

type AdminProfile = {
  name: string;
  email: string;
};

const emptyProfile: AdminProfile = {
  name: "",
  email: "",
};

const pageNames: Record<string, string> = {
  "/admin": "Trang quản trị",
  "/admin/overview": "Bảng điều khiển",
  "/admin/content/vocabulary": "Quản lý từ vựng",
  "/admin/content/grammar": "Quản lý ngữ pháp",
  "/admin/content/listening": "Quản lý Listening",
  "/admin/content/reading": "Quản lý Reading",
  "/admin/content/questions": "Ngân hàng câu hỏi",
  "/admin/content/mock-tests": "Đề thi thử",
  "/admin/support/reports": "Phản hồi & Báo lỗi",
  "/admin/community": "Cộng đồng",
  "/admin/support/announcements": "Quản lý Thông báo",
  "/admin/billing/subscriptions": "Quản lý Gói học",
  "/admin/billing/transactions": "Lịch sử Giao dịch",
  "/admin/ai-review": "Kiểm duyệt AI",
  "/admin/data/import": "Quản lý dữ liệu",
  "/admin/users": "Quản lý người dùng",
  "/admin/settings": "Cài đặt hệ thống",
  "/admin/analytics": "Phân tích dữ liệu",
  "/admin/recommendation": "Đề xuất học tập",
};

function getInitials(name: string) {
  return name
    .trim()
    .split(/\s+/)
    .slice(-2)
    .map((part) => part[0]?.toLocaleUpperCase() ?? "")
    .join("");
}

function normalizeSearch(value: string) {
  return value
    .toLocaleLowerCase("vi")
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .replace(/đ/g, "d")
}

function activityActionLabel(action: string) {
  const labels: Record<string, string> = {
    CREATE: "Tạo mới",
    UPDATE: "Cập nhật",
    DELETE: "Xóa",
    DISABLE: "Khóa tài khoản",
    LOGOUT: "Đăng xuất",
    REVOKE_SESSIONS: "Đăng xuất tất cả thiết bị",
  };
  return labels[action] ?? action;
}

export function AdminHeader({ onMenuClick }: { onMenuClick: () => void }) {
  const pathname = usePathname();
  const router = useRouter();
  const [systemName, setSystemName] = useState("TOEIC MASTER");
  const [profile, setProfile] = useState(emptyProfile);
  const [draft, setDraft] = useState(emptyProfile);
  const [activities, setActivities] = useState<AccountActivity[]>([]);
  const [activityLoading, setActivityLoading] = useState(false);
  const [activityError, setActivityError] = useState("");
  const [menuOpen, setMenuOpen] = useState(false);
  const [dialog, setDialog] = useState<"profile" | "security" | "activity" | null>(null);
  const [searchQuery, setSearchQuery] = useState("");
  const [searchOpen, setSearchOpen] = useState(false);
  const [logoutError, setLogoutError] = useState("");
  const [notifications, setNotifications] = useState<AppNotification[]>([]);
  const [unreadNotifCount, setUnreadNotifCount] = useState(0);
  const [pendingReports, setPendingReports] = useState<SupportReport[]>([]);
  const [notifMenuOpen, setNotifMenuOpen] = useState(false);
  const notifMenuRef = useRef<HTMLDivElement>(null);
  const [profileError, setProfileError] = useState("");
  const [profileSaving, setProfileSaving] = useState(false);
  const [passwordForm, setPasswordForm] = useState({ currentPassword: "", newPassword: "", confirmPassword: "" });
  const [securityError, setSecurityError] = useState("");
  const [passwordSaving, setPasswordSaving] = useState(false);
  const [logoutAllSaving, setLogoutAllSaving] = useState(false);
  const searchInputRef = useRef<HTMLInputElement>(null);
  const profileMenuRef = useRef<HTMLDivElement>(null);
  const normalizedQuery = normalizeSearch(searchQuery.trim());
  const searchResults = normalizedQuery
    ? Object.entries(pageNames)
        .filter(([href, label]) => normalizeSearch(`${label} ${href}`).includes(normalizedQuery))
        .slice(0, 6)
    : [];

  useEffect(() => {
    try {
      const saved = localStorage.getItem("toeic_system_branding");
      if (saved) {
        const parsed = JSON.parse(saved);
        if (parsed?.systemName) setSystemName(parsed.systemName);
      }
    } catch {}

    const handleBrandingChange = (event: Event) => {
      const custom = event as CustomEvent<{ systemName?: string }>;
      if (custom.detail?.systemName) {
        setSystemName(custom.detail.systemName);
      }
    };
    window.addEventListener("toeic:system-settings-changed", handleBrandingChange);
    return () => window.removeEventListener("toeic:system-settings-changed", handleBrandingChange);
  }, []);

  useEffect(() => {
    let active = true;

    getCurrentUser()
      .then((user) => {
        if (!active) return;
        const currentProfile = { name: user.fullName, email: user.email };
        startTransition(() => {
          setProfile(currentProfile);
          setDraft(currentProfile);
        });
      })
      .catch(() => {
        if (active) router.replace("/login");
      });

    const handleProfileUpdate = (event: Event) => {
      const custom = event as CustomEvent<{ name?: string; email?: string }>;
      if (custom.detail) {
        setProfile((prev) => ({
          name: custom.detail.name ?? prev.name,
          email: custom.detail.email ?? prev.email,
        }));
      }
    };
    window.addEventListener("toeic:user-profile-updated", handleProfileUpdate);

    return () => {
      active = false;
      window.removeEventListener("toeic:user-profile-updated", handleProfileUpdate);
    };
  }, [router]);

  useEffect(() => {
    let active = true;
    const loadNotifs = async () => {
      try {
        const [list, count, reports] = await Promise.all([
          getNotifications(100).catch(() => []),
          getUnreadNotificationCount().catch(() => 0),
          getReports().catch(() => []),
        ]);
        if (active) {
          setNotifications(list);
          setUnreadNotifCount(count);
          setPendingReports(reports.filter((r) => r.status === "PENDING"));
        }
      } catch {
        // ignore
      }
    };
    void loadNotifs();
    const interval = window.setInterval(() => void loadNotifs(), 30_000);
    window.addEventListener("notification-updated", loadNotifs);
    window.addEventListener("support-reports-updated", loadNotifs);
    return () => {
      active = false;
      window.clearInterval(interval);
      window.removeEventListener("notification-updated", loadNotifs);
      window.removeEventListener("support-reports-updated", loadNotifs);
    };
  }, [pathname]);

  useEffect(() => {
    if (!notifMenuOpen) return;

    function closeOnOutside(event: PointerEvent) {
      if (notifMenuRef.current && !notifMenuRef.current.contains(event.target as Node)) {
        setNotifMenuOpen(false);
      }
    }

    document.addEventListener("pointerdown", closeOnOutside);
    return () => document.removeEventListener("pointerdown", closeOnOutside);
  }, [notifMenuOpen]);

  useEffect(() => {
    if (!menuOpen && !dialog) return;

    function closeOnEscape(event: KeyboardEvent) {
      if (event.key === "Escape") {
        setMenuOpen(false);
        setDialog(null);
      }
    }

    window.addEventListener("keydown", closeOnEscape);
    return () => window.removeEventListener("keydown", closeOnEscape);
  }, [menuOpen, dialog]);

  useEffect(() => {
    if (!menuOpen) return;

    function closeOnOutside(event: PointerEvent) {
      if (profileMenuRef.current && !profileMenuRef.current.contains(event.target as Node)) {
        setMenuOpen(false);
      }
    }

    document.addEventListener("pointerdown", closeOnOutside);
    return () => document.removeEventListener("pointerdown", closeOnOutside);
  }, [menuOpen]);

  useEffect(() => {
    function handleSearchShortcut(event: KeyboardEvent) {
      if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === "k") {
        event.preventDefault();
        searchInputRef.current?.focus();
        setSearchOpen(true);
      }

      if (event.key === "Escape") setSearchOpen(false);
    }

    window.addEventListener("keydown", handleSearchShortcut);
    return () => window.removeEventListener("keydown", handleSearchShortcut);
  }, []);

  function openProfile() {
    setDraft(profile);
    setProfileError("");
    setMenuOpen(false);
    setDialog("profile");
  }

  async function saveProfile(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setProfileError("");
    setProfileSaving(true);
    try {
      const saved = await updateCurrentUserProfile(draft.name.trim(), draft.email.trim());
      const updated = { name: saved.fullName, email: saved.email };
      setProfile(updated);
      setDraft(updated);
      setDialog(null);
      window.dispatchEvent(new CustomEvent("toeic:user-profile-updated", { detail: updated }));
    } catch (error) {
      setProfileError(error instanceof Error ? error.message : "Không thể cập nhật hồ sơ. Vui lòng thử lại.");
    } finally {
      setProfileSaving(false);
    }
  }

  async function openActivity() {
    setActivities([]);
    setActivityError("");
    setActivityLoading(true);
    setMenuOpen(false);
    setDialog("activity");
    try {
      setActivities(await getAccountActivity());
    } catch (error) {
      setActivityError(error instanceof Error ? error.message : "Không thể tải lịch sử thao tác.");
    } finally {
      setActivityLoading(false);
    }
  }

  function openSecurity() {
    setPasswordForm({ currentPassword: "", newPassword: "", confirmPassword: "" });
    setSecurityError("");
    setMenuOpen(false);
    setDialog("security");
  }

  async function handlePasswordChange(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setSecurityError("");
    if (passwordForm.newPassword !== passwordForm.confirmPassword) {
      setSecurityError("Mật khẩu xác nhận không khớp.");
      return;
    }

    setPasswordSaving(true);
    try {
      await changePassword(passwordForm.currentPassword, passwordForm.newPassword);
      router.replace("/login");
      router.refresh();
    } catch (error) {
      setSecurityError(error instanceof Error ? error.message : "Không thể đổi mật khẩu. Vui lòng thử lại.");
    } finally {
      setPasswordSaving(false);
    }
  }

  async function handleLogoutAll() {
    if (!window.confirm("Bạn sẽ đăng xuất khỏi tất cả thiết bị. Tiếp tục?")) return;
    setLogoutError("");
    setLogoutAllSaving(true);
    try {
      await logoutAllSessions();
      document.documentElement.classList.remove("dark");
      ["accessToken", "refreshToken", "token", "authToken", "currentUser", "auth"].forEach((key) => {
        try {
          localStorage.removeItem(key);
          sessionStorage.removeItem(key);
        } catch {}
      });
      router.replace("/login");
      router.refresh();
    } catch (error) {
      // Nếu phiên đã hết hạn trên server hoặc trả về lỗi, tiến hành dọn sạch phiên client và điều hướng
      const isExpired = error instanceof Error && (error.message.includes("hết hạn") || error.message.includes("401"));
      if (isExpired) {
        document.documentElement.classList.remove("dark");
        ["accessToken", "refreshToken", "token", "authToken", "currentUser", "auth"].forEach((key) => {
          try {
            localStorage.removeItem(key);
            sessionStorage.removeItem(key);
          } catch {}
        });
        router.replace("/login");
        router.refresh();
        return;
      }
      setLogoutError(error instanceof Error ? error.message : "Không thể đăng xuất các thiết bị.");
    } finally {
      setLogoutAllSaving(false);
    }
  }

  async function handleLogout() {
    setLogoutError("");
    try {
      await logoutSession();
    } catch (error) {
      console.warn("Lỗi khi gọi API đăng xuất, tiếp tục đăng xuất client:", error);
    } finally {
      document.documentElement.classList.remove("dark");
      ["accessToken", "refreshToken", "token", "authToken", "currentUser", "auth"].forEach((key) => {
        try {
          localStorage.removeItem(key);
          sessionStorage.removeItem(key);
        } catch {}
      });
      router.replace("/login");
      router.refresh();
    }
  }

  function openSearchResult(href: string) {
    setSearchQuery("");
    setSearchOpen(false);
    router.push(href);
  }

  return (
    <>
      <header className="sticky top-0 z-30 flex h-16 items-center gap-3 border-b border-slate-200/80 bg-white/95 px-4 backdrop-blur-xl md:h-[76px] md:gap-6 md:px-8">
        <button
          type="button"
          aria-label="Mở điều hướng"
          onClick={onMenuClick}
          className="flex h-10 w-10 shrink-0 items-center justify-center rounded-lg text-slate-600 hover:bg-slate-100 lg:hidden"
        >
          <Menu aria-hidden="true" className="h-5 w-5" />
        </button>

        <div className="flex min-w-0 flex-1 items-center gap-3 lg:w-[15rem] xl:w-[17rem] lg:flex-none">
          <span className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-gradient-to-tr from-blue-700 to-blue-500 text-sm font-bold text-white shadow-md shadow-blue-500/20">AI</span>
          <span className="min-w-0">
            <span className="flex items-center gap-2">
              <span className="truncate text-sm font-bold tracking-tight text-slate-900">{systemName}</span>
              <span className="rounded border border-blue-200 bg-blue-50 px-1.5 py-0.5 text-[10px] font-bold text-blue-700">PRO</span>
            </span>
            <span className="block text-xs font-medium text-slate-400">Admin Workspace</span>
          </span>
        </div>

        <div className="hidden w-full max-w-xl flex-1 items-center xl:flex">
          <label className="sr-only" htmlFor="admin-search">Tìm kiếm hệ thống</label>
          <div className="relative w-full">
            <Search aria-hidden="true" className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
            <input
              ref={searchInputRef}
              id="admin-search"
              type="search"
              placeholder="Tìm kiếm học viên, bài giảng, mã đề (Ctrl + K)..."
              value={searchQuery}
              onChange={(event) => setSearchQuery(event.target.value)}
              onFocus={() => setSearchOpen(true)}
              onBlur={() => setSearchOpen(false)}
              onKeyDown={(event) => {
                if (event.key === "Enter" && searchResults[0]) {
                  event.preventDefault();
                  openSearchResult(searchResults[0][0]);
                }
              }}
              aria-label="Tìm nhanh trang quản trị"
              aria-controls="admin-search-results"
              aria-autocomplete="list"
              className="h-11 w-full rounded-xl border border-slate-200 bg-slate-50 pl-10 pr-20 text-sm text-on-surface placeholder:text-slate-400 focus:border-blue-500 focus:bg-white focus:outline-none focus:ring-2 focus:ring-blue-100"
            />
            <kbd className="pointer-events-none absolute right-3 top-1/2 -translate-y-1/2 rounded border border-slate-200 bg-white px-1.5 py-0.5 text-[10px] text-slate-400">Ctrl K</kbd>
            {searchOpen && normalizedQuery ? (
              <div id="admin-search-results" role="listbox" aria-label="Kết quả tìm kiếm" className="absolute left-0 right-0 top-full z-40 mt-2 overflow-hidden rounded-xl border border-slate-200 bg-white p-1.5 shadow-xl shadow-slate-900/10">
                {searchResults.length > 0 ? searchResults.map(([href, label]) => (
                  <button
                    key={href}
                    type="button"
                    role="option"
                    aria-selected={pathname === href}
                    onMouseDown={(event) => event.preventDefault()}
                    onClick={() => openSearchResult(href)}
                    className="flex w-full items-center justify-between rounded-lg px-3 py-2.5 text-left text-sm text-slate-700 hover:bg-slate-50 aria-selected:bg-blue-50 aria-selected:text-blue-700"
                  >
                    <span>{label}</span>
                    <span className="ml-4 text-[11px] text-slate-400">{href}</span>
                  </button>
                )) : (
                  <p className="px-3 py-4 text-center text-sm text-slate-500">Không tìm thấy trang phù hợp.</p>
                )}
              </div>
            ) : null}
          </div>
        </div>

        <div className="ml-auto flex shrink-0 items-center gap-2">
          {/* Notification Bell */}
          <div className="relative" ref={notifMenuRef}>
            {(() => {
              const pendingTicketCodes = new Set(pendingReports.map((r) => r.ticketCode));
              const breakdown = computeAdminAlertBreakdown(
                notifications,
                pendingReports,
                unreadNotifCount
              );
              const unreadNonTicketNotifs =
                breakdown.unreadSupportNotifsCount +
                breakdown.unreadUserNotifsCount +
                breakdown.unreadBillingNotifsCount +
                breakdown.unreadOtherNotifsCount;
              const totalAlertCount = breakdown.totalAlertCount;
              // Danh sách thông báo hệ thống không hiển thị lại ticket đã xuất hiện ở danh sách chờ xử lý phía trên
              const systemNotifications = notifications.filter(
                (n) => !(n.type === "SUPPORT_REPORT_NEW" && pendingTicketCodes.has(n.referenceId || ""))
              );
              return (
                <>
                  <button
                    type="button"
                    onClick={() => setNotifMenuOpen((prev) => !prev)}
                    aria-label="Thông báo và yêu cầu hỗ trợ"
                    className="relative flex h-10 w-10 items-center justify-center rounded-xl border border-slate-200 bg-white text-slate-600 hover:bg-slate-50 transition cursor-pointer"
                  >
                    <Bell className="h-4.5 w-4.5 text-slate-600" />
                    {totalAlertCount > 0 && (
                      <span
                        aria-label={`${totalAlertCount} thông báo chưa đọc`}
                        className="absolute -top-1.5 -right-1.5 flex h-5 min-w-5 items-center justify-center rounded-full bg-rose-600 px-1 text-[10px] font-bold leading-none text-white tabular-nums shadow-xs"
                      >
                        {formatBadgeCount(totalAlertCount)}
                      </span>
                    )}
                  </button>
                  {notifMenuOpen && (
                    <div className="absolute right-0 top-full z-40 mt-2 w-84 sm:w-96 overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-xl shadow-slate-900/10 animate-in fade-in zoom-in duration-150">
                      <div className="flex items-center justify-between border-b border-slate-100 px-4 py-3 bg-slate-50/70">
                        <div className="flex items-center gap-1.5">
                          <span className="text-xs font-bold text-slate-900">Thông báo & Yêu cầu</span>
                          {totalAlertCount > 0 && (
                            <span className="rounded-full bg-rose-50 px-1.5 py-0.5 text-[10px] font-bold text-rose-600 border border-rose-200">
                              {totalAlertCount}
                            </span>
                          )}
                        </div>
                        <div className="flex items-center gap-2">
                          {(unreadNotifCount > 0 || unreadNonTicketNotifs > 0) && (
                            <button
                              type="button"
                              onClick={async () => {
                                await markAllNotificationsRead().catch(() => {});
                                setNotifications((prev) => prev.map((n) => ({ ...n, isRead: true })));
                                setUnreadNotifCount(0);
                                window.dispatchEvent(new Event("notification-updated"));
                              }}
                              className="text-[11px] font-semibold text-slate-500 hover:text-blue-600 transition cursor-pointer"
                            >
                              Đã đọc tất cả
                            </button>
                          )}
                          <Link
                            href="/admin/support/reports"
                            onClick={() => setNotifMenuOpen(false)}
                            className="text-[11px] font-semibold text-blue-600 hover:underline"
                          >
                            Xem tất cả ↗
                          </Link>
                        </div>
                      </div>
                      <div className="max-h-80 overflow-y-auto divide-y divide-slate-100">
                        {/* Danh sách ticket học viên chờ xử lý */}
                        {pendingReports.length > 0 && (
                          <div className="bg-amber-50/50 px-3.5 py-1.5 border-b border-amber-100 flex items-center justify-between">
                            <span className="text-[10px] font-bold uppercase tracking-wide text-amber-800">
                              Học viên gửi yêu cầu ({pendingReports.length})
                            </span>
                            <span className="text-[10px] font-medium text-amber-600">Chờ xử lý</span>
                          </div>
                        )}
                        {pendingReports.map((report) => (
                          <Link
                            key={report.id}
                            href={`/admin/support/reports?ticket=${encodeURIComponent(report.ticketCode)}`}
                            onClick={async () => {
                              setNotifMenuOpen(false);
                              const relatedNotifIds = findUnreadSupportNotificationIds(
                                notifications,
                                report.ticketCode
                              );
                              setPendingReports((prev) => prev.filter((r) => r.id !== report.id));
                              if (relatedNotifIds.length > 0) {
                                const idSet = new Set(relatedNotifIds);
                                setNotifications((prev) =>
                                  prev.map((n) => (idSet.has(n.id) ? { ...n, isRead: true } : n))
                                );
                                setUnreadNotifCount((prev) =>
                                  Math.max(0, prev - relatedNotifIds.length)
                                );
                              }
                              try {
                                await Promise.all([
                                  updateSupportReport(report.id, {
                                    status: "IN_PROGRESS",
                                    priority: report.priority,
                                  }),
                                  ...relatedNotifIds.map((nid) =>
                                    markNotificationRead(nid).catch(() => {})
                                  ),
                                ]);
                                broadcastSupportReportChange("STATUS_CHANGE", { id: report.id, status: "IN_PROGRESS" });
                              } catch (e) {
                                console.warn(e);
                              }
                            }}
                            className="block px-4 py-3 text-left transition hover:bg-amber-50/50 bg-amber-50/15"
                          >
                            <div className="flex items-center justify-between gap-1 mb-1">
                              <span className="inline-flex items-center gap-1 rounded bg-amber-100 px-1.5 py-0.5 text-[10px] font-bold text-amber-800">
                                #{report.ticketCode}
                              </span>
                              <span className="rounded bg-rose-50 px-1.5 py-0.5 text-[9px] font-bold text-rose-600 border border-rose-200">
                                Chờ xử lý
                              </span>
                            </div>
                            <p className="text-xs font-bold text-slate-800 line-clamp-1">{report.title}</p>
                            <p className="text-[11px] text-slate-500 line-clamp-1 mt-0.5">
                              Từ: <span className="font-medium text-slate-700">{report.userName || "Học viên"}</span> ({report.userEmail})
                            </p>
                            <span className="mt-1 block text-[10px] text-slate-400">
                              {new Date(report.createdAt).toLocaleTimeString("vi-VN", { hour: "2-digit", minute: "2-digit" })} • {new Date(report.createdAt).toLocaleDateString("vi-VN")}
                            </span>
                          </Link>
                        ))}

                        {/* Thông báo hệ thống */}
                        {systemNotifications.length > 0 && systemNotifications.map((notif) => (
                          <Link
                            key={notif.id}
                            href={notif.linkUrl || "/admin/support/reports"}
                            onClick={async () => {
                              setNotifMenuOpen(false);
                              if (!notif.isRead) {
                                setNotifications((prev) =>
                                  prev.map((n) => (n.id === notif.id ? { ...n, isRead: true } : n))
                                );
                                setUnreadNotifCount((prev) => Math.max(0, prev - 1));
                                await markNotificationRead(notif.id).catch(() => {});
                                window.dispatchEvent(new Event("notification-updated"));
                              }
                            }}
                            className={`block px-4 py-3 text-left transition hover:bg-slate-50 ${
                              !notif.isRead ? "bg-blue-50/40" : ""
                            }`}
                          >
                            <p className="text-xs font-bold text-slate-800 line-clamp-1">{notif.title}</p>
                            <p className="text-[11px] text-slate-500 line-clamp-2 mt-0.5">{notif.message}</p>
                            <span className="mt-1 block text-[10px] text-slate-400">
                              {new Date(notif.createdAt).toLocaleTimeString("vi-VN", { hour: "2-digit", minute: "2-digit" })}
                            </span>
                          </Link>
                        ))}

                        {totalAlertCount === 0 && (
                          <p className="px-4 py-8 text-center text-xs text-slate-400">Không có thông báo hoặc yêu cầu mới cần xử lý.</p>
                        )}
                      </div>
                    </div>
                  )}
                </>
              );
            })()}
          </div>

          <div className="relative" ref={profileMenuRef}>
            <button
              type="button"
              aria-expanded={menuOpen}
              aria-haspopup="menu"
              onClick={() => setMenuOpen((open) => !open)}
              className="flex items-center gap-2 rounded-xl border border-slate-200 bg-white p-1.5 pr-2.5 text-left transition-colors hover:bg-slate-50 md:pr-3"
            >
              <span className="flex h-9 w-9 items-center justify-center rounded-lg bg-[#dce8ff] text-xs font-bold text-[#2346a8]">
                {getInitials(profile.name) || "AD"}
              </span>
              <span className="hidden min-w-0 sm:block">
                <span className="block max-w-36 truncate text-xs font-semibold text-on-surface">{profile.name}</span>
                <span className="block text-[10px] text-on-surface-variant">Quản trị viên</span>
              </span>
              <ChevronDown aria-hidden="true" className="h-4 w-4 text-on-surface-variant" />
            </button>

            {menuOpen ? (
              <div role="menu" className="absolute right-0 top-full z-40 mt-2 w-72 overflow-hidden rounded-xl border border-slate-200 bg-white shadow-xl shadow-slate-900/10">
                <div className="border-b border-slate-100 px-4 py-3.5">
                  <p className="truncate text-sm font-semibold text-slate-900">{profile.name || "Đang tải tài khoản..."}</p>
                  <p className="mt-1.5 flex items-center gap-2 truncate text-xs text-slate-500">
                    <Mail aria-hidden="true" className="h-3.5 w-3.5 shrink-0" />
                    {profile.email}
                  </p>
                </div>
                <div className="p-1.5">
                  <button role="menuitem" type="button" onClick={openProfile} className="flex w-full items-center gap-3 rounded-lg px-3 py-2.5 text-left text-sm text-slate-700 hover:bg-slate-50">
                    <UserRound aria-hidden="true" className="h-4 w-4 text-slate-500" />
                    Chỉnh sửa hồ sơ
                  </button>
                  <p className="px-3 pb-1 pt-3 text-[10px] font-semibold uppercase tracking-wide text-slate-400">Bảo mật</p>
                  <button role="menuitem" type="button" onClick={openSecurity} className="flex w-full items-center gap-3 rounded-lg px-3 py-2.5 text-left text-sm text-slate-700 hover:bg-slate-50">
                    <KeyRound aria-hidden="true" className="h-4 w-4 text-slate-500" />
                    Đổi mật khẩu
                  </button>
                  <button role="menuitem" type="button" disabled={logoutAllSaving} onClick={handleLogoutAll} className="flex w-full items-center gap-3 rounded-lg px-3 py-2.5 text-left text-sm text-slate-700 hover:bg-slate-50 disabled:cursor-wait disabled:opacity-60">
                    <LogOut aria-hidden="true" className="h-4 w-4 text-slate-500" />
                    {logoutAllSaving ? "Đang đăng xuất..." : "Đăng xuất tất cả thiết bị"}
                  </button>
                  <p className="px-3 pb-1 pt-3 text-[10px] font-semibold uppercase tracking-wide text-slate-400">Hoạt động gần đây</p>
                  <button role="menuitem" type="button" onClick={openActivity} className="flex w-full items-center gap-3 rounded-lg px-3 py-2.5 text-left text-sm text-slate-700 hover:bg-slate-50">
                    <Clock3 aria-hidden="true" className="h-4 w-4 text-slate-500" />
                    Xem lịch sử thao tác
                  </button>
                  <div className="my-1 border-t border-slate-100" />
                  {logoutError ? <p role="alert" className="px-3 py-2 text-xs text-rose-700">{logoutError}</p> : null}
                  <button role="menuitem" type="button" onClick={handleLogout} className="flex w-full items-center gap-3 rounded-lg px-3 py-2.5 text-left text-sm font-medium text-rose-600 hover:bg-rose-50">
                    <LogOut aria-hidden="true" className="h-4 w-4" />
                    Đăng xuất
                  </button>
                </div>
              </div>
            ) : null}
          </div>
        </div>
      </header>

      {dialog ? (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/40 p-4" onMouseDown={(event) => {
          if (event.target === event.currentTarget) setDialog(null);
        }}>
          <section role="dialog" aria-modal="true" aria-labelledby="admin-dialog-title" className="w-full max-w-lg overflow-hidden rounded-2xl bg-white shadow-2xl">
            <div className="flex items-center justify-between border-b border-slate-100 px-5 py-4">
              <div>
                <p className="text-[10px] font-semibold uppercase tracking-[0.14em] text-slate-400">Tài khoản quản trị</p>
                <h2 id="admin-dialog-title" className="mt-1 text-lg font-semibold text-slate-900">
                  {dialog === "profile" ? "Chỉnh sửa hồ sơ" : dialog === "security" ? "Đổi mật khẩu" : "Lịch sử thao tác"}
                </h2>
              </div>
              <button type="button" aria-label="Đóng" onClick={() => setDialog(null)} className="flex h-9 w-9 items-center justify-center rounded-lg text-slate-500 hover:bg-slate-100 hover:text-slate-800">
                <X aria-hidden="true" className="h-4 w-4" />
              </button>
            </div>

            {dialog === "profile" ? (
              <form onSubmit={saveProfile} className="space-y-4 p-5">
                <div className="flex items-center gap-3 rounded-xl bg-slate-50 p-3">
                  <span className="flex h-12 w-12 items-center justify-center rounded-xl bg-[#dce8ff] text-sm font-bold text-[#2346a8]">
                    {getInitials(profile.name) || "AD"}
                  </span>
                  <div>
                    <p className="text-sm font-semibold text-slate-800">Quản trị viên</p>
                    <p className="mt-0.5 text-xs text-slate-500">Thông tin hiển thị trong không gian quản trị</p>
                  </div>
                </div>
                <label className="block text-sm font-medium text-slate-700">
                  Họ và tên
                  <input required maxLength={80} value={draft.name} onChange={(event) => setDraft({ ...draft, name: event.target.value })} className="mt-1.5 h-10 w-full rounded-lg border border-slate-200 px-3 text-sm outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-100" />
                </label>
                <label className="block text-sm font-medium text-slate-700">
                  Email
                  <input required maxLength={120} type="email" value={draft.email} onChange={(event) => setDraft({ ...draft, email: event.target.value })} className="mt-1.5 h-10 w-full rounded-lg border border-slate-200 px-3 text-sm outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-100" />
                </label>
                {profileError ? <p role="alert" className="text-sm text-rose-700">{profileError}</p> : null}
                <div className="flex justify-end gap-2 border-t border-slate-100 pt-4">
                  <button type="button" onClick={() => setDialog(null)} className="rounded-lg px-3 py-2 text-sm font-medium text-slate-600 hover:bg-slate-100">Hủy</button>
                  <button type="submit" disabled={profileSaving} className="inline-flex items-center gap-2 rounded-lg bg-blue-700 px-3 py-2 text-sm font-semibold text-white hover:bg-blue-800 disabled:cursor-wait disabled:opacity-60">
                    <Save aria-hidden="true" className="h-4 w-4" /> {profileSaving ? "Đang lưu..." : "Lưu hồ sơ"}
                  </button>
                </div>
              </form>
            ) : dialog === "security" ? (
              <form onSubmit={handlePasswordChange} className="space-y-4 p-5">
                <p className="text-sm text-slate-600">Đổi mật khẩu cho tài khoản {profile.email}. Bạn sẽ cần đăng nhập lại trên các thiết bị.</p>
                <label className="block text-sm font-medium text-slate-700">
                  Mật khẩu hiện tại
                  <input required maxLength={72} type="password" autoComplete="current-password" value={passwordForm.currentPassword} onChange={(event) => setPasswordForm({ ...passwordForm, currentPassword: event.target.value })} className="mt-1.5 h-10 w-full rounded-lg border border-slate-200 px-3 text-sm outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-100" />
                </label>
                <label className="block text-sm font-medium text-slate-700">
                  Mật khẩu mới
                  <input required minLength={8} maxLength={72} type="password" autoComplete="new-password" value={passwordForm.newPassword} onChange={(event) => setPasswordForm({ ...passwordForm, newPassword: event.target.value })} className="mt-1.5 h-10 w-full rounded-lg border border-slate-200 px-3 text-sm outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-100" />
                </label>
                <label className="block text-sm font-medium text-slate-700">
                  Xác nhận mật khẩu mới
                  <input required minLength={8} maxLength={72} type="password" autoComplete="new-password" value={passwordForm.confirmPassword} onChange={(event) => setPasswordForm({ ...passwordForm, confirmPassword: event.target.value })} className="mt-1.5 h-10 w-full rounded-lg border border-slate-200 px-3 text-sm outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-100" />
                </label>
                {securityError ? <p role="alert" className="text-sm text-rose-700">{securityError}</p> : null}
                <div className="flex justify-end gap-2 border-t border-slate-100 pt-4">
                  <button type="button" onClick={() => setDialog(null)} className="rounded-lg px-3 py-2 text-sm font-medium text-slate-600 hover:bg-slate-100">Hủy</button>
                  <button type="submit" disabled={passwordSaving} className="inline-flex items-center gap-2 rounded-lg bg-blue-700 px-3 py-2 text-sm font-semibold text-white hover:bg-blue-800 disabled:cursor-wait disabled:opacity-60">
                    <KeyRound aria-hidden="true" className="h-4 w-4" /> {passwordSaving ? "Đang cập nhật..." : "Cập nhật mật khẩu"}
                  </button>
                </div>
              </form>
            ) : (
              <div className="flex flex-col">
                <div className="max-h-[60vh] overflow-y-auto custom-scrollbar p-5">
                  {activityLoading ? (
                    <p role="status" className="py-8 text-center text-sm text-slate-500">Đang tải lịch sử thao tác...</p>
                  ) : activityError ? (
                    <p role="alert" className="py-8 text-center text-sm text-rose-700">{activityError}</p>
                  ) : activities.length > 0 ? (
                    <ol className="space-y-0">
                      {activities.map((entry, index) => (
                        <li key={entry.id} className="relative flex gap-3 pb-5 last:pb-0">
                          {index < activities.length - 1 ? <span aria-hidden="true" className="absolute left-[7px] top-4 h-full w-px bg-slate-200" /> : null}
                          <span className="relative mt-1 h-3.5 w-3.5 shrink-0 rounded-full border-2 border-blue-500 bg-white" />
                          <div className="min-w-0 flex-1">
                            <p className="text-sm font-medium text-slate-800">{activityActionLabel(entry.action)}</p>
                            <p className="mt-0.5 truncate text-xs text-slate-500">{entry.summary || entry.entityType}</p>
                            <time dateTime={entry.createdAt} className="mt-1 block text-[11px] text-slate-400">
                              {new Date(entry.createdAt).toLocaleString("vi-VN", { dateStyle: "medium", timeStyle: "short" })}
                            </time>
                          </div>
                        </li>
                      ))}
                    </ol>
                  ) : (
                    <div className="py-8 text-center">
                      <Clock3 aria-hidden="true" className="mx-auto h-8 w-8 text-slate-300" />
                      <p className="mt-3 text-sm font-medium text-slate-700">Chưa có thao tác nào</p>
                      <p className="mt-1 text-xs text-slate-500">Các thao tác CRUD thực hiện bằng tài khoản này sẽ xuất hiện tại đây.</p>
                    </div>
                  )}
                </div>
                <div className="flex justify-end border-t border-slate-100 p-4">
                  <button type="button" onClick={() => setDialog(null)} className="rounded-lg border border-slate-200 bg-white px-4 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50">
                    Đóng
                  </button>
                </div>
              </div>
            )}
          </section>
        </div>
      ) : null}
    </>
  );
}

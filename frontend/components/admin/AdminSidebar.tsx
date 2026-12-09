"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { getCurrentUser, type AuthUser } from "@/lib/api/auth";
import {
  getNotifications,
  getReports,
  getUnreadNotificationCount,
} from "@/lib/api/support";
import { computeAdminAlertBreakdown, formatBadgeCount } from "@/lib/notification-helpers";
import { 
  LayoutDashboard, 
  BookA,
  SpellCheck,
  Headphones,
  BookOpen,
  FileQuestion,
  FileBadge,
  MessageSquareWarning,
  MessagesSquare,
  Megaphone,
  CreditCard,
  Receipt,
  Database,
  Settings,
  Users,
  X,
} from "lucide-react";

const navGroups = [
  {
    title: "Tổng quan",
    items: [
      { label: "Bảng điều khiển", href: "/admin/overview", icon: LayoutDashboard },
    ],
  },
  {
    title: "Nội dung",
    items: [
      { label: "Từ vựng", href: "/admin/content/vocabulary", icon: BookA },
      { label: "Ngữ pháp", href: "/admin/content/grammar", icon: SpellCheck },
      { label: "Listening", href: "/admin/content/listening", icon: Headphones },
      { label: "Reading", href: "/admin/content/reading", icon: BookOpen },
      { label: "Ngân hàng câu hỏi", href: "/admin/content/questions", icon: FileQuestion },
      { label: "Đề thi thử", href: "/admin/content/mock-tests", icon: FileBadge },
    ],
  },
  {
    title: "Chăm sóc",
    items: [
      { label: "Phản hồi & Báo lỗi", href: "/admin/support/reports", icon: MessageSquareWarning },
      { label: "Cộng đồng", href: "/admin/community", icon: MessagesSquare },
      { label: "Thông báo", href: "/admin/support/announcements", icon: Megaphone },
    ],
  },
  {
    title: "Doanh thu",
    items: [
      { label: "Gói học", href: "/admin/billing/subscriptions", icon: CreditCard },
      { label: "Giao dịch", href: "/admin/billing/transactions", icon: Receipt },
    ],
  },
  {
    title: "Hệ thống",
    items: [
      { label: "Dữ liệu", href: "/admin/data/import", icon: Database },
      { label: "Người dùng", href: "/admin/users", icon: Users },
      { label: "Cài đặt", href: "/admin/settings", icon: Settings },
    ],
  },
];

export function AdminSidebar({ isOpen, onClose }: { isOpen: boolean; onClose: () => void }) {
  const pathname = usePathname();
  const [role, setRole] = useState<AuthUser["role"] | null>(null);
  const [roleLoadFailed, setRoleLoadFailed] = useState(false);
  const [supportBadgeCount, setSupportBadgeCount] = useState<number>(0);
  const [userBadgeCount, setUserBadgeCount] = useState<number>(0);
  const [billingBadgeCount, setBillingBadgeCount] = useState<number>(0);

  useEffect(() => {
    let active = true;
    getCurrentUser()
      .then((user) => {
        if (active) setRole(user.role);
      })
      .catch(() => {
        if (active) setRoleLoadFailed(true);
      });

    const refreshAlerts = () => {
      Promise.all([
        getReports().catch(() => []),
        getNotifications(100).catch(() => []),
        getUnreadNotificationCount().catch(() => 0),
      ])
        .then(([reports, notifs, unreadCount]) => {
          if (!active) return;
          const pending = reports.filter((r) => r.status === "PENDING");
          const breakdown = computeAdminAlertBreakdown(notifs, pending, unreadCount);
          setSupportBadgeCount(breakdown.supportBadgeCount);
          setUserBadgeCount(breakdown.userBadgeCount);
          setBillingBadgeCount(breakdown.billingBadgeCount);
        })
        .catch(() => {});
    };

    refreshAlerts();
    window.addEventListener("support-reports-updated", refreshAlerts);
    window.addEventListener("notification-updated", refreshAlerts);

    return () => {
      active = false;
      window.removeEventListener("support-reports-updated", refreshAlerts);
      window.removeEventListener("notification-updated", refreshAlerts);
    };
  }, [pathname]);

  const visibleGroups = role === "TEACHER"
    ? navGroups
        .filter((group) => group.title === "Nội dung" || group.title === "Chăm sóc" || group.title === "Hệ thống")
        .map((group) => group.title === "Hệ thống"
          ? { ...group, title: "Cài đặt", items: group.items.filter((item) => item.href === "/admin/settings") }
          : group)
    : role === "ADMIN" ? navGroups : [];

  return (
    <>
      {isOpen ? (
        <button
          type="button"
          aria-label="Đóng điều hướng"
          onClick={onClose}
          className="fixed inset-0 z-40 bg-slate-950/40 lg:hidden"
        />
      ) : null}
      <aside className={`fixed left-0 top-16 z-50 flex h-[calc(100dvh-4rem)] w-64 xl:w-72 md:top-[76px] md:h-[calc(100dvh-76px)] flex-col border-r border-slate-200 bg-white text-slate-800 shadow-sm transition-transform duration-200 lg:translate-x-0 ${isOpen ? "translate-x-0" : "-translate-x-full"}`}>
      <div className="flex h-12 shrink-0 items-center justify-end border-b border-slate-100 px-4 lg:hidden">
        <button type="button" aria-label="Đóng điều hướng" onClick={onClose} className="flex h-8 w-8 items-center justify-center rounded-lg text-slate-500 hover:bg-slate-100">
          <X aria-hidden="true" className="h-4 w-4" />
        </button>
      </div>

      {/* Navigation */}
      <div className="flex-1 overflow-y-auto px-4 py-4 scrollbar-thin scrollbar-thumb-slate-200 scrollbar-track-transparent">
        <nav className="space-y-6">
          {roleLoadFailed ? (
            <p role="alert" className="px-2 text-xs text-rose-700">Không thể tải quyền điều hướng.</p>
          ) : role === null ? (
            <p role="status" className="px-2 text-xs text-slate-500">Đang tải điều hướng...</p>
          ) : visibleGroups.map((group) => (
            <div key={group.title} className="space-y-2">
              <div className="px-2 text-[11px] font-bold uppercase tracking-wider text-slate-400">
                {group.title}
              </div>
              <div className="space-y-1">
                {group.items.map((item) => {
                  const active = pathname === item.href || pathname.startsWith(`${item.href}/`);
                  const Icon = item.icon;

                  return (
                    <Link
                      key={item.href}
                      href={item.href}
                      onClick={onClose}
                      className={[
                        "group flex items-center gap-3 rounded-lg px-3 py-2 text-sm font-medium transition-all duration-200",
                        active
                          ? "bg-blue-50 text-blue-700"
                          : "text-slate-600 hover:bg-slate-50 hover:text-slate-900",
                      ].join(" ")}
                    >
                      <Icon
                        className={[
                          "h-4 w-4 transition-colors",
                          active ? "text-blue-600" : "text-slate-400 group-hover:text-slate-600",
                        ].join(" ")}
                      />
                      <span>{item.label}</span>
                      {item.href === "/admin/support/reports" && supportBadgeCount > 0 && (
                        <span
                          aria-label={`${supportBadgeCount} phản hồi cần xử lý`}
                          className="ml-auto rounded-full bg-amber-500 px-1.5 py-0.5 text-[10px] font-bold text-white tabular-nums shadow-xs"
                        >
                          {formatBadgeCount(supportBadgeCount)}
                        </span>
                      )}
                      {item.href === "/admin/billing/transactions" && billingBadgeCount > 0 && (
                        <span
                          aria-label={`${billingBadgeCount} giao dịch cần đối soát`}
                          className="ml-auto rounded-full bg-orange-500 px-1.5 py-0.5 text-[10px] font-bold text-white tabular-nums shadow-xs"
                        >
                          {formatBadgeCount(billingBadgeCount)}
                        </span>
                      )}
                      {item.href === "/admin/users" && userBadgeCount > 0 && (
                        <span
                          aria-label={`${userBadgeCount} người dùng mới chưa xem`}
                          className="ml-auto rounded-full bg-rose-600 px-1.5 py-0.5 text-[10px] font-bold text-white tabular-nums shadow-xs"
                        >
                          {formatBadgeCount(userBadgeCount)}
                        </span>
                      )}
                      {active &&
                        !(item.href === "/admin/support/reports" && supportBadgeCount > 0) &&
                        !(item.href === "/admin/billing/transactions" && billingBadgeCount > 0) &&
                        !(item.href === "/admin/users" && userBadgeCount > 0) && (
                        <div className="ml-auto h-1.5 w-1.5 rounded-full bg-blue-600" />
                      )}
                    </Link>
                  );
                })}
              </div>
            </div>
          ))}
        </nav>
      </div>

      </aside>
    </>
  );
}

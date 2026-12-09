import type { AppNotification, SupportReport } from "./api/support.ts";

export interface AdminAlertBreakdown {
  pendingReportsCount: number;
  unreadSupportNotifsCount: number;
  unreadUserNotifsCount: number;
  unreadBillingNotifsCount: number;
  unreadOtherNotifsCount: number;
  supportBadgeCount: number;
  userBadgeCount: number;
  billingBadgeCount: number;
  totalAlertCount: number;
}

/** Định dạng số đếm huy hiệu thông báo đồng nhất (tối đa 99+ khi >= 100). */
export function formatBadgeCount(count: number): string {
  if (!Number.isFinite(count) || count <= 0) return "0";
  return count > 99 ? "99+" : String(Math.trunc(count));
}

/** Kiểm tra thông báo hệ thống có liên quan đến tài khoản người dùng mới hay không. */
export function isUserRegistrationNotification(n: AppNotification): boolean {
  return n.type === "USER_REGISTERED" || n.linkUrl === "/admin/users";
}

/** Kiểm tra thông báo hệ thống có liên quan đến phản hồi & báo lỗi học viên hay không. */
export function isSupportNotification(n: AppNotification): boolean {
  return (
    n.type === "SUPPORT_REPORT_NEW" ||
    (n.linkUrl || "").startsWith("/admin/support/reports")
  );
}

/** Kiểm tra thông báo có liên quan đến giao dịch thanh toán cần Admin đối soát hay không. */
export function isBillingNotification(n: AppNotification): boolean {
  return (
    n.type === "PAYMENT_REVIEW_REQUIRED" ||
    (n.linkUrl || "").startsWith("/admin/billing/transactions")
  );
}

/**
 * Tính toán phân bổ số lượng cảnh báo cho Header Chuông và các mục Sidebar Admin,
 * tránh đếm trùng giữa ticket PENDING và thông báo SUPPORT_REPORT_NEW chưa đọc cùng mã ticket.
 */
export function computeAdminAlertBreakdown(
  notifications: AppNotification[],
  pendingReports: SupportReport[],
  dbUnreadCount?: number
): AdminAlertBreakdown {
  const pendingTicketCodes = new Set(pendingReports.map((r) => r.ticketCode));
  const unreadNotifs = notifications.filter((n) => !n.isRead);

  const isOverlapPending = (n: AppNotification) =>
    n.type === "SUPPORT_REPORT_NEW" &&
    Boolean(n.referenceId && pendingTicketCodes.has(n.referenceId));

  const overlapPendingCount = unreadNotifs.filter(isOverlapPending).length;
  const nonOverlapUnread = unreadNotifs.filter((n) => !isOverlapPending(n));

  const unreadSupportNotifsCount = nonOverlapUnread.filter(isSupportNotification).length;
  const unreadUserNotifsCount = nonOverlapUnread.filter(
    isUserRegistrationNotification
  ).length;
  const unreadBillingNotifsCount = nonOverlapUnread.filter(
    isBillingNotification
  ).length;
  const unreadOtherNotifsCount = nonOverlapUnread.filter(
    (n) =>
      !isSupportNotification(n) &&
      !isUserRegistrationNotification(n) &&
      !isBillingNotification(n)
  ).length;

  const listNonOverlapTotal = nonOverlapUnread.length;
  const dbNonOverlapTotal =
    typeof dbUnreadCount === "number"
      ? Math.max(0, dbUnreadCount - overlapPendingCount)
      : listNonOverlapTotal;
  const effectiveNonOverlapTotal = Math.max(listNonOverlapTotal, dbNonOverlapTotal);

  return {
    pendingReportsCount: pendingReports.length,
    unreadSupportNotifsCount,
    unreadUserNotifsCount,
    unreadBillingNotifsCount,
    unreadOtherNotifsCount,
    supportBadgeCount: pendingReports.length + unreadSupportNotifsCount,
    userBadgeCount: unreadUserNotifsCount,
    billingBadgeCount: unreadBillingNotifsCount,
    totalAlertCount: pendingReports.length + effectiveNonOverlapTotal,
  };
}

/** Tìm danh sách ID thông báo USER_REGISTERED chưa đọc khớp với email học viên. */
export function findUnreadUserNotificationIds(
  notifications: AppNotification[],
  email: string
): string[] {
  const normalized = email.trim().toLowerCase();
  if (!normalized) return [];
  return notifications
    .filter(
      (n) =>
        !n.isRead &&
        isUserRegistrationNotification(n) &&
        ((n.referenceId || "").trim().toLowerCase() === normalized ||
          n.message.toLowerCase().includes(normalized))
    )
    .map((n) => n.id);
}

/** Tìm danh sách ID thông báo phản hồi/báo lỗi chưa đọc khớp với mã ticket. */
export function findUnreadSupportNotificationIds(
  notifications: AppNotification[],
  ticketCode: string
): string[] {
  const normalized = ticketCode.trim().toLowerCase();
  if (!normalized) return [];
  return notifications
    .filter(
      (n) =>
        !n.isRead &&
        ((n.referenceId || "").trim().toLowerCase() === normalized ||
          n.title.toLowerCase().includes(`#${normalized}`) ||
          n.message.toLowerCase().includes(normalized))
    )
    .map((n) => n.id);
}

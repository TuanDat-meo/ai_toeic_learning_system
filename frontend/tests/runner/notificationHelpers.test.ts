import assert from "node:assert/strict";
import { describe, it } from "node:test";
import type { AppNotification, SupportReport } from "../../lib/api/support.ts";
import {
  computeAdminAlertBreakdown,
  findUnreadSupportNotificationIds,
  findUnreadUserNotificationIds,
  formatBadgeCount,
} from "../../lib/notification-helpers.ts";

const makeNotif = (overrides: Partial<AppNotification>): AppNotification => ({
  id: "n-1",
  userId: "u-admin",
  type: "USER_REGISTERED",
  title: "Học viên mới đăng ký",
  message: "Test Student (student@test.local) vừa tạo tài khoản.",
  isRead: false,
  linkUrl: "/admin/users",
  referenceId: "student@test.local",
  createdAt: "2026-12-09T00:00:00Z",
  ...overrides,
});

const makeReport = (overrides: Partial<SupportReport>): SupportReport => ({
  id: "r-1",
  ticketCode: "TK-101",
  reporterId: "u-1",
  userName: "Học viên",
  userEmail: "hv@test.local",
  category: "SYSTEM_BUG",
  priority: "MEDIUM",
  status: "PENDING",
  title: "Lỗi phát âm thanh",
  description: "Chi tiết",
  createdAt: "2026-12-09T00:00:00Z",
  updatedAt: "2026-12-09T00:00:00Z",
  ...overrides,
});

describe("notification-helpers", () => {
  it("computes Admin Header & Sidebar badges without double-counting pending tickets", () => {
    const notifications: AppNotification[] = [
      makeNotif({ id: "u1", referenceId: "a@test.local" }),
      makeNotif({ id: "u2", referenceId: "b@test.local" }),
      makeNotif({ id: "u3", referenceId: "c@test.local", isRead: true }),
      // Trùng với pending ticket TK-101 -> không đếm 2 lần
      makeNotif({
        id: "s-overlap",
        type: "SUPPORT_REPORT_NEW",
        linkUrl: "/admin/support/reports",
        referenceId: "TK-101",
      }),
      // Ticket đang IN_PROGRESS nhưng thông báo vẫn chưa đọc -> cộng vào Phản hồi & Báo lỗi
      makeNotif({
        id: "s-unread",
        type: "SUPPORT_REPORT_NEW",
        linkUrl: "/admin/support/reports",
        referenceId: "TK-102",
      }),
    ];
    const pendingReports: SupportReport[] = [makeReport({ ticketCode: "TK-101" })];

    const result = computeAdminAlertBreakdown(notifications, pendingReports, 4);
    assert.equal(result.userBadgeCount, 2);
    assert.equal(result.supportBadgeCount, 2);
    assert.equal(result.totalAlertCount, 4);

    // Khi admin bấm xem 1 học viên mới -> còn 1
    const afterReadOneUser = computeAdminAlertBreakdown(
      notifications.map((n) => (n.id === "u1" ? { ...n, isRead: true } : n)),
      pendingReports,
      3
    );
    assert.equal(afterReadOneUser.userBadgeCount, 1);
    assert.equal(afterReadOneUser.totalAlertCount, 3);
  });

  it("matches unread user and support notification IDs accurately for incremental mark-read", () => {
    const notifications: AppNotification[] = [
      makeNotif({ id: "n-user-1", referenceId: "E2E@Test.local" }),
      makeNotif({
        id: "n-user-read",
        referenceId: "e2e@test.local",
        isRead: true,
      }),
      makeNotif({
        id: "n-rep-1",
        type: "SUPPORT_REPLY",
        title: "Phản hồi ticket #TK-888",
        linkUrl: "/notifications?tab=reports",
        referenceId: "TK-888",
      }),
    ];

    assert.deepEqual(
      findUnreadUserNotificationIds(notifications, "e2e@test.local"),
      ["n-user-1"]
    );
    assert.deepEqual(
      findUnreadSupportNotificationIds(notifications, "tk-888"),
      ["n-rep-1"]
    );
  });

  it("caps notification badge counts consistently at 99+ above 99", () => {
    assert.equal(formatBadgeCount(0), "0");
    assert.equal(formatBadgeCount(9), "9");
    assert.equal(formatBadgeCount(10), "10");
    assert.equal(formatBadgeCount(99), "99");
    assert.equal(formatBadgeCount(100), "99+");
    assert.equal(formatBadgeCount(658), "99+");

    const billingNotif = makeNotif({
      id: "b-1",
      type: "PAYMENT_REVIEW_REQUIRED",
      title: "Yêu cầu đối soát chuyển khoản: #TOEIC-123",
      linkUrl: "/admin/billing/transactions",
      referenceId: "TOEIC-123",
    });
    const result = computeAdminAlertBreakdown([billingNotif], [], 125);
    assert.equal(result.billingBadgeCount, 1);
    assert.equal(result.totalAlertCount, 125);
    assert.equal(formatBadgeCount(result.totalAlertCount), "99+");
  });
});

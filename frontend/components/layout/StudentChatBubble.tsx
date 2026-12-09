'use client';

import { FormEvent, Fragment, ReactNode, useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react';
import Link from 'next/link';
import { usePathname } from 'next/navigation';
import { ArrowLeft, GripVertical, History, MessageCircle, MessageSquarePlus, Reply, Send, Sparkles, Trash2, X } from 'lucide-react';
import { getCurrentUser, type AuthUser } from '@/lib/api/auth';
import { getPublicSystemSettings } from '@/lib/api/system-settings';
import {
  getStudentBillingOverview,
  getStudentFeatureUsage,
  type FeatureQuotaUsage,
  type StudentSubscription,
} from '@/lib/api/billing';
import {
  askAiChat,
  chatHeartbeat,
  deleteAiChatSession,
  getAiChatSessionMessages,
  getAiChatSessions,
  getDiscussion,
  getOrCreateSupportThread,
  getSupportMessages,
  getSupportThreads,
  sendDiscussionMessage,
  sendSupportMessage,
  type AiChatSession,
  type AiChatTurn,
  type ChatMessage,
  type SupportThread
} from '@/lib/api/chat';

type Tab = 'ai' | 'discussion' | 'support';
type AiMessage = AiChatTurn & { id: string };
const formatTime = (value: string) =>
  new Date(value).toLocaleString('vi-VN', {
    day: '2-digit',
    month: '2-digit',
    hour: '2-digit',
    minute: '2-digit'
  });

const STUDENT_QUICK_STARTERS = [
  '🎧 Hướng dẫn luyện nghe chép chính tả',
  '📖 Cách luyện đọc Part 5-7 & tra từ nhanh',
  '🎯 Hướng dẫn thi thử Full Test 120 phút',
  '🩺 Sức khỏe & lưu ý dùng thuốc khi ôn thi',
  '⚽ Giải thích luật việt vị trong bóng đá',
  '💰 Quy tắc quản lý tài chính 50/30/20'
];

const ADMIN_QUICK_STARTERS = [
  '🛠️ Các chức năng bên trong Admin gồm những gì?',
  '📊 Bảng điều khiển Admin dùng để làm gì?',
  '📖 Quy trình Import & quản lý Reading trong Admin',
  '👤 Các chức năng bên Học viên có gì?',
  '⚙️ Hướng dẫn Ngân hàng câu hỏi & Đề thi thử'
];

function renderInlineMarkdown(text: string): ReactNode[] {
  const tokens = text.split(/(\*\*[^*]+\*\*|`[^`]+`|\*[^*\n]+\*)/g);
  return tokens.map((part, idx) => {
    if (part.startsWith('**') && part.endsWith('**') && part.length > 4) {
      return <strong key={idx} className="font-semibold text-slate-900 dark:text-white">{part.slice(2, -2)}</strong>;
    }
    if (part.startsWith('`') && part.endsWith('`') && part.length > 2) {
      return (
        <code key={idx} className="rounded bg-slate-100 px-1 py-0.5 font-mono text-[11px] text-blue-700 dark:bg-slate-800 dark:text-blue-300">
          {part.slice(1, -1)}
        </code>
      );
    }
    if (part.startsWith('*') && part.endsWith('*') && part.length > 2) {
      return <em key={idx} className="italic">{part.slice(1, -1)}</em>;
    }
    return <Fragment key={idx}>{part}</Fragment>;
  });
}

function FormattedAiContent({ content }: { content: string }) {
  const lines = content.split(/\r?\n/);
  return (
    <div className="space-y-1.5 break-words leading-relaxed text-[13px]">
      {lines.map((rawLine, idx) => {
        const trimmed = rawLine.trim();
        if (!trimmed) {
          return <div key={idx} className="h-1" />;
        }
        const headingMatch = trimmed.match(/^#{1,3}\s+(.+)$/);
        if (headingMatch) {
          return (
            <p key={idx} className="font-bold text-slate-900 dark:text-white">
              {renderInlineMarkdown(headingMatch[1])}
            </p>
          );
        }
        const bulletMatch = trimmed.match(/^[-*+•]\s+(.+)$/);
        if (bulletMatch) {
          return (
            <div key={idx} className="flex items-start gap-1.5 pl-1">
              <span className="mt-1.5 size-1.5 shrink-0 rounded-full bg-blue-500/80" />
              <span className="min-w-0 flex-1">{renderInlineMarkdown(bulletMatch[1])}</span>
            </div>
          );
        }
        return <p key={idx}>{renderInlineMarkdown(trimmed)}</p>;
      })}
    </div>
  );
}

export function StudentChatBubble() {
  const pathname = usePathname();
  const [open, setOpen] = useState(false);
  const [tab, setTab] = useState<Tab>('ai');
  const [user, setUser] = useState<AuthUser | null>(null);
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [aiMessages, setAiMessages] = useState<AiMessage[]>([]);
  const [aiSessions, setAiSessions] = useState<AiChatSession[]>([]);
  const [activeSessionId, setActiveSessionId] = useState<string | null>(null);
  const [showAiHistory, setShowAiHistory] = useState(false);
  const [loadingHistory, setLoadingHistory] = useState(false);
  const [onlineCount, setOnlineCount] = useState(0);
  const [threadId, setThreadId] = useState<string | null>(null);
  const [supportThreads, setSupportThreads] = useState<SupportThread[]>([]);
  const [supportLoaded, setSupportLoaded] = useState(false);
  const [replyTo, setReplyTo] = useState<ChatMessage | null>(null);
  const [draft, setDraft] = useState('');
  const [error, setError] = useState('');
  const [sending, setSending] = useState(false);
  const [isMockExamActive, setIsMockExamActive] = useState(false);
  const [aiLimit, setAiLimit] = useState(30);
  const [aiUsedToday, setAiUsedToday] = useState(0);
  const [activeSubscription, setActiveSubscription] = useState<StudentSubscription | null>(null);
  const [aiQuotaUsage, setAiQuotaUsage] = useState<FeatureQuotaUsage | null>(null);
  const listRef = useRef<HTMLDivElement>(null);
  const chatRootRef = useRef<HTMLDivElement>(null);
  const dragRef = useRef<{
    pointerId: number;
    startX: number;
    startY: number;
    startLeft: number;
    startTop: number;
    moved: boolean;
  } | null>(null);
  const suppressClickRef = useRef(false);
  const [chatPosition, setChatPosition] = useState<{ left: number; top: number } | null>(null);
  const [isDragging, setIsDragging] = useState(false);

  const isAdminUser = user?.role === 'ADMIN';
  const activeQuickStarters = isAdminUser ? ADMIN_QUICK_STARTERS : STUDENT_QUICK_STARTERS;

  const refreshStudentSubscriptionState = useCallback(async () => {
    if (!user || user.role !== 'STUDENT') {
      setActiveSubscription(null);
      setAiQuotaUsage(null);
      return;
    }
    const [billingRes, usageRes] = await Promise.allSettled([
      getStudentBillingOverview(),
      getStudentFeatureUsage(),
    ]);
    if (billingRes.status === 'fulfilled') {
      setActiveSubscription(billingRes.value.currentSubscription);
    }
    if (usageRes.status === 'fulfilled') {
      const ai = usageRes.value.find((item) => item.featureKey === 'AI_ASSISTANT') ?? null;
      setAiQuotaUsage(ai);
    }
  }, [user]);

  useEffect(() => {
    void refreshStudentSubscriptionState();
    window.addEventListener('toeic:subscription-updated', refreshStudentSubscriptionState);
    window.addEventListener('learning-quota-updated', refreshStudentSubscriptionState);
    return () => {
      window.removeEventListener('toeic:subscription-updated', refreshStudentSubscriptionState);
      window.removeEventListener('learning-quota-updated', refreshStudentSubscriptionState);
    };
  }, [refreshStudentSubscriptionState]);

  const loadAiSessions = useCallback(async () => {
    if (!user) {
      setAiSessions([]);
      return;
    }
    try {
      const sessions = await getAiChatSessions();
      setAiSessions(sessions);
    } catch {
      // Ignore transient errors loading session list
    }
  }, [user]);

  const openSupport = useCallback(async () => {
    try {
      if (user?.role === 'ADMIN') {
        const threads = await getSupportThreads();
        setSupportThreads(threads);
        setSupportLoaded(true);
        setThreadId((current) => (current && threads.some((thread) => thread.id === current) ? current : null));
      } else {
        const result = await getOrCreateSupportThread();
        setThreadId(result.threadId);
      }
    } catch {
      setError('Không thể mở cuộc trò chuyện hỗ trợ. Vui lòng đăng nhập lại.');
    }
  }, [user]);

  useEffect(() => {
    try {
      const today = new Date().toISOString().slice(0, 10);
      const used = Number(localStorage.getItem(`toeic_ai_chat_count_${today}`) || 0);
      setAiUsedToday(used);

      const raw = localStorage.getItem('toeic_system_extended_settings');
      if (raw) {
        const parsed = JSON.parse(raw);
        if (typeof parsed?.aiDailyChatLimitFree === 'number') {
          setAiLimit(parsed.aiDailyChatLimitFree);
        }
      }
    } catch {}

    let active = true;
    getPublicSystemSettings()
      .then((pub) => {
        if (active && typeof pub?.aiDailyChatLimitFree === 'number') {
          setAiLimit(pub.aiDailyChatLimitFree);
        }
      })
      .catch(() => undefined);

    const handleSettingsChange = (event: Event) => {
      const custom = event as CustomEvent<{ aiDailyChatLimitFree?: number }>;
      if (custom.detail && typeof custom.detail.aiDailyChatLimitFree === 'number') {
        setAiLimit(custom.detail.aiDailyChatLimitFree);
      }
    };
    const handleClearAiChat = () => {
      setAiMessages([]);
      setActiveSessionId(null);
      try {
        localStorage.removeItem('toeic_ai_chat_history');
      } catch {}
    };
    window.addEventListener('toeic:system-settings-changed', handleSettingsChange);
    window.addEventListener('toeic:clear-ai-chat', handleClearAiChat);
    return () => {
      active = false;
      window.removeEventListener('toeic:system-settings-changed', handleSettingsChange);
      window.removeEventListener('toeic:clear-ai-chat', handleClearAiChat);
    };
  }, []);

  useEffect(() => {
    getCurrentUser().then(setUser).catch(() => setUser(null));
    const openChat = (event: Event) => {
      const custom = event as CustomEvent<{ tab?: Tab }>;
      if (custom.detail?.tab) {
        setTab(custom.detail.tab);
      }
      setOpen(true);
    };
    const handleMockExamState = (event: Event) => {
      const examEvent = event as CustomEvent<{ isTaking: boolean }>;
      setIsMockExamActive(examEvent.detail?.isTaking === true);
    };
    window.addEventListener('toeic:open-chat', openChat);
    window.addEventListener('toeic:mock-exam-state', handleMockExamState);
    return () => {
      window.removeEventListener('toeic:open-chat', openChat);
      window.removeEventListener('toeic:mock-exam-state', handleMockExamState);
    };
  }, [pathname]);

  const prevUserIdRef = useRef<string | null | undefined>(undefined);
  useEffect(() => {
    const currentId = user?.id ?? null;
    if (prevUserIdRef.current !== undefined && prevUserIdRef.current !== currentId) {
      setAiMessages([]);
      setActiveSessionId(null);
      setShowAiHistory(false);
    }
    prevUserIdRef.current = currentId;
  }, [user]);

  useEffect(() => {
    if (open && tab === 'ai' && user) {
      void loadAiSessions();
    }
  }, [open, tab, user, loadAiSessions]);

  useEffect(() => {
    if (tab !== 'support' || !user || (user.role === 'ADMIN' ? supportLoaded : Boolean(threadId))) return;
    const timer = window.setTimeout(() => {
      void openSupport();
    }, 0);
    return () => window.clearTimeout(timer);
  }, [tab, user, threadId, supportLoaded, openSupport]);

  const refresh = useCallback(async () => {
    try {
      if (tab === 'discussion') {
        const result = await getDiscussion();
        setMessages(result.messages);
        setOnlineCount(result.onlineCount);
      } else if (tab === 'support') {
        if (user?.role === 'ADMIN') setSupportThreads(await getSupportThreads());
        if (threadId) setMessages(await getSupportMessages(threadId));
        else setMessages([]);
      }
      if (tab !== 'ai') setError('');
    } catch {
      if (tab !== 'ai') setError('Không tải được tin nhắn. Kiểm tra kết nối rồi thử lại.');
    }
  }, [tab, threadId, user]);

  useEffect(() => {
    if (!open) return;
    const initialRefresh = window.setTimeout(() => {
      void refresh();
    }, 0);
    const timer = window.setInterval(() => {
      void refresh();
      if (user) void chatHeartbeat().then((r) => setOnlineCount(r.onlineCount)).catch(() => undefined);
    }, 4000);
    return () => {
      window.clearTimeout(initialRefresh);
      window.clearInterval(timer);
    };
  }, [open, refresh, user]);

  useEffect(() => {
    if (listRef.current && !showAiHistory) {
      listRef.current.scrollTop = listRef.current.scrollHeight;
    }
  }, [messages, aiMessages, sending, tab, showAiHistory]);

  const sendAiQuestion = async (content: string) => {
    if (!content.trim() || sending) return;
    setSending(true);
    setError('');
    setShowAiHistory(false);
    const today = new Date().toISOString().slice(0, 10);
    const effectiveLimit = !isAdminUser && activeSubscription
      ? activeSubscription.aiAccessMode === 'DISABLED'
        ? -1
        : activeSubscription.aiAccessMode === 'UNLIMITED'
          ? 0
          : (aiQuotaUsage?.limit ?? activeSubscription.maxAiQueriesPerDay ?? aiLimit)
      : aiLimit;
    const effectiveUsed = !isAdminUser && aiQuotaUsage
      ? aiQuotaUsage.used
      : Number(localStorage.getItem(`toeic_ai_chat_count_${today}`) || 0);

    if (!isAdminUser && effectiveLimit === -1) {
      setError('Gói học hiện tại chưa mở khóa Trợ lý AI. Vui lòng nâng cấp lên Gói Pro hoặc Premium để sử dụng!');
      setSending(false);
      return;
    }
    if (!isAdminUser && effectiveLimit > 0 && effectiveUsed >= effectiveLimit) {
      setError(`Bạn đã dùng hết ${effectiveLimit} lượt hỏi Trợ lý AI hôm nay. Vui lòng quay lại vào ngày mai hoặc nâng cấp gói!`);
      setSending(false);
      return;
    }

    const nextMessages: AiMessage[] = [
      ...aiMessages,
      { id: crypto.randomUUID(), role: 'user' as const, content: content.trim() }
    ];
    setAiMessages(nextMessages);
    setDraft('');

    try {
      const history = nextMessages.slice(-24).map(({ role, content: text }) => ({
        role,
        content: role === 'model' && text.length > 2500 ? text.slice(0, 2500) + '...' : text
      }));
      const response = await askAiChat(history, activeSessionId);
      if (response.sessionId) {
        setActiveSessionId(response.sessionId);
      }
      const updatedMessages: AiMessage[] = [
        ...nextMessages,
        { id: crypto.randomUUID(), role: 'model' as const, content: response.reply }
      ];
      setAiMessages(updatedMessages);

      try {
        if (!isAdminUser) {
          localStorage.setItem(`toeic_ai_chat_count_${today}`, String(effectiveUsed + 1));
          setAiUsedToday(effectiveUsed + 1);
          void refreshStudentSubscriptionState();
        }
      } catch {}

      if (user) {
        void loadAiSessions();
      }
    } catch (e) {
      const errorMsg = e instanceof Error ? e.message : 'Chưa nhận được phản hồi từ Trợ lý AI. Vui lòng thử lại!';
      setError(errorMsg);
      const errorResponse: AiMessage = {
        id: crypto.randomUUID(),
        role: 'model' as const,
        content: `⚠️ ${errorMsg}\n\n*Hệ thống đã ghi nhận. Bạn có thể nhấn gửi lại để tiếp tục nhé!*`
      };
      setAiMessages([...nextMessages, errorResponse]);
    } finally {
      setSending(false);
    }
  };

  const handleOpenHistorySession = async (session: AiChatSession) => {
    setLoadingHistory(true);
    setError('');
    try {
      const rows = await getAiChatSessionMessages(session.id);
      setAiMessages(rows.map((m) => ({ id: m.id, role: m.role, content: m.content })));
      setActiveSessionId(session.id);
      setShowAiHistory(false);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Không tải được lịch sử cuộc trò chuyện.');
    } finally {
      setLoadingHistory(false);
    }
  };

  const handleDeleteHistorySession = async (sessionId: string) => {
    try {
      await deleteAiChatSession(sessionId);
      setAiSessions((prev) => prev.filter((s) => s.id !== sessionId));
      if (activeSessionId === sessionId) {
        setActiveSessionId(null);
        setAiMessages([]);
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Không xóa được cuộc trò chuyện.');
    }
  };

  async function submit(event: FormEvent) {
    event.preventDefault();
    const content = draft.trim();
    if (!content || sending) return;

    if (tab === 'ai') {
      await sendAiQuestion(content);
      return;
    }

    setSending(true);
    setError('');
    try {
      if (tab === 'discussion') {
        await sendDiscussionMessage(content, replyTo?.id);
      } else if (threadId) {
        await sendSupportMessage(threadId, content, replyTo?.id);
      }
      setDraft('');
      setReplyTo(null);
      await refresh();
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Không gửi được tin nhắn.');
    } finally {
      setSending(false);
    }
  }

  const startNewAiChat = () => {
    setAiMessages([]);
    setActiveSessionId(null);
    setShowAiHistory(false);
    setError('');
  };

  const selectTab = (next: Tab) => {
    setTab(next);
    if (next !== 'ai') setShowAiHistory(false);
    setError('');
    setReplyTo(null);
  };

  const handleDragStart = (event: React.PointerEvent<HTMLElement>) => {
    if (event.button !== 0 || !chatRootRef.current) return;
    const rect = chatRootRef.current.getBoundingClientRect();
    suppressClickRef.current = false;
    dragRef.current = {
      pointerId: event.pointerId,
      startX: event.clientX,
      startY: event.clientY,
      startLeft: rect.left,
      startTop: rect.top,
      moved: false,
    };
    event.currentTarget.setPointerCapture(event.pointerId);
  };

  const handleDragMove = (event: React.PointerEvent<HTMLElement>) => {
    const drag = dragRef.current;
    const root = chatRootRef.current;
    if (!drag || drag.pointerId !== event.pointerId || !root) return;

    const deltaX = event.clientX - drag.startX;
    const deltaY = event.clientY - drag.startY;
    if (!drag.moved && Math.hypot(deltaX, deltaY) < 5) return;

    drag.moved = true;
    setIsDragging(true);
    const margin = 8;
    const rect = root.getBoundingClientRect();
    const maxLeft = Math.max(margin, window.innerWidth - rect.width - margin);
    const maxTop = Math.max(margin, window.innerHeight - rect.height - margin);
    setChatPosition({
      left: Math.min(maxLeft, Math.max(margin, drag.startLeft + deltaX)),
      top: Math.min(maxTop, Math.max(margin, drag.startTop + deltaY)),
    });
  };

  const handleDragEnd = (event: React.PointerEvent<HTMLElement>) => {
    const drag = dragRef.current;
    if (!drag || drag.pointerId !== event.pointerId) return;
    suppressClickRef.current = drag.moved;
    dragRef.current = null;
    setIsDragging(false);
  };

  useLayoutEffect(() => {
    const root = chatRootRef.current;
    if (!chatPosition || !root) return;

    const clampPosition = () => {
      const margin = 8;
      const rect = root.getBoundingClientRect();
      const nextPosition = {
        left: Math.min(
          Math.max(margin, window.innerWidth - rect.width - margin),
          Math.max(margin, chatPosition.left),
        ),
        top: Math.min(
          Math.max(margin, window.innerHeight - rect.height - margin),
          Math.max(margin, chatPosition.top),
        ),
      };
      if (nextPosition.left !== chatPosition.left || nextPosition.top !== chatPosition.top) {
        setChatPosition(nextPosition);
      }
    };

    clampPosition();
    window.addEventListener('resize', clampPosition);
    return () => window.removeEventListener('resize', clampPosition);
  }, [chatPosition, open]);

  if (isMockExamActive) return null;

  const isPracticeWorkspace = ['/mock-tests', '/listening', '/reading'].some((route) => pathname.startsWith(route));
  const positionClass = isPracticeWorkspace ? 'bottom-16' : 'bottom-5 sm:bottom-6';

  return (
    <div
      ref={chatRootRef}
      className={`fixed ${chatPosition ? '' : `${positionClass} right-5 sm:right-6`} z-[60] flex flex-col items-end gap-3 ${isDragging ? 'select-none' : ''}`}
      style={chatPosition ? { left: chatPosition.left, top: chatPosition.top } : undefined}
    >
      {open ? (
        <section
          id="student-chat-panel"
          aria-labelledby="student-chat-title"
          className="flex h-[min(36rem,calc(100dvh-6rem))] w-[min(25rem,calc(100vw-2rem))] flex-col overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-2xl shadow-slate-900/25 dark:border-slate-800 dark:bg-slate-900"
        >
          {/* Header */}
          <header className="flex items-center justify-between border-b border-slate-200 bg-white px-4 py-3 dark:border-slate-800 dark:bg-slate-900">
            <div className="min-w-0 flex-1">
              <h2 id="student-chat-title" className="flex items-center gap-2 text-sm font-bold text-slate-900 dark:text-white">
                <span className="truncate">{tab === 'ai' ? (isAdminUser ? '✨ Trợ lý AI (Admin)' : '✨ Trợ lý AI Toàn Năng') : tab === 'discussion' ? '💬 Thảo luận Học viên' : '🎧 Hỗ trợ Admin'}</span>
                {tab === 'discussion' && <span className="font-normal text-emerald-600 text-xs">• {onlineCount} online</span>}
                {tab === 'ai' && (
                  <span className="shrink-0 rounded-full bg-blue-50 px-2 py-0.5 text-[10px] font-semibold text-blue-700 border border-blue-200 dark:bg-blue-950/60 dark:text-blue-300 dark:border-blue-800">
                    {isAdminUser
                      ? 'Lượt hôm nay: ∞'
                      : activeSubscription?.aiAccessMode === 'DISABLED'
                        ? 'AI: Cần nâng cấp'
                        : activeSubscription?.aiAccessMode === 'UNLIMITED'
                          ? 'Lượt hôm nay: ∞'
                          : activeSubscription?.aiAccessMode === 'LIMITED'
                            ? `Lượt hôm nay: ${aiQuotaUsage?.used ?? aiUsedToday}/${aiQuotaUsage?.limit ?? activeSubscription.maxAiQueriesPerDay}`
                            : aiLimit === 0
                              ? 'Lượt hôm nay: ∞'
                              : `Lượt hôm nay: ${aiUsedToday}/${aiLimit}`}
                  </span>
                )}
              </h2>
              <p className="truncate text-xs text-slate-500 dark:text-slate-400">
                {tab === 'ai'
                  ? isAdminUser
                    ? 'Hướng dẫn khung Admin, trải nghiệm Học viên & kiến thức 24/7'
                    : 'Hỏi cách vận hành tính năng & kiến thức tổng hợp 24/7'
                  : tab === 'discussion'
                  ? 'Phòng chat giao lưu và chia sẻ kinh nghiệm học tập'
                  : 'Nhắn tin riêng giải quyết sự cố cùng Quản trị viên'}
              </p>
            </div>
            <div className="flex items-center gap-1">
              <button
                type="button"
                aria-label="Kéo để di chuyển cửa sổ chat"
                title="Kéo để di chuyển cửa sổ chat"
                onPointerDown={handleDragStart}
                onPointerMove={handleDragMove}
                onPointerUp={handleDragEnd}
                onPointerCancel={handleDragEnd}
                className="touch-none cursor-grab rounded-lg p-1.5 text-slate-400 hover:bg-slate-100 hover:text-slate-700 active:cursor-grabbing dark:text-slate-500 dark:hover:bg-slate-800 dark:hover:text-slate-200"
              >
                <GripVertical className="size-4" />
              </button>
              {tab === 'ai' && user && (
                <button
                  type="button"
                  onClick={() => {
                    const next = !showAiHistory;
                    setShowAiHistory(next);
                    if (next) void loadAiSessions();
                  }}
                  title="Xem lịch sử trò chuyện"
                  className={`inline-flex items-center gap-1 rounded-lg px-2 py-1 text-[11px] font-semibold transition cursor-pointer ${
                    showAiHistory
                      ? 'bg-blue-100 text-blue-700 dark:bg-blue-900/60 dark:text-blue-200'
                      : 'text-slate-500 hover:bg-slate-100 hover:text-slate-700 dark:text-slate-300 dark:hover:bg-slate-800'
                  }`}
                >
                  <History className="size-3.5" />
                  <span>Lịch sử{aiSessions.length > 0 ? ` (${aiSessions.length})` : ''}</span>
                </button>
              )}
              {tab === 'ai' && (aiMessages.length > 0 || showAiHistory) && (
                <button
                  type="button"
                  onClick={startNewAiChat}
                  title="Cuộc trò chuyện mới"
                  className="rounded-lg p-1.5 text-slate-500 hover:bg-slate-100 hover:text-blue-600 dark:text-slate-300 dark:hover:bg-slate-800 cursor-pointer"
                >
                  <MessageSquarePlus className="size-4" />
                </button>
              )}
              <button
                type="button"
                onClick={() => setOpen(false)}
                aria-label="Đóng chat"
                className="rounded-lg p-1.5 text-slate-500 hover:bg-slate-100 dark:text-slate-400 dark:hover:bg-slate-800 cursor-pointer"
              >
                <X className="size-4" />
              </button>
            </div>
          </header>

          {/* 3 Tabs Navigation */}
          <nav className="flex gap-1.5 border-b border-slate-100 bg-slate-50/80 p-2 dark:border-slate-800/80 dark:bg-slate-900/50">
            <button
              type="button"
              onClick={() => selectTab('ai')}
              className={`inline-flex flex-1 items-center justify-center gap-1 rounded-xl py-1.5 text-xs font-semibold transition-all cursor-pointer ${
                tab === 'ai'
                  ? 'bg-blue-600 text-white shadow-sm'
                  : 'border border-slate-200/80 bg-white text-slate-600 hover:bg-slate-100 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-300 dark:hover:bg-slate-700'
              }`}
            >
              <Sparkles className="size-3.5" />
              <span>Trợ lý AI</span>
            </button>
            <button
              type="button"
              onClick={() => selectTab('discussion')}
              className={`flex-1 rounded-xl py-1.5 text-xs font-semibold transition-all cursor-pointer ${
                tab === 'discussion'
                  ? 'bg-blue-600 text-white shadow-sm'
                  : 'border border-slate-200/80 bg-white text-slate-600 hover:bg-slate-100 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-300 dark:hover:bg-slate-700'
              }`}
            >
              Thảo luận
            </button>
            <button
              type="button"
              onClick={() => selectTab('support')}
              className={`flex-1 rounded-xl py-1.5 text-xs font-semibold transition-all cursor-pointer ${
                tab === 'support'
                  ? 'bg-blue-600 text-white shadow-sm'
                  : 'border border-slate-200/80 bg-white text-slate-600 hover:bg-slate-100 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-300 dark:hover:bg-slate-700'
              }`}
            >
              Hỗ trợ
            </button>
          </nav>

          {/* Sub-header notices */}
          {tab === 'discussion' && (
            <div className="border-b border-amber-200 bg-amber-50 px-3 py-1.5 text-[11px] leading-4 text-amber-950 dark:border-amber-900/60 dark:bg-amber-950/40 dark:text-amber-200">
              🔔 Hãy chia sẻ lịch sự, văn minh, không spam hoặc đăng thông tin cá nhân.
            </div>
          )}

          {tab === 'support' && (
            <div className="border-b border-blue-100 bg-blue-50/70 px-3 py-2 text-[11px] text-blue-900 dark:border-blue-900/60 dark:bg-blue-950/60 dark:text-blue-300">
              <div className="flex items-start gap-1.5">
                <span className="font-bold">ℹ️</span>
                <div className="flex-1">
                  Kênh gửi tin nhắn tới Quản trị viên (Admin). Nếu cần hỗ trợ hướng dẫn tính năng hoặc giải đáp tức thì 24/7, hãy{' '}
                  <button
                    type="button"
                    onClick={() => selectTab('ai')}
                    className="font-bold text-blue-700 underline hover:text-blue-800 dark:text-blue-300 cursor-pointer"
                  >
                    Bấm sang Trợ lý AI
                  </button>
                  .
                </div>
              </div>
            </div>
          )}

          {tab === 'support' && user?.role === 'ADMIN' && threadId && (
            <div className="flex items-center gap-2 border-b border-slate-100 bg-slate-50 px-3 py-2 dark:border-slate-800 dark:bg-slate-800/60">
              <button
                type="button"
                aria-label="Quay lại danh sách hỗ trợ"
                onClick={() => setThreadId(null)}
                className="rounded-lg p-1 text-slate-600 hover:bg-slate-200 dark:text-slate-300 dark:hover:bg-slate-700 cursor-pointer"
              >
                <ArrowLeft className="size-4" />
              </button>
              <span className="flex size-7 items-center justify-center rounded-full bg-blue-100 text-[11px] font-bold text-blue-700 dark:bg-blue-900 dark:text-blue-200">
                {supportThreads.find((thread) => thread.id === threadId)?.userName.trim().split(/\s+/).slice(-1)[0]?.slice(0, 1).toUpperCase() || 'H'}
              </span>
              <span className="min-w-0">
                <b className="block truncate text-xs text-slate-800 dark:text-slate-200">
                  {supportThreads.find((thread) => thread.id === threadId)?.userName}
                </b>
                <span className="block text-[10px] text-slate-500 dark:text-slate-400">Đang trò chuyện với học viên</span>
              </span>
            </div>
          )}

          {/* Message List Body */}
          <div ref={listRef} className="flex-1 space-y-3 overflow-y-auto bg-slate-50/50 p-3 dark:bg-slate-950">
            {tab === 'ai' ? (
              showAiHistory ? (
                <div className="space-y-2.5">
                  <div className="flex items-center justify-between gap-2 px-1">
                    <div className="flex items-center gap-1.5">
                      <button
                        type="button"
                        onClick={() => setShowAiHistory(false)}
                        className="rounded-lg p-1 text-slate-500 hover:bg-slate-200/70 dark:text-slate-300 dark:hover:bg-slate-800 cursor-pointer"
                        title="Quay lại khung chat"
                      >
                        <ArrowLeft className="size-4" />
                      </button>
                      <span className="text-xs font-bold text-slate-800 dark:text-slate-100">
                        Lịch sử trò chuyện ({aiSessions.length})
                      </span>
                    </div>
                    <button
                      type="button"
                      onClick={startNewAiChat}
                      className="inline-flex items-center gap-1 rounded-lg bg-blue-600 px-2.5 py-1 text-[11px] font-semibold text-white hover:bg-blue-700 cursor-pointer"
                    >
                      <MessageSquarePlus className="size-3.5" />
                      <span>Cuộc trò chuyện mới</span>
                    </button>
                  </div>

                  {loadingHistory ? (
                    <p className="py-8 text-center text-xs text-slate-500">Đang tải hội thoại...</p>
                  ) : aiSessions.length > 0 ? (
                    <div className="space-y-2">
                      {aiSessions.map((session) => (
                        <div
                          key={session.id}
                          className={`group flex items-start gap-2 rounded-xl border p-2.5 transition ${
                            activeSessionId === session.id
                              ? 'border-blue-300 bg-blue-50/70 dark:border-blue-800 dark:bg-blue-950/40'
                              : 'border-slate-200 bg-white hover:border-blue-200 dark:border-slate-800 dark:bg-slate-900'
                          }`}
                        >
                          <button
                            type="button"
                            onClick={() => void handleOpenHistorySession(session)}
                            className="min-w-0 flex-1 text-left cursor-pointer"
                          >
                            <p className="truncate text-xs font-bold text-slate-800 dark:text-slate-100">
                              {session.title}
                            </p>
                            {session.lastMessage && (
                              <p className="mt-0.5 line-clamp-1 text-[11px] text-slate-500 dark:text-slate-400">
                                {session.lastMessage.replace(/[*`#]/g, '')}
                              </p>
                            )}
                            <p className="mt-1 text-[10px] text-slate-400">
                              {session.messageCount} tin nhắn • {formatTime(session.updatedAt)}
                            </p>
                          </button>
                          <button
                            type="button"
                            onClick={() => void handleDeleteHistorySession(session.id)}
                            title="Xóa cuộc trò chuyện"
                            className="rounded-lg p-1 text-slate-400 hover:bg-rose-50 hover:text-rose-600 dark:hover:bg-rose-950/50 cursor-pointer"
                          >
                            <Trash2 className="size-3.5" />
                          </button>
                        </div>
                      ))}
                    </div>
                  ) : (
                    <div className="rounded-xl border border-dashed border-slate-200 bg-white p-6 text-center dark:border-slate-800 dark:bg-slate-900">
                      <p className="text-xs font-medium text-slate-500 dark:text-slate-400">
                        Chưa có cuộc trò chuyện nào được lưu.
                      </p>
                      <p className="mt-1 text-[11px] text-slate-400">
                        Mỗi lần bạn hỏi Trợ lý AI, toàn bộ lịch sử sẽ tự động lưu tại đây để xem lại bất cứ lúc nào.
                      </p>
                    </div>
                  )}
                </div>
              ) : aiMessages.length > 0 ? (
                <>
                  {aiMessages.map((message) => (
                    <article key={message.id} className={`flex ${message.role === 'user' ? 'justify-end' : 'justify-start'}`}>
                      <div
                        className={`max-w-[92%] rounded-2xl px-3.5 py-2.5 text-xs shadow-sm ${
                          message.role === 'user'
                            ? 'rounded-tr-sm bg-blue-600 text-white'
                            : 'rounded-tl-sm border border-slate-200/80 bg-white text-slate-800 dark:border-slate-700/80 dark:bg-slate-900 dark:text-slate-100'
                        }`}
                      >
                        <p className="mb-1 text-[10px] font-bold opacity-75">
                          {message.role === 'user' ? 'Bạn' : '✨ Trợ lý TOEIC AI'}
                        </p>
                        {message.role === 'user' ? (
                          <div className="whitespace-pre-wrap break-words leading-relaxed text-[13px]">
                            {message.content}
                          </div>
                        ) : (
                          <FormattedAiContent content={message.content} />
                        )}
                      </div>
                    </article>
                  ))}
                  {sending && (
                    <article className="flex justify-start">
                      <div className="flex items-center gap-2 rounded-2xl rounded-tl-sm border border-blue-200/80 bg-blue-50/90 px-3.5 py-2.5 text-xs font-medium text-blue-700 shadow-sm dark:border-blue-900/60 dark:bg-blue-950/70 dark:text-blue-300">
                        <Sparkles className="size-4 animate-spin text-blue-600 dark:text-blue-400" />
                        <span>Trợ lý AI đang soạn câu trả lời…</span>
                      </div>
                    </article>
                  )}
                </>
              ) : (
                <div className="flex h-full flex-col justify-between py-2">
                  <div className="py-4 text-center">
                    <div className="mx-auto mb-2 flex size-12 items-center justify-center rounded-2xl bg-blue-50 text-blue-600 dark:bg-blue-950/60 dark:text-blue-400 shadow-sm border border-blue-100 dark:border-blue-900">
                      <Sparkles className="size-6" />
                    </div>
                    <p className="text-sm font-bold text-slate-800 dark:text-white">
                      {isAdminUser ? 'Xin chào Quản trị viên!' : 'Xin chào! Tôi có thể giúp gì cho bạn?'}
                    </p>
                    <p className="mx-auto mt-1 max-w-[300px] text-xs text-slate-500 dark:text-slate-400 leading-relaxed">
                      {isAdminUser
                        ? 'Tôi hướng dẫn chi tiết từng khung chức năng trong Admin Workspace, kiểm tra trải nghiệm bên Học viên và giải đáp đa lĩnh vực. Hội thoại được lưu tự động trong mục Lịch sử.'
                        : 'Tôi hướng dẫn mọi tính năng học tập trên web và giải đáp thắc mắc đa lĩnh vực. Bạn có thể hỏi nhiều lượt liên tiếp và xem lại trong mục Lịch sử.'}
                    </p>
                  </div>

                  <div className="space-y-1.5 pt-2">
                    <p className="text-[11px] font-semibold text-slate-500 dark:text-slate-400 px-1">
                      💡 Gợi ý câu hỏi nhanh:
                    </p>
                    <div className="flex flex-col gap-1.5">
                      {activeQuickStarters.map((starter, index) => (
                        <button
                          key={index}
                          type="button"
                          onClick={() => void sendAiQuestion(starter)}
                          className="rounded-xl border border-slate-200 bg-white px-3 py-2 text-left text-xs font-medium text-slate-700 transition-all hover:border-blue-300 hover:bg-blue-50/60 hover:text-blue-700 dark:border-slate-800 dark:bg-slate-900 dark:text-slate-300 dark:hover:border-blue-700 dark:hover:bg-slate-800 dark:hover:text-blue-300 cursor-pointer shadow-sm"
                        >
                          {starter}
                        </button>
                      ))}
                    </div>
                  </div>
                </div>
              )
            ) : tab === 'support' && user?.role === 'ADMIN' && !threadId ? (
              supportThreads.length ? (
                supportThreads.map((thread) => (
                  <button
                    key={thread.id}
                    type="button"
                    onClick={() => {
                      setThreadId(thread.id);
                      setReplyTo(null);
                    }}
                    className="flex w-full items-center gap-3 rounded-xl border border-slate-200 bg-white p-2.5 text-left transition-all hover:bg-slate-50 dark:border-slate-800 dark:bg-slate-900 dark:hover:bg-slate-800/80 cursor-pointer"
                  >
                    <span className="flex size-9 shrink-0 items-center justify-center rounded-full bg-blue-100 text-xs font-bold text-blue-700 dark:bg-blue-900 dark:text-blue-200">
                      {thread.userName.trim().split(/\s+/).slice(-1)[0]?.slice(0, 1).toUpperCase() || 'H'}
                    </span>
                    <span className="min-w-0 flex-1">
                      <b className="block truncate text-xs text-slate-800 dark:text-slate-200">{thread.userName}</b>
                      <span className="mt-0.5 block truncate text-[11px] text-slate-500 dark:text-slate-400">
                        {thread.lastMessage || 'Chưa có tin nhắn'}
                      </span>
                    </span>
                  </button>
                ))
              ) : (
                <p className="py-8 text-center text-xs text-slate-500 dark:text-slate-400">Chưa có cuộc trò chuyện hỗ trợ.</p>
              )
            ) : messages.length ? (
              messages.map((message) => (
                <article key={message.id} className="flex gap-2">
                  <span className="flex size-7 shrink-0 items-center justify-center rounded-full bg-slate-200 text-[10px] font-bold text-slate-700 dark:bg-slate-700 dark:text-slate-200">
                    {message.senderName.trim().split(/\s+/).slice(-1)[0]?.slice(0, 1).toUpperCase()}
                  </span>
                  <div className="min-w-0 flex-1">
                    <div className="mb-1 flex items-baseline gap-1.5">
                      <span className="truncate text-[11px] font-semibold text-slate-700 dark:text-slate-300">
                        {message.senderName}
                        {message.senderRole === 'ADMIN' ? ' · Admin' : ''}
                      </span>
                      <time className="shrink-0 text-[10px] text-slate-400">{formatTime(message.createdAt)}</time>
                    </div>
                    <div className="w-fit max-w-full rounded-2xl rounded-tl-sm border border-slate-200/80 bg-white px-3.5 py-2 shadow-sm dark:border-slate-800 dark:bg-slate-900">
                      {message.replyToContent && (
                        <div className="mb-2 border-l-2 border-blue-400 pl-2 text-[10px] text-slate-500 dark:text-slate-400">
                          <b>{message.replyToSenderName}</b>: {message.replyToContent}
                        </div>
                      )}
                      <p className="whitespace-pre-wrap break-words text-[13px] leading-5 text-slate-800 dark:text-slate-100">
                        {message.content}
                      </p>
                    </div>
                    {user && (
                      <button
                        type="button"
                        onClick={() => setReplyTo(message)}
                        className="mt-1 inline-flex items-center gap-1 text-[10px] font-medium text-blue-600 hover:underline dark:text-blue-400 cursor-pointer"
                      >
                        <Reply className="size-3" />
                        Trả lời
                      </button>
                    )}
                  </div>
                </article>
              ))
            ) : (
              <p className="py-8 text-center text-xs text-slate-500 dark:text-slate-400">
                {tab === 'support' && !user
                  ? 'Đăng nhập để nhắn tin với Admin'
                  : 'Chưa có tin nhắn. Hãy bắt đầu cuộc trò chuyện!'}
              </p>
            )}

            {sending && tab === 'ai' && aiMessages.length === 0 && (
              <div className="flex items-center gap-2 rounded-xl bg-blue-50 px-3 py-2 text-xs font-medium text-blue-700 dark:bg-blue-950/60 dark:text-blue-300 border border-blue-100 dark:border-blue-900">
                <Sparkles className="size-4 animate-spin" />
                <span>Trợ lý AI đang soạn câu trả lời…</span>
              </div>
            )}

            {error && (
              <p role="alert" className="rounded-xl bg-rose-50 p-2 text-xs font-medium text-rose-600 dark:bg-rose-950/50 dark:text-rose-300 border border-rose-200 dark:border-rose-900">
                {error}
              </p>
            )}
          </div>

          {/* Footer Input */}
          {user ? (
            <form onSubmit={submit} className="border-t border-slate-200 bg-white p-3 dark:border-slate-800 dark:bg-slate-900">
              {replyTo && tab !== 'ai' && (
                <div className="mb-2 flex items-start justify-between gap-2 rounded-lg bg-blue-50 px-2.5 py-1.5 text-[11px] text-blue-900 dark:bg-blue-950/60 dark:text-blue-200">
                  <span className="line-clamp-2">
                    <b>Trả lời {replyTo.senderName}:</b> {replyTo.content}
                  </span>
                  <button
                    type="button"
                    onClick={() => setReplyTo(null)}
                    aria-label="Bỏ trả lời"
                    className="text-slate-400 hover:text-slate-600 dark:hover:text-slate-200 cursor-pointer"
                  >
                    ×
                  </button>
                </div>
              )}
              <div className="flex gap-2">
                <input
                  value={draft}
                  onChange={(e) => setDraft(e.target.value)}
                  maxLength={2000}
                  placeholder={
                    tab === 'ai'
                      ? isAdminUser
                        ? 'Hỏi chức năng Admin, bên Học viên, TOEIC...'
                        : 'Hỏi cách dùng web, đề TOEIC, sức khỏe, bóng đá...'
                      : tab === 'discussion'
                      ? 'Gửi tin nhắn thảo luận...'
                      : user.role === 'ADMIN'
                      ? 'Trả lời học viên...'
                      : 'Nhắn tin riêng cho Admin...'
                  }
                  className="h-10 min-w-0 flex-1 rounded-full border border-slate-200 bg-slate-50 px-4 text-sm text-slate-900 placeholder:text-slate-400 outline-none transition-all focus:border-blue-500 focus:bg-white dark:border-slate-700 dark:bg-slate-800 dark:text-white dark:placeholder:text-slate-400 dark:focus:border-blue-500 dark:focus:bg-slate-800"
                />
                <button
                  type="submit"
                  disabled={sending || !draft.trim() || (tab === 'support' && user.role !== 'ADMIN' && !threadId)}
                  aria-label="Gửi tin nhắn"
                  className="flex size-10 shrink-0 items-center justify-center rounded-full bg-blue-600 text-white shadow-sm transition-all hover:bg-blue-700 disabled:opacity-40 disabled:cursor-not-allowed cursor-pointer"
                >
                  <Send className="size-4" />
                </button>
              </div>
            </form>
          ) : (
            <div className="border-t border-slate-200 bg-white p-3 text-center text-xs dark:border-slate-800 dark:bg-slate-900">
              <Link href="/login" className="font-semibold text-blue-600 hover:underline dark:text-blue-400">
                Đăng nhập
              </Link>{' '}
              để {tab === 'ai' ? 'trò chuyện cùng Trợ lý AI' : tab === 'discussion' ? 'thảo luận cùng học viên' : 'nhắn tin với admin'}
            </div>
          )}
        </section>
      ) : null}

      {/* Floating Chat Trigger Button */}
      <button
        type="button"
        onPointerDown={handleDragStart}
        onPointerMove={handleDragMove}
        onPointerUp={handleDragEnd}
        onPointerCancel={handleDragEnd}
        onClick={() => {
          if (suppressClickRef.current) {
            suppressClickRef.current = false;
            return;
          }
          setOpen((value) => !value);
        }}
        aria-label={open ? 'Đóng chat' : 'Mở chat'}
        aria-expanded={open}
        aria-controls="student-chat-panel"
        className="flex size-14 touch-none items-center justify-center rounded-full bg-blue-600 text-white shadow-xl shadow-blue-600/30 transition-all hover:bg-blue-700 hover:scale-105 active:scale-95 cursor-grab active:cursor-grabbing"
      >
        {open ? <X className="size-6" /> : <MessageCircle className="size-6" />}
      </button>
    </div>
  );
}

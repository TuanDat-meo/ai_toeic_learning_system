'use client';

import { FormEvent, useCallback, useEffect, useMemo, useState } from 'react';
import { Headphones, LoaderCircle, MessageCircle, MessagesSquare, RefreshCw, Send, Trash2 } from 'lucide-react';
import {
  deleteCommunityPost,
  getCommunityComments,
  getCommunityPosts,
  type CommunityComment,
  type CommunityPost,
} from '@/lib/api/community';
import {
  getSupportMessages,
  getSupportThreads,
  sendSupportMessage,
  type ChatMessage,
  type SupportThread,
} from '@/lib/api/chat';

type Filter = 'ALL' | 'QUESTION' | 'DISCUSSION';
type AdminCommunityTab = 'posts' | 'support';

function formatDate(value: string) {
  return new Intl.DateTimeFormat('vi-VN', { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(value));
}

function getQuestionName(snapshot: Record<string, unknown> | null) {
  if (!snapshot) return '';
  return String(snapshot.questionText ?? snapshot.question ?? snapshot.text ?? snapshot.transcript ?? '').trim();
}

export function AdminCommunityView() {
  const [activeTab, setActiveTab] = useState<AdminCommunityTab>('posts');
  const [posts, setPosts] = useState<CommunityPost[]>([]);
  const [filter, setFilter] = useState<Filter>('ALL');
  const [expandedPostId, setExpandedPostId] = useState('');
  const [comments, setComments] = useState<CommunityComment[]>([]);
  const [loading, setLoading] = useState(true);
  const [loadingComments, setLoadingComments] = useState(false);
  const [deletingPostId, setDeletingPostId] = useState('');
  const [error, setError] = useState('');

  // 1-1 Support Chat states
  const [threads, setThreads] = useState<SupportThread[]>([]);
  const [threadsLoading, setThreadsLoading] = useState(false);
  const [activeThreadId, setActiveThreadId] = useState<string | null>(null);
  const [threadMessages, setThreadMessages] = useState<ChatMessage[]>([]);
  const [messagesLoading, setMessagesLoading] = useState(false);
  const [replyDraft, setReplyDraft] = useState('');
  const [sendingReply, setSendingReply] = useState(false);

  const refreshPosts = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      setPosts(await getCommunityPosts());
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Không thể tải bài viết cộng đồng.');
    } finally {
      setLoading(false);
    }
  }, []);

  const refreshThreads = useCallback(async () => {
    setThreadsLoading(true);
    setError('');
    try {
      const list = await getSupportThreads();
      setThreads(list);
      setActiveThreadId((prev) => (prev && list.some((t) => t.id === prev) ? prev : list[0]?.id ?? null));
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Không thể tải hộp thư hỗ trợ 1-1.');
    } finally {
      setThreadsLoading(false);
    }
  }, []);

  const refreshThreadMessages = useCallback(async (threadId: string) => {
    setMessagesLoading(true);
    try {
      setThreadMessages(await getSupportMessages(threadId));
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Không thể tải tin nhắn cuộc trò chuyện.');
    } finally {
      setMessagesLoading(false);
    }
  }, []);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      void refreshPosts();
      void refreshThreads();
    }, 0);
    return () => window.clearTimeout(timer);
  }, [refreshPosts, refreshThreads]);

  useEffect(() => {
    if (activeTab === 'support' && activeThreadId) {
      void refreshThreadMessages(activeThreadId);
    }
  }, [activeTab, activeThreadId, refreshThreadMessages]);

  const visiblePosts = useMemo(
    () => posts.filter((post) => filter === 'ALL' || post.postType === filter),
    [posts, filter],
  );

  const activeThread = useMemo(
    () => threads.find((t) => t.id === activeThreadId) ?? null,
    [threads, activeThreadId],
  );

  async function toggleComments(postId: string) {
    if (expandedPostId === postId) {
      setExpandedPostId('');
      setComments([]);
      return;
    }
    setExpandedPostId(postId);
    setComments([]);
    setLoadingComments(true);
    try {
      setComments(await getCommunityComments(postId));
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Không thể tải bình luận.');
    } finally {
      setLoadingComments(false);
    }
  }

  async function removePost(post: CommunityPost) {
    if (!window.confirm(`Xóa bài “${post.title}” cùng toàn bộ bình luận?`)) return;
    setDeletingPostId(post.id);
    setError('');
    try {
      await deleteCommunityPost(post.id);
      setPosts((current) => current.filter((item) => item.id !== post.id));
      if (expandedPostId === post.id) {
        setExpandedPostId('');
        setComments([]);
      }
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Không thể xóa bài viết.');
    } finally {
      setDeletingPostId('');
    }
  }

  async function handleSendSupportReply(event: FormEvent) {
    event.preventDefault();
    const content = replyDraft.trim();
    if (!activeThreadId || !content || sendingReply) return;
    setSendingReply(true);
    setError('');
    try {
      const sent = await sendSupportMessage(activeThreadId, content);
      setThreadMessages((prev) => [...prev, sent]);
      setThreads((prev) =>
        prev.map((t) => (t.id === activeThreadId ? { ...t, lastMessage: sent.content, updatedAt: sent.createdAt } : t)),
      );
      setReplyDraft('');
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Không gửi được tin nhắn hỗ trợ.');
    } finally {
      setSendingReply(false);
    }
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <p className="text-sm font-semibold text-indigo-700">Chăm sóc người dùng</p>
          <h1 className="mt-1 text-2xl font-bold text-slate-900">Cộng đồng &amp; Chat hỗ trợ</h1>
          <p className="mt-1 text-sm text-slate-500">
            Theo dõi bài viết cộng đồng và trả lời trực tiếp tin nhắn hỗ trợ 1-1 từ học viên.
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <div className="inline-flex rounded-xl border border-slate-200 bg-white p-1">
            <button
              type="button"
              onClick={() => setActiveTab('posts')}
              className={`inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 text-xs font-semibold transition cursor-pointer ${
                activeTab === 'posts' ? 'bg-indigo-600 text-white' : 'text-slate-600 hover:bg-slate-50'
              }`}
            >
              <MessagesSquare className="size-3.5" />
              Bài viết ({posts.length})
            </button>
            <button
              type="button"
              onClick={() => {
                setActiveTab('support');
                void refreshThreads();
              }}
              className={`inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 text-xs font-semibold transition cursor-pointer ${
                activeTab === 'support' ? 'bg-indigo-600 text-white' : 'text-slate-600 hover:bg-slate-50'
              }`}
            >
              <Headphones className="size-3.5" />
              Hỗ trợ 1-1 ({threads.length})
            </button>
          </div>
          <button
            type="button"
            onClick={() => void (activeTab === 'posts' ? refreshPosts() : refreshThreads())}
            disabled={loading || threadsLoading}
            className="inline-flex items-center gap-2 rounded-xl border border-slate-200 bg-white px-3 py-2 text-sm font-semibold text-slate-700 hover:bg-slate-50 disabled:opacity-60 cursor-pointer"
          >
            <RefreshCw className={`size-4 ${loading || threadsLoading ? 'animate-spin' : ''}`} /> Làm mới
          </button>
        </div>
      </div>

      {error && (
        <p role="alert" className="rounded-xl border border-rose-200 bg-rose-50 p-3 text-sm text-rose-800">
          {error}
        </p>
      )}

      {activeTab === 'posts' ? (
        <section className="overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-sm">
          <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-200 px-4 py-3">
            <div>
              <h2 className="font-semibold text-slate-900">Bài viết cộng đồng</h2>
              <p className="text-xs text-slate-500">{posts.length} bài viết gần nhất</p>
            </div>
            <div className="flex gap-2">
              {([['ALL', 'Tất cả'], ['QUESTION', 'Hỏi bài'], ['DISCUSSION', 'Thảo luận']] as const).map(
                ([value, label]) => (
                  <button
                    key={value}
                    type="button"
                    onClick={() => setFilter(value)}
                    className={`rounded-full border px-3 py-1.5 text-xs font-semibold cursor-pointer ${
                      filter === value
                        ? 'border-indigo-600 bg-indigo-600 text-white'
                        : 'border-slate-200 text-slate-600 hover:bg-slate-50'
                    }`}
                  >
                    {label}
                  </button>
                ),
              )}
            </div>
          </div>

          {loading ? (
            <div className="flex justify-center py-16">
              <LoaderCircle className="size-7 animate-spin text-indigo-600" />
            </div>
          ) : visiblePosts.length === 0 ? (
            <div className="px-6 py-16 text-center">
              <MessagesSquare className="mx-auto size-9 text-slate-300" />
              <p className="mt-3 text-sm font-medium text-slate-600">Không có bài viết nào trong mục này.</p>
            </div>
          ) : (
            <div className="divide-y divide-slate-100">
              {visiblePosts.map((post) => (
                <article key={post.id} className="p-4 sm:p-5">
                  <div className="flex items-start gap-3">
                    <span className="flex size-10 shrink-0 items-center justify-center rounded-full bg-indigo-50 text-xs font-bold text-indigo-700">
                      {post.authorName
                        .trim()
                        .split(/\s+/)
                        .slice(-2)
                        .map((part) => part[0]?.toUpperCase())
                        .join('') || 'HV'}
                    </span>
                    <div className="min-w-0 flex-1">
                      <div className="flex flex-wrap items-center gap-x-2 gap-y-1 text-xs text-slate-500">
                        <span className="font-semibold text-slate-800">{post.authorName}</span>
                        <span>{formatDate(post.createdAt)}</span>
                        <span className="rounded-full bg-slate-100 px-2 py-0.5 font-medium">
                          {post.postType === 'QUESTION' ? 'Hỏi bài' : 'Thảo luận'}
                        </span>
                      </div>
                      <h3 className="mt-2 font-bold text-slate-900">{post.title}</h3>
                      {getQuestionName(post.questionSnapshot) && (
                        <p className="mt-1 line-clamp-2 whitespace-pre-wrap text-sm font-semibold text-indigo-800">
                          {getQuestionName(post.questionSnapshot)}
                        </p>
                      )}
                      <p className="mt-2 whitespace-pre-wrap break-words text-sm leading-6 text-slate-700">
                        {post.content}
                      </p>
                      <div className="mt-3 flex flex-wrap items-center gap-2">
                        <button
                          type="button"
                          onClick={() => void toggleComments(post.id)}
                          className="inline-flex items-center gap-1.5 rounded-lg px-2 py-1.5 text-xs font-semibold text-indigo-700 hover:bg-indigo-50 cursor-pointer"
                        >
                          <MessageCircle className="size-4" />
                          {post.commentCount} bình luận
                        </button>
                        <button
                          type="button"
                          onClick={() => void removePost(post)}
                          disabled={deletingPostId === post.id}
                          className="inline-flex items-center gap-1.5 rounded-lg px-2 py-1.5 text-xs font-semibold text-rose-700 hover:bg-rose-50 disabled:opacity-50 cursor-pointer"
                        >
                          <Trash2 className="size-4" />
                          {deletingPostId === post.id ? 'Đang xóa…' : 'Xóa bài'}
                        </button>
                      </div>
                      {expandedPostId === post.id && (
                        <div className="mt-3 rounded-xl bg-slate-50 p-3">
                          <h4 className="mb-2 text-xs font-bold text-slate-700">Bình luận</h4>
                          {loadingComments ? (
                            <LoaderCircle className="size-4 animate-spin text-indigo-600" />
                          ) : comments.length ? (
                            <div className="space-y-2">
                              {comments.map((comment) => (
                                <div key={comment.id} className="rounded-lg bg-white px-3 py-2">
                                  <p className="text-xs font-semibold text-slate-800">
                                    {comment.authorName}
                                    <span className="ml-2 font-normal text-slate-400">
                                      {formatDate(comment.createdAt)}
                                    </span>
                                  </p>
                                  <p className="mt-1 whitespace-pre-wrap break-words text-sm text-slate-700">
                                    {comment.content}
                                  </p>
                                </div>
                              ))}
                            </div>
                          ) : (
                            <p className="text-xs text-slate-500">Chưa có bình luận.</p>
                          )}
                        </div>
                      )}
                    </div>
                  </div>
                </article>
              ))}
            </div>
          )}
        </section>
      ) : (
        <section className="grid min-h-[28rem] overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-sm md:grid-cols-12">
          <div className="border-b border-slate-200 md:col-span-4 md:border-b-0 md:border-r">
            <div className="border-b border-slate-200 px-4 py-3">
              <h2 className="font-semibold text-slate-900">Hội thoại học viên ({threads.length})</h2>
              <p className="text-xs text-slate-500">Đồng bộ trực tiếp với tab Hỗ trợ trên bong bóng Chat</p>
            </div>
            {threadsLoading ? (
              <div className="flex justify-center py-12">
                <LoaderCircle className="size-6 animate-spin text-indigo-600" />
              </div>
            ) : threads.length === 0 ? (
              <p className="px-4 py-12 text-center text-xs text-slate-500">Chưa có hội thoại hỗ trợ nào.</p>
            ) : (
              <div className="max-h-[30rem] divide-y divide-slate-100 overflow-y-auto">
                {threads.map((thread) => (
                  <button
                    key={thread.id}
                    type="button"
                    onClick={() => setActiveThreadId(thread.id)}
                    className={`flex w-full items-start gap-3 px-4 py-3 text-left transition cursor-pointer ${
                      activeThreadId === thread.id ? 'bg-indigo-50/70' : 'hover:bg-slate-50'
                    }`}
                  >
                    <span className="flex size-9 shrink-0 items-center justify-center rounded-full bg-indigo-100 text-xs font-bold text-indigo-700">
                      {thread.userName.trim().split(/\s+/).slice(-1)[0]?.slice(0, 1).toUpperCase() || 'H'}
                    </span>
                    <div className="min-w-0 flex-1">
                      <p className="truncate text-sm font-semibold text-slate-900">{thread.userName}</p>
                      <p className="truncate text-xs text-slate-500">{thread.lastMessage || 'Chưa có tin nhắn'}</p>
                      <p className="mt-1 text-[10px] text-slate-400">{formatDate(thread.updatedAt)}</p>
                    </div>
                  </button>
                ))}
              </div>
            )}
          </div>

          <div className="flex flex-col md:col-span-8">
            {activeThread ? (
              <>
                <div className="flex items-center justify-between border-b border-slate-200 px-4 py-3">
                  <div>
                    <h3 className="text-sm font-bold text-slate-900">{activeThread.userName}</h3>
                    <p className="text-xs text-slate-500">{activeThread.userEmail}</p>
                  </div>
                  <button
                    type="button"
                    onClick={() => void refreshThreadMessages(activeThread.id)}
                    className="rounded-lg border border-slate-200 px-2.5 py-1 text-xs font-semibold text-slate-600 hover:bg-slate-50 cursor-pointer"
                  >
                    Tải lại tin nhắn
                  </button>
                </div>
                <div className="flex-1 space-y-3 overflow-y-auto bg-slate-50/60 p-4 max-h-[24rem]">
                  {messagesLoading ? (
                    <div className="flex justify-center py-10">
                      <LoaderCircle className="size-6 animate-spin text-indigo-600" />
                    </div>
                  ) : threadMessages.length === 0 ? (
                    <p className="py-10 text-center text-xs text-slate-500">Chưa có tin nhắn nào.</p>
                  ) : (
                    threadMessages.map((msg) => {
                      const isAdminMsg = msg.senderRole === 'ADMIN' || msg.senderRole === 'TEACHER';
                      return (
                        <div key={msg.id} className={`flex ${isAdminMsg ? 'justify-end' : 'justify-start'}`}>
                          <div
                            className={`max-w-[80%] rounded-2xl px-3.5 py-2 text-sm shadow-2xs ${
                              isAdminMsg
                                ? 'bg-indigo-600 text-white'
                                : 'border border-slate-200 bg-white text-slate-800'
                            }`}
                          >
                            <p className="mb-0.5 text-[10px] font-semibold opacity-75">
                              {msg.senderName} • {formatDate(msg.createdAt)}
                            </p>
                            <p className="whitespace-pre-wrap break-words">{msg.content}</p>
                          </div>
                        </div>
                      );
                    })
                  )}
                </div>
                <form onSubmit={handleSendSupportReply} className="flex gap-2 border-t border-slate-200 p-3">
                  <input
                    value={replyDraft}
                    onChange={(e) => setReplyDraft(e.target.value)}
                    placeholder="Nhập tin nhắn trả lời học viên..."
                    maxLength={2000}
                    className="flex-1 rounded-xl border border-slate-200 px-3.5 py-2 text-sm outline-none focus:border-indigo-500"
                  />
                  <button
                    type="submit"
                    disabled={sendingReply || !replyDraft.trim()}
                    className="inline-flex items-center gap-1.5 rounded-xl bg-indigo-600 px-4 py-2 text-sm font-semibold text-white hover:bg-indigo-700 disabled:opacity-50 cursor-pointer"
                  >
                    <Send className="size-4" />
                    Gửi
                  </button>
                </form>
              </>
            ) : (
              <div className="flex flex-1 items-center justify-center p-10 text-xs text-slate-500">
                Chọn một học viên bên trái để xem và trả lời tin nhắn hỗ trợ.
              </div>
            )}
          </div>
        </section>
      )}
    </div>
  );
}

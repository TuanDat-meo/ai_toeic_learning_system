import { apiRequest, postAuthRequest, writeAuthRequest } from './client';

export type ChatMessage = {
  id: string;
  threadId: string | null;
  senderId: string;
  senderName: string;
  senderRole: string;
  content: string;
  replyToId: string | null;
  replyToSenderName: string | null;
  replyToContent: string | null;
  createdAt: string;
};

export type SupportThread = {
  id: string;
  userId: string;
  userName: string;
  userEmail: string;
  status: string;
  lastMessage: string | null;
  updatedAt: string;
};

export type AiChatTurn = { role: 'user' | 'model'; content: string };

export type AiChatSession = {
  id: string;
  title: string;
  workspaceRole: string;
  messageCount: number;
  lastMessage: string | null;
  updatedAt: string;
};

export type AiChatSessionMessage = {
  id: string;
  role: 'user' | 'model';
  content: string;
  createdAt: string;
};

export type AiChatReply = {
  reply: string;
  sessionId?: string | null;
  sessionTitle?: string | null;
};

export const getDiscussion = () => apiRequest<{ onlineCount: number; messages: ChatMessage[] }>('/api/chat/discussion');
export const sendDiscussionMessage = (content: string, replyToId?: string | null) => postAuthRequest<ChatMessage>('/api/chat/discussion', { content, replyToId: replyToId ?? null });
export const chatHeartbeat = () => postAuthRequest<{ onlineCount: number }>('/api/chat/presence');
export const getOrCreateSupportThread = () => postAuthRequest<{ threadId: string }>('/api/chat/support/thread');
export const getSupportMessages = (threadId: string) => apiRequest<ChatMessage[]>(`/api/chat/support/${threadId}/messages`);
export const sendSupportMessage = (threadId: string, content: string, replyToId?: string | null) => postAuthRequest<ChatMessage>(`/api/chat/support/${threadId}/messages`, { content, replyToId: replyToId ?? null });
export const getSupportThreads = () => apiRequest<SupportThread[]>('/api/admin/chat/support');
export const askAiChat = (messages: AiChatTurn[], sessionId?: string | null) =>
  postAuthRequest<AiChatReply>('/api/chat/ai', { sessionId: sessionId ?? null, messages });
export const getAiChatSessions = () => apiRequest<AiChatSession[]>('/api/chat/ai/sessions');
export const getAiChatSessionMessages = (sessionId: string) =>
  apiRequest<AiChatSessionMessage[]>(`/api/chat/ai/sessions/${sessionId}/messages`);
export const deleteAiChatSession = (sessionId: string) =>
  writeAuthRequest<void>('DELETE', `/api/chat/ai/sessions/${sessionId}`);

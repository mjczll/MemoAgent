import { ApiError, request } from "./http";

export interface ConversationRef {
  type: "diary" | "experience" | "knowledge";
  id: number;
  title: string;
  /** 正文摘要，日记和知识显示它；历史消息可能没有 */
  excerpt?: string | null;
  /** 一句话概括，经验显示它 */
  summary?: string | null;
}

export interface ConversationLink {
  knowledgeId: number;
  title: string;
  choice?: "accept" | "skip" | null;
}

export interface ConversationSupplement {
  title: string;
  domain?: string;
  category?: string;
  summary?: string;
  content: string;
}

export interface ConversationPayload {
  choice?: "accept" | "skip" | null;
  ready?: boolean;
  readyBasis?: string;
  organizeSuggested?: boolean;
  draftDeleted?: boolean;
  draftUpdated?: boolean;
  retrievalStatus?: "keyword_fallback" | "unavailable";
  diaryFollowUp?: { diaryId: number; title: string; evidence: string };
  diaryRevision?: { diaryId: number; title: string; evidence: string };
  supplement?: ConversationSupplement | null;
  refs?: ConversationRef[];
  links?: ConversationLink[];
  /** 本轮 listAssets 的覆盖情况：命中多少条、清单实际列出多少条。没调用过则没有这个字段。 */
  listingHits?: number | null;
  listingListed?: number | null;
}

export interface ConversationMessage {
  id: number;
  role: "user" | "assistant";
  kind: "interview" | "recall" | "supplement" | "association" | "review";
  text: string;
  payload?: ConversationPayload | null;
  createdAt: string;
}

export interface ConversationDraft {
  previewAfterMessageId?: number | null;
  updatedPreview?: boolean;
  manuallyEdited?: boolean;
  diaryOnly?: boolean;
  experienceEligible?: boolean;
  incident: boolean;
  /** 复盘回顾草稿：AI 写的报告，只落日记不产经验卡 */
  review?: boolean;
  title: string;
  date: string;
  domain?: string;
  tags: string[];
  summary: string;
  content: string;
  problem: string;
  cause: string;
  solution: string;
  lesson: string;
  suggestedLesson?: string;
  needsValidation?: boolean;
}

export interface RecallHit {
  type: "diary" | "experience" | "knowledge";
  id: number;
  title: string;
  excerpt?: string;
  /** 一句话概括（经验取结论、日记/知识取摘要）；后端返回，相关记录预览用 */
  summary?: string;
  /** 余弦相似度 0~1；关键词兜底时为 null，不展示匹配度 */
  score?: number | null;
  /** 候选来源：null=直接命中；「关联日记」=按 diary_diary 从命中日记扩展的邻居 */
  via?: string | null;
}

export interface ConversationDetail {
  id: number;
  title: string;
  status: "active" | "drafted" | "committed";
  draft?: ConversationDraft | null;
  committedDiaryId?: number | null;
  /** 分支信息：来源对话 id / 标题 / 分叉点消息 id（原生对话为空） */
  branchParentId?: number | null;
  branchParentTitle?: string | null;
  branchPointMessageId?: number | null;
  updatedAt: string;
  messages: ConversationMessage[];
  related?: RecallHit[];
  /** 对话中 AI 提议的全部知识候选（草稿页「知识关联」区的提炼来源） */
  knowledgeDrafts?: ConversationSupplement[];
}

export interface ConversationListItem {
  id: number;
  title: string;
  status: "active" | "drafted" | "committed";
  /** 置顶后固定排在列表最前面 */
  pinned: boolean;
  /** 分支对话的来源对话 id（null = 原生对话） */
  branchParentId?: number | null;
  updatedAt: string;
}

export interface CommitResult {
  diaryId?: number | null;
  experienceId?: number | null;
  knowledgeIds: number[];
}

export function listConversations(): Promise<ConversationListItem[]> {
  return request<ConversationListItem[]>("/api/conversations");
}

export function createConversation(opening?: string, sourceDiaryId?: string): Promise<ConversationDetail> {
  return request<ConversationDetail>("/api/conversations", {
    method: "POST",
    body: JSON.stringify({ opening: opening ?? "", sourceDiaryId }),
  });
}

export function getConversation(id: number | string, includeMessages = true): Promise<ConversationDetail> {
  return request<ConversationDetail>(
    `/api/conversations/${id}?includeMessages=${includeMessages}`,
  );
}

/** 消息游标分页的一页。records 按 id 倒序（最新在前），hasMore 表示还有更早的消息 */
export interface ConversationMessagesPage {
  records: ConversationMessage[];
  hasMore: boolean;
}

/**
 * 取一页消息：before 传上一批最小的消息 id（不传 = 从最新开始）。
 * 首屏取最新一页，向上翻历史时再取更早的，超长会话不再一次扛全部消息。
 */
export function fetchConversationMessages(
  id: number | string,
  before?: number,
  size?: number,
): Promise<ConversationMessagesPage> {
  const params = new URLSearchParams();
  if (before != null) params.set("before", String(before));
  if (size != null) params.set("size", String(size));
  const query = params.toString();
  return request<ConversationMessagesPage>(
    `/api/conversations/${id}/messages${query ? `?${query}` : ""}`,
  );
}

/** 草稿「相关记录」召回：语义检索较慢，独立于详情接口由页面异步加载。 */
export function fetchRelated(id: number | string): Promise<RecallHit[]> {
  return request<RecallHit[]>(`/api/conversations/${id}/related`);
}

export function deleteConversation(id: number | string): Promise<void> {
  return request<null>(`/api/conversations/${id}`, { method: "DELETE" }).then(() => undefined);
}

/** 丢弃草稿：清空草稿内容、对话回到进行中；消息与对话本身保留 */
export function discardConversationDraft(id: number | string): Promise<ConversationDetail> {
  return request<ConversationDetail>(`/api/conversations/${id}/draft`, { method: "DELETE" });
}

/** 只改标题，不刷新更新时间，避免改名后跳到列表顶部 */
export function renameConversation(id: number | string, title: string): Promise<ConversationListItem> {
  const params = new URLSearchParams({ title });
  return request<ConversationListItem>(`/api/conversations/${id}?${params.toString()}`, { method: "PUT" });
}

export function pinConversation(id: number | string, pinned: boolean): Promise<ConversationListItem> {
  return request<ConversationListItem>(`/api/conversations/${id}/pinned?pinned=${pinned}`, { method: "PUT" });
}

export function isAbortError(error: unknown): boolean {
  return error instanceof DOMException && error.name === "AbortError";
}

export async function streamConversationMessage(
  id: number | string,
  text: string,
  onToken: (chunk: string) => void,
  signal?: AbortSignal,
  onStart?: (turnId: string, retrievalStatus?: "keyword_fallback" | "unavailable") => void,
  onRetry?: (attempt: number, maxAttempts: number) => void,
  diaryIds?: number[],
): Promise<ConversationDetail> {
  return streamPost(`/api/conversations/${id}/messages/stream`, { text, diaryIds }, onToken, signal, onStart, onRetry);
}

/**
 * 等后端把标题生成完。
 * 连上后挂一条 SSE，收到 `title` 事件就返回；标题已存在时后端会立刻推一次。
 * 超时或断线返回 null，由调用方静默处理。
 */
export async function streamConversationTitle(
  id: number | string,
  signal?: AbortSignal,
): Promise<string | null> {
  let response: Response;
  try {
    response = await fetch(`/api/conversations/${id}/title/stream`, {
      headers: { Accept: "text/event-stream" },
      signal,
    });
  } catch {
    return null;
  }
  if (!response.ok || !response.body) {
    return null;
  }
  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let buffer = "";
  let title: string | null = null;
  try {
    while (!title) {
      const chunk = await reader.read();
      if (chunk.done) break;
      buffer += decoder.decode(chunk.value, { stream: true });
      const parts = buffer.split("\n\n");
      buffer = parts.pop() ?? "";
      for (const part of parts) {
        const parsed = parseSse(part);
        if (parsed.event !== "title" || !parsed.data) continue;
        const payload = JSON.parse(parsed.data) as { title?: string };
        if (payload.title) title = payload.title;
      }
    }
  } finally {
    void reader.cancel().catch(() => undefined);
  }
  return title;
}

/**
 * 重新生成某条助手回复：后端以该回复为截断点，丢弃它之后的所有消息，
 * 用它前面那条用户消息重跑一轮。messageId 传 null 时重生成最后一轮。
 */
export function regenerateConversation(
  id: number | string,
  messageId: number | null,
  onToken: (chunk: string) => void,
  signal?: AbortSignal,
  onStart?: (turnId: string, retrievalStatus?: "keyword_fallback" | "unavailable") => void,
  onRetry?: (attempt: number, maxAttempts: number) => void,
): Promise<ConversationDetail> {
  const query = messageId == null ? "" : `?messageId=${messageId}`;
  return streamPost(`/api/conversations/${id}/regenerate${query}`, null, onToken, signal, onStart, onRetry);
}

/** 改写某条用户消息并重发：该条之后的消息会被丢弃 */
export function editConversationMessage(
  id: number | string,
  messageId: number,
  text: string,
  onToken: (chunk: string) => void,
  signal?: AbortSignal,
  onStart?: (turnId: string, retrievalStatus?: "keyword_fallback" | "unavailable") => void,
  onRetry?: (attempt: number, maxAttempts: number) => void,
): Promise<ConversationDetail> {
  return streamPost(
    `/api/conversations/${id}/messages/${messageId}/edit-stream`,
    { text },
    onToken,
    signal,
    onStart,
    onRetry,
  );
}

/**
 * 断线续播：凭 turnId 与已收 chunk 数 offset，让后端从 Redis 缓冲补发剩余增量。
 * 轮次已结束/状态过期（404）或连接失败时抛错，由调用方退回重拉数据库。
 */
export async function resumeConversationStream(
  id: number | string,
  turnId: string,
  offset: number,
  onToken: (chunk: string) => void,
  signal?: AbortSignal,
): Promise<ConversationDetail> {
  let response: Response;
  try {
    response = await fetch(`/api/conversations/${id}/turns/${turnId}/stream?offset=${offset}`, {
      headers: { Accept: "text/event-stream" },
      signal,
    });
  } catch (error) {
    if (isAbortError(error)) throw error;
    throw new ApiError(0, "无法连接后端，请确认服务已启动");
  }
  if (!response.ok || !response.body) {
    throw new ApiError(response.status, "该轮生成已结束或状态过期");
  }
  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let buffer = "";
  let doneDetail: ConversationDetail | null = null;
  while (true) {
    const chunk = await reader.read();
    if (chunk.done) break;
    buffer += decoder.decode(chunk.value, { stream: true });
    const parts = buffer.split("\n\n");
    buffer = parts.pop() ?? "";
    for (const part of parts) {
      const parsed = parseSse(part);
      if (!parsed.data) continue;
      if (parsed.event === "token") {
        const payload = JSON.parse(parsed.data) as { text?: string };
        if (payload.text) onToken(payload.text);
      } else if (parsed.event === "done") {
        doneDetail = JSON.parse(parsed.data) as ConversationDetail;
      } else if (parsed.event === "error") {
        const payload = JSON.parse(parsed.data) as { message?: string };
        throw new ApiError(500, payload.message || "回复失败");
      }
    }
  }
  if (!doneDetail) throw new ApiError(500, "续播中断了，请刷新对话");
  return doneDetail;
}

/** 用户主动停止当前一轮生成：后端 dispose 订阅并落库半截内容。发后不管，失败静默。 */
export function stopConversationTurn(id: number | string): void {
  void fetch(`/api/conversations/${id}/turns/stop`, { method: "POST" }).catch(() => undefined);
}

async function streamPost(
  path: string,
  body: unknown,
  onToken: (chunk: string) => void,
  signal?: AbortSignal,
  onStart?: (turnId: string, retrievalStatus?: "keyword_fallback" | "unavailable") => void,
  onRetry?: (attempt: number, maxAttempts: number) => void,
): Promise<ConversationDetail> {
  let response: Response;
  try {
    response = await fetch(path, {
      method: "POST",
      headers: {
        Accept: "text/event-stream",
        "Content-Type": "application/json",
      },
      body: body === null ? undefined : JSON.stringify(body),
      signal,
    });
  } catch (error) {
    if (isAbortError(error)) throw error;
    throw new ApiError(0, "无法连接后端，请确认服务已启动");
  }
  if (!response.ok || !response.body) {
    const raw = await response.text();
    let message = "回复失败";
    try {
      message = (JSON.parse(raw) as { message?: string }).message || message;
    } catch {
      /* 流式失败时不一定是 JSON */
    }
    throw new ApiError(response.status, message);
  }

  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let buffer = "";
  let doneDetail: ConversationDetail | null = null;
  while (true) {
    const chunk = await reader.read();
    if (chunk.done) break;
    buffer += decoder.decode(chunk.value, { stream: true });
    const parts = buffer.split("\n\n");
    buffer = parts.pop() ?? "";
    for (const part of parts) {
      const parsed = parseSse(part);
      if (!parsed.data) continue;
      if (parsed.event === "start") {
        // 首个事件：本轮生成的续播钥匙，断线后凭它和已收 chunk 数续播
        const payload = JSON.parse(parsed.data) as { turnId?: string; retrievalStatus?: "keyword_fallback" | "unavailable" };
        if (payload.turnId && onStart) onStart(payload.turnId, payload.retrievalStatus);
      } else if (parsed.event === "retry") {
        const payload = JSON.parse(parsed.data) as { attempt: number; maxAttempts: number };
        onRetry?.(payload.attempt, payload.maxAttempts);
      } else if (parsed.event === "token") {
        const payload = JSON.parse(parsed.data) as { text?: string };
        if (payload.text) onToken(payload.text);
      } else if (parsed.event === "done") {
        doneDetail = JSON.parse(parsed.data) as ConversationDetail;
      } else if (parsed.event === "error") {
        const payload = JSON.parse(parsed.data) as { message?: string };
        throw new ApiError(500, payload.message || "回复失败");
      }
    }
  }
  if (!doneDetail) throw new ApiError(500, "回复中断了，可以再发一次");
  return doneDetail;
}

function parseSse(block: string): { event: string; data: string } {
  let event = "message";
  const data: string[] = [];
  for (const line of block.split("\n")) {
    if (line.startsWith("event:")) event = line.slice(6).trim();
    else if (line.startsWith("data:")) data.push(line.slice(5).trim());
  }
  return { event, data: data.join("\n") };
}

export function sendConversationMessage(id: number | string, text: string): Promise<ConversationDetail> {
  return request<ConversationDetail>(`/api/conversations/${id}/messages`, {
    method: "POST",
    body: JSON.stringify({ text }),
  });
}

export function draftConversation(id: number | string, amend = false): Promise<ConversationDetail> {
  return request<ConversationDetail>(`/api/conversations/${id}/draft?amend=${amend}`, { method: "POST" });
}

/** 对话分支：从某条历史消息分叉出新对话（该消息及之前的内容被复制，原对话不动） */
export function forkConversation(id: number | string, messageId: number): Promise<ConversationDetail> {
  return request<ConversationDetail>(`/api/conversations/${id}/messages/${messageId}/fork`, {
    method: "POST",
  });
}

export function generateWeeklyReview(): Promise<number> {
  return request<number>("/api/conversations/review/weekly", { method: "POST" });
}

export function commitConversation(
  id: number | string,
  payload: {
    title?: string;
    date?: string;
    summary?: string;
    content?: string;
    domain?: string;
    tags?: string[];
    problem?: string;
    cause?: string;
    solution?: string;
    lesson?: string;
    diaryOnly?: boolean;
    acceptSuggestedLesson?: boolean;
    knowledgeIds?: number[];
    experienceIds?: number[];
    relatedDiaryIds?: number[];
    /** 草稿页「知识提炼」确认后的新知识列表：显式提供时后端全量替换（不再回落对话内候选） */
    knowledgeDrafts?: ConversationSupplement[];
  },
): Promise<CommitResult> {
  return request<CommitResult>(`/api/conversations/${id}/commit`, {
    method: "POST",
    body: JSON.stringify(payload),
  });
}

/** 保存草稿修改：载荷与 commit 相同，但只写回草稿本身，不生成日记/知识 */
export function updateConversationDraft(
  id: number | string,
  payload: {
    title?: string;
    date?: string;
    summary?: string;
    content?: string;
    domain?: string;
    tags?: string[];
    problem?: string;
    cause?: string;
    solution?: string;
    lesson?: string;
    diaryOnly?: boolean;
    acceptSuggestedLesson?: boolean;
    knowledgeIds?: number[];
    experienceIds?: number[];
    relatedDiaryIds?: number[];
    knowledgeDrafts?: ConversationSupplement[];
  },
): Promise<ConversationDetail> {
  return request<ConversationDetail>(`/api/conversations/${id}/draft`, {
    method: "PUT",
    body: JSON.stringify(payload),
  });
}

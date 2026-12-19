import { defineStore } from "pinia";
import {
  commitConversation,
  createConversation,
  deleteConversation,
  discardConversationDraft,
  draftConversation,
  editConversationMessage,
  fetchConversationMessages,
  forkConversation,
  getConversation,
  listConversations,
  isAbortError,
  pinConversation,
  updateConversationDraft,
  regenerateConversation,
  renameConversation,
  resumeConversationStream,
  stopConversationTurn,
  streamConversationMessage,
  streamConversationTitle,
  type CommitResult,
  type ConversationDetail,
  type ConversationListItem,
  type ConversationMessage,
  type ConversationSupplement,
} from "@/api/conversation";

/** 后端还没生成出标题时的占位，与 ConversationTitleService.PLACEHOLDER 保持一致 */
const NEW_TITLE = "新对话";

/** 首屏与向上翻历史时每批取多少条消息 */
const PAGE_SIZE = 50;

interface ConversationState {
  sessions: ConversationListItem[];
  current: ConversationDetail | null;
  /** 当前这条对话是否正在输出。多条对话可同时输出，所以按会话 id 管理 */
  sending: boolean;
  /** 每个会话各自的流式控制器：在 A 里等回复的同时可以去首页开 B */
  controllers: Record<number, AbortController>;
  /** 每个会话当前一轮的 turnId（首个 start 事件下发），停止与断线续播的钥匙 */
  turnIds: Record<number, string>;
  retryProgress: Record<number, { attempt: number; total: number }>;
  /** 消息是否还有更早的一页没加载（游标分页） */
  hasMore: boolean;
  /** 是否正在向上翻页取更早的消息 */
  loadingOlder: boolean;
  /** 打开会话的累加序号：连续切换时只让最后一次 open 的结果生效 */
  openSeq: number;
}

export const useConversationStore = defineStore("conversation", {
  state: (): ConversationState => ({
    sessions: [],
    current: null,
    sending: false,
    controllers: {},
    turnIds: {},
    retryProgress: {},
    hasMore: false,
    loadingOlder: false,
    openSeq: 0,
  }),

  actions: {
    async refresh() {
      this.sessions = await listConversations();
    },

    /** 首屏只要元信息 + 最新一页消息，超长会话不再一次扛全部历史 */
    async open(id: number | string) {
      // 并发打开守卫：快速连续点击多个对话时，多个 open 同时在飞，
      // 若不做序号校验，「最后完成」而不是「最后点击」的响应会覆盖 current，
      // 界面标题/内容与路由指向的对话对不上（货不对板）；
      // 断流恢复 recoverFromStreamFailure 的迟到重拉走同一个入口，同样被拦住。
      const seq = ++this.openSeq;
      const [detail, page] = await Promise.all([
        getConversation(id, false),
        fetchConversationMessages(id, undefined, PAGE_SIZE),
      ]);
      if (seq !== this.openSeq) return;
      // records 是倒序（最新在前），展示要按时间正序
      this.current = { ...detail, messages: [...page.records].reverse() };
      this.hasMore = page.hasMore;
      this.loadingOlder = false;
      this.syncSending();
    },

    /**
     * 流式意外中断后的静默恢复：后端在断流时已把已生成的半截回复落库
     * （payload ready=false），重新拉取当前对话让界面回到数据库事实，
     * 用户不必手动刷新。只在失败方就是当前展示的对话时才生效；
     * 恢复失败则维持气泡现状，错误继续向上抛给 toast。
     */
    async recoverFromStreamFailure(id: number) {
      if (this.current?.id !== id) return;
      try {
        await this.open(id);
      } catch {
        /* 恢复失败维持现状 */
      }
    },

    /** 向上翻历史：游标 = 当前已加载里最早那条的 id。调用量由视图的滚动位置触发 */
    async loadOlder() {
      const current = this.current;
      if (!current || !this.hasMore || this.loadingOlder || !current.messages.length) return;
      this.loadingOlder = true;
      try {
        const oldestId = current.messages[0].id;
        const page = await fetchConversationMessages(current.id, oldestId, PAGE_SIZE);
        if (this.current?.id === current.id) {
          current.messages = [...page.records].reverse().concat(current.messages);
          this.hasMore = page.hasMore;
        }
      } finally {
        this.loadingOlder = false;
      }
    },

    /**
     * 用一份带全部消息的 detail 替换当前会话（发送 / 选择 / 整理后的刷新）。
     * 消息既然已经全量到手，分页游标随之失效。
     */
    applyDetail(detail: ConversationDetail) {
      if (this.current?.id === detail.id) {
        this.current = detail;
        this.hasMore = false;
        this.loadingOlder = false;
      }
    },

    /** 把 sending 对齐到「当前会话有没有在跑」——切换会话后 UI 才不会卡在停止按钮上 */
    syncSending() {
      const id = this.current?.id;
      this.sending = id != null && Boolean(this.controllers[id]);
    },

    async openFromHome(text: string): Promise<number> {
      // 首页开新对话不走 open()：先让所有在途的 open 响应作废，
      // 防止它们在 createConversation 期间或之后迟到覆盖刚建的会话
      this.openSeq++;
      const content = text.trim();
      const created = await createConversation();
      // 标题由后端在首轮结束后异步生成，这里先显示占位，不要拿首句顶上
      const title = created.title || NEW_TITLE;
      const now = new Date().toISOString();
      this.current = {
        ...created,
        title,
        messages: [
          {
            id: -1,
            role: "user",
            kind: "interview",
            text: content,
            createdAt: now,
          },
        ],
      };
      // 新对话只有这一条本地消息，没有更早的历史可翻
      this.hasMore = false;
      this.sessions = [
        { id: created.id, title, status: "active", pinned: false, updatedAt: now },
        ...this.sessions.filter((item) => item.id !== created.id),
      ];
      // 控制器与 sending 交给 streamInto 处理：首页此刻可能还有另一条对话在跑
      this.syncSending();
      return created.id;
    },

    stop() {
      const id = this.current?.id;
      if (id != null) {
        // 先通知后端停止（断连后生成会继续跑，纯 abort 不再终止生成），再断开连接
        const turnId = this.turnIds[id];
        if (turnId) stopConversationTurn(id);
        this.controllers[id]?.abort();
        return;
      }
      Object.values(this.controllers).forEach((controller) => controller.abort());
    },

    /**
     * 投递首条消息。不再用全局锁：不同会话可以同时投递，
     * 同一个会话的重复投递由 streamInto 里的 controllers[id] 兜住。
     */
    async deliver(id: number, text: string, diaryIds?: number[]) {
      await this.streamInto(id, text, false, diaryIds);
    },

    async send(text: string, diaryIds?: number[], diaryTitles?: string[]) {
      const content = text.trim();
      if (!content || this.sending) return;
      // 双对话 bug 根治：发送永不静默新建对话。
      // 首页首条消息由视图层 submitHome / onMounted 的 opening 流程走 openFromHome
      // （创建后立即导航，URL 与消息载体始终一致）；这里只在已打开的对话内就地发送。
      if (!this.current) return;
      await this.streamInto(this.current.id, content, true, diaryIds, diaryTitles);
    },

    async streamInto(id: number, text: string, showUser: boolean, diaryIds?: number[], diaryTitles?: string[]) {
      // 每个会话独立控制器：A 正在输出时去首页开 B，两边的停止按钮互不干扰
      if (this.controllers[id]) return;
      const controller = new AbortController();
      this.controllers[id] = controller;
      this.syncSending();
      const now = new Date().toISOString();
      if (this.current?.id === id) {
        if (showUser) {
          this.current.messages.push({
            id: -1,
            role: "user",
            kind: "interview",
            text,
            payload: diaryIds?.length ? {
              refs: diaryIds.map((diaryId, index) => ({ type: "diary", id: diaryId, title: diaryTitles?.[index] ?? "日记" })),
            } : undefined,
            createdAt: now,
          });
        }
        this.current.messages.push({
          id: -2,
          role: "assistant",
          kind: "interview",
          text: "",
          createdAt: now,
        });
      }
      const live = this.current?.id === id ? this.current.messages[this.current.messages.length - 1] : null;
      // 续播凭据：turnId 由首个 start 事件下发，offset = 已收到的 chunk 数
      let turnId: string | null = null;
      let received = 0;
      try {
        const detail = await streamConversationMessage(
          id,
          text,
          (chunk) => {
            if (live) live.text += chunk;
            received += 1;
          },
          controller.signal,
          (tid, retrievalStatus) => {
            if (live && retrievalStatus) live.payload = { ...live.payload, retrievalStatus };
            turnId = tid;
            this.turnIds[id] = tid;
          },
          (attempt, maxAttempts) => {
            this.retryProgress[id] = { attempt, total: maxAttempts };
          },
          diaryIds,
        );
        this.applyDetail(detail);
        await this.refresh();
        // 标题由后端在本轮结束后异步生成，生成完通过 SSE 推过来，不再轮询
        void this.watchTitle(id);
      } catch (error) {
        if (isAbortError(error)) {
          // 主动停止：撤掉空的占位气泡，已收到的半截文本保留在气泡里
          if (live && !live.text?.trim() && this.current) {
            const index = this.current.messages.indexOf(live);
            if (index >= 0) this.current.messages.splice(index, 1);
          }
          return;
        }
        // 意外断流：优先 Redis 续播（生成还在后端跑），拿不到 turnId 或续播失败
        // 才退回重拉数据库（半截内容已由后端在断流收尾时落库）
        const recovered = turnId
          ? await this.resumeTurnStreamWithRetry(id, turnId, received, live)
          : null;
        if (recovered) {
          this.applyDetail(recovered);
          await this.refresh();
          void this.watchTitle(id);
          return;
        }
        await this.recoverFromStreamFailure(id);
        throw error;
      } finally {
        delete this.controllers[id];
        delete this.turnIds[id];
        delete this.retryProgress[id];
        this.syncSending();
      }
    },

    /**
     * 断线续播：凭 turnId 与已收 chunk 数，从后端 Redis 缓冲补发剩余增量，
     * 继续写进同一个气泡。成功返回最终详情；turn 已结束/过期/连接失败返回 null。
     */
    async resumeTurnStream(
      id: number,
      turnId: string,
      offset: number,
      live: ConversationMessage | null,
    ): Promise<ConversationDetail | null> {
      const controller = new AbortController();
      this.controllers[id] = controller;
      this.syncSending();
      try {
        return await resumeConversationStream(
          id,
          turnId,
          offset,
          (chunk) => {
            if (live) live.text += chunk;
          },
          controller.signal,
        );
      } catch {
        return null;
      } finally {
        delete this.controllers[id];
        this.syncSending();
      }
    },

    /**
     * 断线续播（带离线重试）：网络闪断时，原始流的失败和首次续播尝试通常都
     * 落在断网窗口里，直接放弃会错过后端还在跑的生成。这里在浏览器仍处于
     * 离线状态时每 2 秒重试一次（最多 3 次）；一旦在线还失败，说明轮已结束
     * 或接口异常，立即交回调用方的重拉兜底。
     */
    async resumeTurnStreamWithRetry(
      id: number,
      turnId: string,
      offset: number,
      live: ConversationMessage | null,
    ): Promise<ConversationDetail | null> {
      for (let attempt = 0; attempt < 3; attempt++) {
        if (attempt > 0) {
          await new Promise((resolve) => setTimeout(resolve, 2000));
        }
        const recovered = await this.resumeTurnStream(id, turnId, offset, live);
        if (recovered) return recovered;
        if (navigator.onLine) break;
      }
      return null;
    },

    async draft(amend = false) {
      if (!this.current) return null;
      const id = this.current.id;
      const detail = await draftConversation(id, amend);
      if (this.current?.id === id) this.applyDetail(detail);
      await this.refresh();
      return detail;
    },

    async discardDraft(id: number | string) {
      const detail = await discardConversationDraft(id);
      if (String(this.current?.id) === String(id)) this.applyDetail(detail);
    },

    /** 保存草稿页的手动修改：只写回草稿本身（仍留在草稿中心），不生成任何资产 */
    async updateDraft(payload: {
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
    }) {
      if (!this.current) {
        throw new Error("没有正在进行的对话");
      }
      this.applyDetail(await updateConversationDraft(this.current.id, payload));
      await this.refresh();
    },

    async commit(payload: {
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
    }): Promise<CommitResult> {
      if (!this.current) {
        throw new Error("没有正在进行的对话");
      }
      const result = await commitConversation(this.current.id, payload);
      // 提交只改状态和草稿，不动消息：元信息按需刷新，已加载的消息页保留
      const detail = await getConversation(this.current.id, false);
      if (this.current.id === detail.id) {
        this.current = { ...detail, messages: this.current.messages };
      }
      await this.refresh();
      return result;
    },

    async remove(id: number) {
      await deleteConversation(id);
      if (this.current?.id === id) this.current = null;
      await this.refresh();
    },

    async rename(id: number, title: string) {
      await renameConversation(id, title);
      await this.refresh();
      if (this.current?.id === id) this.current.title = title;
    },

    async togglePin(id: number, pinned: boolean) {
      await pinConversation(id, pinned);
      await this.refresh();
    },

    /**
     * 对话分支：从某条历史消息分叉出新对话。
     * 后端复制该消息及之前的内容，原对话不动；返回新对话 id 供跳转。
     * 这里不直接切换 current——跳转交给路由（/c/:id 会走 open），避免消息区闪两次。
     */
    async fork(id: number, messageId: number): Promise<number> {
      const detail = await forkConversation(id, messageId);
      await this.refresh();
      return detail.id;
    },

    /** 重新生成某条助手回复：本地先删掉它之后的消息并清空气泡，视觉上就是「从这里重新想一遍」 */
    async regenerate(id: number, messageId: number) {
      if (this.controllers[id]) return;
      const controller = new AbortController();
      this.controllers[id] = controller;
      this.syncSending();
      const live = this.current?.messages.find((item) => item.id === messageId) ?? null;
      if (live) live.text = "";
      // 与后端语义一致：以这条回复为截断点，它之后的对话立即从界面上消除
      if (live && this.current?.id === id) {
        const index = this.current.messages.indexOf(live);
        if (index >= 0) this.current.messages.splice(index + 1);
      }
      let turnId: string | null = null;
      let received = 0;
      try {
        const detail = await regenerateConversation(
          id,
          messageId,
          (chunk) => {
            if (live) live.text += chunk;
            received += 1;
          },
          controller.signal,
          (tid, retrievalStatus) => {
            if (live && retrievalStatus) live.payload = { ...live.payload, retrievalStatus };
            turnId = tid;
            this.turnIds[id] = tid;
          },
          (attempt, maxAttempts) => {
            this.retryProgress[id] = { attempt, total: maxAttempts };
          },
        );
        this.applyDetail(detail);
        await this.refresh();
      } catch (error) {
        if (isAbortError(error)) {
          if (live && !live.text?.trim() && this.current) {
            const index = this.current.messages.indexOf(live);
            if (index >= 0) this.current.messages.splice(index, 1);
          }
          return;
        }
        const recovered = turnId
          ? await this.resumeTurnStreamWithRetry(id, turnId, received, live)
          : null;
        if (recovered) {
          this.applyDetail(recovered);
          await this.refresh();
          return;
        }
        await this.recoverFromStreamFailure(id);
        throw error;
      } finally {
        delete this.controllers[id];
        delete this.turnIds[id];
        delete this.retryProgress[id];
        this.syncSending();
      }
    },

    /** 改用户消息后重发：本地先截断该条之后的内容，再流式补回新的回复 */
    async editAndResend(id: number, messageId: number, text: string) {
      if (this.controllers[id]) return;
      const controller = new AbortController();
      this.controllers[id] = controller;
      this.syncSending();
      const now = new Date().toISOString();
      let live: ConversationMessage | null = null;
      let turnId: string | null = null;
      let received = 0;
      if (this.current?.id === id) {
        const index = this.current.messages.findIndex((item) => item.id === messageId);
        if (index >= 0) {
          this.current.messages[index].text = text;
          this.current.messages.splice(index + 1);
          this.current.messages.push({
            id: -2,
            role: "assistant",
            kind: "interview",
            text: "",
            createdAt: now,
          });
          live = this.current.messages[this.current.messages.length - 1];
        }
      }
      try {
        const detail = await editConversationMessage(
          id,
          messageId,
          text,
          (chunk) => {
            if (live) live.text += chunk;
            received += 1;
          },
          controller.signal,
          (tid, retrievalStatus) => {
            if (live && retrievalStatus) live.payload = { ...live.payload, retrievalStatus };
            turnId = tid;
            this.turnIds[id] = tid;
          },
          (attempt, maxAttempts) => {
            this.retryProgress[id] = { attempt, total: maxAttempts };
          },
        );
        this.applyDetail(detail);
        await this.refresh();
      } catch (error) {
        if (isAbortError(error)) {
          if (live && !live.text?.trim() && this.current) {
            const index = this.current.messages.indexOf(live);
            if (index >= 0) this.current.messages.splice(index, 1);
          }
          return;
        }
        const recovered = turnId
          ? await this.resumeTurnStreamWithRetry(id, turnId, received, live)
          : null;
        if (recovered) {
          this.applyDetail(recovered);
          await this.refresh();
          return;
        }
        await this.recoverFromStreamFailure(id);
        throw error;
      } finally {
        delete this.controllers[id];
        delete this.turnIds[id];
        delete this.retryProgress[id];
        this.syncSending();
      }
    },

    /**
     * 等后端推送标题。
     * 标题在回复结束后还要再跑一次模型（本地 4–12 秒），所以这里挂一条 SSE 等它，
     * 收到就更新侧栏与顶栏。超时或断线静默放弃——下次对话还会再试。
     */
    async watchTitle(id: number) {
      try {
        const title = await streamConversationTitle(id);
        if (!title) return;
        // 先就地改，界面立刻更新；再拉一次列表以服务端为准。
        // 只改本地对象不够稳：sessions 随时可能被别的 refresh 换掉，换掉后这一项又退回占位符。
        if (this.current?.id === id) this.current.title = title;
        const session = this.sessions.find((item) => item.id === id);
        if (session) session.title = title;
        await this.refresh();
      } catch {
        // 标题是锦上添花，失败不打扰用户
      }
    },
  },
});

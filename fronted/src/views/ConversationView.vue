<template>
  <div
    v-if="isThread"
    ref="dockRef"
    class="fade-in interview-page thread-dock"
    :class="{ 'has-refs': drawerOpen }"
  >
    <div class="interview-main">
      <!-- 分支提示条：这条对话是从别的对话分叉出来的，可跳回来源 -->
      <div v-if="store.current?.branchParentId" class="branch-banner">
        <span class="faint">分支自「{{ store.current.branchParentTitle || "原对话" }}」</span>
        <button type="button" class="link-btn sm" @click="goBranchParent">查看原对话</button>
      </div>
      <!-- 滚动区与右侧刻度轨道同属一个定位容器，刻度才不会跟着内容滚动 -->
      <div class="chat-wrap">
        <div ref="scrollRef" class="chat-scroll" @scroll="updateScrollState">
        <!-- 向上翻历史：滚动到顶自动取更早的一页 -->
        <div v-if="store.loadingOlder || store.hasMore" class="history-hint">
          <template v-if="store.loadingOlder">正在载入更早的消息…</template>
          <button v-else type="button" class="link-btn sm" @click="loadOlder">载入更早的消息</button>
        </div>
        <DiaryFollowUpCard v-if="unloadedFollowUp" :item="unloadedFollowUp" @saved="putFollowUp" />
        <template v-for="message in threadEntries" :key="message.id">
          <ChatMessage v-if="'draftPreview' in message" :message="message">
            <template #body>
              <div v-if="message.draftPreview" class="draft-bubble">
                <span class="faint small">{{ message.saved ? "已保存的日记" : "草稿预览" }}</span>
                <b>{{ message.draftPreview.title || "整理草稿" }}</b>
                <p v-if="message.draftPreview.summary || message.draftPreview.content" class="choice-summary">
                  {{ message.draftPreview.summary || message.draftPreview.content }}
                </p>
                <RouterLink v-if="message.to" class="btn sm primary" :to="message.to">
                  {{ message.saved ? "打开日记" : "打开草稿" }}
                </RouterLink>
              </div>
              <div v-else class="draft-bubble">
                <span class="faint small">该草稿已被删除</span>
              </div>
            </template>
          </ChatMessage>
          <div v-else-if="editingId === message.id" class="edit-box">
            <textarea
              v-model="editingText"
              rows="2"
              @keydown.esc="cancelEdit"
              @keydown.enter.exact.prevent="submitEdit(message)"
            />
            <div class="edit-box-actions">
              <button type="button" class="btn sm" @click="cancelEdit">取消</button>
              <button
                type="button"
                class="btn sm primary"
                :disabled="!editingText.trim() || store.sending"
                @click="submitEdit(message)"
              >
                发送
              </button>
            </div>
          </div>

          <ChatMessage
            v-else
            :message="message"
            :show-who="Boolean(message.payload?.supplement)"
            :who-label="message.payload?.supplement ? '模型补充' : 'MemoAgent'"
            :typing="message.role === 'ai' && store.sending && !message.text?.trim()"
            :retry-progress="store.current && message.id === messages[messages.length - 1]?.id
              ? store.retryProgress[store.current.id] : undefined"
            @stop="store.stop()"
            @copy="copyMessage(message)"
            @fork="forkFrom(message)"
            @edit="startEdit(message)"
            @regenerate="regenerate(message)"
          >
            <template #above>
              <div v-if="message.payload?.retrievalStatus" class="ref-pill" role="status">
                {{ message.payload.retrievalStatus === "keyword_fallback"
                  ? "向量检索不可用，已切换到关键词检索"
                  : "检索暂不可用，本轮未获取旧记录候选" }}
                <RouterLink class="link-btn sm" to="/settings">连接设置</RouterLink>
              </div>
              <div v-if="message.role === 'user' && message.refs.length" class="user-reference-chips">
                <RouterLink v-for="item in message.refs" :key="item.type + ':' + item.id" class="ref-pill"
                  :to="`/diaries/${item.id}`" @click="rememberComposer">
                  <SvgIcon name="diary" /> {{ item.title }}
                </RouterLink>
              </div>
              <button
                v-else-if="message.refs.length"
                type="button"
                class="ref-pill"
                :class="{ 'is-on': refSourceId === message.id }"
                :aria-label="`查看 ${message.refs.length} 条引用`"
                @click="openRefDrawer(message.id, message.refs)"
              >
                <SvgIcon class="ref-pill-ico" name="search" />
                {{ message.role === "user" ? "已引用" : "搜索到" }} {{ message.refs.length }} 条{{ message.role === "user" ? "日记" : "相关引用" }}
              </button>
            </template>

            <!-- 知识确认已移到整理草稿页「知识关联」区：对话流里的补充与关联只作内容展示，不再要求点同意 -->
          </ChatMessage>
          <template v-if="typeof message.id === 'number'">
            <DiaryFollowUpCard v-for="followUp in followUpsByMessage.get(message.id) ?? []"
              :key="followUp.id" :item="followUp" @saved="putFollowUp" />
          </template>
        </template>
        </div>

        <!-- 刻度导航：附着在滚动区右缘，悬停鱼眼展开 + 预览 + 点击跳转 -->
        <MessageRail
          v-if="!drawerOpen"
          :items="navItems"
          :active-id="activeNavId"
          @jump="jumpToMessage"
        />
      </div>

      <div class="composer">
        <button
          v-if="showToBottom"
          type="button"
          class="scroll-bottom"
          title="回到底部"
          aria-label="回到底部"
          @click="scrollToBottom"
        >
          <svg viewBox="0 0 16 16" aria-hidden="true">
            <path d="M8 3.4v8.4" />
            <path d="M4.4 8.4 8 12l3.6-3.6" />
          </svg>
        </button>
        <RecordChangeChoice
          v-if="recordChange"
          :key="revisionMessageId"
          :intent="recordChange"
          @cancel="cancelRecordChange"
          @saved="finishRecordChange"
          @preview="rememberRevision"
        />
        <section v-else-if="followUpOffer" class="composer-choice" aria-label="补充原日记">
          <div class="choice-copy">
            <b>要补充到《{{ followUpOffer.title }}》吗？</b>
          </div>
          <div class="choice-actions">
            <button class="btn sm" :disabled="creatingFollowUp" @click="dismissFollowUp">继续聊</button>
            <button class="btn sm primary" :disabled="creatingFollowUp" @click="confirmFollowUp">
              {{ creatingFollowUp ? "生成中…" : "生成补充草稿" }}
            </button>
          </div>
        </section>
        <section v-else-if="canDraft || drafting" class="composer-choice" aria-label="整理记录" aria-live="polite">
            <div class="choice-copy">
              <b>{{ drafting ? "正在整理草稿…" : store.current?.draft ? "要把补充内容整理进草稿吗？" : "要整理这次的内容吗？" }}</b>
              <p v-if="!drafting">{{ store.current?.draft ? "会按最新对话重新生成，可能覆盖草稿中的手动修改。" : "可以继续聊，也可以先看看整理后的内容。" }}</p>
            </div>
            <div class="choice-actions" v-if="!drafting">
              <button type="button" class="btn sm" @click="dismissDraftChoice">继续聊</button>
              <button type="button" class="btn sm primary" @click="organize">{{ store.current?.draft ? "更新草稿" : "生成草稿" }}</button>
            </div>
        </section>
        <div class="dock-composer">
          <DiaryReferencePicker :selected="diaryReferences" @select="diaryReferences.push($event)" @remove="removeDiaryReference" @open-diary="rememberComposer" />
          <textarea
            ref="composerRef"
            v-model="input"
            rows="1"
            placeholder="给 MemoAgent 发送消息"
            :disabled="drafting"
            @keydown.enter.exact.prevent="submitThread"
            @keydown.backspace="removeLastDiaryReference"
            @input="autosize"
          />
          <button
            class="dock-send"
            type="button"
            :disabled="drafting || (!store.sending && !input.trim())"
            :aria-label="store.sending ? '停止' : '发送'"
            @click="store.sending ? store.stop() : submitThread()"
          >
            <span v-if="store.sending" class="dock-stop" />
            <template v-else>↑</template>
          </button>
        </div>
      </div>
    </div>

    <!-- 右侧面板：引用抽屉，与对话并排，开着也能继续聊 -->
    <aside v-if="drawerOpen" class="ref-panel" aria-label="引用">
      <header class="ref-panel-head">
        <span class="ref-head-group">
          <b>搜索结果</b>
        </span>
        <button type="button" class="ref-close" aria-label="关闭" @click="closeRefDrawer">✕</button>
      </header>
      <div class="ref-panel-body">
        <button
          v-for="item in refDrawer"
          :key="`${item.type}-${item.id}`"
          type="button"
          class="ref-card"
          @click="openRef(item)"
        >
          <div class="ref-card-head">
            <span class="ref-kind">{{ refLabel(item.type) }}</span>
            <b class="ref-title">{{ item.title }}</b>
          </div>
          <p v-if="refText(item)" class="ref-excerpt">{{ refText(item) }}</p>
        </button>
      </div>
    </aside>
  </div>

  <div v-else class="fade-in">
    <section class="hero">
      <h1>今天，<em>发生了什么？</em></h1>
      <p>和 AI 聊聊就好。讲一件事，或问问过去的记录，再整理成日记、经验和知识。</p>
      <RecordChangeChoice v-if="recordChange" :intent="recordChange" @cancel="cancelRecordChange" @saved="finishRecordChange" />
      <div class="dock-composer">
        <DiaryReferencePicker below :selected="diaryReferences" @select="diaryReferences.push($event)" @remove="removeDiaryReference" @open-diary="rememberComposer" />
        <textarea
          ref="composerRef"
          v-model="input"
          rows="1"
          placeholder="给 MemoAgent 发送消息"
          @keydown.enter.exact.prevent="submitHome"
          @keydown.backspace="removeLastDiaryReference"
          @input="autosize"
        />
        <button
          class="dock-send"
          type="button"
          :disabled="!input.trim() || starting"
          title="发送"
          aria-label="发送"
          @click="submitHome()"
        >
          ↑
        </button>
      </div>
    </section>
  </div>
</template>

<script lang="ts">
const composerOnReturn = new Map<string, { text: string; references: { id: string; title: string }[] }>();
</script>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { errorMessage } from "@/api/http";
import { isAbortError } from "@/api/conversation";
import type { ConversationMessage, ConversationRef } from "@/api/conversation";

import RecordChangeChoice from "@/components/chat/RecordChangeChoice.vue";
import { detectRecordChange, type RecordChangeIntent } from "@/api/recordChange";
import { getDiary } from "@/api/diary";
import ChatMessage from "@/components/chat/ChatMessage.vue";
import DiaryReferencePicker from "@/components/chat/DiaryReferencePicker.vue";
import DiaryFollowUpCard from "@/components/chat/DiaryFollowUpCard.vue";
import { createDiaryFollowUp, listDiaryFollowUps, type DiaryFollowUp } from "@/api/diaryFollowUp";
import MessageRail from "@/components/chat/MessageRail.vue";
import SvgIcon from "@/components/base/SvgIcon.vue";
import { useConversationStore } from "@/stores/conversation";
import { useLibraryStore } from "@/stores/library";
import { useUiStore } from "@/stores/ui";

const route = useRoute();
const router = useRouter();
const store = useConversationStore();
const library = useLibraryStore();
const ui = useUiStore();
const input = ref("");
const diaryReferences = ref<{ id: string; title: string }[]>([]);
const returningComposer = composerOnReturn.get(route.fullPath);
if (returningComposer) {
  input.value = returningComposer.text;
  diaryReferences.value = returningComposer.references;
  composerOnReturn.delete(route.fullPath);
}

function rememberComposer() {
  composerOnReturn.set(route.fullPath, { text: input.value, references: [...diaryReferences.value] });
}
function removeDiaryReference(id: string) {
  diaryReferences.value = diaryReferences.value.filter(item => item.id !== id);
}

function removeLastDiaryReference(event: KeyboardEvent) {
  if (event.isComposing || !diaryReferences.value.length) return;
  const field = event.currentTarget;
  if (!(field instanceof HTMLTextAreaElement) || field.selectionStart !== 0 || field.selectionEnd !== 0) return;
  event.preventDefault();
  diaryReferences.value.pop();
}
/** 首页创建对话的防连点锁，和「当前会话是否在输出」无关 */
const starting = ref(false);
const composerRef = ref<HTMLTextAreaElement | null>(null);
const drafting = ref(false);
const dismissedDraftChoices = new Set<string>();
const recordChange = ref<RecordChangeIntent | null>(null);
const revisionMessageId = ref(0);
const workingRevision = ref<{ diaryId: number; fields: Record<string, string> } | null>(null);
const savedDiaryPreview = ref<{ id: string; title: string; content: string; summary: string } | null>(null);
const followUps = ref<DiaryFollowUp[]>([]);
const creatingFollowUp = ref(false);
const dismissedFollowUps = ref(new Set<number>());
const scrollRef = ref<HTMLElement | null>(null);

/** 往上翻了就浮出「回到底部」按钮，回到底部自动收起 */
const showToBottom = ref(false);

/** 问题定位：把用户的每句提问排成右侧一列，点一下就跳过去 */
const navItems = computed(() =>
  (store.current?.messages ?? [])
    .filter((message) => message.role === "user" && message.text?.trim())
    .map((message) => ({ id: message.id, text: message.text.trim() })),
);
const activeNavId = ref<number | null>(null);

function updateScrollState() {
  const el = scrollRef.value;
  if (!el) return;
  showToBottom.value = el.scrollHeight - el.scrollTop - el.clientHeight > 120;
  updateActiveNav();
  // 接近顶部时补载更早的一页（分页守卫在 store 里，重复触发不会重复请求）
  if (el.scrollTop < 80) void loadOlder();
}

/** 顶部插入内容后把视口钉回原来看的那条消息，不让滚动位置跳变 */
async function loadOlder() {
  const el = scrollRef.value;
  if (!el || store.loadingOlder || !store.hasMore) return;
  const prevHeight = el.scrollHeight;
  const prevTop = el.scrollTop;
  try {
    await store.loadOlder();
    await nextTick();
    if (scrollRef.value === el) {
      el.scrollTop = el.scrollHeight - prevHeight + prevTop;
      updateScrollState();
    }
  } catch (error) {
    ui.toast(errorMessage(error, "载入历史消息失败"), "error");
  }
}

/** 当前读到哪一条：最后一个顶部已经划到栏顶附近（含）的提问 */
function updateActiveNav() {
  const el = scrollRef.value;
  if (!el || !navItems.value.length) {
    activeNavId.value = null;
    return;
  }
  const top = el.getBoundingClientRect().top;
  let active = navItems.value[0].id;
  for (const item of navItems.value) {
    const node = el.querySelector<HTMLElement>(`[data-msg-id="${item.id}"]`);
    if (node && node.getBoundingClientRect().top - top <= 72) {
      active = item.id;
    }
  }
  activeNavId.value = active;
}

function jumpToMessage(id: number) {
  const el = scrollRef.value;
  const node = el?.querySelector<HTMLElement>(`[data-msg-id="${id}"]`);
  if (!el || !node) return;
  const delta = node.getBoundingClientRect().top - el.getBoundingClientRect().top;
  el.scrollTo({ top: el.scrollTop + delta - 16, behavior: "smooth" });
}

function scrollToBottom() {
  const el = scrollRef.value;
  if (!el) return;
  el.scrollTo({ top: el.scrollHeight, behavior: "smooth" });
  showToBottom.value = false;
}

const isThread = computed(() => route.name === "conversation");

const messages = computed(() =>
  (store.current?.messages ?? [])
    // 空文本的助手消息只在生成进行中保留（正是正在流式填充的那个气泡），其余时刻过滤
    .filter(
      (message) =>
        message.role !== "assistant" || Boolean(message.text?.trim()) || store.sending,
    )
    .map((message) => ({
      ...message,
      role: message.role === "assistant" ? ("ai" as const) : ("user" as const),
      refs: message.payload?.refs ?? [],
    })),
);

const latestMessage = computed(() => store.current?.messages[store.current.messages.length - 1]);
const followUpOffer = computed(() => {
  const latest = latestMessage.value;
  if (store.sending || !latest || dismissedFollowUps.value.has(latest.id)
      || followUps.value.some((item) => item.messageId === latest.id)) return null;
  return latest.payload?.diaryFollowUp;
});
const followUpsByMessage = computed(() => {
  const result = new Map<number, DiaryFollowUp[]>();
  for (const item of followUps.value) {
    if (item.status === "discarded") continue;
    result.set(item.messageId, [...(result.get(item.messageId) ?? []), item]);
  }
  return result;
});
const unloadedFollowUp = computed(() => followUps.value.find((item) =>
  item.status !== "discarded" && String(item.id) === route.query.followUp
  && !messages.value.some((message) => message.id === item.messageId)));

function putFollowUp(item: DiaryFollowUp) {
  if (store.current?.id !== item.conversationId) return;
  followUps.value = [...followUps.value.filter((entry) => entry.id !== item.id), item];
}

function dismissFollowUp() {
  if (latestMessage.value) dismissedFollowUps.value.add(latestMessage.value.id);
}

async function confirmFollowUp() {
  const message = latestMessage.value;
  if (!message || !followUpOffer.value || creatingFollowUp.value) return;
  creatingFollowUp.value = true;
  try {
    putFollowUp(await createDiaryFollowUp(message.id));
    await nextTick();
    if (store.current?.messages.some((item) => item.id === message.id)) scrollToBottom();
  } catch (error) {
    ui.toast(errorMessage(error, "生成补充草稿失败"), "error");
  } finally {
    creatingFollowUp.value = false;
  }
}

watch(() => store.current?.id, async (id, _, onCleanup) => {
  let active = true;
  onCleanup(() => { active = false; });
  followUps.value = [];
  if (id == null) return;
  try {
    const items = await listDiaryFollowUps({ conversationId: String(id) });
    if (active) {
      followUps.value = [...items.filter((item) => !followUps.value.some((entry) => entry.id === item.id)), ...followUps.value];
      if (route.query.followUp) {
        await nextTick();
        document.getElementById(`follow-up-${String(route.query.followUp)}`)?.scrollIntoView({ block: "nearest" });
      }
    }
  } catch (error) {
    if (active && route.query.followUp) ui.toast(errorMessage(error, "补充草稿加载失败"), "error");
  }
}, { immediate: true });

const threadEntries = computed(() => {
  const current = store.current;
  const draft = current?.draft;
  const entries = messages.value.flatMap((message) => message.payload?.draftDeleted
    ? [message, { id: `deleted-draft-${message.id}`, role: "ai" as const, text: "", draftPreview: null, saved: false, to: null }]
    : [message]);
  if (!current || !draft) return entries;
  const saved = current.status === "committed";
  if (saved && !current.committedDiaryId) return entries;
  const anchor = draft.previewAfterMessageId;
  const index = anchor == null
    ? messages.value.reduce((last, message, at) =>
        message.payload?.organizeSuggested || message.payload?.readyBasis === "EXPLICIT" ? at : last, -1)
    : messages.value.findIndex((message) => message.id === anchor);
  // 历史分页尚未加载锚点时，把卡片显示在已加载的消息之前。
  const insertion = index >= 0
    ? entries.indexOf(messages.value[index]) + (messages.value[index].payload?.draftDeleted ? 2 : 1)
    : anchor == null ? entries.length : 0;
  const preview = {
    id: `draft-${current.id}`,
    role: "ai" as const,
    text: "",
    draftPreview: savedDiaryPreview.value?.id === String(current.committedDiaryId)
      ? { ...draft, ...savedDiaryPreview.value } : draft,
    saved,
    to: saved ? `/diaries/${current.committedDiaryId}` : `/diaries/draft/${current.id}`,
  };
  return [...entries.slice(0, insertion), preview, ...entries.slice(insertion)];
});

const draftChoiceKey = computed(() => {
  const current = store.current;
  const latest = current?.messages[current.messages.length - 1];
  return current && latest ? current.id + ":" + latest.id : "";
});
const dismissedChoice = ref("");
const canDraft = computed(() => {
  const current = store.current;
  if (!current || current.status === "committed" || store.sending
    || dismissedChoice.value === draftChoiceKey.value || dismissedDraftChoices.has(draftChoiceKey.value)) return false;
  const latest = current.messages[current.messages.length - 1];
  if (current.draft?.previewAfterMessageId != null && latest?.id === current.draft.previewAfterMessageId) return false;
  return latest?.role === "assistant" && Boolean(latest.payload?.organizeSuggested
    || (latest.payload?.ready && ["EXPLICIT", "CONTEXTUAL"].includes(latest.payload.readyBasis ?? "")));
});

/** 按内容高度调整输入框，到 CSS 的 max-height 就停住，超出部分改为内部滚动 */
function applySize(el: HTMLTextAreaElement) {
  const composer = el.closest(".dock-composer");
  if (!composer) return;
  // 始终以单行布局的可用宽度判断换行，避免展开后因变宽反复收起。
  composer.classList.remove("is-multiline");
  el.style.height = "auto";
  el.style.overflowY = "hidden";
  const style = getComputedStyle(el);
  const singleLineHeight = Number.parseFloat(style.lineHeight)
    + Number.parseFloat(style.paddingTop) + Number.parseFloat(style.paddingBottom);
  composer.classList.toggle("is-multiline", el.scrollHeight > singleLineHeight + 2);
  el.style.height = `${el.scrollHeight}px`;
  el.style.overflowY = el.scrollHeight > el.clientHeight + 1 ? "auto" : "hidden";
}

function autosize(event: Event) {
  const el = event.target as HTMLTextAreaElement | null;
  if (el) applySize(el);
}

function resizeComposer() {
  const el = composerRef.value;
  if (el) applySize(el);
}

watch([composerRef, () => diaryReferences.value.length], resizeComposer, { flush: "post" });

/** 发送后清空并把高度收回单行 */
async function resetComposer() {
  input.value = "";
  await nextTick();
  const el = composerRef.value;
  if (el) applySize(el);
}

function refLabel(type: ConversationRef["type"]) {
  if (type === "diary") return "日记";
  if (type === "experience") return "经验";
  return "知识";
}

/** 经验展示一句话结论，日记和知识展示正文摘要 */
function refText(item: ConversationRef): string {
  const value = item.type === "experience" ? item.summary || item.excerpt : item.excerpt || item.summary;
  return value ?? "";
}

/** 引用面板：与对话并排展示，消息里只留一个「搜索到 N 条」的胶囊 */
const refDrawer = ref<ConversationRef[]>([]);
const refSourceId = ref<number | null>(null);

function openRefDrawer(messageId: number, items: ConversationRef[]) {
  // 再点同一条 = 收起
  if (refSourceId.value === messageId) {
    closeRefDrawer();
    return;
  }
  refSourceId.value = messageId;
  // 复制一份，补全时不会改到原始消息的 payload
  refDrawer.value = items.map((item) => ({ ...item }));
  void fillMissingRefs();
}

function closeRefDrawer() {
  refSourceId.value = null;
  refDrawer.value = [];
}

const drawerOpen = computed(() => refSourceId.value !== null);

/**
 * 历史消息的 refs 只存了 type/id/title（那时的 payload 没有摘要字段），
 * 直接展示会空着。这里按 id 回查一次详情补上正文，旧消息也能看到内容。
 */
async function fillMissingRefs() {
  const pending = refDrawer.value.filter((item) => !item.excerpt && !item.summary);
  if (!pending.length) return;
  await Promise.all(
    pending.map(async (item) => {
      try {
        if (item.type === "diary") {
          const diary = await library.fetchDiary(String(item.id));
          item.excerpt = diary?.content ?? "";
          item.summary = diary?.summary ?? "";
        } else if (item.type === "experience") {
          const experience = await library.fetchExperience(String(item.id));
          item.excerpt = experience?.problem ?? "";
          item.summary = experience?.lesson ?? "";
        } else {
          const knowledge = await library.fetchKnowledgeItem(String(item.id));
          item.excerpt = knowledge?.content ?? "";
          item.summary = knowledge?.summary ?? "";
        }
      } catch {
        // 取不到就保持空，卡片只显示标题，不打断抽屉
      }
    }),
  );
}

function openRef(item: ConversationRef) {
  closeRefDrawer();
  if (item.type === "diary") router.push(`/diaries/${item.id}`);
  else if (item.type === "experience") router.push(`/experiences/${item.id}`);
  else router.push(`/knowledge/${item.id}`);
}

/* ---------- 消息操作：复制 / 分叉 / 重新生成 / 编辑重发 ---------- */

const editingId = ref<number | null>(null);
const editingText = ref("");

async function copyMessage(message: { text: string }) {
  const text = (message.text ?? "").trim();
  if (!text) return;
  try {
    await navigator.clipboard.writeText(text);
    ui.toast("已复制");
  } catch {
    ui.toast("复制失败，请手动选中文本", "error");
  }
}

/**
 * 从某条历史消息分叉出新对话：后端复制该消息及之前的内容，原对话不动。
 * 成功后跳转到新对话（路由变化会触发 store.open 加载新详情）。
 */
async function forkFrom(message: { id: number }) {
  const id = store.current?.id;
  if (!id || store.sending) return;
  try {
    const newId = await store.fork(id, message.id);
    ui.toast("已从这条消息创建分支对话");
    router.push(`/c/${newId}`);
  } catch (error) {
    ui.toast(errorMessage(error, "创建分支失败"), "error");
  }
}

function goBranchParent() {
  const parent = store.current?.branchParentId;
  if (parent) router.push(`/c/${parent}`);
}

async function regenerate(message: { id: number }) {
  const id = store.current?.id;
  if (!id || store.sending) return;
  try {
    await store.regenerate(id, message.id);
  } catch (error) {
    ui.toast(errorMessage(error, "重新生成失败"), "error");
  }
}

function startEdit(message: { id: number; text: string }) {
  editingId.value = message.id;
  editingText.value = message.text;
  void nextTick(() => {
    const box = document.querySelector<HTMLTextAreaElement>(".edit-box textarea");
    box?.focus();
    box?.select();
  });
}

function cancelEdit() {
  editingId.value = null;
  editingText.value = "";
}

async function submitEdit(message: { id: number }) {
  const id = store.current?.id;
  const text = editingText.value.trim();
  if (!id || !text || store.sending) return;
  editingId.value = null;
  editingText.value = "";
  try {
    await store.editAndResend(id, message.id, text);
  } catch (error) {
    ui.toast(errorMessage(error, "重新发送失败"), "error");
  }
}

async function submitHome() {
  const text = input.value.trim();
  const diaryIds = diaryReferences.value.map(item => Number(item.id));
  // 首页不拦截「另一条对话正在输出」：这里只为创建请求本身防连点
  if (!text || starting.value) return;
  if (!diaryIds.length && await offerRecordChange(text)) return;
  starting.value = true;
  await resetComposer();
  let id: number;
  try {
    id = await store.openFromHome(text);
  } catch (error) {
    starting.value = false;
    if (!isAbortError(error)) {
      ui.toast(errorMessage(error, "发送失败"), "error");
    }
    return;
  }
  if (diaryIds.length) {
    const outgoing = store.current?.messages[0];
    if (outgoing?.role === "user") outgoing.payload = {
      refs: diaryReferences.value.map(item => ({ type: "diary", id: Number(item.id), title: item.title })),
    };
  }
  // 创建完成就解锁：首页和对话页是同一个组件，路由切换不会重置状态，
  // 若把锁挂到整段回复结束，回到首页时按钮会一直停在禁用/停止态
  starting.value = false;
  await router.push(`/c/${id}`);
  void store.deliver(id, text, diaryIds).catch((error) => {
    if (!isAbortError(error)) {
      ui.toast(errorMessage(error, "发送失败"), "error");
    }
  });
}

async function submitThread() {
  if (drafting.value) return;
  const text = input.value.trim();
  const diaryIds = diaryReferences.value.map(item => Number(item.id));
  if (!text || store.sending) return;
  if (/^(?:(?:请|帮我)[，,\s]*)?(?:开始|开启|新建|另开|开)(?:一个|一条)?(?:新)?对话[。！!\s]*$/.test(text)) {
    await resetComposer();
    await router.push("/");
    return;
  }
  if (!diaryIds.length && await offerRecordChange(text)) return;
  await resetComposer();
  try {
    await store.send(text, diaryIds, diaryReferences.value.map(item => item.title));
    diaryReferences.value = [];
    const reply = store.current?.messages[store.current.messages.length - 1];
    const proposal = reply?.payload?.diaryRevision;
    if (proposal && reply) {
      revisionMessageId.value = reply.id;
      recordChange.value = {
        operation: "revise", instruction: proposal.evidence, keyword: proposal.title, diaryId: proposal.diaryId,
        workingCopy: workingRevision.value?.diaryId === proposal.diaryId ? workingRevision.value.fields : undefined,
      };
    }
  } catch (error) {
    if (isAbortError(error)) return;
    ui.toast(errorMessage(error, "发送失败"), "error");
  }
}

async function offerRecordChange(text: string) {
  if (store.current?.committedDiaryId || workingRevision.value) return false;
  const intent = detectRecordChange(text);
  if (!intent) return false;
  recordChange.value = intent;
  await resetComposer();
  return true;
}

function cancelRecordChange() {
  const intent = recordChange.value;
  recordChange.value = null;
  if (intent && !input.value.trim()) input.value = intent.instruction;
}

function finishRecordChange(message: string) {
  recordChange.value = null;
  workingRevision.value = null;
  ui.toast(message);
  void refreshSavedDiaryPreview();
}

function rememberRevision(fields: Record<string, string>) {
  const id = recordChange.value?.diaryId;
  if (id) workingRevision.value = { diaryId: id, fields };
}

async function refreshSavedDiaryPreview() {
  const diaryId = store.current?.committedDiaryId;
  if (!diaryId) return;
  try {
    const diary = await getDiary(String(diaryId));
    if (store.current?.committedDiaryId === diaryId) savedDiaryPreview.value = diary;
  } catch {
    // 详情暂不可用时保留原对话中的预览。
  }
}

watch(() => store.current?.committedDiaryId, () => {
  savedDiaryPreview.value = null;
  void refreshSavedDiaryPreview();
}, { immediate: true });

function dismissDraftChoice() {
  if (draftChoiceKey.value) {
    dismissedDraftChoices.add(draftChoiceKey.value);
    dismissedChoice.value = draftChoiceKey.value;
  }
}

async function organize() {
  const current = store.current;
  if (!current || !canDraft.value || store.sending || drafting.value) return;
  drafting.value = true;
  try {
    await store.draft();
  } catch (error) {
    ui.toast(errorMessage(error, "整理失败"), "error");
  } finally {
    drafting.value = false;
  }
}

watch(() => route.fullPath, () => {
  diaryReferences.value = [];
  recordChange.value = null;
  workingRevision.value = null;
});

async function syncRoute() {
  if (route.name !== "conversation") return;
  const id = String(route.params.id ?? "");
  if (!id || String(store.current?.id ?? "") === id) return;
  await store.open(id);
}

watch(
  () => route.fullPath,
  () => {
    void syncRoute().catch((error) => ui.toast(errorMessage(error, "对话加载失败"), "error"));
  },
);

// 切换会话时复位：否则上一条对话里滚上去的状态会让新对话停在顶部
watch(
  () => store.current?.id,
  async () => {
    showToBottom.value = false;
    // 抽屉（引用）是跟着某条消息走的，换对话必须收起
    closeRefDrawer();
    // 换会话必须无条件回到底部。旧实现依赖「消息文本总长度变化」才触发回底，
    // 长度恰好相同或与 showToBottom 竞态时会停在上一个会话的滚动位置，
    // 新会话从中间某段开始显示，看起来内容与标题对不上，滚一下才恢复。
    await nextTick();
    const el = scrollRef.value;
    if (el) {
      el.scrollTop = el.scrollHeight;
      updateScrollState();
    }
  },
);

watch(
  [() => (store.current?.messages ?? []).map((item) => item.text).join("\n").length,
    () => Boolean(store.current?.draft)],
  async () => {
    await nextTick();
    const el = scrollRef.value;
    if (!el) return;
    // 用户正往上翻看历史时不要抢滚动位置，交给「回到底部」按钮
    if (!showToBottom.value) el.scrollTop = el.scrollHeight;
    updateScrollState();
  },
);

onMounted(async () => {
  window.addEventListener("resize", resizeComposer);
  // 移动端视口/键盘适配：iPad、手机 Safari 的 100vh 是「大视口」，浏览器工具栏
  // 会把容器底部（输入框）顶出屏幕；键盘弹出时也不改变布局视口、只缩小
  // visualViewport。把可视高度写进容器上的 --vvh，配合 CSS 三级回退，
  // 输入框始终钉在可视区底部（工具栏收起/展开、键盘弹出/收起都跟随）。
  window.visualViewport?.addEventListener("resize", syncViewportHeight);
  window.visualViewport?.addEventListener("scroll", syncViewportHeight);
  syncViewportHeight();
  try {
    await store.refresh();
    const opening = typeof route.query.opening === "string" ? route.query.opening.trim() : "";
    if (opening) {
      await router.replace({ path: "/" });
      const id = await store.openFromHome(opening);
      await router.push(`/c/${id}`);
      await store.deliver(id, opening);
      return;
    }
    await syncRoute();
  } catch (error) {
    ui.toast(errorMessage(error, "对话加载失败"), "error");
  }
});

onBeforeUnmount(() => {
  window.removeEventListener("resize", resizeComposer);
  window.visualViewport?.removeEventListener("resize", syncViewportHeight);
  window.visualViewport?.removeEventListener("scroll", syncViewportHeight);
});

const dockRef = ref<HTMLElement | null>(null);

/** 可视高度同步：键盘弹出（visualViewport 明显小于窗口）时写 --vvh，收起时移除回到 100dvh */
function syncViewportHeight(): void {
  const vv = window.visualViewport;
  const el = dockRef.value;
  if (!vv || !el) return;
  if (window.innerHeight - vv.height > 120) {
    el.style.setProperty("--vvh", `${vv.height}px`);
  } else {
    el.style.removeProperty("--vvh");
  }
}
</script>

<style scoped>
/* 标题已上移到顶栏（AppTopbar），内容区从顶栏下沿直接开始 */
.thread-dock {
  display: flex;
  flex-direction: column;
  box-sizing: border-box;
  height: calc(100vh - var(--topbar-h));
  /* 100vh 在 iPad/手机 Safari 是「大视口」高度，浏览器工具栏占掉的部分
     会把容器底部的输入框顶出屏幕且页面不可滚——移动端输入框「消失/无法固定」的根源。
     dvh 随工具栏动态伸缩，是移动端对话布局的正确基准；不支持 dvh 的旧浏览器回退到上一行 */
  height: calc(100dvh - var(--topbar-h));
  /* 键盘弹出时 JS 把 visualViewport 高度写进 --vvh，容器缩到键盘上方 */
  height: calc(var(--vvh, 100dvh) - var(--topbar-h));
  margin: calc(var(--main-pad-y) * -1) calc(var(--main-pad-x) * -1) -56px;
  /* 右侧不留内边距：滚动条贴着窗口右边线；消息列自己居中，不受影响 */
  padding: 0 0 12px var(--main-pad-x);
}

.thread-dock .interview-main {
  position: relative;
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.thread-dock .chat-scroll {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  /* 与顶栏留出呼吸空间：首个气泡不贴着分隔线 */
  padding-top: 20px;
  /* 默认 thin 约 8px。全局 * 设了 scrollbar-color，会让 ::-webkit-* 失效，
     这里两个都重置成 auto，让下面的伪元素规则接管宽度 */
  scrollbar-width: auto;
  scrollbar-color: auto;
}

/* 顶部翻历史提示：占一行但不抢眼 */
.history-hint {
  display: flex;
  justify-content: center;
  padding: 4px 0 12px;
}

.history-hint button {
  border: none;
  background: none;
  color: var(--accent, #7f77dd);
  cursor: pointer;
  font-size: 12px;
}

.history-hint button:hover {
  text-decoration: underline;
}

/* 分支提示条：贴在对话区顶部，一行高，不抢正文视觉 */
.branch-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin: 0 0 6px;
  padding: 6px 12px;
  border: 1px solid var(--line, rgba(255, 255, 255, 0.1));
  border-radius: 8px;
  background: var(--surface-2, rgba(255, 255, 255, 0.03));
  font-size: 12px;
}

.branch-banner .link-btn {
  border: none;
  background: none;
  padding: 0;
  color: var(--accent, #7f77dd);
  cursor: pointer;
  font-size: 12px;
  white-space: nowrap;
}

.branch-banner .link-btn:hover {
  text-decoration: underline;
}

.thread-dock .chat-scroll::-webkit-scrollbar {
  width: 4px;
  height: 4px;
}

.thread-dock .chat-scroll::-webkit-scrollbar-track {
  background: transparent;
}

.thread-dock .chat-scroll::-webkit-scrollbar-thumb {
  border-radius: 2px;
  background: var(--line-2);
}

.thread-dock .chat-scroll::-webkit-scrollbar-thumb:hover {
  background: var(--mute);
}

/* 消息列与输入框同宽并居中：长回复不再横跨整屏，读起来更聚焦 */
.thread-dock .chat-scroll > * {
  width: 100%;
  max-width: 720px;
  margin-left: auto;
  margin-right: auto;
}

/* 编辑用户消息：原地展开成输入框，取消 / 发送靠右下 */
.edit-box {
  padding: 10px 12px 8px;
  border: 1px solid var(--line-1);
  border-radius: 12px;
  background: var(--surface);
}

.edit-box textarea {
  width: 100%;
  min-height: 44px;
  max-height: 240px;
  padding: 0;
  border: 0;
  outline: none;
  resize: vertical;
  background: transparent;
  color: var(--ink);
  font: inherit;
  font-size: 14px;
  line-height: 1.7;
}

.edit-box-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 6px;
}

.composer-choice {
  width: min(100%, 720px);
  margin: 0 auto 10px;
  padding: 13px 15px;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px 16px;
  border: 1px solid var(--line-2);
  border-radius: 12px;
  background: var(--surface);
}

.choice-copy { flex: 1 1 260px; min-width: 0; overflow-wrap: anywhere; }
.choice-copy p { margin: 4px 0 0; color: var(--ink-2); font-size: 13px; }
.choice-summary { display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.draft-bubble { display: grid; gap: 6px; min-width: 0; overflow-wrap: anywhere; }
.draft-bubble p { margin: 0; color: var(--ink-2); }
.draft-bubble .btn { justify-self: start; margin-top: 4px; }
.choice-actions { display: flex; flex-wrap: wrap; gap: 8px; margin-inline-start: auto; }

.thread-dock .composer {
  /* 相对定位只为「回到底部」按钮做锚点，按钮浮在输入框上方 */
  position: relative;
  flex: none;
  padding-top: 8px;
  background: linear-gradient(180deg, transparent, var(--paper) 36%);
}

/* 回到底部：贴在输入框上沿，右边缘与消息列对齐 */
.scroll-bottom {
  position: absolute;
  right: max(0px, calc((100% - 720px) / 2));
  bottom: calc(100% + 8px);
  z-index: 3;
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  padding: 0;
  border: 1px solid var(--line-2);
  border-radius: 50%;
  background: var(--surface);
  color: var(--ink-2);
  box-shadow: var(--shadow-sm);
  cursor: pointer;
  transition: background 0.15s, color 0.15s;
}

/* 悬停用实色：--hover 是半透明叠加，会把按钮底透出来，看起来像变透明了 */
.scroll-bottom:hover {
  background: var(--surface-2);
  border-color: var(--line-1);
  color: var(--ink);
}

.scroll-bottom:active {
  background: var(--surface-2);
}

.scroll-bottom svg {
  width: 15px;
  height: 15px;
  fill: none;
  stroke: currentColor;
  stroke-width: 1.6;
  stroke-linecap: round;
  stroke-linejoin: round;
}

/* 滚动区 + 刻度轨道：轨道绝对定位在这个容器里，不随内容滚动 */
.thread-dock .chat-wrap {
  position: relative;
  flex: 1;
  min-height: 0;
  display: flex;
}

.dock-composer {
  position: relative;
  width: min(720px, 100%);
  margin: 0 auto;
  display: flex;
  align-items: flex-end;
  gap: 8px;
  padding: 8px 8px 8px 18px;
  border: 1px solid var(--line-2);
  border-radius: 28px;
  background: var(--surface);
  box-shadow: 0 10px 28px rgba(0, 0, 0, 0.28);
}

.user-reference-chips { display: flex; justify-content: flex-end; flex-wrap: wrap; gap: 6px; max-width: 100%; }
.user-reference-chips .ref-pill { text-decoration: none; overflow-wrap: anywhere; }

.dock-composer textarea {
  flex: 1;
  min-width: 0;
  min-height: 28px;
  max-height: 160px;
  margin: 0;
  padding: 8px 0;
  border: 0;
  background: transparent;
  color: var(--ink);
  font: inherit;
  font-size: 15px;
  line-height: 1.5;
  overflow-y: hidden;
  resize: none;
}

.dock-composer textarea:focus {
  outline: none;
}

.dock-composer.is-multiline {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  grid-template-rows: auto auto;
  gap: 6px 8px;
  padding: 10px 10px 8px 12px;
  border-radius: 22px;
}

.dock-composer.is-multiline textarea {
  grid-area: 1 / 1 / 2 / 3;
  box-sizing: border-box;
  width: 100%;
  max-height: min(248px, 38dvh);
  padding: 4px 6px;
}

.dock-composer.is-multiline .dock-send {
  grid-area: 2 / 2;
}

.dock-send {
  flex: none;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 36px;
  height: 36px;
  border: 0;
  border-radius: 50%;
  background: var(--ink);
  color: var(--accent-ink);
  font-size: 16px;
  line-height: 1;
  cursor: pointer;
}

.dock-send:hover:not(:disabled) {
  background: var(--accent-2);
}

.dock-send:disabled {
  opacity: 0.28;
  cursor: not-allowed;
}

.dock-stop {
  width: 12px;
  height: 12px;
  border-radius: 2px;
  background: currentColor;
}

@media (max-width: 860px) {
  .thread-dock {
    margin-left: -16px;
    margin-right: -16px;
    padding-left: 16px;
    padding-right: 16px;
  }

  /* 窄屏放不下并排：引用面板改为右侧浮层，对话不被压扁 */
  .thread-dock.has-refs {
    display: flex;
    flex-direction: column;
  }

  .ref-panel {
    position: fixed;
    inset: 0 0 0 auto;
    z-index: 120;
    width: min(340px, 92vw);
    border: 0;
    border-left: 1px solid var(--line-2);
    border-radius: 0;
    box-shadow: -12px 0 32px rgba(0, 0, 0, 0.18);
  }
}

/* 引用胶囊：消息里只占一行，清单进抽屉 */
.ref-pill {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  align-self: flex-start;
  margin-bottom: 2px;
  padding: 2px 8px;
  border: 1px solid var(--line-2);
  border-radius: 999px;
  background: transparent;
  color: var(--mute);
  font-size: 11px;
  line-height: 1.6;
  cursor: pointer;
  transition: color 0.15s, border-color 0.15s;
}

.ref-pill:hover {
  color: var(--ink);
  border-color: var(--line-1);
}

/* 当前正在查看的那条消息，胶囊高亮 */
.ref-pill.is-on {
  border-color: var(--line-1);
  background: var(--hover);
  color: var(--ink);
}

.ref-pill-ico {
  width: 11px;
  height: 11px;
  opacity: 0.7;
}

/* 引用面板打开时：对话列收窄到左侧，面板占右侧一列，两者同时可用 */
.thread-dock.has-refs {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 360px;
  grid-template-rows: minmax(0, 1fr);
  column-gap: 16px;
  /* 面板贴住右侧边界，不再留 24px 的正文内边距 */
  padding-right: 0;
}

.thread-dock.has-refs > * {
  min-width: 0;
  min-height: 0;
}

/* 面板打开后对话列会变宽，气泡按阅读宽度收窄，避免一行太长 */
.thread-dock.has-refs :deep(.bubble) {
  max-width: min(760px, 82%);
}

.ref-panel {
  display: flex;
  flex-direction: column;
  min-height: 0;
  border: 1px solid var(--line-2);
  border-radius: 12px;
  background: var(--paper);
  animation: ref-slide 0.18s ease-out;
}

@keyframes ref-slide {
  from {
    transform: translateX(16px);
    opacity: 0.6;
  }
  to {
    transform: none;
    opacity: 1;
  }
}

.ref-panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 16px;
  border-bottom: 1px solid var(--line-2);
  font-size: 13px;
}

.ref-close {
  border: 0;
  background: transparent;
  color: var(--mute);
  font-size: 14px;
  cursor: pointer;
}

.ref-close:hover {
  color: var(--ink);
}

.ref-panel-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 4px 0;
}

/* 列表式：行与行用细分割线，不再用浮动卡片，避免每条都像一块独立面板 */
.ref-card {
  display: block;
  width: 100%;
  padding: 12px 18px;
  border: 0;
  border-bottom: 1px solid var(--line-2);
  background: transparent;
  color: var(--ink);
  text-align: left;
  cursor: pointer;
  transition: background 0.15s;
}

.ref-card:last-child {
  border-bottom: 0;
}

.ref-card:hover {
  background: var(--hover);
}

/* 徽章在上、标题在下，左边缘对齐 */
.ref-card-head {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 6px;
}

.ref-kind {
  flex: 0 0 auto;
  padding: 1px 6px;
  border-radius: 4px;
  background: var(--hover);
  color: var(--mute);
  font-size: 10px;
  line-height: 1.7;
}

/* 引用抽屉头部 */
.ref-head-group {
  display: inline-flex;
  align-items: center;
  gap: 10px;
}

.ref-title {
  max-width: 100%;
  overflow: hidden;
  font-size: 13px;
  font-weight: 500;
  line-height: 1.5;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ref-excerpt {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  margin: 5px 0 0;
  color: var(--mute);
  font-size: 11px;
  line-height: 1.65;
}
</style>

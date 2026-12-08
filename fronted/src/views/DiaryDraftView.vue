<template>
  <div ref="rootEl" class="fade-in draft-page">
    <span class="crumb" @click="goBack">← 返回</span>

    <!-- 页头：内容标题才是主标题，「整理草稿」降级为来源标识 -->
    <header class="draft-head">
      <div class="grow">
        <span class="draft-eyebrow">整理草稿 · AI 整理结果</span>
        <div v-if="draft" class="title-wrap">
          <input
            v-model="draft.title"
            class="draft-title-input"
            placeholder="给这次记录起个标题…"
            aria-label="日记标题"
            @keydown.enter.prevent="commitTitle"
          />
          <span class="title-pencil" aria-hidden="true">✎</span>
        </div>
        <h1 v-else class="h1">整理草稿</h1>
        <p class="draft-status">{{ statusText }}</p>
      </div>
    </header>

    <!-- 来源上下文：一行轻量条，不与正文竞争 -->
    <div v-if="store.current" class="source-line">
      <SvgIcon class="source-ico" name="interview" />
      <span class="small faint">来源对话</span>
      <span class="small source-title">{{ store.current.title || "未命名对话" }}</span>
      <span class="small faint">{{ sourceDate }}</span>
      <button type="button" class="link-btn sm" @click="openSource">查看原始对话 →</button>
    </div>

    <div v-if="draft" class="draft-split">
      <!-- 左列：正文编辑器 + 经验提炼（主要内容占完整编辑宽度） -->
      <div class="draft-main stack">
        <section class="editor-panel">
          <div class="editor-toolbar">
            <b>正文</b>
          </div>
          <!-- 内层编辑画布：完整细边框的书写纸面，外层 Panel 只提供容器层级 -->
          <div class="editor-canvas">
            <textarea
              v-model="draft.content"
              class="editor-textarea autosize"
              :style="{ maxHeight: editorMaxHeight }"
              placeholder="## 背景&#10;&#10;发生了什么…&#10;&#10;## 解决&#10;&#10;…"
            />
          </div>
          <div class="editor-meta row small faint">
            <span>{{ draft.content.length }} 字</span>
            <span>·</span>
            <span>预计 {{ Math.max(1, Math.round(draft.content.length / 220)) }} 分钟读完</span>
          </div>
        </section>

        <!-- 经验提炼：完整宽度的 2×2 结构化编辑区 -->
        <section v-if="draft.incident && autoExtract" class="editor-panel">
          <div class="editor-toolbar">
            <b>经验提炼</b>
            <span class="small faint">
              {{ expOpen ? "保存后提炼为一张经验卡" : `· 已生成 ${expFilledCount} 项` }}
            </span>
            <span class="spacer" />
            <button type="button" class="exp-toggle" @click="expOpen = !expOpen">
              {{ expOpen ? "收起" : "展开" }}
            </button>
          </div>
          <Transition name="fold">
            <div v-show="expOpen" class="exp-grid">
            <div class="exp-field">
              <label><i>01</i>问题</label>
              <textarea
                class="autosize"
                :value="editable(draft.problem)"
                placeholder="当时遇到了什么？"
                @input="draft.problem = fieldValue($event); autoGrow($event)"
              />
            </div>
            <div class="exp-field">
              <label><i>02</i>原因</label>
              <textarea
                class="autosize"
                :value="editable(draft.cause)"
                placeholder="为什么会发生？"
                @input="draft.cause = fieldValue($event); autoGrow($event)"
              />
            </div>
            <div class="exp-field">
              <label><i>03</i>解决方案</label>
              <textarea
                class="autosize"
                :value="editable(draft.solution)"
                placeholder="怎么解决的？"
                @input="draft.solution = fieldValue($event); autoGrow($event)"
              />
            </div>
            <div class="exp-field">
              <label><i>04</i>经验</label>
              <textarea
                class="autosize"
                :value="editable(draft.lesson)"
                placeholder="下次怎么做得更好？"
                @input="draft.lesson = fieldValue($event); autoGrow($event)"
              />
            </div>
            </div>
          </Transition>
        </section>
      </div>

      <!-- 右列：元信息 + 相关记录（辅助信息） -->
      <div class="draft-side stack">
        <section class="panel side-panel">
          <div class="panel-head"><b>元信息</b></div>
          <div class="panel-body stack">
            <span class="group-label">基础属性</span>
            <div class="field">
              <label>日期</label>
              <div class="date-wrap">
                <button type="button" class="input date-btn" @click="dateOpen = !dateOpen">
                  {{ draft.date || "选择日期" }}
                </button>
                <div v-if="dateOpen" class="pop-backdrop" @click="dateOpen = false" />
                <div v-if="dateOpen" class="date-pop">
                  <div class="date-head">
                    <button type="button" class="date-nav" aria-label="上个月" @click="shiftMonth(-1)">‹</button>
                    <b>{{ viewYear }} 年 {{ viewMonth + 1 }} 月</b>
                    <button type="button" class="date-nav" aria-label="下个月" @click="shiftMonth(1)">›</button>
                  </div>
                  <div class="date-grid">
                    <span v-for="w in weekHeads" :key="w" class="date-week">{{ w }}</span>
                    <button
                      v-for="(cell, index) in calendarCells"
                      :key="index"
                      type="button"
                      class="date-cell"
                      :class="{ 'is-empty': !cell.day, 'is-today': cell.today, 'is-selected': cell.selected }"
                      :disabled="!cell.day"
                      @click="selectDate(cell)"
                    >{{ cell.day ?? "" }}</button>
                  </div>
                </div>
              </div>
            </div>
            <div class="field">
              <label>领域</label>
              <SuggestCombo
                :model-value="domainValue"
                :options="domainOptions"
                :maxlength="64"
                placeholder="选择已有领域，或输入新领域"
                aria-label="选择领域"
                @update:model-value="onDomainChange"
              />
            </div>
            <div class="field">
              <label>标签</label>
              <div class="tag-input" @click="focusTagNew">
                <span v-for="(tag, index) in tags" :key="tag" class="tag-chip">
                  {{ tag }}
                  <button type="button" class="tag-x" :aria-label="`移除标签 ${tag}`" @click.stop="removeTag(index)">✕</button>
                </span>
                <input
                  ref="tagNewEl"
                  v-model="tagNew"
                  class="tag-new"
                  placeholder="回车添加标签"
                  @keydown.enter.prevent="addTag"
                  @keydown.backspace="onTagBackspace"
                  @blur="addTag"
                />
              </div>
            </div>
            <span class="group-label">内容摘要</span>
            <div class="field">
              <label>一句话摘要</label>
              <textarea v-model="draft.summary" class="textarea summary-textarea autosize" @input="autoGrow($event)" />
            </div>
          </div>
        </section>

        <section v-if="draft.incident" class="panel side-panel">
          <div class="panel-head">
            <b>相关记录</b>
            <span v-if="relatedSelectedCount" class="small faint">· {{ relatedSelectedCount }} 已选</span>
            <span class="spacer" />
            <button type="button" class="link-btn sm" @click="setAllRelated(true)">全选</button>
            <button type="button" class="link-btn sm" @click="setAllRelated(false)">清空</button>
          </div>
          <div class="related-list">
            <label
              v-for="item in related"
              :key="`${item.type}-${item.id}`"
              class="related-row"
              :class="{ 'is-off': item.type === 'knowledge' && !autoExtract }"
              @mouseenter="showPreview(item)"
              @mouseleave="hidePreview(item)"
            >
              <!-- 经验只归属来源日记，不提供跨日记勾选 -->
              <input
                v-if="item.type !== 'experience'"
                v-model="selectedRelated[relationKey(item)]"
                type="checkbox"
                :disabled="item.type === 'knowledge' && !autoExtract"
              />
              <span
                class="related-text"
                tabindex="0"
                @click.prevent="togglePreview(item)"
                @focus="showPreview(item)"
                @blur="hidePreview(item)"
              >
                <span class="related-title">{{ item.title }}</span>
                <span class="related-sub">
                  <span class="related-kind">{{ relationLabel(item.type) }}</span>{{ item.summary || item.excerpt || "暂无内容摘要" }}
                </span>
              </span>
              <span v-if="item.score != null" class="related-score">{{ item.score.toFixed(2) }}</span>
              <button
                type="button"
                class="related-open"
                :aria-label="`查看${relationLabel(item.type)}详情`"
                @click.prevent="openRelated(item)"
              >↗</button>
              <!-- 快速预览：悬停/聚焦显形，向左侧主内容区展开，不遮当前行、不阻断编辑 -->
              <div
                v-if="previewHit === item"
                class="hit-pop"
                @click.prevent
                @mouseenter="showPreview(item)"
                @mouseleave="hidePreview(item)"
              >
                <div class="hit-pop-head">
                  <span class="related-kind">{{ relationLabel(item.type) }}</span>
                  <span v-if="item.score != null" class="related-score">{{ item.score.toFixed(2) }}</span>
                </div>
                <b class="hit-pop-title">{{ item.title }}</b>
                <p class="hit-pop-summary">{{ item.summary || item.excerpt || "暂无内容摘要" }}</p>
                <button type="button" class="link-btn sm" @click.prevent="openRelated(item)">查看记录 →</button>
              </div>
            </label>
            <p v-if="relatedLoading" class="small faint related-empty">正在查找相关记录…</p>
            <p v-else-if="!related.length" class="small faint related-empty">
              没有对上已有的日记、经验或知识。保存后只会留下这次新写的日记和经验。
            </p>
            <p v-if="!autoExtract && hasKnowledgeHit" class="small faint related-hint">
              未开启「采访结束后自动结构化提炼」，不会生成经验卡，知识无法挂关联；勾选日记或经验仍会把它们挂到这篇日记上。
            </p>
          </div>
        </section>
      </div>
    </div>

    <EmptyState
      v-else-if="!loading"
      icon="✎"
      title="还没有采访草稿"
      hint="回到首页，讲完后点「整理」。"
    >
      <button class="btn primary sm" @click="router.push('/')">回到首页</button>
    </EmptyState>

    <!-- 底部固定操作条：保存是唯一 primary；重新整理与丢弃收进更多菜单 -->
    <div v-if="draft" class="sticky-bar">
      <span
        class="small"
        :class="saveFailed ? 'failed-hint' : dirty ? 'dirty-hint' : 'faint'"
      >
        {{ saving ? "保存中…" : saveFailed ? "保存失败 · 内容已保留，可重试" : dirty ? "草稿已修改 · 尚未保存" : "暂无未保存修改" }}
      </span>
      <span class="spacer" />
      <div class="more-wrap">
        <div v-if="moreOpen" class="menu-backdrop" @click="moreOpen = false" />
        <button
          type="button"
          class="btn icon-btn"
          aria-label="更多操作"
          @click="moreOpen = !moreOpen"
        >
          ⋯
        </button>
        <div v-if="moreOpen" class="more-pop">
          <button
            type="button"
            class="menu-item"
            :disabled="regenerating"
            @click="moreOpen = false; requestRegenerate()"
          >
            {{ regenerating ? "整理中…" : "重新整理…" }}
          </button>
          <button
            type="button"
            class="menu-item"
            :disabled="discarding"
            @click="moreOpen = false; confirmDiscard = true"
          >
            丢弃草稿…
          </button>
        </div>
      </div>
      <button type="button" class="btn primary" :disabled="!draft || saved || saving" @click="save">
        {{ saving ? "保存中…" : saved || savedFlash ? "已保存 ✓" : saveFailed ? "重试保存" : "保存" }}
      </button>
    </div>

    <!-- 与日记删除确认同款：ModalDialog + 危险按钮，说明丢弃的边界（对话保留，草稿内容清除） -->
    <ModalDialog v-model="confirmDiscard" title="丢弃这份草稿？" width="460px">
      <p class="small" style="margin: 0">
        将丢弃《{{ draft?.title ?? "这份草稿" }}》的整理内容，这次对话回到进行中（聊天记录保留，之后可以重新整理）。该操作不可撤销。
      </p>
      <template #foot>
        <div class="row" style="justify-content: flex-end; width: 100%">
          <button class="btn" @click="confirmDiscard = false">取消</button>
          <button class="btn danger" :disabled="discarding" @click="discard">
            {{ discarding ? "丢弃中…" : "确认丢弃" }}
          </button>
        </div>
      </template>
    </ModalDialog>

    <!-- 重新整理确认：有未保存的手改内容时必须先确认（重新生成会覆盖） -->
    <ModalDialog v-model="confirmRegenerate" title="重新整理会覆盖你的修改" width="460px">
      <p class="small" style="margin: 0">
        将按最新对话重新生成标题、正文和经验字段，你在本页手动修改过的内容会被覆盖且无法找回。确定继续吗？
      </p>
      <template #foot>
        <div class="row" style="justify-content: flex-end; width: 100%">
          <button class="btn" @click="confirmRegenerate = false">取消</button>
          <button class="btn primary" :disabled="regenerating" @click="regenerate">
            {{ regenerating ? "整理中…" : "重新整理" }}
          </button>
        </div>
      </template>
    </ModalDialog>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { errorMessage } from "@/api/http";
import { discardConversationDraft, fetchRelated, type RecallHit } from "@/api/conversation";
import EmptyState from "@/components/base/EmptyState.vue";
import ModalDialog from "@/components/base/ModalDialog.vue";
import SuggestCombo from "@/components/base/SuggestCombo.vue";
import SvgIcon from "@/components/base/SvgIcon.vue";
import { useConversationStore } from "@/stores/conversation";
import { useLibraryStore } from "@/stores/library";
import { useUiStore } from "@/stores/ui";

const route = useRoute();
const router = useRouter();
const store = useConversationStore();
const library = useLibraryStore();
const ui = useUiStore();
const loading = ref(true);
const rootEl = ref<HTMLElement | null>(null);
const tags = ref<string[]>([]);
const tagNew = ref("");
const tagNewEl = ref<HTMLInputElement | null>(null);
/** 领域可编辑值：初始取草稿自带的领域；职责归经验——这里只是人工修正入口 */
const domainText = ref("");

/**
 * 返回来路：从草稿中心进来就回草稿中心，从对话页进来回对话页；
 * 直链打开（无应用内历史）时兜底到草稿中心——草稿页本来就是它的一部分。
 */
function goBack() {
  const back = window.history.state?.back;
  if (back) router.back();
  else router.push("/drafts");
}
watch(
  () => store.current?.draft?.domain,
  (value) => {
    if (domainText.value === "" && value) {
      domainText.value = value;
    }
  },
  { immediate: true },
);
const domainValue = computed(() => domainText.value || store.current?.draft?.domain || "");
const domainOptions = computed(() =>
  Object.keys(library.domainCounts)
    .filter((name) => name && name !== "undefined")
    .sort(),
);
function onDomainChange(value: string) {
  domainText.value = value;
}
const selectedRelated = ref<Record<string, boolean>>({});

const draft = computed(() => store.current?.draft ?? null);
/** 自动结构化提炼开关（设置页偏好）：关闭时整理只落日记、不产经验卡 */
const autoExtract = computed(() => ui.profile.autoExtract);
const saved = computed(() => store.current?.status === "committed");
/** 相关记录由独立接口异步加载（语义召回要过 embedding 模型，不能挡详情首屏） */
const relatedList = ref<RecallHit[]>([]);
const relatedLoading = ref(false);
const related = computed(() => relatedList.value);
/** 召回到知识项且提炼关闭：这批勾选不生效，需要给用户一句解释 */
const hasKnowledgeHit = computed(() => related.value.some((item) => item.type === "knowledge"));

function relationKey(item: RecallHit) {
  return `${item.type}:${item.id}`;
}

function relationLabel(type: RecallHit["type"]) {
  if (type === "diary") return "日记";
  if (type === "experience") return "经验";
  return "知识";
}

const relatedSelectedCount = computed(
  () => related.value.filter((item) => selectedRelated.value[relationKey(item)]).length,
);

function editable(value: string) {
  return value === "待补充" ? "" : value;
}

function fieldValue(event: Event) {
  return (event.target as HTMLTextAreaElement).value;
}

watch(
  draft,
  (value) => {
    tags.value = value ? [...value.tags] : [];
    // 草稿替换（初次加载/重新整理）后重算自适应高度
    void nextTick(resizeAutosize);
  },
  { immediate: true },
);

watch(
  related,
  (items) => {
    const next = { ...selectedRelated.value };
    for (const item of items) {
      const key = relationKey(item);
      if (next[key] === undefined) {
        // 经验不可勾（只归属来源日记）；关掉提炼时知识项没有经验载体，默认不勾
        next[key] = item.type !== "experience" && (item.type !== "knowledge" || autoExtract.value);
      }
    }
    selectedRelated.value = next;
  },
  { immediate: true },
);

// 成功反馈的延迟跳转定时器：组件卸载时清理，避免跳到已离开的上下文
onBeforeUnmount(() => {
  window.clearTimeout(savedTimer);
  window.removeEventListener("resize", resizeAutosize);
});

onMounted(async () => {
  window.addEventListener("resize", resizeAutosize);
  // Pinia 的 current 是全局残留：不清掉的话，新草稿加载完成前会先渲染出上一份草稿
  store.current = null;  // 资产列表只在保存时做关联回填用，不该挡住草稿渲染：与 open 并行、失败不阻塞
  const hydratePromise = library.hydrate().catch(() => undefined);
  const id = String(route.params.id ?? "");
  try {
    await store.open(id);
  } catch (error) {
    ui.toast(errorMessage(error, "草稿加载失败"), "error");
  } finally {
    loading.value = false;
  }
  loadRelated(id);
  await hydratePromise;
});

/** 相关记录异步补齐：失败静默，面板回落到「没有对上」文案 */
function loadRelated(id: string) {
  relatedLoading.value = true;
  fetchRelated(id)
    .then((hits) => {
      relatedList.value = hits;
    })
    .catch(() => undefined)
    .finally(() => {
      relatedLoading.value = false;
    });
}

/* ---------- 经验提炼折叠：v-show + 淡入淡出，数据不丢失 ---------- */

const expOpen = ref(true);
const expFilledCount = computed(
  () =>
    [draft.value?.problem, draft.value?.cause, draft.value?.solution, draft.value?.lesson].filter(
      (value) => value && value !== "待补充",
    ).length,
);

/* ---------- 编辑器动态高度：正文按内容自适应撑开，长文 65vh 内部滚动 ---------- */

const editorMaxHeight = computed(() => ((draft.value?.content.length ?? 0) > 1000 ? "65vh" : "none"));

// 输入、草稿替换（重新整理）、编辑/预览切换、窗口尺寸变化都要重测高度
watch(
  [() => draft.value?.content],
  () => void nextTick(resizeAutosize),
);

/* ---------- 相关记录：悬停/聚焦预览 + 全选清空 ---------- */

const previewHit = ref<RecallHit | null>(null);

function showPreview(item: RecallHit) {
  previewHit.value = item;
}

function hidePreview(item: RecallHit) {
  if (previewHit.value === item) previewHit.value = null;
}

/** 触屏无 hover：点标题切换预览 */
function togglePreview(item: RecallHit) {
  previewHit.value = previewHit.value === item ? null : item;
}

function setAllRelated(value: boolean) {
  const next = { ...selectedRelated.value };
  for (const item of related.value) {
    // 经验不可勾；提炼关闭时知识项没有载体，全选也不越权
    if (item.type === "experience") continue;
    if (item.type === "knowledge" && !autoExtract.value) continue;
    next[relationKey(item)] = value;
  }
  selectedRelated.value = next;
}

/* ---------- 未保存修改检测：草稿对象或相关记录整体替换时重置基线 ---------- */

const baseline = ref("");
const dirty = computed(() => Boolean(draft.value) && baseline.value !== "" && takeSnapshot() !== baseline.value);

function takeSnapshot() {
  const d = draft.value;
  return JSON.stringify([
    d?.title,
    d?.date,
    d?.summary,
    d?.content,
    d?.problem,
    d?.cause,
    d?.solution,
    d?.lesson,
    tags.value.join(", "),
    domainText.value,
    { ...selectedRelated.value },
  ]);
}

watch(
  [draft, relatedList],
  () => {
    // nextTick：等 draft → tags 的联动 watch 先跑完，基线才是稳定态
    void nextTick(() => {
      baseline.value = draft.value ? takeSnapshot() : "";
    });
  },
  { immediate: true },
);

/* ---------- 来源上下文 ---------- */

const sourceDate = computed(() => (store.current?.updatedAt ?? "").slice(0, 10));

function openSource() {
  if (store.current) router.push(`/c/${store.current.id}`);
}

/* ---------- 标题：Enter 即完成编辑 ---------- */

function commitTitle(event: Event) {
  (event.target as HTMLElement).blur();
}

/* ---------- 标签 Tag Input：回车添加、✕ 移除、空输入退格删除末位 ---------- */

function focusTagNew() {
  tagNewEl.value?.focus();
}

function addTag() {
  const value = tagNew.value.trim();
  if (value && !tags.value.includes(value)) {
    tags.value.push(value);
  }
  tagNew.value = "";
}

function removeTag(index: number) {
  tags.value.splice(index, 1);
}

function onTagBackspace() {
  if (tagNew.value === "" && tags.value.length) {
    tags.value.pop();
  }
}

/* ---------- 相关记录：hover 显形的详情入口 ---------- */

function openRelated(item: RecallHit) {
  if (item.type === "diary") router.push(`/diaries/${item.id}`);
  else if (item.type === "experience") router.push(`/experiences/${item.id}`);
  else router.push(`/knowledge/${item.id}`);
}

/* ---------- 自定义日期选择：纸墨体系的深色日历，替代原生控件 ---------- */

const dateOpen = ref(false);
const now = new Date();
const todayIso = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, "0")}-${String(now.getDate()).padStart(2, "0")}`;
const viewYear = ref(now.getFullYear());
const viewMonth = ref(now.getMonth());
const weekHeads = ["一", "二", "三", "四", "五", "六", "日"];

interface DateCell {
  day: number | null;
  iso: string;
  today: boolean;
  selected: boolean;
}

const calendarCells = computed<DateCell[]>(() => {
  // 周一开头
  const offset = (new Date(viewYear.value, viewMonth.value, 1).getDay() + 6) % 7;
  const days = new Date(viewYear.value, viewMonth.value + 1, 0).getDate();
  const cells: DateCell[] = [];
  for (let i = 0; i < offset; i++) {
    cells.push({ day: null, iso: "", today: false, selected: false });
  }
  for (let day = 1; day <= days; day++) {
    const iso = `${viewYear.value}-${String(viewMonth.value + 1).padStart(2, "0")}-${String(day).padStart(2, "0")}`;
    cells.push({ day, iso, today: iso === todayIso, selected: draft.value?.date === iso });
  }
  return cells;
});

function shiftMonth(delta: number) {
  const next = new Date(viewYear.value, viewMonth.value + delta, 1);
  viewYear.value = next.getFullYear();
  viewMonth.value = next.getMonth();
}

function selectDate(cell: DateCell) {
  if (!cell.day || !draft.value) return;
  draft.value.date = cell.iso;
  dateOpen.value = false;
}

/* ---------- textarea 自适应高度：内容撑开、内部不出滚动条 ---------- */

function autoGrow(event: Event) {
  const el = event.target as HTMLTextAreaElement;
  el.style.height = "auto";
  el.style.height = `${el.scrollHeight}px`;
}

function resizeAutosize() {
  rootEl.value
    ?.querySelectorAll<HTMLTextAreaElement>("textarea.autosize")
    .forEach((el) => {
      el.style.height = "auto";
      el.style.height = `${el.scrollHeight}px`;
    });
}

/* ---------- 重新整理：有未保存修改时先确认覆盖风险 ---------- */

const regenerating = ref(false);
const confirmRegenerate = ref(false);
const saving = ref(false);
const saveFailed = ref(false);
const savedFlash = ref(false);
let savedTimer: number | undefined;

function requestRegenerate() {
  if (dirty.value) {
    confirmRegenerate.value = true;
    return;
  }
  void regenerate();
}

async function regenerate() {
  regenerating.value = true;
  try {
    await store.draft();
    if (store.current) loadRelated(String(store.current.id));
    ui.toast("已按最新对话重新整理");
  } catch (error) {
    ui.toast(errorMessage(error, "整理失败"), "error");
  } finally {
    regenerating.value = false;
  }
}

async function save() {
  const target = draft.value;
  if (!target || !store.current) return;
  if (saved.value && store.current.committedDiaryId) {
    router.push(`/diaries/${store.current.committedDiaryId}`);
    return;
  }
  saving.value = true;
  saveFailed.value = false;
  const knowledgeIds: number[] = [];
  const experienceIds: number[] = [];
  const relatedDiaryIds: number[] = [];
  for (const item of related.value) {
    if (!selectedRelated.value[relationKey(item)]) continue;
    // 提炼关闭时没有经验卡承接知识关联，即便勾选状态残留也不提交
    if (item.type === "knowledge" && !autoExtract.value) continue;
    if (item.type === "knowledge") knowledgeIds.push(item.id);
    // 经验不跨日记挂载（experienceIds 恒为空，仅占位供 commit 载荷使用）
    if (item.type === "diary") relatedDiaryIds.push(item.id);
  }
  try {
    const created = await store.commit({
      title: target.title,
      date: target.date,
      summary: target.summary,
      content: target.content,
      domain: domainValue.value,
      tags: tags.value,
      problem: autoExtract.value ? target.problem : "",
      cause: autoExtract.value ? target.cause : "",
      solution: autoExtract.value ? target.solution : "",
      lesson: autoExtract.value ? target.lesson : "",
      knowledgeIds,
      experienceIds,
      relatedDiaryIds,
    });
    await library.hydrate();
    if (created.diaryId) {
      ui.toast(created.experienceId ? "已保存日记和经验" : "已保存日记");
      // 就地成功反馈，再执行原有跳转
      savedFlash.value = true;
      savedTimer = window.setTimeout(() => router.push(`/diaries/${created.diaryId}`), 800);
      return;
    }
    ui.toast(`已写入 ${created.knowledgeIds.length} 条知识`);
    savedFlash.value = true;
    savedTimer = window.setTimeout(
      () => router.push(created.knowledgeIds[0] ? `/knowledge/${created.knowledgeIds[0]}` : "/knowledge"),
      800,
    );
  } catch (error) {
    saveFailed.value = true;
    ui.toast(errorMessage(error, "保存失败"), "error");
  } finally {
    saving.value = false;
  }
}

/* ---------- 丢弃：收进「更多」菜单，二次确认保留 ---------- */

const moreOpen = ref(false);
const confirmDiscard = ref(false);
const discarding = ref(false);

async function discard() {
  if (!store.current || discarding.value) return;
  discarding.value = true;
  try {
    await discardConversationDraft(store.current.id);
    confirmDiscard.value = false;
    await store.refresh();
    ui.toast("草稿已丢弃，对话回到进行中", "warn");
    // 回到来路：从草稿中心进来回草稿中心，从对话页进来回对话页（与页面「返回」一致）
    goBack();
  } catch (error) {
    ui.toast(errorMessage(error, "丢弃失败"), "error");
  } finally {
    discarding.value = false;
  }
}

/* ---------- 页头状态说明（随 incident / autoExtract 变化，沿用原三种文案语义） ---------- */

const statusText = computed(() => {
  if (!draft.value) return "";
  if (draft.value.incident) {
    return autoExtract.value
      ? "基于本次对话生成的日记与经验，保存前可继续编辑。"
      : "基于本次对话生成日记；未开启「自动结构化提炼」，不会生成经验卡。";
  }
  return "这次没有具体经历。保存后不生成日记和经验，只写入已确认的补充和关联。";
});
</script>

<style scoped>
/* ---------- 页头 ---------- */
.draft-head {
  display: flex;
  align-items: flex-start;
  gap: 16px;
  margin-bottom: 14px;
}

.draft-eyebrow {
  display: block;
  color: var(--mute);
  font-size: 11px;
  letter-spacing: 0.4px;
  margin-bottom: 4px;
}

/* 标题即内容：透明输入框伪装成大标题，hover 露出铅笔编辑线索，Enter/失焦完成 */
.title-wrap {
  position: relative;
  max-width: 720px;
}

.title-pencil {
  position: absolute;
  right: 8px;
  top: 50%;
  transform: translateY(-50%);
  color: var(--faint);
  font-size: 13px;
  line-height: 1;
  opacity: 0;
  transition: opacity 0.15s;
  pointer-events: none;
}

.title-wrap:hover .title-pencil,
.title-wrap:focus-within .title-pencil {
  opacity: 1;
}

.draft-title-input {
  width: 100%;
  border: 1px solid transparent;
  border-radius: 5px;
  background: transparent;
  color: var(--ink);
  font-size: 24px;
  font-weight: 600;
  letter-spacing: -0.2px;
  line-height: 1.4;
  padding: 2px 8px;
  margin-left: -8px;
  transition: border-color 0.15s, background 0.15s;
}

.draft-title-input:hover:not(:focus) {
  border-color: var(--line-2);
}

.draft-title-input:focus {
  outline: none;
  border-color: var(--line-1);
  background: var(--hover);
}

.draft-status {
  margin: 6px 0 0;
  color: var(--mute);
  font-size: 13px;
}

/* ---------- 来源上下文：一行轻量条 ---------- */
.source-line {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  padding: 8px 12px;
  border: 1px solid var(--line);
  border-radius: 5px;
  background: var(--surface);
  margin-bottom: 18px;
}

.source-ico {
  width: 13px;
  height: 13px;
  opacity: 0.7;
  color: var(--mute);
}

.source-title {
  color: var(--ink-2);
}

.source-line .link-btn {
  margin-left: auto;
}

/* ---------- 双栏：左编辑 1fr / 右辅助 340px ---------- */
.draft-split {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 340px;
  gap: 20px;
  align-items: start;
}

/* ---------- 编辑器容器：12px 圆角的主要内容面板 ---------- */
.editor-panel {
  border: 1px solid var(--line);
  border-radius: 12px;
  background: var(--surface);
  transition: border-color 0.15s;
}

/* 亮度阶梯：常态 --line → hover --line-2 → 聚焦 --line-1 */
.editor-panel:hover {
  border-color: var(--line-2);
}

.editor-panel:focus-within {
  border-color: var(--line-1);
}

.editor-toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 13px 16px;
  border-bottom: 1px solid var(--line);
  font-size: 12.5px;
  color: var(--mute);
}

.editor-toolbar b {
  color: var(--ink);
  font-weight: 500;
}

/* 折叠控制：与分段控件同级的安静文字钮 */
.exp-toggle {
  border: 0;
  background: transparent;
  color: var(--mute);
  font-size: 12px;
  padding: 3px 8px;
  cursor: pointer;
  border-radius: 4px;
  transition: color 0.14s, background 0.14s;
}

.exp-toggle:hover {
  color: var(--ink);
  background: var(--hover);
}

/* 折叠过渡：只走透明度，轻量 */
.fold-enter-active,
.fold-leave-active {
  transition: opacity 0.15s ease;
}

.fold-enter-from,
.fold-leave-to {
  opacity: 0;
}

/* 内层编辑画布：四周完整细边框、接近纸面的深色底，与外层 Panel 保持间距 */
.editor-canvas {
  margin: 14px 16px;
  border: 1px solid var(--line-2);
  border-radius: 7px;
  /* 比 Panel 更深一档的纸面：内嵌的书写纸，而非浮起的面板 */
  background: var(--paper);
  transition: border-color 0.15s;
}

/* 亮度阶梯：默认 --line-2 → hover/focus 提亮到 --line-1 */
.editor-canvas:hover,
.editor-canvas:focus-within {
  border-color: var(--line-1);
}

.editor-textarea {
  display: block;
  width: 100%;
  /* 常驻写作画布：给足书写空间，内容变长时 autosize 继续撑高 */
  min-height: 420px;
  border: 0;
  background: transparent;
  color: var(--ink);
  font: inherit;
  font-size: 14px;
  line-height: 1.85;
  padding: 18px 22px;
  /* 动态高度由内联样式接管；超长时内部滚动（滚动条走全局低对比样式） */
  overflow-y: auto;
  /* 写作画布：去掉原生 resize 手柄与突兀的输入框痕迹 */
  resize: none;
  caret-color: var(--ink);
}

.editor-textarea:focus {
  outline: none;
}

.editor-textarea::placeholder {
  color: var(--faint);
}

.editor-meta {
  padding: 9px 16px;
  gap: 6px;
  border-top: 1px solid var(--line);
}

/* ---------- 经验提炼：完整宽度的 2×2 结构化编辑 ---------- */
.exp-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
  padding: 14px 16px;
}

.exp-field {
  border: 1px solid var(--line);
  border-radius: 6px;
  transition: border-color 0.15s, background 0.15s;
}

.exp-field:hover {
  border-color: var(--line-1);
  background: var(--hover);
}

.exp-field:focus-within {
  border-color: var(--line-1);
}

.exp-field label {
  display: block;
  padding: 8px 12px 0;
  color: var(--mute);
  font-size: 11px;
}

/* 低调的序号标识：让四个字段读起来像一套知识结构 */
.exp-field label i {
  font-style: normal;
  color: var(--faint);
  font-size: 10px;
  margin-right: 7px;
  font-family: "IBM Plex Mono", monospace;
}

.exp-field textarea {
  display: block;
  width: 100%;
  min-height: 112px;
  border: 0;
  background: transparent;
  color: var(--ink);
  font: inherit;
  font-size: 13px;
  line-height: 1.7;
  padding: 6px 12px 10px;
  /* 自适应高度由 JS 撑开，内部不出滚动条 */
  resize: none;
  overflow: hidden;
}

.exp-field textarea:focus {
  outline: none;
}

/* ---------- 右列 ---------- */
.side-panel {
  border-radius: 10px;
  /* 实体纸面：内容容器不透出背景粒子 */
  background: var(--surface);
}

.group-label {
  color: var(--faint);
  font-size: 11px;
  letter-spacing: 0.4px;
}

.summary-textarea {
  min-height: 100px;
  resize: none;
  overflow: hidden;
}

/* ---------- 标签 Tag Input：标签是可移除的实体 chip ---------- */
.tag-input {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  min-height: 36px;
  padding: 4px 8px;
  border: 1px solid var(--line);
  border-radius: 5px;
  background: transparent;
  cursor: text;
  transition: border-color 0.15s, background 0.15s;
}

.tag-input:hover {
  background: var(--hover);
}

.tag-input:focus-within {
  border-color: var(--line-1);
}

.tag-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 1px 4px 1px 8px;
  border: 1px solid var(--line-2);
  border-radius: 999px;
  background: var(--hover);
  color: var(--ink-2);
  font-size: 12px;
  line-height: 1.6;
}

.tag-x {
  border: 0;
  background: transparent;
  color: var(--faint);
  font-size: 10px;
  line-height: 1;
  padding: 2px 3px;
  cursor: pointer;
  border-radius: 999px;
  transition: color 0.14s, background 0.14s;
}

.tag-x:hover {
  color: var(--ink);
  background: var(--hover);
}

.tag-new {
  flex: 1;
  min-width: 90px;
  border: 0;
  background: transparent;
  color: var(--ink);
  font: inherit;
  font-size: 13px;
  padding: 3px 2px;
}

.tag-new:focus {
  outline: none;
}

/* ---------- 自定义日期选择 ---------- */
.date-wrap {
  position: relative;
}

.date-btn {
  text-align: left;
  cursor: pointer;
}

.date-btn:focus {
  outline: none;
  border-color: var(--line-1);
}

.pop-backdrop {
  position: fixed;
  inset: 0;
  z-index: 6;
}

.date-pop {
  position: absolute;
  top: calc(100% + 6px);
  left: 0;
  z-index: 7;
  width: 238px;
  padding: 10px;
  border: 1px solid var(--line-2);
  border-radius: 8px;
  background: var(--surface-2);
  box-shadow: var(--shadow-sm);
}

.date-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 6px;
  font-size: 12.5px;
  color: var(--ink);
}

.date-nav {
  border: 0;
  background: transparent;
  color: var(--mute);
  font-size: 14px;
  line-height: 1;
  padding: 3px 9px;
  cursor: pointer;
  border-radius: 4px;
  transition: background 0.14s, color 0.14s;
}

.date-nav:hover {
  color: var(--ink);
  background: var(--hover);
}

.date-grid {
  display: grid;
  grid-template-columns: repeat(7, 1fr);
  gap: 2px;
}

.date-week {
  text-align: center;
  font-size: 10px;
  color: var(--faint);
  padding: 2px 0;
}

.date-cell {
  border: 0;
  background: transparent;
  color: var(--ink-2);
  font-size: 12px;
  padding: 4px 0;
  border-radius: 4px;
  cursor: pointer;
  transition: background 0.14s, color 0.14s;
}

.date-cell:hover:not(:disabled) {
  background: var(--hover);
  color: var(--ink);
}

.date-cell:disabled {
  cursor: default;
}

/* 今天：弱强调，不抢选中态 */
.date-cell.is-today {
  color: var(--mute);
  text-decoration: underline dotted;
  text-underline-offset: 3px;
}

.date-cell.is-selected {
  background: var(--ink);
  color: var(--accent-ink);
  font-weight: 500;
}

/* 相关记录：与日记详情页相关记录同构——浅底圆角块列表，整行可勾选 */
.related-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 4px 12px 10px;
}

.related-row {
  position: relative;
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 9px 12px;
  border-radius: 8px;
  background: var(--surface-2);
  cursor: pointer;
  transition: background 0.15s;
}

.related-row:hover {
  background: var(--hover);
}

/* 键盘可达：标题可聚焦，聚焦时行内出现聚焦描边 */
.related-text:focus-visible {
  outline: 1px solid var(--line-1);
  border-radius: 3px;
}

.related-row.is-off {
  opacity: 0.55;
  cursor: not-allowed;
}

/* 复选框：无彩色体系，替代浏览器默认蓝色 */
.related-row input[type="checkbox"] {
  appearance: none;
  flex: 0 0 auto;
  width: 15px;
  height: 15px;
  margin: 3px 0 0;
  border: 1px solid var(--line-1);
  border-radius: 4px;
  background: transparent;
  cursor: pointer;
  position: relative;
  transition: background 0.14s, border-color 0.14s;
}

.related-row input[type="checkbox"]:hover:not(:disabled) {
  background: var(--hover);
}

.related-row input[type="checkbox"]:checked {
  background: var(--ink);
  border-color: var(--ink);
}

.related-row input[type="checkbox"]:checked::after {
  content: "";
  position: absolute;
  left: 4px;
  top: 1px;
  width: 5px;
  height: 9px;
  border: solid var(--paper);
  border-width: 0 1.5px 1.5px 0;
  transform: rotate(45deg);
}

.related-row input[type="checkbox"]:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

.related-text {
  flex: 1;
  min-width: 0;
}

/* 标题独占第一行，与日记详情页相关记录同构 */
.related-title {
  display: block;
  font-size: 13px;
  color: var(--ink);
  line-height: 1.5;
}

/* 第二行：类型前缀 + 摘要，淡色收进背景 */
.related-sub {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  margin-top: 3px;
  font-size: 12px;
  color: var(--faint);
  line-height: 1.6;
}

.related-kind {
  color: var(--mute);
  font-size: 11px;
  margin-right: 8px;
}

/* 匹配度对齐日记详情页：无边框的淡色两位小数，只是辅助判断信息 */
.related-row .related-score,
.hit-pop-head .related-score {
  padding: 0;
  border: 0;
  border-radius: 0;
  background: transparent;
  color: var(--faint);
  font-size: 11px;
  line-height: 1.6;
}

/* hover 显形的详情入口（ref-pill 哲学：默认安静，交互时显形） */
.related-open {
  flex: 0 0 auto;
  align-self: flex-start;
  border: 0;
  background: transparent;
  color: var(--mute);
  font-size: 12px;
  line-height: 1;
  padding: 3px 2px;
  cursor: pointer;
  opacity: 0;
  transition: opacity 0.15s, color 0.15s;
}

.related-row:hover .related-open {
  opacity: 1;
}

.related-open:hover {
  color: var(--ink);
}

/* ---------- 快速预览 Popover：向左展开，不遮当前行、无遮罩 ---------- */
.hit-pop {
  position: absolute;
  right: calc(100% + 10px);
  top: 4px;
  z-index: 8;
  width: 264px;
  padding: 10px 12px;
  border: 1px solid var(--line-2);
  border-radius: 8px;
  background: var(--surface-2);
  box-shadow: var(--shadow-sm);
  text-align: left;
  cursor: default;
}

.hit-pop-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 4px;
}

.hit-pop-head .related-score {
  margin-left: auto;
}

.hit-pop-title {
  display: block;
  font-size: 13px;
  color: var(--ink);
  line-height: 1.5;
  margin-bottom: 4px;
}

.hit-pop-summary {
  margin: 0 0 8px;
  font-size: 12px;
  color: var(--mute);
  line-height: 1.65;
  display: -webkit-box;
  -webkit-line-clamp: 4;
  line-clamp: 4;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.hit-pop .link-btn {
  color: var(--mute);
}

.hit-pop .link-btn:hover {
  color: var(--ink);
}

.related-empty {
  padding: 8px 2px;
  margin: 0;
}

.related-hint {
  padding: 6px 2px 0;
  margin: 0;
}

/* ---------- 底部固定操作条：页面自然延伸出的操作区 ---------- */
.sticky-bar {
  position: sticky;
  bottom: 0;
  z-index: 5;
  display: flex;
  align-items: center;
  gap: 12px;
  margin: 28px -24px 0;
  padding: 12px 24px;
  border: 0;
  border-top: 1px solid var(--line);
  background: rgba(12, 12, 13, 0.94);
  backdrop-filter: blur(10px);
}

/* 顶部渐变遮罩：与页面内容之间是渐隐过渡，不是一块叠加的面板 */
.sticky-bar::before {
  content: "";
  position: absolute;
  left: 0;
  right: 0;
  bottom: 100%;
  height: 56px;
  background: linear-gradient(to top, rgba(12, 12, 13, 0.94), transparent);
  pointer-events: none;
}

.dirty-hint {
  color: var(--warn);
}

.failed-hint {
  color: var(--danger);
}

.more-wrap {
  position: relative;
}

.icon-btn {
  padding: 6px 10px;
}

.menu-backdrop {
  position: fixed;
  inset: 0;
  z-index: 6;
}

.more-pop {
  position: absolute;
  right: 0;
  bottom: calc(100% + 8px);
  z-index: 7;
  min-width: 132px;
  border: 1px solid var(--line-2);
  border-radius: 5px;
  background: var(--surface-2);
  box-shadow: var(--shadow-sm);
  overflow: hidden;
}

.menu-item {
  display: block;
  width: 100%;
  border: 0;
  background: transparent;
  color: var(--mute);
  font-size: 12px;
  text-align: left;
  padding: 9px 14px;
  cursor: pointer;
  transition: color 0.14s, background 0.14s;
}

.menu-item:hover:not(:disabled) {
  color: var(--ink);
  background: var(--hover);
}

.menu-item:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

/* ---------- 响应式 ---------- */
@media (max-width: 1199px) {
  .draft-split {
    grid-template-columns: minmax(0, 1fr) 300px;
  }
}

@media (max-width: 767px) {
  .draft-split {
    grid-template-columns: minmax(0, 1fr);
  }

  .exp-grid {
    grid-template-columns: minmax(0, 1fr);
  }

  /* 单栏时预览改为向下展开，避免溢出视口 */
  .hit-pop {
    right: 0;
    top: calc(100% + 4px);
    width: min(280px, calc(100vw - 48px));
  }

  .sticky-bar {
    padding-bottom: calc(12px + env(safe-area-inset-bottom));
  }
}
</style>

<template>
  <div ref="rootEl" class="fade-in draft-page">
    <span class="crumb" @click="leaveEditor">← 返回</span>

    <!-- 页头：内容标题才是主标题，「写日记/编辑日记」降级为来源标识 -->
    <header class="draft-head">
      <div class="grow">
        <span class="draft-eyebrow">{{ isEdit ? "编辑日记" : "写日记" }}</span>
        <div class="title-wrap">
          <input
            v-model="form.title"
            class="draft-title-input"
            placeholder="给这篇日记起个标题…"
            aria-label="日记标题"
            @keydown.enter.prevent="commitTitle"
          />
          <span class="title-pencil" aria-hidden="true">✎</span>
        </div>
        <p class="draft-status">
          {{ isEdit ? "修改这篇日记，保存后立即生效。" : "手动记录适合补充采访之外的日常；保存后可继续沉淀为知识。" }}
        </p>
      </div>
    </header>

    <div class="draft-split">
      <!-- 左列：正文编辑器（主要内容占完整编辑宽度） -->
      <div class="draft-main stack">
        <section class="editor-panel">
          <div class="editor-toolbar">
            <b>正文</b>
          </div>
          <!-- 内层编辑画布：完整细边框的书写纸面，外层 Panel 只提供容器层级 -->
          <div class="editor-canvas">
            <textarea
              v-model="form.content"
              class="editor-textarea autosize"
              :style="{ maxHeight: editorMaxHeight }"
              placeholder="## 背景&#10;&#10;发生了什么…&#10;&#10;## 解决&#10;&#10;…"
            />
          </div>
          <div class="editor-meta row small faint">
            <span>{{ form.content.length }} 字</span>
            <span>·</span>
            <span>预计 {{ Math.max(1, Math.round(form.content.length / 220)) }} 分钟读完</span>
          </div>
        </section>

        <!-- AI 整理：与草稿页「经验提炼」同位——主内容列的完整宽度结构区 -->
        <section class="editor-panel">
          <div class="editor-toolbar">
            <b>AI 整理</b>
            <span v-if="organizing" class="small faint">整理中…</span>
            <span v-else-if="candidates.length" class="small faint">· 已生成 {{ candidates.length }} 条经验</span>
            <span class="spacer" />
            <button type="button" class="btn sm" :disabled="!canOrganize" @click="requestOrganize">
              {{ organizing ? "整理中…" : "AI 整理" }}
            </button>
          </div>
          <div class="ai-body">
            <p v-if="organizeError" class="small" style="color: var(--danger, #e66); margin: 0">{{ organizeError }}</p>
            <template v-else-if="candidates.length">
              <!-- 候选经验：与草稿页经验提炼同构的 01-04 结构化卡片，勾选后才保存 -->
              <div v-for="(item, index) in candidates" :key="index" class="exp-card" :class="{ 'is-kept': item.keep }">
                <label class="exp-card-head">
                  <input v-model="item.keep" type="checkbox" />
                  <span class="exp-card-index">{{ String(index + 1).padStart(2, "0") }}</span>
                  <span class="exp-card-title">{{ item.title }}</span>
                </label>
                <div class="exp-grid">
                  <div class="exp-field">
                    <label><i>01</i>问题</label>
                    <p>{{ item.problem || "—" }}</p>
                  </div>
                  <div class="exp-field">
                    <label><i>02</i>原因</label>
                    <p>{{ item.cause || "—" }}</p>
                  </div>
                  <div class="exp-field">
                    <label><i>03</i>解决方案</label>
                    <p>{{ item.solution || "—" }}</p>
                  </div>
                  <div class="exp-field">
                    <label><i>04</i>经验</label>
                    <p>{{ item.lesson || "—" }}</p>
                  </div>
                </div>
                <label v-if="item.knowledge" class="exp-card-extra">
                  <input v-model="item.keepKnowledge" type="checkbox" :disabled="!item.keep" />
                  同时写入知识：{{ item.knowledge.title }}
                </label>
              </div>
            </template>
            <p v-else-if="organized" class="small faint" style="margin: 0">这篇没有可沉淀的经验。</p>
            <p v-else class="small faint" style="margin: 0">
              根据当前正文整理标题、正文、摘要和标签，并列出可以留下的经验。不会直接保存。
            </p>
          </div>
        </section>
      </div>

      <!-- 右列：元信息（辅助信息，与草稿页同位） -->
      <div class="draft-side stack">
        <section class="panel side-panel">
          <div class="panel-head"><b>元信息</b></div>
          <div class="panel-body stack">
            <span class="group-label">基础属性</span>
            <div class="field">
              <label>日期</label>
              <div class="date-wrap">
                <button type="button" class="input date-btn" @click="dateOpen = !dateOpen">
                  {{ form.date || "选择日期" }}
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
              <textarea v-model="form.summary" class="textarea summary-textarea autosize" @input="autoGrow($event)" />
            </div>
          </div>
        </section>

        <!-- 相关记录：按标题/正文语义召回旧资产，勾选的保存时挂关联（与草稿中心同构）；经验/知识只展示不可勾 -->
        <section class="panel side-panel">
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
              :key="relationKey(item)"
              class="related-row"
              @mouseenter="showPreview(item)"
              @mouseleave="hidePreview(item)"
            >
              <!-- 经验/知识只展示不可勾：勾旧日记 = diary_diary；知识经经验卡间接关联，不再直接挂日记 -->
              <input v-if="item.type === 'diary'" v-model="selectedRelated[relationKey(item)]" type="checkbox" />
              <span
                class="related-text"
                tabindex="0"
                @click.prevent="togglePreview(item)"
                @focus="showPreview(item)"
                @blur="hidePreview(item)"
              >
                <span class="related-title">{{ item.title }}</span>
                <span class="related-sub">
                  <span class="related-kind">{{ relationLabel(item.type) }}</span>{{ item.summary || "暂无内容摘要" }}
                </span>
              </span>
              <span v-if="item.score != null" class="related-score">{{ item.score.toFixed(2) }}</span>
              <button
                type="button"
                class="related-open"
                :aria-label="`查看${relationLabel(item.type)}详情`"
                @click.prevent="openRelated(item)"
              >↗</button>
              <!-- 快速预览：悬停/聚焦显形，向左展开，不遮当前行 -->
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
                <p class="hit-pop-summary">{{ item.summary || "暂无内容摘要" }}</p>
                <button type="button" class="link-btn sm" @click.prevent="openRelated(item)">查看记录 →</button>
              </div>
            </label>
            <p v-if="relatedLoading" class="small faint related-empty">正在查找相关记录…</p>
            <p v-else-if="!related.length" class="small faint related-empty">
              写入一些内容后，会自动找出可能相关的旧日记、经验和知识；勾选的记录在保存时挂到这篇日记上。
            </p>
          </div>
        </section>
      </div>
    </div>

    <!-- 底部固定操作条：保存是唯一 primary -->
    <div class="sticky-bar">
      <span
        class="small"
        :class="saveFailed ? 'failed-hint' : dirty ? 'dirty-hint' : 'faint'"
      >
        {{ saving ? "保存中…" : saveFailed ? "保存失败 · 内容已保留，可重试" : dirty ? "日记已修改 · 尚未保存" : "暂无未保存修改" }}
      </span>
      <span class="spacer" />
      <button type="button" class="btn" :disabled="saving" @click="leaveEditor">取消</button>
      <button type="button" class="btn primary" :disabled="!canSave" @click="save">
        {{ saving ? "保存中…" : savedFlash ? "已保存 ✓" : saveFailed ? "重试保存" : "保存" }}
      </button>
    </div>

    <!-- AI 整理确认：有未保存的手改内容时必须先确认（整理会覆盖标题/正文/摘要/标签） -->
    <ModalDialog v-model="confirmOrganize" title="AI 整理会覆盖你的修改" width="460px">
      <p class="small" style="margin: 0">
        将按当前正文重新生成标题、正文、摘要和标签，你手动修改过的内容会被覆盖且无法找回。确定继续吗？
      </p>
      <template #foot>
        <div class="row" style="justify-content: flex-end; width: 100%">
          <button class="btn" @click="confirmOrganize = false">取消</button>
          <button class="btn primary" :disabled="organizing" @click="organize">
            {{ organizing ? "整理中…" : "开始整理" }}
          </button>
        </div>
      </template>
    </ModalDialog>

    <!-- 离开确认：写日记（新建）时有内容先询问是否存为草稿；编辑已有日记只提示丢失风险 -->
    <ModalDialog v-if="!isEdit" v-model="showCloseConfirm" title="是否保存为草稿？" variant="confirm" width="420px">
      <p class="small" style="margin: 0">
        这篇日记还没保存。可以先存为草稿（在草稿中心恢复继续填写），也可以放弃这些内容。
      </p>
      <template #foot>
        <div class="row" style="justify-content: flex-end; width: 100%; gap: 8px">
          <button class="btn sm" @click="showCloseConfirm = false">继续编辑</button>
          <button class="btn sm" @click="discardDraft">不保存</button>
          <button class="btn primary sm" @click="saveAsDraft">保存为草稿</button>
        </div>
      </template>
    </ModalDialog>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { errorMessage } from "@/api/http";
import { generateDiary, type ExperienceCandidate } from "@/api/diary";
import { getManualDraft, removeManualDraft, saveManualDraft, updateManualDraft } from "@/lib/manualDrafts";
import { createExperience } from "@/api/experience";
import { semanticSearch, type HitKind } from "@/api/search";
import ModalDialog from "@/components/base/ModalDialog.vue";
import { todayISO } from "@/lib/format";
import { useGoBack } from "@/lib/nav";
import { useLibraryStore } from "@/stores/library";
import { useUiStore } from "@/stores/ui";

const route = useRoute();
const router = useRouter();
const library = useLibraryStore();
const ui = useUiStore();
const goBack = useGoBack("/diaries");

interface OrganizedExperience extends ExperienceCandidate {
  keep: boolean;
  keepKnowledge: boolean;
}

const rootEl = ref<HTMLElement | null>(null);
const saving = ref(false);
const saveFailed = ref(false);
const savedFlash = ref(false);
let savedTimer: number | undefined;
const organizing = ref(false);
const organized = ref(false);
const organizeError = ref("");
const candidates = ref<OrganizedExperience[]>([]);
const isEdit = computed(() => route.name === "diary-edit");
const canSave = computed(
  () => !saving.value && !organizing.value && Boolean(form.title.trim() && form.content.trim()),
);
const canOrganize = computed(() => !saving.value && !organizing.value && Boolean(form.content.trim()));

const form = reactive({
  title: "",
  date: todayISO(),
  summary: "",
  content: "",
});
const tags = ref<string[]>([]);
const tagNew = ref("");
const tagNewEl = ref<HTMLInputElement | null>(null);

/* ---------- 未保存修改检测：AI 整理会覆盖手改内容，改动过就要先确认 ---------- */

const baseline = ref("");
const dirty = computed(() => baseline.value !== "" && takeSnapshot() !== baseline.value);

function takeSnapshot() {
  return JSON.stringify([
    form.title,
    form.date,
    form.summary,
    form.content,
    tags.value.join(", "),
    candidates.value.map((item) => [item.keep, item.keepKnowledge]),
  ]);
}

/* ---------- 编辑器动态高度：正文按内容自适应撑开，长文 65vh 内部滚动 ---------- */

const editorMaxHeight = computed(() => (form.content.length > 1000 ? "65vh" : "none"));

// 输入、日记载入、窗口尺寸变化都要重测高度
watch(
  () => form.content,
  () => void nextTick(resizeAutosize),
);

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

/* ---------- 自定义日期选择：纸墨体系的深色日历，替代原生控件 ---------- */

const dateOpen = ref(false);
const now = new Date();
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
    cells.push({ day, iso, today: iso === todayISO(), selected: form.date === iso });
  }
  return cells;
});

function shiftMonth(delta: number) {
  const next = new Date(viewYear.value, viewMonth.value + delta, 1);
  viewYear.value = next.getFullYear();
  viewMonth.value = next.getMonth();
}

function selectDate(cell: DateCell) {
  if (!cell.day) return;
  form.date = cell.iso;
  dateOpen.value = false;
}

/* ---------- 相关记录：按标题/正文语义召回旧资产，勾选的保存时挂关联 ---------- */

interface RelatedItem {
  type: HitKind;
  id: string;
  title: string;
  summary: string;
  score: number | null;
  /** true = 编辑已有日记时的既有关联行：保存时原样带回，取消勾选才移除 */
  linked: boolean;
}

const relatedList = ref<RelatedItem[]>([]);
const relatedLoading = ref(false);
const selectedRelated = ref<Record<string, boolean>>({});
const previewHit = ref<RelatedItem | null>(null);
let recallTimer: number | undefined;

const related = computed(() => relatedList.value);

function relationKey(item: { type: string; id: string }) {
  return `${item.type}-${item.id}`;
}

function relationLabel(type: string) {
  if (type === "diary") return "日记";
  if (type === "experience") return "经验";
  return "知识";
}

const relatedSelectedCount = computed(
  () => related.value.filter((item) => selectedRelated.value[relationKey(item)]).length,
);

function showPreview(item: RelatedItem) {
  previewHit.value = item;
}

function hidePreview(item: RelatedItem) {
  if (previewHit.value === item) previewHit.value = null;
}

/** 触屏无 hover：点标题切换预览 */
function togglePreview(item: RelatedItem) {
  previewHit.value = previewHit.value === item ? null : item;
}

function openRelated(item: RelatedItem) {
  if (item.type === "diary") router.push(`/diaries/${item.id}`);
  else if (item.type === "experience") router.push(`/experiences/${item.id}`);
  else router.push(`/knowledge/${item.id}`);
}

function setAllRelated(value: boolean) {
  const next = { ...selectedRelated.value };
  for (const item of related.value) {
    if (item.type !== "diary") continue; // 经验/知识只展示不可勾
    next[relationKey(item)] = value;
  }
  selectedRelated.value = next;
}

// 新出现的行默认勾选（宁可多挂可撤销）；用户手动取消过的 key 保持 false 不被翻回
watch(
  related,
  (items) => {
    const next = { ...selectedRelated.value };
    for (const item of items) {
      if (item.type !== "diary") continue; // 经验/知识不可勾，不进已选计数
      const key = relationKey(item);
      if (next[key] === undefined) next[key] = true;
    }
    selectedRelated.value = next;
  },
  { immediate: true },
);

/** 用 store 里已加载的资产给关联行补标题 */
function assetTitle(type: HitKind, id: string) {
  if (type === "experience") return library.experiences.find((x) => x.id === id)?.title;
  if (type === "knowledge") return library.knowledge.find((x) => x.id === id)?.title;
  return library.diaries.find((x) => x.id === id)?.title;
}

/** 编辑已有日记：既有关联先落进列表（默认勾选），保存时全量提交才不会误删旧链接 */
function loadLinkedItems(diary: { experienceIds: string[]; knowledgeIds: string[]; relatedDiaryIds?: string[] }) {
  const items: RelatedItem[] = [];
  for (const id of diary.relatedDiaryIds ?? []) {
    items.push({
      type: "diary",
      id,
      title: assetTitle("diary", id) ?? `日记 #${id}`,
      summary: "",
      score: null,
      linked: true,
    });
  }
  for (const id of diary.experienceIds) {
    items.push({
      type: "experience",
      id,
      title: assetTitle("experience", id) ?? `经验 #${id}`,
      summary: "",
      score: null,
      linked: true,
    });
  }
  return items;
}

/** 标题/摘要/正文变化后防抖召回；内容太少时召回没有意义，不打扰后端 */
watch(
  () => [form.title, form.summary, form.content],
  () => {
    window.clearTimeout(recallTimer);
    recallTimer = window.setTimeout(() => void recallRelated(), 900);
  },
);

async function recallRelated() {
  const query = [form.title, form.summary, form.content]
    .map((text) => text.trim())
    .filter(Boolean)
    .join("\n");
  if (query.replace(/\s/g, "").length < 15) return;
  relatedLoading.value = true;
  try {
    // 松阈值（0.4）：保存前的关联挑选宁可多给，由人来筛
    const result = await semanticSearch(query, ["diary", "experience", "knowledge"], 8, 0.4);
    const hits = result.available ? result.hits : [];
    const linkedKeys = new Set(
      relatedList.value.filter((item) => item.linked).map(relationKey),
    );
    relatedList.value = [
      ...relatedList.value.filter((item) => item.linked),
      ...hits
        .filter((hit) => !linkedKeys.has(`${hit.kind}-${hit.id}`))
        .map((hit) => ({
          type: hit.kind,
          id: String(hit.id),
          title: hit.title,
          summary: hit.summary || hit.excerpt || "",
          score: hit.score,
          linked: false,
        })),
    ];
  } catch {
    // 召回是增强信息，失败静默，不阻塞保存主流程
  } finally {
    relatedLoading.value = false;
  }
}

/** 收集保存时要提交的关联：经验/知识不参与（知识经经验卡间接关联）；勾日记 = diary—diary 关联 */
function collectRelatedIds() {
  const relatedDiaryIds = new Set<number>();
  for (const item of related.value) {
    if (!selectedRelated.value[relationKey(item)]) continue;
    if (item.type === "diary") {
      // 勾旧日记 = 只建立 diary—diary 关联；经验卡留在它自己的来源日记下，不重复挂载
      relatedDiaryIds.add(Number(item.id));
    }
  }
  return { relatedDiaryIds: [...relatedDiaryIds] };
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

/* ---------- 标题：Enter 即完成编辑 ---------- */

function commitTitle(event: Event) {
  (event.target as HTMLElement).blur();
}

onBeforeUnmount(() => {
  window.clearTimeout(savedTimer);
  window.clearTimeout(recallTimer);
  window.removeEventListener("resize", resizeAutosize);
});

onMounted(async () => {
  window.addEventListener("resize", resizeAutosize);
  await library.hydrate();
  if (!isEdit.value) {
    // 从草稿中心恢复：?restoreDraft=<id> 灌回表单（草稿保留，保存成功后才删）
    const draftId = String(route.query.restoreDraft ?? "");
    const draft = draftId ? getManualDraft(draftId) : undefined;
    if (draft && draft.type === "diary") {
      const payload = draft.payload as Record<string, string>;
      form.title = payload.title ?? "";
      form.date = payload.date || todayISO();
      form.summary = payload.summary ?? "";
      form.content = payload.content ?? "";
      tags.value = (payload.tags ?? "")
        .split(",")
        .map((t) => t.trim())
        .filter(Boolean);
      restoredDraftId.value = draftId;
      // 清掉 query，避免刷新时重复恢复
      router.replace({ query: { ...route.query, restoreDraft: undefined } });
    }
    void nextTick(() => {
      baseline.value = takeSnapshot();
      resizeAutosize();
    });
    return;
  }
  const diary = await library.fetchDiary(String(route.params.id ?? ""));
  if (!diary) {
    ui.toast("找不到要编辑的日记", "error");
    router.replace("/diaries");
    return;
  }
  form.title = diary.title;
  form.date = diary.date;
  tags.value = [...diary.tags];
  form.summary = diary.summary;
  form.content = diary.content;
  // 既有关联先落列表并默认勾选，保存时全量提交才不会误删旧链接
  relatedList.value = loadLinkedItems(diary);
  // nextTick：等表单回填渲染完，基线才是稳定态
  void nextTick(() => {
    baseline.value = takeSnapshot();
    resizeAutosize();
  });
});

/* ---------- 离开守卫：取消/返回时，新建模式有内容先询问是否存为草稿 ---------- */

const showCloseConfirm = ref(false);
/** 恢复自草稿中心的草稿 id：保存成功后才删除，恢复本身不动草稿 */
const restoredDraftId = ref("");

const editorHasContent = computed(
  () => Boolean(form.title.trim() || form.summary.trim() || form.content.trim() || tags.value.length),
);

function leaveEditor() {
  if (isEdit.value) {
    // 编辑已有日记：日记本体已在库里，只提示未保存的修改
    if (dirty.value && !window.confirm("有未保存的修改，确定离开？")) {
      return;
    }
    goBack();
    return;
  }
  if (editorHasContent.value) {
    showCloseConfirm.value = true;
    return;
  }
  goBack();
}

function discardDraft() {
  showCloseConfirm.value = false;
  // 从草稿中心恢复的：放弃后回到草稿中心；否则回日记列表
  if (restoredDraftId.value) router.push("/drafts");
  else goBack();
  ui.toast("已放弃未保存的内容");
}

function saveAsDraft() {
  showCloseConfirm.value = false;
  const payload = {
    title: form.title,
    date: form.date,
    summary: form.summary,
    content: form.content,
    tags: tags.value.join(","),
  };
  if (restoredDraftId.value) {
    // 从草稿恢复后再存：覆盖原草稿，不产生重复条目，然后回草稿中心
    updateManualDraft(restoredDraftId.value, "diary", form.title, payload);
    ui.toast("已存入草稿中心");
    router.push("/drafts");
    return;
  }
  saveManualDraft("diary", form.title, payload);
  goBack();
  ui.toast("已存入草稿中心");
}

/* ---------- AI 整理：有未保存修改时先确认覆盖风险 ---------- */

const confirmOrganize = ref(false);

function requestOrganize() {
  if (dirty.value) {
    confirmOrganize.value = true;
    return;
  }
  void organize();
}

async function organize() {
  if (!canOrganize.value) return;
  organizing.value = true;
  organizeError.value = "";
  try {
    const result = await generateDiary(form.content);
    form.title = result.title;
    form.summary = result.summary ?? "";
    form.content = result.content;
    tags.value = [...(result.tags ?? [])];
    candidates.value = (result.experiences ?? []).map((item) => ({
      ...item,
      keep: false,
      keepKnowledge: false,
    }));
    organized.value = true;
    ui.toast(candidates.value.length ? "已整理，勾选要留下的经验后再保存" : "已整理日记");
  } catch (error) {
    organizeError.value = errorMessage(error, "整理失败");
    ui.toast(organizeError.value, "error");
  } finally {
    organizing.value = false;
  }
}

async function saveSelectedExperiences(diaryId: string) {
  const selected = candidates.value.filter((item) => item.keep);
  for (const item of selected) {
    const knowledge = item.keepKnowledge ? item.knowledge : null;
    await createExperience({
      diaryId,
      title: item.title,
      problem: item.problem,
      cause: item.cause,
      solution: item.solution,
      lesson: item.lesson,
      domain: item.domain,
      tags: item.tags ?? [],
      newKnowledge: knowledge
        ? [
            {
              title: knowledge.title,
              category: knowledge.category,
              domain: knowledge.domain,
              summary: knowledge.summary,
              content: knowledge.content ?? "",
              tags: knowledge.tags ?? [],
            },
          ]
        : [],
    });
  }
  if (selected.length) {
    await Promise.all([library.refreshExperiences(), library.refreshKnowledge()]);
  }
}

async function save() {
  if (!canSave.value) return;
  const summary = form.summary.trim() || form.content.replace(/[#>*`\-\n]/g, " ").trim().slice(0, 60);
  // 经验不跨日记挂载：创建时恒空；编辑时不传该字段，由 store 回落既有关联（后端会过滤跨源行）
  // 知识不再直接挂日记：创建/编辑都不传 knowledgeIds（编辑保存由 store 清理遗留直接关联）
  const { relatedDiaryIds } = collectRelatedIds();
  const experienceIds: number[] | undefined = isEdit.value ? undefined : [];
  saving.value = true;
  saveFailed.value = false;
  try {
    const id = isEdit.value
      ? String(route.params.id)
      : await library.createDiary({
          title: form.title.trim(),
          date: form.date,
          tags: tags.value,
          summary,
          content: form.content,
          origin: "manual",
          experienceIds,
          relatedDiaryIds,
        });
    if (isEdit.value) {
      await library.updateDiary(id, {
        title: form.title.trim(),
        date: form.date,
        tags: tags.value,
        summary,
        content: form.content,
        experienceIds,
        relatedDiaryIds,
      });
    }
    if (!isEdit.value && restoredDraftId.value) {
      // 草稿已正式落库，删除草稿记录
      removeManualDraft(restoredDraftId.value);
      restoredDraftId.value = "";
    }
    try {
      await saveSelectedExperiences(id);
    } catch (error) {
      ui.toast(errorMessage(error, "日记已保存，经验没有写上。可以到详情里再提炼。"), "error");
      router.push(`/diaries/${id}`);
      return;
    }
    const kept = candidates.value.some((item) => item.keep);
    ui.toast(kept ? "日记和勾选的经验已保存" : isEdit.value ? "日记已更新" : "日记已保存");
    // 就地成功反馈，再执行原有跳转
    savedFlash.value = true;
    savedTimer = window.setTimeout(() => router.push(`/diaries/${id}`), 800);
  } catch (error) {
    saveFailed.value = true;
    ui.toast(errorMessage(error, "保存失败"), "error");
  } finally {
    saving.value = false;
  }
}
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

/* ---------- AI 整理：与草稿页经验提炼同构的结构化卡片 ---------- */
.ai-body {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 14px 16px;
}

.exp-card {
  border: 1px solid var(--line);
  border-radius: 8px;
  transition: border-color 0.15s, background 0.15s;
}

/* 勾选留下的卡片轻微提亮，与未选的区分开 */
.exp-card.is-kept {
  border-color: var(--line-1);
  background: var(--hover);
}

.exp-card-head {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 10px 12px;
  border-bottom: 1px solid var(--line-2);
  cursor: pointer;
}

.exp-card-index {
  color: var(--faint);
  font-size: 10px;
  font-family: "IBM Plex Mono", monospace;
}

.exp-card-title {
  flex: 1;
  min-width: 0;
  color: var(--ink-2);
  font-size: 13px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.exp-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
  padding: 12px;
}

/* 候选字段是只读展示，样式与草稿页经验提炼的输入态同构 */
.exp-field {
  border: 1px solid var(--line);
  border-radius: 6px;
}

.exp-field label {
  display: block;
  padding: 8px 12px 0;
  color: var(--mute);
  font-size: 11px;
}

.exp-field label i {
  font-style: normal;
  color: var(--faint);
  font-size: 10px;
  margin-right: 7px;
  font-family: "IBM Plex Mono", monospace;
}

.exp-field p {
  margin: 0;
  padding: 6px 12px 10px;
  color: var(--ink-2);
  font-size: 13px;
  line-height: 1.7;
  white-space: pre-wrap;
}

.exp-card-extra {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 0 12px 12px;
  color: var(--mute);
  font-size: 12px;
  cursor: pointer;
}

/* 复选框：无彩体系，与草稿页相关记录同款 */
.exp-card input[type="checkbox"],
.exp-card-extra input[type="checkbox"] {
  appearance: none;
  flex: 0 0 auto;
  width: 15px;
  height: 15px;
  border: 1px solid var(--line-1);
  border-radius: 4px;
  background: transparent;
  cursor: pointer;
  position: relative;
  transition: background 0.14s, border-color 0.14s;
}

.exp-card input[type="checkbox"]:hover:not(:disabled),
.exp-card-extra input[type="checkbox"]:hover:not(:disabled) {
  background: var(--hover);
}

.exp-card input[type="checkbox"]:checked,
.exp-card-extra input[type="checkbox"]:checked {
  background: var(--ink);
  border-color: var(--ink);
}

.exp-card input[type="checkbox"]:checked::after,
.exp-card-extra input[type="checkbox"]:checked::after {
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

.exp-card input[type="checkbox"]:disabled,
.exp-card-extra input[type="checkbox"]:disabled {
  opacity: 0.4;
  cursor: not-allowed;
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

/* ---------- 相关记录：与草稿中心同构——浅底圆角块列表，整行可勾选 ---------- */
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

/* 匹配度对齐日记详情页：无边框的淡色两位小数 */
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

  .sticky-bar {
    padding-bottom: calc(12px + env(safe-area-inset-bottom));
  }
}
</style>

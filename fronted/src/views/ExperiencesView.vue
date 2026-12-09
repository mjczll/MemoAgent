<template>
  <!-- Minimal Knowledge Archive：内容自限 1280px 居中（外层 main-stack wide 由路由 meta 提供） -->
  <div class="fade-in page-content">
    <!-- 从草稿中心恢复：背景渲染草稿中心页面，恢复弹窗浮于其上，不露出经验列表 -->
    <DraftsCenterView v-if="restoreMode" style="width: min(100%, 1180px); margin-inline: auto" />
    <template v-else>
    <!-- 页头：与日记/知识库同一套 page-head 结构 -->
    <div class="page-head">
      <div class="grow">
        <h1 class="h1">经验</h1>
        <p class="lede" style="margin-bottom: 0">
          共 {{ library.experiences.length }} 条 · 将问题、原因与解决方案，沉淀为可复用的经验。
        </p>
      </div>
      <button type="button" class="btn primary" @click="openCreate">新建经验</button>
    </div>

    <!-- 筛选：与日记/知识库同一套 FilterBar 组件 -->
    <FilterBar>
      <FilterSearch
        v-model="filters.keyword"
        placeholder="搜索问题、解法或经验…"
        @search="writeRoute"
      />
      <FilterSelect
        v-model="filters.domain"
        :options="domainOptions"
        label="领域"
        aria-label="按领域筛选"
        @update:model-value="writeRoute"
      />
    </FilterBar>

    <!-- 错误态：轻量线性图标 + 实际错误信息 + 重试 -->
    <div v-if="loadError" class="xp-state">
      <svg class="xp-state-icon" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" aria-hidden="true">
        <circle cx="8" cy="8" r="6.2" />
        <path d="M8 5.2v3.4" /><path d="M8 10.6h.01" />
      </svg>
      <b class="xp-state-title">经验加载失败</b>
      <p class="xp-state-hint">{{ loadError }}（后端数据不可用，以下内容不完整）</p>
      <button type="button" class="btn primary sm" @click="retry">重新加载</button>
    </div>

    <template v-else>
      <!-- 知识档案卡：3 列 → 1100px 以下 2 列 → 680px 以下 1 列 -->
      <div class="archive-grid">
        <router-link
          v-for="item in list"
          :key="item.id"
          class="xp-card"
          :to="`/experiences/${item.id}`"
        >
          <!-- 标题行：圆点 + 标题同一视觉行（圆点对齐首行），领域徽标保持右上 -->
          <div class="xp-head-row">
            <span class="xp-dot" aria-hidden="true" />
            <h3 class="xp-card-title">{{ item.title }}</h3>
            <span class="xp-domain">{{ item.domain }}</span>
          </div>

          <div class="xp-meta">
            <span class="xp-meta-date">{{ item.createdAt.slice(0, 10) }}</span>
            <span class="xp-meta-sep" aria-hidden="true">·</span>
            <span class="xp-meta-links">
              <SvgIcon name="knowledge" :size="11" />
              关联知识 <span class="xp-meta-num">{{ item.knowledgeIds.length }}</span>
            </span>
          </div>

          <!-- 摘要：问题 / 经验 两行结构化，标签弱化 + 内容受限截断 -->
          <div class="xp-summary">
            <div class="xp-row">
              <span class="xp-row-label">问题</span>
              <p class="xp-row-text">{{ item.problem || "—" }}</p>
            </div>
            <div class="xp-row">
              <span class="xp-row-label">经验</span>
              <p class="xp-row-text">{{ item.lesson || "—" }}</p>
            </div>
          </div>

          <div v-if="item.tags.length" class="xp-tags">
            <span v-for="tag in item.tags.slice(0, 4)" :key="tag" class="xp-tag"># {{ tag }}</span>
            <span v-if="item.tags.length > 4" class="xp-tag xp-tag-more">+{{ item.tags.length - 4 }}</span>
          </div>

          <div class="xp-foot">
            <span>查看经验详情</span>
            <svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <path d="M4.5 11.5 11.5 4.5" /><path d="M5.5 4.5h6v6" />
            </svg>
          </div>
        </router-link>
      </div>

      <!-- 空态：轻量 layers 图标，与页面同一设计语言 -->
      <div v-if="!list.length" class="xp-state">
        <svg class="xp-state-icon" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <path d="m8 1.8 6.2 3.4L8 8.6 1.8 5.2 8 1.8Z" />
          <path d="m1.8 8.4 6.2 3.4 6.2-3.4" />
          <path d="m1.8 11.4 6.2 3.4 6.2-3.4" />
        </svg>
        <b class="xp-state-title">还没有匹配的经验卡</b>
        <p class="xp-state-hint">尝试调整搜索条件，手动新建经验，或通过对话沉淀。</p>
        <button type="button" class="btn primary sm" @click="router.push('/')">去对话 →</button>
      </div>
    </template>
    </template>

    <!-- 手动新建经验卡：经验必须归属一篇来源日记（后端 diaryId @NotNull 兜底）；
         点蒙层/✕误关时若有内容，先询问是否存为草稿（草稿中心可恢复） -->
    <ModalDialog v-model="showCreate" title="新建经验卡" width="680px" guard-close @request-close="handleRequestClose">
      <div class="stack">
        <div class="field">
          <label>来源日记（必选，经验归属于一篇日记）</label>
          <select v-model="createForm.diaryId" class="input" aria-label="选择来源日记">
            <option value="" disabled>选择来源日记…</option>
            <option v-for="d in diaryOptions" :key="d.id" :value="d.id">{{ d.label }}</option>
          </select>
          <p v-if="!library.diaries.length" class="small faint" style="margin: 4px 0 0">
            还没有日记，先写一篇日记再回来沉淀经验。
          </p>
        </div>
        <div class="field">
          <label>标题</label>
          <input v-model="createForm.title" class="input" maxlength="200" placeholder="例如：Redis 缓存击穿的排查思路" />
        </div>
        <div class="field">
          <label>领域</label>
          <SuggestCombo
            v-model="createForm.domain"
            :options="domainChoices"
            :maxlength="64"
            placeholder="选择已有领域，或输入新领域"
            aria-label="选择领域"
          />
        </div>
        <div class="field">
          <label>问题（必填）</label>
          <textarea v-model="createForm.problem" class="textarea" style="min-height: 72px" placeholder="当时遇到了什么问题？" />
        </div>
        <div class="field">
          <label>原因</label>
          <textarea v-model="createForm.cause" class="textarea" style="min-height: 60px" placeholder="问题背后的原因" />
        </div>
        <div class="field">
          <label>解决方案</label>
          <textarea v-model="createForm.solution" class="textarea" style="min-height: 60px" placeholder="具体怎么解决的" />
        </div>
        <div class="field">
          <label>经验</label>
          <textarea v-model="createForm.lesson" class="textarea" style="min-height: 60px" placeholder="下次遇到同类问题可以复用什么" />
        </div>
        <div class="field">
          <label>标签（逗号分隔）</label>
          <input v-model="createForm.tagsText" class="input" placeholder="Redis, 缓存" />
        </div>
      </div>
      <template #foot>
        <div class="row" style="justify-content: flex-end; width: 100%">
          <!-- 取消与点蒙层/✕ 同守卫：有内容时先询问是否存为草稿 -->
          <button class="btn" @click="handleRequestClose">取消</button>
          <button class="btn primary" :disabled="!canCreate || creating" @click="create">
            {{ creating ? "保存中…" : "保存" }}
          </button>
        </div>
      </template>
    </ModalDialog>

    <!-- 误关确认：是否把已填内容存为草稿 -->
    <ModalDialog v-model="showCloseConfirm" title="是否保存为草稿？" variant="confirm" width="420px">
      <p class="small" style="margin: 0">
        弹窗里有未保存的内容。可以先存为草稿（在草稿中心恢复继续填写），也可以放弃这些内容。
      </p>
      <template #foot>
        <div class="row" style="justify-content: flex-end; width: 100%; gap: 8px">
          <button class="btn sm" @click="showCloseConfirm = false">继续编辑</button>
          <button class="btn sm" @click="discardCreate">不保存</button>
          <button class="btn primary sm" @click="saveAsDraft">保存为草稿</button>
        </div>
      </template>
    </ModalDialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { createExperience } from "@/api/experience";
import { errorMessage } from "@/api/http";
import SvgIcon from "@/components/base/SvgIcon.vue";
import FilterBar from "@/components/base/FilterBar.vue";
import FilterSearch from "@/components/base/FilterSearch.vue";
import FilterSelect from "@/components/base/FilterSelect.vue";
import ModalDialog from "@/components/base/ModalDialog.vue";
import SuggestCombo from "@/components/base/SuggestCombo.vue";
import DraftsCenterView from "@/views/DraftsCenterView.vue";
import { useFilterSync } from "@/lib/filterSync";
import { getManualDraft, removeManualDraft, saveManualDraft, updateManualDraft } from "@/lib/manualDrafts";
import { useLibraryStore } from "@/stores/library";
import { useUiStore } from "@/stores/ui";

const router = useRouter();
const route = useRoute();

/** 恢复草稿模式：页面主体隐藏、只显示恢复弹窗（setup 同步判定，避免列表闪现） */
const restoreMode = ref(Boolean(route.query.restoreDraft));
const library = useLibraryStore();
const ui = useUiStore();

// 恢复草稿期间侧栏高亮「草稿中心」而非经验页：路由仍在 /experiences，靠全局状态旁路
ui.draftRestoreActive = restoreMode.value;
watch(restoreMode, (v) => (ui.draftRestoreActive = v));
onBeforeUnmount(() => (ui.draftRestoreActive = false));

/** 领域会随记录无限增长，所以用下拉而不是胶囊（筛选语言规范） */
const { filters, applyRoute, writeRoute } = useFilterSync({
  routeName: "experiences",
  defaults: {
    keyword: "",
    domain: "all",
  },
});

const domainOptions = computed(() => {
  const counts = library.domainCounts;
  const names = Object.keys(counts).sort((a, b) => (counts[b] ?? 0) - (counts[a] ?? 0));
  return [
    { value: "all", label: "全部领域", count: library.experiences.length },
    ...names
      .filter((n) => library.experiences.some((e) => e.domain === n))
      .map((n) => ({ value: n, label: n, count: library.experiences.filter((e) => e.domain === n).length })),
  ];
});

const list = computed(() => {
  const q = filters.keyword.trim().toLowerCase();
  return library.experiences
    .filter((e) => (filters.domain === "all" ? true : e.domain === filters.domain))
    .filter((e) =>
      !q
        ? true
        : [e.title, e.problem, e.cause, e.solution, e.lesson, e.tags.join(" ")]
            .join(" ")
            .toLowerCase()
            .includes(q),
    );
});

// 首次进入时从 URL 恢复筛选状态（客户端过滤是响应式的，无需手动触发查询）
applyRoute();

const loadError = computed(() => library.experiencesError);

/** 后端不可用时的重试入口 */
async function retry() {
  await library.refreshExperiences();
}

/* ---------- 手动新建经验卡：来源日记必选 ---------- */

const showCreate = ref(false);
const creating = ref(false);
const createForm = reactive({
  diaryId: "",
  title: "",
  domain: "",
  problem: "",
  cause: "",
  solution: "",
  lesson: "",
  tagsText: "",
});

const diaryOptions = computed(() =>
  library.diaries.map((d) => ({
    id: d.id,
    label: `${d.title}（${d.date}）`,
  })),
);

/** 领域候选 = 已有经验的领域去重（经验与知识领域口径一致，但不混用知识页的候选） */
const domainChoices = computed(() =>
  [...new Set(library.experiences.map((e) => e.domain).filter(Boolean))].sort((a, b) => a.localeCompare(b)),
);

const canCreate = computed(() =>
  Boolean(createForm.diaryId && createForm.title.trim() && createForm.problem.trim()),
);

/* ---------- 误关守卫：点蒙层/✕ 时询问是否存为草稿 ---------- */

const showCloseConfirm = ref(false);

const createHasContent = computed(() =>
  Object.values(createForm).some((v) => String(v).trim() !== ""),
);

function handleRequestClose() {
  if (createHasContent.value) {
    showCloseConfirm.value = true;
    return;
  }
  showCreate.value = false;
  // 恢复草稿模式下关闭弹窗：回草稿中心（正常新建则留在本页）
  if (restoreMode.value) router.push("/drafts");
}

function discardCreate() {
  showCloseConfirm.value = false;
  showCreate.value = false;
  ui.toast("已放弃未保存的内容");
  // 从草稿中心恢复的：放弃后回到草稿中心
  if (restoredDraftId.value) router.push("/drafts");
}

function saveAsDraft() {
  showCloseConfirm.value = false;
  showCreate.value = false;
  if (restoredDraftId.value) {
    // 从草稿恢复后再存：覆盖原草稿，不产生重复条目，然后回草稿中心
    updateManualDraft(restoredDraftId.value, "experience", createForm.title, { ...createForm });
    ui.toast("已存入草稿中心");
    router.push("/drafts");
    return;
  }
  saveManualDraft("experience", createForm.title, { ...createForm });
  ui.toast("已存入草稿中心");
}

/** 恢复自草稿中心的草稿 id：保存成功后才删除，恢复本身不动草稿 */
const restoredDraftId = ref("");

/* ---------- 从草稿中心恢复：?restoreDraft=<id> 灌回表单（草稿保留，保存成功后才删） ---------- */

onMounted(async () => {
  const draftId = String(route.query.restoreDraft ?? "");
  if (!draftId) {
    restoreMode.value = false;
    return;
  }
  const draft = getManualDraft(draftId);
  if (!draft || draft.type !== "experience") {
    // 草稿不存在（已删/类型不符）：恢复隐藏，正常显示经验页
    restoreMode.value = false;
    return;
  }
  if (!library.diaries.length) await library.refreshDiaries();
  Object.assign(createForm, {
    diaryId: "",
    title: "",
    domain: "",
    problem: "",
    cause: "",
    solution: "",
    lesson: "",
    tagsText: "",
    ...draft.payload,
  });
  restoredDraftId.value = draftId;
  showCreate.value = true;
  // 清掉 query，避免刷新时重复恢复
  router.replace({ query: { ...route.query, restoreDraft: undefined } });
});

async function openCreate() {
  // 来源日记下拉按需加载
  if (!library.diaries.length) await library.refreshDiaries();
  Object.assign(createForm, {
    diaryId: "",
    title: "",
    domain: "",
    problem: "",
    cause: "",
    solution: "",
    lesson: "",
    tagsText: "",
  });
  showCreate.value = true;
}

async function create() {
  if (!canCreate.value || creating.value) return;
  creating.value = true;
  const tags = createForm.tagsText
    .split(/[,，、\s]+/)
    .map((t) => t.trim())
    .filter(Boolean);
  try {
    const experience = await createExperience({
      diaryId: createForm.diaryId,
      title: createForm.title.trim(),
      problem: createForm.problem.trim(),
      cause: createForm.cause.trim() || undefined,
      solution: createForm.solution.trim() || undefined,
      lesson: createForm.lesson.trim() || undefined,
      domain: createForm.domain.trim() || undefined,
      tags,
    });
    showCreate.value = false;
    if (restoredDraftId.value) {
      // 草稿已正式落库，删除草稿记录
      removeManualDraft(restoredDraftId.value);
      restoredDraftId.value = "";
    }
    ui.toast("经验卡已创建");
    await library.refreshExperiences();
    router.push(`/experiences/${experience.id}`);
  } catch (error) {
    ui.toast(errorMessage(error, "创建失败"), "error");
  } finally {
    creating.value = false;
  }
}
</script>

<style scoped>
/* ---------- 内容容器：宽屏 1280px 居中 ---------- */
.page-content {
  width: min(100%, 1280px);
  margin-inline: auto;
}

/* ---------- 档案卡网格 ---------- */
.archive-grid {
  display: grid;
  gap: 14px;
  grid-template-columns: repeat(3, minmax(0, 1fr));
}

@media (max-width: 1100px) {
  .archive-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 680px) {
  .archive-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

/* ---------- 知识档案卡 ---------- */
.xp-card {
  display: flex;
  flex-direction: column;
  min-height: 200px;
  padding: 16px 18px;
  background: var(--surface);
  /* 静置边框比工具栏高一档（--line-2）：卡片区浮在星尘纸面上，需要清晰但克制的轮廓 */
  border: 1px solid var(--line-2);
  border-radius: 10px;
  cursor: pointer;
  transition:
    background-color 160ms ease,
    border-color 160ms ease,
    transform 160ms ease;
}

.xp-card:hover {
  background: var(--surface-2);
  border-color: var(--line-1);
  transform: translateY(-2px);
}

.xp-card:focus-visible {
  outline: 1px solid var(--accent-line);
  outline-offset: 2px;
}

/* 标题行：8px 圆点列 + 标题列 + 徽标列；圆点与标题首行垂直对齐 */
.xp-head-row {
  display: grid;
  grid-template-columns: 8px minmax(0, 1fr) auto;
  gap: 9px;
  align-items: start;
}

.xp-dot {
  flex: 0 0 auto;
  width: 8px;
  height: 8px;
  margin-top: 7px; /* 首行行高约 23px，圆点 8px 居中于首行 */
  border-radius: 50%;
  background: #e8c07d;
}

.xp-domain {
  max-width: 10em;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--surface-2);
  color: var(--mute);
  font-size: 10.5px;
  line-height: 1.6;
}

.xp-card:hover .xp-domain {
  background: var(--paper-2);
}

/* 标题：卡片视觉焦点，两行省略并保持高度一致 */
.xp-card-title {
  margin: 0;
  min-height: 46px;
  color: var(--ink);
  font-size: 15px;
  font-weight: 600;
  line-height: 1.55;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

/* 元信息：小圆点分隔 + 等宽数字 */
.xp-meta {
  display: flex;
  align-items: center;
  gap: 7px;
  margin-top: 10px;
  color: var(--mute);
  font-size: 11.5px;
}

.xp-meta-date {
  font-family: var(--mono);
}

.xp-meta-sep {
  color: var(--faint);
}

.xp-meta-links {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.xp-meta-num {
  font-family: var(--mono);
}

/* 摘要：30px 标签列 + 内容列；问题/经验各限两行，段落间距 9px */
.xp-summary {
  display: flex;
  flex-direction: column;
  gap: 9px;
  margin-top: 12px;
}

.xp-row {
  display: grid;
  grid-template-columns: 30px minmax(0, 1fr);
  gap: 8px;
  align-items: baseline;
}

.xp-row-label {
  color: var(--mute);
  font-size: 11px;
  font-weight: 500;
}

.xp-row-text {
  margin: 0;
  color: var(--ink-2);
  font-size: 13px;
  line-height: 1.7;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

/* 标签：弱化胶囊，中性色统一 */
.xp-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
  margin-top: 12px;
}

.xp-tag {
  display: inline-flex;
  align-items: center;
  height: 23px;
  padding: 0 9px;
  border-radius: 999px;
  background: var(--surface-2);
  color: var(--mute);
  font-size: 11px;
  line-height: 1;
  white-space: nowrap;
}

.xp-tag-more {
  color: var(--faint);
}

.xp-card:hover .xp-tag {
  background: var(--paper-2);
}

/* 卡片底：极弱分隔线 + 弱化文字（mute，hover 提亮一档），不加独立按钮 */
.xp-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: auto;
  padding-top: 12px;
  border-top: 1px solid var(--line);
  color: var(--mute);
  font-size: 11px;
  transition: color 140ms ease;
}

.xp-foot svg {
  width: 12px;
  height: 12px;
  transition: transform 140ms ease, color 140ms ease;
}

.xp-card:hover .xp-foot {
  color: var(--ink-2);
}

.xp-card:hover .xp-foot svg {
  transform: translateX(2px);
}

/* ---------- 空态 / 错误态 ---------- */
.xp-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  padding: 44px 24px;
  text-align: center;
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: 10px;
}

.xp-state-icon {
  width: 30px;
  height: 30px;
  color: var(--mute);
  margin-bottom: 6px;
}

.xp-state-title {
  color: var(--ink);
  font-size: 14px;
}

.xp-state-hint {
  margin: 0 0 8px;
  color: var(--mute);
  font-size: 12.5px;
  line-height: 1.7;
}

/* 减少动态效果：悬浮位移一并关闭 */
@media (prefers-reduced-motion: reduce) {
  .xp-card,
  .xp-card:hover,
  .xp-foot svg,
  .xp-card:hover .xp-foot svg {
    transition: none;
    transform: none;
  }
}
</style>

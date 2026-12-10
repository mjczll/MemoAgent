<template>
  <!-- Minimal Knowledge Archive：内容自限 1280px 居中（外层 main-stack wide 由路由 meta 提供） -->
  <div class="fade-in page-content">
    <!-- 页头：与日记/知识库同一套 page-head 结构 -->
    <div class="page-head">
      <div class="grow">
        <h1 class="h1">经验</h1>
        <p class="lede" style="margin-bottom: 0">
          共 {{ library.experiences.length }} 条，将问题、原因与解决方案，沉淀为可复用的经验。
        </p>
      </div>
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

    <!-- 标签多选筛选：与日记列表页同款 TagChips -->
    <div v-if="tagOptions.length" style="margin-bottom: 12px">
      <TagChips
        :model-value="selectedTags"
        :options="tagOptions"
        @update:model-value="onTagsChange"
      />
    </div>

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
        <p class="xp-state-hint">尝试调整搜索条件，或通过对话沉淀。</p>
        <button type="button" class="btn primary sm" @click="router.push('/')">去对话 →</button>
      </div>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed } from "vue";
import { useRouter } from "vue-router";
import SvgIcon from "@/components/base/SvgIcon.vue";
import FilterBar from "@/components/base/FilterBar.vue";
import FilterSearch from "@/components/base/FilterSearch.vue";
import FilterSelect from "@/components/base/FilterSelect.vue";
import TagChips from "@/components/base/TagChips.vue";
import { useFilterSync } from "@/lib/filterSync";
import { useLibraryStore } from "@/stores/library";

const router = useRouter();
const library = useLibraryStore();

/** 领域会随记录无限增长，所以用下拉而不是胶囊（筛选语言规范） */
const { filters, applyRoute, writeRoute } = useFilterSync({
  routeName: "experiences",
  defaults: {
    keyword: "",
    domain: "all",
    tags: "",
  },
});

/** 多选标签在 URL 里以逗号连接的字符串存取（与日记列表页同款） */
const selectedTags = computed(() =>
  filters.tags.split(",").map((item) => item.trim()).filter(Boolean),
);

function onTagsChange(tags: string[]) {
  filters.tags = tags.join(",");
  writeRoute();
}

/** 标签计数由 store 缓存的经验全量本地算出（与日记列表页 tagOptions 同口径） */
const tagOptions = computed(() => {
  const counts = new Map<string, number>();
  for (const item of library.experiences) {
    for (const name of item.tags ?? []) {
      counts.set(name, (counts.get(name) ?? 0) + 1);
    }
  }
  return [...counts.entries()]
    .sort((a, b) => b[1] - a[1])
    .map(([value, count]) => ({ value, label: value, count }));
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
    // 标签多选：命中任一所选标签即显示（与日记列表页标签筛选同语义）
    .filter((e) => (selectedTags.value.length ? selectedTags.value.some((t) => e.tags.includes(t)) : true))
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

<template>
  <div class="fade-in">
    <div class="page-head">
      <div class="grow">
        <h1 class="h1">日记</h1>
        <p class="lede" style="margin-bottom: 0">
          {{
            error
              ? "后端数据不可用，列表未加载。"
              : `全部原始记录都在这里：${stats.interviewOrigin} 篇来自采访，${stats.diaries - stats.interviewOrigin - (stats.reviewOrigin ?? 0)} 篇手动记录${(stats.reviewOrigin ?? 0) ? `，${stats.reviewOrigin} 篇复盘` : ""}。`
          }}
        </p>
      </div>
      <button class="btn primary" @click="router.push('/diaries/new')">写日记</button>
    </div>

    <FilterBar>
      <FilterSearch
        v-model="filters.keyword"
        placeholder="搜索标题、摘要或正文…"
        @search="onFilterChange"
      />
      <FilterSegment
        v-model="filters.origin"
        :options="originOptions"
        aria-label="按来源筛选"
        @update:model-value="onFilterChange"
      />
      <FilterSegment
        v-model="filters.sort"
        :options="sortOptions"
        aria-label="排序方式"
        @update:model-value="onFilterChange"
      />
    </FilterBar>

    <div v-if="tagOptions.length" style="margin-bottom: 12px">
      <TagChips
        :model-value="selectedTags"
        :options="tagOptions"
        @update:model-value="onTagsChange"
      />
    </div>

    <div class="panel">
      <div class="panel-head">
        <b>{{ error ? "加载失败" : `共 ${total} 篇` }}</b>
        <span class="spacer" />
        <span class="small faint">{{
          error
            ? "后端数据不可用，以下内容不完整"
            : loading
              ? "正在从后端加载…"
              : "点击任意一条进入详情"
        }}</span>
        <button v-if="error && list.length" class="btn sm" @click="load">重试</button>
      </div>
      <!-- 有缓存画面时失败不整页替换：保住列表，头部已提示「后端数据不可用，以下内容不完整」 -->
      <div v-if="error && !list.length" class="panel-body">
        <EmptyState icon="⚠" title="日记加载失败" :hint="error">
          <button class="btn primary sm" @click="load">重试</button>
        </EmptyState>
      </div>
      <div v-else class="list">
        <div
          v-for="item in list"
          :key="item.id"
          class="list-row"
          @click="router.push(`/diaries/${item.id}`)"
        >
          <div class="title">
            <b>{{ item.title }}</b>
            <span class="tag accent origin-inline">{{ originLabel(item.origin) }}</span>
          </div>
          <div class="meta">
            <span>{{ item.date }}</span>
            <span>{{ relative(item.createdAt) }}</span>
            <span>经验 {{ item.experienceCount ?? item.experienceIds.length }} · 知识 {{ item.knowledgeCount ?? item.knowledgeIds.length }}</span>
          </div>
          <div class="desc">{{ item.summary }}</div>
        </div>
      </div>
      <EmptyState
        v-if="!loading && !error && !list.length"
        icon="📔"
        title="还没有匹配的日记"
        hint="换个关键词或筛选条件，也可以直接写一篇。"
      >
        <button class="btn primary sm" @click="router.push('/diaries/new')">写日记</button>
      </EmptyState>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { useRouter } from "vue-router";
import { errorMessage } from "@/api/http";
import EmptyState from "@/components/base/EmptyState.vue";
import FilterBar from "@/components/base/FilterBar.vue";
import FilterSearch from "@/components/base/FilterSearch.vue";
import FilterSegment from "@/components/base/FilterSegment.vue";
import TagChips from "@/components/base/TagChips.vue";
import { relative } from "@/lib/format";
import { useFilterSync } from "@/lib/filterSync";
import type { Diary } from "@/types";
import { useLibraryStore } from "@/stores/library";

const router = useRouter();
const library = useLibraryStore();

/** 筛选状态以 URL 为唯一事实源：UI 变化 → writeRoute → watch(route) → load */
const { filters, applyRoute, writeRoute } = useFilterSync({
  routeName: "diaries",
  defaults: {
    keyword: "",
    origin: "all",
    tags: "",
    sort: "desc",
    page: "1",
  },
  onChange: () => load(),
});

const list = ref<Diary[]>([]);
const total = ref(0);
/** 初始即 true：首次进入且无查询缓存时，避免先画一帧「还没有匹配的日记」空态 */
const loading = ref(true);
const error = ref("");

/**
 * 标签计数不再单独发请求（原来它比列表晚到，标签行会「跳」出来）：
 * 直接由 store 缓存的日记全量本地算出，口径与后端 tagSummary 一致
 * （每标签覆盖的日记数，不分来源），列表和标签同一帧出现。
 */
const tagOptions = computed(() => {
  const counts = new Map<string, number>();
  for (const diary of library.diaries) {
    for (const name of diary.tags ?? []) {
      counts.set(name, (counts.get(name) ?? 0) + 1);
    }
  }
  return [...counts.entries()]
    .sort((a, b) => b[1] - a[1])
    .map(([value, count]) => ({ value, label: value, count }));
});

const stats = computed(() => library.stats);

const originOptions = [
  { value: "all", label: "全部来源" },
  { value: "manual", label: "用户编写" },
  { value: "interview", label: "采访生成" },
  { value: "review", label: "复盘" },
];

const sortOptions = [
  { value: "desc", label: "最新优先" },
  { value: "asc", label: "最早优先" },
];

async function load() {
  const query = {
    keyword: filters.keyword,
    origin: filters.origin,
    tags: selectedTags.value,
    sort: filters.sort === "asc" ? ("asc" as const) : ("desc" as const),
    page: Number(filters.page) || 1,
    size: 100,
  };
  // stale-while-revalidate：有上次同条件的结果就先画出来（瞬时渲染），
  // 再后台请求真数据覆盖；没缓存才走全屏加载
  const cached = library.cachedDiaryPage(query);
  if (cached) {
    list.value = cached.records;
    total.value = cached.total;
    error.value = "";
  }
  loading.value = !cached;
  try {
    const page = await library.queryDiaries(query);
    list.value = page.records;
    total.value = page.total;
    error.value = "";
  } catch (err) {
    // 失败时若已有缓存则保住缓存画面，仅头部提示不完整
    if (!cached) {
      list.value = [];
      total.value = 0;
    }
    error.value = errorMessage(err, "日记列表加载失败");
  } finally {
    loading.value = false;
  }
}

/** 任何筛选变化：page 归 1，写进 URL；加载由 route watcher 统一触发 */
function onFilterChange() {
  filters.page = "1";
  writeRoute();
}

/** 多选标签在 URL 里以逗号连接的字符串存取（与 useFilterSync 的字符串状态兼容） */
const selectedTags = computed(() =>
  filters.tags.split(",").map((item) => item.trim()).filter(Boolean),
);

function onTagsChange(tags: string[]) {
  filters.tags = tags.join(",");
  onFilterChange();
}

/** 三种来源统一显示成与「采访生成」一致的高亮徽标 */
function originLabel(origin: string) {
  if (origin === "interview") return "采访生成";
  if (origin === "review") return "复盘";
  return "用户编写";
}

onMounted(() => {
  applyRoute();
  // 不再 await library.hydrate()：App.vue 启动时已拉过全量资产，这里重复调用
  // 会把三类资产各翻页拉一遍，把缓存命中前的画面堵成「正在加载」空帧。
  // 统计数字由 store 响应式补齐；列表缓存画在 load() 开头同步完成。
  void load();
});
</script>

<style scoped>
/* 来源徽标紧跟标题文字 */
.origin-inline {
  margin-left: 8px;
  vertical-align: 2px;
  white-space: nowrap;
}

/* 标题 + 徽标同一行，超长时标题省略 */
.list-row .title {
  display: flex;
  align-items: baseline;
  gap: 8px;
  min-width: 0;
}

.list-row .title b {
  flex: 0 1 auto;
  min-width: 0;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.list-row .title .origin-inline {
  flex: 0 0 auto;
}
</style>

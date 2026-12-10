<template>
  <div class="fade-in">
    <div class="page-head">
      <div class="grow">
        <h1 class="h1">知识库</h1>
        <p class="lede" style="margin-bottom: 0">
          {{
            loadError
              ? "后端数据不可用，列表未加载。"
              : `共 ${library.knowledge.length} 条知识，已掌握 ${stats.mastered} 条（${stats.masteryRate}%），涵盖 ${knownDomains.length} 个领域。`
          }}
        </p>
      </div>
    </div>

    <FilterBar>
      <FilterSearch
        v-model="filters.keyword"
        placeholder="搜索标题、摘要或正文…"
        @search="writeRoute"
      />
      <FilterSelect
        v-model="filters.domain"
        :options="domainOptions"
        label="领域"
        aria-label="按领域筛选"
        @update:model-value="writeRoute"
      />
      <FilterSegment
        v-model="filters.mastery"
        :options="masteryOptions"
        aria-label="按掌握度筛选"
        @update:model-value="writeRoute"
      />
    </FilterBar>

    <!-- 标签多选筛选：与日记/经验列表页同款 TagChips -->
    <div v-if="tagOptions.length" style="margin-bottom: 12px">
      <TagChips
        :model-value="selectedTags"
        :options="tagOptions"
        @update:model-value="onTagsChange"
      />
    </div>

    <div v-if="loadError" class="panel">
      <div class="panel-body">
        <EmptyState icon="⚠" title="知识库加载失败" :hint="`${loadError}（后端数据不可用，以下内容不完整）`">
          <button type="button" class="btn primary sm" @click="retry">重试</button>
        </EmptyState>
      </div>
    </div>

    <template v-else>
      <div class="stack">
        <div v-for="group in groups" :key="group.category" class="panel">
          <div class="panel-head">
            <b>{{ group.category }}</b>
            <span class="spacer" />
            <span class="small faint">{{ group.items.length }} 条</span>
          </div>
          <div class="list">
            <div
              v-for="item in group.items"
              :key="item.id"
              class="list-row"
              @click="router.push(`/knowledge/${item.id}`)"
            >
              <div class="title">
                <b>{{ item.title }}</b>
                <span class="tag" :class="{ ok: item.mastery === '已掌握', warn: item.mastery === '待补充' }">
                  {{ item.mastery }}
                </span>
              </div>
              <div class="meta">
                <span>{{ item.domain }}</span>
                <span>{{ item.category }}</span>
                <span>互链 {{ item.relatedIds.length }}</span>
                <span v-if="item.sourceExperienceIds.length">来源经验 {{ item.sourceExperienceIds.length }}</span>
                <span>{{ relative(item.updatedAt) }}更新</span>
              </div>
              <div class="desc">{{ previewText(item) }}</div>
              <div v-if="item.tags.length" class="kb-tags">
                <span v-for="tag in item.tags.slice(0, 4)" :key="tag" class="kb-tag">{{ tag }}</span>
                <span v-if="item.tags.length > 4" class="kb-tag more">+{{ item.tags.length - 4 }}</span>
              </div>
            </div>
          </div>
        </div>
      </div>

      <EmptyState
        v-if="!groups.length"
        icon="📚"
        title="没有匹配的知识条目"
        hint="换个关键词或领域试试。"
      </EmptyState>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, watch } from "vue";
import { useRouter } from "vue-router";
import EmptyState from "@/components/base/EmptyState.vue";
import FilterBar from "@/components/base/FilterBar.vue";
import FilterSearch from "@/components/base/FilterSearch.vue";
import FilterSegment from "@/components/base/FilterSegment.vue";
import FilterSelect from "@/components/base/FilterSelect.vue";
import TagChips from "@/components/base/TagChips.vue";
import { collectDomains } from "@/lib/domain";
import { relative } from "@/lib/format";
import { useFilterSync } from "@/lib/filterSync";
import { useLibraryStore } from "@/stores/library";
import type { Knowledge } from "@/types";
import type { Mastery } from "@/types";

const router = useRouter();
const library = useLibraryStore();

const MASTERIES: Mastery[] = ["已掌握", "部分掌握", "待补充"];

/** 领域无限增长用下拉，掌握度是固定三个枚举用胶囊（筛选语言规范） */
const { filters, applyRoute, writeRoute } = useFilterSync({
  routeName: "knowledge",
  defaults: {
    keyword: "",
    domain: "all",
    mastery: "all",
    tags: "",
  },
});

/** 多选标签在 URL 里以逗号连接的字符串存取（与日记/经验列表页同款） */
const selectedTags = computed(() =>
  filters.tags.split(",").map((item) => item.trim()).filter(Boolean),
);

function onTagsChange(tags: string[]) {
  filters.tags = tags.join(",");
  writeRoute();
}

/** 标签计数由 store 缓存的知识全量本地算出（与日记/经验列表页 tagOptions 同口径） */
const tagOptions = computed(() => {
  const counts = new Map<string, number>();
  for (const item of library.knowledge) {
    for (const name of item.tags ?? []) {
      counts.set(name, (counts.get(name) ?? 0) + 1);
    }
  }
  return [...counts.entries()]
    .sort((a, b) => b[1] - a[1])
    .map(([value, count]) => ({ value, label: value, count }));
});

// 首次进入时从 URL 恢复筛选状态（客户端过滤是响应式的，无需手动触发查询）
applyRoute();

const loadError = computed(() => library.knowledgeError);

/** 后端不可用时的重试入口 */
async function retry() {
  await library.refreshKnowledge();
}

const stats = computed(() => library.stats);
const knownDomains = computed(() => collectDomains(library.knowledge));

const masteryOptions = [
  { value: "all", label: "全部掌握度" },
  ...MASTERIES.map((m) => ({ value: m, label: m })),
];

const domainOptions = computed(() => {
  const counts = new Map<string, number>();
  for (const item of library.knowledge) {
    const name = item.domain.trim();
    if (!name) continue;
    counts.set(name, (counts.get(name) ?? 0) + 1);
  }
  return [
    { value: "all", label: "全部领域", count: library.knowledge.length },
    ...knownDomains.value.map((name) => ({
      value: name,
      label: name,
      count: counts.get(name) ?? 0,
    })),
  ];
});

const filtered = computed(() => {
  const q = filters.keyword.trim().toLowerCase();
  return library.knowledge
    .filter((k) => (filters.domain === "all" ? true : k.domain === filters.domain))
    .filter((k) => (filters.mastery === "all" ? true : k.mastery === filters.mastery))
    // 标签多选：命中任一所选标签即显示（与日记/经验列表页标签筛选同语义）
    .filter((k) => (selectedTags.value.length ? selectedTags.value.some((t) => k.tags.includes(t)) : true))
    .filter((k) =>
      !q
        ? true
        : [k.title, k.summary, k.content, k.tags.join(" "), k.category]
            .join(" ")
            .toLowerCase()
            .includes(q),
    );
});

const groups = computed(() => {
  const map = new Map<string, typeof library.knowledge>();
  filtered.value.forEach((k) => {
    const key = k.category || "未分类";
    const list = map.get(key) ?? [];
    list.push(k);
    map.set(key, list);
  });
  return [...map.entries()].map(([category, items]) => ({ category, items }));
});

/**
 * 行内预览：一行封顶，格式统一。
 * 有正文时优先展示正文（轻量去 Markdown 记号、空白归一）；没有正文时回落摘要。
 */
function previewText(item: Knowledge): string {
  const raw = (item.content ?? "").trim();
  if (!raw) return item.summary ?? "";
  return raw
    .replace(/^#{1,6}\s+/gm, "")
    .replace(/[*`_>[\]]/g, "")
    .replace(/\s+/g, " ")
    .trim();
}

watch(knownDomains, (names) => {
  if (filters.domain !== "all" && !names.includes(filters.domain)) {
    filters.domain = "all";
    writeRoute();
  }
});
</script>

<style scoped>
/* 知识行：预览一行封顶（仅本页，不影响日记/草稿/搜索的同款行） */
.list-row {
  padding: 12px 14px;
}

.list-row .meta {
  margin-top: 2px;
}

.list-row .desc {
  margin-top: 4px;
  line-height: 1.55;
  -webkit-line-clamp: 1;
}

/* 标签行：弱化中性胶囊，与经验页同款口径 */
.kb-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
  margin-top: 7px;
}

.kb-tag {
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--surface-2);
  color: var(--mute);
  font-size: 11px;
  line-height: 1.5;
}

.kb-tag.more {
  background: transparent;
  color: var(--faint);
}
</style>

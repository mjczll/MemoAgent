<template>
  <div class="fade-in">
    <div class="page-head">
      <h1 class="h1">经验</h1>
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

    <div v-if="loadError" class="panel">
      <div class="panel-body">
        <EmptyState icon="⚠" title="经验加载失败" :hint="loadError">
          <button type="button" class="btn primary sm" @click="retry">重新加载</button>
        </EmptyState>
      </div>
    </div>

    <div v-else class="panel">
      <div class="panel-head">
        <b>共 {{ list.length }} 条</b>
      </div>
      <div v-if="list.length" class="list">
        <router-link
          v-for="item in list"
          :key="item.id"
          class="list-row experience-row"
          :to="`/experiences/${item.id}`"
        >
          <div class="title">
            <b>{{ item.title }}</b>
            <span v-if="item.domain" class="tag">{{ item.domain }}</span>
          </div>
          <div class="meta">
            <span>{{ item.createdAt.slice(0, 10) }}</span>
            <span>关联知识 {{ item.knowledgeIds.length }}</span>
          </div>
          <div v-if="item.problem" class="desc"><span class="faint">问题</span> {{ item.problem }}</div>
          <div v-if="item.lesson" class="desc"><span class="faint">经验</span> {{ item.lesson }}</div>
          <div v-if="item.tags.length" class="experience-tags">
            <span v-for="tag in item.tags.slice(0, 4)" :key="tag" class="tag"># {{ tag }}</span>
            <span v-if="item.tags.length > 4" class="tag">+{{ item.tags.length - 4 }}</span>
          </div>
        </router-link>
      </div>
      <EmptyHero
        v-else
        variant="experience"
        title="还没有匹配的经验卡"
        hint="尝试调整搜索条件，或通过对话沉淀。"
      />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from "vue";
import EmptyState from "@/components/base/EmptyState.vue";
import EmptyHero from "@/components/base/EmptyHero.vue";
import FilterBar from "@/components/base/FilterBar.vue";
import FilterSearch from "@/components/base/FilterSearch.vue";
import FilterSelect from "@/components/base/FilterSelect.vue";
import TagChips from "@/components/base/TagChips.vue";
import { useFilterSync } from "@/lib/filterSync";
import { useLibraryStore } from "@/stores/library";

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
.experience-row {
  text-decoration: none;
  overflow-wrap: anywhere;
}

.experience-row .title,
.experience-tags {
  flex-wrap: wrap;
}

.experience-tags {
  display: flex;
  gap: 6px;
  margin-top: 8px;
}
</style>

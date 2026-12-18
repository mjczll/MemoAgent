<template>
  <div v-if="item" class="fade-in">
    <span class="crumb" @click="goBack">← 返回</span>

    <div class="detail-head">
      <div class="row between wrap">
        <div style="min-width: 260px">
          <h1 class="h1" style="margin-bottom: 8px">{{ item.title }}</h1>
          <span v-if="item.needsValidation" class="tag">待验证</span>
          <div class="row wrap small faint">
            <span>{{ item.domain }}</span>
            <span>{{ item.createdAt.slice(0, 10) }} 沉淀</span>
          </div>
          <div class="tags" style="margin-top: 10px">
            <TagRow :tags="item.tags" @pick="searchTag" />
          </div>
        </div>
        <div class="row">
          <button class="btn sm" @click="router.push(`/diaries/${item.diaryId}`)">查看来源日记</button>
        </div>
      </div>
    </div>

    <div class="split">
      <div class="stack">
        <div class="panel" style="cursor: pointer" @click="router.push(`/graph/local/${item.id}?type=experience&depth=2`)">
          <div class="panel-head"><b>🔗 查看关系图</b><span class="spacer" /><span class="small faint">查看该经验的局部关系网络</span></div>
        </div>

        <!-- 沉淀路径：日记 → 经验 -->
        <div v-if="pathNodes.length" class="panel">
          <div class="panel-head"><b>沉淀路径</b><span class="spacer" /><span class="small faint">日记 → 经验 → 知识</span></div>
          <div class="panel-body">
            <StackPath :nodes="pathNodes" />
          </div>
        </div>

        <div class="panel">
          <div class="panel-head"><b>结构化结论</b><span class="spacer" /><span class="small faint">复制即可复用到下次踩坑</span></div>
          <div class="panel-body kv">
            <div class="kv-item"><span>问题</span><p>{{ item.problem }}</p></div>
            <div class="kv-item"><span>原因</span><p>{{ item.cause }}</p></div>
            <div class="kv-item"><span>解决方案</span><p>{{ item.solution }}</p></div>
          </div>
        </div>

        <div v-if="item.lesson?.trim()" class="panel ai-block">
          <div class="panel-head"><b>经验 一句话带走</b></div>
          <div class="panel-body">
            <MarkdownView :text="`> ${item.lesson}`" />
          </div>
        </div>
      </div>

      <div class="stack">
        <div class="panel">
          <div class="panel-head">
            <b>关联知识</b>
            <span class="spacer" />
            <span class="small faint">{{ knowledges.length }} 条</span>
          </div>
          <div class="panel-body stack" style="gap: 6px">
            <button
              v-for="k in knowledges"
              :key="k.id"
              class="btn ghost sm"
              style="justify-content: flex-start; text-align: left; gap: 8px"
              :title="`查看「${k.title}」`"
              @click="router.push(`/knowledge/${k.id}`)"
            >
              <span style="flex: 1">{{ k.title }}</span>
              <span class="small faint">{{ k.updatedAt?.slice(0, 10) }}</span>
            </button>
            <p v-if="!knowledges.length" class="small faint">这张经验卡还没有关联知识条目。</p>
          </div>
        </div>

        <div class="panel">
          <div class="panel-head"><b>来源</b></div>
          <div class="panel-body">
            <div class="kv-item" style="cursor: pointer" @click="router.push(`/diaries/${item.diaryId}`)">
              <span>日记</span>
              <p>{{ diary ? diary.title : "来源日记已删除" }}</p>
            </div>
          </div>
        </div>
      </div>
    </div>
  </div>

  <EmptyState v-else icon="🕳" title="找不到这张经验卡" hint="它可能随来源日记一起被删除了。">
    <button class="btn primary sm" @click="router.push('/experiences')">返回经验列表</button>
  </EmptyState>
</template>

<script setup lang="ts">
import { computed, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import EmptyState from "@/components/base/EmptyState.vue";
import MarkdownView from "@/components/base/MarkdownView.vue";
import StackPath from "@/components/base/StackPath.vue";
import TagRow from "@/components/base/TagRow.vue";
import { useGoBack } from "@/lib/nav";
import { useLibraryStore } from "@/stores/library";

const route = useRoute();
const router = useRouter();
const library = useLibraryStore();
const goBack = useGoBack("/experiences");

const itemId = computed(() => String(route.params.id ?? ""));
const item = computed(() => library.experienceById(itemId.value));
const diary = computed(() => (item.value ? library.diaryById(item.value.diaryId) : undefined));

watch(
  itemId,
  async (id) => {
    if (!id) return;
    await library.fetchExperience(id);
    const current = library.experienceById(id);
    if (current?.diaryId) await library.fetchDiary(current.diaryId);
  },
  { immediate: true },
);
const knowledges = computed(() =>
  item.value ? library.knowledge.filter((k) => item.value?.knowledgeIds.includes(k.id)) : [],
);

/** 沉淀路径：日记 → 经验（关联知识可选显示） */
const pathNodes = computed(() => {
  if (!item.value) return [];
  const nodes: Array<{ id: string; kind: "diary" | "experience" | "knowledge"; title: string }> = [];
  if (diary.value) nodes.push({ id: diary.value.id, kind: "diary", title: diary.value.title });
  nodes.push({ id: item.value.id, kind: "experience", title: item.value.title });
  knowledges.value.slice(0, 2).forEach((k) => nodes.push({ id: k.id, kind: "knowledge", title: k.title }));
  return nodes;
});

function searchTag(tag: string) {
  // 点标签 → 去经验列表按该标签筛选（与日记详情页同款交互：列表页以 URL ?tags= 为筛选事实源）
  router.push({ name: "experiences", query: { tags: tag } });
}
</script>

<style scoped>
/* 实体纸面：panel 不透明遮住背景粒子，圆角对齐草稿页右列 */
.split .panel {
  background: var(--surface);
  border-radius: 10px;
}
</style>

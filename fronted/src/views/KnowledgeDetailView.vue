<template>
  <div v-if="item" class="fade-in">
    <span class="crumb" @click="goBack">← 返回</span>

    <div class="detail-head">
      <div class="row between wrap">
        <div style="min-width: 260px">
          <h1 class="h1" style="margin-bottom: 8px">{{ item.title }}</h1>
          <div class="row wrap small faint">
            <span>{{ item.domain }}</span>
            <span>{{ item.category }}</span>
            <span>{{ relative(item.updatedAt) }}更新</span>
          </div>
          <div class="tags" style="margin-top: 10px">
            <TagRow :tags="item.tags" @pick="searchTag" />
          </div>
        </div>
        <div class="row">
          <button class="btn sm" @click="router.push(`/knowledge/${item.id}/edit`)">编辑</button>
          <button
            class="btn sm danger"
            :disabled="removing || sources.length > 0"
            :title="sources.length ? '挂在经验卡上：先删除来源日记解除关联，才可单独删除' : ''"
            @click="confirmDelete = true"
          >
            删除
          </button>
        </div>
      </div>
    </div>

    <div class="split">
      <div class="stack">
        <div class="panel" style="cursor: pointer" @click="router.push(`/graph/local/${item.id}?type=knowledge&depth=2`)">
          <div class="panel-head"><b>🔗 查看关系图</b><span class="spacer" /><span class="small faint">查看该知识的局部关系网络</span></div>
        </div>

        <!-- 关联路径：每行一条来源链（日记 → 经验），汇合到本条知识；体现"多条经历沉淀出同一条知识" -->
        <div v-if="pathRows.length" class="panel">
          <div class="panel-head"><b>关联路径</b><span class="spacer" /><span class="small faint">日记 → 经验 → 知识</span></div>
          <div class="panel-body">
            <div class="link-path">
              <div v-for="row in pathRows" :key="row.experience.id" class="link-path-row">
                <!-- 左侧分支导轨：竖线贯穿每条来源行，汇入下方知识节点 -->
                <span class="branch" aria-hidden="true" />
                <template v-if="row.diary">
                  <button type="button" class="path-node kind-diary" @click="router.push(`/diaries/${row.diary.id}`)">
                    日记「{{ row.diary.title }}」
                  </button>
                  <span class="path-sep">→</span>
                </template>
                <button type="button" class="path-node kind-experience" @click="router.push(`/experiences/${row.experience.id}`)">
                  经验「{{ row.experience.title }}」
                </button>
              </div>
              <div class="link-path-row path-target">
                <!-- 导轨末端：圆角拐弯接上知识节点 -->
                <span class="branch-join" aria-hidden="true" />
                <span class="path-node kind-knowledge is-current">知识「{{ item.title }}」</span>
              </div>
            </div>
          </div>
        </div>

        <div class="panel">
          <div class="panel-head"><b>正文</b></div>
          <div class="panel-body">
            <MarkdownView :text="item.content" />
          </div>
        </div>

      </div>

      <div class="stack">
        <div class="panel">
          <div class="panel-head">
            <b>来源经验</b>
            <span class="spacer" />
            <span class="small faint">{{ sources.length }} 条</span>
          </div>
          <div class="panel-body stack" style="gap: 6px">
            <button
              v-for="e in sources"
              :key="e.id"
              class="btn ghost sm"
              style="justify-content: flex-start; text-align: left; gap: 8px"
              :title="`查看「${e.title}」`"
              @click="router.push(`/experiences/${e.id}`)"
            >
              <span style="flex: 1">{{ e.title }}</span>
              <span class="small faint">{{ e.createdAt?.slice(0, 10) }}</span>
            </button>
            <p v-if="!sources.length" class="small faint">这条知识还没有关联的经验来源。</p>
          </div>
        </div>
      </div>
    </div>

    <ModalDialog v-model="confirmDelete" title="删除这条知识？" width="460px" variant="confirm">
      <p class="small" style="margin: 0">
        将删除《{{ item.title }}》。删除后不可恢复。
      </p>
      <template #foot>
        <div class="row" style="justify-content: flex-end; width: 100%; gap: 8px">
          <button class="btn sm" @click="confirmDelete = false">取消</button>
          <button class="btn danger sm" :disabled="removing" @click="removeKnowledge">
            {{ removing ? "删除中…" : "确认删除" }}
          </button>
        </div>
      </template>
    </ModalDialog>
  </div>

  <EmptyState v-else icon="🕳" title="找不到这条知识" hint="它可能已被删除，回到知识库看看其它条目。">
    <button class="btn primary sm" @click="router.push('/knowledge')">返回知识库</button>
  </EmptyState>
</template>

<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { errorMessage } from "@/api/http";
import EmptyState from "@/components/base/EmptyState.vue";
import MarkdownView from "@/components/base/MarkdownView.vue";
import ModalDialog from "@/components/base/ModalDialog.vue";
import TagRow from "@/components/base/TagRow.vue";
import { relative } from "@/lib/format";
import { useGoBack } from "@/lib/nav";
import { useLibraryStore } from "@/stores/library";
import { useUiStore } from "@/stores/ui";

const route = useRoute();
const router = useRouter();
const library = useLibraryStore();
const goBack = useGoBack("/knowledge");

const itemId = computed(() => String(route.params.id ?? ""));
const item = computed(() => library.knowledgeById(itemId.value));
const sources = computed(() =>
  item.value ? library.experiences.filter((e) => item.value?.sourceExperienceIds.includes(e.id)) : [],
);

/** 关联路径：每条来源经验一行（日记 → 经验），末端汇合到本条知识 */
const pathRows = computed(() => {
  if (!item.value) return [];
  return sources.value.map((e) => {
    const d = library.diaryById(e.diaryId);
    return {
      experience: { id: e.id, title: e.title },
      diary: d ? { id: d.id, title: d.title } : null,
    };
  });
});

watch(
  itemId,
  async (id) => {
    if (id) await library.fetchKnowledgeItem(id);
  },
  { immediate: true },
);

function searchTag(tag: string) {
  // 点标签 → 去知识列表按该标签筛选（与日记详情页同款交互：列表页以 URL ?tags= 为筛选事实源）
  router.push({ name: "knowledge", query: { tags: tag } });
}

/* ---- 删除：只允许「独立知识」（不挂在任何经验卡/日记上）；挂在经验上的随来源日记级联管理 ---- */
const ui = useUiStore();
const confirmDelete = ref(false);
const removing = ref(false);

async function removeKnowledge() {
  if (!item.value || removing.value) return;
  removing.value = true;
  try {
    await library.deleteKnowledge(item.value.id);
    confirmDelete.value = false;
    ui.toast("知识已删除");
    router.push("/knowledge");
  } catch (error) {
    ui.toast(errorMessage(error, "删除失败"), "error");
  } finally {
    removing.value = false;
  }
}
</script>

<style scoped>
/* 实体纸面：panel 不透明遮住背景粒子，圆角对齐草稿页右列 */
.split .panel {
  background: var(--surface);
  border-radius: 10px;
}

/* ---------- 关联路径：左侧分支导轨（git 合并图式），来源行汇入知识节点 ---------- */
/* 容器贴合内容：导轨长度随行块自适应，不随面板宽度变化 */
.link-path {
  display: flex;
  flex-direction: column;
  width: fit-content;
  min-width: min(100%, 420px);
}

/* 行间不留间隙：让各行的导轨竖线首尾相接成一条连续线 */
.link-path-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  padding: 6px 0;
  font-size: 12.5px;
}

/* 来源行导轨：竖线上下各外延 6px，跨过行间 padding 保持连续 */
.branch {
  flex: none;
  width: 14px;
  align-self: stretch;
  position: relative;
}

.branch::before {
  content: "";
  position: absolute;
  left: 4px;
  top: -6px;
  bottom: -6px;
  border-left: 1px solid var(--line-2);
}

/* 知识行导轨末端：竖线到半行高处圆角拐弯，水平线直接接住节点 */
.branch-join {
  flex: none;
  width: 20px;
  align-self: stretch;
  position: relative;
}

.branch-join::before {
  content: "";
  position: absolute;
  left: 4px;
  right: 0;
  top: -6px;
  bottom: 50%;
  border-left: 1px solid var(--line-2);
  border-bottom: 1px solid var(--line-2);
  border-bottom-left-radius: 8px;
}

/* 知识行紧跟水平线，不留 flex gap */
.path-target {
  gap: 0;
}

/* 节点胶囊：与全局 .stack-path .node 同款（带边框、按类型着色） */
.path-node {
  display: inline-flex;
  align-items: center;
  border: 1px solid var(--line-2);
  border-radius: 999px;
  background: var(--surface-2);
  color: var(--ink-2);
  padding: 5px 10px;
  font-size: 12.5px;
  max-width: 320px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* 类型着色：对齐旧沉淀路径（日记蓝 / 经验黄 / 知识主题色） */
.path-node.kind-diary {
  border-color: color-mix(in srgb, #7f9db3 40%, transparent);
  color: #aac1d5;
}

.path-node.kind-experience {
  border-color: color-mix(in srgb, var(--warn) 40%, transparent);
  color: var(--warn);
}

.path-node.kind-knowledge {
  border-color: var(--accent-line);
  color: var(--accent-2);
}

/* 可点击节点（日记/经验）hover 提亮为主题色 */
button.path-node {
  cursor: pointer;
  transition: border-color 0.15s, color 0.15s;
}

button.path-node:hover {
  border-color: var(--accent-line);
  color: var(--accent-2);
}

.path-node.is-current {
  cursor: default;
  background: var(--surface-2);
}

.path-sep {
  color: var(--faint);
  font-size: 14px;
}
</style>

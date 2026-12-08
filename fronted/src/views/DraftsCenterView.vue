<template>
  <div class="fade-in">
    <div class="page-head">
      <div class="grow">
        <h1 class="h1">草稿中心</h1>
        <p class="lede" style="margin-bottom: 0">
          {{
            error
              ? "后端数据不可用，列表未加载。"
              : `AI 生成的草稿确认提交后才会保存为日记 / 经验 / 知识：包括采访整理、复盘整理和自动生成的本周回顾。`
          }}
        </p>
      </div>
    </div>

    <div class="panel">
      <div class="panel-head">
        <b>{{ error ? "加载失败" : `共 ${drafts.length} 份待确认` }}</b>
        <span class="spacer" />
        <span class="small faint">{{
          error
            ? "后端数据不可用，以下内容不完整"
            : loading
              ? "正在从后端加载…"
              : "点击任意一条进入草稿确认页"
        }}</span>
      </div>

      <div v-if="error" class="panel-body">
        <EmptyState icon="⚠" title="草稿加载失败" :hint="error">
          <button class="btn primary sm" @click="load()">重试</button>
        </EmptyState>
      </div>
      <div v-else class="list">
        <div
          v-for="item in drafts"
          :key="item.id"
          class="list-row"
          @click="router.push(`/diaries/draft/${item.id}`)"
        >
          <div class="title">
            <b>{{ item.title }}</b>
            <span v-if="isAutoReview(item)" class="tag accent origin-inline">自动回顾</span>
          </div>
          <div class="meta">
            <span>{{ relative(item.updatedAt) }}更新</span>
            <span>{{ sourceLabel(item) }}</span>
          </div>
        </div>
      </div>
      <EmptyState
        v-if="!loading && !error && !drafts.length"
        icon="✓"
        title="没有待确认的草稿"
        hint="采访或复盘整理后生成的草稿会出现在这里。"
      >
        <button class="btn primary sm" @click="router.push('/')">去开始一次对话</button>
      </EmptyState>
    </div>

    <!-- 手动草稿：新建经验/知识弹窗误关时保存的未完成表单，点击恢复继续填写 -->
    <div v-if="manual.length" class="panel" style="margin-top: 16px">
      <div class="panel-head">
        <b>手动草稿 · {{ manual.length }}</b>
        <span class="spacer" />
        <span class="small faint">新建经验 / 知识时保存的未完成内容，点击恢复继续填写</span>
      </div>
      <div class="list">
        <div
          v-for="item in manual"
          :key="item.id"
          class="list-row"
          @click="restoreManual(item)"
        >
          <div class="title">
            <b>{{ item.title }}</b>
            <span class="tag origin-inline">{{ item.type === "experience" ? "经验" : "知识" }}</span>
          </div>
          <div class="meta">
            <span>{{ relative(item.savedAt) }}保存</span>
            <span>{{ item.type === "experience" ? "来自新建经验弹窗" : "来自新建知识弹窗" }}</span>
          </div>
          <button class="icon-btn row-delete" title="删除草稿" @click.stop="deleteManual(item.id)">✕</button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { errorMessage } from "@/api/http";
import { useConversationStore } from "@/stores/conversation";
import type { ConversationListItem } from "@/api/conversation";
import EmptyState from "@/components/base/EmptyState.vue";
import { relative } from "@/lib/format";
import { AUTO_REVIEW_TITLE_PREFIX } from "@/lib/constants";
import { listManualDrafts, removeManualDraft, type ManualDraft } from "@/lib/manualDrafts";

const router = useRouter();
const route = useRoute();
const conversations = useConversationStore();

const loading = ref(false);
const error = ref("");

const drafts = computed(() =>
  conversations.sessions.filter((item) => item.status === "drafted"),
);

/* ---------- 手动草稿（localStorage） ---------- */

const manual = ref<ManualDraft[]>([]);

function loadManual() {
  manual.value = listManualDrafts();
}

function restoreManual(item: ManualDraft) {
  router.push({
    path: item.type === "experience" ? "/experiences" : "/knowledge",
    query: { restoreDraft: item.id },
  });
}

function deleteManual(id: string) {
  removeManualDraft(id);
  loadManual();
}

function isAutoReview(item: ConversationListItem) {
  return item.title.startsWith(AUTO_REVIEW_TITLE_PREFIX);
}

function sourceLabel(item: ConversationListItem) {
  return isAutoReview(item) ? "来自每周回顾待办" : "来自对话整理";
}

async function load(silent = false) {
  if (!silent) loading.value = true;
  try {
    await conversations.refresh();
    error.value = "";
  } catch (err) {
    if (!silent) error.value = errorMessage(err, "草稿列表加载失败");
  } finally {
    if (!silent) loading.value = false;
  }
}

// 列表无需手动刷新：从草稿页（确认提交 / 删除后）回来、或从其它页面切回时自动重载
watch(
  () => route.fullPath,
  () => {
    if (route.name === "drafts") {
      load(true);
      loadManual();
    }
  },
);

onMounted(() => {
  load();
  loadManual();
});
</script>

<style scoped>
/* 与日记页一致：来源徽标紧跟标题文字 */
.origin-inline {
  margin-left: 8px;
  vertical-align: 2px;
  white-space: nowrap;
}

/* 手动草稿：删除叉固定在行右侧 */
.list-row {
  position: relative;
}

.row-delete {
  position: absolute;
  right: 10px;
  top: 12px;
}
</style>

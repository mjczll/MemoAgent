<template>
  <div class="fade-in">
    <div class="page-head">
      <div class="grow">
        <h1 class="h1">草稿中心</h1>
        <p class="lede" style="margin-bottom: 0">
          {{
            error
              ? "后端数据不可用，列表未加载。"
              : `AI 生成的草稿确认提交后才会保存为日记 / 经验 / 知识；也包括新建经验 / 知识时手动保存的草稿，点击可恢复继续填写。`
          }}
        </p>
      </div>
    </div>

    <div class="panel">
      <div class="panel-head">
        <b>{{ error ? "加载失败" : `共 ${merged.length} 份待确认` }}</b>
        <span class="spacer" />
        <span class="small faint">{{
          error
            ? "后端数据不可用，以下内容不完整"
            : loading
              ? "正在从后端加载…"
              : "点击任意一条继续处理"
        }}</span>
      </div>

      <div v-if="error" class="panel-body">
        <EmptyState icon="⚠" title="草稿加载失败" :hint="error">
          <button class="btn primary sm" @click="load()">重试</button>
        </EmptyState>
      </div>
      <div v-else class="list">
        <div
          v-for="item in merged"
          :key="item.key"
          class="list-row"
          @click="open(item)"
        >
          <div class="title">
            <b>{{ item.title }}</b>
            <span class="tag origin-inline" :class="{ accent: item.accent }">{{ item.badge }}</span>
          </div>
          <div class="meta">
            <span>{{ item.time }}</span>
            <span>{{ item.source }}</span>
          </div>
          <button class="icon-btn row-delete" title="删除草稿" @click.stop="remove(item)">✕</button>
        </div>
      </div>
      <EmptyState
        v-if="!loading && !error && !merged.length"
        icon="✓"
        title="没有待确认的草稿"
        hint="采访或复盘整理后生成的草稿会出现在这里；写日记、新建经验 / 知识时取消或误关也可保存为草稿。"
      >
        <button class="btn primary sm" @click="router.push('/')">去开始一次对话</button>
      </EmptyState>
    </div>

    <!-- 删除草稿确认：AI / 手动草稿统一弹窗确认，防误触 -->
    <ModalDialog v-model="deleteOpen" title="删除这份草稿？" variant="confirm" width="420px">
      <p class="small" style="margin: 0">
        {{
          deleteTarget?.kind === "ai"
            ? `删除草稿「${deleteTarget.title}」？对话记录会保留，但这份草稿内容不可恢复。`
            : `删除草稿「${deleteTarget?.title}」？删除后不可恢复。`
        }}
      </p>
      <template #foot>
        <div class="row" style="justify-content: flex-end; width: 100%; gap: 8px">
          <button class="btn sm" @click="deleteOpen = false">取消</button>
          <button class="btn danger sm" :disabled="deleting" @click="confirmRemove">
            {{ deleting ? "删除中…" : "删除" }}
          </button>
        </div>
      </template>
    </ModalDialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { errorMessage } from "@/api/http";
import { discardConversationDraft } from "@/api/conversation";
import { useConversationStore } from "@/stores/conversation";
import type { ConversationListItem } from "@/api/conversation";
import EmptyState from "@/components/base/EmptyState.vue";
import ModalDialog from "@/components/base/ModalDialog.vue";
import { relative } from "@/lib/format";
import { AUTO_REVIEW_TITLE_PREFIX } from "@/lib/constants";
import {
  listManualDrafts,
  removeManualDraft,
  type ManualDraft,
  type ManualDraftType,
} from "@/lib/manualDrafts";
import { useUiStore } from "@/stores/ui";

const router = useRouter();
const route = useRoute();
const conversations = useConversationStore();
const ui = useUiStore();

const loading = ref(false);
const error = ref("");

/** 手动草稿（localStorage） */
const manual = ref<ManualDraft[]>([]);

function loadManual() {
  manual.value = listManualDrafts();
}

interface DraftRow {
  key: string;
  kind: "ai" | "manual";
  id: string;
  title: string;
  time: string;
  sortKey: string;
  badge: string;
  accent: boolean;
  source: string;
  manualType?: ManualDraftType;
}

/** AI 草稿与手动草稿合并为一份列表，仅以徽标区分来源 */
const merged = computed<DraftRow[]>(() => {
  const ai = conversations.sessions
    .filter((item: ConversationListItem) => item.status === "drafted")
    .map(
      (item: ConversationListItem): DraftRow => ({
        key: `ai-${item.id}`,
        kind: "ai",
        id: String(item.id),
        title: item.title,
        time: `${relative(item.updatedAt)}更新`,
        sortKey: item.updatedAt,
        badge: isAutoReview(item) ? "自动回顾" : "对话整理",
        accent: isAutoReview(item),
        source: isAutoReview(item) ? "来自每周回顾待办" : "来自对话整理",
      }),
    );
  const mine = manual.value.map(
    (d: ManualDraft): DraftRow => ({
      key: `m-${d.id}`,
      kind: "manual",
      id: d.id,
      title: d.title,
      time: `${relative(d.savedAt)}保存`,
      sortKey: d.savedAt,
      badge: d.type === "experience" ? "经验" : d.type === "knowledge" ? "知识" : "日记",
      accent: false,
      source:
        d.type === "experience"
          ? "来自新建经验"
          : d.type === "knowledge"
            ? "来自新建知识"
            : "来自写日记",
      manualType: d.type,
    }),
  );
  return [...ai, ...mine].sort((a, b) => b.sortKey.localeCompare(a.sortKey));
});

function isAutoReview(item: ConversationListItem) {
  return item.title.startsWith(AUTO_REVIEW_TITLE_PREFIX);
}

function open(item: DraftRow) {
  if (item.kind === "ai") {
    router.push(`/diaries/draft/${item.id}`);
    return;
  }
  const paths: Record<NonNullable<DraftRow["manualType"]>, string> = {
    experience: "/experiences",
    knowledge: "/knowledge",
    diary: "/diaries/new",
  };
  router.push({
    path: paths[item.manualType ?? "diary"],
    query: { restoreDraft: item.id },
  });
}

/** 删除确认弹窗：AI / 手动草稿统一先确认再删 */
const deleteOpen = ref(false);
const deleteTarget = ref<DraftRow | null>(null);
const deleting = ref(false);

function remove(item: DraftRow) {
  deleteTarget.value = item;
  deleteOpen.value = true;
}

async function confirmRemove() {
  const item = deleteTarget.value;
  if (!item || deleting.value) return;
  deleting.value = true;
  try {
    if (item.kind === "ai") {
      // AI 草稿：丢掉草稿内容但保留对话本身
      await discardConversationDraft(item.id);
      ui.toast("草稿已删除，对话已保留");
      await load(true);
    } else {
      removeManualDraft(item.id);
      loadManual();
      ui.toast("草稿已删除");
    }
    deleteOpen.value = false;
    deleteTarget.value = null;
  } catch (err) {
    ui.toast(errorMessage(err, "删除失败"), "error");
  } finally {
    deleting.value = false;
  }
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

/* 删除叉固定在行右侧 */
.list-row {
  position: relative;
}

.row-delete {
  position: absolute;
  right: 10px;
  top: 12px;
}
</style>

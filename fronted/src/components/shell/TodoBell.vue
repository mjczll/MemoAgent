<template>
  <div ref="root" class="todo-bell">
    <button
      type="button"
      class="bell-btn"
      :class="{ 'has-todos': todos.length > 0 }"
      title="待办通知"
      @click="toggle"
    >
      <svg width="17" height="17" viewBox="0 0 24 24" aria-hidden="true">
        <path
          d="M12 3a6 6 0 0 0-6 6v3.2c0 .6-.2 1.2-.6 1.7L4 16h16l-1.4-2.1a3 3 0 0 1-.6-1.7V9a6 6 0 0 0-6-6z"
          fill="none" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"
        />
        <path d="M9.8 19a2.3 2.3 0 0 0 4.4 0" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" />
      </svg>
      <span v-if="todos.length" class="badge">{{ todos.length }}</span>
    </button>

    <transition name="todo-pop">
      <div v-if="open" class="todo-panel">
        <div class="todo-head">
          <b>待办通知</b>
        </div>

        <div v-if="error" class="todo-body todo-faint">加载失败：{{ error }}</div>
        <div v-else-if="loading && !loadedOnce" class="todo-body todo-faint">正在获取待办…</div>
        <div v-else-if="!todos.length" class="todo-body todo-faint">暂无待办</div>

        <template v-else>
          <!-- 待办逐条展示：草稿中心的每份草稿一条，可点击直达；周回顾 / 重建为状态条目 -->
          <button
            v-for="(item, index) in todos"
            :key="`${item.type}-${index}`"
            type="button"
            class="todo-item"
            :class="{ clickable: Boolean(item.target) }"
            @click="openTodo(item)"
          >
            <span class="todo-dot" :class="item.type" />
            <span class="todo-main">
              <span class="todo-title">{{ item.title }}</span>
              <span class="todo-desc">
                {{ item.description }}
                <template v-if="item.scheduledAt">，{{ formatTime(item.scheduledAt) }}</template>
              </span>
              <span v-if="item.type === 'weekly-review'" class="todo-action-row">
                <button
                  class="todo-action"
                  :disabled="generating"
                  @click.stop="generateReview"
                >
                  {{ generating ? "正在生成…" : "生成本周回顾草稿" }}
                </button>
              </span>
              <span v-if="item.type === 'reindex-failed'" class="todo-action-row">
                <button
                  class="todo-action"
                  :disabled="reindexing"
                  @click.stop="startReindex"
                >
                  {{ reindexing ? "正在提交…" : "重试重建" }}
                </button>
              </span>
            </span>
            <span v-if="item.target" class="todo-go">›</span>
          </button>
        </template>
      </div>
    </transition>
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { errorMessage } from "@/api/http";
import { fetchTodos, subscribeTodos } from "@/api/todos";
import { generateWeeklyReview, listConversations } from "@/api/conversation";
import { reindexVector } from "@/api/vector";
import { listManualDrafts } from "@/lib/manualDrafts";
import { relative } from "@/lib/format";
import { useUiStore } from "@/stores/ui";
import type { TodoItem } from "@/types";

/** 本地扩展：可直达的待办带 target 路径（草稿中心逐条草稿） */
type TodoRow = TodoItem & { target?: string };

const route = useRoute();
const router = useRouter();
const ui = useUiStore();

const root = ref<HTMLElement | null>(null);
const open = ref(false);
const loading = ref(false);
const loadedOnce = ref(false);
const error = ref("");
const todos = ref<TodoRow[]>([]);
const generating = ref(false);
const reindexing = ref(false);

/** 草稿中心的全部草稿逐条生成待办：AI 对话草稿（后端）+ 手动草稿（localStorage，后端看不到） */
async function draftTodos(): Promise<TodoRow[]> {
  const [sessionsResult, manual] = await Promise.all([
    listConversations().catch(() => []),
    Promise.resolve(listManualDrafts()),
  ]);
  return [
    ...sessionsResult
      .filter((s) => s.status === "drafted")
      .map((s) => ({
        type: "drafts" as const,
        title: s.title || "未命名草稿",
        description: `AI 生成的草稿，${relative(s.updatedAt)}更新`,
        target: `/diaries/draft/${s.id}`,
      })),
    ...manual.map((d) => ({
      type: "drafts" as const,
      title: d.title || "未命名日记",
      description: `手动草稿，来自写日记，${relative(d.savedAt)}保存`,
      target: `/diaries/new?restoreDraft=${d.id}`,
    })),
  ];
}

async function load(silent = false) {
  if (!silent) loading.value = true;
  try {
    const previous = todos.value;
    const [serverResult, draftsResult] = await Promise.allSettled([fetchTodos(), draftTodos()]);
    const serverTodos = serverResult.status === "fulfilled" ? serverResult.value : null;
    const drafts = draftsResult.status === "fulfilled" ? draftsResult.value : [];
    if (serverTodos === null) throw new Error("待办接口不可用");
    // 后端的草稿汇总条目替换成逐条草稿（手动草稿后端看不到，只能前端合并）
    const next: TodoRow[] = [
      ...serverTodos.filter((item) => item.type !== "drafts"),
      ...drafts,
    ];
    // 重建完成提示：运行中的条目消失了（也没有变成失败条目），说明这次跑完了
    if (
      previous.some((item) => item.type === "reindex") &&
      !next.some((item) => item.type === "reindex" || item.type === "reindex-failed")
    ) {
      ui.toast("向量索引重建完成");
    }
    todos.value = next;
    error.value = "";
    loadedOnce.value = true;
  } catch (err) {
    if (!silent) error.value = errorMessage(err, "待办加载失败");
  } finally {
    if (!silent) loading.value = false;
  }
}

function toggle() {
  open.value = !open.value;
  if (open.value) load();
}

/** 可直达的待办（草稿）点击进入对应草稿页；无 target 的条目只是状态展示 */
function openTodo(item: TodoRow) {
  if (!item.target) return;
  open.value = false;
  router.push(item.target);
}

async function generateReview() {
  if (generating.value) return;
  generating.value = true;
  try {
    const id = await generateWeeklyReview();
    ui.toast("本周回顾草稿已生成，请在草稿中心确认");
    open.value = false;
    await load(true);
    router.push(`/diaries/draft/${id}`);
  } catch (err) {
    ui.toast(errorMessage(err, "回顾生成失败"), "error");
    load(true);
  } finally {
    generating.value = false;
  }
}

async function startReindex() {
  if (reindexing.value) return;
  reindexing.value = true;
  try {
    const status = await reindexVector();
    if (status.phase === "unavailable") {
      ui.toast(status.message || "向量库未启用，无法重建", "warn");
      return;
    }
    ui.toast("已重新开始重建，进度见这条待办");
  } catch (err) {
    ui.toast(errorMessage(err, "重建提交失败"), "error");
  } finally {
    reindexing.value = false;
    load(true);
  }
}

function formatTime(iso: string) {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

function onOutside(e: MouseEvent) {
  if (open.value && root.value && !root.value.contains(e.target as Node)) {
    open.value = false;
  }
}

// 待办实时性：SSE 推送为主（后端在草稿生成/提交/删除/回顾生成的事务提交后、
// 以及每周回顾到点时广播 todos-changed），路由切换刷新作为兜底；
// 收到推送后静默拉一次全量
watch(
  () => route.fullPath,
  () => {
    if (loadedOnce.value) load(true);
  },
);

let closeStream: (() => void) | undefined;

onMounted(() => {
  document.addEventListener("mousedown", onOutside);
  load(true);
  closeStream = subscribeTodos(() => load(true));
});

onBeforeUnmount(() => {
  document.removeEventListener("mousedown", onOutside);
  closeStream?.();
});
</script>

<style scoped>
.todo-bell {
  position: relative;
  display: flex;
  align-items: center;
}
.bell-btn {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  border: none;
  background: none;
  color: var(--mute);
  cursor: pointer;
  border-radius: 8px;
  padding: 0;
}
.bell-btn:hover,
.bell-btn.has-todos {
  color: var(--accent);
}
.badge {
  position: absolute;
  top: -2px;
  right: -4px;
  min-width: 15px;
  height: 15px;
  padding: 0 4px;
  border-radius: 8px;
  background: var(--danger);
  color: var(--paper);
  font-size: 10px;
  font-weight: 700;
  line-height: 15px;
  text-align: center;
}
.todo-panel {
  position: absolute;
  top: calc(100% + 8px);
  right: 0;
  width: 320px;
  max-height: 380px;
  overflow-y: auto;
  background: var(--paper-2);
  border: 1px solid var(--line-2);
  border-radius: 12px;
  box-shadow: 0 10px 32px rgba(0, 0, 0, 0.35);
  z-index: 60;
}
.todo-head {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 14px;
  border-bottom: 1px solid var(--line);
  font-size: 13px;
}
.todo-body {
  padding: 14px;
  font-size: 12.5px;
}
.todo-faint {
  color: var(--mute);
}
.todo-item {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  width: 100%;
  padding: 12px 14px;
  border: none;
  border-bottom: 1px solid var(--line);
  background: none;
  color: inherit;
  text-align: left;
  font-size: 12.5px;
  cursor: default;
}
.todo-item:last-child {
  border-bottom: none;
}
.todo-item.clickable {
  cursor: pointer;
}
.todo-item.clickable:hover {
  background: var(--accent-soft);
}
.todo-dot {
  flex: none;
  width: 7px;
  height: 7px;
  border-radius: 50%;
  margin-top: 5px;
  background: var(--mute);
}
.todo-dot.weekly-review {
  background: var(--warn);
}
.todo-dot.drafts {
  background: var(--accent);
}
.todo-dot.reindex {
  background: var(--accent);
}
.todo-dot.reindex-failed {
  background: var(--danger);
}
.todo-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
}
.todo-title {
  font-weight: 600;
  font-size: 13px;
}
.todo-desc {
  color: var(--mute);
  line-height: 1.45;
}
.todo-action-row {
  margin-top: 6px;
}
.todo-action {
  border: 1px solid var(--accent-line);
  background: none;
  color: var(--accent);
  font-size: 12px;
  padding: 4px 10px;
  border-radius: 8px;
  cursor: pointer;
}
.todo-action:hover:not(:disabled) {
  background: var(--accent-soft);
}
.todo-action:disabled {
  opacity: 0.6;
  cursor: default;
}
.todo-go {
  color: var(--mute);
  font-size: 16px;
  align-self: center;
}
.todo-pop-enter-active,
.todo-pop-leave-active {
  transition: opacity 0.14s ease, transform 0.14s ease;
}
.todo-pop-enter-from,
.todo-pop-leave-to {
  opacity: 0;
  transform: translateY(-4px);
}
</style>

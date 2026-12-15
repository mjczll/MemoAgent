<template>
  <div v-if="!notFound" class="fade-in">
    <span class="crumb" @click="leaveEditor">← 返回</span>

    <!-- 页头：标题即内容，沿用日记编辑器的透明大标题输入 -->
    <header class="draft-head">
      <div class="grow">
        <div class="title-wrap">
          <textarea
            ref="titleEl"
            v-model="form.title"
            class="draft-title-input autosize"
            rows="1"
            placeholder="给这条知识起个标题…"
            aria-label="知识标题"
            @keydown.enter.prevent="($event.target as HTMLTextAreaElement).blur()"
            @input="autoGrow($event)"
          />
          <span class="title-pencil" aria-hidden="true">✎</span>
        </div>
        <p class="draft-status">
          {{ editing ? "修改这条知识，保存后立即生效。" : "手动新建的知识不挂在任何日记或经验下，可独立编辑和删除。" }}
        </p>
      </div>
    </header>

    <div class="draft-split">
      <!-- 左列：知识卡，与日记编辑器的「知识关联」一栏同构（01 一句话摘要 / 02 知识正文） -->
      <section class="editor-panel">
        <div class="editor-toolbar">
          <b>知识卡</b>
          <span class="small faint">01 一句话摘要 · 02 知识正文</span>
        </div>
        <div class="edit-body">
          <div class="exp-card kg-card">
            <div class="kg-fields">
              <div class="exp-field">
                <label><i>01</i>一句话摘要</label>
                <textarea
                  v-model="form.summary"
                  class="autosize kg-field-text"
                  placeholder="一句话概括这条知识（留空则取正文开头）"
                  @input="autoGrow($event)"
                />
              </div>
              <div class="exp-field exp-field-body">
                <label><i>02</i>知识正文</label>
                <textarea
                  v-model="form.content"
                  class="autosize kg-field-text"
                  placeholder="写清适用条件、做法和理由，能独立阅读"
                  @input="autoGrow($event)"
                />
              </div>
            </div>
          </div>
        </div>
      </section>

      <!-- 右列：元信息（领域 / 分类 / 标签），与日记编辑器右栏同位 -->
      <div class="draft-side stack">
        <section class="panel side-panel">
          <div class="panel-head"><b>元信息</b></div>
          <div class="panel-body stack">
            <div class="field">
              <label>领域</label>
              <input v-model="form.domain" class="input" placeholder="如 缓存 / Spring / 数据库" />
            </div>
            <div class="field">
              <label>分类</label>
              <input v-model="form.category" class="input" placeholder="如 经验方法 / 问题排查" />
            </div>
            <div class="field">
              <label>标签</label>
              <div class="tag-input" @click="focusTagNew">
                <span v-for="(tag, index) in form.tags" :key="tag" class="tag-chip">
                  {{ tag }}
                  <button type="button" class="tag-x" :aria-label="`移除标签 ${tag}`" @click.stop="removeTag(index)">✕</button>
                </span>
                <input
                  ref="tagNewEl"
                  v-model="tagNew"
                  class="tag-new"
                  placeholder="回车添加标签"
                  @keydown.enter.prevent="addTag"
                  @blur="addTag"
                />
              </div>
            </div>
          </div>
        </section>
      </div>
    </div>

    <!-- 底部固定操作条：与日记编辑器的保存条同款 -->
    <div class="sticky-bar">
      <span class="small" :class="dirty ? 'dirty-hint' : 'faint'">
        {{ saving ? "保存中…" : dirty ? "有未保存的内容" : "暂无未保存修改" }}
      </span>
      <span class="spacer" />
      <button type="button" class="btn" :disabled="saving" @click="leaveEditor">取消</button>
      <button
        type="button"
        class="btn primary"
        :disabled="saving || !form.title.trim() || !form.content.trim()"
        @click="save"
      >
        {{ saving ? "保存中…" : "保存" }}
      </button>
    </div>

    <!-- 离开确认：新建改过内容问是否存草稿；编辑已有知识改过内容提示放弃修改（均为页内弹窗） -->
    <ModalDialog
      v-model="showCloseConfirm"
      :title="editing ? '放弃未保存的修改？' : '是否保存为草稿？'"
      variant="confirm"
      width="420px"
    >
      <p class="small" style="margin: 0">
        {{
          editing
            ? "修改还没有保存，直接离开将丢失这些改动。"
            : "内容还没有保存。可以先保存为草稿（下次打开时继续编辑），也可以不保存直接离开。"
        }}
      </p>
      <template #foot>
        <div class="row" style="justify-content: flex-end; width: 100%; gap: 8px">
          <button class="btn sm" @click="showCloseConfirm = false">继续编辑</button>
          <button v-if="editing" class="btn danger sm" @click="discardEdit">放弃修改并离开</button>
          <template v-else>
            <button class="btn sm" @click="discardDraft">不保存</button>
            <button class="btn primary sm" @click="saveAsDraft">保存为草稿</button>
          </template>
        </div>
      </template>
    </ModalDialog>
  </div>

  <EmptyState v-else icon="🕳" title="找不到这条知识" hint="它可能已被删除，回到知识库看看其它条目。">
    <button class="btn primary sm" @click="router.push('/knowledge')">返回知识库</button>
  </EmptyState>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from "vue";
import { useRoute, useRouter } from "vue-router";
import { errorMessage } from "@/api/http";
import EmptyState from "@/components/base/EmptyState.vue";
import ModalDialog from "@/components/base/ModalDialog.vue";
import {
  getManualDraft,
  removeManualDraft,
  saveManualDraft,
  updateManualDraft,
} from "@/lib/manualDrafts";
import { useGoBack } from "@/lib/nav";
import { useLibraryStore } from "@/stores/library";
import { useUiStore } from "@/stores/ui";

const route = useRoute();
const router = useRouter();
const library = useLibraryStore();
const ui = useUiStore();
const goBack = useGoBack("/knowledge");

const editing = computed(() => route.name === "knowledge-edit");
const itemId = computed(() => String(route.params.id ?? ""));

const form = reactive({
  title: "",
  category: "",
  domain: "",
  summary: "",
  content: "",
  tags: [] as string[],
});
const tagNew = ref("");
const titleEl = ref<HTMLTextAreaElement | null>(null);
const tagNewEl = ref<HTMLInputElement | null>(null);

const notFound = ref(false);
const saving = ref(false);

/* ---------- 草稿（与日记编辑器同款：localStorage 手动草稿，草稿中心统一展示） ---------- */
const showCloseConfirm = ref(false);
/** 恢复自草稿中心的草稿 id：保存成功后才删除，恢复本身不动草稿 */
const restoredDraftId = ref("");

function snapshot() {
  return JSON.stringify({ ...form, tags: [...form.tags] });
}
/** 表单基线：载入/恢复/清空后记录，之后任何改动 → dirty */
const baseline = ref(snapshot());
const dirty = computed(() => snapshot() !== baseline.value);

function autoGrow(event: Event) {
  const el = event.target as HTMLTextAreaElement;
  el.style.height = "auto";
  el.style.height = `${el.scrollHeight}px`;
}

function focusTagNew() {
  tagNewEl.value?.focus();
}

function addTag() {
  const parts = tagNew.value
    .split(/[,，、]/)
    .map((part) => part.trim().replace(/^#+/, "").trim())
    .filter(Boolean);
  for (const part of parts) {
    if (!form.tags.includes(part)) form.tags.push(part);
  }
  tagNew.value = "";
}

function removeTag(index: number) {
  form.tags.splice(index, 1);
}

function growAll() {
  document.querySelectorAll<HTMLTextAreaElement>(".autosize").forEach((el) => {
    el.style.height = "auto";
    el.style.height = `${el.scrollHeight}px`;
  });
}

async function loadForEdit() {
  if (!editing.value || !itemId.value) return;
  const knowledge = await library.fetchKnowledgeItem(itemId.value);
  if (!knowledge) {
    notFound.value = true;
    return;
  }
  form.title = knowledge.title;
  form.category = knowledge.category || "";
  form.domain = knowledge.domain || "";
  form.summary = knowledge.summary || "";
  form.content = knowledge.content || "";
  form.tags = [...(knowledge.tags ?? [])];
  // 标题/正文/摘要 autosize：数据灌入后手动撑高（未触发 input 事件）
  await nextTick();
  growAll();
  baseline.value = snapshot();
}

/** 从草稿中心恢复（新建页 ?restoreDraft=<id>）：灌回表单，草稿保留到保存成功才删。 */
async function loadDraft() {
  const draftId = String(route.query.restoreDraft ?? "");
  if (!draftId) return;
  const draft = getManualDraft(draftId);
  if (!draft || draft.type !== "knowledge") return;
  const payload = draft.payload as Record<string, string>;
  form.title = payload.title ?? "";
  form.summary = payload.summary ?? "";
  form.content = payload.content ?? "";
  form.domain = payload.domain ?? "";
  form.category = payload.category ?? "";
  form.tags = (payload.tags ?? "").split(",").map((tag) => tag.trim()).filter(Boolean);
  restoredDraftId.value = draftId;
  router.replace({ query: { ...route.query, restoreDraft: undefined } });
  await nextTick();
  growAll();
  baseline.value = snapshot();
}

/* ---------- 离开守卫：新建时改过内容才询问是否存为草稿；编辑已有知识只提示丢失风险 ---------- */
function leaveEditor() {
  if (editing.value) {
    // 编辑已有知识：改过内容用页内弹窗确认放弃修改
    if (dirty.value) {
      showCloseConfirm.value = true;
      return;
    }
    goBack();
    return;
  }
  // 只有真的改过内容才询问（刚打开 / 从草稿恢复但未改动，静默离开，草稿原样保留）
  if (dirty.value) {
    showCloseConfirm.value = true;
    return;
  }
  goBack();
}

/** 编辑已有知识时放弃修改直接离开 */
function discardEdit() {
  showCloseConfirm.value = false;
  goBack();
}

function discardDraft() {
  showCloseConfirm.value = false;
  // 从草稿中心恢复的：放弃后回草稿中心；否则回知识库
  if (restoredDraftId.value) router.push("/drafts");
  else goBack();
  ui.toast("已放弃未保存的内容");
}

function saveAsDraft() {
  showCloseConfirm.value = false;
  const payload: Record<string, string> = {
    title: form.title,
    summary: form.summary,
    content: form.content,
    domain: form.domain,
    category: form.category,
    tags: form.tags.join(","),
  };
  if (restoredDraftId.value) {
    // 从草稿恢复后再存：覆盖原草稿，不产生重复条目，然后回草稿中心
    updateManualDraft(restoredDraftId.value, "knowledge", form.title, payload);
    ui.toast("已存入草稿中心");
    router.push("/drafts");
    return;
  }
  saveManualDraft("knowledge", form.title, payload);
  goBack();
  ui.toast("已存入草稿中心");
}

async function save() {
  if (saving.value) return;
  const title = form.title.trim();
  const content = form.content.trim();
  if (!title) {
    ui.toast("请填写知识标题", "error");
    titleEl.value?.focus();
    return;
  }
  if (!content) {
    ui.toast("请填写知识正文", "error");
    return;
  }
  saving.value = true;
  try {
    const payload = {
      title,
      content,
      category: form.category.trim(),
      domain: form.domain.trim(),
      summary: form.summary.trim(),
      tags: [...form.tags],
    };
    if (editing.value) {
      await library.updateKnowledge(itemId.value, payload);
      ui.toast("知识已保存");
      router.push(`/knowledge/${itemId.value}`);
    } else {
      const id = await library.createKnowledge(payload);
      // 从草稿恢复后保存成功：草稿使命完成，清除（恢复本身不动草稿，防中途丢失）
      if (restoredDraftId.value) removeManualDraft(restoredDraftId.value);
      ui.toast("知识已创建");
      router.replace(`/knowledge/${id}`);
    }
  } catch (error) {
    ui.toast(errorMessage(error, "保存失败"), "error");
  } finally {
    saving.value = false;
  }
}

onMounted(async () => {
  if (editing.value) {
    await loadForEdit();
  } else {
    await loadDraft();
  }
  baseline.value = snapshot();
});
</script>

<style scoped>
/* ---------- 页头（与日记编辑器同款） ---------- */
.draft-head {
  display: flex;
  align-items: flex-start;
  gap: 16px;
  margin-bottom: 14px;
}

.draft-head .grow {
  flex: 1;
  min-width: 0;
}

.title-wrap {
  position: relative;
  max-width: none;
}

.title-pencil {
  position: absolute;
  right: 8px;
  top: 50%;
  transform: translateY(-50%);
  color: var(--faint);
  font-size: 13px;
  line-height: 1;
  opacity: 0;
  transition: opacity 0.15s;
  pointer-events: none;
}

.title-wrap:hover .title-pencil,
.title-wrap:focus-within .title-pencil {
  opacity: 1;
}

.draft-title-input {
  display: block;
  width: 100%;
  border: 1px solid transparent;
  border-radius: 5px;
  background: transparent;
  color: var(--ink);
  font-size: 24px;
  font-weight: 600;
  letter-spacing: -0.2px;
  line-height: 1.4;
  padding: 2px 8px;
  margin-left: -8px;
  resize: none;
  overflow: hidden;
  transition: border-color 0.15s, background 0.15s;
}

.draft-title-input:hover:not(:focus) {
  border-color: var(--line-2);
}

.draft-title-input:focus {
  outline: none;
  border-color: var(--line-1);
  background: var(--hover);
}

.draft-status {
  margin: 6px 0 0;
  color: var(--mute);
  font-size: 13px;
}

/* ---------- 双栏：左知识卡 1fr / 右元信息 340px（同日记编辑器） ---------- */
.draft-split {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 340px;
  gap: 20px;
  align-items: start;
}

.editor-panel {
  border: 1px solid var(--line);
  border-radius: 12px;
  background: var(--surface);
  transition: border-color 0.15s;
}

.editor-panel:hover {
  border-color: var(--line-2);
}

.editor-panel:focus-within {
  border-color: var(--line-1);
}

.editor-toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 13px 16px;
  border-bottom: 1px solid var(--line);
  font-size: 12.5px;
  color: var(--mute);
}

.editor-toolbar b {
  color: var(--ink);
  font-weight: 500;
}

/* ---------- 知识卡（与日记编辑器知识一栏的 kg-card 同构） ---------- */
.exp-card {
  border: 1px solid var(--line);
  border-radius: 8px;
  transition: border-color 0.15s, background 0.15s;
}

.edit-body {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 14px 16px;
}

.exp-field {
  border: 1px solid var(--line);
  border-radius: 6px;
}

.exp-field label {
  display: block;
  padding: 8px 12px 0;
  color: var(--mute);
  font-size: 11px;
}

.exp-field label i {
  font-style: normal;
  color: var(--faint);
  font-size: 10px;
  margin-right: 7px;
  font-family: "IBM Plex Mono", monospace;
}

.exp-field textarea {
  display: block;
  width: 100%;
  min-height: 96px;
  border: 0;
  background: transparent;
  color: var(--ink);
  font: inherit;
  font-size: 13px;
  line-height: 1.7;
  padding: 6px 12px 10px;
  resize: none;
}

.exp-field textarea:focus {
  outline: none;
}

.kg-fields {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 12px;
}

.kg-fields .kg-field-text {
  min-height: 40px;
}

.kg-fields .exp-field textarea {
  min-height: 40px;
}

/* 独立知识编辑：正文气泡给足书写空间 */
.kg-fields .exp-field-body .kg-field-text {
  min-height: 220px;
}

/* ---------- 右栏元信息 ---------- */
.side-panel {
  border-radius: 10px;
  background: var(--surface);
}

/* ---------- 标签输入（与日记编辑器同款） ---------- */
.tag-input {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  min-height: 36px;
  padding: 4px 8px;
  border: 1px solid var(--line);
  border-radius: 5px;
  background: transparent;
  cursor: text;
  transition: border-color 0.15s, background 0.15s;
}

.tag-input:hover {
  background: var(--hover);
}

.tag-input:focus-within {
  border-color: var(--line-1);
}

.tag-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 1px 4px 1px 8px;
  border: 1px solid var(--line-2);
  border-radius: 999px;
  background: var(--hover);
  color: var(--ink-2);
  font-size: 12px;
  line-height: 1.6;
}

.tag-x {
  border: 0;
  background: transparent;
  color: var(--faint);
  font-size: 10px;
  line-height: 1;
  padding: 2px 3px;
  cursor: pointer;
  border-radius: 999px;
  transition: color 0.14s, background 0.14s;
}

.tag-x:hover {
  color: var(--ink);
  background: var(--hover);
}

.tag-new {
  flex: 1;
  min-width: 90px;
  border: 0;
  background: transparent;
  color: var(--ink);
  font: inherit;
  font-size: 13px;
  padding: 3px 2px;
}

.tag-new:focus {
  outline: none;
}

/* ---------- 底部固定操作条（与日记编辑器同款） ---------- */
.sticky-bar {
  position: sticky;
  bottom: 0;
  z-index: 5;
  display: flex;
  align-items: center;
  gap: 12px;
  margin: 28px -24px 0;
  padding: 12px 24px;
  border: 0;
  border-top: 1px solid var(--line);
  background: rgba(12, 12, 13, 0.94);
  backdrop-filter: blur(10px);
}

.dirty-hint {
  color: var(--warn);
}

.sticky-bar::before {
  content: "";
  position: absolute;
  left: 0;
  right: 0;
  bottom: 100%;
  height: 56px;
  background: linear-gradient(to top, rgba(12, 12, 13, 0.94), transparent);
  pointer-events: none;
}

@media (max-width: 900px) {
  .draft-split {
    grid-template-columns: 1fr;
  }
}
</style>

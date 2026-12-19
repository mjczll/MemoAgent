<template>
  <section class="record-choice" aria-label="确认记录变更">
    <template v-if="!allowed">
      <div class="record-question">
        <div><b>{{ revisionDraft ? "是否覆盖该草稿？" : intent.diaryId ? `要生成《${intent.keyword}》的修订草稿吗？` : `要先查看${operationLabel}预览吗？` }}</b><p>{{ revisionDraft ? "将以现有草稿为底稿生成修订预览。" : "保存前可以检查内容。" }}</p></div>
        <div class="record-actions">
          <button type="button" class="btn sm" @click="emit('cancel')">取消</button>
          <button type="button" class="btn sm primary" @click="allow">{{ revisionDraft ? "确认更新草稿" : intent.diaryId ? "生成修订草稿" : "选择记录" }}</button>
        </div>
      </div>
    </template>
    <template v-else-if="intent.diaryId">
      <p v-if="busy" class="faint small" role="status">正在生成修订草稿…</p>
      <p v-else-if="error" class="record-error" role="alert">{{ error }}</p>
      <button v-if="!busy" type="button" class="link-btn sm" @click="emit('cancel')">关闭</button>
    </template>
    <template v-else>
      <div class="record-question">
        <b>选择要{{ operationLabel }}的记录</b>
        <button type="button" class="link-btn sm" :disabled="busy" @click="emit('cancel')">取消</button>
      </div>
      <form class="record-actions record-search" @submit.prevent="find">
        <input v-model="query" class="input" aria-label="记录标题或关键词" placeholder="输入记录标题或关键词" />
        <button type="submit" class="btn sm" :disabled="busy || !query.trim()">搜索</button>
      </form>
      <p v-if="error" class="record-error" role="alert">{{ error }}</p>
      <p v-else-if="searched && !hits.length" class="faint small">没找到匹配的记录，试试标题中的关键词。</p>
      <button v-for="hit in hits" :key="hit.kind + ':' + hit.id" type="button" class="record-hit"
        :class="{ selected: target?.id === hit.id && target.kind === hit.kind }" :disabled="busy" @click="select(hit)">
        <span class="faint small">{{ labels[hit.kind] }}</span><span class="record-hit-title">{{ hit.title }}</span>
      </button>
      <template v-if="target">
        <label v-if="intent.operation !== 'delete'" class="record-instruction">
          修改说明
          <textarea v-model="instruction" class="input" rows="2" maxlength="4000" :disabled="busy" />
        </label>
        <div class="record-actions">
          <button type="button" class="btn sm primary" :disabled="busy || (intent.operation !== 'delete' && !instruction.trim())"
            @click="prepare">{{ busy ? "处理中…" : intent.operation === "delete" ? "查看删除预览" : "生成修改预览" }}</button>
        </div>
      </template>
    </template>
  </section>

  <ModalDialog :model-value="open" :title="intent.operation === 'delete' ? '删除预览' : '修改预览'" width="900px"
    :guard-close="busy" @request-close="() => {}" @update:model-value="open = $event">
    <template v-if="target && snapshot">
      <p class="record-detail"><b>{{ target.title }}</b><span class="small faint">{{ labels[target.kind] }}</span></p>
      <p v-if="intent.operation === 'delete'" class="small">
        {{ target.kind === "diary" ? "同时删除由这篇日记提炼的经验卡。知识保留，相关连线会移除。"
          : target.kind === "experience" ? "移除这张经验卡及其连线。原日记和知识保留。"
          : "删除这条知识。仍被日记或经验引用时，需要先解除关联。" }}
      </p>
      <div v-for="key in fields" :key="key" class="record-field">
        <b class="small">{{ fieldLabels[key] }}</b>
        <div class="record-comparison" :class="{ single: intent.operation === 'delete' }">
          <div><span class="faint small">原文</span><pre>{{ original[key] || "空" }}</pre></div>
          <label v-if="intent.operation !== 'delete'"><span class="faint small">修改后</span>
            <pre v-if="intent.diaryId">{{ after[key] }}</pre>
            <textarea v-else v-model="after[key]" class="input" rows="4" :aria-label="'修改后的' + fieldLabels[key]" :disabled="busy" />
          </label>
        </div>
      </div>
      <label v-if="intent.operation === 'revise' && !intent.diaryId" class="record-instruction">
        <span class="small">继续修订这份预览</span>
        <textarea v-model="refinement" class="input" rows="2" placeholder="例如，再简洁一点" :disabled="busy" />
        <button type="button" class="btn sm" :disabled="busy || !refinement.trim()" @click="refine">更新预览</button>
      </label>
      <p v-if="error" class="record-error" role="alert">{{ error }}</p>
    </template>
    <template #foot>
      <button type="button" class="btn" :disabled="busy" @click="open = false">{{ intent.diaryId ? "返回对话继续修订" : "返回" }}</button>
      <button type="button" class="btn" :class="intent.operation === 'delete' ? 'danger' : 'primary'"
        :disabled="busy || !canApply" @click="apply">
        {{ busy ? "处理中…" : intent.operation === "delete" ? "确认删除" : "保存修改" }}
      </button>
    </template>
  </ModalDialog>
</template>

<script setup lang="ts">
import { computed, ref } from "vue";
import ModalDialog from "@/components/base/ModalDialog.vue";
import { errorMessage, request } from "@/api/http";
import { getDiary, updateDiary } from "@/api/diary";
import { getExperience, updateExperience } from "@/api/experience";
import { getKnowledge, updateKnowledge } from "@/api/knowledge";
import { getManualDraft, listManualDrafts, removeManualDraft, saveManualDraft, updateManualDraft } from "@/lib/manualDrafts";
import { keywordSearch, type SearchHit } from "@/api/search";
import { previewRecordChange, type RecordChangeIntent } from "@/api/recordChange";
import type { Diary, Experience, Knowledge } from "@/types";
import { useLibraryStore } from "@/stores/library";

const props = defineProps<{ intent: RecordChangeIntent }>();
const emit = defineEmits<{ cancel: []; saved: [message: string]; preview: [fields: Record<string, string>] }>();
const library = useLibraryStore();
const labels = { diary: "日记", experience: "经验", knowledge: "知识" };
const fieldLabels: Record<string, string> = {
  title: "标题", content: "正文", summary: "摘要", problem: "问题", cause: "原因", solution: "解决方案", lesson: "收获",
};
type RecordSnapshot = { kind: "diary"; item: Diary }
  | { kind: "experience"; item: Experience }
  | { kind: "knowledge"; item: Knowledge };
const operationLabel = computed(() => ({ add: "补充", trim: "删减", delete: "删除", revise: "修订" })[props.intent.operation]);
const allowed = ref(false);
const busy = ref(false);
const searched = ref(false);
const open = ref(false);
const error = ref("");
const query = ref(props.intent.keyword);
const instruction = ref(props.intent.instruction);
const refinement = ref("");
const hits = ref<SearchHit[]>([]);
const target = ref<SearchHit | null>(null);
const snapshot = ref<RecordSnapshot | null>(null);
const revisionDraft = computed(() => props.intent.diaryId ? listManualDrafts().find(item =>
  item.type === "diary" && String(item.payload.diaryId) === String(props.intent.diaryId)) : undefined);
let generatedDraftId: string | undefined;
let generatedDraftVersion: string | undefined;
const original = computed(() => snapshot.value ? textFields(snapshot.value) : {});
const after = ref<Record<string, string>>({});
const fields = computed(() => Object.keys(original.value));
const canApply = computed(() => {
  if (!snapshot.value) return false;
  if (props.intent.operation === "delete") return true;
  const required = snapshot.value.kind === "experience" ? "problem" : "content";
  if ("title" in after.value && !after.value.title.trim()) return false;
  return Boolean(after.value[required]?.trim()) && fields.value.some((key) => after.value[key] !== original.value[key]);
});

function allow() {
  allowed.value = true;
  if (props.intent.diaryId) {
    const hit: SearchHit = { kind: "diary", id: props.intent.diaryId, title: props.intent.keyword, excerpt: "", score: 1 };
    hits.value = [hit];
    select(hit);
    if (instruction.value.trim()) void prepare();
  } else if (query.value.trim()) void find();
}

function select(hit: SearchHit) {
  target.value = hit;
  snapshot.value = null;
  error.value = "";
}
async function find() {
  const term = query.value.trim();
  if (!term || busy.value) return;
  busy.value = true;
  error.value = "";
  hits.value = [];
  target.value = null;
  try {
    const result = await keywordSearch(term, 25);
    hits.value = props.intent.kind ? result.hits.filter(hit => hit.kind === props.intent.kind) : result.hits;
    searched.value = true;
  } catch (failure) {
    error.value = errorMessage(failure, "搜索失败");
  } finally {
    busy.value = false;
  }
}
async function load(hit: SearchHit): Promise<RecordSnapshot> {
  const id = String(hit.id);
  switch (hit.kind) {
    case "diary": return { kind: "diary", item: await getDiary(id) };
    case "knowledge": return { kind: "knowledge", item: await getKnowledge(id) };
    case "experience": return { kind: "experience", item: await getExperience(id) };
  }
}
function textFields(record: RecordSnapshot): Record<string, string> {
  if (record.kind === "experience") {
    const { problem, cause, solution, lesson } = record.item;
    return { problem, cause, solution, lesson };
  }
  if (record.kind === "diary" && props.intent.operation === "revise") {
    return { title: record.item.title, content: record.item.content, summary: record.item.summary };
  }
  return { content: record.item.content, summary: record.item.summary };
}
async function prepare() {
  const hit = target.value;
  if (!hit || busy.value) return;
  busy.value = true;
  error.value = "";
  try {
    const current = await load(hit);
    const before = textFields(current);
    if (props.intent.operation !== "delete") {
      const existing = revisionDraft.value;
      const working = existing
        ? Object.fromEntries(Object.entries(before).map(([key, value]) => [key, String(existing.payload[key] ?? value)]))
        : props.intent.workingCopy;
      const proposed = await previewRecordChange(hit.kind, hit.id, props.intent.operation, instruction.value.trim(), working);
      after.value = Object.fromEntries(Object.entries(before).map(([key, value]) => [key, proposed[key] ?? working?.[key] ?? value]));
      if (current.kind === "diary" && props.intent.diaryId) {
        const { id, date, tags, title } = current.item;
        const payload = { diaryId: String(id), date, tags: tags.join(","), ...existing?.payload, ...after.value };
        const latest = listManualDrafts().find(item => item.type === "diary" && String(item.payload.diaryId) === String(id));
        if (latest?.savedAt !== existing?.savedAt || latest?.id !== existing?.id) {
          throw new Error("草稿已有新的修改，请重新确认。");
        }
        const generated = existing
          ? updateManualDraft(existing.id, "diary", after.value.title ?? title, payload)
          : saveManualDraft("diary", after.value.title ?? title, payload);
        generatedDraftId = generated.id;
        generatedDraftVersion = generated.savedAt;
      }
      emit("preview", after.value);
    }
    snapshot.value = current;
    open.value = true;
  } catch (failure) {
    error.value = errorMessage(failure, "无法准备预览");
  } finally {
    busy.value = false;
  }
}
async function apply() {
  const hit = target.value;
  if (!hit || !canApply.value || busy.value) return;
  busy.value = true;
  error.value = "";
  try {
    const current = await load(hit);
    if (JSON.stringify(current) !== JSON.stringify(snapshot.value)) {
      error.value = "记录已有更新。请返回并重新生成预览。";
      return;
    }
    if (props.intent.operation === "delete") {
      if (current.kind === "diary") await library.deleteDiary(current.item.id);
      else if (current.kind === "knowledge") await library.deleteKnowledge(current.item.id);
      else {
        await request("/api/experiences/" + current.item.id, { method: "DELETE" });
        await library.refreshExperiences();
      }
    } else if (current.kind === "diary") {
      const { title, date, tags, id } = current.item;
      const generated = generatedDraftId ? getManualDraft(generatedDraftId) : undefined;
      if (generatedDraftId && generated?.savedAt !== generatedDraftVersion) {
        error.value = "草稿已有新的修改，请从草稿中心打开最新版本。";
        return;
      }
      await updateDiary(id, { title: after.value.title ?? title, date: String(generated?.payload.date ?? date),
        tags: generated ? String(generated.payload.tags ?? "").split(",").map(tag => tag.trim()).filter(Boolean) : tags,
        content: after.value.content ?? "", summary: after.value.summary });
      if (generatedDraftId) removeManualDraft(generatedDraftId);
      await library.refreshDiaries();
    } else if (current.kind === "knowledge") {
      const { title, category, domain, tags, mastery, id } = current.item;
      await updateKnowledge(id, { title, category, domain, tags, mastery, content: after.value.content ?? "", summary: after.value.summary });
      await library.refreshKnowledge();
    } else {
      const { title, domain, tags, id } = current.item;
      const { problem = "", cause, solution, lesson } = after.value;
      await updateExperience(id, { title, domain, tags, problem, cause, solution, lesson });
      await library.refreshExperiences();
    }
    open.value = false;
    emit("saved", props.intent.operation === "delete" ? "已删除记录" : "已保存修改");
  } catch (failure) {
    error.value = errorMessage(failure, "保存失败");
  } finally {
    busy.value = false;
  }
}

async function refine() {
  const hit = target.value;
  if (!hit || busy.value || !refinement.value.trim()) return;
  busy.value = true;
  error.value = "";
  try {
    after.value = await previewRecordChange(hit.kind, hit.id, "revise", refinement.value.trim(), after.value);
    refinement.value = "";
  } catch (failure) {
    error.value = errorMessage(failure, "更新预览失败");
  } finally {
    busy.value = false;
  }
}
</script>

<style scoped>
.record-choice { width: min(100%, 720px); margin: 0 auto 10px; padding: 13px 15px; border: 1px solid var(--line-2); border-radius: 12px; background: var(--surface); text-align: left; }
.record-question, .record-actions, .record-detail { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.record-question { justify-content: space-between; }
.record-question p { margin: 4px 0 0; color: var(--ink-2); font-size: 13px; }
.record-search { margin-top: 10px; }
.record-search input { flex: 1; min-width: 120px; }
.record-hit { display: flex; gap: 10px; width: 100%; padding: 8px; margin-top: 5px; text-align: left; border: 1px solid var(--line-2); background: transparent; color: inherit; border-radius: 8px; cursor: pointer; }
.record-hit:hover, .record-hit.selected { background: var(--paper); }
.record-instruction { display: grid; gap: 6px; margin: 12px 0; font-size: 13px; }
.record-error { color: var(--danger, #da9292); font-size: 13px; }
.record-field { margin: 14px 0; }
.record-comparison { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; margin-top: 5px; }
.record-comparison.single { grid-template-columns: minmax(0, 1fr); }
.record-comparison pre { white-space: pre-wrap; overflow-wrap: anywhere; max-height: 180px; overflow: auto; padding: 10px; margin: 4px 0; border: 1px solid var(--line-2); border-radius: 8px; font: inherit; }
.record-comparison textarea { display: block; width: 100%; margin-top: 4px; resize: vertical; }
@media (max-width: 600px) { .record-comparison { grid-template-columns: minmax(0, 1fr); } }
</style>

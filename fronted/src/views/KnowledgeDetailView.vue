<template>
  <div v-if="item" class="fade-in">
    <span class="crumb" @click="goBack">← 返回</span>

    <div class="detail-head">
      <div class="row between wrap">
        <div style="min-width: 260px">
          <span class="head-eyebrow">知识 · 沉淀卡片</span>
          <h1 class="h1" style="margin-bottom: 8px">{{ item.title }}</h1>
          <div class="row wrap small faint">
            <span>{{ item.domain }}</span>
            <span>·</span>
            <span>{{ item.category }}</span>
            <span>·</span>
            <span>{{ relative(item.updatedAt) }}更新</span>
          </div>
          <div class="tags" style="margin-top: 10px">
            <TagRow :tags="item.tags" @pick="searchTag" />
          </div>
        </div>
        <div class="row">
          <button type="button" class="btn sm" @click="openEdit">编辑</button>
          <button type="button" class="btn sm danger" :disabled="removing" @click="confirmDelete = true">删除</button>
        </div>
      </div>
    </div>

    <div class="split">
      <div class="stack">
        <div class="panel" style="cursor: pointer" @click="router.push(`/graph/local/${item.id}?type=knowledge&depth=2`)">
          <div class="panel-head"><b>🔗 查看关系图</b><span class="spacer" /><span class="small faint">查看该知识的局部关系网络</span></div>
        </div>

        <!-- 沉淀路径：日记 → 经验 → 知识 -->
        <div v-if="pathNodes.length" class="panel">
          <div class="panel-head"><b>沉淀路径</b><span class="spacer" /><span class="small faint">日记 → 经验 → 知识</span></div>
          <div class="panel-body">
            <StackPath :nodes="pathNodes" />
          </div>
        </div>

        <div class="panel">
          <div class="panel-head"><b>正文</b></div>
          <div class="panel-body">
            <MarkdownView :text="item.content" />
          </div>
        </div>

        <!-- 方案对比：仅当来源经验 ≥ 2 时显示，提示已采用互斥锁方案 -->
        <div v-if="compareBlock" class="panel">
          <div class="panel-head"><b>新旧方案对比</b><span class="spacer" /><span class="small faint">取自相关经验中的处理方式</span></div>
          <div class="panel-body">
            <CompareRow v-bind="compareBlock" />
          </div>
        </div>
      </div>

      <div class="stack">
        <div class="panel">
          <div class="panel-head"><b>掌握度</b></div>
          <div class="panel-body stack" style="gap: 10px">
            <EditorSegment
              :model-value="item.mastery"
              :options="MASTERIES"
              aria-label="修改掌握度"
              style="align-self: flex-start"
              @update:model-value="setMastery($event as Mastery)"
            />
            <p class="small faint" style="margin: 0">
              这里是修改知识状态，不是筛选列表；标记为「已掌握」会计入首页掌握率。
            </p>
          </div>
        </div>

        <div class="panel">
          <div class="panel-head">
            <b>相关知识</b>
            <span class="spacer" />
            <span class="badge">{{ related.length }}</span>
          </div>
          <div class="panel-body stack" style="gap: 8px">
            <div
              v-for="k in related"
              :key="k.id"
              class="kv-item"
              style="cursor: pointer"
              @click="router.push(`/knowledge/${k.id}`)"
            >
              <span>{{ k.category }} · {{ k.mastery }}</span>
              <p>{{ k.title }}</p>
            </div>
            <p v-if="!related.length" class="small faint">还没有互链，点击下方按钮补一条关系。</p>
            <button class="btn sm" @click="openLink">添加互链</button>
          </div>
        </div>

        <div class="panel">
          <div class="panel-head">
            <b>来源经验</b>
            <span class="spacer" />
            <span class="badge">{{ sources.length }}</span>
            <button class="btn sm" @click="openSourcePicker">编辑来源</button>
          </div>
          <div class="panel-body stack" style="gap: 8px">
            <div
              v-for="e in sources"
              :key="e.id"
              class="kv-item"
              style="cursor: pointer"
              @click="router.push(`/experiences/${e.id}`)"
            >
              <span>经验卡</span>
              <p>{{ e.title }}</p>
            </div>
            <p v-if="!sources.length" class="small faint">这条知识还没有关联的经验来源。</p>
          </div>
        </div>
      </div>
    </div>

    <ModalDialog v-model="showEdit" title="编辑知识正文" width="760px">
      <div class="stack">
        <div class="field">
          <label>标题</label>
          <input v-model="editForm.title" class="input" />
        </div>
        <div class="field">
          <label>领域</label>
          <SuggestCombo
            v-model="editForm.domain"
            :options="knownDomains"
            :maxlength="64"
            placeholder="选择已有领域，或输入新领域"
            aria-label="选择已有领域"
          />
        </div>
        <div class="field">
          <label>摘要</label>
          <input v-model="editForm.summary" class="input" />
        </div>
        <div class="field">
          <label>正文</label>
          <textarea v-model="editForm.content" class="textarea" style="min-height: 240px" />
        </div>
      </div>
      <template #foot>
        <div class="row" style="justify-content: flex-end; width: 100%">
          <button class="btn" @click="showEdit = false">取消</button>
          <button class="btn primary" :disabled="!editForm.title.trim() || !editForm.domain.trim()" @click="saveEdit">保存修改</button>
        </div>
      </template>
    </ModalDialog>

    <ModalDialog v-model="confirmDelete" title="删除这条知识？" width="460px">
      <p class="small" style="margin: 0">
        将删除《{{ item.title }}》。来源经验和日记会保留，只去掉和它的关联。该操作不可撤销。
      </p>
      <template #foot>
        <div class="row" style="justify-content: flex-end; width: 100%">
          <button type="button" class="btn" @click="confirmDelete = false">取消</button>
          <button type="button" class="btn danger" :disabled="removing" @click="removeKnowledge">
            {{ removing ? "删除中…" : "确认删除" }}
          </button>
        </div>
      </template>
    </ModalDialog>

    <ModalDialog v-model="showLink" title="添加知识互链" width="560px">
      <div class="stack" style="max-height: 46vh; overflow-y: auto">
        <button
          v-for="k in linkCandidates"
          :key="k.id"
          class="list-row"
          style="width: 100%; text-align: left"
          @click="addLink(k.id)"
        >
          <div class="title"><b>{{ k.title }}</b><span class="badge">{{ k.category }}</span></div>
          <div class="meta"><span>{{ k.domain }}</span></div>
        </button>
        <p v-if="!linkCandidates.length" class="small faint">其它知识都已经建立互链了。</p>
      </div>
    </ModalDialog>

    <!-- 编辑来源经验：经验↔知识关联统一在知识侧维护（勾选=关联，取消勾选=解除） -->
    <ModalDialog v-model="showSourcePicker" title="编辑来源经验" width="640px">
      <div class="stack">
        <div class="field">
          <label>搜索经验（标题 / 问题 / 领域 / 标签）</label>
          <input v-model="sourceKeyword" class="input" placeholder="输入关键词筛选…" />
        </div>
        <div class="pick-list">
          <label v-for="e in sourceChoices" :key="e.id" class="pick-row">
            <input v-model="pickedExperienceIds" type="checkbox" :value="e.id" />
            <span class="pick-text">
              <b>{{ e.title }}</b>
              <small class="faint">{{ e.domain }} · {{ e.problem }}</small>
            </span>
          </label>
          <p v-if="!sourceChoices.length" class="small faint" style="margin: 0">没有匹配的经验卡。</p>
        </div>
        <p class="small faint" style="margin: 0">勾选即设为这条知识的来源经验，取消勾选即解除；保存后按当前勾选全量更新。</p>
      </div>
      <template #foot>
        <div class="row" style="justify-content: flex-end; width: 100%">
          <button class="btn" @click="showSourcePicker = false">取消</button>
          <button class="btn primary" :disabled="savingSources" @click="saveSources">
            {{ savingSources ? "保存中…" : "保存" }}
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
import { computed, reactive, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import CompareRow from "@/components/base/CompareRow.vue";
import EditorSegment from "@/components/base/EditorSegment.vue";
import EmptyState from "@/components/base/EmptyState.vue";
import MarkdownView from "@/components/base/MarkdownView.vue";
import ModalDialog from "@/components/base/ModalDialog.vue";
import StackPath from "@/components/base/StackPath.vue";
import SuggestCombo from "@/components/base/SuggestCombo.vue";
import TagRow from "@/components/base/TagRow.vue";
import { errorMessage } from "@/api/http";
import { collectDomains, normalizeDomain } from "@/lib/domain";
import { relative } from "@/lib/format";
import { useGoBack } from "@/lib/nav";
import { useLibraryStore } from "@/stores/library";
import { useUiStore } from "@/stores/ui";
import type { Mastery } from "@/types";

const route = useRoute();
const router = useRouter();
const library = useLibraryStore();
const ui = useUiStore();
const goBack = useGoBack("/knowledge");

const MASTERIES: Mastery[] = ["已掌握", "部分掌握", "待补充"];

const showEdit = ref(false);
const showLink = ref(false);
const confirmDelete = ref(false);
const removing = ref(false);

const editForm = reactive({ title: "", domain: "", summary: "", content: "" });
const knownDomains = computed(() => collectDomains(library.knowledge));

const itemId = computed(() => String(route.params.id ?? ""));
const item = computed(() => library.knowledgeById(itemId.value));
const related = computed(() =>
  item.value ? library.knowledge.filter((k) => item.value?.relatedIds.includes(k.id)) : [],
);
const sources = computed(() =>
  item.value ? library.experiences.filter((e) => item.value?.sourceExperienceIds.includes(e.id)) : [],
);
const linkCandidates = computed(() =>
  library.knowledge.filter(
    (k) => k.id !== itemId.value && !item.value?.relatedIds.includes(k.id),
  ),
);

/** 沉淀路径：日记 → 经验 → 知识 */
const pathNodes = computed(() => {
  if (!item.value) return [];
  const nodes: Array<{ id: string; kind: "diary" | "experience" | "knowledge"; title: string }> = [];
  sources.value.forEach((e) => {
    const d = library.diaryById(e.diaryId);
    if (d) nodes.push({ id: d.id, kind: "diary", title: d.title });
    nodes.push({ id: e.id, kind: "experience", title: e.title });
  });
  nodes.push({ id: item.value.id, kind: "knowledge", title: item.value.title });
  // 简单去重
  const seen = new Set<string>();
  return nodes.filter((n) => (seen.has(`${n.kind}:${n.id}`) ? false : (seen.add(`${n.kind}:${n.id}`), true)));
});

/** 方案对比：来源经验 ≥ 2 时生成简易对比 */
const compareBlock = computed(() => {
  if (sources.value.length < 2) return null;
  return {
    left: { title: "传统方案", items: ["直接同步重建缓存", "依赖 TTL 过期", "无并发保护"] },
    right: { title: "本次采用", items: ["互斥锁控制重建", "失败请求短暂等待", "源头热点 Key 永不过期"] },
    best: "right" as const,
  };
});

watch(
  item,
  (value) => {
    if (!value) return;
    editForm.title = value.title;
    editForm.domain = value.domain;
    editForm.summary = value.summary;
    editForm.content = value.content;
  },
  { immediate: true },
);

watch(
  itemId,
  async (id) => {
    if (id) await library.fetchKnowledgeItem(id);
  },
  { immediate: true },
);

async function setMastery(m: Mastery) {
  await library.updateKnowledge(itemId.value, { mastery: m });
  ui.toast(`已标记为「${m}」`);
}

function openEdit() {
  showEdit.value = true;
}

async function saveEdit() {
  await library.updateKnowledge(itemId.value, {
    title: editForm.title.trim(),
    domain: normalizeDomain(editForm.domain),
    summary: editForm.summary.trim(),
    content: editForm.content,
  });
  showEdit.value = false;
  ui.toast("知识已更新");
}

function openLink() {
  showLink.value = true;
}

async function addLink(id: string) {
  const current = item.value;
  if (!current) return;
  await library.updateKnowledge(current.id, { relatedIds: [...current.relatedIds, id] });
  const other = library.knowledgeById(id);
  if (other && !other.relatedIds.includes(current.id)) {
    await library.updateKnowledge(other.id, { relatedIds: [...other.relatedIds, current.id] });
  }
  showLink.value = false;
  ui.toast("已建立双向互链");
}

/* ---------- 编辑来源经验：经验↔知识关联统一在知识侧维护 ---------- */

const showSourcePicker = ref(false);
const savingSources = ref(false);
const sourceKeyword = ref("");
const pickedExperienceIds = ref<string[]>([]);

const sourceChoices = computed(() => {
  const q = sourceKeyword.value.trim().toLowerCase();
  return library.experiences
    .filter((e) =>
      !q
        ? true
        : [e.title, e.problem, e.domain, e.tags.join(" ")].join(" ").toLowerCase().includes(q),
    )
    .slice(0, 50);
});

async function openSourcePicker() {
  // 经验列表按需加载（知识详情页平时只拉知识本身）
  if (!library.experiences.length) await library.refreshExperiences();
  pickedExperienceIds.value = item.value ? [...item.value.sourceExperienceIds] : [];
  sourceKeyword.value = "";
  showSourcePicker.value = true;
}

async function saveSources() {
  const current = item.value;
  if (!current || savingSources.value) return;
  savingSources.value = true;
  try {
    await library.updateKnowledge(current.id, { sourceExperienceIds: [...pickedExperienceIds.value] });
    showSourcePicker.value = false;
    ui.toast("来源经验已更新");
  } catch (error) {
    ui.toast(errorMessage(error, "保存失败"), "error");
  } finally {
    savingSources.value = false;
  }
}

async function removeKnowledge() {
  const target = item.value;
  if (!target) return;
  removing.value = true;
  try {
    await library.deleteKnowledge(target.id);
    confirmDelete.value = false;
    ui.toast("知识已删除", "warn");
    router.push("/knowledge");
  } catch (error) {
    ui.toast(errorMessage(error, "删除失败"), "error");
  } finally {
    removing.value = false;
  }
}

function searchTag(tag: string) {
  router.push({ name: "search", query: { q: tag } });
}
</script>

<style scoped>
/* 页头 eyebrow：与草稿页同一套标题层级（内容标题为主，类型标识降级为小字） */
.head-eyebrow {
  display: block;
  color: var(--mute);
  font-size: 11px;
  letter-spacing: 0.4px;
  margin-bottom: 4px;
}

/* 实体纸面：panel 不透明遮住背景粒子，圆角对齐草稿页右列 */
.split .panel {
  background: var(--surface);
  border-radius: 10px;
}

/* ---------- 来源经验选择列表 ---------- */
.pick-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
  max-height: 240px;
  overflow: auto;
  border: 1px solid var(--line-1);
  border-radius: 8px;
  padding: 4px;
}

.pick-row {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 6px 8px;
  border-radius: 6px;
  cursor: pointer;
}

.pick-row:hover {
  background: var(--surface-2);
}

.pick-text {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}
</style>

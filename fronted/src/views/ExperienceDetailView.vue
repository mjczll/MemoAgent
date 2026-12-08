<template>
  <div v-if="item" class="fade-in">
    <span class="crumb" @click="goBack">← 返回</span>

    <div class="detail-head">
      <div class="row between wrap">
        <div style="min-width: 260px">
          <h1 class="h1" style="margin-bottom: 8px">{{ item.title }}</h1>
          <div class="row wrap small faint">
            <span>{{ item.domain }}</span>
            <span>·</span>
            <span>{{ item.createdAt.slice(0, 10) }} 沉淀</span>
          </div>
          <div class="tags" style="margin-top: 10px">
            <TagRow :tags="item.tags" @pick="searchTag" />
          </div>
        </div>
        <div class="row">
          <button class="btn sm primary" @click="openEdit">编辑</button>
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
          <div class="panel-head"><b>经验 · 一句话带走</b></div>
          <div class="panel-body">
            <MarkdownView :text="`> ${item.lesson}`" />
          </div>
        </div>
      </div>

      <div class="stack">
        <div class="panel">
          <div class="panel-head"><b>关联知识</b><span class="spacer" /><span class="badge">{{ knowledges.length }}</span></div>
          <div class="panel-body stack" style="gap: 8px">
            <div
              v-for="k in knowledges"
              :key="k.id"
              class="kv-item"
              style="cursor: pointer"
              @click="router.push(`/knowledge/${k.id}`)"
            >
              <span>{{ k.domain }} · {{ k.category }} · {{ k.mastery }}</span>
              <p>{{ k.title }}</p>
            </div>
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

  <!-- 编辑经验卡：内容字段可改，来源日记不可换（经验只归属来源日记） -->
  <ModalDialog v-model="showEdit" title="编辑经验卡" width="680px">
    <div class="stack">
      <div class="field">
        <label>标题</label>
        <input v-model="editForm.title" class="input" maxlength="200" />
      </div>
      <div class="field">
        <label>领域</label>
        <SuggestCombo
          v-model="editForm.domain"
          :options="domainChoices"
          :maxlength="64"
          placeholder="选择已有领域，或输入新领域"
          aria-label="选择领域"
        />
      </div>
      <div class="field">
        <label>问题（必填）</label>
        <textarea v-model="editForm.problem" class="textarea" style="min-height: 72px" />
      </div>
      <div class="field">
        <label>原因</label>
        <textarea v-model="editForm.cause" class="textarea" style="min-height: 60px" />
      </div>
      <div class="field">
        <label>解决方案</label>
        <textarea v-model="editForm.solution" class="textarea" style="min-height: 60px" />
      </div>
      <div class="field">
        <label>经验</label>
        <textarea v-model="editForm.lesson" class="textarea" style="min-height: 60px" />
      </div>
      <div class="field">
        <label>标签（逗号分隔）</label>
        <input v-model="editForm.tagsText" class="input" placeholder="Redis, 缓存" />
      </div>
      <p class="small faint" style="margin: 0">来源日记不可更换；关联知识请到知识详情页的「来源经验」中维护。</p>
    </div>
    <template #foot>
      <div class="row" style="justify-content: flex-end; width: 100%">
        <button class="btn" @click="showEdit = false">取消</button>
        <button class="btn primary" :disabled="!canSaveEdit || savingEdit" @click="saveEdit">
          {{ savingEdit ? "保存中…" : "保存" }}
        </button>
      </div>
    </template>
  </ModalDialog>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { errorMessage } from "@/api/http";
import EmptyState from "@/components/base/EmptyState.vue";
import MarkdownView from "@/components/base/MarkdownView.vue";
import ModalDialog from "@/components/base/ModalDialog.vue";
import StackPath from "@/components/base/StackPath.vue";
import SuggestCombo from "@/components/base/SuggestCombo.vue";
import TagRow from "@/components/base/TagRow.vue";
import { useGoBack } from "@/lib/nav";
import { useLibraryStore } from "@/stores/library";
import { useUiStore } from "@/stores/ui";

const route = useRoute();
const router = useRouter();
const library = useLibraryStore();
const ui = useUiStore();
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
  router.push({ name: "search", query: { q: tag } });
}

/* ---------- 编辑经验卡：内容字段可改，来源日记与关联知识不在经验侧维护 ---------- */

const showEdit = ref(false);
const savingEdit = ref(false);
const editForm = reactive({
  title: "",
  domain: "",
  problem: "",
  cause: "",
  solution: "",
  lesson: "",
  tagsText: "",
});

/** 领域候选 = 已有经验的领域去重（与新建经验弹窗同一口径） */
const domainChoices = computed(() =>
  [...new Set(library.experiences.map((e) => e.domain).filter(Boolean))].sort((a, b) => a.localeCompare(b)),
);

const canSaveEdit = computed(() =>
  Boolean(editForm.title.trim() && editForm.problem.trim()),
);

function openEdit() {
  const e = item.value;
  if (!e) return;
  Object.assign(editForm, {
    title: e.title,
    domain: e.domain ?? "",
    problem: e.problem,
    cause: e.cause ?? "",
    solution: e.solution ?? "",
    lesson: e.lesson ?? "",
    tagsText: e.tags.join(", "),
  });
  showEdit.value = true;
}

async function saveEdit() {
  if (!item.value || !canSaveEdit.value || savingEdit.value) return;
  savingEdit.value = true;
  const tags = editForm.tagsText
    .split(/[,，、\s]+/)
    .map((t) => t.trim())
    .filter(Boolean);
  try {
    await library.updateExperience(item.value.id, {
      title: editForm.title.trim(),
      problem: editForm.problem.trim(),
      cause: editForm.cause.trim(),
      solution: editForm.solution.trim(),
      lesson: editForm.lesson.trim(),
      domain: editForm.domain.trim(),
      tags,
    });
    showEdit.value = false;
    ui.toast("经验卡已更新");
  } catch (error) {
    ui.toast(errorMessage(error, "保存失败"), "error");
  } finally {
    savingEdit.value = false;
  }
}
</script>

<style scoped>
/* 实体纸面：panel 不透明遮住背景粒子，圆角对齐草稿页右列 */
.split .panel {
  background: var(--surface);
  border-radius: 10px;
}
</style>

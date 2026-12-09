<template>
  <div class="fade-in">
    <!-- 从草稿中心恢复：背景渲染草稿中心页面，恢复弹窗浮于其上，不露出知识列表 -->
    <DraftsCenterView v-if="restoreMode" style="width: min(100%, 1180px); margin-inline: auto" />
    <template v-else>
    <div class="page-head">
      <div class="grow">
        <h1 class="h1">知识库</h1>
        <p class="lede" style="margin-bottom: 0">
          {{
            loadError
              ? "后端数据不可用，列表未加载。"
              : `共 ${library.knowledge.length} 条知识，已掌握 ${stats.mastered} 条（${stats.masteryRate}%），涵盖 ${knownDomains.length} 个领域。`
          }}
        </p>
      </div>
      <button type="button" class="btn primary" @click="openCreate">新建知识</button>
    </div>

    <FilterBar>
      <FilterSearch
        v-model="filters.keyword"
        placeholder="搜索标题、摘要或正文…"
        @search="writeRoute"
      />
      <FilterSelect
        v-model="filters.domain"
        :options="domainOptions"
        label="领域"
        aria-label="按领域筛选"
        @update:model-value="writeRoute"
      />
      <FilterSegment
        v-model="filters.mastery"
        :options="masteryOptions"
        aria-label="按掌握度筛选"
        @update:model-value="writeRoute"
      />
    </FilterBar>

    <div v-if="loadError" class="panel">
      <div class="panel-body">
        <EmptyState icon="⚠" title="知识库加载失败" :hint="`${loadError}（后端数据不可用，以下内容不完整）`">
          <button type="button" class="btn primary sm" @click="retry">重试</button>
        </EmptyState>
      </div>
    </div>

    <template v-else>
      <div class="stack">
        <div v-for="group in groups" :key="group.category" class="panel">
          <div class="panel-head">
            <b>{{ group.category }}</b>
            <span class="spacer" />
            <span class="small faint">{{ group.items.length }} 条</span>
          </div>
          <div class="list">
            <div
              v-for="item in group.items"
              :key="item.id"
              class="list-row"
              @click="router.push(`/knowledge/${item.id}`)"
            >
              <div class="title">
                <b>{{ item.title }}</b>
                <span class="tag" :class="{ ok: item.mastery === '已掌握', warn: item.mastery === '待补充' }">
                  {{ item.mastery }}
                </span>
              </div>
              <div class="meta">
                <span>{{ item.domain }}</span>
                <span>{{ item.category }}</span>
                <span>互链 {{ item.relatedIds.length }}</span>
                <span v-if="item.sourceExperienceIds.length">来源经验 {{ item.sourceExperienceIds.length }}</span>
                <span>{{ relative(item.updatedAt) }}更新</span>
              </div>
              <div class="desc">{{ previewText(item) }}</div>
              <div v-if="item.tags.length" class="kb-tags">
                <span v-for="tag in item.tags.slice(0, 4)" :key="tag" class="kb-tag">{{ tag }}</span>
                <span v-if="item.tags.length > 4" class="kb-tag more">+{{ item.tags.length - 4 }}</span>
              </div>
            </div>
          </div>
        </div>
      </div>

      <EmptyState
        v-if="!groups.length"
        icon="📚"
        title="没有匹配的知识条目"
        hint="换个关键词或领域试试，也可以手动新建一条。"
      >
        <button type="button" class="btn primary sm" @click="openCreate">新建知识</button>
      </EmptyState>
    </template>
    </template>

    <!-- 点蒙层/✕误关时若有内容，先询问是否存为草稿（草稿中心可恢复） -->
    <ModalDialog v-model="showCreate" title="新建知识条目" width="680px" guard-close @request-close="handleRequestClose">
      <div class="stack">
        <div class="field">
          <label>标题</label>
          <input v-model="createForm.title" class="input" placeholder="例如：Redis 缓存击穿的三种成因" />
        </div>
        <div class="row wrap">
          <div class="field grow" style="min-width: 180px">
            <label>领域</label>
            <SuggestCombo
              v-model="createForm.domain"
              :options="knownDomains"
              :maxlength="64"
              placeholder="选择已有领域，或输入新领域"
              aria-label="选择已有领域"
            />
          </div>
          <div class="field grow" style="min-width: 180px">
            <label>分类</label>
            <input v-model="createForm.category" class="input" placeholder="例如：缓存" />
          </div>
        </div>
        <div class="field">
          <label>标签（逗号分隔）</label>
          <input v-model="createForm.tagsText" class="input" placeholder="Redis, 缓存, 一致性" />
        </div>
        <div class="field">
          <label>正文（Markdown）</label>
          <textarea v-model="createForm.content" class="textarea" style="min-height: 160px" />
        </div>
      </div>
      <template #foot>
        <div class="row" style="justify-content: flex-end; width: 100%">
          <!-- 取消与点蒙层/✕ 同守卫：有内容时先询问是否存为草稿 -->
          <button class="btn" @click="handleRequestClose">取消</button>
          <button class="btn primary" :disabled="!canCreate" @click="create">保存</button>
        </div>
      </template>
    </ModalDialog>

    <!-- 误关确认：是否把已填内容存为草稿 -->
    <ModalDialog v-model="showCloseConfirm" title="是否保存为草稿？" variant="confirm" width="420px">
      <p class="small" style="margin: 0">
        弹窗里有未保存的内容。可以先存为草稿（在草稿中心恢复继续填写），也可以放弃这些内容。
      </p>
      <template #foot>
        <div class="row" style="justify-content: flex-end; width: 100%; gap: 8px">
          <button class="btn sm" @click="showCloseConfirm = false">继续编辑</button>
          <button class="btn sm" @click="discardCreate">不保存</button>
          <button class="btn primary sm" @click="saveAsDraft">保存为草稿</button>
        </div>
      </template>
    </ModalDialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { errorMessage } from "@/api/http";
import EmptyState from "@/components/base/EmptyState.vue";
import FilterBar from "@/components/base/FilterBar.vue";
import FilterSearch from "@/components/base/FilterSearch.vue";
import FilterSegment from "@/components/base/FilterSegment.vue";
import FilterSelect from "@/components/base/FilterSelect.vue";
import ModalDialog from "@/components/base/ModalDialog.vue";
import SuggestCombo from "@/components/base/SuggestCombo.vue";
import DraftsCenterView from "@/views/DraftsCenterView.vue";
import { collectDomains, normalizeDomain } from "@/lib/domain";
import { relative } from "@/lib/format";
import { useFilterSync } from "@/lib/filterSync";
import { getManualDraft, removeManualDraft, saveManualDraft, updateManualDraft } from "@/lib/manualDrafts";
import { useLibraryStore } from "@/stores/library";
import { useUiStore } from "@/stores/ui";
import type { Knowledge } from "@/types";
import type { Mastery } from "@/types";

const router = useRouter();
const route = useRoute();
const library = useLibraryStore();
const ui = useUiStore();

/** 恢复草稿模式：页面主体隐藏、只显示恢复弹窗（setup 同步判定，避免列表闪现） */
const restoreMode = ref(Boolean(route.query.restoreDraft));

// 恢复草稿期间侧栏高亮「草稿中心」而非知识库页：路由仍在 /knowledge，靠全局状态旁路
ui.draftRestoreActive = restoreMode.value;
watch(restoreMode, (v) => (ui.draftRestoreActive = v));
onBeforeUnmount(() => (ui.draftRestoreActive = false));

const MASTERIES: Mastery[] = ["已掌握", "部分掌握", "待补充"];

/** 领域无限增长用下拉，掌握度是固定三个枚举用胶囊（筛选语言规范） */
const { filters, applyRoute, writeRoute } = useFilterSync({
  routeName: "knowledge",
  defaults: {
    keyword: "",
    domain: "all",
    mastery: "all",
  },
});

// 首次进入时从 URL 恢复筛选状态（客户端过滤是响应式的，无需手动触发查询）
applyRoute();

const loadError = computed(() => library.knowledgeError);

/** 后端不可用时的重试入口 */
async function retry() {
  await library.refreshKnowledge();
}

const showCreate = ref(false);

const createForm = reactive({
  title: "",
  domain: "",
  category: "",
  tagsText: "",
  content: "",
});

const stats = computed(() => library.stats);
const knownDomains = computed(() => collectDomains(library.knowledge));
const canCreate = computed(() => Boolean(createForm.title.trim() && createForm.domain.trim()));

/* ---------- 误关守卫：点蒙层/✕ 时询问是否存为草稿 ---------- */

const showCloseConfirm = ref(false);

const createHasContent = computed(() =>
  Object.values(createForm).some((v) => String(v).trim() !== ""),
);

function handleRequestClose() {
  if (createHasContent.value) {
    showCloseConfirm.value = true;
    return;
  }
  showCreate.value = false;
  // 恢复草稿模式下关闭弹窗：回草稿中心（正常新建则留在本页）
  if (restoreMode.value) router.push("/drafts");
}

function discardCreate() {
  showCloseConfirm.value = false;
  showCreate.value = false;
  ui.toast("已放弃未保存的内容");
  // 从草稿中心恢复的：放弃后回到草稿中心
  if (restoredDraftId.value) router.push("/drafts");
}

function saveAsDraft() {
  showCloseConfirm.value = false;
  showCreate.value = false;
  if (restoredDraftId.value) {
    // 从草稿恢复后再存：覆盖原草稿，不产生重复条目，然后回草稿中心
    updateManualDraft(restoredDraftId.value, "knowledge", createForm.title, { ...createForm });
    ui.toast("已存入草稿中心");
    router.push("/drafts");
    return;
  }
  saveManualDraft("knowledge", createForm.title, { ...createForm });
  ui.toast("已存入草稿中心");
}

/** 恢复自草稿中心的草稿 id：保存成功后才删除，恢复本身不动草稿 */
const restoredDraftId = ref("");

/* ---------- 从草稿中心恢复：?restoreDraft=<id> 灌回表单（草稿保留，保存成功后才删） ---------- */

onMounted(() => {
  const draftId = String(route.query.restoreDraft ?? "");
  if (!draftId) {
    restoreMode.value = false;
    return;
  }
  const draft = getManualDraft(draftId);
  if (!draft || draft.type !== "knowledge") {
    // 草稿不存在（已删/类型不符）：恢复隐藏，正常显示知识页
    restoreMode.value = false;
    return;
  }
  Object.assign(createForm, {
    title: "",
    domain: "",
    category: "",
    tagsText: "",
    content: "",
    ...draft.payload,
  });
  restoredDraftId.value = draftId;
  showCreate.value = true;
  // 清掉 query，避免刷新时重复恢复
  router.replace({ query: { ...route.query, restoreDraft: undefined } });
});

const masteryOptions = [
  { value: "all", label: "全部掌握度" },
  ...MASTERIES.map((m) => ({ value: m, label: m })),
];

const domainOptions = computed(() => {
  const counts = new Map<string, number>();
  for (const item of library.knowledge) {
    const name = item.domain.trim();
    if (!name) continue;
    counts.set(name, (counts.get(name) ?? 0) + 1);
  }
  return [
    { value: "all", label: "全部领域", count: library.knowledge.length },
    ...knownDomains.value.map((name) => ({
      value: name,
      label: name,
      count: counts.get(name) ?? 0,
    })),
  ];
});

const filtered = computed(() => {
  const q = filters.keyword.trim().toLowerCase();
  return library.knowledge
    .filter((k) => (filters.domain === "all" ? true : k.domain === filters.domain))
    .filter((k) => (filters.mastery === "all" ? true : k.mastery === filters.mastery))
    .filter((k) =>
      !q
        ? true
        : [k.title, k.summary, k.content, k.tags.join(" "), k.category]
            .join(" ")
            .toLowerCase()
            .includes(q),
    );
});

const groups = computed(() => {
  const map = new Map<string, typeof library.knowledge>();
  filtered.value.forEach((k) => {
    const key = k.category || "未分类";
    const list = map.get(key) ?? [];
    list.push(k);
    map.set(key, list);
  });
  return [...map.entries()].map(([category, items]) => ({ category, items }));
});

/**
 * 行内预览：一行封顶，格式统一。
 * 有正文时优先展示正文（轻量去 Markdown 记号、空白归一）；没有正文时回落摘要。
 */
function previewText(item: Knowledge): string {
  const raw = (item.content ?? "").trim();
  if (!raw) return item.summary ?? "";
  return raw
    .replace(/^#{1,6}\s+/gm, "")
    .replace(/[*`_>[\]]/g, "")
    .replace(/\s+/g, " ")
    .trim();
}

function openCreate() {
  createForm.title = "";
  createForm.domain = "";
  createForm.category = "";
  createForm.tagsText = "";
  createForm.content = "";
  showCreate.value = true;
}

watch(knownDomains, (names) => {
  if (filters.domain !== "all" && !names.includes(filters.domain)) {
    filters.domain = "all";
    writeRoute();
  }
});

async function create() {
  if (!canCreate.value) return;
  const tags = createForm.tagsText
    .split(/[,，、\s]+/)
    .map((t) => t.trim())
    .filter(Boolean);
  const content = createForm.content.trim() || createForm.title.trim();
  try {
    const id = await library.createKnowledge({
      title: createForm.title.trim(),
      domain: normalizeDomain(createForm.domain),
      category: createForm.category.trim() || "未分类",
      tags,
      content,
      summary: content.slice(0, 60),
    });
    showCreate.value = false;
    if (restoredDraftId.value) {
      // 草稿已正式落库，删除草稿记录
      removeManualDraft(restoredDraftId.value);
      restoredDraftId.value = "";
    }
    ui.toast("知识条目已创建");
    router.push(`/knowledge/${id}`);
  } catch (error) {
    ui.toast(errorMessage(error, "创建失败"), "error");
  }
}
</script>

<style scoped>
/* 知识行：预览一行封顶（仅本页，不影响日记/草稿/搜索的同款行） */
.list-row {
  padding: 12px 14px;
}

.list-row .meta {
  margin-top: 2px;
}

.list-row .desc {
  margin-top: 4px;
  line-height: 1.55;
  -webkit-line-clamp: 1;
}

/* 标签行：弱化中性胶囊，与经验页同款口径 */
.kb-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
  margin-top: 7px;
}

.kb-tag {
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--surface-2);
  color: var(--mute);
  font-size: 11px;
  line-height: 1.5;
}

.kb-tag.more {
  background: transparent;
  color: var(--faint);
}
</style>

<template>
  <!-- 整页骨架只在没有任何缓存数据（如直接刷新 URL）时出现；
       从列表点进来时用列表缓存直显头部，正文与侧栏数据后台补齐 -->
  <div v-if="loading && !diary" class="fade-in" aria-busy="true" aria-label="正在打开日记">
    <span class="crumb skeleton" style="display: inline-block; width: 64px; height: 14px"></span>

    <div class="detail-head">
      <div class="row between wrap">
        <div style="min-width: 260px; flex: 1">
          <div class="skeleton" style="height: 28px; width: 40%; margin-bottom: 12px"></div>
          <div class="skeleton skel-line" style="width: 180px"></div>
          <div class="row" style="gap: 8px; margin-top: 14px">
            <span class="skeleton" style="height: 20px; width: 64px; border-radius: 999px"></span>
            <span class="skeleton" style="height: 20px; width: 52px; border-radius: 999px"></span>
            <span class="skeleton" style="height: 20px; width: 70px; border-radius: 999px"></span>
          </div>
        </div>
      </div>
    </div>

    <div class="split">
      <div class="panel">
        <div class="panel-head"><b>正文</b></div>
        <div class="panel-body">
          <div class="skeleton skel-line"></div>
          <div class="skeleton skel-line" style="width: 92%"></div>
          <div class="skeleton skel-line" style="width: 96%"></div>
          <div class="skeleton skel-line" style="width: 88%"></div>
          <div class="skeleton skel-line" style="width: 60%"></div>
        </div>
      </div>
      <div class="stack">
        <div class="panel">
          <div class="panel-head"><b>关联经验</b></div>
          <div class="panel-body">
            <div class="skeleton skel-line" style="width: 72%"></div>
            <div class="skeleton skel-line" style="width: 55%"></div>
          </div>
        </div>
        <div class="panel">
          <div class="panel-head"><b>关联日记</b></div>
          <div class="panel-body">
            <div class="skeleton skel-line" style="width: 66%"></div>
          </div>
        </div>
      </div>
    </div>
  </div>

  <div v-else-if="diary" class="fade-in">
    <span class="crumb" @click="goBack">← 返回</span>

    <div class="detail-head">
      <div class="row between wrap">
        <div style="min-width: 260px">
          <h1 class="h1" style="margin-bottom: 8px">{{ diary.title }}</h1>
          <div class="row wrap small faint">
            <span>{{ diary.date }}</span>
            <span>{{ originLabel(diary.origin) }}</span>
          </div>
          <div class="tags" style="margin-top: 10px">
            <TagRow :tags="diary.tags" @pick="searchTag" />
          </div>
        </div>
        <div class="row">
          <button class="btn sm" @click="router.push(`/diaries/${diary.id}/edit`)">编辑</button>
          <button class="btn sm danger" :disabled="removing" @click="confirmDelete = true">删除</button>
        </div>
      </div>
    </div>

    <div class="split">
      <div class="panel">
        <div class="panel-head">
          <b>正文</b>
          <span class="spacer" />
          <span class="small faint">{{ relative(diary.createdAt) }}记录</span>
        </div>
        <div class="panel-body">
          <div v-if="bodyLoading && !diary.content" aria-hidden="true">
            <div class="skeleton skel-line"></div>
            <div class="skeleton skel-line" style="width: 92%"></div>
            <div class="skeleton skel-line" style="width: 88%"></div>
            <div class="skeleton skel-line" style="width: 60%"></div>
          </div>
          <MarkdownView v-else :text="diary.content" />
          <section v-if="savedFollowUps.length" class="stack">
            <h2 class="h2">后续记录</h2>
            <div v-for="item in savedFollowUps" :key="item.id">
              <span class="tag">AI 补充</span>
              <p style="white-space: pre-wrap">{{ item.content }}</p>
            </div>
          </section>
        </div>
      </div>

      <div class="stack">
        <div class="panel" style="cursor: pointer" @click="router.push(`/graph/local/${diary.id}?type=diary&depth=2`)">
          <div class="panel-head"><b>🔗 查看关系图</b><span class="spacer" /><span class="small faint">查看该日记的局部关系网络</span></div>
        </div>

        <div v-if="relatedDiaries.length" class="panel">
          <div class="panel-head">
            <b>关联日记</b>
            <span class="spacer" />
            <span class="small faint">{{ relatedDiaries.length }} 篇</span>
          </div>
          <div class="panel-body stack" style="gap: 6px">
            <button
              v-for="item in relatedDiaries"
              :key="item.id"
              class="btn ghost sm"
              style="justify-content: flex-start; text-align: left; gap: 8px"
              :title="`查看「${item.title}」`"
              @click="router.push(`/diaries/${item.id}`)"
            >
              <span style="flex: 1">{{ item.title }}</span>
              <span class="small faint">{{ item.date }}</span>
            </button>
          </div>
        </div>

        <div class="panel">
          <div class="panel-head">
            <b>关联经验</b>
            <span class="spacer" />
            <span class="small faint">{{ experiences.length }} 条</span>
          </div>
          <div class="panel-body stack" style="gap: 6px">
            <template v-if="bodyLoading && !experiences.length">
              <div class="skeleton skel-line" style="width: 72%"></div>
              <div class="skeleton skel-line" style="width: 55%"></div>
            </template>
            <template v-else>
            <button
              v-for="item in experiences"
              :key="item.id"
              class="btn ghost sm"
              style="justify-content: flex-start; text-align: left; gap: 8px"
              :title="`查看「${item.title}」`"
              @click="router.push(`/experiences/${item.id}`)"
            >
              <span style="flex: 1">{{ item.title }}</span>
              <span class="small faint">{{ item.createdAt?.slice(0, 10) }}</span>
            </button>
            <p v-if="!experiences.length" class="small faint">还没有提炼出经验卡。</p>
            <div v-if="autoCandidates.length" style="margin: 4px 0 8px">
              <div class="small faint" style="margin-bottom: 6px">
                系统发现 {{ autoCandidates.length }} 条经验候选，确认后才写入
              </div>
              <div v-for="item in autoCandidates" :key="item.id" class="kv-item" style="margin-bottom: 10px">
                <span>{{ item.domain }}</span>
                <p style="font-weight: 500">{{ item.title }}</p>
                <p><b>问题</b> {{ item.problem }}</p>
                <p v-if="item.lesson"><b>经验</b> {{ item.lesson }}</p>
                <div class="row" style="gap: 8px; margin-top: 6px">
                  <button
                    type="button"
                    class="btn sm primary"
                    :disabled="busyCandidate === item.id"
                    @click="acceptCandidate(item)"
                  >
                    采纳
                  </button>
                  <button
                    type="button"
                    class="btn sm"
                    :disabled="busyCandidate === item.id"
                    @click="ignoreCandidate(item)"
                  >
                    忽略
                  </button>
                </div>
              </div>
            </div>
            <button
              v-if="!experiences.length"
              type="button"
              class="btn sm"
              :disabled="extracting || savingExperiences"
              @click="extract"
            >
              {{ extracting ? "提炼中…" : "从这篇日记提炼经验" }}
            </button>
            <p v-if="extractError" class="small" style="color: var(--danger, #e66); margin: 8px 0 0">{{ extractError }}</p>
            <p v-else-if="extracted && !candidates.length" class="small faint" style="margin: 8px 0 0">这篇没有可沉淀的经验。</p>
            <div v-for="(item, index) in candidates" :key="index" class="kv-item" style="margin-top: 8px">
              <label>
                <input v-model="item.keep" type="checkbox" />
                留下这条经验
              </label>
              <p><b>问题</b> {{ item.problem }}</p>
              <p v-if="item.cause"><b>原因</b> {{ item.cause }}</p>
              <p v-if="item.solution"><b>解决方案</b> {{ item.solution }}</p>
              <p v-if="item.lesson"><b>经验</b> {{ item.lesson }}</p>
              <label v-if="item.knowledge">
                <input v-model="item.keepKnowledge" type="checkbox" :disabled="!item.keep" />
                同时写入知识：{{ item.knowledge.title }}
              </label>
            </div>
            <button
              v-if="candidates.some((item) => item.keep)"
              type="button"
              class="btn sm primary"
              :disabled="savingExperiences"
              @click="saveExperiences"
            >
              {{ savingExperiences ? "保存中…" : "保存选中的经验" }}
            </button>
            </template>
          </div>
        </div>

        <div v-if="knowledges.length" class="panel">
          <div class="panel-head">
            <b>关联知识</b>
            <span class="spacer" />
            <span class="small faint">{{ knowledges.length }} 条</span>
          </div>
          <div class="panel-body stack" style="gap: 6px">
            <button
              v-for="item in knowledges"
              :key="item.id"
              class="btn ghost sm"
              style="justify-content: flex-start; text-align: left; gap: 8px"
              :title="`查看「${item.title}」`"
              @click="router.push(`/knowledge/${item.id}`)"
            >
              <span style="flex: 1">{{ item.title }}</span>
              <span class="small faint">{{ item.updatedAt?.slice(0, 10) }}</span>
            </button>
          </div>
        </div>

        <div v-if="wikiLinks.length" class="panel ai-block">
          <div class="panel-head"><b>双链</b></div>
          <div class="panel-body stack" style="gap: 8px">
            <button
              v-for="link in wikiLinks"
              :key="link"
              class="btn ghost"
              style="justify-content: flex-start; text-align: left"
              @click="openWiki(link)"
            >
              [[{{ link }}]] 查看相关沉淀
            </button>
          </div>
        </div>
      </div>
    </div>

    <ModalDialog v-model="confirmDelete" title="删除这篇日记？" width="460px">
      <p class="small" style="margin: 0">
        将删除《{{ diary.title }}》，同时移除由它提炼出的经验卡；相关知识会保留在知识库中（仅解除与这篇日记的关联）。该操作不可撤销。
      </p>
      <template #foot>
        <div class="row" style="justify-content: flex-end; width: 100%">
          <button class="btn" @click="confirmDelete = false">取消</button>
          <button class="btn danger" :disabled="removing" @click="removeDiary">
            {{ removing ? "删除中…" : "确认删除" }}
          </button>
        </div>
      </template>
    </ModalDialog>
  </div>

  <EmptyState v-else icon="🕳" title="找不到这篇日记" hint="它可能已被删除，回到列表看看其它记录。">
    <button class="btn primary sm" @click="router.push('/diaries')">返回日记列表</button>
  </EmptyState>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import {
  acceptDiaryCandidate,
  extractDiary,
  ignoreDiaryCandidate,
  listDiaryCandidates,
  type DiaryCandidate,
  type ExperienceCandidate,
} from "@/api/diary";
import { createExperience } from "@/api/experience";
import { errorMessage } from "@/api/http";
import { listDiaryFollowUps, type DiaryFollowUp } from "@/api/diaryFollowUp";
import EmptyState from "@/components/base/EmptyState.vue";
import MarkdownView from "@/components/base/MarkdownView.vue";
import ModalDialog from "@/components/base/ModalDialog.vue";
import TagRow from "@/components/base/TagRow.vue";
import { relative } from "@/lib/format";
import { extractWikiLinks } from "@/lib/markdown";
import { useGoBack } from "@/lib/nav";
import { useLibraryStore } from "@/stores/library";
import { useUiStore } from "@/stores/ui";
import type { Diary } from "@/types";

const route = useRoute();
const router = useRouter();
const library = useLibraryStore();
const ui = useUiStore();
const savedFollowUps = ref<DiaryFollowUp[]>([]);
const goBack = useGoBack("/diaries");

interface OrganizedExperience extends ExperienceCandidate {
  keep: boolean;
  keepKnowledge: boolean;
}

const confirmDelete = ref(false);
const loading = ref(true);
/** 正文与经验/知识仍在后台补齐：有缓存直显时，正文与经验面板显示局部骨架 */
const bodyLoading = ref(true);
const removing = ref(false);
const extracting = ref(false);
const extracted = ref(false);
const extractError = ref("");
const savingExperiences = ref(false);
const candidates = ref<OrganizedExperience[]>([]);
const diary = ref<Diary | undefined>();
const autoCandidates = ref<DiaryCandidate[]>([]);
const busyCandidate = ref<number | null>(null);
let candidateTimer: number | null = null;

function clearCandidateTimer() {
  if (candidateTimer !== null) {
    window.clearTimeout(candidateTimer);
    candidateTimer = null;
  }
}

/**
 * 候选由后台异步生成，刚保存完可能还没出来。
 * 只在手写日记且还没有经验卡时补拉两次，老日记不会每次都多发请求。
 */
async function loadCandidates(id: string, retry = 2) {
  if (!id) return;
  try {
    const list = await listDiaryCandidates(id);
    if (list.length) {
      autoCandidates.value = list;
      return;
    }
  } catch {
    // 接口异常就不再重试，避免反复打扰
    return;
  }
  if (retry > 0) {
    clearCandidateTimer();
    candidateTimer = window.setTimeout(() => void loadCandidates(id, retry - 1), 4000);
  }
}

async function acceptCandidate(item: DiaryCandidate) {
  if (busyCandidate.value) return;
  busyCandidate.value = item.id;
  try {
    await acceptDiaryCandidate(item.id);
    autoCandidates.value = autoCandidates.value.filter((row) => row.id !== item.id);
    await library.refreshExperiences();
    diary.value = await library.fetchDiary(diaryId.value);
    ui.toast("已生成经验卡");
  } catch (error) {
    ui.toast(errorMessage(error, "采纳失败"), "error");
  } finally {
    busyCandidate.value = null;
  }
}

async function ignoreCandidate(item: DiaryCandidate) {
  if (busyCandidate.value) return;
  busyCandidate.value = item.id;
  try {
    await ignoreDiaryCandidate(item.id);
    autoCandidates.value = autoCandidates.value.filter((row) => row.id !== item.id);
  } catch (error) {
    ui.toast(errorMessage(error, "忽略失败"), "error");
  } finally {
    busyCandidate.value = null;
  }
}

onBeforeUnmount(clearCandidateTimer);

const diaryId = computed(() => String(route.params.id ?? ""));
const experiences = computed(() => {
  const linked = new Set(diary.value?.experienceIds ?? []);
  return library.experiences.filter((item) => item.diaryId === diaryId.value || linked.has(item.id));
});
/** 关联知识（间接）：本日记 + 关联日记的经验卡上挂载的知识；日记不再直接关联知识 */
const knowledges = computed(() => {
  const current = diary.value;
  if (!current) return [];
  const diaryIds = new Set<string>([current.id, ...(current.relatedDiaryIds ?? [])]);
  const ids = new Set<string>();
  for (const item of library.experiences) {
    if (!item.diaryId || !diaryIds.has(item.diaryId)) continue;
    for (const knowledgeId of item.knowledgeIds) ids.add(knowledgeId);
  }
  return library.knowledge.filter((item) => item.id && ids.has(item.id));
});

/** 勾选挂载的其它日记（diary—diary 有向关联）；列表未覆盖到的 id 静默跳过 */
const relatedDiaries = computed(() =>
  (diary.value?.relatedDiaryIds ?? [])
    .map((id) => library.diaries.find((item) => item.id === id))
    .filter((item): item is Diary => Boolean(item)),
);
const wikiLinks = computed(() => (diary.value ? extractWikiLinks(diary.value.content) : []));

watch(
  diaryId,
  async (id, _, onCleanup) => {
    let activeFollowUps = true;
    onCleanup(() => { activeFollowUps = false; });
    savedFollowUps.value = [];
    if (id) void listDiaryFollowUps({ diaryId: id }).then((items) => {
      if (activeFollowUps) savedFollowUps.value = items;
    }).catch(() => { /* 后续接口失败时仍显示原日记。 */ });
    candidates.value = [];
    extracted.value = false;
    extractError.value = "";
    autoCandidates.value = [];
    clearCandidateTimer();
    // 列表页已把标题/日期/来源/标签写入 store：先用缓存直显页面结构，
    // 只有完全无缓存（直接刷新 URL 进入）时才显示整页骨架屏。
    const cached = id ? library.diaries.find((row) => row.id === id) : undefined;
    diary.value = cached ? { ...cached } : undefined;
    loading.value = !diary.value;
    bodyLoading.value = true;
    // 日记本体与经验/知识并行拉取，完成后用完整数据（含正文）替换缓存摘要
    const [full] = await Promise.all([
      id ? library.fetchDiary(id) : Promise.resolve(undefined),
      library.refreshExperiences(),
      library.refreshKnowledge(),
    ]);
    if (full) diary.value = full;
    bodyLoading.value = false;
    loading.value = false;
    // 手写日记且还没有经验卡：候选可能还在后台生成，补拉两次
    if (diary.value?.origin === "manual" && !experiences.value.length) {
      void loadCandidates(id);
    }
  },
  { immediate: true },
);

async function removeDiary() {
  const target = diary.value;
  if (!target) return;
  removing.value = true;
  try {
    await library.deleteDiary(target.id);
    confirmDelete.value = false;
    ui.toast("日记已删除", "warn");
    router.push("/diaries");
  } catch (error) {
    ui.toast(errorMessage(error, "删除失败"), "error");
  } finally {
    removing.value = false;
  }
}

async function extract() {
  if (!diary.value || extracting.value) return;
  extracting.value = true;
  extractError.value = "";
  try {
    const result = await extractDiary(diary.value.id);
    candidates.value = (result.experiences ?? []).map((item) => ({
      ...item,
      keep: false,
      keepKnowledge: false,
    }));
    extracted.value = true;
    if (!candidates.value.length) {
      ui.toast("这篇没有可沉淀的经验");
    }
  } catch (error) {
    extractError.value = errorMessage(error, "提炼失败");
    ui.toast(extractError.value, "error");
  } finally {
    extracting.value = false;
  }
}

async function saveExperiences() {
  if (!diary.value || savingExperiences.value) return;
  const diaryId = diary.value.id;
  const selected = candidates.value.filter((item) => item.keep);
  if (!selected.length) return;
  savingExperiences.value = true;
  try {
    for (const item of selected) {
      const knowledge = item.keepKnowledge ? item.knowledge : null;
      await createExperience({
        diaryId,
        title: item.title,
        problem: item.problem,
        cause: item.cause,
        solution: item.solution,
        lesson: item.lesson,
        domain: item.domain,
        tags: item.tags ?? [],
        newKnowledge: knowledge
          ? [
              {
                title: knowledge.title,
                category: knowledge.category,
                domain: knowledge.domain,
                summary: knowledge.summary,
                content: knowledge.content ?? "",
                tags: knowledge.tags ?? [],
              },
            ]
          : [],
      });
    }
    await library.refreshExperiences();
    await library.refreshKnowledge();
    const refreshed = await library.fetchDiary(diaryId);
    if (refreshed) diary.value = refreshed;
    candidates.value = [];
    extracted.value = false;
    ui.toast("经验已保存");
  } catch (error) {
    ui.toast(errorMessage(error, "经验没有写上"), "error");
  } finally {
    savingExperiences.value = false;
  }
}

function searchTag(tag: string) {
  // 点标签 → 去日记列表按该标签筛选（列表页以 URL ?tags= 为筛选事实源）
  router.push({ name: "diaries", query: { tags: tag } });
}

function openWiki(title: string) {
  const hit = library.knowledgeByTitle(title);
  if (hit) router.push(`/knowledge/${hit.id}`);
  else ui.toast(`还没有「${title}」这条知识，去知识库新建一条吧`, "info");
}

function originLabel(origin: string) {
  if (origin === "interview") return "由采访生成";
  if (origin === "review") return "复盘汇总";
  return "手动记录";
}
</script>

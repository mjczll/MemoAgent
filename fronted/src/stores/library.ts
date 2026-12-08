import { defineStore } from "pinia";
import {
  createDiary as createDiaryApi,
  deleteDiary as deleteDiaryApi,
  getDiary,
  listDiaries,
  updateDiary as updateDiaryApi,
  type DiaryPage,
  type DiaryQuery,
} from "@/api/diary";
import {
  createExperience as createExperienceApi,
  getExperience,
  listExperiences,
  updateExperience as updateExperienceApi,
} from "@/api/experience";
import {
  createKnowledge as createKnowledgeApi,
  deleteKnowledge as deleteKnowledgeApi,
  getKnowledge,
  listKnowledge,
  updateKnowledge as updateKnowledgeApi,
} from "@/api/knowledge";
import { errorMessage } from "@/api/http";
import type { Diary, DiaryDraft, Experience, Knowledge } from "@/types";
import { todayISO, truncate } from "@/lib/format";

/** 前端内存里的三库快照，供图谱统计与筛选联动等本地计算使用 */
export interface LibraryData {
  diaries: Diary[];
  experiences: Experience[];
  knowledge: Knowledge[];
}

interface LibraryState {
  diaries: Diary[];
  experiences: Experience[];
  knowledge: Knowledge[];
  hydrated: boolean;
  diariesLoading: boolean;
  diariesError: string | null;
  experiencesError: string | null;
  knowledgeError: string | null;
  /**
   * 日记查询结果缓存，key = 序列化查询参数。
   * 日记页是唯一每次进入都要发查询请求的页面（筛选走服务端）；
   * 缓存让再次进入时先画上一次的结果（stale-while-revalidate），后台再刷新。
   * 数据变更后缓存过期由「每次进入都重新请求」自愈，不做主动失效。
   */
  diaryQueryCache: Record<string, DiaryPage<Diary>>;
}

function upsertById<T extends { id: string }>(list: T[], item: T): T[] {
  const index = list.findIndex((row) => row.id === item.id);
  if (index < 0) return [item, ...list];
  const next = list.slice();
  next[index] = item;
  return next;
}

/** 单页大小。全量拉取用，200 是列表页后端分页的合理上限 */
const PAGE_SIZE = 200;
/** 页数兜底：200 × 100 = 2 万条，够用且防止 total 异常时死循环 */
const MAX_PAGES = 100;

/** 查询缓存 key：键名排序后序列化，保证同一组条件总是同一个 key */
function diaryQueryKey(query: DiaryQuery): string {
  const keys = Object.keys(query).sort() as (keyof DiaryQuery)[];
  return JSON.stringify(keys.map((key) => [key, query[key]]));
}

/**
 * 按页拉全量。以前写死 size: 100，超过 100 条后列表和统计就停在 100 且没有任何提示。
 * 这里根据响应里的 total 继续翻页，直到拿满；接口异常直接抛给调用方。
 */
async function fetchAllPages<T>(
  fetchPage: (page: number) => Promise<{ records: T[]; total: number }>,
): Promise<T[]> {
  const out: T[] = [];
  for (let page = 1; page <= MAX_PAGES; page += 1) {
    const result = await fetchPage(page);
    out.push(...result.records);
    if (result.records.length === 0 || out.length >= result.total) break;
  }
  return out;
}

/** 知识资产库：日记 / 经验 / 知识均走后端 */
export const useLibraryStore = defineStore("library", {
  state: (): LibraryState => ({
    diaries: [],
    experiences: [],
    knowledge: [],
    hydrated: false,
    diariesLoading: false,
    diariesError: null,
    experiencesError: null,
    knowledgeError: null,
    diaryQueryCache: {},
  }),

  getters: {
    data(state): LibraryData {
      return { diaries: state.diaries, experiences: state.experiences, knowledge: state.knowledge };
    },
    diaryById: (state) => (id: string) => state.diaries.find((d) => d.id === id),
    experienceById: (state) => (id: string) => state.experiences.find((e) => e.id === id),
    knowledgeById: (state) => (id: string) => state.knowledge.find((k) => k.id === id),
    knowledgeByTitle: (state) => (title: string) =>
      state.knowledge.find((k) => k.title === title.trim()),
    byKind: (state) => (id: string) => {
      const diary = state.diaries.find((d) => d.id === id);
      if (diary) return { kind: "diary" as const, title: diary.title };
      const experience = state.experiences.find((e) => e.id === id);
      if (experience) return { kind: "experience" as const, title: experience.title };
      const knowledge = state.knowledge.find((k) => k.id === id);
      if (knowledge) return { kind: "knowledge" as const, title: knowledge.title };
      return undefined;
    },
    stats(state) {
      const mastered = state.knowledge.filter((k) => k.mastery === "已掌握").length;
      const domainCount = new Set([
        ...state.knowledge.map((k) => k.domain),
        ...state.experiences.map((e) => e.domain),
      ]).size;
      const interviewOrigin = state.diaries.filter((d) => d.origin === "interview").length;
      const reviewOrigin = state.diaries.filter((d) => d.origin === "review").length;
      return {
        diaries: state.diaries.length,
        experiences: state.experiences.length,
        knowledge: state.knowledge.length,
        mastered,
        masteryRate: state.knowledge.length
          ? Math.round((mastered / state.knowledge.length) * 100)
          : 0,
        domains: domainCount,
        interviewOrigin,
        reviewOrigin,
        linkCount: state.knowledge.reduce((sum, k) => sum + k.relatedIds.length, 0),
      };
    },
    domainCounts(state) {
      const map: Record<string, number> = {};
      state.knowledge.forEach((k) => {
        map[k.domain] = (map[k.domain] ?? 0) + 1;
      });
      state.experiences.forEach((e) => {
        map[e.domain] = (map[e.domain] ?? 0) + 1;
      });
      return map;
    },
    recentActivity(state) {
      const items = [
        ...state.diaries.map((d) => ({
          id: d.id,
          kind: "diary" as const,
          title: d.title,
          at: d.createdAt,
          date: d.date,
        })),
        ...state.experiences.map((e) => ({
          id: e.id,
          kind: "experience" as const,
          title: e.title,
          at: e.createdAt,
          date: e.createdAt.slice(0, 10),
        })),
        ...state.knowledge.map((k) => ({
          id: k.id,
          kind: "knowledge" as const,
          title: k.title,
          at: k.updatedAt,
          date: k.updatedAt.slice(0, 10),
        })),
      ];
      return items.sort((a, b) => (a.at < b.at ? 1 : -1)).slice(0, 8);
    },
    pendingKnowledge(state) {
      return state.knowledge.filter((k) => k.mastery !== "已掌握").slice(0, 5);
    },
  },

  actions: {
    async hydrate() {
      this.hydrated = true;
      await Promise.all([
        this.refreshDiaries(),
        this.refreshExperiences(),
        this.refreshKnowledge(),
      ]);
    },

    async refreshDiaries() {
      this.diariesLoading = true;
      try {
        this.diaries = await fetchAllPages((page) => listDiaries({ page, size: PAGE_SIZE, sort: "desc" }));
        this.diariesError = null;
        // 全量列表都变了，查询结果缓存必然过期（草稿保存、设置页「重新加载资产」都走这里）
        this.diaryQueryCache = {};
      } catch (error) {
        // 刷新失败时保留旧数据：清空会让列表页和统计瞬间归零，误导用户以为数据丢了
        this.diariesError = errorMessage(error, "日记列表加载失败");
      } finally {
        this.diariesLoading = false;
      }
    },

    async refreshExperiences() {
      try {
        this.experiences = await fetchAllPages((page) => listExperiences({ page, size: PAGE_SIZE }));
        this.experiencesError = null;
      } catch (error) {
        this.experiencesError = errorMessage(error, "经验列表加载失败");
      }
    },

    async refreshKnowledge() {
      try {
        this.knowledge = await fetchAllPages((page) => listKnowledge({ page, size: PAGE_SIZE }));
        this.knowledgeError = null;
      } catch (error) {
        this.knowledgeError = errorMessage(error, "知识列表加载失败");
      }
    },

    async queryDiaries(query: DiaryQuery): Promise<DiaryPage<Diary>> {
      const page = await listDiaries(query);
      this.diaryQueryCache[diaryQueryKey(query)] = page;
      return page;
    },

    /** 上一次相同查询条件的结果，没有则 undefined。日记页用它先画再刷新。 */
    cachedDiaryPage(query: DiaryQuery): DiaryPage<Diary> | undefined {
      return this.diaryQueryCache[diaryQueryKey(query)];
    },

    async fetchDiary(id: string): Promise<Diary | undefined> {
      try {
        const diary = await getDiary(id);
        this.diaries = upsertById(this.diaries, diary);
        return diary;
      } catch {
        return undefined;
      }
    },

    async fetchExperience(id: string): Promise<Experience | undefined> {
      try {
        const experience = await getExperience(id);
        this.experiences = upsertById(this.experiences, experience);
        return experience;
      } catch {
        return undefined;
      }
    },

    async fetchKnowledgeItem(id: string): Promise<Knowledge | undefined> {
      try {
        const knowledge = await getKnowledge(id);
        this.knowledge = upsertById(this.knowledge, knowledge);
        return knowledge;
      } catch {
        return undefined;
      }
    },

    /**
     * 重新加载资产（旧名 resetToSeed，「seed」是前端写死假数据时代的遗留称呼）。
     * 任一类资产失败就抛错，让调用方弹失败提示——以前失败会被吞掉照样报成功。
     */
    async resetToSeed() {
      await this.hydrate();
      const failed = [this.diariesError, this.experiencesError, this.knowledgeError].filter(Boolean);
      if (failed.length) {
        throw new Error(failed.join("；"));
      }
    },

    async saveDraft(
      draft: DiaryDraft,
    ): Promise<{ diaryId: string; experienceId: string; newKnowledgeIds: string[] }> {
      const diaryContent = [
        draft.content,
        "---",
        "## AI 结构化提炼",
        `**问题**：${draft.extraction.problem}`,
        `**原因**：${draft.extraction.cause}`,
        `**解决方案**：${draft.extraction.solution}`,
        `**经验**：${draft.extraction.lesson}`,
      ].join("\n\n");

      const diary = await createDiaryApi({
        title: draft.title,
        content: diaryContent,
        summary: draft.summary,
        date: draft.date,
        origin: "interview",
        tags: [...draft.tags],
      });

      const existingIds: string[] = [];
      const newKnowledge = draft.suggestedKnowledge.flatMap((suggestion) => {
        if (suggestion.existingId && this.knowledge.some((item) => item.id === suggestion.existingId)) {
          existingIds.push(suggestion.existingId);
          return [];
        }
        return [
          {
            title: suggestion.title,
            category: draft.tags[0] ?? "未分类",
            domain: draft.tags[0] ?? "项目开发",
            summary: truncate(draft.extraction.lesson, 60),
            content: [
              `## 问题\n\n${draft.extraction.problem}`,
              `## 原因\n\n${draft.extraction.cause}`,
              `## 解决方案\n\n${draft.extraction.solution}`,
              `## 经验\n\n${draft.extraction.lesson}`,
              `---\n\n由日记《${draft.title}》于 ${todayISO()} 沉淀，待补充完善。`,
            ].join("\n\n"),
            tags: [...draft.tags],
            relatedIds: draft.suggestedKnowledge
              .map((item) => item.existingId)
              .filter((id): id is string => Boolean(id)),
          },
        ];
      });

      const experience = await createExperienceApi({
        diaryId: diary.id,
        title: `${draft.title} —— 经验提炼`,
        problem: draft.extraction.problem,
        cause: draft.extraction.cause,
        solution: draft.extraction.solution,
        lesson: draft.extraction.lesson,
        domain: draft.tags[0] ?? "项目开发",
        tags: [...draft.tags],
        knowledgeIds: existingIds,
        newKnowledge,
      });

      this.diaries = upsertById(this.diaries, diary);
      this.experiences = upsertById(this.experiences, experience);
      await Promise.all([this.refreshKnowledge(), this.refreshDiaries()]);
      return {
        diaryId: diary.id,
        experienceId: experience.id,
        newKnowledgeIds: experience.knowledgeIds.filter((id) => !existingIds.includes(id)),
      };
    },

    /** patch 关联字段用 number[]（提交给后端的形态），与 Diary 上的 string[] 展示形态区分 */
    async updateDiary(
      id: string,
      patch: Omit<Partial<Diary>, "experienceIds" | "knowledgeIds" | "relatedDiaryIds"> & {
        title: string;
        content: string;
        experienceIds?: number[];
        knowledgeIds?: number[];
        relatedDiaryIds?: number[];
      },
    ) {
      const current = this.diaryById(id);
      const diary = await updateDiaryApi(id, {
        title: patch.title,
        content: patch.content,
        summary: patch.summary ?? current?.summary,
        date: patch.date ?? current?.date ?? todayISO(),
        origin: patch.origin ?? current?.origin,
        tags: patch.tags ?? current?.tags,
        // 全量替换语义：调用方不带时回落到既有关联，避免误删
        experienceIds: patch.experienceIds ?? current?.experienceIds?.map(Number),
        knowledgeIds: patch.knowledgeIds ?? current?.knowledgeIds?.map(Number),
        relatedDiaryIds: patch.relatedDiaryIds ?? current?.relatedDiaryIds?.map(Number),
      });
      this.diaries = upsertById(this.diaries, diary);
      // 标题/正文变了，按关键词缓存的查询结果里的旧文本已过期
      this.diaryQueryCache = {};
      return diary;
    },

    async updateKnowledge(id: string, patch: Partial<Knowledge>) {
      const current = this.knowledgeById(id);
      if (!current) return;
      const knowledge = await updateKnowledgeApi(id, {
        title: patch.title ?? current.title,
        content: patch.content ?? current.content,
        summary: patch.summary ?? current.summary,
        category: patch.category ?? current.category,
        domain: patch.domain ?? current.domain,
        mastery: patch.mastery ?? current.mastery,
        tags: patch.tags ?? current.tags,
        relatedIds: patch.relatedIds ?? current.relatedIds,
        sourceExperienceIds: patch.sourceExperienceIds ?? current.sourceExperienceIds,
      });
      this.knowledge = upsertById(this.knowledge, knowledge);
      return knowledge;
    },

    async updateExperience(id: string, patch: Partial<Experience>) {
      const current = this.experienceById(id);
      if (!current) return;
      const experience = await updateExperienceApi(id, {
        title: patch.title ?? current.title,
        problem: patch.problem ?? current.problem,
        cause: patch.cause ?? current.cause,
        solution: patch.solution ?? current.solution,
        lesson: patch.lesson ?? current.lesson,
        domain: patch.domain ?? current.domain,
        tags: patch.tags ?? current.tags,
        knowledgeIds: patch.knowledgeIds ?? current.knowledgeIds,
      });
      this.experiences = upsertById(this.experiences, experience);
      return experience;
    },

    async createDiary(
      input: Omit<Partial<Diary>, "experienceIds" | "knowledgeIds" | "relatedDiaryIds"> & {
        title: string;
        content: string;
        experienceIds?: number[];
        knowledgeIds?: number[];
        relatedDiaryIds?: number[];
      },
    ): Promise<string> {
      const diary = await createDiaryApi({
        title: input.title,
        content: input.content,
        summary: input.summary,
        date: input.date ?? todayISO(),
        origin: input.origin ?? "manual",
        tags: input.tags ?? [],
        experienceIds: input.experienceIds,
        knowledgeIds: input.knowledgeIds,
        relatedDiaryIds: input.relatedDiaryIds,
      });
      this.diaries = upsertById(this.diaries, diary);
      // 新日记不在任何已缓存的查询结果里，清掉让下次进页直接画到新数据
      this.diaryQueryCache = {};
      return diary.id;
    },

    async createKnowledge(input: Partial<Knowledge> & { title: string; content: string }): Promise<string> {
      const knowledge = await createKnowledgeApi({
        title: input.title,
        content: input.content,
        category: input.category ?? "未分类",
        domain: input.domain ?? "项目开发",
        tags: input.tags ?? [],
        summary: input.summary ?? truncate(input.content, 60),
        relatedIds: input.relatedIds ?? [],
        sourceExperienceIds: input.sourceExperienceIds ?? [],
        mastery: input.mastery ?? "待补充",
      });
      this.knowledge = upsertById(this.knowledge, knowledge);
      return knowledge.id;
    },

    async deleteDiary(id: string) {
      await deleteDiaryApi(id);
      this.diaries = this.diaries.filter((d) => d.id !== id);
      // 已删日记还躺在查询缓存里，清掉避免下次进页闪出幽灵条目
      this.diaryQueryCache = {};
      this.experiences = this.experiences.filter((e) => e.diaryId !== id);
      await Promise.all([this.refreshExperiences()]);
    },

    async deleteKnowledge(id: string) {
      await deleteKnowledgeApi(id);
      this.knowledge = this.knowledge
        .filter((item) => item.id !== id)
        .map((item) => ({
          ...item,
          relatedIds: item.relatedIds.filter((relatedId) => relatedId !== id),
        }));
      this.experiences = this.experiences.map((item) => ({
        ...item,
        knowledgeIds: item.knowledgeIds.filter((knowledgeId) => knowledgeId !== id),
      }));
      this.diaries = this.diaries.map((item) => {
        const knowledgeIds = (item.knowledgeIds ?? []).filter((knowledgeId) => knowledgeId !== id);
        return {
          ...item,
          knowledgeIds,
          knowledgeCount: knowledgeIds.length,
        };
      });
    },
  },
});

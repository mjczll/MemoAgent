import { request } from "./http";

export type HitKind = "diary" | "experience" | "knowledge";

export interface SearchHit {
  kind: HitKind;
  id: number;
  title: string;
  excerpt: string;
  /** 一句话概括（后端回填），相关记录预览优先用 */
  summary?: string;
  score: number;
}

export interface SearchResult {
  hits: SearchHit[];
  available: boolean;
  notice: string | null;
}

/**
 * 阶段 6：搜索页改走后端语义检索，不再用本地 mock 关键词匹配。
 * minScore 供召回类调用方放松阈值（搜索页默认 0.5，召回宁可多给由人筛选）。
 */
export function semanticSearch(
  q: string,
  kinds?: HitKind[],
  topK?: number,
  minScore?: number,
): Promise<SearchResult> {
  const params = new URLSearchParams({ q });
  if (kinds?.length) params.set("kinds", kinds.join(","));
  if (topK) params.set("topK", String(topK));
  if (minScore != null) params.set("minScore", String(minScore));
  return request<SearchResult>(`/api/search?${params.toString()}`);
}

/** 日记详情页的相似提醒。后端已排除该日记自身，阈值也比搜索页严格。 */
export function fetchSimilarDiary(id: string | number, topK = 5): Promise<SearchResult> {
  return request<SearchResult>(`/api/diaries/${id}/similar?topK=${topK}`);
}

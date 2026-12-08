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
  /** 关键词检索的命中来源（标题命中/标签命中/内容命中）；语义检索路径无此字段 */
  reason?: string;
}

export interface SearchResult {
  hits: SearchHit[];
  available: boolean;
  notice: string | null;
}

/**
 * 全局搜索页：后端关键词检索（字段 LIKE + 标签名 LIKE），跨日记/经验/知识三类资产。
 * 不走向量——「记不清原话」的模糊回忆由对话召回的语义链路负责。
 */
export function keywordSearch(q: string, topK = 30): Promise<SearchResult> {
  const params = new URLSearchParams({ q, topK: String(topK) });
  return request<SearchResult>(`/api/search/keyword?${params.toString()}`);
}

/**
 * 语义检索（pgvector）：日记编辑器的相关记录召回仍走这里。
 * minScore 供召回类调用方放松阈值（编辑器面板 0.4，召回宁可多给由人筛选）。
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

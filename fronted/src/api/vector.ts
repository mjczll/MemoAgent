import { request } from "./http";

/** 与后端 ReindexStatusVO 对齐。重建已异步化：POST 立即返回，进度看右上角待办通知 */
export interface ReindexStatus {
  /** idle / running / done / failed / unavailable */
  phase: string;
  scanned: number;
  total: number;
  indexed: number;
  failed: number;
  removed: number;
  message?: string;
  finishedAt?: string;
  accepted?: boolean;
}

/**
 * 提交重建语义索引：给全部资产重新计算向量。
 * 后端立即返回受理结果，真正重建在后台线程执行；进度实时显示在右上角待办铃铛，
 * 完成时前端会 toast。换过向量模型或重建过 pgvector 数据卷之后才需要跑。
 */
export function reindexVector(): Promise<ReindexStatus> {
  return request<ReindexStatus>("/api/vector/reindex", { method: "POST" });
}

/** 查询重建状态快照。设置页用它判断按钮是否可点（进行中时禁用）。 */
export function fetchReindexStatus(): Promise<ReindexStatus> {
  return request<ReindexStatus>("/api/vector/reindex/status");
}

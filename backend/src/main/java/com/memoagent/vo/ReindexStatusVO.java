package com.memoagent.vo;

import lombok.Data;

/** 重建语义索引的提交结果 / 进度快照（2026-12-03 起重建为异步任务）。 */
@Data
public class ReindexStatusVO {

    /** idle：空闲；running：进行中；done：上次完成；failed：上次失败；unavailable：向量库未启用 */
    private String phase;

    /** 已扫描处理的资产条数 */
    private long scanned;

    /** 资产总数（-1 表示尚未预计算完成） */
    private long total = -1;

    /** 成功写入或更新向量的条数 */
    private long indexed;

    /** 单条写入失败的条数（例如 embedding 调用失败） */
    private long failed;

    /** 清掉的、MySQL 里已不存在的残留向量条数 */
    private long removed;

    /** 失败原因或收尾提示 */
    private String message;

    /** 完成时间（yyyy-MM-dd HH:mm），仅 done / failed 有值 */
    private String finishedAt;

    /** 本次 POST 是否真的启动了重建（向量库不可用或已在进行中时为 false） */
    private boolean accepted;
}

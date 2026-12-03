package com.memoagent.service;

import org.springframework.stereotype.Component;

/**
 * 全量重建语义索引的进度状态。纯内存、单例，重建是低频运维动作且后端重启即中断，
 * 「状态丢失 = 任务不存在」语义自洽，不需要落库。
 * <p>
 * 所有字段 volatile，写侧只有重建线程（逐条更新），读侧是待办计算与状态查询接口，
 * 单字段读足够，不做加锁快照。
 */
@Component
public class ReindexState {

    public enum Phase { IDLE, RUNNING, DONE, FAILED }

    private volatile Phase phase = Phase.IDLE;

    /** 发起重建的用户，待办只对该用户显示（其他用户不感知这次运维动作） */
    private volatile long userId;

    /** 已扫描处理的资产条数（日记 + 经验 + 知识） */
    private volatile long scanned;

    /** 预计算出的资产总数，用于百分比；-1 表示还没算出来 */
    private volatile long total = -1;

    private volatile long indexed;

    private volatile long failed;

    /** 清掉的、MySQL 里已不存在的残留向量条数 */
    private volatile long removed;

    /** 失败原因或收尾提示（如残留清理不完整） */
    private volatile String message = "";

    /** 完成时间（ISO 字符串），DONE / FAILED 时有值，前端展示「完成于…」 */
    private volatile String finishedAt = "";

    public Phase getPhase() {
        return phase;
    }

    public void setPhase(Phase phase) {
        this.phase = phase;
    }

    public long getUserId() {
        return userId;
    }

    public void setUserId(long userId) {
        this.userId = userId;
    }

    public long getScanned() {
        return scanned;
    }

    public void setScanned(long scanned) {
        this.scanned = scanned;
    }

    public long getTotal() {
        return total;
    }

    public void setTotal(long total) {
        this.total = total;
    }

    public long getIndexed() {
        return indexed;
    }

    public void setIndexed(long indexed) {
        this.indexed = indexed;
    }

    public long getFailed() {
        return failed;
    }

    public void setFailed(long failed) {
        this.failed = failed;
    }

    public long getRemoved() {
        return removed;
    }

    public void setRemoved(long removed) {
        this.removed = removed;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public String getFinishedAt() {
        return finishedAt;
    }

    public void setFinishedAt(String finishedAt) {
        this.finishedAt = finishedAt;
    }

    /** 是否有属于该用户的重建正在跑（其他用户不感知） */
    public boolean isRunningFor(long userId) {
        return phase == Phase.RUNNING && this.userId == userId;
    }
}

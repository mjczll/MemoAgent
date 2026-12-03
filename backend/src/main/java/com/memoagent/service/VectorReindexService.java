package com.memoagent.service;

import com.memoagent.vo.ReindexStatusVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import com.memoagent.vector.PgVectorRepository;

/**
 * 存量资产补量的提交入口（2026-12-03 起异步化，见开发步骤文档 19）。
 * <p>
 * 原来同步执行、请求挂几分钟；现在 POST 立即返回，真正的工作由
 * {@link VectorReindexRunner} 在 reindexExecutor 里跑。这里只做三件事：
 * ① 可用性检查（向量库没启用就不开任务）；② 进行中守卫（拒绝重复提交）；
 * ③ 置位 {@link ReindexState} 后触发异步执行。
 * 进度读取走 {@link #status()}，待办铃铛的实时更新由 Runner 广播 todos-changed 驱动。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VectorReindexService {

    private final ReindexState state;
    private final VectorReindexRunner runner;
    private final ObjectProvider<PgVectorRepository> repositoryProvider;

    /**
     * 提交重建任务。返回值描述提交时刻的状态：
     * accepted=true 表示任务已受理（phase=running）；否则看 phase 与 message 判断原因。
     */
    public ReindexStatusVO start(long userId) {
        if (repositoryProvider.getIfAvailable() == null) {
            ReindexStatusVO status = snapshot(userId);
            status.setPhase("unavailable");
            status.setAccepted(false);
            status.setMessage("向量库未启用（memoagent.vector.enabled=false）或应用未连接 pgvector");
            return status;
        }
        if (state.isRunningFor(userId)) {
            ReindexStatusVO status = snapshot(userId);
            status.setAccepted(false);
            status.setMessage("重建已在进行中，请勿重复提交");
            return status;
        }

        state.setPhase(ReindexState.Phase.RUNNING);
        state.setUserId(userId);
        state.setScanned(0);
        state.setIndexed(0);
        state.setFailed(0);
        state.setRemoved(0);
        state.setTotal(-1);
        state.setMessage("");
        state.setFinishedAt("");
        // runner 是独立 Bean，走代理异步执行；userId 显式传入，异步线程没有请求上下文
        runner.run(userId);
        log.info("向量重建任务已受理：userId={}", userId);
        return snapshot(userId);
    }

    /** 当前进度快照。其他用户查不到这次重建（视为 idle）。 */
    public ReindexStatusVO status(long userId) {
        return snapshot(userId);
    }

    private ReindexStatusVO snapshot(long userId) {
        ReindexStatusVO status = new ReindexStatusVO();
        if (!state.isRunningFor(userId)
                && !(state.getUserId() == userId
                        && (state.getPhase() == ReindexState.Phase.DONE || state.getPhase() == ReindexState.Phase.FAILED))) {
            status.setPhase("idle");
            return status;
        }
        status.setPhase(state.getPhase().name().toLowerCase());
        status.setScanned(state.getScanned());
        status.setTotal(state.getTotal());
        status.setIndexed(state.getIndexed());
        status.setFailed(state.getFailed());
        status.setRemoved(state.getRemoved());
        status.setMessage(state.getMessage());
        status.setFinishedAt(state.getFinishedAt());
        status.setAccepted(true);
        return status;
    }
}

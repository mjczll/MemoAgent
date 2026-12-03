package com.memoagent.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.memoagent.entity.Diary;
import com.memoagent.entity.Experience;
import com.memoagent.entity.Knowledge;
import com.memoagent.mapper.DiaryMapper;
import com.memoagent.mapper.ExperienceMapper;
import com.memoagent.mapper.KnowledgeMapper;
import com.memoagent.vector.PgVectorRepository;
import com.memoagent.vector.VectorIndexService;
import com.memoagent.vector.VectorRef;
import com.memoagent.vector.VectorSourceTypes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 全量重建语义索引的异步执行体（2026-12-03 改造，见开发步骤文档 19）。
 * <p>
 * 原来 POST /api/vector/reindex 同步执行、请求一挂几分钟；现在拆成两半：
 * {@link VectorReindexService#start(long)} 在请求线程里做守卫与置位，
 * 这里在 reindexExecutor（单线程）里真正跑，逐条推进 {@link ReindexState}，
 * 每处理完一页广播一次 todos-changed，右上角待办铃铛就能实时显示进度。
 * <p>
 * 注意：异步线程里没有请求上下文，userId 必须由调用方传进来，不能用 CurrentUser。
 * 单条 embed 失败只计数、不中断整批（upsert 幂等，重跑一次即可补齐）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class VectorReindexRunner {

    private static final int PAGE_SIZE = 200;
    private static final DateTimeFormatter FINISHED_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final ReindexState state;
    private final TodoStreamService todoStreamService;
    private final ObjectProvider<PgVectorRepository> repositoryProvider;
    private final VectorIndexService vectorIndexService;
    private final DiaryMapper diaryMapper;
    private final ExperienceMapper experienceMapper;
    private final KnowledgeMapper knowledgeMapper;

    @Async("reindexExecutor")
    public void run(long userId) {
        try {
            execute(userId);
        } catch (RuntimeException exception) {
            log.warn("向量重建异常终止", exception);
            state.setPhase(ReindexState.Phase.FAILED);
            state.setMessage("重建异常终止：" + exception.getMessage());
            state.setFinishedAt(LocalDateTime.now().format(FINISHED_FORMAT));
            todoStreamService.notifyChanged();
        }
    }

    private void execute(long userId) {
        PgVectorRepository repository = repositoryProvider.getIfAvailable();
        // start() 已做过可用性检查，这里再取一次只是防御
        if (repository == null) {
            state.setPhase(ReindexState.Phase.FAILED);
            state.setMessage("向量库未启用（memoagent.vector.enabled=false）或应用未连接 pgvector");
            state.setFinishedAt(LocalDateTime.now().format(FINISHED_FORMAT));
            todoStreamService.notifyChanged();
            return;
        }

        // 先算总数，待办里的百分比才有分母
        state.setTotal(countDiaries(userId) + countExperiences(userId) + countKnowledges(userId));

        Set<VectorRef> existing = new HashSet<>();
        scanDiaries(userId, existing);
        scanExperiences(userId, existing);
        scanKnowledges(userId, existing);

        cleanResiduals(repository, userId, existing);

        state.setPhase(ReindexState.Phase.DONE);
        state.setMessage(buildDoneMessage());
        state.setFinishedAt(LocalDateTime.now().format(FINISHED_FORMAT));
        log.info("向量重建完成：扫描 {} 条，写入 {} 条，清理残留 {} 条，失败 {} 条",
                state.getScanned(), state.getIndexed(), state.getRemoved(), state.getFailed());
        todoStreamService.notifyChanged();
    }

    /** 预计算某类资产总数，给待办进度当分母 */
    private long countDiaries(long userId) {
        Long count = diaryMapper.selectCount(Wrappers.<Diary>lambdaQuery().eq(Diary::getUserId, userId));
        return count == null ? 0 : count;
    }

    private long countExperiences(long userId) {
        Long count = experienceMapper.selectCount(Wrappers.<Experience>lambdaQuery().eq(Experience::getUserId, userId));
        return count == null ? 0 : count;
    }

    private long countKnowledges(long userId) {
        Long count = knowledgeMapper.selectCount(Wrappers.<Knowledge>lambdaQuery().eq(Knowledge::getUserId, userId));
        return count == null ? 0 : count;
    }

    private void scanDiaries(long userId, Set<VectorRef> existing) {
        for (int page = 1; ; page += 1) {
            List<Diary> rows = diaryMapper.selectPage(new Page<>(page, PAGE_SIZE),
                    Wrappers.<Diary>lambdaQuery().eq(Diary::getUserId, userId)).getRecords();
            for (Diary row : rows) {
                bump(existing, VectorSourceTypes.DIARY, row.getId(), vectorIndexService.index(VectorSourceTypes.DIARY, row.getId()));
            }
            broadcastPage(rows.size());
            if (rows.size() < PAGE_SIZE) {
                return;
            }
        }
    }

    private void scanExperiences(long userId, Set<VectorRef> existing) {
        for (int page = 1; ; page += 1) {
            List<Experience> rows = experienceMapper.selectPage(new Page<>(page, PAGE_SIZE),
                    Wrappers.<Experience>lambdaQuery().eq(Experience::getUserId, userId)).getRecords();
            for (Experience row : rows) {
                bump(existing, VectorSourceTypes.EXPERIENCE, row.getId(),
                        vectorIndexService.index(VectorSourceTypes.EXPERIENCE, row.getId()));
            }
            broadcastPage(rows.size());
            if (rows.size() < PAGE_SIZE) {
                return;
            }
        }
    }

    private void scanKnowledges(long userId, Set<VectorRef> existing) {
        for (int page = 1; ; page += 1) {
            List<Knowledge> rows = knowledgeMapper.selectPage(new Page<>(page, PAGE_SIZE),
                    Wrappers.<Knowledge>lambdaQuery().eq(Knowledge::getUserId, userId)).getRecords();
            for (Knowledge row : rows) {
                bump(existing, VectorSourceTypes.KNOWLEDGE, row.getId(),
                        vectorIndexService.index(VectorSourceTypes.KNOWLEDGE, row.getId()));
            }
            broadcastPage(rows.size());
            if (rows.size() < PAGE_SIZE) {
                return;
            }
        }
    }

    private void bump(Set<VectorRef> existing, String sourceType, long sourceId, boolean success) {
        state.setScanned(state.getScanned() + 1);
        existing.add(new VectorRef(sourceType, sourceId));
        if (success) {
            state.setIndexed(state.getIndexed() + 1);
        } else {
            state.setFailed(state.getFailed() + 1);
        }
    }

    /** 每处理完一页广播一次待办变更，铃铛里的进度条以此驱动；30 秒签名比对是兜底。 */
    private void broadcastPage(int rowsInPage) {
        if (rowsInPage > 0) {
            todoStreamService.notifyChanged();
        }
    }

    private void cleanResiduals(PgVectorRepository repository, long userId, Set<VectorRef> existing) {
        try {
            for (VectorRef ref : repository.listRefs(userId)) {
                if (!existing.contains(ref) && vectorIndexService.remove(ref.sourceType(), ref.sourceId())) {
                    state.setRemoved(state.getRemoved() + 1);
                }
            }
        } catch (RuntimeException exception) {
            log.warn("清理残留向量失败", exception);
            state.setMessage("残留向量清理未完整执行：" + exception.getMessage());
        }
    }

    private String buildDoneMessage() {
        long failed = state.getFailed();
        if (failed > 0) {
            return "写入 " + state.getIndexed() + " 条 / 失败 " + failed + " 条（重跑一次即可补齐）";
        }
        return "已写入 " + state.getIndexed() + " 条向量";
    }
}

package com.memoagent.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.memoagent.common.CurrentUser;
import com.memoagent.entity.Conversation;
import com.memoagent.mapper.ConversationMapper;
import com.memoagent.service.ReindexState;
import com.memoagent.service.TodoService;
import com.memoagent.vo.TodoVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 待办通知：查询式动态计算——不落库、无定时任务。
 * 每次查询时判定条件是否满足，因此「错过设定时间」不存在：下一次查询（打开待办小窗、切换路由）即补上。
 * <p>
 * 2026-12-14：每周回顾（weekly-review）功能已按用户决定移除，待办只剩草稿待确认与语义索引重建。
 */
@Service
@RequiredArgsConstructor
public class TodoServiceImpl implements TodoService {

    private final ConversationMapper conversationMapper;
    private final ReindexState reindexState;

    @Override
    public List<TodoVO> getTodos() {
        Long userId = CurrentUser.id();
        List<TodoVO> todos = new ArrayList<>();

        Long draftCount = conversationMapper.selectCount(Wrappers.<Conversation>lambdaQuery()
                .eq(Conversation::getUserId, userId)
                .in(Conversation::getStatus, "active", "drafted")
                .isNotNull(Conversation::getDraftJson));
        if (draftCount != null && draftCount > 0) {
            TodoVO todo = new TodoVO();
            todo.setType("drafts");
            todo.setTitle(draftCount + " 份草稿待确认");
            todo.setDescription("AI 生成的草稿确认提交后才会保存为日记 / 经验");
            todo.setCount(draftCount);
            todos.add(todo);
        }

        TodoVO reindexTodo = reindexTodo(userId);
        if (reindexTodo != null) {
            todos.add(reindexTodo);
        }
        return todos;
    }

    /**
     * 重建语义索引的进度待办（2026-12-03 起重建异步化，见开发步骤文档 19）：
     * 运行中 → type=reindex，描述里带「已处理 x/y（p%）」，Runner 每页广播一次 todos-changed 刷新；
     * 失败 → type=reindex-failed，保留原因直到用户重跑或后端重启（成功不留条目，
     * 由前端在待办条目消失时 toast 一次「重建完成」）。
     */
    private TodoVO reindexTodo(Long userId) {
        if (reindexState.isRunningFor(userId)) {
            TodoVO todo = new TodoVO();
            todo.setType("reindex");
            todo.setTitle("正在重建向量索引");
            long scanned = reindexState.getScanned();
            long total = reindexState.getTotal();
            String desc = "已处理 " + scanned + (total > 0 ? " / " + total : "") + " 条";
            if (total > 0) {
                desc += "（" + Math.round(scanned * 100.0 / total) + "%）";
            }
            todo.setDescription(desc);
            todo.setCount(scanned);
            return todo;
        }
        if (reindexState.getPhase() == ReindexState.Phase.FAILED && reindexState.getUserId() == userId) {
            TodoVO todo = new TodoVO();
            todo.setType("reindex-failed");
            todo.setTitle("向量索引重建失败");
            todo.setDescription(reindexState.getMessage() + " · 完成于 " + reindexState.getFinishedAt());
            todo.setCount(reindexState.getScanned());
            return todo;
        }
        return null;
    }
}

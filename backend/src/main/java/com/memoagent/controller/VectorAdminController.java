package com.memoagent.controller;

import com.memoagent.common.CurrentUser;
import com.memoagent.common.Result;
import com.memoagent.service.VectorReindexService;
import com.memoagent.vo.ReindexStatusVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 向量索引的运维入口（2026-12-03 起异步化，见开发步骤文档 19）。
 * POST 立即返回受理结果，重建在后台线程执行，进度以「待办通知」里的
 * reindex 条目实时展示（todos-changed 广播驱动）；这里再提供一次性的
 * 状态查询给设置页判断按钮是否可用。
 */
@RestController
@RequestMapping("/api/vector")
@RequiredArgsConstructor
public class VectorAdminController {

    private final VectorReindexService vectorReindexService;

    /** POST /api/vector/reindex —— 提交重建任务，立即返回；重复提交或向量库未用时 accepted=false。 */
    @PostMapping("/reindex")
    public Result<ReindexStatusVO> reindex() {
        return Result.ok(vectorReindexService.start(CurrentUser.id()));
    }

    /** GET /api/vector/reindex/status —— 当前重建状态快照（idle / running / done / failed）。 */
    @GetMapping("/reindex/status")
    public Result<ReindexStatusVO> status() {
        return Result.ok(vectorReindexService.status(CurrentUser.id()));
    }
}

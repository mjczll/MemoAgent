package com.memoagent.controller;

import com.memoagent.common.Result;
import com.memoagent.conversation.CommitResult;
import com.memoagent.conversation.ConversationTitleService;
import com.memoagent.conversation.ConversationTitleStream;
import com.memoagent.conversation.RecallHit;
import com.memoagent.dto.ConversationChoiceRequest;
import com.memoagent.dto.ConversationCommitRequest;
import com.memoagent.dto.ConversationCreateRequest;
import com.memoagent.dto.ConversationMessageRequest;
import com.memoagent.service.ConversationService;
import com.memoagent.vo.ConversationDetailVO;
import com.memoagent.vo.ConversationListItemVO;
import com.memoagent.vo.ConversationMessagesVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

@RestController
@RequestMapping("/api/conversations")
@RequiredArgsConstructor
public class ConversationController {

    private final ConversationService conversationService;
    private final ConversationTitleStream conversationTitleStream;
    private final ConversationTitleService conversationTitleService;

    @PostMapping
    public Result<ConversationDetailVO> create(@RequestBody(required = false) ConversationCreateRequest request) {
        return Result.ok(conversationService.create(request));
    }

    /** 待办通知触发：生成本周回顾草稿（独立会话，status=drafted），由用户在草稿页确认提交。 */
    @PostMapping("/review/weekly")
    public Result<Long> generateWeeklyReview() {
        return Result.ok(conversationService.generateWeeklyReview());
    }

    @GetMapping
    public Result<List<ConversationListItemVO>> list() {
        return Result.ok(conversationService.list());
    }

    @GetMapping("/{id}")
    public Result<ConversationDetailVO> get(@PathVariable Long id,
                                            @RequestParam(defaultValue = "true") boolean includeMessages) {
        return Result.ok(conversationService.get(id, includeMessages));
    }

    /** 消息游标分页：首屏与向上翻历史共用，超长会话不再一次返回全部消息。 */
    @GetMapping("/{id}/messages")
    public Result<ConversationMessagesVO> messages(@PathVariable Long id,
                                                   @RequestParam(required = false) Long before,
                                                   @RequestParam(required = false) Integer size) {
        return Result.ok(conversationService.page(id, before, size));
    }

    /** 草稿页「相关记录」召回：语义检索要过一次 embedding，独立端点让详情首屏不被拖慢。 */
    @GetMapping("/{id}/related")
    public Result<List<RecallHit>> related(@PathVariable Long id) {
        return Result.ok(conversationService.related(id));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        conversationService.delete(id);
        return Result.ok(null);
    }

    /**
     * 标题推送：连上后等后端生成完标题再推 {@code title} 事件，然后断开。
     * 标题已经存在时立刻推一次并结束，前端不必区分「等」与「已有」。
     */
    @GetMapping("/{id}/title/stream")
    public SseEmitter titleStream(@PathVariable Long id) {
        return conversationTitleStream.subscribe(id);
    }

    /** 强制重新生成标题：用于修复历史上被旧上限截断的标题（原话仍在消息表里）。 */
    @PostMapping("/{id}/title/regenerate")
    public Result<Void> regenerateTitle(@PathVariable Long id) {
        conversationTitleService.regenerate(id);
        return Result.ok(null);
    }

    /** 重命名。只改标题，不刷新更新时间。 */
    @PutMapping("/{id}")
    public Result<ConversationListItemVO> rename(@PathVariable Long id,
                                                 @RequestParam String title) {
        return Result.ok(conversationService.rename(id, title));
    }

    /** 置顶 / 取消置顶。 */
    @PutMapping("/{id}/pinned")
    public Result<ConversationListItemVO> pin(@PathVariable Long id,
                                              @RequestParam boolean pinned) {
        return Result.ok(conversationService.pin(id, pinned));
    }

    @PostMapping("/{id}/messages")
    public Result<ConversationDetailVO> send(@PathVariable Long id, @Valid @RequestBody ConversationMessageRequest request) {
        return Result.ok(conversationService.send(id, request));
    }

    @PostMapping(value = "/{id}/messages/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable Long id, @Valid @RequestBody ConversationMessageRequest request) {
        return conversationService.stream(id, request.getText().trim());
    }

    /** 重新生成最后一条回复。会丢弃该回复，重跑同一轮。 */
    @PostMapping(value = "/{id}/regenerate", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter regenerate(@PathVariable Long id) {
        return conversationService.regenerate(id);
    }

    /** 改写某条用户消息并重发。该条之后的消息会被丢弃。 */
    @PostMapping(value = "/{id}/messages/{messageId}/edit-stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter editStream(@PathVariable Long id,
                                 @PathVariable Long messageId,
                                 @Valid @RequestBody ConversationMessageRequest request) {
        return conversationService.editStream(id, messageId, request.getText());
    }

    /** 用户主动停止进行中的一轮生成。没有进行中的轮时幂等成功。 */
    @PostMapping("/{id}/turns/stop")
    public Result<Void> stopTurn(@PathVariable Long id) {
        conversationService.stopTurn(id);
        return Result.ok(null);
    }

    /** 断线续播：凭 turnId 与已收 chunk 数从 Redis 缓冲补发剩余增量，结束时推 done。 */
    @GetMapping(value = "/{id}/turns/{turnId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter resumeTurn(@PathVariable Long id,
                                 @PathVariable String turnId,
                                 @RequestParam(name = "offset", defaultValue = "0") long offset) {
        return conversationService.resumeTurn(id, turnId, offset);
    }

    /** 对话分支：从某条历史消息分叉出新对话（该消息及之前的内容被复制，原对话不动）。 */
    @PostMapping("/{id}/messages/{messageId}/fork")
    public Result<ConversationDetailVO> fork(@PathVariable Long id, @PathVariable Long messageId) {
        return Result.ok(conversationService.fork(id, messageId));
    }

    @PostMapping("/{id}/messages/{messageId}/choice")
    public Result<ConversationDetailVO> choose(
            @PathVariable Long id,
            @PathVariable Long messageId,
            @Valid @RequestBody ConversationChoiceRequest request) {
        return Result.ok(conversationService.choose(id, messageId, request));
    }

    @PostMapping("/{id}/draft")
    public Result<ConversationDetailVO> draft(@PathVariable Long id) {
        return Result.ok(conversationService.draft(id));
    }

    /** 保存草稿修改：只写回草稿内容本身，不生成日记/知识，状态保持待确认 */
    @PutMapping("/{id}/draft")
    public Result<ConversationDetailVO> updateDraft(
            @PathVariable Long id,
            @RequestBody(required = false) ConversationCommitRequest request) {
        return Result.ok(conversationService.updateDraft(id, request));
    }

    /** 丢弃草稿：清空草稿内容、对话回到进行中；消息与对话本身保留 */
    @DeleteMapping("/{id}/draft")
    public Result<ConversationDetailVO> discardDraft(@PathVariable Long id) {
        return Result.ok(conversationService.discardDraft(id));
    }

    @PostMapping("/{id}/commit")
    public Result<CommitResult> commit(
            @PathVariable Long id,
            @RequestBody(required = false) ConversationCommitRequest request) {
        return Result.ok(conversationService.commit(id, request));
    }
}

package com.memoagent.service;

import com.memoagent.conversation.CommitResult;
import com.memoagent.conversation.RecallHit;
import com.memoagent.dto.ConversationChoiceRequest;
import com.memoagent.dto.ConversationCommitRequest;
import com.memoagent.dto.ConversationCreateRequest;
import com.memoagent.dto.ConversationMessageRequest;
import com.memoagent.vo.ConversationDetailVO;
import com.memoagent.vo.ConversationListItemVO;
import com.memoagent.vo.ConversationMessagesVO;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

public interface ConversationService {

    ConversationDetailVO create(ConversationCreateRequest request);

    List<ConversationListItemVO> list();

    /**
     * 会话详情。includeMessages=false 时不带消息列表——首屏配合 messages 分页接口
     * 只取最新一页，超长会话不再一次扛全部消息。
     */
    ConversationDetailVO get(Long id, boolean includeMessages);

    /**
     * 消息游标分页：before 传上一批最小的消息 id（不传 = 从最新开始），size 每批条数。
     * records 按 id 倒序返回（最新在前），前端自行反转展示。
     */
    ConversationMessagesVO page(Long id, Long before, Integer size);

    /**
     * 草稿「相关记录」召回（语义检索，需调一次 embedding）。独立于 get：
     * 召回耗时远高于普通 SQL，拆开后详情首屏不被拖慢，前端异步补齐面板。
     */
    List<RecallHit> related(Long id);

    void delete(Long id);

    /** 重命名对话标题，只改标题不动更新时间，避免它因为改名跳到列表顶部 */
    ConversationListItemVO rename(Long id, String title);

    ConversationListItemVO pin(Long id, boolean pinned);

    /**
     * 生成本周回顾（待办通知触发，非定时自动执行）：取本周记录清单 → 生成复盘草稿 →
     * 存为独立会话（status=drafted），用户在草稿页确认提交。
     *
     * @return 新建的回顾会话 id
     */
    Long generateWeeklyReview();

    ConversationDetailVO send(Long id, ConversationMessageRequest request);

    SseEmitter stream(Long id, String text);

    /** 重新生成最后一条回复：丢掉它之后的消息，用同一条用户消息再跑一轮 */
    SseEmitter regenerate(Long id);

    /** 改用户消息后重发：改写该条文本，丢弃它之后的消息，重新生成回复 */
    SseEmitter editStream(Long id, Long messageId, String text);

    /** 用户主动停止进行中的一轮生成：半截内容落库，轮次终结。没有进行中的轮时幂等成功。 */
    void stopTurn(Long id);

    /**
     * 断线续播：凭 turnId（首个 start 事件下发）与已收 chunk 数 offset，从 Redis 缓冲
     * 补发剩余增量，轮次结束后推 done（含数据库最终详情）。状态过期抛 404。
     */
    SseEmitter resumeTurn(Long id, String turnId, long offset);

    /**
     * 对话分支（fork）：从某条历史消息分叉出新对话。
     * 该消息及之前的所有消息复制进新对话（原对话不动），新对话为 active，可继续聊。
     * 与「修改后重发」互补：重发会丢弃后续内容，分支把它们留在原对话里。
     *
     * @return 新对话详情（含复制的消息）
     */
    ConversationDetailVO fork(Long id, Long messageId);

    /** 丢弃当前草稿：清空 draftJson、状态回到进行中，对话本身与消息保留 */
    ConversationDetailVO discardDraft(Long id);

    ConversationDetailVO choose(Long id, Long messageId, ConversationChoiceRequest request);

    ConversationDetailVO draft(Long id);

    /**
     * 保存草稿修改：把草稿页的手动编辑（标题/正文/标签/经验四件套/知识候选）写回 draft_json，
     * 不生成任何资产，状态保持待确认。载荷与 commit 相同（前端同一份表单数据两处复用）。
     */
    ConversationDetailVO updateDraft(Long id, ConversationCommitRequest request);

    CommitResult commit(Long id, ConversationCommitRequest request);
}

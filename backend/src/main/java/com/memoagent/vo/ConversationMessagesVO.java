package com.memoagent.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 会话消息的分页结果。records 按 id 倒序（最新在前）返回，前端自行反转成展示顺序；
 * 游标是消息 id，前端取下一批时传本批最小 id 作为 before。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ConversationMessagesVO {

    /** 本页消息，按 id 倒序（最新在前） */
    private List<ConversationMessageVO> records = new ArrayList<>();

    /** 是否还有更早的消息没取 */
    private boolean hasMore;
}

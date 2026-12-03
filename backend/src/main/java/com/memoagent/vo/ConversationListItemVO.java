package com.memoagent.vo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ConversationListItemVO {

    private Long id;

    private String title;

    private String status;

    /** 是否置顶 */
    private Boolean pinned;

    /** 分支对话的来源对话 id（null = 原生对话），列表用它显示「分支」标记 */
    private Long branchParentId;

    private LocalDateTime updatedAt;
}

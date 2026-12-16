package com.memoagent.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 消息事件片段（2026-12-16）：一条用户消息中的连续文本片段，归属某个事件或旁支。
 * start_offset / end_offset 是相对原始消息 text 的字符偏移（Java char 下标，含首不含尾），
 * 片段 text 必须与原始消息子串完全一致，禁止越界、重叠、跨消息与引用助手消息。
 */
@Data
@TableName("conversation_message_segment")
public class ConversationMessageSegment {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long conversationId;

    private Long messageId;

    /** 所属事件 id；旁支 / 待确认片段为 null */
    private Long eventId;

    /** MAIN_EVENT / SIDEBAR / NEW_EVENT / RESUME_EVENT / PENDING */
    private String role;

    private Integer startOffset;

    private Integer endOffset;

    /** 片段原文（= message.text.substring(startOffset, endOffset)） */
    private String text;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}

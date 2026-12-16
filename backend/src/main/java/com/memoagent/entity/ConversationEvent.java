package com.memoagent.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 事件实体（2026-12-16 事件边界重构）：一条对话里的每段独立经历是一个事件。
 * 事件 id 独立自增，不再绑定首条消息 id——同一条用户消息可以包含多个事件的片段。
 */
@Data
@TableName("conversation_event")
public class ConversationEvent {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long conversationId;

    private Long userId;

    /** 事件主题摘要（取自首段原文，截断 30 字），供系统备注与模型 RESUME 引用 */
    private String topic;

    /** 事件首次出现的用户消息 id */
    private Long sourceMessageId;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}

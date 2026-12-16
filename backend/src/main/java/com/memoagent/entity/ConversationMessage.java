package com.memoagent.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("conversation_message")
public class ConversationMessage {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long conversationId;

    private String role;

    private String kind;

    private String text;

    private String payloadJson;

    /** 事件边界：归属的事件 id（= 该事件首条用户消息的 message id）；旁支为 null */
    private Long eventId;

    /** 事件归属角色：MAIN_EVENT / SIDEBAR / NEW_EVENT / RESUME_EVENT（历史消息为 null） */
    private String eventRole;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}

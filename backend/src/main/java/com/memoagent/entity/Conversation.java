package com.memoagent.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("conversation")
public class Conversation {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private String title;

    private String status;

    /** 置顶后固定在列表最前面，不随更新时间下沉 */
    private Boolean pinned;

    private String draftJson;

    private String resultJson;

    private Long committedDiaryId;

    /** 对话分支：来源对话 id。null 表示原生对话（不是从别的对话分叉出来的） */
    private Long branchParentId;

    /** 对话分支：分叉点消息在「来源对话」中的 id，来源对话中该消息及之前的内容被复制进本对话 */
    private Long branchPointMessageId;

    /** 事件边界：当前主事件 id（= 该事件首条用户消息的 message id）；null = 尚未归属（历史对话） */
    private Long currentEventId;

    @TableLogic
    private Integer deleted;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}

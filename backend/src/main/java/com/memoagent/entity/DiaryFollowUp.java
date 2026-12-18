package com.memoagent.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("diary_follow_up")
public class DiaryFollowUp {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long diaryId;
    private Long conversationId;
    private Long messageId;
    private String content;
    private String status;
    private LocalDateTime createdAt;
}

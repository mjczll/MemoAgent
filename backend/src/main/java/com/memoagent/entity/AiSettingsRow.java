package com.memoagent.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 模型接入配置（阶段 8.2 扩展）：单用户一行，config 为 JSON（apiKey 字段 AES-GCM 加密）。 */
@Data
@TableName("ai_settings")
public class AiSettingsRow {

    @TableId(type = IdType.INPUT)
    private Long userId;

    private String config;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}

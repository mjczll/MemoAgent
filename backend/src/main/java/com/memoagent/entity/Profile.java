package com.memoagent.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 个人偏好（阶段 8.2）。单用户，user_id 即主键。 */
@Data
@TableName("profile")
public class Profile {

    @TableId(type = IdType.INPUT)
    private Long userId;

    private String displayName;

    private String signature;

    private Boolean autoExtract;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}

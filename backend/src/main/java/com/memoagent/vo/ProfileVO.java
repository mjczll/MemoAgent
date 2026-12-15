package com.memoagent.vo;

import lombok.Data;

/** 个人偏好，字段与前端 ProfileSettings 同构。 */
@Data
public class ProfileVO {

    private String displayName;

    private String signature;

    private Boolean autoExtract;

    private Boolean weeklyReview;
}

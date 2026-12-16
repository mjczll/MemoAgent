package com.memoagent.conversation;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 草稿正文事实声明（2026-12-16）：正文按叙述顺序拆成若干声明，每条声明必须配一段
 * 目标事件用户原话里的连续证据。后端逐条校验证据来源，未通过校验的声明不进入最终正文。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ContentClaim {

    /** 声明原文（保持叙述性语句；不能包含用户原话未支持的操作、数字、原因、结果） */
    private String text;

    /** 证据：目标事件某条用户原话 / 片段的连续子串 */
    private String evidence;
}

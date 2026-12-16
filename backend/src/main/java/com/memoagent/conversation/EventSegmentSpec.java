package com.memoagent.conversation;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 事件片段标注请求（模型通过 bindEvent.segments 或非流式 JSON 的 segments 字段提交）。
 * start / end 为原始用户消息 text 的字符偏移（含首不含尾），text 必须与原文对应子串完全一致。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class EventSegmentSpec {

    private Integer start;

    private Integer end;

    private String text;

    /** MAIN / NEW / RESUME / SIDEBAR（也接受 MAIN_EVENT / NEW_EVENT / RESUME_EVENT / SIDEBAR） */
    private String role;

    /** RESUME 时的目标事件 id；其余角色不需要 */
    private Long eventId;
}

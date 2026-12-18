package com.memoagent.conversation;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class DraftReply {

    private boolean incident;

    private boolean diaryOnly;

    private String title;

    private String domain;

    private List<String> tags = new ArrayList<>();

    private String summary;

    private String content;

    private String problem;

    private String cause;

    private String solution;

    private String lesson;

    /** 字段级证据（事实溯源）：必须是目标事件里用户原话的连续片段，由 DraftSanitizer 验证子串 */
    private String problemEvidence;
    private String causeEvidence;
    private String solutionEvidence;
    private String lessonEvidence;
    private String suggestedLesson;
    private String suggestedLessonEvidence;

    /** 原因确定性：CONFIRMED / SUSPECTED / UNCERTAIN / REJECTED；缺失按 UNCERTAIN 处理，非 CONFIRMED 时 cause 必须清空 */
    private String causeCertainty;

    /**
     * 正文事实声明（2026-12-16）：按正文叙述顺序给出 [{text, evidence}]。
     * 每条 evidence 必须来自目标事件用户原话片段；后端只保留通过来源校验的声明并据此生成最终正文，
     * 全部无效时正文回退为目标事件用户原话（不使用未经校验的模型正文）。
     */
    private List<ContentClaim> contentClaims = new ArrayList<>();

    /** 结果确定性：RESOLVED / REPORTED / UNCERTAIN / UNRESOLVED / UNKNOWN；保留用户表达的不确定程度 */
    private String resultStatus;

    /** 结果证据：目标事件用户原话中支撑 resultStatus 的连续片段 */
    private String resultEvidence;
}

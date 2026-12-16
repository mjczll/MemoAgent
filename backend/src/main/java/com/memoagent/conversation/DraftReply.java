package com.memoagent.conversation;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class DraftReply {

    private boolean incident;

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

    /** 原因确定性：CONFIRMED（默认）/ SUSPECTED / UNCERTAIN / REJECTED；非 CONFIRMED 时 cause 必须清空 */
    private String causeCertainty;
}

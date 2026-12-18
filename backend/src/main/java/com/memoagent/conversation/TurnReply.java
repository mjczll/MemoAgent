package com.memoagent.conversation;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class TurnReply {

    private String kind;

    private String text;

    /** 这次回复之后，是否可以请用户整理成记录（模型声明；后端校验证据后才生效） */
    private boolean ready;

    /** 模型结合上下文判断用户是否结束当前事件的采访。 */
    private Boolean interviewEnded;

    private Long followUpDiaryId;
    private String followUpEvidence;
    private Long revisionDiaryId;

    /** 事件归属标注（非流式 TURN JSON 与流式 bindEvent 对齐） */
    private String eventAction;

    private Long eventEventId;

    private List<EventSegmentSpec> segments = new ArrayList<>();

    /** 结构化准入声明（与 offerOrganize 参数对齐） */
    private String readyBasis;

    private Long readyTargetEventId;

    private String readyProblemEvidence;

    private String readySupportingEvidence;

    private String supplementTitle;

    private String supplementDomain;

    private String supplementCategory;

    private String supplementSummary;

    private String supplementContent;

    private List<Long> linkKnowledgeIds = new ArrayList<>();

    private List<Long> refDiaryIds = new ArrayList<>();

    private List<Long> refExperienceIds = new ArrayList<>();

    private List<Long> refKnowledgeIds = new ArrayList<>();
}

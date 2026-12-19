package com.memoagent.conversation;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class StoredDraft {
    private boolean manuallyEdited;
    private boolean updatedPreview;

    private boolean incident;

    /** 模型可选择只记日记，经验字段仍可用于事实溯源。 */
    private boolean diaryOnly;

    @com.fasterxml.jackson.annotation.JsonProperty(value = "experienceEligible", access = com.fasterxml.jackson.annotation.JsonProperty.Access.READ_ONLY)
    public boolean hasCompleteExperience() {
        return hasReusableLesson() && !diaryOnly;
    }

    public boolean hasReusableLesson() {
        return incident && !review && org.springframework.util.StringUtils.hasText(problem)
                && org.springframework.util.StringUtils.hasText(lesson);
    }

    /** 这份草稿是不是复盘汇总。复盘只落一篇日记（origin=review），不产经验、不产知识。 */
    private boolean review;

    /** 复盘覆盖的日期区间（供正文落款与日期回填），形如 2026-11-01 ~ 2026-11-30 */
    private String range;

    private String title;

    private String date;

    private String domain;

    private List<String> tags = new ArrayList<>();

    private String summary;

    private String content;

    private String problem;

    private String cause;

    private String solution;

    private String lesson;
    private String suggestedLesson;
    private String suggestedLessonEvidence;
    private boolean needsValidation;

    /** 字段级证据（通过后端验证才保留，对应字段被清空时证据也为空串） */
    private String problemEvidence;
    private String causeEvidence;
    private String solutionEvidence;
    private String lessonEvidence;

    /** 原因确定性：CONFIRMED / SUSPECTED / UNCERTAIN / REJECTED；cause 为空时非 CONFIRMED 状态仍保留 */
    private String causeCertainty;

    /** 正文事实声明（只保留证据校验通过的声明，按叙述顺序） */
    private List<ContentClaim> contentClaims = new ArrayList<>();

    /** 结果确定性：RESOLVED / REPORTED / UNCERTAIN / UNRESOLVED / UNKNOWN */
    private String resultStatus;

    /** 结果证据（通过来源校验才保留；未知时为空串） */
    private String resultEvidence;

    /** 目标事件 id（事件边界）：草稿素材来自该事件的用户原话；null = 历史对话（全量素材） */
    private Long eventId;

    /** 生成草稿时最后一条助手消息，供对话中的草稿预览定位。 */
    private Long previewAfterMessageId;

    /** 整理时判出的知识候选，用户在草稿页勾选后才写入知识库。 */
    private List<StoredKnowledgeCandidate> knowledgeCandidates = new ArrayList<>();
}

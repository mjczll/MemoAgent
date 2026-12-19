package com.memoagent.conversation;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class MessagePayload {

    /** accept / skip，仅模型补充使用 */
    private String choice;

    /** 这条助手回复结束后可以整理 */
    private boolean ready;

    /** 自然收尾时已主动提示整理，按事件最多提示一次。 */
    private boolean organizeSuggested;
    private boolean draftDeleted;
    private boolean draftUpdated;
    private Long organizeRequestMessageId;
    private String retrievalStatus;

    private DiaryFollowUp diaryFollowUp;
    private DiaryFollowUp diaryRevision;
    private Long sourceDiaryId;

    public record DiaryFollowUp(Long diaryId, String title, String evidence) {}

    /** 整理准入审计信息（2026-12-16）：ready 由后端校验后计算；失败原因用于调试与 Benchmark 断言 */
    private String readyBasis;

    private Long readyTargetEventId;

    private String readyFailureReason;

    private SupplementPayload supplement;

    private List<RefPayload> refs = new ArrayList<>();

    private List<LinkPayload> links = new ArrayList<>();

    /** 本轮 listAssets 的覆盖情况：命中多少条、清单里实际列出多少条。未调用过则为 null，前端据此决定是否显示小字。 */
    private Integer listingHits;

    private Integer listingListed;

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SupplementPayload {
        private String title;
        private String domain;
        private String category;
        private String summary;
        private String content;
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class RefPayload {
        private String type;
        private Long id;
        private String title;
        /** 回查 MySQL 得到的摘要，供引用抽屉展示；历史消息可能为空 */
        private String excerpt;

        /** 一句话概括，经验取结论，引用卡片优先展示它 */
        private String summary;
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class LinkPayload {
        private Long knowledgeId;
        private String title;
        /** accept / skip */
        private String choice;
    }
}

package com.memoagent.dto;

import lombok.Data;

import java.util.List;

@Data
public class ConversationCommitRequest {

    private String title;

    private String date;

    private String summary;

    private String content;

    private String domain;

    private List<String> tags;

    private String problem;

    private String cause;

    private String solution;

    private String lesson;

    private Boolean diaryOnly;
    private Boolean acceptSuggestedLesson;

    private List<Long> knowledgeIds;

    private List<Long> experienceIds;

    /** 用户在草稿页勾选的相关日记：只建 diary—diary 关联，不再挂载其经验卡。 */
    private List<Long> relatedDiaryIds;

    /** 用户在草稿页勾选的知识候选，未勾选的不回传。 */
    private List<KnowledgeDraftRequest> knowledgeDrafts;
}

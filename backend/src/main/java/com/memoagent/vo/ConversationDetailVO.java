package com.memoagent.vo;

import com.memoagent.conversation.RecallHit;
import com.memoagent.conversation.StoredDraft;
import com.memoagent.dto.KnowledgeDraftRequest;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class ConversationDetailVO {

    private Long id;

    private String title;

    private String status;

    private StoredDraft draft;

    private Long committedDiaryId;

    /** 分支信息：来源对话 id / 标题 / 分叉点消息 id（原生对话为 null） */
    private Long branchParentId;

    private String branchParentTitle;

    private Long branchPointMessageId;

    private LocalDateTime updatedAt;

    private List<ConversationMessageVO> messages = new ArrayList<>();

    private List<RecallHit> related = new ArrayList<>();

    /** 对话中 AI 提议的全部知识候选（草稿页「知识关联」区的提炼来源，确认环节在草稿页完成） */
    private List<KnowledgeDraftRequest> knowledgeDrafts = new ArrayList<>();
}

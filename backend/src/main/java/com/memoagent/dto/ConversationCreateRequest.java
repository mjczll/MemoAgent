package com.memoagent.dto;

import lombok.Data;

@Data
public class ConversationCreateRequest {

    private String opening;
    private Long sourceDiaryId;
}

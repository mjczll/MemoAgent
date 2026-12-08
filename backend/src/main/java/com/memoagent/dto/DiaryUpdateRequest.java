package com.memoagent.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;
import java.util.List;

@Data
public class DiaryUpdateRequest {

    @NotBlank(message = "标题不能为空")
    @Size(max = 200, message = "标题不能超过200字")
    private String title;

    @NotBlank(message = "正文不能为空")
    private String content;

    @Size(max = 500, message = "摘要不能超过500字")
    private String summary;

    @NotNull(message = "日期不能为空")
    private LocalDate date;

    private String origin;

    private List<String> tags;

    /**
     * 全量替换语义：列表内容即这篇日记最终的经验关联集合（传 null 表示不改动，传空数组表示清空）。
     * id 必须属于当前用户，越权的 id 会被静默过滤。
     */
    private List<Long> experienceIds;

    /** 全量替换语义，同 experienceIds。 */
    private List<Long> knowledgeIds;

    /** 全量替换语义，同 experienceIds；关联的其它日记（不能包含本篇）。 */
    private List<Long> relatedDiaryIds;
}

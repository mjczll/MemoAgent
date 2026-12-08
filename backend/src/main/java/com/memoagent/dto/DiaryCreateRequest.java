package com.memoagent.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;
import java.util.List;

@Data
public class DiaryCreateRequest {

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

    /** 要挂到这篇日记上的已有经验 id（必须属于当前用户）；create 时为初始关联。 */
    private List<Long> experienceIds;

    /** 要挂到这篇日记上的已有知识 id（必须属于当前用户）；create 时为初始关联。 */
    private List<Long> knowledgeIds;

    /** 要关联的其它日记 id（必须属于当前用户且不为本篇）；create 时为初始关联。 */
    private List<Long> relatedDiaryIds;
}

package com.memoagent.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 日记—日记关联（有向：diary_id 的详情页展示 related_diary_id）。 */
@Data
@TableName("diary_diary")
public class DiaryDiary {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long diaryId;

    private Long relatedDiaryId;
}

package com.memoagent.controller;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.memoagent.common.CurrentUser;
import com.memoagent.common.Result;
import com.memoagent.conversation.MessagePayload;
import com.memoagent.entity.DiaryFollowUp;
import com.memoagent.exception.BusinessException;
import com.memoagent.mapper.ConversationMapper;
import com.memoagent.mapper.ConversationMessageMapper;
import com.memoagent.mapper.DiaryFollowUpMapper;
import com.memoagent.mapper.DiaryMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

@RestController
@RequestMapping("/api/diary-follow-ups")
public class DiaryFollowUpController {
    private static final String DRAFT = "draft";
    private static final String SAVED = "saved";
    private static final String DISCARDED = "discarded";
    private final DiaryFollowUpMapper entries;
    private final DiaryMapper diaries;
    private final ConversationMapper conversations;
    private final ConversationMessageMapper messages;
    private final ObjectMapper json;

    public DiaryFollowUpController(DiaryFollowUpMapper entries, DiaryMapper diaries,
                                  ConversationMapper conversations, ConversationMessageMapper messages, ObjectMapper json) {
        this.entries = entries;
        this.diaries = diaries;
        this.conversations = conversations;
        this.messages = messages;
        this.json = json;
    }

    @GetMapping
    public Result<List<View>> list(@RequestParam(required = false) Long diaryId,
                                  @RequestParam(required = false) Long conversationId) {
        if (diaryId != null) requireDiary(diaryId);
        var query = Wrappers.<DiaryFollowUp>lambdaQuery().eq(DiaryFollowUp::getUserId, CurrentUser.id())
                .eq(diaryId != null, DiaryFollowUp::getDiaryId, diaryId)
                .eq(conversationId != null, DiaryFollowUp::getConversationId, conversationId)
                .eq(diaryId != null, DiaryFollowUp::getStatus, SAVED)
                .eq(diaryId == null && conversationId == null, DiaryFollowUp::getStatus, DRAFT)
                .orderByAsc(DiaryFollowUp::getId);
        return Result.ok(entries.selectList(query).stream().map(row -> {
            var diary = diaries.selectById(row.getDiaryId());
            return diary == null ? null : view(row, diary.getTitle());
        }).filter(Objects::nonNull).toList());
    }

    @PostMapping("/from-message/{messageId}")
    public Result<View> create(@PathVariable Long messageId) {
        var message = messages.selectById(messageId);
        var conversation = message == null ? null : conversations.selectById(message.getConversationId());
        if (conversation == null || !Objects.equals(conversation.getUserId(), CurrentUser.id())
                || !"assistant".equals(message.getRole()) || message.getPayloadJson() == null) {
            throw BusinessException.notFound("找不到补充建议");
        }
        MessagePayload.DiaryFollowUp proposal;
        try {
            proposal = json.readValue(message.getPayloadJson(), MessagePayload.class).getDiaryFollowUp();
        } catch (JsonProcessingException exception) {
            throw BusinessException.badRequest("补充建议无法读取");
        }
        if (proposal == null) throw BusinessException.badRequest("这条回复没有补充建议");
        String title = requireDiary(proposal.diaryId());
        DiaryFollowUp item = new DiaryFollowUp();
        item.setUserId(CurrentUser.id());
        item.setDiaryId(proposal.diaryId());
        item.setConversationId(conversation.getId());
        item.setMessageId(messageId);
        item.setContent(proposal.evidence());
        item.setStatus(DRAFT);
        item.setCreatedAt(LocalDateTime.now());
        try {
            entries.insert(item);
        } catch (DuplicateKeyException duplicate) {
            item = entries.selectOne(Wrappers.<DiaryFollowUp>lambdaQuery()
                    .eq(DiaryFollowUp::getUserId, CurrentUser.id()).eq(DiaryFollowUp::getMessageId, messageId));
            if (item == null) throw duplicate;
        }
        return Result.ok(view(item, title));
    }

    @PostMapping("/{id}/save")
    public Result<View> save(@PathVariable Long id, @Valid @RequestBody Edit edit) {
        DiaryFollowUp row = requireEntry(id);
        String title = requireDiary(row.getDiaryId());
        entries.update(null, Wrappers.<DiaryFollowUp>lambdaUpdate().eq(DiaryFollowUp::getId, id)
                .eq(DiaryFollowUp::getUserId, CurrentUser.id()).eq(DiaryFollowUp::getStatus, DRAFT)
                .set(DiaryFollowUp::getStatus, SAVED).set(DiaryFollowUp::getContent, edit.content().strip()));
        row = requireEntry(id);
        if (!SAVED.equals(row.getStatus())) throw BusinessException.badRequest("补充草稿已放弃");
        return Result.ok(view(row, title));
    }

    @DeleteMapping("/{id}")
    public Result<Boolean> discard(@PathVariable Long id) {
        requireEntry(id);
        return Result.ok(entries.update(null, Wrappers.<DiaryFollowUp>lambdaUpdate()
                .eq(DiaryFollowUp::getId, id).eq(DiaryFollowUp::getUserId, CurrentUser.id())
                .eq(DiaryFollowUp::getStatus, DRAFT).set(DiaryFollowUp::getStatus, DISCARDED)) > 0);
    }

    private DiaryFollowUp requireEntry(Long id) {
        DiaryFollowUp entry = entries.selectById(id);
        if (entry == null || !Objects.equals(entry.getUserId(), CurrentUser.id())) {
            throw BusinessException.notFound("找不到这条补充");
        }
        return entry;
    }

    private String requireDiary(Long id) {
        var diary = diaries.selectById(id);
        if (diary == null || !Objects.equals(diary.getUserId(), CurrentUser.id())) {
            throw BusinessException.notFound("找不到要补充的日记");
        }
        return diary.getTitle();
    }

    private View view(DiaryFollowUp row, String title) {
        return new View(row.getId(), row.getDiaryId(), title, row.getConversationId(), row.getMessageId(),
                row.getContent(), row.getStatus(), row.getCreatedAt());
    }

    public record Edit(@NotBlank @Size(max = 4000) String content) {}
    public record View(Long id, Long diaryId, String title, Long conversationId, Long messageId,
                       String content, String status, LocalDateTime createdAt) {}
}

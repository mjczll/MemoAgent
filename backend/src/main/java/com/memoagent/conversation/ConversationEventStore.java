package com.memoagent.conversation;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.memoagent.entity.ConversationEvent;
import com.memoagent.entity.ConversationMessageSegment;
import com.memoagent.mapper.ConversationEventMapper;
import com.memoagent.mapper.ConversationMessageSegmentMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 事件实体与消息片段的存取（2026-12-16 事件边界重构）。
 * 纯 DB 访问，不包含归属语义判定（语义在 EventAttribution / ConversationServiceImpl）。
 */
@Component
@RequiredArgsConstructor
public class ConversationEventStore {

    private final ConversationEventMapper eventMapper;
    private final ConversationMessageSegmentMapper segmentMapper;

    public List<ConversationEvent> events(Long conversationId) {
        if (conversationId == null) {
            return List.of();
        }
        return eventMapper.selectList(Wrappers.<ConversationEvent>lambdaQuery()
                .eq(ConversationEvent::getConversationId, conversationId)
                .orderByAsc(ConversationEvent::getId));
    }

    public List<ConversationMessageSegment> segments(Long conversationId) {
        if (conversationId == null) {
            return List.of();
        }
        return segmentMapper.selectList(Wrappers.<ConversationMessageSegment>lambdaQuery()
                .eq(ConversationMessageSegment::getConversationId, conversationId)
                .orderByAsc(ConversationMessageSegment::getMessageId)
                .orderByAsc(ConversationMessageSegment::getStartOffset));
    }

    public Set<Long> eventIds(Long conversationId) {
        Set<Long> ids = new LinkedHashSet<>();
        for (ConversationEvent event : events(conversationId)) {
            if (event.getId() != null) {
                ids.add(event.getId());
            }
        }
        return ids;
    }

    public Map<Long, String> topics(Long conversationId) {
        Map<Long, String> topics = new LinkedHashMap<>();
        for (ConversationEvent event : events(conversationId)) {
            if (event.getId() != null) {
                topics.put(event.getId(), event.getTopic() == null ? "" : event.getTopic());
            }
        }
        return topics;
    }

    /** 会话是否已有事件实体或片段记录（用于区分新逻辑与历史兼容路径）。 */
    public boolean hasAnyEventOrSegment(Long conversationId) {
        if (conversationId == null) {
            return false;
        }
        Long events = eventMapper.selectCount(Wrappers.<ConversationEvent>lambdaQuery()
                .eq(ConversationEvent::getConversationId, conversationId));
        if (events != null && events > 0) {
            return true;
        }
        Long segments = segmentMapper.selectCount(Wrappers.<ConversationMessageSegment>lambdaQuery()
                .eq(ConversationMessageSegment::getConversationId, conversationId));
        return segments != null && segments > 0;
    }

    public ConversationEvent createEvent(Long conversationId, Long userId, String topic, Long sourceMessageId) {
        ConversationEvent event = new ConversationEvent();
        event.setConversationId(conversationId);
        event.setUserId(userId);
        event.setTopic(topic == null ? "" : topic);
        event.setSourceMessageId(sourceMessageId);
        event.setCreatedAt(LocalDateTime.now());
        eventMapper.insert(event);
        return event;
    }

    public void saveSegments(List<ConversationMessageSegment> segments) {
        if (segments == null) {
            return;
        }
        for (ConversationMessageSegment segment : segments) {
            if (segment == null) {
                continue;
            }
            if (segment.getCreatedAt() == null) {
                segment.setCreatedAt(LocalDateTime.now());
            }
            segmentMapper.insert(segment);
        }
    }
}

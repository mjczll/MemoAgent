package com.memoagent.conversation;

import com.memoagent.entity.ConversationMessage;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 事件边界（Event Boundary，2026-12-15）。
 * <p>
 * 一段对话可能混着多条经历、临时旁支（概念/方法/未来计划咨询）、以及回到旧事件的句子——
 * 整理时不能把它们当成同一件事。本类把「消息属于哪个事件」变成后端可识别、可验证的归属：
 * <ul>
 *   <li>事件 id = 该事件首条用户消息的 message id（稳定、无需新表）；</li>
 *   <li>每条消息带 event_id + event_role（MAIN_EVENT / SIDEBAR / NEW_EVENT / RESUME_EVENT）；
 *       旁支 event_id 为 NULL，不进任何事件素材；</li>
 *   <li>模型负责语义理解（通过 bindEvent 工具标注），后端负责归属保存与范围验证；
 *       未标注时按本轮路由兜底（解释/回顾/复盘 = 旁支，采访/关联 = 当前主事件）。</li>
 * </ul>
 * 历史消息没有归属字段（NULL）时，素材取数退化为「全部用户原话」，保持向后兼容。
 */
public final class EventAttribution {

    public static final String ROLE_MAIN = "MAIN_EVENT";
    public static final String ROLE_SIDEBAR = "SIDEBAR";
    public static final String ROLE_NEW = "NEW_EVENT";
    public static final String ROLE_RESUME = "RESUME_EVENT";

    public static final String ACTION_MAIN = "MAIN";
    public static final String ACTION_SIDEBAR = "SIDEBAR";
    public static final String ACTION_NEW = "NEW";
    public static final String ACTION_RESUME = "RESUME";

    /** 归属结果：eventId 与 role；旁支的 eventId 为 null。 */
    public record Result(Long eventId, String role) {
        public boolean sidebar() {
            return ROLE_SIDEBAR.equals(role);
        }
    }

    private EventAttribution() {
    }

    /**
     * 归属判定：模型通过 bindEvent 的语义标注优先（RESUME 目标必须真实存在，否则回落），
     * 未标注时按本轮路由兜底。
     *
     * @param action          bindEvent 标注的动作（MAIN/SIDEBAR/NEW/RESUME），可为 null
     * @param targetEventId   RESUME 的目标事件 id，可为 null
     * @param turnKind        本轮消息类型（interview / recall / supplement / association / review）
     * @param currentEventId  会话当前主事件 id，可为 null
     * @param userMessageId   本轮用户消息 id（NEW / 首次开启事件时作为事件 id）
     * @param existingEventIds 会话里已存在的事件 id 集合（RESUME 合法性校验）
     */
    public static Result resolve(String action, Long targetEventId, String turnKind,
                                 Long currentEventId, Long userMessageId, Set<Long> existingEventIds) {
        String act = action == null ? "" : action.trim().toUpperCase(Locale.ROOT);
        switch (act) {
            case ACTION_NEW:
                return new Result(userMessageId, ROLE_NEW);
            case ACTION_RESUME:
                if (targetEventId != null && existingEventIds != null && existingEventIds.contains(targetEventId)) {
                    return new Result(targetEventId, ROLE_RESUME);
                }
                // 目标不存在：不信任模型的标注，回落到默认判定
                break;
            case ACTION_SIDEBAR:
                return new Result(null, ROLE_SIDEBAR);
            case ACTION_MAIN:
                return currentEventId != null
                        ? new Result(currentEventId, ROLE_MAIN)
                        : new Result(userMessageId, ROLE_NEW);
            default:
                break;
        }
        // 兜底：解释（模型补充）/回顾/复盘类消息不是经历叙述，视为旁支，不进入事件素材
        if (TurnSanitizer.SUPPLEMENT.equals(turnKind)
                || TurnSanitizer.RECALL.equals(turnKind)
                || TurnSanitizer.REVIEW.equals(turnKind)) {
            return new Result(null, ROLE_SIDEBAR);
        }
        return currentEventId != null
                ? new Result(currentEventId, ROLE_MAIN)
                : new Result(userMessageId, ROLE_NEW);
    }

    /**
     * 目标事件的用户原话（按消息顺序）。eventId 为 null（历史对话无归属）时退化为全部用户消息。
     */
    public static List<String> eventUserLines(List<ConversationMessage> messages, Long eventId) {
        List<String> lines = new ArrayList<>();
        if (messages == null) {
            return lines;
        }
        for (ConversationMessage message : messages) {
            if (!"user".equals(message.getRole()) || !StringUtils.hasText(message.getText())) {
                continue;
            }
            if (eventId != null && !eventId.equals(message.getEventId())) {
                continue;
            }
            lines.add(message.getText());
        }
        return lines;
    }

    /** 会话里已存在的事件 id 集合（按首次出现顺序）。 */
    public static Set<Long> existingEventIds(List<ConversationMessage> messages) {
        Set<Long> ids = new LinkedHashSet<>();
        if (messages == null) {
            return ids;
        }
        for (ConversationMessage message : messages) {
            if (message.getEventId() != null && !ROLE_SIDEBAR.equals(message.getEventRole())) {
                ids.add(message.getEventId());
            }
        }
        return ids;
    }

    /** 事件清单：eventId → 首条消息摘要（截断 30 字），供系统备注让模型「回到哪个事件」时引用编号。 */
    public static Map<Long, String> eventTopics(List<ConversationMessage> messages) {
        Map<Long, String> topics = new LinkedHashMap<>();
        if (messages == null) {
            return topics;
        }
        for (ConversationMessage message : messages) {
            if (message.getEventId() == null || ROLE_SIDEBAR.equals(message.getEventRole())) {
                continue;
            }
            if (!topics.containsKey(message.getEventId())) {
                String text = message.getText() == null ? "" : message.getText().strip().replaceAll("\\s+", " ");
                topics.put(message.getEventId(), text.length() > 30 ? text.substring(0, 30) + "…" : text);
            }
        }
        return topics;
    }
}

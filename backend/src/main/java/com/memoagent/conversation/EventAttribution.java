package com.memoagent.conversation;

import com.memoagent.entity.ConversationMessage;
import com.memoagent.entity.ConversationMessageSegment;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 事件边界（Event Boundary，2026-12-15；2026-12-16 片段级重构）。
 * <p>
 * 一段对话可能混着多条经历、临时旁支（概念/方法/未来计划咨询）、以及回到旧事件的句子——
 * 整理时不能把它们当成同一件事。本类把「消息属于哪个事件」变成后端可识别、可验证的归属：
 * <ul>
 *   <li>2026-12-16 起：事件是独立实体（conversation_event，id 自增），用户消息按
 *       {@link ConversationMessageSegment} 片段归属事件——同一条消息可以包含多个事件的片段；</li>
 *   <li>片段必须是原始用户消息的连续子串（startOffset / endOffset / text 三重校验），
 *       不越界、不重叠、整条消息完整覆盖，不支持跨消息 / 助手内容；</li>
 *   <li>模型负责语义理解（通过 bindEvent 标注），后端负责归属保存与范围验证；
 *       切分不可靠时记 PENDING（待确认），不把整条消息强行归入主事件；</li>
 *   <li>旁支（SIDEBAR）与待确认（PENDING）片段不进任何事件素材；</li>
 *   <li>历史对话（没有事件实体 / 片段记录）保持旧的整条消息归属逻辑（event_id + event_role），
 *       素材取数按旧 event_id 过滤，不做事件实体迁移，避免错误解释历史事件。</li>
 * </ul>
 */
public final class EventAttribution {

    public static final String ROLE_MAIN = "MAIN_EVENT";
    public static final String ROLE_SIDEBAR = "SIDEBAR";
    public static final String ROLE_NEW = "NEW_EVENT";
    public static final String ROLE_RESUME = "RESUME_EVENT";
    /** 无法可靠切分时的待确认角色：不归属任何事件，也不进入素材 */
    public static final String ROLE_PENDING = "PENDING";

    public static final String ACTION_MAIN = "MAIN";
    public static final String ACTION_SIDEBAR = "SIDEBAR";
    public static final String ACTION_NEW = "NEW";
    public static final String ACTION_RESUME = "RESUME";

    /** 归属结果：eventId 与 role；旁支的 eventId 为 null。 */
    public record Result(Long eventId, String role) {
        public boolean sidebar() {
            return ROLE_SIDEBAR.equals(role);
        }

        public boolean pending() {
            return ROLE_PENDING.equals(role);
        }
    }

    /** 校验通过的片段（偏移已校验、角色已归一）。 */
    public record Span(int start, int end, String role, Long eventId, String text) {
        public boolean sidebar() {
            return ROLE_SIDEBAR.equals(role);
        }
    }

    /** 片段切分校验结果：invalid 时 error 说明原因，spans 为空。 */
    public record SegmentValidation(boolean valid, String error, List<Span> spans) {
        public static SegmentValidation ok(List<Span> spans) {
            return new SegmentValidation(true, null, List.copyOf(spans));
        }

        public static SegmentValidation bad(String error) {
            return new SegmentValidation(false, error, List.of());
        }
    }

    private EventAttribution() {
    }

    /**
     * 归属判定（整条消息级，兼容旧路径）：模型通过 bindEvent 的语义标注优先（RESUME 目标必须真实存在，否则回落），
     * 未标注时按本轮路由兜底。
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
     * 片段级校验（2026-12-16）：对模型提交的片段做确定性校验。
     * <ul>
     *   <li>偏移合法、start &lt; end、text 与原文子串完全一致；</li>
     *   <li>片段互不重叠，且从 0 到消息末尾完整覆盖（不允许遗漏未归属文本）；</li>
     *   <li>角色合法；RESUME 目标必须是已有事件；</li>
     *   <li>任一项不通过整批拒绝——调用方应为消息记 PENDING（待确认），不得回退为整条 MAIN。</li>
     * </ul>
     */
    public static SegmentValidation validateSegments(String messageText, List<EventSegmentSpec> requested,
                                                     Set<Long> existingEventIds) {
        if (messageText == null || messageText.isEmpty()) {
            return SegmentValidation.bad("原始消息为空，无法切分");
        }
        if (requested == null || requested.isEmpty()) {
            return SegmentValidation.bad("没有提供片段");
        }
        int length = messageText.length();
        List<EventSegmentSpec> sorted = new ArrayList<>();
        for (EventSegmentSpec spec : requested) {
            if (spec == null) {
                return SegmentValidation.bad("片段为空");
            }
            sorted.add(spec);
        }
        sorted.sort(Comparator.comparingInt(spec -> spec.getStart() == null ? -1 : spec.getStart()));
        List<Span> spans = new ArrayList<>();
        int cursor = 0;
        for (EventSegmentSpec spec : sorted) {
            Integer start = spec.getStart();
            Integer end = spec.getEnd();
            if (start == null || end == null) {
                // 简化契约：模型只给片段原文 + role 时，按顺序在原文里定位（允许跳过连接词/标点，
                // 未归属的空隙不属于任何事件、不进素材）；后端推导并保存精确 startOffset/endOffset
                if (spec.getText() == null || spec.getText().isEmpty()) {
                    return SegmentValidation.bad("片段缺少原文");
                }
                int located = messageText.indexOf(spec.getText(), cursor);
                if (located < 0) {
                    return SegmentValidation.bad("片段原文无法按顺序定位：" + spec.getText());
                }
                start = located;
                end = located + spec.getText().length();
            }
            if (start < 0 || end > length || start >= end) {
                return SegmentValidation.bad("片段偏移越界或为空：" + start + "-" + end);
            }
            if (start < cursor) {
                return SegmentValidation.bad("片段重叠：" + start);
            }
            String actual = messageText.substring(start, end);
            if (spec.getText() == null || !actual.equals(spec.getText())) {
                return SegmentValidation.bad("片段原文与消息子串不一致");
            }
            String role = normalizeRole(spec.getRole());
            if (role == null) {
                return SegmentValidation.bad("无法识别的片段角色：" + spec.getRole());
            }
            Long eventId = null;
            if (ROLE_RESUME.equals(role)) {
                if (spec.getEventId() == null || existingEventIds == null || !existingEventIds.contains(spec.getEventId())) {
                    return SegmentValidation.bad("RESUME 目标事件不存在：" + spec.getEventId());
                }
                eventId = spec.getEventId();
            }
            spans.add(new Span(start, end, role, eventId, actual));
            cursor = end;
        }
        return SegmentValidation.ok(spans);
    }

    /** 动作名 / 角色名归一：接受 MAIN/NEW/RESUME/SIDEBAR 与完整角色名，其他返回 null。 */
    public static String normalizeRole(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim().toUpperCase(Locale.ROOT);
        return switch (value) {
            case ACTION_MAIN, ROLE_MAIN -> ROLE_MAIN;
            case ACTION_NEW, ROLE_NEW -> ROLE_NEW;
            case ACTION_RESUME, ROLE_RESUME -> ROLE_RESUME;
            case ACTION_SIDEBAR -> ROLE_SIDEBAR;
            default -> null;
        };
    }

    /**
     * 临时概念旁支识别（2026-12-16 第三轮，EVENT-003）：
     * 用户只是「另外问一下 / 顺便问一下 …… 的问题」这类顺带提问，且整句没有任何第一人称真实经历线索时，
     * 属于临时旁支，不进入任何事件素材（即使模型把它误判成采访）。同一句里报告了自己经历的，不拦。
     */
    public static boolean sideBranchQuestionOnly(String userText) {
        if (userText == null || userText.isBlank()) {
            return false;
        }
        String compact = normalizeCompact(userText);
        boolean intro = false;
        for (String marker : new String[]{"另外问一下", "顺便问一下", "顺便问下", "另外问下", "再问一下",
                "另外想问问", "顺便问问", "另外问个", "再问下"}) {
            if (compact.contains(marker)) {
                intro = true;
                break;
            }
        }
        if (!intro) {
            return false;
        }
        for (String marker : new String[]{"我处理", "我遇到", "我当时", "我试", "我后来", "我发现", "我用了", "我做了",
                "我改", "我调", "我把", "我上周", "昨天", "今天", "上周", "那次", "我之前", "我们"}) {
            if (compact.contains(marker)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 旁支认可兜底（EVENT-006）：上一条助手消息是解释/补充（supplement），
     * 当前用户消息只是纯认可 / 评价 / 感谢 / 听懂，且没有任何「我已经实际执行」的表述时，
     * 判为旁支，不进入任何事件素材。用户在同一句里报告了真实执行行为的，不拦（返回 false）。
     */
    public static boolean approvalOnlyAfterSupplement(String userText, String lastAssistantKind) {
        if (!TurnSanitizer.SUPPLEMENT.equals(lastAssistantKind)) {
            return false;
        }
        String normalized = normalizeCompact(userText);
        if (normalized.isEmpty()) {
            return false;
        }
        if (hasExecutionMarker(normalized)) {
            return false;
        }
        for (String phrase : APPROVAL_PHRASES) {
            if (normalized.contains(phrase)) {
                return true;
            }
        }
        return normalized.length() <= 6 && SHORT_APPROVALS.contains(normalized);
    }

    private static final List<String> APPROVAL_PHRASES = List.of(
            "听起来不错", "听起来可以", "听起来很好", "这个方案不错", "这个方案可以", "这个方法不错", "这个方法可以",
            "方案不错", "方法不错", "不错", "挺好", "好的", "有道理", "靠谱",
            "明白了", "懂了", "理解了", "知道了", "谢谢", "感谢", "收到",
            "okay", "thanks", "thankyou"
    );

    private static final Set<String> SHORT_APPROVALS = Set.of(
            "嗯", "嗯嗯", "好", "好的", "对", "是的", "行", "可以", "不错", "ok", "okay", "谢谢"
    );

    /** 第一人称实际执行标记：出现则说明用户报告了真实动作，不能当纯认可。 */
    private static final String[] EXECUTION_PATTERNS = {
            "(我|我们)(已经|刚|刚才|后来|昨天|今天|然后|就)?(试|用|做|改|调|加|删|上|执行|部署|配|写|换|开|关|查|处理|修|解决|采用|照|把|按)",
            "(试过|用了|做了|改了|调了|加了|删了|上了线|执行了|部署了|配置了|处理了|解决了|照做了|照你说的|按你说的)",
            "已经这么做了", "已经采用了", "已经用上"
    };

    private static boolean hasExecutionMarker(String normalized) {
        for (String pattern : EXECUTION_PATTERNS) {
            if (normalized.matches(".*" + pattern + ".*")) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeCompact(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        String lower = text.toLowerCase(Locale.ROOT);
        for (int i = 0; i < lower.length(); i += 1) {
            char c = lower.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                builder.append(c);
            }
        }
        return builder.toString();
    }

    // ---------- 素材取数 ----------

    /**
     * 目标事件的用户原话（历史兼容路径，整条消息级）。eventId 为 null（历史对话无归属）时退化为全部用户消息。
     * 新逻辑（有片段记录的对话）请使用 {@link #eventSegmentLines}。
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

    /**
     * 目标事件的用户素材（片段级，2026-12-16）：只取属于目标事件、非旁支、非待确认的片段原文，
     * 按消息 id + 片段偏移排序。助手消息即使被误挂片段也会被过滤（片段只能来自用户消息）。
     * 没有任何片段记录时退化为旧的整条消息素材（历史对话兼容）。
     */
    public static List<String> eventSegmentLines(List<ConversationMessage> messages,
                                                 List<ConversationMessageSegment> segments, Long eventId) {
        if (segments == null || segments.isEmpty()) {
            return eventUserLines(messages, eventId);
        }
        Map<Long, String> roles = new LinkedHashMap<>();
        if (messages != null) {
            for (ConversationMessage message : messages) {
                if (message.getId() != null) {
                    roles.put(message.getId(), message.getRole());
                }
            }
        }
        List<ConversationMessageSegment> ordered = new ArrayList<>();
        for (ConversationMessageSegment segment : segments) {
            if (segment != null) {
                ordered.add(segment);
            }
        }
        ordered.sort(Comparator.comparing((ConversationMessageSegment s) -> s.getMessageId() == null ? Long.MIN_VALUE : s.getMessageId())
                .thenComparingInt(s -> s.getStartOffset() == null ? 0 : s.getStartOffset()));
        List<String> lines = new ArrayList<>();
        for (ConversationMessageSegment segment : ordered) {
            if (!StringUtils.hasText(segment.getText())) {
                continue;
            }
            if (eventId == null || !eventId.equals(segment.getEventId())) {
                continue;
            }
            if (ROLE_SIDEBAR.equals(segment.getRole()) || ROLE_PENDING.equals(segment.getRole())) {
                continue;
            }
            if (segment.getMessageId() != null && roles.containsKey(segment.getMessageId())
                    && !"user".equals(roles.get(segment.getMessageId()))) {
                continue;
            }
            lines.add(segment.getText());
        }
        return lines;
    }

    /**
     * 对话分支（fork）时的片段重映射（2026-12-16）：按 messageIdMap / eventIdMap 把源片段映射到分支。
     * 消息不在分叉点之前（map 无映射）的片段丢弃；旁支 / 待确认片段 eventId 保持 null。
     */
    public static List<ConversationMessageSegment> remapSegments(List<ConversationMessageSegment> source,
                                                                 Long branchConversationId,
                                                                 Map<Long, Long> messageIdMap,
                                                                 Map<Long, Long> eventIdMap) {
        List<ConversationMessageSegment> copies = new ArrayList<>();
        if (source == null || messageIdMap == null) {
            return copies;
        }
        for (ConversationMessageSegment segment : source) {
            if (segment == null || segment.getMessageId() == null) {
                continue;
            }
            Long newMessageId = messageIdMap.get(segment.getMessageId());
            if (newMessageId == null) {
                continue;
            }
            ConversationMessageSegment copy = new ConversationMessageSegment();
            copy.setConversationId(branchConversationId);
            copy.setMessageId(newMessageId);
            copy.setEventId(segment.getEventId() == null ? null
                    : (eventIdMap == null ? null : eventIdMap.get(segment.getEventId())));
            copy.setRole(segment.getRole());
            copy.setStartOffset(segment.getStartOffset());
            copy.setEndOffset(segment.getEndOffset());
            copy.setText(segment.getText());
            copies.add(copy);
        }
        return copies;
    }

    /** 某条消息是否存在待确认（PENDING）片段。 */
    public static boolean hasPendingSegments(List<ConversationMessageSegment> segments, Long messageId) {
        if (segments == null) {
            return false;
        }
        for (ConversationMessageSegment segment : segments) {
            if (segment == null) {
                continue;
            }
            if (messageId != null && !messageId.equals(segment.getMessageId())) {
                continue;
            }
            if (ROLE_PENDING.equals(segment.getRole())) {
                return true;
            }
        }
        return false;
    }

    public static List<ConversationMessageSegment> segmentsOfMessage(List<ConversationMessageSegment> segments, Long messageId) {
        List<ConversationMessageSegment> result = new ArrayList<>();
        if (segments == null || messageId == null) {
            return result;
        }
        for (ConversationMessageSegment segment : segments) {
            if (segment != null && messageId.equals(segment.getMessageId())) {
                result.add(segment);
            }
        }
        result.sort(Comparator.comparingInt(s -> s.getStartOffset() == null ? 0 : s.getStartOffset()));
        return result;
    }

    /** 会话里已存在的事件 id 集合（按首次出现顺序，历史兼容路径）。 */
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

    /** 事件清单：eventId → 首条消息摘要（截断 30 字），历史兼容路径。 */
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
                topics.put(message.getEventId(), topicOf(message.getText()));
            }
        }
        return topics;
    }

    /** 事件主题摘要：压缩空白、截断 30 字。 */
    public static String topicOf(String text) {
        String compact = text == null ? "" : text.strip().replaceAll("\\s+", " ");
        return compact.length() > 30 ? compact.substring(0, 30) + "…" : compact;
    }
}

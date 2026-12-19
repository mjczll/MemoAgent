package com.memoagent.conversation;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * 整理准入（2026-12-16 重构）：
 * <ul>
 *   <li>删除「至少两条用户消息 / 满 80 字」的机械门槛——单条短消息只要语义条件满足（有具体问题 +
 *       明确原因/失败尝试/收获之一）即可整理；</li>
 *   <li>模型必须通过结构化 offerOrganize 提交准入声明（目标事件、basis、问题证据、支撑证据），
 *       后端校验目标事件存在、有有效用户素材、证据确实来自目标事件的用户原话片段；</li>
 *   <li>显式整理命令（帮我整理 / 就这些 / 保存这次回顾）可跳过完整度与模型声明，但仍必须通过
 *       目标事件存在性与素材来源校验：目标不明确或不存在时不放行，绝不静默整理另一个事件；</li>
 *   <li>流式与非流式共用本类同一套判定。</li>
 * </ul>
 */
public final class OrganizeReady {

    public static final String BASIS_CAUSE = "CAUSE";
    public static final String BASIS_SOLUTION = "SOLUTION";
    public static final String BASIS_LESSON = "LESSON";
    public static final String BASIS_EXPLICIT = "EXPLICIT";
    public static final String BASIS_CONTEXTUAL = "CONTEXTUAL";

    // 纯现象不能作为实际尝试。整段匹配，避免误拒含具体操作的失败尝试。
    private static final java.util.regex.Pattern SYMPTOM_ONLY = java.util.regex.Pattern.compile(
            "(?:(?:就是|只是|但是|不过)?(?:接口|请求|服务|问题|故障)?"
                    + "(?:出现|发生|还是|仍然|仍|一直|持续|反复|偶尔|频繁)*"
                    + "(?:超时|报错|失败|存在|未恢复|没有恢复|未解决|没有解决)(?:了)?)+");

    private static final java.util.regex.Pattern ATTEMPT_OUTCOME = java.util.regex.Pattern.compile(
            "仍然存在|仍旧存在|还在超时|还是超时|问题还在|问题还是存在|没效果|没有效果|没改善|未改善|没变化|没成功|未解决|失败了|恢复|解决了|成功了|生效|好转|缓解|变好|下降|回落|没有再|不再|无效"
                    + "|(?:明显|确实|比之前|比上次|反而).{0,8}(?:不少|很多|多了|少了|改善|好转)"
                    + "|(?:降|升|缩短|减少|增加|提升|提高)(?:低|高)?(?:了|到|至|为)?\\s*[0-9一二两三四五六七八九十百]+(?:\\.[0-9]+)?\\s*(?:毫秒|秒|分钟|小时|%|％|倍|ms)"
                    + "|不粘(?:锅)?了|没(?:有)?再粘锅|鱼皮完整"
                    + "|(?:答对|做对|错了|答错)(?:了)?\\s*[0-9一二两三四五六七八九十百]+\\s*(?:道|题)"
                    + "|did not help|still |recovered|worked");

    private static final Set<String> BASES = Set.of(BASIS_CAUSE, BASIS_SOLUTION, BASIS_LESSON, BASIS_EXPLICIT);

    /** 准入证据最小长度（归一化去空白标点后）：问题证据与支撑证据允许短但语义明确的事实（如「接口超时」） */
    static final int MIN_ADMISSION_EVIDENCE = 4;

    /** 结构化准入声明（来自流式 offerOrganize 工具或非流式 TURN JSON）。 */
    public record Admission(Long targetEventId, String basis, String problemEvidence, String supportingEvidence) {
    }

    /** 判定结果：ready=false 时 reason 说明失败原因（供 payload / Benchmark 断言）。 */
    public record Evaluation(boolean ready, String reason, Long targetEventId, String basis) {
        public static Evaluation pass(Long targetEventId, String basis) {
            return new Evaluation(true, "", targetEventId, basis);
        }

        public static Evaluation fail(String reason) {
            return new Evaluation(false, reason, null, "");
        }
    }

    private OrganizeReady() {
    }

    /** 模型判断整句是在委托重做，后端核对被引用的本轮请求和此前的事件素材。 */
    public static Evaluation contextual(String text, Admission admission, Long eventId, List<String> material) {
        if (admission == null || !BASIS_CONTEXTUAL.equals(admission.basis()) || eventId == null
                || declinesOrganize(text) || (admission.targetEventId() != null && !eventId.equals(admission.targetEventId()))) {
            return Evaluation.fail("缺少当前事件的重整指令");
        }
        String request = DraftSanitizer.normalizeEvidence(text);
        if (request.length() < MIN_ADMISSION_EVIDENCE
                || !request.equals(DraftSanitizer.normalizeEvidence(admission.supportingEvidence()))) {
            return Evaluation.fail("重整指令与用户原话不一致");
        }
        List<String> earlier = material.stream()
                .filter(line -> !request.contains(DraftSanitizer.normalizeEvidence(line))).toList();
        return DraftSanitizer.evidenceSupported(admission.problemEvidence(), earlier, MIN_ADMISSION_EVIDENCE)
                ? Evaluation.pass(eventId, BASIS_CONTEXTUAL) : Evaluation.fail("缺少原事件素材");
    }

    /**
     * 事件级准入判定。
     *
     * @param kind               本轮回复类型（interview / recall / supplement / review / association）
     * @param latestUserText     本轮用户原话（用于显式/否定指令与目标提及判断）
     * @param admission          模型的结构化准入声明；模型未调用 offerOrganize / 非流式 ready=false 时为 null
     * @param currentEventId     当前主事件 id（归属已先于本判定完成）
     * @param existingEventIds   会话里真实存在的事件 id 集合
     * @param eventTopics        事件 id → 主题摘要（用于校验显式命令里点名的目标是否对得上）
     * @param materialResolver   事件 id → 该事件的用户素材（已去除指令句；无素材返回空列表）
     */
    public static Evaluation evaluate(String kind, String latestUserText, Admission admission,
                                      Long currentEventId, Set<Long> existingEventIds,
                                      Map<Long, String> eventTopics,
                                      Function<Long, List<String>> materialResolver) {
        Set<Long> existing = existingEventIds == null ? Set.of() : existingEventIds;
        Map<Long, String> topics = eventTopics == null ? Map.of() : eventTopics;
        boolean explicitCommand = explicit(latestUserText);
        Long declaredTarget = admission == null ? null : admission.targetEventId();
        String hint = explicitTargetHint(latestUserText);

        // 1) 目标事件解析：声明了无效目标 → 直接拒绝；点名了具体事件 → 必须能匹配到真实事件
        Long target = resolveTarget(explicitCommand, hint, declaredTarget, currentEventId, existing, topics);
        if (target == null) {
            return Evaluation.fail("目标事件不存在或不明确");
        }
        // 2) 目标事件必须有有效用户素材（指令句不算素材）
        List<String> material = materialResolver == null ? List.of() : materialResolver.apply(target);
        if (material == null || material.isEmpty()) {
            return Evaluation.fail("目标事件没有可整理的用户素材");
        }

        // 3) 显式整理命令：跳过完整度与模型声明，但仍需目标事件与素材成立
        if (explicitCommand) {
            return Evaluation.pass(target, BASIS_EXPLICIT);
        }

        // 4) 非采访类回复不因模型声明触发整理（除非上面已经走显式命令）
        if (TurnSanitizer.SUPPLEMENT.equals(kind) || TurnSanitizer.RECALL.equals(kind)) {
            return Evaluation.fail("解释/回顾轮不触发整理");
        }
        if (admission == null) {
            return Evaluation.fail("模型没有声明整理准入");
        }
        String basis = admission.basis() == null ? "" : admission.basis().trim().toUpperCase(Locale.ROOT);
        if (!BASES.contains(basis)) {
            return Evaluation.fail("准入依据无效：" + admission.basis());
        }
        if (BASIS_EXPLICIT.equals(basis)) {
            return Evaluation.fail("EXPLICIT 依据需要用户明确整理指令");
        }
        String problemEvidence = admission.problemEvidence();
        String supportingEvidence = admission.supportingEvidence();
        if (problemEvidence != null && DraftSanitizer.normalizeEvidence(problemEvidence)
                .matches("(?:但是|不过|然而)?(?:这个|该)?问题(?:还是|仍然|依然)?(?:存在|没有解决|未解决)")) {
            return Evaluation.fail("问题证据没有说明具体问题");
        }
        if (problemEvidence == null || problemEvidence.isBlank()) {
            return Evaluation.fail("缺少问题证据");
        }
        if (supportingEvidence == null || supportingEvidence.isBlank()) {
            return Evaluation.fail("缺少支撑证据");
        }
        if (DraftSanitizer.normalizeEvidence(problemEvidence).equals(DraftSanitizer.normalizeEvidence(supportingEvidence))) {
            return Evaluation.fail("支撑证据不能与问题证据相同");
        }
        if (!DraftSanitizer.evidenceSupported(problemEvidence, material, MIN_ADMISSION_EVIDENCE)) {
            return Evaluation.fail("问题证据不属于目标事件用户原话");
        }
        if (!DraftSanitizer.evidenceSupported(supportingEvidence, material, MIN_ADMISSION_EVIDENCE)) {
            return Evaluation.fail("支撑证据不属于目标事件用户原话");
        }
        if (BASIS_SOLUTION.equals(basis) && DraftSanitizer.looksLikeFuturePlan(supportingEvidence, supportingEvidence)) {
            return Evaluation.fail("未来计划不属于实际尝试");
        }
        if (BASIS_SOLUTION.equals(basis)
                && SYMPTOM_ONLY.matcher(DraftSanitizer.normalizeEvidence(supportingEvidence)).matches()) {
            return Evaluation.fail("支撑证据仅描述现象，没有实际尝试");
        }
        if (BASIS_SOLUTION.equals(basis) && !hasAttemptOutcome(material)) {
            return Evaluation.fail("需要说明实际尝试后发生了什么");
        }
        return Evaluation.pass(target, basis);
    }

    public static boolean hasAttemptOutcome(List<String> material) {
        return material.stream().anyMatch(line -> ATTEMPT_OUTCOME.matcher(line).find()
                && !DraftSanitizer.looksLikeFuturePlan(line, line));
    }

    private static Long resolveTarget(boolean explicitCommand, String hint, Long declaredTarget,
                                      Long currentEventId, Set<Long> existing, Map<Long, String> topics) {
        if (declaredTarget != null) {
            // 模型显式声明了目标：必须真实存在；点名了具体事件时还要对得上主题
            if (!existing.contains(declaredTarget)) {
                return null;
            }
            if (hint != null && !topicMatches(topics.get(declaredTarget), hint)) {
                return null;
            }
            return declaredTarget;
        }
        if (hint != null) {
            // 用户点名了具体事件但模型没有给出目标：只有当前主事件主题对得上才放行（避免静默整理另一件事）
            if (currentEventId != null && existing.contains(currentEventId)
                    && topicMatches(topics.get(currentEventId), hint)) {
                return currentEventId;
            }
            return null;
        }
        if (currentEventId != null && existing.contains(currentEventId)) {
            return currentEventId;
        }
        return null;
    }

    private static boolean topicMatches(String topic, String hint) {
        if (topic == null || hint == null) {
            return false;
        }
        String compactTopic = topic.replaceAll("\\s+", "");
        String compactHint = hint.replaceAll("\\s+", "");
        return !compactHint.isEmpty() && compactTopic.contains(compactHint);
    }

    /**
     * 从显式命令里提取用户点名的目标关键词（如「帮我整理刚才的缓存问题」→「缓存」）。
     * 没有点名（「帮我整理」「就这些」「保存这次回顾」）返回 null。
     */
    static String explicitTargetHint(String text) {
        if (!explicit(text)) {
            return null;
        }
        String normalized = text.replaceAll("\\s+", "");
        int index = -1;
        for (String verb : new String[]{"整理", "保存", "记录"}) {
            int found = normalized.indexOf(verb);
            if (found >= 0 && (index < 0 || found < index)) {
                index = found + verb.length();
            }
        }
        if (index < 0 || index >= normalized.length()) {
            return null;
        }
        String tail = normalized.substring(index);
        // 去掉开头的语气/指示词
        String[] leading = {"一下", "刚才的", "刚才", "之前的", "之前", "前面的", "上面", "关于", "那个", "这个", "这份", "的", "这次", "这段", "那些", "这些"};
        boolean changed = true;
        while (changed) {
            changed = false;
            for (String prefix : leading) {
                if (tail.startsWith(prefix)) {
                    tail = tail.substring(prefix.length());
                    changed = true;
                }
            }
        }
        // 去掉尾部标点与虚词
        tail = tail.replaceAll("[。！？!?，,、；;：:]+$", "");
        String[] trailing = {"这次", "这件事", "那件事", "这个", "那个", "问题", "事件", "经历", "记录", "一下", "吧", "了", "啊", "好吗", "可以吗", "呢", "吗"};
        changed = true;
        while (changed && !tail.isEmpty()) {
            changed = false;
            for (String suffix : trailing) {
                if (tail.endsWith(suffix) && tail.length() > suffix.length()) {
                    tail = tail.substring(0, tail.length() - suffix.length());
                    changed = true;
                }
            }
        }
        if (tail.length() < 2) {
            return null;
        }
        // 泛称不是具体目标
        if (Set.of("回顾", "这些", "那些", "一下", "内容", "草稿", "成草稿", "东西", "它", "本次", "刚才", "成日记", "成").contains(tail)) {
            return null;
        }
        return tail;
    }

    private static final String[] EXPLICIT = {
            "就这些",
            "只记日记",
            "只写日记",
            "就这样吧",
            "帮我整理",
            "重新整理",
            "再整理一次",
            "整理一下",
            "可以整理",
            "整理成日记",
            "整理成记录",
            "帮我保存",
            "保存这次回顾",
            "存下来",
    };

    private static final String[] SPOKEN = {
            "整理成",
            "帮你整理",
            "要不要整理",
            "可以整理",
    };

    public static boolean spokenOffer(String assistantText) {
        return containsAny(assistantText, SPOKEN);
    }

    /** 否定整理指令：「先不用帮我整理」「别整理了」「这次先不整理」——不能仅因为命中短语就放行。 */
    private static final String NEGATED = "(先|暂时|暂|今天|这次|现在|还)?(先不用|先不|先别|不用|不要|不需要|不必|不|别)(要)?(?:再|重新)?(?:帮我|给我)?(?:再|重新)?(整理|保存|记录|写入|存下来|记一下|记日记|写日记)[了啦啊吧呢]*";

    public static boolean declinesOrganize(String text) {
        if (text == null || text.isBlank() || explicit(text)) return false;
        String normalized = text.replaceAll("\\s+", "");
        return !normalized.equals(normalized.replaceAll(NEGATED, ""));
    }

    static boolean explicit(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        String normalized = text.replaceAll("\\s+", "");
        // 先把否定的整理指令整段抹掉，剩下的文本里再找明确的整理短语
        String scrubbed = normalized.replaceAll(NEGATED, "");
        return containsAny(scrubbed, EXPLICIT);
    }

    private static boolean containsAny(String text, String[] phrases) {
        if (text == null || text.isBlank()) {
            return false;
        }
        String normalized = text.replaceAll("\\s+", "");
        for (String phrase : phrases) {
            if (normalized.contains(phrase)) {
                return true;
            }
        }
        return false;
    }
}

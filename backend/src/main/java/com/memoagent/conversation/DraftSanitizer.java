package com.memoagent.conversation;

import com.memoagent.common.Texts;

import java.text.Normalizer;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class DraftSanitizer {

    static final List<String> COMMANDS = List.of(
            "不帮我整理一下吗",
            "整理成日记",
            "先记一下",
            "只记日记",
            "只写日记",
            "整理成记录",
            "关联到这次",
            "先不关联",
            "写入知识库",
            "帮我整理",
            "帮我重新整理这份草稿",
            "帮我重新整理",
            "重新整理这份草稿",
            "重新整理成草稿",
            "重新整理",
            "再整理一次",
            "帮我保存",
            "保存这次回顾",
            "存下来",
            "整理一下",
            "就这样吧",
            "可以整理",
            "就这些",
            "两个都要",
            "先不写"
    ).stream().sorted(Comparator.comparingInt(String::length).reversed()).toList();

    private static final java.util.regex.Pattern OBSERVATION_SCOPE = java.util.regex.Pattern.compile(
            "(?:约|大概|大约)?[0-9零一二两三四五六七八九十百]+(?:[.．][0-9]+)?\\s*(?:公里|千米|小时|分钟|天|周|轮|次)(?:左右|内)?");

    private DraftSanitizer() {
    }

    public static List<String> storyLines(List<String> userLines) {
        if (userLines == null) {
            return List.of();
        }
        List<String> lines = new ArrayList<>();
        for (String line : userLines) {
            if (line == null || line.isBlank()) {
                continue;
            }
            String story = omitCommands(InterviewReplyPolicy.stripClosingRemark(line));
            if (!story.isBlank()) {
                lines.add(story);
            }
        }
        return lines;
    }

    /** 保留原正文，只修订仍可定位的原声明，并追加有本轮证据的新内容。 */
    public static void amend(StoredDraft previous, StoredDraft updated, List<String> additions) {
        String content = previous.getContent() == null ? "" : previous.getContent();
        List<ContentClaim> kept = new ArrayList<>(previous.getContentClaims());
        for (ContentClaim claim : updated.getContentClaims()) {
            if (evidenceSupported(claim.getEvidence(), additions, MIN_CLAIM_EVIDENCE)) {
                if (!normalizeEvidence(content).contains(normalizeEvidence(claim.getText()))) {
                    content = content.stripTrailing() + "\n\n" + claim.getText();
                    kept.add(claim);
                }
            } else if (claim.getText().contains("当时的猜测")) {
                for (int index = 0; index < kept.size(); index++) {
                    ContentClaim old = kept.get(index);
                    if (normalizeEvidence(old.getEvidence()).equals(normalizeEvidence(claim.getEvidence()))
                            && !old.getText().isBlank() && content.contains(old.getText())) {
                        content = content.replace(old.getText(), claim.getText());
                        kept.set(index, claim);
                        break;
                    }
                }
            }
        }
        for (String line : additions) {
            if (normalizeEvidence(content).contains(normalizeEvidence(line))
                    || updated.getContentClaims().stream().anyMatch(claim ->
                            evidenceSupported(claim.getEvidence(), List.of(line), MIN_CLAIM_EVIDENCE))) continue;
            content = content.stripTrailing() + "\n\n" + line;
        }
        updated.setContent(content.strip());
        updated.setContentClaims(kept);
        updated.setTitle(previous.getTitle());
        updated.setDate(previous.getDate());
        updated.setTags(previous.getTags());
        updated.setDomain(previous.getDomain());
        updated.setDiaryOnly(previous.isDiaryOnly());
        updated.setManuallyEdited(previous.isManuallyEdited());
        if (additions.isEmpty()) {
            updated.setSummary(previous.getSummary());
            updated.setProblem(previous.getProblem());
            updated.setCause(previous.getCause());
            updated.setSolution(previous.getSolution());
            updated.setLesson(previous.getLesson());
        }
    }

    public static boolean diaryOnlyRequested(String text) {
        return text != null && !OrganizeReady.declinesOrganize(text)
                && (text.contains("只记日记") || text.contains("只写日记") || text.contains("整理成日记"));
    }

    public static StoredDraft sanitize(DraftReply reply, List<String> userLines) {
        return sanitize(reply, userLines, false);
    }

    public static StoredDraft sanitize(DraftReply reply, List<String> userLines, boolean diaryOnlyRequested) {
        DraftReply source = reply == null ? new DraftReply() : reply;
        List<String> lines = storyLines(userLines);
        String joined = String.join("\n\n", lines);
        String reference = userLines == null ? "" : String.join("\n", userLines);
        StoredDraft draft = new StoredDraft();
        draft.setDiaryOnly(diaryOnlyRequested || source.isDiaryOnly());
        draft.setIncident((diaryOnlyRequested || source.isIncident()) && !lines.isEmpty());
        draft.setDate(LocalDate.now().toString());
        draft.setTitle(firstText(omitCommands(source.getTitle()), lines.isEmpty() ? "一次对话" : Texts.truncate(lines.get(0), 40)));
        draft.setDomain(groundedDomain(source.getDomain(), lines));
        draft.setTags(new ArrayList<>(cleanTags(source.getTags(), reference).stream()
                .filter(tag -> lines.stream().anyMatch(line -> line.toLowerCase(java.util.Locale.ROOT)
                        .contains(tag.toLowerCase(java.util.Locale.ROOT))))
                .toList()));
        draft.setSummary(firstText(omitCommands(source.getSummary()), Texts.truncate(joined, 60)));
        // 正文事实来源（2026-12-16）：正文不能无条件采用模型生成文本。模型按叙述顺序给出
        // contentClaims[{text, evidence}]，后端逐条校验 evidence 是否来自目标事件用户原话片段；
        // 只把通过校验的声明按顺序拼接成正文。全部声明无效（或模型没给声明）时，
        // 安全回退为目标事件用户原话，绝不使用未经校验的模型正文。
        // 注意：子串校验只能证明「证据有出处」，不能证明声明语义被原话蕴含——语义蕴含由 DRAFT 提示词约束。
        List<ContentClaim> claims = verifiedClaims(source.getContentClaims(), lines);
        if (!claims.isEmpty()) {
            for (String line : lines) {
                for (String clause : line.split("[。！；\\r\\n]")) {
                    String plan = clause.strip().replaceFirst("^(?:也是|对|嗯)[，,]\\s*", "");
                    if (isVerificationPlan(plan)
                            && claims.stream().noneMatch(claim -> evidenceSupported(plan, List.of(claim.getEvidence()), MIN_CLAIM_EVIDENCE))) {
                        claims.add(new ContentClaim(plan, plan));
                    }
                }
            }
        }

        // 四件套只取模型从用户原话里提炼的内容，缺失就是空串；不再按位置猜测字段。
        // 事实溯源：每个字段必须带字段级证据（evidence），证据是「目标事件某一条用户原话 / 片段」
        // 的连续片段（归一化后子串匹配，不跨消息、不跨事件、不来自助手）；验证不过的字段一律清空。
        // lines 只包含目标事件的用户素材——旁支/其他事件/AI 回复天然不在候选证据范围内。
        // 最小长度按字段分别定义（problem 允许 4 字的短事实，其余 6 字）。
        String[] problem = verified(source.getProblem(), source.getProblemEvidence(), lines, MIN_PROBLEM_EVIDENCE);
        String[] cause = verified(source.getCause(), source.getCauseEvidence(), lines, MIN_EVIDENCE_CHARS);
        String[] solution = verified(source.getSolution(), source.getSolutionEvidence(), lines, MIN_EVIDENCE_CHARS);
        // 未来计划不算实际解决尝试（确定性兜底，FACT-004）：solution/证据只有准备/打算/计划类表述且无已执行标记时清空
        if (!solution[0].isBlank() && (looksLikeFuturePlan(solution[0], solution[1])
                || isVerificationPlan(solution[0]) || isVerificationPlan(solution[1])
                || genericInvestigation(solution[0]))) {
            solution = new String[]{"", ""};
        }
        String[] lesson = verified(source.getLesson(), source.getLessonEvidence(), lines, MIN_EVIDENCE_CHARS);
        boolean planAsLesson = isVerificationPlan(lesson[0]) || isVerificationPlan(lesson[1]);
        if (planAsLesson || isEarlierHypothesis(lesson[1], lines)) lesson = new String[]{"", ""};
        // 用户明确总结的经验被模型漏抽时的确定性兜底（FACT-006）：原话是「以后遇到…应该/这类问题最好…」时，
        // 原样把该句作为 lesson + 证据（只引用用户自己的话，不补写任何内容）
        if (lesson[0].isBlank() && !planAsLesson) {
            ExplicitLesson explicit = explicitLesson(lines.stream()
                    .filter(line -> !isEarlierHypothesis(line, lines))
                    .toList());
            if (explicit != null && !isEarlierHypothesis(explicit.evidence(), lines)) {
                lesson = new String[]{omitCommands(explicit.lessonText()), explicit.evidence()};
            }
        }
        draft.setProblem(problem[0]);
        draft.setProblemEvidence(problem[1]);
        draft.setCause(cause[0]);
        draft.setCauseEvidence(cause[1]);
        draft.setSolution(solution[0]);
        draft.setSolutionEvidence(solution[1]);
        draft.setLesson(lesson[0]);
        draft.setLessonEvidence(lesson[1]);
        if (draft.isIncident() && !problem[0].isBlank() && lesson[0].isBlank()) {
            String[] suggestion = verified(source.getSuggestedLesson(), source.getSuggestedLessonEvidence(),
                    lines, MIN_PROBLEM_EVIDENCE);
            if (!(isVerificationPlan(suggestion[0]) || isVerificationPlan(suggestion[1])
                    || isEarlierHypothesis(suggestion[1], lines))) {
                draft.setSuggestedLesson(suggestion[0]);
                draft.setSuggestedLessonEvidence(suggestion[1]);
            }
        }

        // 结果确定性（2026-12-16）：保留用户表达的不确定程度，不让「好像恢复」被升级为「彻底解决」。
        // 非 UNKNOWN 状态必须带可溯源的结果证据，否则回退 UNKNOWN。
        String[] result = verifiedResult(source.getResultStatus(), source.getResultEvidence(), lines);
        draft.setResultStatus(result[0]);
        draft.setResultEvidence(result[1]);

        // 原因确定性：只有 CONFIRMED 的原因才能写入 cause；缺失 / 未知一律按 UNCERTAIN 收紧，
        // 不能默认「已确认」（2026-12-16）。SUSPECTED / UNCERTAIN / REJECTED 即使 cause 为空也保留状态
        //（用户只是怀疑 / 已排除同样是有价值的确定性信息，FACT-002）。
        boolean certProvided = source.getCauseCertainty() != null && !source.getCauseCertainty().isBlank();
        String certainty = normalizeCertainty(source.getCauseCertainty());
        boolean causeFieldBlank = source.getCause() == null || source.getCause().isBlank();
        boolean causeKept = !draft.getCause().isBlank();
        if (causeKept && (isEarlierHypothesis(draft.getCauseEvidence(), lines) || CONFIRMED.equals(certainty) && lines.stream().anyMatch(line ->
                line.matches(".*(?:我觉得|我怀疑|我猜|肯定就是|应该是).*")
                && evidenceSupported(draft.getCauseEvidence(), List.of(line), MIN_EVIDENCE_CHARS)))) {
            draft.setCause("");
            draft.setCauseEvidence("");
            certainty = "SUSPECTED";
            certProvided = true;
            causeKept = false;
        }
        if (!causeKept) {
            if (certProvided && !CONFIRMED.equals(certainty)) {
                draft.setCauseCertainty(certainty);
            } else if (causeFieldBlank) {
                // 模型漏填确定性时的语义兜底（FACT-002）：用户原话明确说「怀疑/不确定/已排除」时
                // 保留对应确定性状态；没有这些线索时留空（不默认 CONFIRMED）
                draft.setCauseCertainty(inferCertaintyFromLines(lines));
            } else {
                draft.setCauseCertainty("");
            }
        } else if (certProvided && ("SUSPECTED".equals(certainty) || "UNCERTAIN".equals(certainty))) {
            draft.setCause("可能原因（尚未验证）：" + draft.getCause());
            draft.setCauseCertainty(certainty);
            draft.setNeedsValidation(true);
        } else if (!CONFIRMED.equals(certainty)) {
            draft.setCause("");
            draft.setCauseEvidence("");
            draft.setCauseCertainty(certainty);
        } else {
            draft.setCauseCertainty(CONFIRMED);
        }

        if (!draft.getProblem().isBlank() && !draft.getSolution().isBlank() && !result[1].isBlank()) {
            for (String line : lines) {
                if (!evidenceSupported(solution[1], List.of(line), MIN_EVIDENCE_CHARS)
                        || !evidenceSupported(result[1], List.of(line), MIN_RESULT_EVIDENCE)) {
                    continue;
                }
                String observed = line.replaceFirst("[。！？.!?]+$", "");
                String boundary = "具体原因尚未确认。";
                String scopedObservation = scopedObservation(line, result[1]);
                if (!diaryOnlyRequested && draft.getLesson().isBlank()) {
                    draft.setIncident(true);
                    draft.setDiaryOnly(false);
                    String observation = java.util.Arrays.stream(line.split("[。！；\r\n]"))
                            .map(String::strip)
                            .filter(sentence -> evidenceSupported(result[1], List.of(sentence), MIN_RESULT_EVIDENCE))
                            .findFirst().orElse(observed);
                    if (!scopedObservation.isBlank()) observation = scopedObservation;
                    draft.setLesson(!CONFIRMED.equals(draft.getCauseCertainty())
                            ? observation + "。这次记录的是整套做法的结果，" + boundary : observation + "。");
                    draft.setLessonEvidence(line);
                    draft.setNeedsValidation(true);
                }
                if (!CONFIRMED.equals(draft.getCauseCertainty()) && !statesUncertainCause(draft.getSummary()) && lines.stream().anyMatch(
                        candidate -> isEarlierHypothesis(candidate, lines))) {
                    String problemText = problem[1].replaceFirst("[。！？.!?]+$", "");
                    draft.setTitle(Texts.truncate(problemText.split("[，,。；;]", 2)[0], 32) + "与调整结果");
                    draft.setSummary(problemText + "。" + observed + "。" + boundary);
                }
                if (!scopedObservation.isBlank()
                        && draft.getTitle().matches("(?s).*(?:不再出现|没有再出现|彻底解决|完全恢复|已经解决).*")
                        && !OBSERVATION_SCOPE.matcher(draft.getTitle()).find()) {
                    String problemText = problem[1].split("[，,。；;]", 2)[0];
                    draft.setTitle(Texts.truncate(problemText, 32) + "与处理后的观察");
                }
                break;
            }
        }
        for (int index = 0; index < claims.size(); index++) {
            ContentClaim claim = claims.get(index);
            if (!CONFIRMED.equals(draft.getCauseCertainty()) && isEarlierHypothesis(claim.getEvidence(), lines)) {
                String hypothesis = claim.getEvidence().strip().replaceFirst("[。！？.!?]+$", "");
                claims.set(index, new ContentClaim("我当时的猜测是：“" + hypothesis + "。”"
                        + (result[1].isBlank() ? "这个判断还需要验证。" : "这次只观察到了调整后的结果，还不能据此确定具体原因。"),
                        claim.getEvidence()));
            }
        }
        draft.setContentClaims(claims);
        draft.setContent(firstText(joinClaims(claims), joined));

        // 用户明确总结出的经验句本身构成一条可记录的经历：只要 lesson 校验通过（或命中明确经验句式兜底），
        // 即使模型把 incident 判成 false（只有经验句、没有事件经过），也保留草稿而不是清空
        if (!lesson[0].isBlank() && !draft.isIncident()) {
            draft.setIncident(true);
        }
        if (!draft.isIncident() && !inferCertaintyFromLines(lines).isBlank()) {
            draft.setIncident(true);
        }
        if (!draft.isIncident()) {
            draft.setContent("");
            draft.setContentClaims(new ArrayList<>());
            draft.setProblem("");
            draft.setCause("");
            draft.setSolution("");
            draft.setLesson("");
            draft.setProblemEvidence("");
            draft.setCauseEvidence("");
            draft.setSolutionEvidence("");
            draft.setLessonEvidence("");
            draft.setCauseCertainty("");
            draft.setResultStatus("");
            draft.setResultEvidence("");
        }
        return draft;
    }

    private static String scopedObservation(String line, String resultEvidence) {
        String[] clauses = line.split("[，,。；;！？\\r\\n]");
        for (int index = 0; index < clauses.length; index++) {
            String clause = clauses[index].strip();
            if (!OBSERVATION_SCOPE.matcher(clause).find()) continue;
            String candidate = clause;
            for (int following = index + 1; following < clauses.length && following <= index + 3; following++) {
                if (clauses[following].strip().matches("^(?:不过|但是|然而|我不知道|下次|后来).*")) break;
                candidate += "，" + clauses[following].strip();
            }
            if (evidenceSupported(resultEvidence, List.of(candidate), MIN_RESULT_EVIDENCE)) return candidate;
        }
        return "";
    }

    private static boolean isVerificationPlan(String text) {
        return text != null && text.strip().matches("(?s)(?:(?:也是|对|嗯)[，,]\\s*)?(?:我)?(?:下次|回头|改天|明天|之后|准备|打算|计划|接下来).{0,60}(?:试试|测试|验证|确认|对照|观察).+");
    }

    private static boolean isEarlierHypothesis(String evidence, List<String> lines) {
        boolean groundedInHypothesis = false;
        boolean previousWasHypothesis = false;
        for (String line : lines) {
            if (groundedInHypothesis && (isVerificationPlan(line)
                    || statesUncertainCause(line))) {
                return true;
            }
            boolean hypothesis = line.matches("(?s).*(?:我觉得|我怀疑|我猜|肯定就是|应该是).*");
            if ((hypothesis || previousWasHypothesis && isExplicitLessonSentence(line))
                    && evidenceSupported(evidence, List.of(line), MIN_CLAIM_EVIDENCE)) {
                groundedInHypothesis = true;
            }
            previousWasHypothesis = hypothesis;
        }
        return false;
    }

    private static boolean statesUncertainCause(String text) {
        return text != null && text.matches("(?s).*(?:还|尚|仍|目前|现在).{0,6}(?:不能确定|无法确定|不确定|没法确定|未确认).*");
    }

    private static String groundedDomain(String domain, List<String> lines) {
        String value = Texts.truncate(omitCommands(domain), 64);
        var technicalNames = java.util.regex.Pattern.compile("[A-Za-z][A-Za-z0-9.+#-]+").matcher(value);
        String evidence = normalizeEvidence(String.join(" ", lines));
        while (technicalNames.find()) {
            if (!evidence.contains(normalizeEvidence(technicalNames.group()))) return "";
        }
        return value;
    }
    /** 只有泛称“排查某问题”没有具体操作，不作为解决方案；具体检查日志/调整参数仍保留。 */
    static boolean genericInvestigation(String text) {
        return text != null && text.matches("(?:我)?(?:今天|下午|后来)?(?:排查|调查|处理)(?:了)?(?:接口超时|这个问题|该问题|问题)(?:问题)?[。！!]*");
    }

    /** 字段证据最少长度（归一化去空白标点后的字符数）：按字段分别定义，不再统一一个数字。 */
    static final int MIN_PROBLEM_EVIDENCE = 4;
    static final int MIN_EVIDENCE_CHARS = 6;
    static final int MIN_CLAIM_EVIDENCE = 4;
    static final int MIN_RESULT_EVIDENCE = 4;
    public static final String CONFIRMED = "CONFIRMED";

    /** 结果确定性合法取值 */
    public static final String RESULT_RESOLVED = "RESOLVED";
    public static final String RESULT_REPORTED = "REPORTED";
    public static final String RESULT_UNCERTAIN = "UNCERTAIN";
    public static final String RESULT_UNRESOLVED = "UNRESOLVED";
    public static final String RESULT_UNKNOWN = "UNKNOWN";

    /**
     * 字段级证据校验：字段非空时，证据必须真实存在于某一条目标事件用户素材中，
     * 且满足最小长度；验证通过返回 {清洗后的字段, 证据}，否则返回两段空串（字段清空，不尝试修复）。
     */
    static String[] verified(String field, String evidence, List<String> lines, int minChars) {
        String value = omitCommands(field);
        if (value.isBlank()) {
            return new String[]{"", ""};
        }
        String trimmedEvidence = evidence == null ? "" : evidence.strip();
        if (!evidenceSupported(trimmedEvidence, lines, minChars)) {
            return new String[]{"", ""};
        }
        return new String[]{value, trimmedEvidence};
    }

    /** 兼容旧签名：按默认最小长度 6 校验（cause / solution / lesson）。 */
    static String[] verified(String field, String evidence, List<String> lines) {
        return verified(field, evidence, lines, MIN_EVIDENCE_CHARS);
    }

    /** 证据是否被某一条用户素材完整支持（单条内子串，不跨消息 / 不跨片段拼接）。 */
    public static boolean evidenceSupported(String evidence, List<String> lines) {
        return evidenceSupported(evidence, lines, MIN_EVIDENCE_CHARS);
    }

    /** 指定最小归一化长度的证据校验（problem / claim / 准入证据允许 4 字的短事实）。 */
    public static boolean evidenceSupported(String evidence, List<String> lines, int minChars) {
        if (evidence == null || evidence.isBlank() || lines == null || lines.isEmpty()) {
            return false;
        }
        String needle = normalizeEvidence(evidence);
        if (needle.length() < minChars) {
            return false;
        }
        for (String line : lines) {
            if (line != null && normalizeEvidence(line).contains(needle)) {
                return true;
            }
        }
        return false;
    }

    /** 正文声明逐条校验：证据不通过来源校验的声明直接丢弃。 */
    static List<ContentClaim> verifiedClaims(List<ContentClaim> raw, List<String> lines) {
        List<ContentClaim> kept = new ArrayList<>();
        if (raw == null) {
            return kept;
        }
        for (ContentClaim claim : raw) {
            if (claim == null) {
                continue;
            }
            String text = omitCommands(claim.getText() == null ? "" : claim.getText().trim());
            if (text.isBlank()) {
                continue;
            }
            String evidence = claim.getEvidence() == null ? "" : claim.getEvidence().strip();
            if (!evidenceSupported(evidence, lines, MIN_CLAIM_EVIDENCE)) {
                continue;
            }
            kept.add(new ContentClaim(text, evidence));
        }
        return kept;
    }

    /** 按叙述顺序拼接通过校验的声明：保留声明自带的标点，缺标点处补句号，不做列表化。 */
    static String joinClaims(List<ContentClaim> claims) {
        if (claims == null || claims.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (ContentClaim claim : claims) {
            String text = claim.getText() == null ? "" : claim.getText().strip();
            if (text.isBlank()) {
                continue;
            }
            if (builder.length() > 0) {
                char last = builder.charAt(builder.length() - 1);
                if (last != '\n' && "。！？!?.；;，,：:".indexOf(last) < 0 && !text.startsWith("\n")) {
                    builder.append('。');
                }
            }
            builder.append(text);
        }
        return builder.toString();
    }

    /** 未来计划识别：含准备/打算/计划/想要，且没有任何「已执行/已完成」标记。 */
    static boolean looksLikeFuturePlan(String value, String evidence) {
        String text = (value == null ? "" : value) + "|" + (evidence == null ? "" : evidence);
        boolean plan = false;
        for (String marker : new String[]{"准备", "打算", "计划", "想要"}) {
            if (text.contains(marker)) {
                plan = true;
                break;
            }
        }
        if (!plan) {
            return false;
        }
        for (String marker : new String[]{"已经", "后来", "试过", "试了", "做了", "用了", "改了", "调了", "调大了", "加了", "删了",
                "上了线", "执行了", "部署了", "配置了", "处理了", "解决了", "恢复了", "改善了", "调整了", "但是", "结果"}) {
            if (text.contains(marker)) {
                return false;
            }
        }
        return true;
    }

    /** 明确经验总结句的兜底结果：lesson 可能是跨片段拼接的完整用户原句，evidence 为其中一条可独立溯源的片段。 */
    public record ExplicitLesson(String lessonText, String evidence) {
    }

    /** 从目标事件用户原话里找「明确的经验总结句」（只识别强句式，宁缺勿滥）。 */
    public static String explicitLessonLine(List<String> lines) {
        ExplicitLesson found = explicitLesson(lines);
        return found == null ? "" : found.lessonText();
    }

    /**
     * 明确经验总结句识别：先逐行判断；若模型把一句话切成多个片段（同一事件多个片段按顺序给出），
     * 再把片段拼接后判断，evidence 取含建议动词的那一片段（保证证据落在单条用户原话片段内）。
     */
    public static ExplicitLesson explicitLesson(List<String> lines) {
        if (lines == null || lines.isEmpty()) {
            return null;
        }
        for (String line : lines) {
            if (line != null && isExplicitLessonSentence(line.strip())) {
                return new ExplicitLesson(line.strip(), line.strip());
            }
        }
        // 跨片段还原同一句经验总结（片段按顺序拼接，不强求标点）
        StringBuilder joined = new StringBuilder();
        for (String line : lines) {
            if (line != null && !line.isBlank()) {
                joined.append(line.strip());
            }
        }
        String combined = joined.toString();
        if (combined.isBlank() || !isExplicitLessonSentence(combined)) {
            return null;
        }
        String evidence = "";
        for (String line : lines) {
            if (line != null && (line.contains("应该") || line.contains("最好") || line.contains("先") || line.contains("要")
                    || line.contains("不能") || line.contains("别") || line.contains("需要"))) {
                evidence = line.strip();
                break;
            }
        }
        if (evidence.isBlank()) {
            for (String line : lines) {
                if (line != null && !line.isBlank()) {
                    evidence = line.strip();
                    break;
                }
            }
        }
        return evidence.isBlank() ? null : new ExplicitLesson(combined, evidence);
    }

    private static boolean isExplicitLessonSentence(String line) {
        boolean future = line.contains("以后遇到") || line.contains("以后碰到") || line.contains("以后类似")
                || line.contains("下次遇到") || line.contains("下次再遇到") || line.contains("以后再遇到");
        boolean generic = line.contains("这类问题") || line.contains("类似问题") || line.contains("这类情况");
        boolean advice = line.contains("应该") || line.contains("最好") || line.contains("先") || line.contains("不能")
                || line.contains("要") || line.contains("别") || line.contains("需要");
        return (future && advice) || (generic && (line.contains("应该") || line.contains("最好") || line.contains("先")));
    }

    /**
     * 从目标事件用户原话推断「原因确定性」语义（仅用于模型漏填 causeCertainty 且 cause 为空时，
     * 不做正向推断、只识别用户明说的怀疑/排除表述；无相关词返回空串）。
     */
    static String inferCertaintyFromLines(List<String> lines) {
        if (lines == null || lines.isEmpty()) {
            return "";
        }
        String joined = String.join("\n", lines);
        for (String marker : new String[]{"排除了", "已经排除", "排除这种可能", "不是这个原因"}) {
            if (joined.contains(marker)) {
                return "REJECTED";
            }
        }
        for (String marker : new String[]{"怀疑", "猜测", "猜是", "可能", "也许", "大概", "没证据", "还没有证据", "不确定"}) {
            if (joined.contains(marker)) {
                return "SUSPECTED";
            }
        }
        return "";
    }

    /** 结果确定性归一 + 证据校验：非 UNKNOWN 需要可溯源的结果证据，否则回退 UNKNOWN。 */
    static String[] verifiedResult(String rawStatus, String rawEvidence, List<String> lines) {
        String status = rawStatus == null ? "" : rawStatus.trim().toUpperCase(Locale.ROOT);
        if (!List.of(RESULT_RESOLVED, RESULT_REPORTED, RESULT_UNCERTAIN, RESULT_UNRESOLVED).contains(status)) {
            return new String[]{RESULT_UNKNOWN, ""};
        }
        String evidence = rawEvidence == null ? "" : rawEvidence.strip();
        if (!evidenceSupported(evidence, lines, MIN_RESULT_EVIDENCE)) {
            return new String[]{RESULT_UNKNOWN, ""};
        }
        return new String[]{status, evidence};
    }

    /** 证据比对归一化：全角转半角，去掉空白与标点符号，保留文字与数字并转小写。 */
    static String normalizeEvidence(String text) {
        if (text == null) {
            return "";
        }
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFKC);
        StringBuilder kept = new StringBuilder(normalized.length());
        for (int i = 0; i < normalized.length(); i += 1) {
            char c = normalized.charAt(i);
            if (Character.isWhitespace(c)) {
                continue;
            }
            if (Character.isLetterOrDigit(c)) {
                kept.append(Character.toLowerCase(c));
            }
        }
        return kept.toString();
    }

    /**
     * 原因确定性归一（2026-12-16）：缺失 / 空白 / 未知值一律按 UNCERTAIN 收紧，不再默认 CONFIRMED。
     * 仅 CONFIRMED 允许保留 cause；历史已入库草稿不经过本方法，不受影响。
     */
    private static String normalizeCertainty(String raw) {
        if (raw == null || raw.isBlank()) {
            return "UNCERTAIN";
        }
        String value = raw.trim().toUpperCase(Locale.ROOT);
        return switch (value) {
            case CONFIRMED -> CONFIRMED;
            case "SUSPECTED", "UNCERTAIN", "REJECTED" -> value;
            default -> "UNCERTAIN";
        };
    }

    /**
     * 复盘草稿：素材是助手写好的复盘正文，落成 origin=review 的回顾日记。
     * 复盘是 AI 写的报告，不产经验卡：四件套恒为空串，commit 时走 review 分支只落日记。
     * 不产知识候选——复盘是二次概括，不能直接进知识库。
     */
    public static StoredDraft sanitizeReview(DraftReply reply, String reviewText) {
        DraftReply source = reply == null ? new DraftReply() : reply;
        String fallback = reviewText == null ? "" : reviewText;
        StoredDraft draft = new StoredDraft();
        // 草稿页按 incident 显示「经验四件套 + 相关记录」面板；commit 时 review 分支优先，不会误走采访提交
        draft.setReview(true);
        draft.setIncident(true);
        draft.setDate(LocalDate.now().toString());
        draft.setTitle(firstText(omitCommands(source.getTitle()), Texts.truncate(fallback, 24)));
        draft.setDomain(Texts.truncate(omitCommands(source.getDomain()), 64));
        draft.setTags(cleanTags(source.getTags(), ""));
        if (!draft.getTags().contains("复盘")) {
            draft.getTags().add("复盘");
        }
        draft.setSummary(firstText(omitCommands(source.getSummary()), Texts.truncate(fallback, 60)));
        draft.setContent(firstText(omitCommands(source.getContent()), fallback));
        draft.setProblem(omitCommands(source.getProblem()));
        draft.setCause(omitCommands(source.getCause()));
        draft.setSolution(omitCommands(source.getSolution()));
        draft.setLesson(omitCommands(source.getLesson()));
        return draft;
    }

    public static String omitCommands(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        List<String> kept = new ArrayList<>();
        for (String rawLine : text.split("\\R")) {
            String line = rawLine.replaceFirst("^\\s*\\d+[.、．]\\s*", "").trim();
            String story = stripClauses(line);
            if (!story.isBlank()) {
                kept.add(story);
            }
        }
        return String.join("\n", kept).trim();
    }

    private static String stripClauses(String text) {
        String[] parts = text.split("[，。！？；]");
        // 话题切换/旁支管理句（「先不聊线程池了，继续接口超时」）不是经历内容：
        // 同一行里出现关闭旁支/切换话题的表述时，整句丢弃该管理子句与紧随其后的短「继续/回到」子句（EVENT-003）
        boolean topicSwitch = false;
        for (String part : parts) {
            if (isTopicSwitchClause(part)) {
                topicSwitch = true;
                break;
            }
        }
        List<String> kept = new ArrayList<>();
        for (String part : parts) {
            String piece = stripEdges(part.trim());
            if (piece.isBlank()) {
                continue;
            }
            if (topicSwitch && (isTopicSwitchClause(part) || isShortTopicContinuation(piece))) {
                continue;
            }
            kept.add(piece);
        }
        return String.join("，", kept).trim();
    }

    private static boolean isTopicSwitchClause(String clause) {
        if (clause == null) {
            return false;
        }
        String text = clause.trim();
        for (String marker : new String[]{"先不聊", "暂时不聊", "不聊了", "先不讨论", "暂时不讨论", "先放一放", "先放放",
                "到此为止", "先不说这个", "不讨论这个话题"}) {
            if (text.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isShortTopicContinuation(String piece) {
        return (piece.startsWith("继续") || piece.startsWith("回到")) && piece.length() <= 12;
    }

    private static String stripEdges(String clause) {
        if (commandOnly(clause)) {
            return "";
        }
        String result = clause;
        boolean startedWithCommand = false;
        for (String command : COMMANDS) {
            if (result.startsWith(command)) {
                result = result.substring(command.length());
                startedWithCommand = true;
            }
            if (result.endsWith(command)) {
                result = result.substring(0, result.length() - command.length());
            }
        }
        String trimmed = result.replaceAll("^[，。！？；、\\s]+", "");
        // 「帮我整理刚才的缓存问题」这类指令句：剥掉指令动词后剩下的是「刚才的××」指代短语，
        // 不是用户经历素材，整句丢弃（避免指令句本身成为可整理素材，READY-007）
        if (startedWithCommand && startsWithTopicReference(trimmed)) {
            return "";
        }
        return result.replaceAll("^[，。！？；、\\s]+", "").replaceAll("[，。！？；、\\s]+$", "").trim();
    }

    private static boolean startsWithTopicReference(String text) {
        String rest = text;
        for (String lead : new String[]{"一下", "的", "给"}) {
            if (rest.startsWith(lead)) {
                rest = rest.substring(lead.length());
            }
        }
        for (String prefix : new String[]{"刚才", "之前", "前面", "上面", "关于", "那个", "这个", "这份", "的"}) {
            if (rest.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    static boolean commandOnly(String text) {
        String normalized = text.replaceAll("[\\s\\p{Punct}，。！？、；：「」“”‘’]", "");
        if (normalized.isEmpty()) {
            return false;
        }
        String rest = normalized;
        boolean hit = false;
        for (String command : COMMANDS) {
            if (rest.contains(command)) {
                rest = rest.replace(command, "");
                hit = true;
            }
        }
        rest = rest.replaceAll("[不吗呢吧啊了请要的一下]", "");
        return hit && rest.isEmpty();
    }

    private static List<String> cleanTags(List<String> tags, String reference) {
        if (tags == null) {
            return new ArrayList<>();
        }
        return new ArrayList<>(Texts.modelTags(tags.stream().filter(tag -> tag != null && !commandOnly(tag)).toList(), reference));
    }

    private static String firstText(String preferred, String fallback) {
        if (preferred != null && !preferred.isBlank()) {
            return preferred.trim();
        }
        return fallback == null ? "" : fallback;
    }
}

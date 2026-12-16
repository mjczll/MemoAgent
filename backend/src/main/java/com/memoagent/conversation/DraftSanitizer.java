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
            "整理成记录",
            "关联到这次",
            "先不关联",
            "写入知识库",
            "帮我整理",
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
            String story = omitCommands(line.trim());
            if (!story.isBlank()) {
                lines.add(story);
            }
        }
        return lines;
    }

    public static StoredDraft sanitize(DraftReply reply, List<String> userLines) {
        DraftReply source = reply == null ? new DraftReply() : reply;
        List<String> lines = storyLines(userLines);
        String joined = String.join("\n\n", lines);
        String reference = userLines == null ? "" : String.join("\n", userLines);
        StoredDraft draft = new StoredDraft();
        draft.setIncident(source.isIncident() && !lines.isEmpty());
        draft.setDate(LocalDate.now().toString());
        draft.setTitle(firstText(omitCommands(source.getTitle()), lines.isEmpty() ? "一次对话" : Texts.truncate(lines.get(0), 40)));
        draft.setDomain(source.getDomain() == null ? "" : Texts.truncate(omitCommands(source.getDomain()), 64));
        draft.setTags(cleanTags(source.getTags(), reference));
        draft.setSummary(firstText(omitCommands(source.getSummary()), Texts.truncate(joined, 60)));
        // 正文事实来源（2026-12-16）：正文不能无条件采用模型生成文本。模型按叙述顺序给出
        // contentClaims[{text, evidence}]，后端逐条校验 evidence 是否来自目标事件用户原话片段；
        // 只把通过校验的声明按顺序拼接成正文。全部声明无效（或模型没给声明）时，
        // 安全回退为目标事件用户原话，绝不使用未经校验的模型正文。
        // 注意：子串校验只能证明「证据有出处」，不能证明声明语义被原话蕴含——语义蕴含由 DRAFT 提示词约束。
        List<ContentClaim> claims = verifiedClaims(source.getContentClaims(), lines);
        draft.setContentClaims(claims);
        String claimText = joinClaims(claims);
        draft.setContent(firstText(claimText, joined));
        // 四件套只取模型从用户原话里提炼的内容，缺失就是空串；不再按位置猜测字段。
        // 事实溯源：每个字段必须带字段级证据（evidence），证据是「目标事件某一条用户原话 / 片段」
        // 的连续片段（归一化后子串匹配，不跨消息、不跨事件、不来自助手）；验证不过的字段一律清空。
        // lines 只包含目标事件的用户素材——旁支/其他事件/AI 回复天然不在候选证据范围内。
        // 最小长度按字段分别定义（problem 允许 4 字的短事实，其余 6 字）。
        String[] problem = verified(source.getProblem(), source.getProblemEvidence(), lines, MIN_PROBLEM_EVIDENCE);
        String[] cause = verified(source.getCause(), source.getCauseEvidence(), lines, MIN_EVIDENCE_CHARS);
        String[] solution = verified(source.getSolution(), source.getSolutionEvidence(), lines, MIN_EVIDENCE_CHARS);
        String[] lesson = verified(source.getLesson(), source.getLessonEvidence(), lines, MIN_EVIDENCE_CHARS);
        draft.setProblem(problem[0]);
        draft.setProblemEvidence(problem[1]);
        draft.setCause(cause[0]);
        draft.setCauseEvidence(cause[1]);
        draft.setSolution(solution[0]);
        draft.setSolutionEvidence(solution[1]);
        draft.setLesson(lesson[0]);
        draft.setLessonEvidence(lesson[1]);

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
        boolean causeKept = !draft.getCause().isBlank();
        if (!causeKept) {
            draft.setCauseCertainty(certProvided && !CONFIRMED.equals(certainty) ? certainty : "");
        } else if (!CONFIRMED.equals(certainty)) {
            draft.setCause("");
            draft.setCauseEvidence("");
            draft.setCauseCertainty(certainty);
        } else {
            draft.setCauseCertainty(CONFIRMED);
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
        List<String> kept = new ArrayList<>();
        for (String part : parts) {
            String piece = stripEdges(part.trim());
            if (!piece.isBlank()) {
                kept.add(piece);
            }
        }
        return String.join("，", kept).trim();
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
        for (String prefix : new String[]{"刚才", "之前", "前面", "上面", "关于", "那个", "这个", "的"}) {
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

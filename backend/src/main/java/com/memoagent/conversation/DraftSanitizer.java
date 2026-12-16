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
        draft.setContent(firstText(omitCommands(source.getContent()), joined));
        // 四件套只取模型从用户原话里提炼的内容，缺失就是空串；不再按位置猜测字段。
        // 事实溯源（2026-12-15）：每个字段必须带字段级证据（evidence），证据是「目标事件某一条用户原话」
        // 的连续片段（归一化后子串匹配，不跨消息、不能只是短词）；验证不过的字段一律清空。
        // lines 只包含目标事件的用户原话——旁支/其他事件/AI 回复天然不在候选证据范围内。
        String[] problem = verified(source.getProblem(), source.getProblemEvidence(), lines);
        String[] cause = verified(source.getCause(), source.getCauseEvidence(), lines);
        String[] solution = verified(source.getSolution(), source.getSolutionEvidence(), lines);
        String[] lesson = verified(source.getLesson(), source.getLessonEvidence(), lines);
        draft.setProblem(problem[0]);
        draft.setProblemEvidence(problem[1]);
        draft.setCause(cause[0]);
        draft.setCauseEvidence(cause[1]);
        draft.setSolution(solution[0]);
        draft.setSolutionEvidence(solution[1]);
        draft.setLesson(lesson[0]);
        draft.setLessonEvidence(lesson[1]);

        // 原因确定性：只有 CONFIRMED（或未提供状态、按已确认处理）的原因才能写入 cause；
        // SUSPECTED / UNCERTAIN / REJECTED 说明用户没有确认（或已排除），cause 必须留空。
        String certainty = normalizeCertainty(source.getCauseCertainty());
        draft.setCauseCertainty(certainty);
        if (!draft.getCause().isBlank() && !CONFIRMED.equals(certainty)) {
            draft.setCause("");
            draft.setCauseEvidence("");
        }
        if (source.getCause() == null || source.getCause().isBlank()) {
            draft.setCauseCertainty("");
        }

        if (!draft.isIncident()) {
            draft.setContent("");
            draft.setProblem("");
            draft.setCause("");
            draft.setSolution("");
            draft.setLesson("");
            draft.setProblemEvidence("");
            draft.setCauseEvidence("");
            draft.setSolutionEvidence("");
            draft.setLessonEvidence("");
            draft.setCauseCertainty("");
        }
        return draft;
    }

    /** 字段证据最少长度（归一化去空白标点后的字符数）：挡掉把短词/标题/关键词当证据的情况 */
    static final int MIN_EVIDENCE_CHARS = 6;
    public static final String CONFIRMED = "CONFIRMED";

    /**
     * 字段级证据校验：字段非空时，证据必须真实存在于某一条用户原话（目标事件素材）中，
     * 且满足最小长度；验证通过返回 {清洗后的字段, 证据}，否则返回两段空串（字段清空，不尝试修复）。
     */
    static String[] verified(String field, String evidence, List<String> lines) {
        String value = omitCommands(field);
        if (value.isBlank()) {
            return new String[]{"", ""};
        }
        String trimmedEvidence = evidence == null ? "" : evidence.strip();
        if (!evidenceSupported(trimmedEvidence, lines)) {
            return new String[]{"", ""};
        }
        return new String[]{value, trimmedEvidence};
    }

    /** 证据是否被某一条用户原话完整支持（单条内子串，不跨消息拼接）。 */
    public static boolean evidenceSupported(String evidence, List<String> lines) {
        if (evidence == null || evidence.isBlank() || lines == null || lines.isEmpty()) {
            return false;
        }
        String needle = normalizeEvidence(evidence);
        if (needle.length() < MIN_EVIDENCE_CHARS) {
            return false;
        }
        for (String line : lines) {
            if (line != null && normalizeEvidence(line).contains(needle)) {
                return true;
            }
        }
        return false;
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

    /** 原因确定性归一：仅 CONFIRMED 已知值有效；空值按已确认处理（兼容旧输出），其余未知值按「未确认」收紧。 */
    private static String normalizeCertainty(String raw) {
        if (raw == null || raw.isBlank()) {
            return CONFIRMED;
        }
        String value = raw.trim().toUpperCase(Locale.ROOT);
        return CONFIRMED.equals(value) ? CONFIRMED : value;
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
        for (String command : COMMANDS) {
            if (result.startsWith(command)) {
                result = result.substring(command.length());
            }
            if (result.endsWith(command)) {
                result = result.substring(0, result.length() - command.length());
            }
        }
        return result.replaceAll("^[，。！？；、\\s]+", "").replaceAll("[，。！？；、\\s]+$", "").trim();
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

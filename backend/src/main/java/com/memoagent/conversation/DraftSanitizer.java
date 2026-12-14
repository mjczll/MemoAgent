package com.memoagent.conversation;

import com.memoagent.common.Texts;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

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
        // 四件套只取模型从用户原话里提炼的内容，缺失就是空串。
        // 不再按位置把用户原话猜进字段——那会把任意一句话错配成「原因」「解决方案」，属于字段编造。
        draft.setProblem(omitCommands(source.getProblem()));
        draft.setCause(omitCommands(source.getCause()));
        draft.setSolution(omitCommands(source.getSolution()));
        draft.setLesson(omitCommands(source.getLesson()));
        if (!draft.isIncident()) {
            draft.setContent("");
            draft.setProblem("");
            draft.setCause("");
            draft.setSolution("");
            draft.setLesson("");
        }
        return draft;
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

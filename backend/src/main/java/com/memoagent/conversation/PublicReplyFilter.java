package com.memoagent.conversation;

import java.util.regex.Pattern;

/** 先检查完整行再发布；跨 chunk 的思考标签和工具语法不能先进入 SSE/Redis。 */
public final class PublicReplyFilter {
    private static final Pattern THINK = Pattern.compile("(?is)<(?:think|thinking)\\b[^>]*>.*?(?:</(?:think|thinking)\\s*>|$)");
    private static final Pattern INTERNAL = Pattern.compile(
            "(?i)(?:bindEvent|offerOrganize|reportInterviewEnd|suggestDiaryFollowUp|suggestDiaryRevision|linkKnowledge|citeRecords|supplementKnowledge)\\s*\\("
            + "|用户只(?:说|讲|提供)|(?:满足|不满足|需要判断|判断是否).{0,12}准入"
            + "|正文(?:不要|不能|只需|应该)|我(?:该|应该|需要)(?:说一句|回复|调用)"
            + "|后端会校验|^\\s*(?:need (?:a )?title|analysis:|思考过程[:：])");
    private static final Pattern PLANNING = Pattern.compile(
            "(?im)(?:then ask (?:one|a single) question|keep (?:reply|it) short|best single question"
            + "|no restriction on question marks|since only phenomenon|the priority list is)"
            + "|用户只(?:说|讲|提供).{0,80}准入|正文(?:不要|不能|只需)|我(?:该|应该)说一句");
    private boolean rejected;
    private final StringBuilder pending = new StringBuilder();
    private boolean thinking;

    public String push(String chunk) {
        if (chunk == null || rejected) return "";
        pending.append(chunk);
        StringBuilder output = new StringBuilder();
        int end;
        while ((end = pending.indexOf("\n")) >= 0) {
            String line = pending.substring(0, end + 1);
            pending.delete(0, end + 1);
            output.append(filterLine(line));
        }
        // 超长无换行的输出不持续占用内存，也不发布未校验片段。
        if (pending.length() > 16384) { pending.setLength(0); thinking = true; }
        return output.toString();
    }

    public String finish() {
        String result = filterLine(pending.toString());
        pending.setLength(0);
        return result;
    }

    private String filterLine(String line) {
        if (rejected) return "";
        if (PLANNING.matcher(line).find()) { rejected = true; return ""; }
        String value = line;
        if (thinking) {
            int close = closingEnd(value);
            if (close < 0) return "";
            value = value.substring(close);
            thinking = false;
        }
        String lower = value.toLowerCase(java.util.Locale.ROOT);
        int open = lower.indexOf("<think");
        if (open >= 0 && closingEnd(value.substring(open)) < 0) thinking = true;
        String result = clean(value);
        return result.isEmpty() ? "" : result + (line.endsWith("\n") ? "\n" : "");
    }

    private static int closingEnd(String text) {
        var matcher = Pattern.compile("(?i)</(?:think|thinking)\\s*>").matcher(text);
        return matcher.find() ? matcher.end() : -1;
    }

    public static String clean(String text) {
        if (text == null || PLANNING.matcher(text).find()) return "";
        String withoutThought = THINK.matcher(text).replaceAll("");
        return withoutThought.lines().filter(line -> !INTERNAL.matcher(line).find())
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    public static boolean containsInternalText(String text) {
        return text != null && (INTERNAL.matcher(text).find() || PLANNING.matcher(text).find()
                || Pattern.compile("(?i)</?(?:think|thinking)\\b").matcher(text).find());
    }
}

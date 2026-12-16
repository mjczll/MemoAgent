package com.memoagent.conversation;

import java.util.List;

public final class OrganizeReady {

    private static final String[] EXPLICIT = {
            "就这些",
            "就这样吧",
            "帮我整理",
            "整理一下",
            "可以整理",
            "整理成日记",
            "整理成记录",
            "帮我保存",
            "存下来",
            "保存这次回顾",
    };

    private static final String[] SPOKEN = {
            "整理成",
            "帮你整理",
            "要不要整理",
            "可以整理",
    };

    private OrganizeReady() {
    }

    public static boolean allow(String kind, boolean modelReady, List<String> userTexts) {
        if (explicit(latest(userTexts))) {
            return true;
        }
        // 复盘默认不弹整理按钮（与 offerOrganize 工具契约一致：回顾只在用户明确要求保存时调用）。
        // 模型按契约调用过（modelReady），或用户在复盘里补充了足够的新亲身经历（storyReady），才放行。
        // 不能套 storyReady 单独裁决——复盘对话里用户只问了一句「这个月做了什么」，字数不达标。
        if (TurnSanitizer.REVIEW.equals(kind)) {
            return modelReady || storyReady(userTexts);
        }
        if (TurnSanitizer.SUPPLEMENT.equals(kind) || TurnSanitizer.RECALL.equals(kind)) {
            return false;
        }
        if (!modelReady) {
            return false;
        }
        return storyReady(userTexts);
    }

    static boolean storyReady(List<String> userTexts) {
        int substantive = 0;
        int chars = 0;
        if (userTexts == null) {
            return false;
        }
        for (String text : userTexts) {
            if (text == null) {
                continue;
            }
            String normalized = text.replaceAll("\\s+", "");
            if (normalized.isEmpty() || isGreeting(normalized)) {
                continue;
            }
            substantive += 1;
            chars += normalized.length();
        }
        return substantive >= 2 || chars >= 80;
    }

    private static boolean isGreeting(String normalized) {
        String lower = normalized.toLowerCase();
        return lower.equals("你好") || lower.equals("您好") || lower.equals("在吗")
                || lower.equals("hi") || lower.equals("hello");
    }

    private static String latest(List<String> userTexts) {
        if (userTexts == null || userTexts.isEmpty()) {
            return "";
        }
        String latest = userTexts.get(userTexts.size() - 1);
        return latest == null ? "" : latest;
    }

    public static boolean spokenOffer(String assistantText) {
        return containsAny(assistantText, SPOKEN);
    }

    /** 否定整理指令：「先不用帮我整理」「别整理了」「这次先不整理」——不能仅因为命中短语就放行。 */
    private static final String NEGATED = "(先|暂时|暂|今天|这次|现在|还)?(先不用|先不|先别|不用|不要|不需要|不必|不|别)(要)?(再)?(帮我|给我)?(整理|保存|记录|写入|存下来)[了啦啊吧呢]*";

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

package com.memoagent.conversation;

import java.util.List;
import java.util.regex.Pattern;

/** 只约束采访的公开正文，不负责语义准入或事件归属。 */
public final class InterviewReplyPolicy {
    private static final Pattern QUESTION = Pattern.compile("(?i)怎么|如何|哪个|什么|是否|有没有|为什么|哪里|何时|多少|多久|还是|[吗么]$|^(?:what|when|where|why|how|which|did|could|can|is|was|were|had|has)\\b");
    private static final Pattern ORGANIZE_INVITATION = Pattern.compile("(?i)整理|生成草稿|(?:organi[sz]e|draft)\\b");
    private static final Pattern FILLER = Pattern.compile(
            "(?i)^(?:好的|好|嗯|明白了|原来如此|[^。！？!?]{0,24}记下了|[^。！？!?]*这些都对上了|got it|understood|i (?:have )?noted that)[。.!！\\s]*$");
    private static final Pattern SENTENCE_END = Pattern.compile("(?<=[。！？!?\\r\\n])|(?<=\\.)(?=\\s|$)");
    private static final Pattern CLOSING = Pattern.compile("(?i)^(?:好的[，,\\s]*)?(?:不想聊了|不想说了|先到这里|先这样|没有更多(?:了)?|stop for now|let\'s stop here)[。.!！\\s]*$");
    private static final Pattern EXPLICIT_END = Pattern.compile(
            "(?:^|(?<=[，,。！？!?；;\\r\\n]))\\s*(?:今天\\s*)?(?:就\\s*)?先(?:(?:聊|记录|记)到这(?:里|儿)?|到这(?:里|儿)?|这样)(?:吧|了)?[。！!.\\s]*$");
    private static final Pattern NATURAL_END = Pattern.compile(
            "^(?:(?:好(?:的)?[，,\\s]*)?(?:我)?(?:改天|过几天|回头|等有空)再(?:搞|弄|做|试(?:试|试看|一次)?))[。！!\\s]*$");
    private InterviewReplyPolicy() { }

    public static boolean naturalEnd(String userText) {
        return userText != null && (EXPLICIT_END.matcher(userText.strip()).find() || NATURAL_END.matcher(userText.strip()).matches());
    }

    static String stripClosingRemark(String text) {
        String value = text.strip();
        if (NATURAL_END.matcher(value).matches()) return "";
        return EXPLICIT_END.matcher(value).replaceFirst("").strip();
    }

    public static boolean closing(String userText) {
        return naturalEnd(userText) || OrganizeReady.declinesOrganize(userText)
                || (userText != null && CLOSING.matcher(userText).find());
    }

    public static String finish(String text, boolean ready, String reason, String userText, List<String> material) {
        return finish(text, ready, reason, userText, material, "");
    }

    public static String finish(String text, boolean ready, String reason, String userText, List<String> material, String previousQuestion) {
        return finish(text, ready, reason, userText, material, previousQuestion, false);
    }

    public static String finish(String text, boolean ready, String reason, String userText,
                                List<String> material, String previousQuestion, boolean mentionOrganize) {
        return finish(text, ready, reason, userText, material, previousQuestion, mentionOrganize, null);
    }

    public static boolean interviewEnded(String userText, Boolean modelEnded) {
        return !OrganizeReady.declinesOrganize(userText)
                && ((userText != null && EXPLICIT_END.matcher(userText.strip()).find())
                    || (modelEnded == null ? naturalEnd(userText) : modelEnded));
    }

    public static String finish(String text, boolean ready, String reason, String userText,
                                List<String> material, String previousQuestion, boolean mentionOrganize, Boolean modelEnded) {
        boolean chinese = userText == null || userText.isBlank() || userText.matches("(?s).*[\\p{IsHan}].*");
        if (mentionOrganize) {
            String observationsOnly = StreamTextCleaner.clean(text).replaceAll("(?m)[^。！？!?\\r\\n]*[？?]", "");
            String closingObservation = interviewText(observationsOnly, chinese, previousQuestion, userText, false);
            if (closingObservation != null && !closingObservation.endsWith("？") && !closingObservation.endsWith("?")) {
                return closingObservation;
            }
            return chinese ? "这段可以整理成草稿，之后还可以补充。"
                    : "You can organize this into a draft and add to it later.";
        }
        if (interviewEnded(userText, modelEnded) || OrganizeReady.declinesOrganize(userText)
                || (closing(userText) && !naturalEnd(userText))) {
            return chinese ? "好的，这次先记到这里。" : "We can leave it here for now.";
        }
        String clean = StreamTextCleaner.clean(text);
        if (TurnSanitizer.INVALID_REPLY_TEXT.equals(clean)) return clean;
        String reply = interviewText(clean, chinese, previousQuestion, userText, false);
        boolean opening = !ready && (previousQuestion == null || previousQuestion.isBlank())
                && material != null && material.size() == 1;
        if (opening && reply != null && !reply.endsWith("？") && !reply.endsWith("?")) {
            return chinese ? "出现这个情况前，你是怎么做的？" : "What did you do before this happened?";
        }
        if (reply != null) return reply;
        if (isRestatement(clean, userText)) {
            return avoidRepeat(chinese ? "从开始到结束，大概用了多久？" : "Roughly how long did it take?",
                    previousQuestion, chinese);
        }
        if (ready) return avoidRepeat(chinese ? "你最早是在什么环节发现问题的？"
                : "When did you first notice the problem?", previousQuestion, chinese);
        boolean actionOnly = material != null && material.stream().anyMatch(line -> line.matches("(?s).*(?:我试|我改|我把|我调整|我增加|我重启|调大了连接|重启了服务).*"));
        if ((reason != null && reason.contains("具体问题")) || actionOnly) return avoidRepeat(chinese ? "这次具体遇到了什么问题？" : "What specific problem did you encounter?", previousQuestion, chinese);
        return avoidRepeat(chinese ? "你当时做过哪些具体排查或处理？" : "What did you try to investigate or address it?", previousQuestion, chinese);
    }

    public static String previewQuestion(String text, String userText, String previousQuestion) {
        if (closing(userText) || OrganizeReady.explicit(userText)) return null;
        int end = Math.max(text.lastIndexOf('？'), text.lastIndexOf('?'));
        if (end < 0) return null;
        String clean = StreamTextCleaner.clean(text.substring(0, end + 1));
        if (!clean.endsWith("？") && !clean.endsWith("?")) return null;
        return interviewText(clean, clean.endsWith("？"), previousQuestion, userText, true);
    }

    private static String interviewText(String clean, boolean chinese, String previousQuestion, String userText, boolean preview) {
        String observation = null;
        int observationCount = 0;
        for (String sentence : SENTENCE_END.split(clean)) {
            String candidate = sentence.strip();
            if (candidate.isEmpty() || ORGANIZE_INVITATION.matcher(candidate).find()) continue;
            boolean questionMark = candidate.endsWith("？") || candidate.endsWith("?")
                    || candidate.contains("还是") && candidate.matches("(?s).*是.+还是.+[。.]$");
            if (!questionMark && candidate.matches("(?s).*[。.!！]$")) {
                if (observationCount < 2 && !FILLER.matcher(candidate).matches() && !isRestatement(candidate, userText)) {
                    observation = observation == null ? candidate : observation + (chinese ? "" : " ") + candidate;
                    observationCount++;
                }
                continue;
            }
            if (!QUESTION.matcher(candidate.replaceFirst("[？?。.]$", "")).find()
                    || candidate.matches("(?s).*(?:不清楚|不知道|未确认|不确定).*")) continue;
            // 已进入疑问的分句之后不再附加第二个问题。
            String questionBody = candidate.replaceFirst("[？?。.]$", "");
            String[] clauses = questionBody.matches("[^；;、？?]+还是[^，,；;、？?]+")
                    ? new String[]{questionBody} : questionBody.split("[，,；;、]|或者|还是|以及");
            for (String clause : clauses) {
                if (!QUESTION.matcher(clause.strip()).find()) continue;
                String question = clause.strip() + (chinese ? "？" : "?");
                String checked = avoidRepeat(question, previousQuestion, chinese);
                if (!question.equals(checked)) {
                    if (preview) return null;
                    if (observation == null || repeatsPreviousObservation(observation, previousQuestion)) return checked;
                    return observation;
                }
                return observation == null ? checked : observation + (chinese ? "" : " ") + checked;
            }
        }
        return preview ? null : observation;
    }

    private static boolean isRestatement(String observation, String userText) {
        return overlapsObservation(observation, userText, 75);
    }

    private static boolean repeatsPreviousObservation(String observation, String previousReply) {
        for (String sentence : SENTENCE_END.split(previousReply)) {
            if (sentence.strip().matches("(?s).*[。.!！]$") && overlapsObservation(observation, sentence, 60)) {
                return true;
            }
        }
        return false;
    }

    private static boolean overlapsObservation(String observation, String sourceText, int threshold) {
        if (sourceText == null || observation == null) return false;
        String candidate = observation.replaceAll("[^\\p{IsHan}]|[我你也就了的]", "");
        String source = sourceText.replaceAll("[^\\p{IsHan}]|[我你也就了的]", "");
        if (candidate.length() < 8 || source.length() < 8) return false;
        long shared = candidate.chars().filter(c -> source.indexOf(c) >= 0).count();
        long phrases = java.util.stream.IntStream.range(0, candidate.length() - 2)
                .filter(i -> source.contains(candidate.substring(i, i + 3))).count();
        return shared * 100 >= candidate.length() * (long) threshold && phrases >= 2;
    }

    public static boolean asksOnlyAboutSeparatingEffects(String reply) {
        if (reply == null) return false;
        String clean = StreamTextCleaner.clean(reply).strip();
        if (clean.chars().filter(c -> c == '？' || c == '?').count() != 1) return false;
        String[] sentences = SENTENCE_END.split(clean);
        if (sentences.length == 0) return false;
        String last = sentences[sentences.length - 1].strip();
        return last.matches("(?s).*(?:单独|分别|分开|逐项|独立).{0,12}(?:测|试|验证|对照).*[？?]");
    }

    public static boolean hasFollowUp(String reply) {
        String clean = StreamTextCleaner.clean(reply);
        return clean.contains("？") || clean.contains("?")
                || clean.matches("(?s).*(?:还是|能说说|想确认一下).+[。.]$");
    }

    public static boolean repeatsFollowUp(String reply, String previous) {
        if (reply == null || previous == null || previous.isBlank()) return false;
        String[] sentences = SENTENCE_END.split(reply.strip());
        if (sentences.length == 0) return false;
        String last = sentences[sentences.length - 1].strip();
        if (!(last.endsWith("？") || last.endsWith("?") || last.contains("还是"))) return false;
        return !last.equals(avoidRepeat(last, previous, true));
    }

    private static String avoidRepeat(String question, String previous, boolean chinese) {
        if (previous == null || previous.isBlank()) return question;
        String[] previousSentences = SENTENCE_END.split(previous.strip());
        previous = previousSentences[previousSentences.length - 1].strip();
        String axis = axis(question);
        if (repeatsChoice(question, previous) || axis.isBlank() && questionKey(question).equals(questionKey(previous))) {
            return chinese ? "这个情况是一开始就出现了，还是过了一会儿才出现的？"
                    : "Did this happen right away or only after a while?";
        }
        if (!questionKey(question).equals(questionKey(previous)) && (axis.isBlank() || !axis.equals(axis(previous)))) return question;
        if ("ACTION".equals(axis)) return chinese ? "你当时看到过什么日志或报错？" : "What did the logs or errors show?";
        if ("EVIDENCE".equals(axis)) return chinese ? "这个问题发生在什么场景下？" : "In what situation did this occur?";
        return chinese ? "你当时做过哪些具体排查或处理？" : "What did you try to investigate or address it?";
    }

    private static boolean repeatsChoice(String question, String previous) {
        if (!question.contains("还是") || !previous.contains("还是")) return false;
        String[] current = questionKey(question).split("还是", 2);
        String[] earlier = questionKey(previous).split("还是", 2);
        String currentLead = current[0].split("是", 2)[0];
        String earlierLead = earlier[0].split("是", 2)[0];
        if (currentLead.length() < 4 || earlierLead.length() < 4) return false;
        return currentLead.contains(earlierLead) || earlierLead.contains(currentLead)
                || currentLead.substring(currentLead.length() - 2).equals(earlierLead.substring(earlierLead.length() - 2))
                    && current[1].length() >= 2 && earlier[1].startsWith(current[1].substring(0, 2));
    }

    private static String questionKey(String question) {
        return question.replaceAll("[你您\\p{P}\\s]", "").toLowerCase(java.util.Locale.ROOT);
    }

    private static String axis(String text) {
        if (text.matches("(?is).*(?:火候|大火|小火|中火|中小火|加热温度|heat setting).*")) return "HEAT";
        if (text.matches("(?is).*(?:什么时间|什么时候|哪个时候|什么环节|哪个环节|什么场景|哪个场景|什么情况|哪个接口|哪个功能|哪个服务|何时|\\bwhen\\b|\\bwhere\\b|which endpoint).*")) return "SCENE";
        if (text.matches("(?is).*(?:排查|处理|尝试|改动|调整|investigate|try|tried|change).*") ) return "ACTION";
        if (text.matches("(?is).*(?:日志|监控|报错|发现|观察|logs|errors|notice|discover).*") ) return "EVIDENCE";
        if (text.matches("(?is).*(?:原因|怀疑|为什么|cause|why).*") ) return "CAUSE";
        if (text.matches("(?is).*(?:恢复|结果|改善|result|recover).*") ) return "RESULT";
        if (text.matches("(?is).*(?:场景|情况|接口|功能|服务|什么时候|何时|when|where|endpoint|situation).*") ) return "SCENE";
        return "";
    }
}

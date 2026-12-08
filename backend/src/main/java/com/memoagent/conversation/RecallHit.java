package com.memoagent.conversation;

/**
 * 采访里能用到的旧记录。
 * <p>
 * excerpt 是从 MySQL 回查的正文摘要，给模型看，也用于回顾时复述做法；
 * summary 是一句话概括（经验取结论、日记知识取摘要），引用卡片上优先展示它。
 * score 是余弦相似度（0~1），语义召回时带出给草稿页展示「匹配度」；
 * 关键词兜底没有分数，为 null。
 * <p>
 * via 标记候选来源：null 表示向量/关键词直接命中；「关联日记」表示该条不是直接命中，
 * 而是按 diary_diary 关系从命中的日记扩展出来的邻居（模型引用它同样要走 citeRecords）。
 */
public record RecallHit(String type, Long id, String title, String excerpt, String summary, Double score, String via) {

    /** 兼容旧签名：不带来源标记的普通命中。 */
    public RecallHit(String type, Long id, String title, String excerpt, String summary, Double score) {
        this(type, id, title, excerpt, summary, score, null);
    }
}

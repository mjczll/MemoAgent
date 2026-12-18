package com.memoagent.conversation;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.memoagent.common.CurrentUser;
import com.memoagent.common.Texts;
import com.memoagent.entity.Diary;
import com.memoagent.entity.DiaryDiary;
import com.memoagent.entity.DiaryTag;
import com.memoagent.entity.Experience;
import com.memoagent.entity.ExperienceTag;
import com.memoagent.entity.Knowledge;
import com.memoagent.entity.KnowledgeTag;
import com.memoagent.entity.Tag;
import com.memoagent.mapper.DiaryDiaryMapper;
import com.memoagent.mapper.DiaryMapper;
import com.memoagent.mapper.DiaryTagMapper;
import com.memoagent.mapper.ExperienceMapper;
import com.memoagent.mapper.ExperienceTagMapper;
import com.memoagent.mapper.KnowledgeMapper;
import com.memoagent.mapper.KnowledgeTagMapper;
import com.memoagent.mapper.TagMapper;
import com.memoagent.service.SemanticSearchService;
import com.memoagent.vo.SearchHitVO;
import com.memoagent.vo.SearchResultVO;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Component
@RequiredArgsConstructor
public class ConversationRecall {

    /** 采访提示词里的候选记录条数上限，避免把上下文撑满。 */
    private static final int RECALL_TOP_K = 8;

    /**
     * 召回是候选生成：结果列出来给用户挑、或给模型当参考，宁多勿漏。
     * 刻意用比搜索页默认（0.5）松的值，不随 DEFAULT_MIN_SCORE 联动。
     */
    private static final double RECALL_MIN_SCORE = 0.1;

    /**
     * 草稿页「相关记录」专用的展示阈值，比候选生成严：这里是给人看、让人勾的，
     * 弱相关的条目只会变成勾选噪音（用户看到一堆 Redis 测试数据和记账草稿并排）。
     * 低于它的直接不出现在面板里，宁可显示「没有对上」。
     */
    public static final double RELATED_MIN_SCORE = 0.45;

    /**
     * 给模型的引用正文长度。搜索页只展示 80 字，但「回顾」要靠这段内容复述上次的做法，
     * 80 字往往只够说清标题，模型只能反问用户，所以要放宽。
     */
    private static final int RECALL_EXCERPT_MAX = 240;

    private final DiaryMapper diaryMapper;
    private final DiaryDiaryMapper diaryDiaryMapper;
    private final ExperienceMapper experienceMapper;
    private final KnowledgeMapper knowledgeMapper;
    private final TagMapper tagMapper;
    private final DiaryTagMapper diaryTagMapper;
    private final ExperienceTagMapper experienceTagMapper;
    private final KnowledgeTagMapper knowledgeTagMapper;
    private final SemanticSearchService semanticSearchService;

    private static final List<String> STOP_WORDS = stopWords();

    /**
     * 阶段 6：「关联到这次」的候选从关键词匹配换成语义检索。
     * 候选仍然只来自 MySQL 里真实存在的资产，按钮和「点过才写入」的规则不变，
     * 也不会因此把两篇日记或两张经验连成关系。
     * <p>
     * 向量库没开、模型不可用或检索抛异常时退回关键词实现，保证采访联想不空白；
     * 这是故障兜底，不是 Hybrid Search（混合检索是文档第 15 节的后置项）。
     */
    /**
     * 给模型当候选的召回：语义命中后按 diary_diary 扩展关联日记。
     * 扩展让模型一次拿到「种子日记 + 与它相关的日记」，减少 searchAssets 的检索轮次；
     * 配额收紧（每种 2 条、总量 4 条）防止把上下文撑爆。只读关系表，不写任何关系。
     * <p>
     * 草稿页给人勾选的面板走 {@link #find(String, double)}（RELATED_MIN_SCORE），不扩展：
     * 弱相关的关联日记只会变成勾选噪音。
     */
    public List<RecallHit> find(String text) {
        return findForTurn(text, status -> {});
    }

    public List<RecallHit> findForTurn(String text, java.util.function.Consumer<String> status) {
        return expandRelatedDiaries(find(text, RECALL_MIN_SCORE, status));
    }

    /**
     * @param minScore 语义召回的相似度下限。候选生成用 0.1（宁多勿漏），
     *                 给用户看的面板传 {@link #RELATED_MIN_SCORE} 收紧噪音。
     */
    public List<RecallHit> find(String text, double minScore) {
        return find(text, minScore, status -> {});
    }

    private List<RecallHit> find(String text, double minScore, java.util.function.Consumer<String> status) {
        if (!StringUtils.hasText(text)) {
            return List.of();
        }
        try {
            SearchResultVO result = semanticSearchService.search(text, null, RECALL_TOP_K, minScore, RECALL_EXCERPT_MAX);
            if (!result.isAvailable()) {
                return keywordFallback(text, status);
            }
            List<RecallHit> hits = new ArrayList<>();
            for (SearchHitVO hit : result.getHits()) {
                if (hit.getId() == null) {
                    continue;
                }
                hits.add(new RecallHit(hit.getKind(), hit.getId(), hit.getTitle(),
                        hit.getExcerpt(), hit.getSummary(), hit.getScore()));
            }
            return hits;
        } catch (RuntimeException exception) {
            log.warn("语义召回失败，改用关键词兜底", exception);
        }
        return keywordFallback(text, status);
    }

    private List<RecallHit> keywordFallback(String text, java.util.function.Consumer<String> status) {
        try {
            List<RecallHit> hits = findByKeywords(text);
            status.accept("keyword_fallback");
            return hits;
        } catch (RuntimeException exception) {
            log.warn("关键词召回失败", exception);
            status.accept("unavailable");
            return List.of();
        }
    }

    /** 关联日记扩展的配额：每个种子日记最多带 2 条，全部种子合计最多 4 条。 */
    private static final int EXPAND_PER_SEED = 2;
    private static final int EXPAND_MAX_TOTAL = 4;
    private static final String VIA_RELATED_DIARY = "关联日记";

    /**
     * 按 diary_diary 把命中日记的关联日记追加进候选：排种子之后、带 via 标记、score 为 null。
     * 双向都算邻居（A 关联 B，从 B 也能扩到 A）；已在候选里的日记不重复出现。
     */
    private List<RecallHit> expandRelatedDiaries(List<RecallHit> hits) {
        if (hits.isEmpty()) {
            return hits;
        }
        Set<Long> seedIds = new LinkedHashSet<>();
        Set<Long> known = new LinkedHashSet<>();
        for (RecallHit hit : hits) {
            if ("diary".equals(hit.type()) && hit.id() != null) {
                seedIds.add(hit.id());
                known.add(hit.id());
            }
        }
        if (seedIds.isEmpty()) {
            return hits;
        }
        List<DiaryDiary> links = diaryDiaryMapper.selectList(Wrappers.<DiaryDiary>lambdaQuery()
                .in(DiaryDiary::getDiaryId, seedIds)
                .or()
                .in(DiaryDiary::getRelatedDiaryId, seedIds));

        Map<Long, LinkedHashSet<Long>> neighborsBySeed = new LinkedHashMap<>();
        for (DiaryDiary link : links) {
            boolean forward = seedIds.contains(link.getDiaryId());
            Long seed = forward ? link.getDiaryId() : link.getRelatedDiaryId();
            Long neighbor = forward ? link.getRelatedDiaryId() : link.getDiaryId();
            if (neighbor == null || known.contains(neighbor)) {
                continue;
            }
            LinkedHashSet<Long> bucket = neighborsBySeed.computeIfAbsent(seed, key -> new LinkedHashSet<>());
            if (bucket.size() < EXPAND_PER_SEED) {
                bucket.add(neighbor);
                known.add(neighbor);
            }
        }

        List<Long> expanded = new ArrayList<>();
        for (LinkedHashSet<Long> bucket : neighborsBySeed.values()) {
            for (Long neighbor : bucket) {
                if (expanded.size() >= EXPAND_MAX_TOTAL) {
                    break;
                }
                expanded.add(neighbor);
            }
            if (expanded.size() >= EXPAND_MAX_TOTAL) {
                break;
            }
        }
        if (expanded.isEmpty()) {
            return hits;
        }

        List<Diary> diaries = diaryMapper.selectList(Wrappers.<Diary>lambdaQuery()
                .eq(Diary::getUserId, CurrentUser.id())
                .in(Diary::getId, expanded)
                .orderByDesc(Diary::getId));
        List<RecallHit> result = new ArrayList<>(hits);
        for (Diary diary : diaries) {
            String brief = Texts.truncate(
                    StringUtils.hasText(diary.getSummary()) ? diary.getSummary() : diary.getTitle(),
                    RECALL_EXCERPT_MAX);
            result.add(new RecallHit("diary", diary.getId(), diary.getTitle(), brief, brief, null, VIA_RELATED_DIARY));
        }
        return result;
    }

    /** 关键词兜底：仍按阶段 3 的要求把词拆开搜，不把整句话当一个 LIKE。 */
    private List<RecallHit> findByKeywords(String text) {
        List<String> keywords = keywords(text);
        if (keywords.isEmpty()) {
            return List.of();
        }
        List<RecallHit> hits = new ArrayList<>();
        hits.addAll(searchDiaries(keywords));
        hits.addAll(searchExperiences(keywords));
        hits.addAll(searchKnowledge(keywords));
        return hits;
    }

    public static List<String> keywords(String text) {
        if (text == null) {
            return List.of();
        }
        String cleaned = text.replaceAll("[\\p{Punct}，。！？、；：「」“”‘’\\s]+", "")
                .replace("%", "")
                .replace("_", "");
        List<String> pieces = new ArrayList<>();
        int index = 0;
        while (index < cleaned.length()) {
            String stop = matchStop(cleaned, index);
            if (stop != null) {
                index += stop.length();
                continue;
            }
            int end = index + 1;
            while (end < cleaned.length() && matchStop(cleaned, end) == null) {
                end += 1;
            }
            addPieces(cleaned.substring(index, end), pieces);
            index = end;
        }
        return pieces.stream()
                .filter(piece -> piece.length() >= 2)
                .distinct()
                .sorted(Comparator.comparingInt(String::length).reversed())
                .limit(4)
                .toList();
    }

    private List<RecallHit> searchDiaries(List<String> keywords) {
        Set<Long> tagMatched = diaryIdsByTagNames(keywords);
        List<RecallHit> hits = new ArrayList<>();
        for (Diary diary : diaryMapper.selectPage(new Page<>(1, 12), Wrappers.<Diary>lambdaQuery()
                .eq(Diary::getUserId, CurrentUser.id())
                .and(item -> {
                    match(item, keywords, Diary::getTitle, Diary::getSummary, Diary::getContent);
                    // 标签不在主表字段里；标签名命中关键词的日记按 id 并入同一轮候选
                    if (!tagMatched.isEmpty()) {
                        item.or(w -> w.in(Diary::getId, tagMatched));
                    }
                })
                .orderByDesc(Diary::getDiaryDate)).getRecords()) {
            String brief = Texts.truncate(diary.getSummary(), 80);
            hits.add(new RecallHit("diary", diary.getId(), diary.getTitle(), brief, brief, null));
        }
        return top(hits, keywords, tagMatched);
    }

    private List<RecallHit> searchExperiences(List<String> keywords) {
        Set<Long> tagMatched = experienceIdsByTagNames(keywords);
        List<RecallHit> hits = new ArrayList<>();
        for (Experience experience : experienceMapper.selectPage(new Page<>(1, 12), Wrappers.<Experience>lambdaQuery()
                .eq(Experience::getUserId, CurrentUser.id())
                .and(item -> {
                    match(item, keywords, Experience::getTitle, Experience::getProblem, Experience::getLesson);
                    if (!tagMatched.isEmpty()) {
                        item.or(w -> w.in(Experience::getId, tagMatched));
                    }
                })
                .orderByDesc(Experience::getCreatedAt)).getRecords()) {
            hits.add(new RecallHit("experience", experience.getId(), experience.getTitle(),
                    Texts.truncate(experience.getProblem(), 80),
                    Texts.truncate(experience.getLesson(), 80), null));
        }
        return top(hits, keywords, tagMatched);
    }

    private List<RecallHit> searchKnowledge(List<String> keywords) {
        Set<Long> tagMatched = knowledgeIdsByTagNames(keywords);
        List<RecallHit> hits = new ArrayList<>();
        for (Knowledge knowledge : knowledgeMapper.selectPage(new Page<>(1, 12), Wrappers.<Knowledge>lambdaQuery()
                .eq(Knowledge::getUserId, CurrentUser.id())
                .and(item -> {
                    match(item, keywords, Knowledge::getTitle, Knowledge::getSummary, Knowledge::getContent);
                    if (!tagMatched.isEmpty()) {
                        item.or(w -> w.in(Knowledge::getId, tagMatched));
                    }
                })
                .orderByDesc(Knowledge::getUpdatedAt)).getRecords()) {
            String brief = Texts.truncate(knowledge.getSummary(), 80);
            hits.add(new RecallHit("knowledge", knowledge.getId(), knowledge.getTitle(), brief, brief, null));
        }
        return top(hits, keywords, tagMatched);
    }

    private static <T> void match(
            com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<T> wrapper,
            List<String> keywords,
            com.baomidou.mybatisplus.core.toolkit.support.SFunction<T, ?> first,
            com.baomidou.mybatisplus.core.toolkit.support.SFunction<T, ?> second,
            com.baomidou.mybatisplus.core.toolkit.support.SFunction<T, ?> third) {
        for (int index = 0; index < keywords.size(); index += 1) {
            String keyword = keywords.get(index);
            if (index > 0) {
                wrapper.or();
            }
            wrapper.like(first, keyword).or().like(second, keyword).or().like(third, keyword);
        }
    }

    /** 标签命中 id 查询上限：召回关键词都很短，泛词可能命中大量标签，IN 列表要封顶。 */
    private static final int TAG_MATCH_LIMIT = 100;

    /** 任一关键词 LIKE 命中标签名即算（OR 语义，与正文 match 一致）。 */
    private List<Long> tagIdsByKeywords(List<String> keywords) {
        List<Tag> tags = tagMapper.selectList(Wrappers.<Tag>lambdaQuery()
                .and(item -> matchLike(item, Tag::getName, keywords)));
        return tags.stream().map(Tag::getId).toList();
    }

    private static <T> void matchLike(
            com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<T> wrapper,
            com.baomidou.mybatisplus.core.toolkit.support.SFunction<T, ?> column,
            List<String> keywords) {
        for (int index = 0; index < keywords.size(); index += 1) {
            if (index > 0) {
                wrapper.or();
            }
            wrapper.like(column, keywords.get(index));
        }
    }

    private Set<Long> diaryIdsByTagNames(List<String> keywords) {
        List<Long> tagIds = tagIdsByKeywords(keywords);
        if (tagIds.isEmpty()) {
            return Set.of();
        }
        return diaryTagMapper.selectList(Wrappers.<DiaryTag>lambdaQuery().in(DiaryTag::getTagId, tagIds))
                .stream().map(DiaryTag::getDiaryId).distinct().limit(TAG_MATCH_LIMIT)
                .collect(java.util.stream.Collectors.toSet());
    }

    private Set<Long> experienceIdsByTagNames(List<String> keywords) {
        List<Long> tagIds = tagIdsByKeywords(keywords);
        if (tagIds.isEmpty()) {
            return Set.of();
        }
        return experienceTagMapper.selectList(Wrappers.<ExperienceTag>lambdaQuery().in(ExperienceTag::getTagId, tagIds))
                .stream().map(ExperienceTag::getExperienceId).distinct().limit(TAG_MATCH_LIMIT)
                .collect(java.util.stream.Collectors.toSet());
    }

    private Set<Long> knowledgeIdsByTagNames(List<String> keywords) {
        List<Long> tagIds = tagIdsByKeywords(keywords);
        if (tagIds.isEmpty()) {
            return Set.of();
        }
        return knowledgeTagMapper.selectList(Wrappers.<KnowledgeTag>lambdaQuery().in(KnowledgeTag::getTagId, tagIds))
                .stream().map(KnowledgeTag::getKnowledgeId).distinct().limit(TAG_MATCH_LIMIT)
                .collect(java.util.stream.Collectors.toSet());
    }

    private static List<RecallHit> top(List<RecallHit> hits, List<String> keywords, Set<Long> tagMatched) {
        return hits.stream()
                .sorted(Comparator.comparingInt((RecallHit hit) -> score(hit, keywords, tagMatched)).reversed())
                .limit(4)
                .toList();
    }

    private static int score(RecallHit hit, List<String> keywords, Set<Long> tagMatched) {
        String haystack = (hit.title() == null ? "" : hit.title()) + (hit.excerpt() == null ? "" : hit.excerpt());
        int score = 0;
        for (String keyword : keywords) {
            if (haystack.contains(keyword)) {
                score += keyword.length();
            }
        }
        // 标签命中是强信号：正文不含关键词时也给固定加权，避免纯标签命中被 top(4) 挤掉
        if (tagMatched.contains(hit.id())) {
            score += 2;
        }
        return score;
    }

    private static void addPieces(String chunk, List<String> pieces) {
        String rest = chunk;
        while (rest.length() >= 2) {
            if (rest.length() <= 4) {
                pieces.add(rest);
                return;
            }
            pieces.add(rest.substring(0, 4));
            rest = rest.substring(4);
        }
    }

    private static String matchStop(String text, int index) {
        for (String stop : STOP_WORDS) {
            if (text.startsWith(stop, index)) {
                return stop;
            }
        }
        return null;
    }

    private static List<String> stopWords() {
        Set<String> words = new LinkedHashSet<>(List.of(
                "今天", "昨天", "前天", "上午", "下午", "晚上", "刚才", "现在", "已经", "还是", "就是", "然后",
                "因为", "所以", "如果", "但是", "不过", "可以", "没有", "不是", "一下", "这个", "那个", "这次",
                "这种", "那种", "什么", "怎么", "如何", "为什么", "我们", "你们", "他们", "自己", "一个", "一些",
                "一直", "直接", "突然", "遇到", "发现", "看到", "查下来", "查到", "处理", "应对", "情况", "时候",
                "问题", "你好", "您好", "在吗",
                "的", "了", "是", "又", "也", "都", "就", "在", "和", "与", "或", "及", "对", "从", "到", "给",
                "让", "而", "且", "并", "很", "太", "最", "更", "还", "再", "我", "你", "他", "她", "它", "们",
                "吗", "呢", "吧", "啊", "被", "把"));
        return words.stream().sorted(Comparator.comparingInt(String::length).reversed()).toList();
    }
}

package com.memoagent.service;

import com.memoagent.common.CurrentUser;
import com.memoagent.common.Texts;
import com.memoagent.entity.Diary;
import com.memoagent.entity.Experience;
import com.memoagent.entity.Knowledge;
import com.memoagent.exception.BusinessException;
import com.memoagent.mapper.DiaryMapper;
import com.memoagent.mapper.ExperienceMapper;
import com.memoagent.mapper.KnowledgeMapper;
import com.memoagent.vector.PgVectorRepository;
import com.memoagent.vector.VectorMatch;
import com.memoagent.vector.VectorSourceTypes;
import com.memoagent.vo.SearchHitVO;
import com.memoagent.vo.SearchResultVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 阶段 6 语义检索。对应开发文档第 19 节的 RAG 检索流程：
 * 向量相似度 + metadata filter（user_id / kinds）+ Top-K + 去重 + 引用回填 + Context 限制。
 * <p>
 * Hybrid Search / Rerank / Query Rewrite 是开发文档第 15 节明确后置的内容，这里不做。
 * 向量表只存向量和回指，命中后一律回 MySQL 取标题、摘要，已软删除的资产直接跳过。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SemanticSearchService {

    public static final int DEFAULT_TOP_K = 10;

    private static final int MAX_TOP_K = 30;

    /**
     * 搜索页默认阈值。实测这个模型的分值集中在 0.5–0.7，0.5 以下基本是弱相关，
     * 只会稀释 Top-K 名额。内部调用方（召回、工具检索）各有更松的显式阈值，不受这里影响。
     */
    public static final double DEFAULT_MIN_SCORE = 0.5;

    /** 回填摘要的长度，避免把整篇正文塞进搜索结果 / 采访提示词。 */
    private static final int EXCERPT_MAX = 80;

    /** 一句话概括的长度。经验取结论，日记和知识取摘要。 */
    private static final int SUMMARY_MAX = 60;

    /** 相似提醒默认给几条。主动推送讲究少而准，5 条足够。 */
    public static final int DEFAULT_SIMILAR_TOP_K = 5;

    /**
     * 相似提醒的阈值。与搜索页同一档，再略高一点：详情页是系统主动推，
     * 讲究少而准，太弱的相关只会变成噪音。实测这个模型的分布多在 0.5–0.7。
     */
    private static final double SIMILAR_MIN_SCORE = 0.55;

    /** 相似提醒的摘要比搜索页长一点，方便直接判断要不要点进去。 */
    private static final int SIMILAR_EXCERPT_MAX = 120;

    private final ObjectProvider<PgVectorRepository> repositoryProvider;
    private final DiaryMapper diaryMapper;
    private final ExperienceMapper experienceMapper;
    private final KnowledgeMapper knowledgeMapper;

    public SearchResultVO search(String query, Collection<String> kinds, Integer topK, Double minScore) {
        return search(query, kinds, topK, minScore, EXCERPT_MAX);
    }

    /**
     * excerptMax 控制引用回填的长度。搜索页要短（{@link #EXCERPT_MAX}），
     * 采访里的「回顾」要能让模型据此复述上次的做法，所以要传更大的值。
     */
    public SearchResultVO search(String query, Collection<String> kinds, Integer topK, Double minScore, int excerptMax) {
        if (!StringUtils.hasText(query)) {
            return SearchResultVO.empty();
        }
        PgVectorRepository repository = repositoryProvider.getIfAvailable();
        if (repository == null) {
            return SearchResultVO.unavailable("向量库未启用（memoagent.vector.enabled=false）或应用未连接 pgvector");
        }
        List<String> types = normalizeKinds(kinds);
        if (kinds != null && !kinds.isEmpty() && types.isEmpty()) {
            return SearchResultVO.empty();
        }
        int limit = topK == null ? DEFAULT_TOP_K : Math.max(1, Math.min(topK, MAX_TOP_K));
        double threshold = minScore == null ? DEFAULT_MIN_SCORE : minScore;
        try {
            List<VectorMatch> matches = repository.search(CurrentUser.id(), query.trim(),
                    types.isEmpty() ? null : types, limit);
            List<SearchHitVO> hits = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (VectorMatch match : matches) {
                if (match.score() < threshold) {
                    continue;
                }
                // 一条资产一条向量（upsert 保证），这里仍做去重，防止历史脏数据重复占位
                if (!seen.add(match.sourceType() + ":" + match.sourceId())) {
                    continue;
                }
                SearchHitVO hit = hydrate(match, excerptMax);
                if (hit != null) {
                    hits.add(hit);
                }
            }
            return SearchResultVO.ok(hits);
        } catch (RuntimeException exception) {
            log.warn("语义检索失败：{}", query, exception);
            return SearchResultVO.unavailable("语义检索失败：" + exception.getMessage());
        }
    }

    /**
     * 相似提醒：拿这篇日记自己的文本去检索，找出用户以前写过的相关日记。
     * <p>
     * 只返回日记：同一页下面的「沉淀」区块已经列出了由这篇日记提炼出的经验卡与关联知识，
     * 相似列表里再混进经验 / 知识属于重复展示。
     * <p>
     * 用日记正文当查询而不是用已存的向量，好处是即使这条向量当初没写成功（保存时模型不可用），
     * 详情页照样能给出相似记录；代价是多一次 embed 调用，属于低频操作，可以接受。
     * <p>
     * 阈值比搜索页高：相似提醒是主动推送，弱相关会变成噪音；搜索页是用户主动查，宁可多给。
     */
    public SearchResultVO similarToDiary(Long diaryId, Integer topK) {
        Diary diary = diaryMapper.selectById(diaryId);
        if (diary == null) {
            throw BusinessException.notFound("日记不存在");
        }
        String query = Stream.of(diary.getTitle(), diary.getSummary(), diary.getContent())
                .filter(StringUtils::hasText)
                .map(String::trim)
                .collect(Collectors.joining("\n"));
        if (!StringUtils.hasText(query)) {
            return SearchResultVO.empty();
        }
        int limit = topK == null ? DEFAULT_SIMILAR_TOP_K : Math.max(1, Math.min(topK, MAX_TOP_K));
        // 多取一条：这篇日记自己一定是分数最高的那条，排掉它之后还要凑够 limit
        SearchResultVO result = search(query, List.of(VectorSourceTypes.DIARY), limit + 1,
                SIMILAR_MIN_SCORE, SIMILAR_EXCERPT_MAX);
        if (!result.isAvailable()) {
            return result;
        }
        List<SearchHitVO> hits = result.getHits().stream()
                .filter(hit -> !(VectorSourceTypes.DIARY.equals(hit.getKind())
                        && diaryId.equals(hit.getId())))
                .limit(limit)
                .toList();
        return SearchResultVO.ok(hits);
    }

    private List<String> normalizeKinds(Collection<String> kinds) {
        if (kinds == null || kinds.isEmpty()) {
            return List.of();
        }
        return kinds.stream()
                .filter(item -> StringUtils.hasText(item))
                .map(String::trim)
                .filter(VectorSourceTypes.ALL::contains)
                .distinct()
                .toList();
    }

    /** 命中 sourceId 后回查 MySQL 组装引用；资产已软删除就跳过，不返回空壳引用。 */
    private SearchHitVO hydrate(VectorMatch match, int excerptMax) {
        String type = match.sourceType();
        String title;
        String excerpt;
        String summary;
        if (VectorSourceTypes.DIARY.equals(type)) {
            Diary diary = diaryMapper.selectById(match.sourceId());
            if (diary == null) {
                return null;
            }
            title = diary.getTitle();
            // 正文要进来：只有摘要那几十字时，模型和引用卡片都讲不出具体做法
            excerpt = joinText(diary.getSummary(), diary.getContent());
            summary = firstText(diary.getSummary(), diary.getContent());
        } else if (VectorSourceTypes.EXPERIENCE.equals(type)) {
            Experience experience = experienceMapper.selectById(match.sourceId());
            if (experience == null) {
                return null;
            }
            title = experience.getTitle();
            excerpt = joinText(experience.getProblem(), experience.getSolution(), experience.getLesson());
            // 经验的一句话用结论（lesson），问题描述只是背景
            summary = firstText(experience.getLesson(), experience.getProblem());
        } else if (VectorSourceTypes.KNOWLEDGE.equals(type)) {
            Knowledge knowledge = knowledgeMapper.selectById(match.sourceId());
            if (knowledge == null) {
                return null;
            }
            title = knowledge.getTitle();
            excerpt = joinText(knowledge.getSummary(), knowledge.getContent());
            summary = firstText(knowledge.getSummary(), knowledge.getContent());
        } else {
            return null;
        }
        SearchHitVO hit = new SearchHitVO();
        hit.setKind(type);
        hit.setId(match.sourceId());
        hit.setTitle(title);
        hit.setExcerpt(Texts.truncate(excerpt, excerptMax));
        hit.setSummary(Texts.truncate(summary, SUMMARY_MAX));
        hit.setScore(match.score());
        return hit;
    }

    private static String joinText(String... parts) {
        StringBuilder text = new StringBuilder();
        for (String part : parts) {
            if (!StringUtils.hasText(part)) {
                continue;
            }
            if (text.length() > 0) {
                text.append('\n');
            }
            text.append(part.strip());
        }
        return text.toString();
    }

    private static String firstText(String primary, String fallback) {
        if (StringUtils.hasText(primary)) {
            return primary;
        }
        return StringUtils.hasText(fallback) ? fallback : "";
    }
}

package com.memoagent.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.memoagent.common.CurrentUser;
import com.memoagent.common.Texts;
import com.memoagent.entity.Diary;
import com.memoagent.entity.DiaryTag;
import com.memoagent.entity.Experience;
import com.memoagent.entity.ExperienceTag;
import com.memoagent.entity.Knowledge;
import com.memoagent.entity.KnowledgeTag;
import com.memoagent.entity.Tag;
import com.memoagent.mapper.DiaryMapper;
import com.memoagent.mapper.DiaryTagMapper;
import com.memoagent.mapper.ExperienceMapper;
import com.memoagent.mapper.ExperienceTagMapper;
import com.memoagent.mapper.KnowledgeMapper;
import com.memoagent.mapper.KnowledgeTagMapper;
import com.memoagent.mapper.TagMapper;
import com.memoagent.vo.SearchHitVO;
import com.memoagent.vo.SearchResultVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 全局搜索页的关键词检索：LIKE 字面 + 标签名匹配，跨日记 / 经验 / 知识三类资产。
 * <p>
 * 有意不走向量（对话召回与日记编辑器的相关记录召回保留 pgvector）：
 * 全局搜索是用户亲手操作的「精确找回」，字面命中与标签命中即可预期、可解释；
 * 「记不清原话」的模糊回忆交给对话召回按语义处理。
 * <p>
 * 命中权重复用 score 字段：标题 1.0 / 标签 0.8 / 内容 0.5，命中来源写入 reason。
 */
@Service
@RequiredArgsConstructor
public class GlobalSearchService {

    private static final int DEFAULT_TOP_K = 30;
    private static final int MAX_TOP_K = 60;
    /** 标签名 LIKE 命中的 id 封顶，防止短泛词（如「数据」）把 IN 列表撑爆 */
    private static final int MAX_TAG_IDS = 100;

    private static final double SCORE_TITLE = 1.0;
    private static final double SCORE_TAG = 0.8;
    private static final double SCORE_CONTENT = 0.5;

    private final DiaryMapper diaryMapper;
    private final ExperienceMapper experienceMapper;
    private final KnowledgeMapper knowledgeMapper;
    private final TagMapper tagMapper;
    private final DiaryTagMapper diaryTagMapper;
    private final ExperienceTagMapper experienceTagMapper;
    private final KnowledgeTagMapper knowledgeTagMapper;

    public SearchResultVO search(String q, Integer topK) {
        String keyword = q == null ? "" : q.trim();
        if (!StringUtils.hasText(keyword)) {
            return SearchResultVO.empty();
        }
        int limit = topK == null ? DEFAULT_TOP_K : Math.max(1, Math.min(topK, MAX_TOP_K));

        List<SearchHitVO> hits = new ArrayList<>();
        hits.addAll(searchDiaries(keyword, limit));
        hits.addAll(searchExperiences(keyword, limit));
        hits.addAll(searchKnowledge(keyword, limit));
        hits.sort((a, b) -> Double.compare(b.getScore(), a.getScore()));
        return SearchResultVO.ok(hits.size() > limit ? new ArrayList<>(hits.subList(0, limit)) : hits);
    }

    private List<SearchHitVO> searchDiaries(String keyword, int limit) {
        Set<Long> tagged = taggedIds(tagIdsLike(keyword),
                tagIds -> diaryTagMapper.selectList(Wrappers.<DiaryTag>lambdaQuery().in(DiaryTag::getTagId, tagIds))
                        .stream().map(DiaryTag::getDiaryId).collect(Collectors.toSet()));
        List<Diary> rows = diaryMapper.selectPage(new Page<>(1, limit), Wrappers.<Diary>lambdaQuery()
                .eq(Diary::getUserId, CurrentUser.id())
                .and(item -> {
                    item.like(Diary::getTitle, keyword)
                            .or().like(Diary::getSummary, keyword)
                            .or().like(Diary::getContent, keyword);
                    if (!tagged.isEmpty()) {
                        item.or().in(Diary::getId, tagged);
                    }
                })
                .orderByDesc(Diary::getDiaryDate)).getRecords();

        List<SearchHitVO> hits = new ArrayList<>();
        for (Diary diary : rows) {
            SearchHitVO hit = new SearchHitVO();
            hit.setKind("diary");
            hit.setId(diary.getId());
            hit.setTitle(diary.getTitle());
            hit.setExcerpt(Texts.truncate(joinText(diary.getSummary(), diary.getContent()), 160));
            hit.setSummary(Texts.truncate(firstText(diary.getSummary(), diary.getContent()), 80));
            applyMatch(hit, contains(diary.getTitle(), keyword), tagged.contains(diary.getId()));
            hits.add(hit);
        }
        return hits;
    }

    private List<SearchHitVO> searchExperiences(String keyword, int limit) {
        Set<Long> tagged = taggedIds(tagIdsLike(keyword),
                tagIds -> experienceTagMapper.selectList(
                                Wrappers.<ExperienceTag>lambdaQuery().in(ExperienceTag::getTagId, tagIds))
                        .stream().map(ExperienceTag::getExperienceId).collect(Collectors.toSet()));
        List<Experience> rows = experienceMapper.selectPage(new Page<>(1, limit), Wrappers.<Experience>lambdaQuery()
                .eq(Experience::getUserId, CurrentUser.id())
                .and(item -> {
                    item.like(Experience::getTitle, keyword)
                            .or().like(Experience::getProblem, keyword)
                            .or().like(Experience::getCause, keyword)
                            .or().like(Experience::getSolution, keyword)
                            .or().like(Experience::getLesson, keyword);
                    if (!tagged.isEmpty()) {
                        item.or().in(Experience::getId, tagged);
                    }
                })
                .orderByDesc(Experience::getCreatedAt)).getRecords();

        List<SearchHitVO> hits = new ArrayList<>();
        for (Experience experience : rows) {
            SearchHitVO hit = new SearchHitVO();
            hit.setKind("experience");
            hit.setId(experience.getId());
            hit.setTitle(experience.getTitle());
            hit.setExcerpt(Texts.truncate(
                    joinText(experience.getProblem(), experience.getSolution(), experience.getLesson()), 160));
            hit.setSummary(Texts.truncate(firstText(experience.getLesson(), experience.getProblem()), 80));
            applyMatch(hit, contains(experience.getTitle(), keyword), tagged.contains(experience.getId()));
            hits.add(hit);
        }
        return hits;
    }

    private List<SearchHitVO> searchKnowledge(String keyword, int limit) {
        Set<Long> tagged = taggedIds(tagIdsLike(keyword),
                tagIds -> knowledgeTagMapper.selectList(
                                Wrappers.<KnowledgeTag>lambdaQuery().in(KnowledgeTag::getTagId, tagIds))
                        .stream().map(KnowledgeTag::getKnowledgeId).collect(Collectors.toSet()));
        List<Knowledge> rows = knowledgeMapper.selectPage(new Page<>(1, limit), Wrappers.<Knowledge>lambdaQuery()
                .eq(Knowledge::getUserId, CurrentUser.id())
                .and(item -> {
                    item.like(Knowledge::getTitle, keyword)
                            .or().like(Knowledge::getSummary, keyword)
                            .or().like(Knowledge::getContent, keyword)
                            .or().like(Knowledge::getCategory, keyword);
                    if (!tagged.isEmpty()) {
                        item.or().in(Knowledge::getId, tagged);
                    }
                })
                .orderByDesc(Knowledge::getUpdatedAt)).getRecords();

        List<SearchHitVO> hits = new ArrayList<>();
        for (Knowledge knowledge : rows) {
            SearchHitVO hit = new SearchHitVO();
            hit.setKind("knowledge");
            hit.setId(knowledge.getId());
            hit.setTitle(knowledge.getTitle());
            hit.setExcerpt(Texts.truncate(joinText(knowledge.getSummary(), knowledge.getContent()), 160));
            hit.setSummary(Texts.truncate(firstText(knowledge.getSummary(), knowledge.getContent()), 80));
            applyMatch(hit, contains(knowledge.getTitle(), keyword), tagged.contains(knowledge.getId()));
            hits.add(hit);
        }
        return hits;
    }

    /** 标签名 LIKE 拿候选 tag id，再回查关联表拿资产 id 集合；无命中直接给空集合。 */
    private Set<Long> taggedIds(List<Long> tagIds, java.util.function.Function<List<Long>, Set<Long>> loader) {
        if (tagIds.isEmpty()) {
            return Set.of();
        }
        return loader.apply(tagIds);
    }

    private List<Long> tagIdsLike(String keyword) {
        return tagMapper.selectList(Wrappers.<Tag>lambdaQuery()
                        .like(Tag::getName, keyword)
                        .last("LIMIT " + MAX_TAG_IDS))
                .stream().map(Tag::getId).toList();
    }

    /** 标题命中 > 标签命中 > 内容命中：权重与展示文案一起定。 */
    private void applyMatch(SearchHitVO hit, boolean titleHit, boolean tagHit) {
        if (titleHit) {
            hit.setScore(SCORE_TITLE);
            hit.setReason("标题命中");
        } else if (tagHit) {
            hit.setScore(SCORE_TAG);
            hit.setReason("标签命中");
        } else {
            hit.setScore(SCORE_CONTENT);
            hit.setReason("内容命中");
        }
    }

    private static boolean contains(String text, String keyword) {
        return text != null && text.contains(keyword);
    }

    private static String joinText(String... parts) {
        return Stream.of(parts)
                .filter(StringUtils::hasText)
                .map(String::trim)
                .collect(Collectors.joining(" / "));
    }

    private static String firstText(String... parts) {
        return Stream.of(parts)
                .filter(StringUtils::hasText)
                .map(String::trim)
                .findFirst()
                .orElse("");
    }
}

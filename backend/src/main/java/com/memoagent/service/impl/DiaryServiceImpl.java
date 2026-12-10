package com.memoagent.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.memoagent.ai.DiaryCreatedEvent;
import com.memoagent.common.CurrentUser;
import com.memoagent.common.DiaryOrigins;
import com.memoagent.common.Texts;
import com.memoagent.dto.DiaryCreateRequest;
import com.memoagent.dto.DiaryQuery;
import com.memoagent.dto.DiaryUpdateRequest;
import com.memoagent.entity.Diary;
import com.memoagent.entity.DiaryCandidate;
import com.memoagent.entity.DiaryDiary;
import com.memoagent.entity.DiaryExperience;
import com.memoagent.entity.DiaryKnowledge;
import com.memoagent.entity.DiaryTag;
import com.memoagent.entity.Experience;
import com.memoagent.entity.ExperienceKnowledge;
import com.memoagent.entity.ExperienceTag;
import com.memoagent.entity.Knowledge;
import com.memoagent.entity.KnowledgeRelated;
import com.memoagent.entity.KnowledgeTag;
import com.memoagent.entity.Tag;
import com.memoagent.exception.BusinessException;
import com.memoagent.mapper.DiaryCandidateMapper;
import com.memoagent.mapper.DiaryDiaryMapper;
import com.memoagent.mapper.DiaryExperienceMapper;
import com.memoagent.mapper.DiaryKnowledgeMapper;
import com.memoagent.mapper.DiaryMapper;
import com.memoagent.mapper.DiaryTagMapper;
import com.memoagent.mapper.ExperienceKnowledgeMapper;
import com.memoagent.mapper.ExperienceMapper;
import com.memoagent.mapper.ExperienceTagMapper;
import com.memoagent.mapper.KnowledgeMapper;
import com.memoagent.mapper.KnowledgeRelatedMapper;
import com.memoagent.mapper.KnowledgeTagMapper;
import com.memoagent.mapper.TagMapper;
import com.memoagent.service.DiaryService;
import com.memoagent.vo.DiaryDetailVO;
import com.memoagent.vo.DiaryListItemVO;
import com.memoagent.vo.PageData;
import com.memoagent.vo.TagCountVO;
import com.memoagent.vector.AssetVectorEvent;
import com.memoagent.vector.VectorSourceTypes;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class DiaryServiceImpl implements DiaryService {

    private static final int SUMMARY_MAX = 60;
    private static final String PRIVATE = "private";

    private final DiaryMapper diaryMapper;
    private final TagMapper tagMapper;
    private final DiaryTagMapper diaryTagMapper;
    private final DiaryExperienceMapper diaryExperienceMapper;
    private final DiaryKnowledgeMapper diaryKnowledgeMapper;
    private final DiaryDiaryMapper diaryDiaryMapper;
    private final DiaryCandidateMapper diaryCandidateMapper;
    private final ExperienceMapper experienceMapper;
    private final ExperienceTagMapper experienceTagMapper;
    private final ExperienceKnowledgeMapper experienceKnowledgeMapper;
    private final KnowledgeMapper knowledgeMapper;
    private final KnowledgeTagMapper knowledgeTagMapper;
    private final KnowledgeRelatedMapper knowledgeRelatedMapper;
    private final ApplicationEventPublisher eventPublisher;

    @Override
    @Transactional
    public DiaryDetailVO create(DiaryCreateRequest request) {
        LocalDateTime now = LocalDateTime.now();

        Diary diary = new Diary();
        diary.setUserId(CurrentUser.id());
        diary.setTitle(request.getTitle().trim());
        diary.setContent(request.getContent());
        diary.setSummary(resolveSummary(request.getSummary(), request.getContent()));
        diary.setDiaryDate(request.getDate());
        diary.setOrigin(DiaryOrigins.normalize(request.getOrigin()));
        diary.setCreatedAt(now);
        diary.setUpdatedAt(now);
        diaryMapper.insert(diary);

        List<String> tags = replaceTags(diary.getId(), request.getTags());
        replaceExperiences(diary.getId(), request.getExperienceIds());
        replaceKnowledge(diary.getId(), request.getKnowledgeIds());
        replaceRelatedDiaries(diary.getId(), request.getRelatedDiaryIds());
        eventPublisher.publishEvent(AssetVectorEvent.upsert(VectorSourceTypes.DIARY, diary.getId()));
        // 手写日记没有经验卡，交给后台异步提取候选；采访生成的日记在整理阶段已经产出经验
        if (DiaryOrigins.MANUAL.equals(diary.getOrigin())) {
            eventPublisher.publishEvent(new DiaryCreatedEvent(diary.getId()));
        }
        return toDetail(diary, tags);
    }

    @Override
    public PageData<DiaryListItemVO> list(DiaryQuery query) {
        normalizeQuery(query);
        Page<Diary> page = new Page<>(query.getPage(), query.getSize());
        boolean asc = "asc".equalsIgnoreCase(query.getSort());
        LambdaQueryWrapper<Diary> wrapper = Wrappers.lambdaQuery();
        wrapper.eq(Diary::getUserId, CurrentUser.id());
        if (StringUtils.hasText(query.getOrigin()) && !"all".equalsIgnoreCase(query.getOrigin())) {
            wrapper.eq(Diary::getOrigin, DiaryOrigins.normalize(query.getOrigin()));
        }
        if (StringUtils.hasText(query.getKeyword())) {
            String keyword = query.getKeyword().trim();
            List<Long> tagMatched = diaryIdsByTagNameLike(keyword);
            wrapper.and(item -> {
                item.like(Diary::getTitle, keyword)
                        .or().like(Diary::getSummary, keyword)
                        .or().like(Diary::getContent, keyword);
                // 标签不在主表字段里，LIKE 覆盖不到；标签名含关键词的日记按 id 并入
                if (!tagMatched.isEmpty()) {
                    item.or(w -> w.in(Diary::getId, tagMatched));
                }
            });
        }
        if (StringUtils.hasText(query.getTags()) && !"all".equalsIgnoreCase(query.getTags())) {
            List<String> tagNames = Arrays.stream(query.getTags().split(","))
                    .map(String::trim)
                    .filter(StringUtils::hasText)
                    .distinct()
                    .toList();
            List<Long> taggedIds = diaryIdsByTags(tagNames);
            if (taggedIds.isEmpty()) {
                return new PageData<>(List.of(), 0, query.getPage(), query.getSize());
            }
            wrapper.in(Diary::getId, taggedIds);
        }
        wrapper.orderBy(true, asc, Diary::getDiaryDate)
                .orderBy(true, asc, Diary::getCreatedAt)
                .orderBy(true, asc, Diary::getId);

        Page<Diary> result = diaryMapper.selectPage(page, wrapper);
        List<Long> ids = result.getRecords().stream().map(Diary::getId).toList();
        Map<Long, List<String>> tagsByDiary = loadTagNames(ids);

        List<DiaryListItemVO> records = result.getRecords().stream()
                .map(diary -> toListItem(diary, tagsByDiary.getOrDefault(diary.getId(), List.of())))
                .toList();
        return new PageData<>(records, result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    public DiaryDetailVO get(Long id) {
        Diary diary = requireOwned(id);
        return toDetail(diary, loadTagNames(List.of(id)).getOrDefault(id, List.of()));
    }

    @Override
    public List<TagCountVO> tagSummary() {
        List<Diary> diaries = diaryMapper.selectList(Wrappers.<Diary>lambdaQuery()
                .eq(Diary::getUserId, CurrentUser.id())
                .select(Diary::getId));
        if (diaries.isEmpty()) {
            return List.of();
        }
        List<Long> ids = diaries.stream().map(Diary::getId).toList();
        Map<Long, List<String>> tagsByDiary = loadTagNames(ids);
        Map<String, Long> counts = new LinkedHashMap<>();
        for (List<String> names : tagsByDiary.values()) {
            for (String name : names) {
                counts.merge(name, 1L, Long::sum);
            }
        }
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed()
                        .thenComparing(Map.Entry::getKey))
                .map(entry -> {
                    TagCountVO vo = new TagCountVO();
                    vo.setName(entry.getKey());
                    vo.setCount(entry.getValue());
                    return vo;
                })
                .toList();
    }

    @Override
    @Transactional
    public DiaryDetailVO update(Long id, DiaryUpdateRequest request) {
        Diary diary = requireOwned(id);
        diary.setTitle(request.getTitle().trim());
        diary.setContent(request.getContent());
        diary.setSummary(resolveSummary(request.getSummary(), request.getContent()));
        diary.setDiaryDate(request.getDate());
        if (request.getOrigin() != null) {
            diary.setOrigin(DiaryOrigins.normalize(request.getOrigin()));
        }
        diary.setUpdatedAt(LocalDateTime.now());
        diaryMapper.updateById(diary);

        List<String> tags = replaceTags(id, request.getTags());
        if (request.getExperienceIds() != null) {
            replaceExperiences(id, request.getExperienceIds());
        }
        if (request.getKnowledgeIds() != null) {
            replaceKnowledge(id, request.getKnowledgeIds());
        }
        if (request.getRelatedDiaryIds() != null) {
            replaceRelatedDiaries(id, request.getRelatedDiaryIds());
        }
        eventPublisher.publishEvent(AssetVectorEvent.upsert(VectorSourceTypes.DIARY, id));
        return toDetail(diary, tags);
    }

    @Override
    @Transactional
    public void delete(Long id) {
        requireOwned(id);
        List<Experience> experiences = experienceMapper.selectList(
                Wrappers.<Experience>lambdaQuery().eq(Experience::getDiaryId, id));
        List<Long> experienceIds = experiences.stream().map(Experience::getId).toList();

        // 经验卡挂载的知识：只被本日记经验卡引用（独享）的随日记一并删除；
        // 被其它日记经验卡共享的知识保留，只清掉指向被删经验的关联行
        Set<Long> linkedKnowledgeIds = new HashSet<>();
        if (!experienceIds.isEmpty()) {
            for (ExperienceKnowledge link : experienceKnowledgeMapper.selectList(Wrappers.<ExperienceKnowledge>lambdaQuery()
                    .in(ExperienceKnowledge::getExperienceId, experienceIds))) {
                linkedKnowledgeIds.add(link.getKnowledgeId());
            }
        }
        for (Long knowledgeId : linkedKnowledgeIds) {
            Long otherRefs = experienceKnowledgeMapper.selectCount(Wrappers.<ExperienceKnowledge>lambdaQuery()
                    .eq(ExperienceKnowledge::getKnowledgeId, knowledgeId)
                    .notIn(ExperienceKnowledge::getExperienceId, experienceIds));
            if (otherRefs > 0) {
                continue;
            }
            knowledgeTagMapper.delete(Wrappers.<KnowledgeTag>lambdaQuery().eq(KnowledgeTag::getKnowledgeId, knowledgeId));
            knowledgeRelatedMapper.delete(Wrappers.<KnowledgeRelated>lambdaQuery()
                    .eq(KnowledgeRelated::getKnowledgeId, knowledgeId)
                    .or().eq(KnowledgeRelated::getRelatedId, knowledgeId));
            experienceKnowledgeMapper.delete(Wrappers.<ExperienceKnowledge>lambdaQuery()
                    .eq(ExperienceKnowledge::getKnowledgeId, knowledgeId));
            diaryKnowledgeMapper.delete(Wrappers.<DiaryKnowledge>lambdaQuery().eq(DiaryKnowledge::getKnowledgeId, knowledgeId));
            knowledgeMapper.deleteById(knowledgeId);
            eventPublisher.publishEvent(AssetVectorEvent.delete(VectorSourceTypes.KNOWLEDGE, knowledgeId));
        }

        for (Experience experience : experiences) {
            experienceTagMapper.delete(Wrappers.<ExperienceTag>lambdaQuery().eq(ExperienceTag::getExperienceId, experience.getId()));
            experienceKnowledgeMapper.delete(Wrappers.<ExperienceKnowledge>lambdaQuery()
                    .eq(ExperienceKnowledge::getExperienceId, experience.getId()));
            experienceMapper.deleteById(experience.getId());
            eventPublisher.publishEvent(AssetVectorEvent.delete(VectorSourceTypes.EXPERIENCE, experience.getId()));
        }
        diaryMapper.deleteById(id);
        // 日记侧关联表与后台经验候选一并清理，防止残留死链
        diaryTagMapper.delete(Wrappers.<DiaryTag>lambdaQuery().eq(DiaryTag::getDiaryId, id));
        diaryExperienceMapper.delete(Wrappers.<DiaryExperience>lambdaQuery().eq(DiaryExperience::getDiaryId, id));
        diaryKnowledgeMapper.delete(Wrappers.<DiaryKnowledge>lambdaQuery().eq(DiaryKnowledge::getDiaryId, id));
        diaryCandidateMapper.delete(Wrappers.<DiaryCandidate>lambdaQuery().eq(DiaryCandidate::getDiaryId, id));
        // 日记—日记关联是本服务独有的有向表，删除时双向清理，防止对端详情页出现死链
        diaryDiaryMapper.delete(Wrappers.<DiaryDiary>lambdaQuery().eq(DiaryDiary::getDiaryId, id));
        diaryDiaryMapper.delete(Wrappers.<DiaryDiary>lambdaQuery().eq(DiaryDiary::getRelatedDiaryId, id));
        eventPublisher.publishEvent(AssetVectorEvent.delete(VectorSourceTypes.DIARY, id));
    }

    private Diary requireOwned(Long id) {
        Diary diary = diaryMapper.selectById(id);
        if (diary == null || !Objects.equals(diary.getUserId(), CurrentUser.id())) {
            throw BusinessException.notFound("日记不存在");
        }
        return diary;
    }

    private void normalizeQuery(DiaryQuery query) {
        if (query.getPage() < 1) {
            query.setPage(1);
        }
        if (query.getSize() < 1) {
            query.setSize(20);
        }
        if (query.getSize() > 100) {
            query.setSize(100);
        }
        if (!"asc".equalsIgnoreCase(query.getSort()) && !"desc".equalsIgnoreCase(query.getSort())) {
            query.setSort("desc");
        }
    }

    private String resolveSummary(String summary, String content) {
        if (StringUtils.hasText(summary)) {
            return Texts.truncate(summary, 500);
        }
        return Texts.truncate(content, SUMMARY_MAX);
    }

    private List<String> replaceTags(Long diaryId, List<String> rawTags) {
        List<String> names = Texts.normalizeTags(rawTags);
        diaryTagMapper.delete(Wrappers.<DiaryTag>lambdaQuery().eq(DiaryTag::getDiaryId, diaryId));
        for (String name : names) {
            Tag tag = findOrCreateTag(name);
            DiaryTag relation = new DiaryTag();
            relation.setDiaryId(diaryId);
            relation.setTagId(tag.getId());
            diaryTagMapper.insert(relation);
        }
        return names;
    }

    private Tag findOrCreateTag(String name) {
        Tag existing = tagMapper.selectOne(
                Wrappers.<Tag>lambdaQuery().eq(Tag::getName, name).last("LIMIT 1"));
        if (existing != null) {
            return existing;
        }
        Tag tag = new Tag();
        tag.setName(name);
        tag.setType("custom");
        tag.setCreatedAt(LocalDateTime.now());
        tagMapper.insert(tag);
        return tag;
    }

    /**
     * 全量替换日记—经验关联。id 只接受当前用户自己的经验，越权/不存在的 id 静默过滤；
     * 设计约束：经验只归属它的来源日记（experience.diaryId），不允许跨日记挂载——
     * 日记之间走 diary_diary「关联日记」，否则图谱会出现两个日记共连同一张经验卡。
     * 与草稿提交链路的行为保持一致：提交列表即最终关联集合。
     */
    private List<Long> replaceExperiences(Long diaryId, List<Long> rawIds) {
        List<Long> ids = ownedExperienceIds(diaryId, rawIds);
        diaryExperienceMapper.delete(Wrappers.<DiaryExperience>lambdaQuery().eq(DiaryExperience::getDiaryId, diaryId));
        for (Long experienceId : ids) {
            DiaryExperience relation = new DiaryExperience();
            relation.setDiaryId(diaryId);
            relation.setExperienceId(experienceId);
            diaryExperienceMapper.insert(relation);
        }
        return ids;
    }

    /** 全量替换日记—知识关联，语义同 {@link #replaceExperiences}。 */
    private List<Long> replaceKnowledge(Long diaryId, List<Long> rawIds) {
        List<Long> ids = ownedKnowledgeIds(rawIds);
        diaryKnowledgeMapper.delete(Wrappers.<DiaryKnowledge>lambdaQuery().eq(DiaryKnowledge::getDiaryId, diaryId));
        for (Long knowledgeId : ids) {
            DiaryKnowledge relation = new DiaryKnowledge();
            relation.setDiaryId(diaryId);
            relation.setKnowledgeId(knowledgeId);
            diaryKnowledgeMapper.insert(relation);
        }
        return ids;
    }

    /**
     * 全量替换日记—日记关联（有向：diaryId → relatedDiaryId）。
     * 只接受当前用户自己的其它日记，本篇 id 与越权 id 静默过滤。
     */
    private List<Long> replaceRelatedDiaries(Long diaryId, List<Long> rawIds) {
        List<Long> ids = rawIds == null ? List.of()
                : rawIds.stream().filter(Objects::nonNull).distinct()
                        .filter(candidate -> !candidate.equals(diaryId))
                        .toList();
        if (!ids.isEmpty()) {
            Set<Long> owned = diaryMapper.selectList(Wrappers.<Diary>lambdaQuery()
                            .eq(Diary::getUserId, CurrentUser.id())
                            .in(Diary::getId, ids))
                    .stream().map(Diary::getId).collect(Collectors.toSet());
            ids = ids.stream().filter(owned::contains).toList();
        }
        diaryDiaryMapper.delete(Wrappers.<DiaryDiary>lambdaQuery().eq(DiaryDiary::getDiaryId, diaryId));
        for (Long relatedId : ids) {
            DiaryDiary relation = new DiaryDiary();
            relation.setDiaryId(diaryId);
            relation.setRelatedDiaryId(relatedId);
            diaryDiaryMapper.insert(relation);
        }
        return ids;
    }

    private List<Long> ownedExperienceIds(Long diaryId, List<Long> rawIds) {
        if (rawIds == null || rawIds.isEmpty()) {
            return List.of();
        }
        List<Long> distinct = rawIds.stream().filter(Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            return List.of();
        }
        // 只接受来源就是本日记（或尚无来源）的经验；勾别的日记的经验卡在这里被静默过滤
        return experienceMapper.selectList(Wrappers.<Experience>lambdaQuery()
                        .eq(Experience::getUserId, CurrentUser.id())
                        .in(Experience::getId, distinct)
                        .and(w -> w.eq(Experience::getDiaryId, diaryId).or().isNull(Experience::getDiaryId)))
                .stream().map(Experience::getId).toList();
    }

    private List<Long> ownedKnowledgeIds(List<Long> rawIds) {
        if (rawIds == null || rawIds.isEmpty()) {
            return List.of();
        }
        List<Long> distinct = rawIds.stream().filter(Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            return List.of();
        }
        return knowledgeMapper.selectList(Wrappers.<Knowledge>lambdaQuery()
                        .eq(Knowledge::getUserId, CurrentUser.id())
                        .in(Knowledge::getId, distinct))
                .stream().map(Knowledge::getId).toList();
    }

    /** 标签名包含关键词的日记 id（标签存关联表，主表 LIKE 覆盖不到，关键词检索单独接入）。 */
    private List<Long> diaryIdsByTagNameLike(String keyword) {
        List<Tag> tags = tagMapper.selectList(Wrappers.<Tag>lambdaQuery().like(Tag::getName, keyword));
        if (tags.isEmpty()) {
            return List.of();
        }
        return diaryTagMapper.selectList(Wrappers.<DiaryTag>lambdaQuery()
                        .in(DiaryTag::getTagId, tags.stream().map(Tag::getId).toList()))
                .stream().map(DiaryTag::getDiaryId).distinct().toList();
    }

    /**
     * 按标签名集合查日记 id（当前用户的日记范围内），多标签为 AND 语义：
     * 返回同时包含全部选中标签的日记；任一标签无记录则返回空。
     */    private List<Long> diaryIdsByTags(List<String> tagNames) {
        if (tagNames.isEmpty()) {
            return List.of();
        }
        List<Tag> tags = tagMapper.selectList(Wrappers.<Tag>lambdaQuery().in(Tag::getName, tagNames));
        if (tags.size() < tagNames.size()) {
            // 有标签根本不存在，交集必然为空
            return List.of();
        }
        List<Long> diaryIds = diaryMapper.selectList(Wrappers.<Diary>lambdaQuery()
                        .eq(Diary::getUserId, CurrentUser.id())
                        .select(Diary::getId))
                .stream().map(Diary::getId).toList();
        if (diaryIds.isEmpty()) {
            return List.of();
        }
        List<Long> tagIds = tags.stream().map(Tag::getId).toList();
        Map<Long, Set<Long>> diaryIdsByTagId = diaryTagMapper.selectList(Wrappers.<DiaryTag>lambdaQuery()
                        .in(DiaryTag::getTagId, tagIds)
                        .in(DiaryTag::getDiaryId, diaryIds))
                .stream()
                .collect(Collectors.groupingBy(DiaryTag::getTagId,
                        Collectors.mapping(DiaryTag::getDiaryId, Collectors.toSet())));
        Set<Long> intersection = null;
        for (Long tagId : tagIds) {
            Set<Long> ids = diaryIdsByTagId.getOrDefault(tagId, Set.of());
            if (intersection == null) {
                intersection = new HashSet<>(ids);
            } else {
                intersection.retainAll(ids);
            }
            if (intersection.isEmpty()) {
                return List.of();
            }
        }
        return new ArrayList<>(intersection);
    }

    private Map<Long, List<String>> loadTagNames(List<Long> diaryIds) {
        if (diaryIds.isEmpty()) {
            return Map.of();
        }
        List<DiaryTag> relations = diaryTagMapper.selectList(
                Wrappers.<DiaryTag>lambdaQuery().in(DiaryTag::getDiaryId, diaryIds));
        if (relations.isEmpty()) {
            return Map.of();
        }
        List<Long> tagIds = relations.stream().map(DiaryTag::getTagId).distinct().toList();
        Map<Long, String> nameById = tagMapper.selectByIds(tagIds).stream()
                .collect(Collectors.toMap(Tag::getId, Tag::getName));
        Map<Long, List<String>> result = new LinkedHashMap<>();
        for (DiaryTag relation : relations) {
            String name = nameById.get(relation.getTagId());
            if (name != null) {
                result.computeIfAbsent(relation.getDiaryId(), key -> new ArrayList<>()).add(name);
            }
        }
        return result;
    }

    private DiaryDetailVO toDetail(Diary diary, List<String> tags) {
        List<Long> experienceIds = loadExperienceIds(List.of(diary.getId())).getOrDefault(diary.getId(), List.of());
        List<Long> knowledgeIds = loadKnowledgeIds(List.of(diary.getId())).getOrDefault(diary.getId(), List.of());
        List<Long> relatedDiaryIds = loadRelatedDiaryIds(List.of(diary.getId())).getOrDefault(diary.getId(), List.of());
        DiaryDetailVO vo = new DiaryDetailVO();
        vo.setId(diary.getId());
        vo.setTitle(diary.getTitle());
        vo.setDate(diary.getDiaryDate());
        vo.setOrigin(diary.getOrigin());
        vo.setSummary(diary.getSummary());
        vo.setContent(diary.getContent());
        vo.setTags(tags);
        vo.setVisibility(PRIVATE);
        vo.setExperienceCount(experienceIds.size());
        vo.setKnowledgeCount(knowledgeIds.size());
        vo.setExperienceIds(experienceIds);
        vo.setKnowledgeIds(knowledgeIds);
        vo.setRelatedDiaryIds(relatedDiaryIds);
        vo.setCreatedAt(diary.getCreatedAt());
        vo.setUpdatedAt(diary.getUpdatedAt());
        return vo;
    }

    private DiaryListItemVO toListItem(Diary diary, List<String> tags) {
        List<Long> experienceIds = loadExperienceIds(List.of(diary.getId())).getOrDefault(diary.getId(), List.of());
        List<Long> knowledgeIds = loadKnowledgeIds(List.of(diary.getId())).getOrDefault(diary.getId(), List.of());
        List<Long> relatedDiaryIds = loadRelatedDiaryIds(List.of(diary.getId())).getOrDefault(diary.getId(), List.of());
        DiaryListItemVO vo = new DiaryListItemVO();
        vo.setId(diary.getId());
        vo.setTitle(diary.getTitle());
        vo.setDate(diary.getDiaryDate());
        vo.setOrigin(diary.getOrigin());
        vo.setSummary(diary.getSummary());
        vo.setTags(tags);
        vo.setVisibility(PRIVATE);
        vo.setExperienceCount(experienceIds.size());
        vo.setKnowledgeCount(knowledgeIds.size());
        vo.setExperienceIds(experienceIds);
        vo.setKnowledgeIds(knowledgeIds);
        vo.setRelatedDiaryIds(relatedDiaryIds);
        vo.setCreatedAt(diary.getCreatedAt());
        return vo;
    }

    private Map<Long, List<Long>> loadExperienceIds(List<Long> diaryIds) {
        if (diaryIds.isEmpty()) {
            return Map.of();
        }
        List<DiaryExperience> relations = diaryExperienceMapper.selectList(
                Wrappers.<DiaryExperience>lambdaQuery().in(DiaryExperience::getDiaryId, diaryIds));
        Map<Long, List<Long>> result = new LinkedHashMap<>();
        for (DiaryExperience relation : relations) {
            result.computeIfAbsent(relation.getDiaryId(), key -> new ArrayList<>()).add(relation.getExperienceId());
        }
        return result;
    }

    private Map<Long, List<Long>> loadKnowledgeIds(List<Long> diaryIds) {
        if (diaryIds.isEmpty()) {
            return Map.of();
        }
        List<DiaryKnowledge> relations = diaryKnowledgeMapper.selectList(
                Wrappers.<DiaryKnowledge>lambdaQuery().in(DiaryKnowledge::getDiaryId, diaryIds));
        Map<Long, List<Long>> result = new LinkedHashMap<>();
        for (DiaryKnowledge relation : relations) {
            result.computeIfAbsent(relation.getDiaryId(), key -> new ArrayList<>()).add(relation.getKnowledgeId());
        }
        return result;
    }

    private Map<Long, List<Long>> loadRelatedDiaryIds(List<Long> diaryIds) {
        if (diaryIds.isEmpty()) {
            return Map.of();
        }
        List<DiaryDiary> relations = diaryDiaryMapper.selectList(
                Wrappers.<DiaryDiary>lambdaQuery().in(DiaryDiary::getDiaryId, diaryIds));
        Map<Long, List<Long>> result = new LinkedHashMap<>();
        for (DiaryDiary relation : relations) {
            result.computeIfAbsent(relation.getDiaryId(), key -> new ArrayList<>()).add(relation.getRelatedDiaryId());
        }
        return result;
    }
}

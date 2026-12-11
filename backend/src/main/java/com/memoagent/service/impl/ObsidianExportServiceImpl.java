package com.memoagent.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.memoagent.common.CurrentUser;
import com.memoagent.entity.Diary;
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
import com.memoagent.obsidian.Digests;
import com.memoagent.obsidian.MarkdownRenderer;
import com.memoagent.obsidian.ObsidianPaths;
import com.memoagent.obsidian.ObsidianVaultLocator;
import com.memoagent.obsidian.RenderedNote;
import com.memoagent.service.ObsidianExportService;
import com.memoagent.vo.ObsidianNoteVO;
import com.memoagent.vo.ObsidianPreviewVO;
import com.memoagent.vo.ObsidianVaultVO;
import com.memoagent.vo.ObsidianWriteResultVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 单向导出实现：读库 → 渲染 Markdown → 三种取用方式（zip 下载 / JSON 给浏览器 / 直接写本机 Vault）。
 *
 * 渲染保持无状态（同一份数据渲染两次结果完全一致）；写盘是额外的最后一步：
 * 目标 Vault 从 obsidian.json 探测，只往该 Vault 下的 MemoAgent/ 子目录写，
 * 逐字节比对磁盘内容决定是否跳过，不保存「上次写到哪」这类状态。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ObsidianExportServiceImpl implements ObsidianExportService {

    private static final String ROOT = "MemoAgent";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /** graph.json 的合并/序列化器。 */
    private static final ObjectMapper GRAPH_MAPPER = new ObjectMapper();

    /**
     * MemoAgent 托管的图谱分组查询前缀。与 MarkdownRenderer、插件 main.js 三处保持一致：
     * 合并 graph.json 时只替换命中这些前缀的分组，用户在图谱里手动配置的其它分组原样保留。
     */
    private static final String[] MANAGED_QUERY_PREFIXES = MarkdownRenderer.MANAGED_QUERY_PREFIXES;

    private final DiaryMapper diaryMapper;
    private final ExperienceMapper experienceMapper;
    private final KnowledgeMapper knowledgeMapper;
    private final TagMapper tagMapper;
    private final DiaryTagMapper diaryTagMapper;
    private final ExperienceTagMapper experienceTagMapper;
    private final KnowledgeTagMapper knowledgeTagMapper;
    private final DiaryExperienceMapper diaryExperienceMapper;
    private final DiaryKnowledgeMapper diaryKnowledgeMapper;
    private final ExperienceKnowledgeMapper experienceKnowledgeMapper;
    private final KnowledgeRelatedMapper knowledgeRelatedMapper;
    private final DiaryDiaryMapper diaryDiaryMapper;

    @Override
    public ObsidianPreviewVO preview() {
        Long userId = CurrentUser.id();
        ObsidianPreviewVO vo = new ObsidianPreviewVO();
        vo.setDiaries(Math.toIntExact(diaryMapper.selectCount(
                Wrappers.<Diary>lambdaQuery().eq(Diary::getUserId, userId))));
        vo.setExperiences(Math.toIntExact(experienceMapper.selectCount(
                Wrappers.<Experience>lambdaQuery().eq(Experience::getUserId, userId))));
        vo.setKnowledge(Math.toIntExact(knowledgeMapper.selectCount(
                Wrappers.<Knowledge>lambdaQuery().eq(Knowledge::getUserId, userId))));
        // 只算资产篇数：README.md 是导出说明页，不占"篇"，否则界面上的分项加起来对不上总数
        vo.setTotal(vo.getDiaries() + vo.getExperiences() + vo.getKnowledge());
        return vo;
    }

    /** 全部笔记的渲染结果（含 README），带资产元信息供导入任务使用。 */
    @Override
    public List<RenderedNote> render() {
        Long userId = CurrentUser.id();
        List<Diary> diaries = diaryMapper.selectList(Wrappers.<Diary>lambdaQuery()
                .eq(Diary::getUserId, userId)
                .orderByAsc(Diary::getDiaryDate)
                .orderByAsc(Diary::getId));
        List<Experience> experiences = experienceMapper.selectList(Wrappers.<Experience>lambdaQuery()
                .eq(Experience::getUserId, userId)
                .orderByAsc(Experience::getId));
        List<Knowledge> knowledgeList = knowledgeMapper.selectList(Wrappers.<Knowledge>lambdaQuery()
                .eq(Knowledge::getUserId, userId)
                .orderByAsc(Knowledge::getId));

        Map<Long, String> tagNameById = tagMapper.selectList(null).stream()
                .collect(Collectors.toMap(Tag::getId, Tag::getName, (first, second) -> first));

        List<Long> diaryIds = diaries.stream().map(Diary::getId).toList();
        List<Long> experienceIds = experiences.stream().map(Experience::getId).toList();
        List<Long> knowledgeIds = knowledgeList.stream().map(Knowledge::getId).toList();

        Map<Long, List<String>> diaryTags = groupTags(
                diaryIds.isEmpty() ? List.of() : diaryTagMapper.selectList(
                        Wrappers.<DiaryTag>lambdaQuery().in(DiaryTag::getDiaryId, diaryIds)),
                DiaryTag::getDiaryId, DiaryTag::getTagId, tagNameById);
        Map<Long, List<String>> experienceTags = groupTags(
                experienceIds.isEmpty() ? List.of() : experienceTagMapper.selectList(
                        Wrappers.<ExperienceTag>lambdaQuery().in(ExperienceTag::getExperienceId, experienceIds)),
                ExperienceTag::getExperienceId, ExperienceTag::getTagId, tagNameById);
        Map<Long, List<String>> knowledgeTags = groupTags(
                knowledgeIds.isEmpty() ? List.of() : knowledgeTagMapper.selectList(
                        Wrappers.<KnowledgeTag>lambdaQuery().in(KnowledgeTag::getKnowledgeId, knowledgeIds)),
                KnowledgeTag::getKnowledgeId, KnowledgeTag::getTagId, tagNameById);

        Map<Long, List<Long>> diaryExperiences = groupIds(
                diaryIds.isEmpty() ? List.of() : diaryExperienceMapper.selectList(
                        Wrappers.<DiaryExperience>lambdaQuery().in(DiaryExperience::getDiaryId, diaryIds)),
                DiaryExperience::getDiaryId, DiaryExperience::getExperienceId);
        Map<Long, List<Long>> diaryKnowledge = groupIds(
                diaryIds.isEmpty() ? List.of() : diaryKnowledgeMapper.selectList(
                        Wrappers.<DiaryKnowledge>lambdaQuery().in(DiaryKnowledge::getDiaryId, diaryIds)),
                DiaryKnowledge::getDiaryId, DiaryKnowledge::getKnowledgeId);
        Map<Long, List<Long>> experienceKnowledge = groupIds(
                experienceIds.isEmpty() ? List.of() : experienceKnowledgeMapper.selectList(
                        Wrappers.<ExperienceKnowledge>lambdaQuery()
                                .in(ExperienceKnowledge::getExperienceId, experienceIds)),
                ExperienceKnowledge::getExperienceId, ExperienceKnowledge::getKnowledgeId);
        Map<Long, List<Long>> knowledgeRelated = groupIds(
                knowledgeIds.isEmpty() ? List.of() : knowledgeRelatedMapper.selectList(
                        Wrappers.<KnowledgeRelated>lambdaQuery()
                                .in(KnowledgeRelated::getKnowledgeId, knowledgeIds)),
                KnowledgeRelated::getKnowledgeId, KnowledgeRelated::getRelatedId);
        // 日记—日记关联双向成链：A 关联 B，两边笔记都互相链接
        Map<Long, List<Long>> diaryRelated = new LinkedHashMap<>();
        if (!diaryIds.isEmpty()) {
            for (DiaryDiary link : diaryDiaryMapper.selectList(
                    Wrappers.<DiaryDiary>lambdaQuery())) {
                if (!diaryIds.contains(link.getDiaryId()) || !diaryIds.contains(link.getRelatedDiaryId())) {
                    continue;
                }
                diaryRelated.computeIfAbsent(link.getDiaryId(), key -> new ArrayList<>()).add(link.getRelatedDiaryId());
                diaryRelated.computeIfAbsent(link.getRelatedDiaryId(), key -> new ArrayList<>()).add(link.getDiaryId());
            }
        }

        // 领域集合：枢纽笔记与图谱配色都用它（空白领域归入「未分类」，保证每条资产都有归属）
        Set<String> domains = new TreeSet<>();
        for (Experience experience : experiences) {
            domains.add(domainOf(experience.getDomain()));
        }
        for (Knowledge knowledge : knowledgeList) {
            domains.add(domainOf(knowledge.getDomain()));
        }

        // 第零步：领域枢纽名先入册——[[..]] 全库范围解析，枢纽与资产同名会歧义，先到先得
        Set<String> used = new HashSet<>();
        Map<String, String> hubNames = new LinkedHashMap<>();
        for (String domain : domains) {
            hubNames.put(domain, register(used, fileNameOf(domain, "领域"), 0L));
        }

        // 第一步：先定文件名。双链必须写目标笔记的文件名，所以渲染前得先有完整映射。
        // 全局去重（跨目录也算），因为 Obsidian 的 [[...]] 是全库范围解析，同名笔记会歧义。
        Map<Long, String> diaryNames = new LinkedHashMap<>();
        for (Diary diary : diaries) {
            String prefix = diary.getDiaryDate() == null ? "" : DATE.format(diary.getDiaryDate()) + " ";
            String base = prefix + fileNameOf(diary.getTitle(), "日记");
            diaryNames.put(diary.getId(), register(used, base, diary.getId()));
        }
        Map<Long, String> experienceNames = new LinkedHashMap<>();
        for (Experience experience : experiences) {
            experienceNames.put(experience.getId(),
                    register(used, fileNameOf(experience.getTitle(), "经验"), experience.getId()));
        }
        Map<Long, String> knowledgeNames = new LinkedHashMap<>();
        for (Knowledge knowledge : knowledgeList) {
            knowledgeNames.put(knowledge.getId(),
                    register(used, fileNameOf(knowledge.getTitle(), "知识"), knowledge.getId()));
        }

        // 第二步：渲染。双链用上一步的名字，链接目标不存在时直接丢弃（空链接在 Obsidian 里是噪音）。
        List<RenderedNote> notes = new ArrayList<>();
        notes.add(note(ROOT + "/README.md", MarkdownRenderer.readme(
                LocalDateTime.now(), diaries.size(), experiences.size(), knowledgeList.size()), "readme", null));
        // 配色片段：Obsidian 原生不给笔记着色，靠 .obsidian/snippets/ 里的 CSS 给目录与类型标签着色
        notes.add(note(ObsidianPaths.SNIPPET_PATH, MarkdownRenderer.colorsCss(), "snippet", null));
        // 图谱配色：图谱是 canvas 渲染，CSS 管不到节点，走 graph.json 的 colorGroups 颜色分组
        notes.add(note(ObsidianPaths.GRAPH_PATH, MarkdownRenderer.graphColorGroups(), "graph", null));

        for (Diary diary : diaries) {
            String content = MarkdownRenderer.diary(diary,
                    diaryTags.get(diary.getId()),
                    links(diaryExperiences.get(diary.getId()), experienceNames),
                    links(diaryKnowledge.get(diary.getId()), knowledgeNames),
                    links(diaryRelated.get(diary.getId()), diaryNames));
            notes.add(note(ROOT + "/Diary/" + diaryNames.get(diary.getId()) + ".md", content, "diary", diary.getId()));
        }
        for (Experience experience : experiences) {
            String diaryLink = MarkdownRenderer.link(diaryNames.get(experience.getDiaryId()));
            String content = MarkdownRenderer.experience(experience,
                    experienceTags.get(experience.getId()),
                    diaryLink,
                    links(experienceKnowledge.get(experience.getId()), knowledgeNames));
            notes.add(note(ROOT + "/Experience/" + experienceNames.get(experience.getId()) + ".md", content,
                    "experience", experience.getId()));
        }
        for (Knowledge knowledge : knowledgeList) {
            String content = MarkdownRenderer.knowledge(knowledge,
                    knowledgeTags.get(knowledge.getId()),
                    links(knowledgeRelated.get(knowledge.getId()), knowledgeNames));
            notes.add(note(ROOT + "/Knowledge/" + knowledgeNames.get(knowledge.getId()) + ".md", content,
                    "knowledge", knowledge.getId()));
        }

        // 领域枢纽笔记：该领域的经验/知识链接汇聚到一篇，Obsidian 图谱里形成「领域中心」；
        // 日记只连经验、枢纽连线最多，力导向布局自然形成「领域居中、日记最外圈」的辐射拓扑
        Map<String, List<String>> hubExperienceLinks = new LinkedHashMap<>();
        for (Experience experience : experiences) {
            String link = MarkdownRenderer.link(experienceNames.get(experience.getId()));
            if (link != null) {
                hubExperienceLinks.computeIfAbsent(domainOf(experience.getDomain()), key -> new ArrayList<>()).add(link);
            }
        }
        Map<String, List<String>> hubKnowledgeLinks = new LinkedHashMap<>();
        for (Knowledge knowledge : knowledgeList) {
            String link = MarkdownRenderer.link(knowledgeNames.get(knowledge.getId()));
            if (link != null) {
                hubKnowledgeLinks.computeIfAbsent(domainOf(knowledge.getDomain()), key -> new ArrayList<>()).add(link);
            }
        }
        for (String domain : domains) {
            notes.add(note(ROOT + "/领域/" + hubNames.get(domain) + ".md",
                    MarkdownRenderer.domainHub(domain,
                            hubExperienceLinks.getOrDefault(domain, List.of()),
                            hubKnowledgeLinks.getOrDefault(domain, List.of())),
                    "domain", null));
        }
        return notes;
    }

    @Override
    public List<ObsidianNoteVO> notes() {
        return render().stream().map(item -> {
            ObsidianNoteVO vo = new ObsidianNoteVO();
            vo.setPath(item.path());
            vo.setContent(item.content());
            vo.setHash(item.hash());
            return vo;
        }).toList();
    }

    @Override
    public byte[] zip() {
        List<ObsidianNoteVO> notes = notes();
        try (ByteArrayOutputStream buffer = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(buffer, StandardCharsets.UTF_8)) {
            zip.setLevel(Deflater.DEFAULT_COMPRESSION);
        for (ObsidianNoteVO item : notes) {
            if (ObsidianPaths.GRAPH_PATH.equals(item.getPath())) {
                // 图谱配色必须与用户现有 graph.json 合并；zip 是手动放置的通道，整体覆盖会毁掉用户的图谱设置，不进包
                continue;
            }
            zip.putNextEntry(new ZipEntry(item.getPath()));
                zip.write(item.getContent().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            zip.finish();
            log.info("Obsidian 导出完成：{} 篇，{} KB", notes.size(), buffer.size() / 1024);
            return buffer.toByteArray();
        } catch (IOException exception) {
            throw new IllegalStateException("导出包生成失败", exception);
        }
    }

    @Override
    public ObsidianVaultVO vault() {
        ObsidianVaultLocator.Result result = ObsidianVaultLocator.locate();
        ObsidianVaultVO vo = new ObsidianVaultVO();
        vo.setConfigFile(result.configFile() == null ? "" : result.configFile().toString());
        vo.setMessage(result.message());
        ObsidianVaultLocator.Option current = result.current();
        vo.setFound(current != null);
        if (current != null) {
            vo.setPath(current.path());
            vo.setName(current.name());
        }
        for (ObsidianVaultLocator.Option option : result.options()) {
            ObsidianVaultVO.Option item = new ObsidianVaultVO.Option();
            item.setPath(option.path());
            item.setName(option.name());
            item.setCurrent(option.current());
            vo.getCandidates().add(item);
        }
        return vo;
    }

    @Override
    public ObsidianWriteResultVO writeToVault(String vaultPath) {
        Path vault = resolveVault(vaultPath);
        Path root = vault.resolve(ROOT).normalize();
        List<ObsidianNoteVO> items = notes();

        ObsidianWriteResultVO result = new ObsidianWriteResultVO();
        result.setVaultPath(vault.toString());
        result.setFolder(ROOT);
        result.setTotal(items.size());

        String firstError = null;
        boolean graphChanged = false;
        for (ObsidianNoteVO item : items) {
            Path target;
            if (item.getPath().startsWith(ROOT + "/")) {
                target = root.resolve(item.getPath().substring(ROOT.length() + 1)).normalize();
            } else {
                // 白名单路径（.obsidian/ 下的配置文件）属于 Vault 级配置，相对 Vault 根落盘
                target = vault.resolve(item.getPath()).normalize();
            }
            if (!target.startsWith(vault)) {
                // 渲染产物里出现越界路径说明有 bug，整单拒绝，绝不写到 Vault 外面
                throw new IllegalStateException("导出路径越界：" + item.getPath());
            }
            try {
                boolean written;
                if (ObsidianPaths.GRAPH_PATH.equals(item.getPath())) {
                    // graph.json 是 Obsidian 的设置文件，只能合并不能覆盖
                    written = mergeGraphGroups(vault, item.getContent());
                    graphChanged |= written;
                } else {
                    written = writeIfChanged(target, item.getContent());
                }
                if (written) {
                    result.setWritten(result.getWritten() + 1);
                } else {
                    result.setSkipped(result.getSkipped() + 1);
                }
            } catch (IOException exception) {
                // 单篇失败不中断整批：其余笔记照写，最后把失败数报给用户
                log.warn("写入笔记失败：{}", target, exception);
                result.setFailed(result.getFailed() + 1);
                if (firstError == null) {
                    firstError = exception.getMessage();
                }
            }
        }
        if (result.getFailed() > 0) {
            result.setMessage(result.getFailed() + " 篇写入失败" + (firstError == null ? "" : "：" + firstError));
        }
        if (graphChanged) {
            // Obsidian 运行中把 graph.json 缓存在内存里，关闭时会整体写回——不重载的话这次配色会被旧配置冲掉
            result.setMessage((result.getMessage() == null || result.getMessage().isEmpty()
                    ? "" : result.getMessage() + "；") + "图谱配色已更新，重载 Obsidian 后生效");
        }
        log.info("Obsidian 写入 {}：写 {} / 跳过 {} / 失败 {}",
                vault, result.getWritten(), result.getSkipped(), result.getFailed());
        return result;
    }

    /**
     * 确定写入目标 Vault。两条硬校验，缺一不可：
     * 1. 路径必须出自 obsidian.json 的登记表——否则这个接口就成了「往本机任意路径写文件」；
     * 2. 目标必须真的含 .obsidian 目录——避免 path 被改坏时把一堆 md 撒进普通文件夹。
     */
    private Path resolveVault(String requestedPath) {
        ObsidianVaultLocator.Result located = ObsidianVaultLocator.locate();
        Path vault;
        if (StringUtils.hasText(requestedPath)) {
            Path wanted = normalize(requestedPath);
            boolean known = located.options().stream()
                    .map(option -> normalize(option.path()))
                    .anyMatch(wanted::equals);
            if (!known) {
                throw BusinessException.badRequest("只能写入 obsidian.json 里登记过的 Vault，收到：" + requestedPath);
            }
            vault = wanted;
        } else {
            ObsidianVaultLocator.Option current = located.current();
            if (current == null) {
                throw BusinessException.badRequest(StringUtils.hasText(located.message())
                        ? located.message() : "未识别到 Obsidian Vault");
            }
            vault = normalize(current.path());
        }
        if (!Files.isDirectory(vault)) {
            throw BusinessException.badRequest("Vault 目录不存在：" + vault);
        }
        if (!Files.isDirectory(vault.resolve(".obsidian"))) {
            throw BusinessException.badRequest("该目录不像 Obsidian Vault（缺少 .obsidian）：" + vault);
        }
        return vault;
    }

    private Path normalize(String value) {
        try {
            return Path.of(value).toAbsolutePath().normalize();
        } catch (InvalidPathException exception) {
            throw BusinessException.badRequest("路径不合法：" + value);
        }
    }

    /**
     * 把 MemoAgent 生成的图谱分组合并进 Vault 现有 graph.json：
     * 先剔除上一轮的托管分组，再前置新分组（图谱分组先匹配先生效，放最前才能压过用户通用分组），
     * 用户手动配置的其它分组原样保留。graph.json 缺失时从零创建。
     * 返回 true 表示文件真的变了。
     */
    private boolean mergeGraphGroups(Path vault, String incomingJson) throws IOException {
        Path graphFile = vault.resolve(".obsidian").resolve("graph.json");
        try {
            JsonNode incoming = GRAPH_MAPPER.readTree(incomingJson);
            if (!(incoming instanceof ArrayNode incomingGroups)) {
                log.warn("图谱配色产物不是数组，跳过合并");
                return false;
            }
            ObjectNode root;
            if (Files.isRegularFile(graphFile)) {
                JsonNode parsed = GRAPH_MAPPER.readTree(Files.readAllBytes(graphFile));
                if (!(parsed instanceof ObjectNode objectNode)) {
                    // 图谱配置损坏/非对象：宁可跳过也不能拿半份数据覆盖
                    log.warn("graph.json 不是 JSON 对象，跳过图谱配色合并：{}", graphFile);
                    return false;
                }
                root = objectNode;
            } else {
                root = GRAPH_MAPPER.createObjectNode();
            }

            List<JsonNode> kept = new ArrayList<>();
            JsonNode existing = root.get("colorGroups");
            if (existing != null && existing.isArray()) {
                for (JsonNode group : existing) {
                    if (!isManagedQuery(group)) {
                        kept.add(group);
                    }
                }
            }
            ArrayNode groups = GRAPH_MAPPER.createArrayNode();
            groups.addAll(incomingGroups);
            kept.forEach(groups::add);
            root.set("colorGroups", groups);
            return writeIfChanged(graphFile, GRAPH_MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(root));
        } catch (JsonProcessingException exception) {
            log.warn("图谱配色合并失败，已跳过：{}", exception.getMessage());
            return false;
        }
    }

    /** 分组的 query 命中任一托管前缀，就视为 MemoAgent 生成的、可以被替换的分组。 */
    private boolean isManagedQuery(JsonNode group) {
        JsonNode query = group == null ? null : group.get("query");
        if (query == null || !query.isTextual()) {
            return false;
        }
        String value = query.asText();
        for (String prefix : MANAGED_QUERY_PREFIXES) {
            if (value.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /** 空白领域归入「未分类」，与项目图谱的织网语义一致。 */
    private static final String UNCLASSIFIED = "未分类";

    private static String domainOf(String domain) {
        return domain == null || domain.isBlank() ? UNCLASSIFIED : domain.trim();
    }

    /** 内容与磁盘逐字节一致就跳过；返回 true 表示这次真的写了。 */
    private boolean writeIfChanged(Path target, String content) throws IOException {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        if (Files.isRegularFile(target) && Arrays.equals(Files.readAllBytes(target), bytes)) {
            return false;
        }
        Files.createDirectories(target.getParent());
        // 先写 .tmp 再换名：Obsidian 的文件监听只会看到完整文件，不会读到写了一半的内容
        Path temporary = target.resolveSibling(target.getFileName() + ".tmp");
        Files.write(temporary, bytes);
        try {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException | UnsupportedOperationException exception) {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return true;
    }

    private <T> Map<Long, List<String>> groupTags(List<T> relations,
                                                  Function<T, Long> owner,
                                                  Function<T, Long> tagId,
                                                  Map<Long, String> tagNameById) {
        Map<Long, List<String>> result = new LinkedHashMap<>();
        for (T relation : relations) {
            String name = tagNameById.get(tagId.apply(relation));
            if (name != null) {
                result.computeIfAbsent(owner.apply(relation), key -> new ArrayList<>()).add(name);
            }
        }
        return result;
    }

    private <T> Map<Long, List<Long>> groupIds(List<T> relations,
                                               Function<T, Long> owner,
                                               Function<T, Long> target) {
        Map<Long, List<Long>> result = new LinkedHashMap<>();
        for (T relation : relations) {
            Long targetId = target.apply(relation);
            if (targetId != null) {
                result.computeIfAbsent(owner.apply(relation), key -> new ArrayList<>()).add(targetId);
            }
        }
        return result;
    }

    private List<String> links(List<Long> ids, Map<Long, String> names) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        List<String> links = new ArrayList<>();
        for (Long id : ids) {
            String link = MarkdownRenderer.link(names.get(id));
            if (link != null) {
                links.add(link);
            }
        }
        return links;
    }

    private String fileNameOf(String title, String fallback) {
        String name = MarkdownRenderer.safeFileName(title);
        return name.isEmpty() ? fallback : name;
    }

    /**
     * 注册文件名并去重。先按原名，冲突时追加 id 后缀——保证双链指向的名字在全库唯一。
     * 用 toLowerCase 比较：Windows / macOS 默认文件系统大小写不敏感，Obsidian 也会视为同名。
     */
    private String register(Set<String> used, String base, Long id) {
        String candidate = base;
        int suffix = 1;
        while (!used.add(candidate.toLowerCase())) {
            suffix++;
            candidate = base + " (" + id + (suffix > 2 ? "-" + suffix : "") + ")";
        }
        return candidate;
    }

    private RenderedNote note(String path, String content, String assetType, Long assetId) {
        return new RenderedNote(path, content, Digests.contentHash(content), assetType, assetId);
    }
}

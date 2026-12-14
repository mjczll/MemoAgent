package com.memoagent.obsidian;

import com.memoagent.entity.Diary;
import com.memoagent.entity.Experience;
import com.memoagent.entity.Knowledge;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 资产 → Obsidian Markdown 的纯函数渲染器：不查库、不写盘，只负责文本成型。
 *
 * 三条硬约束（决定导出的笔记在 Obsidian 里能不能正确工作）：
 * 1. 双链文本必须等于目标笔记的**文件名**（不含 .md），否则 Obsidian 解析不出链接；
 * 2. frontmatter 的字符串值统一双引号包裹并转义，避免标题里的冒号破坏 YAML；
 * 3. 文件名剔除 Windows/Obsidian 非法字符，且长度受限，重名由调用方追加 id 去重。
 */
public final class MarkdownRenderer {

    /** Obsidian 里按日期检索日记用，格式与 frontmatter 的 date 一致 */
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    /** Windows 文件名保留字符 + Obsidian 双链里会产生歧义的字符 */
    private static final String ILLEGAL = "[\\\\/:*?\"<>|#^\\[\\]]";
    private static final int FILE_NAME_MAX = 60;

    private MarkdownRenderer() {
    }

    /** 日记：正文 + 关联的经验 / 知识 / 相关日记双链。fileName 用于自引用锚点，便于从 Vault 反向跳回。 */
    public static String diary(Diary diary, List<String> tags,
                               List<String> experienceLinks, List<String> knowledgeLinks,
                               List<String> relatedDiaryLinks) {
        List<String> allTags = new ArrayList<>();
        // 类型/领域机器标签：Obsidian 标签面板可按层级浏览、搜索可按 tag 筛，是类型与领域在 Vault 里唯一的可见入口
        allTags.add("类型/日记");
        if (tags != null) {
            allTags.addAll(tags);
        }
        List<String> lines = new ArrayList<>();
        lines.add("---");
        lines.add("type: diary");
        lines.add("date: " + (diary.getDiaryDate() == null ? "" : DATE.format(diary.getDiaryDate())));
        lines.add("origin: " + quote(origin(diary.getOrigin())));
        lines.add("memoagent-id: " + diary.getId());
        lines.add("created: " + quote(format(diary.getCreatedAt())));
        lines.add("updated: " + quote(format(diary.getUpdatedAt())));
        lines.addAll(tagLines(allTags));
        lines.add("---");
        lines.add("");
        lines.add("# " + oneLine(diary.getTitle()));
        lines.add("");
        if (StringUtils.hasText(diary.getSummary())) {
            lines.add("> " + oneLine(diary.getSummary()));
            lines.add("");
        }
        lines.add(block(diary.getContent()));
        appendLinks(lines, "这次沉淀出的经验", experienceLinks);
        appendLinks(lines, "关联的知识", knowledgeLinks);
        appendLinks(lines, "关联的日记", relatedDiaryLinks);
        return String.join("\n", lines);
    }

    /** 经验：问题 / 原因 / 方案 / 经验四段，外链来源日记与相关知识。 */
    public static String experience(Experience experience, List<String> tags,
                                    String diaryLink, List<String> knowledgeLinks) {
        List<String> allTags = new ArrayList<>();
        allTags.add("类型/经验");
        if (StringUtils.hasText(experience.getDomain())) {
            allTags.add("领域/" + experience.getDomain().trim());
        }
        if (tags != null) {
            allTags.addAll(tags);
        }
        List<String> lines = new ArrayList<>();
        lines.add("---");
        lines.add("type: experience");
        lines.add("domain: " + quote(experience.getDomain()));
        lines.add("memoagent-id: " + experience.getId());
        lines.add("created: " + quote(format(experience.getCreatedAt())));
        lines.add("updated: " + quote(format(experience.getUpdatedAt())));
        lines.addAll(tagLines(allTags));
        lines.add("---");
        lines.add("");
        lines.add("# " + oneLine(experience.getTitle()));
        lines.add("");
        section(lines, "问题", experience.getProblem());
        section(lines, "原因", experience.getCause());
        section(lines, "解决方案", experience.getSolution());
        section(lines, "经验", experience.getLesson());
        if (StringUtils.hasText(diaryLink)) {
            appendLinks(lines, "来源日记", List.of(diaryLink));
        }
        appendLinks(lines, "关联的知识", knowledgeLinks);
        return String.join("\n", lines);
    }

    /** 知识：摘要 + 正文 + 相关知识双链。 */
    public static String knowledge(Knowledge knowledge, List<String> tags, List<String> relatedLinks) {
        List<String> allTags = new ArrayList<>();
        allTags.add("类型/知识");
        if (StringUtils.hasText(knowledge.getDomain())) {
            allTags.add("领域/" + knowledge.getDomain().trim());
        }
        if (tags != null) {
            allTags.addAll(tags);
        }
        List<String> lines = new ArrayList<>();
        lines.add("---");
        lines.add("type: knowledge");
        lines.add("category: " + quote(knowledge.getCategory()));
        lines.add("domain: " + quote(knowledge.getDomain()));
        lines.add("mastery: " + quote(knowledge.getMastery()));
        lines.add("memoagent-id: " + knowledge.getId());
        lines.add("created: " + quote(format(knowledge.getCreatedAt())));
        lines.add("updated: " + quote(format(knowledge.getUpdatedAt())));
        lines.addAll(tagLines(allTags));
        lines.add("---");
        lines.add("");
        lines.add("# " + oneLine(knowledge.getTitle()));
        lines.add("");
        if (StringUtils.hasText(knowledge.getSummary())) {
            lines.add("> " + oneLine(knowledge.getSummary()));
            lines.add("");
        }
        lines.add(block(knowledge.getContent()));
        appendLinks(lines, "相关知识", relatedLinks);
        return lines.size() > 0 ? String.join("\n", lines) : "";
    }

    /**
     * 文件名安全化：剔除非法字符、压缩空白、截断到 60 字。
     * 返回空串表示标题没有可用字符，由调用方退化到 id。
     */
    public static String safeFileName(String title) {
        if (!StringUtils.hasText(title)) {
            return "";
        }
        String name = title.replaceAll(ILLEGAL, " ")
                .replaceAll("\\s+", " ")
                .trim();
        // 去掉结尾的点（Windows 会静默丢弃，导致 OBSIDIAN 里文件名对不上双链）
        while (name.endsWith(".")) {
            name = name.substring(0, name.length() - 1).trim();
        }
        if (name.length() > FILE_NAME_MAX) {
            name = name.substring(0, FILE_NAME_MAX).trim();
        }
        return name;
    }

    /** 双链语法。空值/空串返回 null，调用方负责过滤。 */
    public static String link(String noteName) {
        return StringUtils.hasText(noteName) ? "[[" + noteName + "]]" : null;
    }

    /** 导出的包根目录说明：让用户在 Obsidian 里看到「这是只读镜像」。 */
    public static String readme(LocalDateTime exportedAt, int diaries, int experiences, int knowledge) {
        List<String> lines = new ArrayList<>();
        lines.add("# MemoAgent 导出说明");
        lines.add("");
        lines.add("导出时间：" + DATE_TIME.format(exportedAt));
        lines.add("");
        lines.add("| 类型 | 数量 |");
        lines.add("| --- | --- |");
        lines.add("| 日记 | " + diaries + " |");
        lines.add("| 经验 | " + experiences + " |");
        lines.add("| 知识 | " + knowledge + " |");
        lines.add("");
        lines.add("## 这是单向导出的镜像");
        lines.add("");
        lines.add("这个目录里的笔记由 MemoAgent 生成，内容以 MemoAgent 为准。");
        lines.add("在当前版本中，直接在这里修改笔记不会被同步回 MemoAgent；");
        lines.add("再次导出会覆盖同名文件。要修改内容，请回 MemoAgent 编辑后重新导出。");
        lines.add("");
        lines.add("## 目录");
        lines.add("");
        lines.add("- `Diary/` 日记：`日期 标题` 命名，正文含关联经验 / 知识的双链");
        lines.add("- `Experience/` 经验：问题 / 原因 / 方案 / 经验四段式");
        lines.add("- `Knowledge/` 知识：摘要 + 正文 + 相关知识双链");
        lines.add("");
        lines.add("每篇笔记的 frontmatter 带 `memoagent-id`，可用于对回源记录。");
        lines.add("");
        lines.add("## 类型配色与标签");
        lines.add("");
        lines.add("配置文件 `MemoAgent-colors.css` 已自动放入 `.obsidian/snippets/` 并启用：");
        lines.add("文件树里 `Diary/` `Experience/` `Knowledge/` `领域/` 按类型着色（与 MemoAgent 图谱同款）；");
        lines.add("每篇笔记的 frontmatter 带 `类型/日记`、`类型/经验`、`类型/知识` 与 `领域/<领域>` 标签，");
        lines.add("可在 Obsidian 右侧标签面板按层级浏览，或用 `tag:#领域/后端` 这类搜索快速筛选。");
        lines.add("关系图谱（Graph View）的节点配色写入 `.obsidian/graph.json` 的颜色分组：");
        lines.add("领域枢纽（`领域/` 目录）居中，节点按类型着色（与 MemoAgent 图谱完全一致），日记在最外圈；");
        lines.add("重新导入时只替换 MemoAgent 生成的分组，不影响你在图谱里手动配置的其它分组。");
        lines.add("");
        lines.add("frontmatter 的 `domain` 属性可直接搜索（如 `[\"domain:后端\"]`）与排序。");
        return String.join("\n", lines);
    }

    /**
     * Obsidian CSS 配色片段（写入 .obsidian/snippets/MemoAgent-colors.css，由导入链路自动启用）。
     *
     * Obsidian 原生不给笔记着色， snippet 是官方支持的做法：按路径给文件树的三个目录与其中的文件着色，
     * 按标签给类型 / 领域标签胶囊着色。颜色严格对齐 MemoAgent 前端图谱（GraphView colorMap）：
     * 日记 #4d9fff、经验 #b07fff、知识 #4fd1a5、领域 #cfcfcf。
     */
    public static String colorsCss() {
        return """
                /* MemoAgent 自动配色（重新导入时会覆盖；不想用了在 设置 → 外观 → CSS 片段 里关闭） */
                .theme-light,
                .theme-dark {
                  --memo-diary: #4d9fff;
                  --memo-experience: #b07fff;
                  --memo-knowledge: #4fd1a5;
                  --memo-domain: #cfcfcf;
                }

                /* ---------- 文件树：三个资产目录 ---------- */
                .nav-folder-title[data-path="MemoAgent/Diary"] .nav-folder-title-content,
                .nav-file-title[data-path^="MemoAgent/Diary/"] .nav-file-title-content {
                  color: var(--memo-diary);
                }

                .nav-folder-title[data-path="MemoAgent/Experience"] .nav-folder-title-content,
                .nav-file-title[data-path^="MemoAgent/Experience/"] .nav-file-title-content {
                  color: var(--memo-experience);
                }

                .nav-folder-title[data-path="MemoAgent/Knowledge"] .nav-folder-title-content,
                .nav-file-title[data-path^="MemoAgent/Knowledge/"] .nav-file-title-content {
                  color: var(--memo-knowledge);
                }

                /* 领域枢纽目录：与前端领域节点同款浅灰 */
                .nav-folder-title[data-path="MemoAgent/领域"] .nav-folder-title-content,
                .nav-file-title[data-path^="MemoAgent/领域/"] .nav-file-title-content {
                  color: var(--memo-domain);
                }

                .nav-folder-title[data-path="MemoAgent/Diary"] .nav-folder-title-content,
                .nav-folder-title[data-path="MemoAgent/Experience"] .nav-folder-title-content,
                .nav-folder-title[data-path="MemoAgent/Knowledge"] .nav-folder-title-content,
                .nav-folder-title[data-path="MemoAgent/领域"] .nav-folder-title-content {
                  font-weight: 600;
                }

                /* ---------- 类型标签胶囊 ---------- */
                .tag[href="#类型/日记"] {
                  color: var(--memo-diary);
                  background: rgba(77, 159, 255, 0.14);
                  border-radius: 4px;
                  padding: 1px 6px;
                }

                .tag[href="#类型/经验"] {
                  color: var(--memo-experience);
                  background: rgba(176, 127, 255, 0.14);
                  border-radius: 4px;
                  padding: 1px 6px;
                }

                .tag[href="#类型/知识"] {
                  color: var(--memo-knowledge);
                  background: rgba(79, 209, 165, 0.14);
                  border-radius: 4px;
                  padding: 1px 6px;
                }

                /* 领域标签：具体领域值不可枚举，统一做浅底强调 */
                .tag[href^="#领域/"] {
                  background: var(--background-modifier-hover);
                  border-radius: 4px;
                  padding: 1px 6px;
                }

                /* 领域枢纽笔记的类型胶囊（枢纽即图谱里的领域中心点） */
                .tag[href="#类型/领域"] {
                  color: var(--memo-domain);
                  background: rgba(207, 207, 207, 0.14);
                  border-radius: 4px;
                  padding: 1px 6px;
                }
                """;
    }

    /** 图谱分组的托管查询前缀：合并 graph.json 时只替换命中这些前缀的分组，用户自己配的不动 */
    public static final String[] MANAGED_QUERY_PREFIXES = {"tag:#类型/", "tag:#领域/", "path:\"MemoAgent/"};

    /** 类型分组的 rgb 整数值（Obsidian colorGroups 的 rgb 是 (R<<16)|(G<<8)|B），与前端图谱 colorMap 同一套色 */
    private static final int DIARY_RGB = 0x4d9fff;
    private static final int EXPERIENCE_RGB = 0xb07fff;
    private static final int KNOWLEDGE_RGB = 0x4fd1a5;
    /** 领域中心节点：前端图谱的领域色 #cfcfcf */
    private static final int DOMAIN_RGB = 0xcfcfcf;

    /**
     * 图谱视图的配色分组（写入 .obsidian/graph.json 的 colorGroups 数组，由导入链路合并而非覆盖）。
     *
     * Obsidian 图谱是 canvas 渲染，CSS 片段管不到节点颜色，官方机制只有图谱设置里的「颜色分组」。
     * 严格对齐前端图谱：只按类型着色（日记 / 经验 / 知识 / 领域），不做按领域的调色板分组。
     * 产出一个 JSON 数组文本，由后端直写通道与插件各自合并进本地 graph.json。
     */
    public static String graphColorGroups() {
        StringBuilder json = new StringBuilder("[");
        appendGroup(json, "path:\"MemoAgent/领域\"", DOMAIN_RGB);
        appendGroup(json, "path:\"MemoAgent/Diary\"", DIARY_RGB);
        appendGroup(json, "path:\"MemoAgent/Experience\"", EXPERIENCE_RGB);
        appendGroup(json, "path:\"MemoAgent/Knowledge\"", KNOWLEDGE_RGB);
        json.append("]");
        return json.toString();
    }

    /** 追加一个 {query, color:{a,rgb}} 分组。query 里的中文与引号按 JSON 规则转义。 */
    private static void appendGroup(StringBuilder json, String query, int rgb) {
        if (json.charAt(json.length() - 1) != '[') {
            json.append(",");
        }
        json.append("{\"query\":").append(quote(query))
                .append(",\"color\":{\"a\":1,\"rgb\":").append(rgb).append("}}");
    }

    /**
     * 领域枢纽笔记（MemoAgent/领域/<领域名>.md）：Obsidian 图谱「领域中心」的实体化。
     * 用真实双链把该领域的经验/知识汇聚到一篇笔记上——图谱是按链接连边的，
     * 枢纽的连线数最多，力导向布局天然把它吸到中心；日记只连经验，自然留在最外圈。
     */
    public static String domainHub(String domain, List<String> experienceLinks, List<String> knowledgeLinks) {
        List<String> lines = new ArrayList<>();
        lines.add("---");
        lines.add("type: domain");
        lines.add("domain: " + quote(domain));
        lines.addAll(tagLines(List.of("类型/领域")));
        lines.add("---");
        lines.add("");
        lines.add("# " + oneLine(domain));
        lines.add("");
        lines.add("该领域的沉淀中心。以下链接把经验与知识汇聚到本篇，");
        lines.add("关系图谱中本篇是领域的中心点，日记经经验卡间接挂在最外圈。");
        appendLinks(lines, "经验", experienceLinks);
        appendLinks(lines, "知识", knowledgeLinks);
        return String.join("\n", lines);
    }

    /** 旧版曾把缺失字段写成「待补充」入库；导出时不把它当实际内容（存量数据兼容，新数据直接存空串） */
    private static final String PENDING_TEXT = "待补充";

    private static void section(List<String> lines, String heading, String body) {
        if (!StringUtils.hasText(body) || PENDING_TEXT.equals(body.trim())) {
            return;
        }
        lines.add("## " + heading);
        lines.add("");
        lines.add(block(body));
    }

    private static void appendLinks(List<String> lines, String heading, List<String> links) {
        if (links == null || links.isEmpty()) {
            return;
        }
        lines.add("## " + heading);
        lines.add("");
        for (String link : links) {
            lines.add("- " + link);
        }
        lines.add("");
    }

    private static List<String> tagLines(List<String> tags) {
        List<String> lines = new ArrayList<>();
        List<String> clean = tags == null ? List.of()
                : tags.stream().filter(StringUtils::hasText).distinct().toList();
        if (clean.isEmpty()) {
            lines.add("tags: []");
            return lines;
        }
        lines.add("tags:");
        for (String tag : clean) {
            lines.add("  - " + quote(tag));
        }
        return lines;
    }

    /** YAML 字符串值：双引号包裹，内部双引号和反斜杠转义。 */
    private static String quote(String value) {
        if (!StringUtils.hasText(value)) {
            return "\"\"";
        }
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\r", " ").replace("\n", " ") + "\"";
    }

    /** 标题/摘要必须单行：换行会把 Markdown 结构撑破。 */
    private static String oneLine(String value) {
        return value == null ? "" : value.replace("\r", " ").replace("\n", " ").trim();
    }

    /** 正文原样保留换行；null 退化为空串，避免 String.join 出现 "null"。 */
    private static String block(String value) {
        return value == null ? "" : value.replace("\r\n", "\n").trim();
    }

    private static String format(LocalDateTime time) {
        return time == null ? "" : DATE_TIME.format(time);
    }

    private static String origin(String origin) {
        if (!StringUtils.hasText(origin)) {
            return "manual";
        }
        return origin;
    }
}

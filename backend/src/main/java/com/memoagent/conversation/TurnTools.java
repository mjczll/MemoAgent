package com.memoagent.conversation;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 一轮对话里的可选工具。普通追问不调用。
 */
public class TurnTools {

    /**
     * 兜底引用最多挂几条。挂太多会让模型倾向于「报清单」而不是讲内容，
     * 也把页面塞得很满；真正相关的通常不会超过三条。
     */
    private static final int MAX_FALLBACK_REFS = 3;

    private final Set<Long> diaryIds;
    private final Set<Long> experienceIds;
    private final Set<Long> knowledgeIds;
    private final Map<String, String> titles = new LinkedHashMap<>();
    /** 引用抽屉要展示摘要，构造时和 title 一起从命中里带出来 */
    private final Map<String, String> excerpts = new LinkedHashMap<>();
    /** 一句话概括，经验取结论 */
    private final Map<String, String> summaries = new LinkedHashMap<>();

    private final List<RecallHit> hits;

    private boolean organize;
    /** 事件归属标注（bindEvent 工具）：动作与目标事件 id；未调用时为 null（按路由兜底） */
    private String eventAction;
    private Long eventTargetId;
    private MessagePayload.SupplementPayload supplement;
    private final List<MessagePayload.LinkPayload> links = new ArrayList<>();
    private final List<MessagePayload.RefPayload> refs = new ArrayList<>();

    /** 本轮是不是复盘：模型调用过 listAssets / assetStats 时置位，落库时据此标记日记来源 */
    private boolean review;
    private String reviewFrom;
    private String reviewTo;

    /** 本轮 listAssets 的覆盖累计：命中多少条、实际列出多少条（多次调用累加）。 */
    private int listingHits;
    private int listingListed;

    public TurnTools(List<RecallHit> hits) {
        Set<Long> diaries = new LinkedHashSet<>();
        Set<Long> experiences = new LinkedHashSet<>();
        Set<Long> knowledge = new LinkedHashSet<>();
        if (hits != null) {
            for (RecallHit hit : hits) {
                if (hit.id() == null) {
                    continue;
                }
                titles.put(key(hit.type(), hit.id()), hit.title());
                excerpts.put(key(hit.type(), hit.id()), hit.excerpt());
                summaries.put(key(hit.type(), hit.id()), hit.summary());
                if ("diary".equals(hit.type())) {
                    diaries.add(hit.id());
                } else if ("experience".equals(hit.type())) {
                    experiences.add(hit.id());
                } else if ("knowledge".equals(hit.type())) {
                    knowledge.add(hit.id());
                }
            }
        }
        this.diaryIds = diaries;
        this.experienceIds = experiences;
        this.knowledgeIds = knowledge;
        this.hits = hits == null ? List.of() : List.copyOf(hits);
    }

    @Tool(name = "bindEvent", description = "标注用户这一句属于哪个事件，只在下面三种情况调用：用户明确开启一段新的独立经历（action=NEW）；用户回到之前某件事继续讲或要求整理它（action=RESUME，eventId 填系统备注里已有事件的编号）；用户这句是临时旁支、不该并进任何事件（action=SIDEBAR）。继续当前主事件、普通追问都不用调用（默认归当前主事件）。")
    public String bindEvent(
            @ToolParam(description = "归属动作：NEW / RESUME / SIDEBAR / MAIN") String action,
            @ToolParam(description = "RESUME 时的目标事件 id（取自系统备注里已有事件的编号）；其余动作不需要", required = false) Long eventId) {
        String act = action == null ? "" : action.trim().toUpperCase(java.util.Locale.ROOT);
        if (!List.of("MAIN", "SIDEBAR", "NEW", "RESUME").contains(act)) {
            return "无法识别的归属动作，这次没有记下。";
        }
        eventAction = act;
        eventTargetId = "RESUME".equals(act) ? eventId : null;
        return "已记下事件归属。";
    }

    @Tool(name = "offerOrganize", description = "触发条件：用户讲了一件具体的问题或经历，并至少明确表达了其中一项——导致问题的明确原因（有因果依据）、为解决问题所做的尝试或办法（失败的也算）、或明确的经验收获，三类占其一即可调用；或明确说帮我整理、就这些。满足准入且剩下的缺失不会实质影响记录准确性时必须调用以结束采访，不要为补齐字段继续追问，也不要复述用户原话。只描述问题现象、不带因果的错误操作或单纯操作经过时不要调用，内容再长也一样，此时应继续追问原因、尝试和收获。解释概念、回答旧记录、回顾历史时不要调用，除非用户明确要求保存这次回顾。调用后正文不要再问整理成日记还是经验，也不要让用户说整理。")
    public String offerOrganize() {
        organize = true;
        return "已记下，可以请用户整理。";
    }

    @Tool(name = "supplementKnowledge", description = "用户问概念或原理、要方法建议、描述还没做的计划并问做法、或问假设情境该怎么办，需要用你的知识写一段说明时调用。不要把说明说成用户自己的经历，也不要把你的建议写成他已经做过的事。正在采访的经历不要调用。")
    public String supplementKnowledge(
            @ToolParam(description = "知识标题") String title,
            @ToolParam(description = "领域，例如 Redis") String domain,
            @ToolParam(description = "分类") String category,
            @ToolParam(description = "一句话摘要") String summary,
            @ToolParam(description = "说明正文") String content) {
        if (title == null || title.isBlank() || content == null || content.isBlank()) {
            return "标题和正文不能为空，这次补充没有记下。";
        }
        MessagePayload.SupplementPayload payload = new MessagePayload.SupplementPayload();
        payload.setTitle(title.trim());
        payload.setDomain(domain == null ? "" : domain.trim());
        payload.setCategory(category == null || category.isBlank() ? "未分类" : category.trim());
        payload.setSummary(summary == null ? "" : summary.trim());
        payload.setContent(content.trim());
        supplement = payload;
        return "已记下补充，要等用户同意才会写入知识库。";
    }

    @Tool(name = "linkKnowledge", description = "候选知识与用户正在讲的事是同一主题，且在具体问题、方法或原理上有直接关联时必须调用，包括用户只描述了现象的那一轮。仅领域相同不算直接关联。knowledgeIds 只能来自候选记录。日记和经验不要放进这个工具。")
    public String linkKnowledge(@ToolParam(description = "候选知识 id") List<Long> knowledgeIds) {
        int added = addLinks(knowledgeIds);
        if (added == 0) {
            return "没有可用的候选知识。";
        }
        return "已记下 " + added + " 条可关联的知识。";
    }

    @Tool(name = "citeRecords", description = "回答用户关于过去记录的问题时，列出实际用到的候选 id。没有用到就不要调用。")
    public String citeRecords(
            @ToolParam(description = "用到的日记 id", required = false) List<Long> diaryIds,
            @ToolParam(description = "用到的经验 id", required = false) List<Long> experienceIds,
            @ToolParam(description = "用到的知识 id", required = false) List<Long> knowledgeIds) {
        int added = addRefs("diary", diaryIds, this.diaryIds);
        added += addRefs("experience", experienceIds, this.experienceIds);
        added += addRefs("knowledge", knowledgeIds, this.knowledgeIds);
        if (added == 0) {
            return "没有可用的候选记录。";
        }
        return "已记下引用。";
    }

    public boolean offeredOrganize() {
        return organize;
    }

    /** bindEvent 标注的动作（MAIN / SIDEBAR / NEW / RESUME），未调用为 null */
    public String eventAction() {
        return eventAction;
    }

    /** bindEvent(RESUME) 的目标事件 id，未标注或非 RESUME 为 null */
    public Long eventTargetId() {
        return eventTargetId;
    }

    public void proposeRelated(List<String> keywords, Set<Long> exceptKnowledgeIds) {
        List<String> strong = new ArrayList<>();
        if (keywords != null) {
            for (String keyword : keywords) {
                if (keyword != null && keyword.length() >= 4 && !strong.contains(keyword)) {
                    strong.add(keyword);
                }
            }
        }
        if (strong.isEmpty()) {
            return;
        }
        Set<Long> skipped = exceptKnowledgeIds == null ? Set.of() : exceptKnowledgeIds;
        if (links.isEmpty()) {
            List<Long> ids = new ArrayList<>();
            for (RecallHit hit : hits) {
                if (!"knowledge".equals(hit.type()) || hit.id() == null || skipped.contains(hit.id())) {
                    continue;
                }
                if (containsStrong(hit, strong)) {
                    ids.add(hit.id());
                }
            }
            addLinks(ids);
        }
        if (refs.isEmpty()) {
            for (RecallHit hit : hits) {
                if (refs.size() >= MAX_FALLBACK_REFS) {
                    break;
                }
                if (hit.id() == null || "knowledge".equals(hit.type()) || !containsStrong(hit, strong)) {
                    continue;
                }
                if ("diary".equals(hit.type())) {
                    addRefs("diary", List.of(hit.id()), diaryIds);
                } else if ("experience".equals(hit.type())) {
                    addRefs("experience", List.of(hit.id()), experienceIds);
                }
            }
        }
    }

    /**
     * 把「按时间列出的记录」全部登记成引用，不设上限。
     * <p>
     * 与 citeRecords 的区别：那条路只收本轮语义召回的候选 id，
     * 而复盘查的是整段时间的记录，本来就不在候选里，所以这里不做 id 白名单校验。
     * 条数由 listAssets 的 limit 决定（默认 30、最多 60），
     * 也就是「列出多少就挂多少」，不做二次截断，避免正文讲到的记录在抽屉里找不到。
     */
    public void citeListing(List<AssetQueryTools.Row> rows) {
        if (rows == null) {
            return;
        }
        // 只要调用了按时间取数的工具，就认定这轮是复盘（无论结果是否为空）
        review = true;
        for (AssetQueryTools.Row row : rows) {
            String type = row.kind();
            if (!"diary".equals(type) && !"experience".equals(type) && !"knowledge".equals(type)) {
                continue;
            }
            boolean exists = refs.stream()
                    .anyMatch(item -> type.equals(item.getType()) && row.id().equals(item.getId()));
            if (exists) {
                continue;
            }
            MessagePayload.RefPayload ref = new MessagePayload.RefPayload();
            ref.setType(type);
            ref.setId(row.id());
            ref.setTitle(row.title());
            ref.setExcerpt(row.excerpt());
            refs.add(ref);
        }
    }

    private static boolean containsStrong(RecallHit hit, List<String> strong) {
        String haystack = (hit.title() == null ? "" : hit.title()) + (hit.excerpt() == null ? "" : hit.excerpt());
        for (String keyword : strong) {
            if (haystack.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    public String kind() {
        if (supplement != null) {
            return TurnSanitizer.SUPPLEMENT;
        }
        if (!links.isEmpty()) {
            return TurnSanitizer.ASSOCIATION;
        }
        if (review) {
            return TurnSanitizer.REVIEW;
        }
        if (!refs.isEmpty()) {
            return TurnSanitizer.RECALL;
        }
        return TurnSanitizer.INTERVIEW;
    }

    public boolean isReview() {
        return review;
    }

    /** 多次 listAssets 时累加，给前端的小字用。 */
    public void markListing(int hits, int listed) {
        this.listingHits += hits;
        this.listingListed += listed;
    }

    public void apply(MessagePayload payload) {
        payload.setSupplement(supplement);
        payload.setLinks(List.copyOf(links));
        payload.setRefs(List.copyOf(refs));
        if (listingHits > 0) {
            payload.setListingHits(listingHits);
            payload.setListingListed(listingListed);
        }
    }

    int addLinks(List<Long> requested) {
        if (requested == null) {
            return 0;
        }
        int added = 0;
        for (Long id : requested) {
            if (id == null || !knowledgeIds.contains(id) || links.stream().anyMatch(item -> id.equals(item.getKnowledgeId()))) {
                continue;
            }
            MessagePayload.LinkPayload link = new MessagePayload.LinkPayload();
            link.setKnowledgeId(id);
            link.setTitle(titles.getOrDefault(key("knowledge", id), ""));
            links.add(link);
            added += 1;
        }
        return added;
    }

    private int addRefs(String type, List<Long> requested, Set<Long> allowed) {
        if (requested == null) {
            return 0;
        }
        int added = 0;
        for (Long id : requested) {
            if (id == null || !allowed.contains(id) || refs.stream().anyMatch(item -> type.equals(item.getType()) && id.equals(item.getId()))) {
                continue;
            }
            MessagePayload.RefPayload ref = new MessagePayload.RefPayload();
            ref.setType(type);
            ref.setId(id);
            ref.setTitle(titles.getOrDefault(key(type, id), ""));
            ref.setExcerpt(excerpts.get(key(type, id)));
            ref.setSummary(summaries.get(key(type, id)));
            refs.add(ref);
            added += 1;
        }
        return added;
    }

    private String key(String type, Long id) {
        return type + ":" + id;
    }
}

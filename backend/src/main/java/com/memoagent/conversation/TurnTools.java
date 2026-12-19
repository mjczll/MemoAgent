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
    /** 本轮用户原话（片段偏移校验用）与会话已有事件 id（RESUME 目标校验用） */
    private final String messageText;
    private final Set<Long> existingEventIds;
    /** 片段级归属（bindEvent.segments 校验通过后的结果） */
    private List<EventAttribution.Span> segments = List.of();
    /** 模型是否尝试过片段切分（无论成败）；失败时服务端记 PENDING，不回退整条 MAIN */
    private boolean segmentationAttempted;
    private String segmentationError;
    /** 结构化整理准入声明（offerOrganize 参数） */
    private OrganizeReady.Admission admission;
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
        this(hits, null, Set.of());
    }

    public TurnTools(List<RecallHit> hits, String messageText, Set<Long> existingEventIds) {
        this.messageText = messageText;
        this.existingEventIds = existingEventIds == null ? Set.of() : Set.copyOf(existingEventIds);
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

    /** 片段标注参数（spring-ai 工具 schema 用普通 POJO） */
    public static class SegmentParam {
        private Integer start;
        private Integer end;
        private String text;
        private String role;
        private Long eventId;

        public Integer getStart() {
            return start;
        }

        public void setStart(Integer start) {
            this.start = start;
        }

        public Integer getEnd() {
            return end;
        }

        public void setEnd(Integer end) {
            this.end = end;
        }

        public String getText() {
            return text;
        }

        public void setText(String text) {
            this.text = text;
        }

        public String getRole() {
            return role;
        }

        public void setRole(String role) {
            this.role = role;
        }

        public Long getEventId() {
            return eventId;
        }

        public void setEventId(Long eventId) {
            this.eventId = eventId;
        }
    }

    @Tool(name = "bindEvent", description = "标注用户这一句的事件归属。普通情况用 action：NEW=用户开启一段新的独立经历；RESUME=回到已有事件（eventId 填系统备注里的事件编号）；SIDEBAR=临时旁支（概念/方法/未来计划咨询，不并入任何事件）；继续当前主事件不用调用。多事件/旁支混在一句时必须用 segments：按原文顺序把整句切成首尾相接、不重叠、完整覆盖全文的片段，每项只需 {\"text\":\"原文连续片段\",\"role\":\"MAIN|NEW|RESUME|SIDEBAR\"}（RESUME 加 eventId；start/end 不用填，后端自动定位）。用户只是认可上一条解释（听起来不错、我懂了等）而没说实际做了什么时用 action=SIDEBAR。切分没把握不要乱切。")
    public String bindEvent(
            @ToolParam(description = "整条消息归属动作：NEW / RESUME / SIDEBAR / MAIN；使用 segments 时不需要", required = false) String action,
            @ToolParam(description = "RESUME 时的目标事件 id（取自系统备注里已有事件的编号）；其余动作不需要", required = false) Long eventId,
            @ToolParam(description = "多事件/旁支片段切分：按顺序首尾相接覆盖整句的片段列表，每项 text+role（RESUME 加 eventId），start/end 可省略", required = false) List<SegmentParam> segments) {
        if (segments != null && !segments.isEmpty()) {
            segmentationAttempted = true;
            if (messageText == null || messageText.isEmpty()) {
                segmentationError = "当前没有可标注的用户消息";
                this.segments = List.of();
                return "片段归属没有记下：" + segmentationError;
            }
            List<EventSegmentSpec> specs = new ArrayList<>();
            for (SegmentParam param : segments) {
                if (param == null) {
                    segmentationError = "片段为空";
                    this.segments = List.of();
                    return "片段归属没有记下：" + segmentationError;
                }
                specs.add(new EventSegmentSpec(param.getStart(), param.getEnd(), param.getText(), param.getRole(), param.getEventId()));
            }
            EventAttribution.SegmentValidation validation =
                    EventAttribution.validateSegments(messageText, specs, existingEventIds);
            if (!validation.valid()) {
                segmentationError = validation.error();
                this.segments = List.of();
                return "片段切分无效，没有记下：" + segmentationError;
            }
            this.segments = validation.spans();
            this.eventAction = null;
            this.eventTargetId = null;
            return "已记下片段归属。";
        }
        String act = action == null ? "" : action.trim().toUpperCase(java.util.Locale.ROOT);
        if (!List.of("MAIN", "SIDEBAR", "NEW", "RESUME").contains(act)) {
            return "无法识别的归属动作，这次没有记下。";
        }
        eventAction = act;
        eventTargetId = "RESUME".equals(act) ? eventId : null;
        return "已记下事件归属。";
    }

    private Boolean interviewEnded;
    private MessagePayload.DiaryFollowUp diaryFollowUp;
    private MessagePayload.DiaryFollowUp diaryRevision;

    @Tool(name = "suggestDiaryRevision", description = "结合对话判断用户是否要求修改已保存日记的标题、结构、措辞或事实。仅当目标明确时提交真实候选日记编号。新发生的经历走补充。")
    public String suggestDiaryRevision(Long diaryId) {
        diaryRevision = revision(hits, messageText, diaryId);
        return diaryRevision == null ? "日记或修改要求未确认。" : "修订建议已提交，等待用户确认。";
    }

    public static MessagePayload.DiaryFollowUp revision(List<RecallHit> hits, String message, Long diaryId) {
        if (hits == null || diaryId == null || message == null || message.isBlank() || message.length() > 4000) return null;
        return hits.stream().filter(hit -> "diary".equals(hit.type()) && diaryId.equals(hit.id()))
                .findFirst().map(hit -> new MessagePayload.DiaryFollowUp(diaryId, hit.title(), message)).orElse(null);
    }

    @Tool(name = "suggestDiaryFollowUp", description = "只有用户对已保存日记描述了新发生的操作或观察、且能唯一识别目标日记时调用。只建议，等用户确认才生成草稿。")
    public String suggestDiaryFollowUp(Long diaryId, String evidence) {
        diaryFollowUp = followUp(hits, messageText, diaryId, evidence);
        return diaryFollowUp == null ? "未找到唯一目标或有效用户原话。" : "已提供补充建议，等待用户确认。";
    }

    public static MessagePayload.DiaryFollowUp followUp(List<RecallHit> hits, String message, Long diaryId, String evidence) {
        if (hits == null || diaryId == null || message == null || evidence == null) return null;
        String quote = evidence.strip();
        if (quote.length() < 4 || quote.length() > 4000 || !message.contains(quote)) return null;
        return hits.stream().filter(hit -> "diary".equals(hit.type()) && diaryId.equals(hit.id()))
                .findFirst().map(hit -> new MessagePayload.DiaryFollowUp(diaryId, hit.title(), quote)).orElse(null);
    }

    @Tool(name = "reportInterviewEnd", description = "根据上下文判断采访能否自然收尾。用户仍在叙述或请求帮助时填 false；用户结束话题，或做法与实际观察已经说清且追问帮助不大时填 true。未解决也可以收尾。")
    public String reportInterviewEnd(@ToolParam(description = "用户是否结束本次采访") boolean ended) {
        interviewEnded = ended;
        return "已接收本轮采访状态。";
    }

    public Boolean interviewEnded() {
        return interviewEnded;
    }

    @Tool(name = "offerOrganize", description = "提交整理准入证据。具体问题加上明确原因、实际尝试或明确收获时提交对应依据；用户明确委托整理时提交 EXPLICIT。准入只表示具备素材，采访是否收尾由 reportInterviewEnd 表示。证据必须来自目标事件用户原话。")
    public String offerOrganize(
            @ToolParam(description = "目标事件编号；通常省略（=当前主事件）；只有整理其他事件时才填系统备注里的编号，不要编造", required = false) Long targetEventId,
            @ToolParam(description = "准入依据：CAUSE / SOLUTION / LESSON / EXPLICIT；当前事件的草稿已删除且用户整句明确委托重做时填 CONTEXTUAL，附此前事件原话及本轮完整请求") String basis,
            @ToolParam(description = "证明具体问题的用户原话连续片段（逐字一致，至少 4 字）", required = false) String problemEvidence,
            @ToolParam(description = "证明原因/尝试/收获的用户原话连续片段（逐字一致，至少 4 字，不能与问题证据相同）", required = false) String supportingEvidence) {
        organize = true;
        admission = new OrganizeReady.Admission(targetEventId, basis, problemEvidence, supportingEvidence);
        return "已记下，后端会校验证据来源。";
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

    /** bindEvent.segments 校验通过的片段（无片段标注时为空） */
    public List<EventAttribution.Span> segments() {
        return segments;
    }

    /** 模型是否尝试过片段切分（尝试失败时服务端据此记 PENDING，不回退整条 MAIN） */
    public boolean segmentationAttempted() {
        return segmentationAttempted;
    }

    public String segmentationError() {
        return segmentationError;
    }

    /** offerOrganize 提交的结构化准入声明；未调用为 null */
    public OrganizeReady.Admission admission() {
        return admission;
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
        payload.setDiaryFollowUp(diaryFollowUp);
        payload.setDiaryRevision(diaryRevision);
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

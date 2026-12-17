package com.memoagent.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.memoagent.common.CurrentUser;
import com.memoagent.exception.BusinessException;
import com.memoagent.mapper.AiSettingsMapper;
import com.memoagent.entity.AiSettingsRow;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.anthropic.api.AnthropicApi;
import org.springframework.ai.document.MetadataMode;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * 模型接入的中心：设置页保存的连接信息既持久化到本地 JSON 文件（重启后仍生效），
 * 又立即构建成 Spring AI 模型实例热切换进容器（不用重启）。
 * <p>
 * 装配关系：本类持有 {@link DynamicChatModel} / {@link DynamicEmbeddingModel}
 * 这两个容器唯一的模型 Bean，save/clear 时构建新实例并 swap 进去；
 * 所有 ChatClient / EmbeddingModel 消费方在无感知的情况下切换到新连接。
 * <p>
 * 安全边界：连接信息持久化在数据库 ai_settings 表（apiKey 字段以 AES-256-GCM 加密，
 * 主密钥来自环境变量 MEMOAGENT_CONFIG_SECRET，见 {@link ConfigCrypto}）；
 * 接口层（AiSettingsController）只回传脱敏形式，PUT 时传空串表示保留旧值。
 * 旧 JSON 文件（config/ai-settings.json）在首次启动时自动迁移入库并改名 .imported.bak。
 */
@Slf4j
@Service
public class AiSettingsService {

    /** 旧 JSON 配置文件路径：仅用于一次性迁移入库，迁移后改名 .imported.bak */
    private final Path legacyPath;
    private final ObjectMapper mapper;
    private final ConfigCrypto configCrypto;
    private final AiSettingsMapper rowMapper;
    private final DynamicChatModel chatModel;
    private final DynamicEmbeddingModel embeddingModel;

    private volatile AiSettings current = new AiSettings();

    public AiSettingsService(
            @Value("${memoagent.ai.settings-path:./config/ai-settings.json}") String legacyPath,
            ObjectMapper mapper,
            ConfigCrypto configCrypto,
            AiSettingsMapper rowMapper,
            DynamicChatModel chatModel,
            DynamicEmbeddingModel embeddingModel) {
        this.legacyPath = Path.of(legacyPath);
        this.mapper = mapper;
        this.configCrypto = configCrypto;
        this.rowMapper = rowMapper;
        this.chatModel = chatModel;
        this.embeddingModel = embeddingModel;
    }

    /** 启动时从数据库加载上次保存的设置并热装配；库中无记录且旧 JSON 文件存在时自动迁移。 */
    @PostConstruct
    synchronized void load() {
        Long userId = CurrentUser.id();
        AiSettingsRow row = null;
        try {
            row = rowMapper.selectById(userId);
        } catch (Exception exception) {
            log.warn("ai_settings 表暂不可用（尚未建表？），尝试从旧配置文件迁移：{}", exception.getMessage());
        }
        if (row != null) {
            try {
                current = decryptConfig(row.getConfig());
            } catch (Exception exception) {
                log.warn("读取模型设置失败，按未接入处理（API Key 需到设置页重填）：{}", exception.getMessage());
                current = new AiSettings();
            }
        } else if (importLegacyFile()) {
            // importLegacyFile 内部已把导入结果加密落库
        } else {
            current = new AiSettings();
        }
        if (current.getChat() != null) {
            applyChat(current.getChat());
        }
        if (current.getEmbedding() != null) {
            applyEmbedding(current.getEmbedding());
        }
        log.info("模型设置已加载（数据库）：对话模型 {}，向量模型 {}",
                current.getChat() == null ? "未接入" : current.getChat().getModel(),
                current.getEmbedding() == null ? "未接入" : current.getEmbedding().getModel());
    }

    /** 一次性迁移：库中无记录且旧 JSON 文件存在 → 导入（apiKey 加密落库）→ 文件改名 .imported.bak。 */
    private boolean importLegacyFile() {
        try {
            if (!Files.exists(legacyPath)) {
                return false;
            }
            current = mapper.readValue(legacyPath.toFile(), AiSettings.class);
            if (current == null) {
                current = new AiSettings();
            }
            persist(current);
            Files.move(legacyPath, legacyPath.resolveSibling(legacyPath.getFileName() + ".imported.bak"),
                    StandardCopyOption.REPLACE_EXISTING);
            log.info("旧模型设置文件 {} 已迁移入库，原文件改名 .imported.bak", legacyPath);
            return true;
        } catch (Exception exception) {
            log.warn("迁移旧模型设置失败，按未接入处理：{}", exception.getMessage());
            current = new AiSettings();
            return false;
        }
    }

    /** 配置 JSON 落库前的加密：仅替换 chat / embedding 两处的 apiKey 字段。 */
    private String encryptKeys(String json) throws Exception {
        JsonNode root = mapper.readTree(json);
        encryptChannelKeys(root, "chat");
        encryptChannelKeys(root, "embedding");
        return mapper.writeValueAsString(root);
    }

    private void encryptChannelKeys(JsonNode root, String channel) throws Exception {
        JsonNode node = root.get(channel);
        if (node != null && node.isObject() && node.has("apiKey")) {
            ((ObjectNode) node).put("apiKey", configCrypto.encrypt(node.get("apiKey").asText()));
        }
    }

    /** 从库中 JSON 还原配置：apiKey 字段解密回明文（仅内存持有，接口层脱敏）。 */
    private AiSettings decryptConfig(String json) throws Exception {
        JsonNode root = mapper.readTree(json);
        decryptChannelKeys(root, "chat");
        decryptChannelKeys(root, "embedding");
        return mapper.treeToValue(root, AiSettings.class);
    }

    private void decryptChannelKeys(JsonNode root, String channel) throws Exception {
        JsonNode node = root.get(channel);
        if (node != null && node.isObject() && node.has("apiKey")) {
            ((ObjectNode) node).put("apiKey", configCrypto.decrypt(node.get("apiKey").asText()));
        }
    }

    public AiSettings current() {
        return current;
    }

    public boolean chatConfigured() {
        return current.getChat() != null;
    }

    public boolean embeddingConfigured() {
        return current.getEmbedding() != null;
    }

    /**
     * 试连对话模型：构建一个一次性模型实例发一条极短的问好消息。
     * 只用于「保存前验证」和「设置页测试按钮」，不落盘、不切换当前生效模型。
     *
     * @return 模型的实际回应文本（证明真的打通了）
     */
    public String testChat(AiSettings.ModelSettings settings) {
        validate(settings, "对话模型");
        try {
            var response = buildChatModel(settings)
                    .call(new Prompt("连接测试。只回复两个字：成功"));
            String text = response.getResult() == null || response.getResult().getOutput() == null
                    ? null
                    : response.getResult().getOutput().getText();
            if (!StringUtils.hasText(text)) {
                throw BusinessException.badRequest("连接成功但模型没有返回内容，请确认该模型支持普通对话");
            }
            return text.trim();
        } catch (BusinessException exception) {
            throw exception;
        } catch (RestClientResponseException exception) {
            throw BusinessException.badRequest("连接失败（HTTP " + exception.getStatusCode().value() + "）："
                    + brief(exception.getResponseBodyAsString()));
        } catch (Exception exception) {
            throw BusinessException.badRequest("连接失败：" + rootMessage(exception));
        }
    }

    /**
     * 拉取该连接下的可用模型列表（GET /v1/models），用于设置页的模型下拉。
     * 一次性请求，不落盘。apiKey 传空串时由调用方（Controller）先合并旧值。
     *
     * <p>Anthropic 兼容入口（如 DeepSeek 的 /anthropic）通常只实现 Messages API、
     * 不提供列表端点（实测 404）。此时按候选顺序降级：剥离 /anthropic 类后缀，
     * 用根地址走 OpenAI 兼容的 /v1/models 重试（与 CC Switch 的处理一致）。
     */
    public List<String> listModels(AiSettings.ModelSettings settings) {
        if (settings == null) {
            throw BusinessException.badRequest("连接信息为空");
        }
        String baseUrl = trimToNull(settings.getBaseUrl());
        String apiKey = trimToNull(settings.getApiKey());
        if (baseUrl == null || !(baseUrl.startsWith("http://") || baseUrl.startsWith("https://"))) {
            throw BusinessException.badRequest("接口地址必须以 http:// 或 https:// 开头（不要带 /v1）");
        }
        if (apiKey == null) {
            throw BusinessException.badRequest("API 密钥不能为空（本机 Ollama 可填任意占位，如 ollama）");
        }
        boolean anthropic = AiSettings.PROVIDER_ANTHROPIC.equals(normalizeProvider(settings.getProvider()));
        List<String> candidates = modelsUrlCandidates(baseUrl, anthropic);
        String lastUrl = candidates.get(candidates.size() - 1);
        Exception lastFailure = null;
        boolean lastEmpty = false;
        for (int index = 0; index < candidates.size(); index++) {
            String url = candidates.get(index);
            lastUrl = url;
            try {
                RestClient.Builder builder = RestClient.builder();
                if (anthropic) {
                    builder.defaultHeader("x-api-key", apiKey)
                            .defaultHeader("anthropic-version", "2023-06-01");
                    // 兜底候选指向的是 OpenAI 兼容端点，补一个 Bearer，两类网关都能通过鉴权
                    if (index > 0) {
                        builder.defaultHeader("Authorization", "Bearer " + apiKey);
                    }
                } else {
                    builder.defaultHeader("Authorization", "Bearer " + apiKey);
                }
                List<String> ids = parseModelIds(builder.build().get().uri(url)
                        .retrieve().body(JsonNode.class));
                if (!ids.isEmpty()) {
                    ids.sort(String.CASE_INSENSITIVE_ORDER);
                    return ids;
                }
                lastFailure = null;
                lastEmpty = true;
            } catch (BusinessException exception) {
                throw exception;
            } catch (Exception exception) {
                lastFailure = exception;
                lastEmpty = false;
            }
        }
        if (lastEmpty) {
            throw BusinessException.badRequest("接口没有返回任何模型（" + lastUrl + "），请确认地址与密钥");
        }
        if (lastFailure instanceof RestClientResponseException exception) {
            throw BusinessException.badRequest("获取模型列表失败（HTTP " + exception.getStatusCode().value() + "）："
                    + brief(exception.getResponseBodyAsString()));
        }
        throw BusinessException.badRequest("获取模型列表失败：" + rootMessage(lastFailure));
    }

    /**
     * 试取向量模型请求一条向量。同样一次性实例、不落盘。
     *
     * @return 向量维度（用于前端提示与向量库 1024 维约束的比对）
     */
    public int testEmbedding(AiSettings.ModelSettings settings) {
        validate(settings, "向量模型");
        requireOpenAiProvider(settings, "向量模型");
        try {
            float[] vector = buildEmbeddingModel(settings).embed("连接测试");
            if (vector == null || vector.length == 0) {
                throw BusinessException.badRequest("连接成功但模型返回了空向量");
            }
            return vector.length;
        } catch (BusinessException exception) {
            throw exception;
        } catch (RestClientResponseException exception) {
            throw BusinessException.badRequest("连接失败（HTTP " + exception.getStatusCode().value() + "）："
                    + brief(exception.getResponseBodyAsString()));
        } catch (Exception exception) {
            throw BusinessException.badRequest("连接失败：" + rootMessage(exception));
        }
    }

    /** 保存对话模型连接并热切换。调用方应先通过 testChat 验证。 */
    public synchronized void saveChat(AiSettings.ModelSettings settings) {
        validate(settings, "对话模型");
        AiSettings snapshot = snapshotWith(settings);
        persist(snapshot);
        current = snapshot;
        applyChat(settings);
        log.info("对话模型已更新：{} @ {}", settings.getModel(), settings.getBaseUrl());
    }

    /** 保存向量模型连接并热切换。调用方应先通过 testEmbedding 验证。 */
    public synchronized void saveEmbedding(AiSettings.ModelSettings settings) {
        validate(settings, "向量模型");
        AiSettings snapshot = snapshotWith(settings);
        persist(snapshot);
        current = snapshot;
        applyEmbedding(settings);
        log.info("向量模型已更新：{} @ {}", settings.getModel(), settings.getBaseUrl());
    }

    /** 清除对话模型接入，回到「未配置」状态。 */
    public synchronized void clearChat() {
        AiSettings snapshot = snapshotWith(settings -> settings.setChat(null));
        persist(snapshot);
        current = snapshot;
        chatModel.swap(null);
        log.info("对话模型已断开接入");
    }

    /** 清除向量模型接入，回到「未配置」状态。 */
    public synchronized void clearEmbedding() {
        AiSettings snapshot = snapshotWith(settings -> settings.setEmbedding(null));
        persist(snapshot);
        current = snapshot;
        embeddingModel.swap(null);
        log.info("向量模型已断开接入");
    }

    // ---------- 内部装配 ----------

    private void applyChat(AiSettings.ModelSettings settings) {
        chatModel.swap(buildChatModel(settings));
    }

    private void applyEmbedding(AiSettings.ModelSettings settings) {
        embeddingModel.swap(buildEmbeddingModel(settings));
    }

    /**
     * 按协议形式构建一次性 / 生效用的对话模型实例：
     * openai → OpenAiChatModel（兼容网关、Ollama 等一切 OpenAI 协议端点）；
     * anthropic → AnthropicChatModel（官方 Messages API；maxTokens 必填，给保守默认值）。
     */
    private org.springframework.ai.chat.model.ChatModel buildChatModel(AiSettings.ModelSettings settings) {
        String provider = normalizeProvider(settings.getProvider());
        if (AiSettings.PROVIDER_ANTHROPIC.equals(provider)) {
            AnthropicApi api = AnthropicApi.builder()
                    .baseUrl(settings.getBaseUrl())
                    .apiKey(settings.getApiKey())
                    .build();
            return AnthropicChatModel.builder()
                    .anthropicApi(api)
                    .defaultOptions(anthropicOptions(settings))
                    // 连接测试不重试：让用户立刻拿到真实的失败原因
                    .retryTemplate(singleAttempt())
                    .build();
        }
        return OpenAiChatModel.builder()
                .openAiApi(buildApi(settings))
                .defaultOptions(chatOptions(settings))
                .toolCallingManager(ToolCallingManager.builder().build())
                .retryTemplate(singleAttempt())
                .build();
    }

    /** 本机已验证模型的公开回复选项；其它连接保留服务端默认行为。 */
    static AnthropicChatOptions anthropicOptions(AiSettings.ModelSettings settings) {
        var options = AnthropicChatOptions.builder().model(settings.getModel()).maxTokens(2048)
                .temperature(settings.getTemperature());
        try {
            var uri = java.net.URI.create(settings.getBaseUrl());
            if ("api.deepseek.com".equalsIgnoreCase(uri.getHost())) {
                options.thinking(AnthropicApi.ThinkingType.DISABLED, null);
            }
        } catch (IllegalArgumentException ignored) { }
        return options.build();
    }

    static OpenAiChatOptions chatOptions(AiSettings.ModelSettings settings) {
        var options = OpenAiChatOptions.builder().model(settings.getModel())
                .temperature(settings.getTemperature());
        // 仅对已实测的本机 Ollama/Gemma4 关闭思考；不向其它厂商发送未知参数。
        try {
            var uri = java.net.URI.create(settings.getBaseUrl());
            String host = uri.getHost();
            boolean local = "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host)
                    || "[::1]".equals(host) || "::1".equals(host);
            String model = settings.getModel() == null ? "" : settings.getModel().toLowerCase(java.util.Locale.ROOT);
            if (local && uri.getPort() == 11434 && (model.equals("gemma4") || model.startsWith("gemma4:"))) {
                options.reasoningEffort("none");
            }
        } catch (IllegalArgumentException ignored) {
            // 地址的合法性仍交给原有配置校验；这里不猜测厂商能力。
        }
        return options.build();
    }

    /** 向量模型只有 OpenAI 兼容一条通道：Anthropic 官方不提供 embedding 接口。 */
    private OpenAiEmbeddingModel buildEmbeddingModel(AiSettings.ModelSettings settings) {
        requireOpenAiProvider(settings, "向量模型");
        return new OpenAiEmbeddingModel(
                buildApi(settings),
                MetadataMode.EMBED,
                OpenAiEmbeddingOptions.builder().model(settings.getModel()).build(),
                singleAttempt());
    }

    private OpenAiApi buildApi(AiSettings.ModelSettings settings) {
        return OpenAiApi.builder()
                .baseUrl(settings.getBaseUrl())
                .apiKey(settings.getApiKey())
                .build();
    }

    /** 连接测试只试一次：失败原因不经过重试掩盖，用户能立刻看到真实错误。 */
    private RetryTemplate singleAttempt() {
        return RetryTemplate.builder().maxAttempts(1).build();
    }

    private void validate(AiSettings.ModelSettings settings, String label) {
        if (settings == null) {
            throw BusinessException.badRequest(label + "的连接信息为空");
        }
        String provider = normalizeProvider(settings.getProvider());
        settings.setProvider(provider);
        String baseUrl = trimToNull(settings.getBaseUrl());
        if (baseUrl == null || !(baseUrl.startsWith("http://") || baseUrl.startsWith("https://"))) {
            throw BusinessException.badRequest(label + "的接口地址必须以 http:// 或 https:// 开头（不要带 /v1）");
        }
        // 客户端会自动拼 /v1/… 路径，地址末尾的 /v1 必须剥掉，否则变成 /v1/v1/… 直接 404
        baseUrl = baseUrl.replaceAll("/v1/?$", "");
        settings.setBaseUrl(baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl);
        if (trimToNull(settings.getModel()) == null) {
            throw BusinessException.badRequest(label + "的模型名称不能为空");
        }
        if (trimToNull(settings.getApiKey()) == null) {
            throw BusinessException.badRequest(label + "的 API 密钥不能为空（本机 Ollama 可填任意占位，如 ollama）");
        }
        settings.setApiKey(settings.getApiKey().trim());
        settings.setModel(settings.getModel().trim());
        Double temperature = settings.getTemperature();
        if (temperature != null) {
            // Anthropic 官方接口的温度上限是 1，OpenAI 兼容协议是 0 ~ 2
            double max = AiSettings.PROVIDER_ANTHROPIC.equals(provider) ? 1 : 2;
            if (temperature < 0 || temperature > max) {
                throw BusinessException.badRequest(label + "的温度取值范围是 0 ~ " + (max == 1 ? "1（Anthropic 协议）" : "2"));
            }
        }
    }

    /** provider 缺省 / 非法值都归一到 openai，未知值给出明确报错。 */
    private String normalizeProvider(String provider) {
        String value = trimToNull(provider);
        if (value == null) {
            return AiSettings.PROVIDER_OPENAI;
        }
        String lower = value.toLowerCase();
        if (AiSettings.PROVIDER_OPENAI.equals(lower) || AiSettings.PROVIDER_ANTHROPIC.equals(lower)) {
            return lower;
        }
        throw BusinessException.badRequest("不支持的接口形式：" + value + "（可选 openai / anthropic）");
    }

    /** Anthropic 官方没有向量接口，向量通道必须走 OpenAI 兼容协议。 */
    private void requireOpenAiProvider(AiSettings.ModelSettings settings, String label) {
        if (AiSettings.PROVIDER_ANTHROPIC.equals(normalizeProvider(settings.getProvider()))) {
            throw BusinessException.badRequest(label + "不支持 Anthropic 协议（Anthropic 官方不提供向量模型），请使用 OpenAI 兼容接口");
        }
    }

    /** /v1/models 列表地址：用户地址带不带 /v1 都能拼对。 */
    private static String modelsUrl(String baseUrl) {
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        return base.endsWith("/v1") ? base + "/models" : base + "/v1/models";
    }

    /**
     * 已知「Anthropic 兼容入口」后缀：这些入口一般只实现 Messages API，不提供模型列表端点。
     * 长后缀放前面，避免 /anthropic 提前截断 /api/anthropic。
     */
    private static final List<String> ANTHROPIC_COMPAT_SUFFIXES =
            List.of("/api/anthropic", "/apps/anthropic", "/anthropic");

    /**
     * 模型列表候选地址（按优先级）：
     * ① 常规 {@link #modelsUrl}；② 仅 anthropic 协议且 base 以 /anthropic 类兼容后缀
     * 结尾时，追加剥离后缀后的根地址候选（{root}/v1/models、{root}/models），
     * 兼容入口 404 时降级走同 key 的 OpenAI 兼容列表端点。
     */
    static List<String> modelsUrlCandidates(String baseUrl, boolean anthropic) {
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        List<String> candidates = new ArrayList<>();
        candidates.add(modelsUrl(base));
        if (anthropic) {
            String root = stripAnthropicCompatSuffix(base);
            if (root != null) {
                String withV1 = root + "/v1/models";
                String withoutV1 = root + "/models";
                if (!candidates.contains(withV1)) {
                    candidates.add(withV1);
                }
                if (!candidates.contains(withoutV1)) {
                    candidates.add(withoutV1);
                }
            }
        }
        return candidates;
    }

    /** 剥离 Anthropic 兼容入口后缀；不是兼容入口时返回 null。 */
    private static String stripAnthropicCompatSuffix(String base) {
        String lower = base.toLowerCase();
        for (String suffix : ANTHROPIC_COMPAT_SUFFIXES) {
            if (lower.endsWith(suffix) && base.length() > suffix.length()) {
                return base.substring(0, base.length() - suffix.length());
            }
        }
        return null;
    }

    /** 解析 OpenAI 风格列表响应中的 data[].id。 */
    private static List<String> parseModelIds(JsonNode data) {
        List<String> ids = new ArrayList<>();
        if (data != null && data.has("data") && data.get("data").isArray()) {
            data.get("data").forEach(node -> {
                String id = node.path("id").asText(null);
                if (StringUtils.hasText(id)) {
                    ids.add(id);
                }
            });
        }
        return ids;
    }

    // ---------- 持久化 ----------

    /** 保留其他通道不变，只替换 chat（传 null 表示清除）。 */
    private AiSettings snapshotWith(AiSettings.ModelSettings chat) {
        AiSettings snapshot = new AiSettings();
        snapshot.setChat(chat);
        snapshot.setEmbedding(current.getEmbedding());
        return snapshot;
    }

    private AiSettings snapshotWith(java.util.function.Consumer<AiSettings> clearAction) {
        AiSettings snapshot = new AiSettings();
        snapshot.setChat(current.getChat());
        snapshot.setEmbedding(current.getEmbedding());
        clearAction.accept(snapshot);
        return snapshot;
    }

    /** 先写临时文件再原子替换，避免写一半断电留下半截 JSON。 */
    /** 配置写库：apiKey 加密后以 JSON 存储（单用户一行，user_id 主键）。 */
    private void persist(AiSettings snapshot) {
        try {
            String json = encryptKeys(mapper.writeValueAsString(snapshot));
            Long userId = CurrentUser.id();
            AiSettingsRow row = new AiSettingsRow();
            row.setUserId(userId);
            row.setConfig(json);
            if (rowMapper.selectById(userId) == null) {
                rowMapper.insert(row);
            } else {
                rowMapper.updateById(row);
            }
        } catch (Exception exception) {
            throw BusinessException.badRequest("保存模型设置失败：" + exception.getMessage());
        }
    }

    // ---------- 错误信息整理 ----------

    /** 提取根因消息，去掉层层包装的类名前缀。 */
    private static String rootMessage(Throwable exception) {
        Throwable root = exception;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String message = root.getMessage();
        return StringUtils.hasText(message) ? message : root.getClass().getSimpleName();
    }

    /** 上游错误响应体可能是一大段 JSON，只取能看懂的关键部分。 */
    private static String brief(String body) {
        if (!StringUtils.hasText(body)) {
            return "上游没有返回错误详情";
        }
        // OpenAI 兼容网关的错误几乎都是 {"error":{"message":"..."}}，先按这个找
        int start = body.indexOf("\"message\"");
        if (start >= 0) {
            int from = body.indexOf('"', start + 9);
            if (from >= 0) {
                int to = body.indexOf('"', from + 1);
                if (to > from) {
                    return body.substring(from + 1, to);
                }
            }
        }
        return body.length() > 300 ? body.substring(0, 300) + "…" : body;
    }

    private static String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}

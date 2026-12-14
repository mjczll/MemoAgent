package com.memoagent.controller;

import com.memoagent.ai.AiSettings;
import com.memoagent.ai.AiSettingsService;
import com.memoagent.common.CurrentUser;
import com.memoagent.common.Result;
import com.memoagent.config.VectorProperties;
import com.memoagent.exception.BusinessException;
import com.memoagent.service.VectorReindexService;
import com.memoagent.vo.AiSettingsStatusVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 模型接入设置：对话模型与向量模型都由用户在设置页自行配置，
 * 保存前先真实试连一次，通过才落盘并热切换（不用重启应用）。
 * <p>
 * 密钥规则：请求里 apiKey 传空串 / 不传 = 沿用已保存的旧值（前端拿到的是脱敏占位，
 * 用户没改密钥时原样带回）；明文密钥只出现在保存请求里，响应一律脱敏。
 */
@Slf4j
@RestController
@RequestMapping("/api/settings/ai")
@RequiredArgsConstructor
public class AiSettingsController {

    private final AiSettingsService service;
    private final VectorProperties vectorProperties;
    private final VectorReindexService vectorReindexService;

    /** 当前接入状态（脱敏）。 */
    @GetMapping
    public Result<AiSettingsStatusVO> status() {
        return Result.ok(toStatus());
    }

    /**
     * 保存接入。chat / embedding 两段互相独立，只传要改的那段；
     * 每段都先真实试连，失败则整体不保存。
     */
    @PutMapping
    public Result<AiSettingsStatusVO> save(@RequestBody AiSettings request) {
        if (request.getChat() != null) {
            AiSettings.ModelSettings merged = mergeApiKey(request.getChat(), service.current().getChat(), "对话模型");
            service.testChat(merged);
            service.saveChat(merged);
        }
        if (request.getEmbedding() != null) {
            AiSettings.ModelSettings merged = mergeApiKey(request.getEmbedding(), service.current().getEmbedding(), "向量模型");
            int dimensions = service.testEmbedding(merged);
            service.saveEmbedding(merged);
            if (dimensions != vectorProperties.getDimensions()) {
                log.warn("新向量模型输出 {} 维，与向量表的 {} 维不一致，已自动提交语义索引重建", dimensions, vectorProperties.getDimensions());
                // 维度不一致：旧向量全部作废，自动提交全量重建——进度在待办通知的 reindex 条目实时展示
                vectorReindexService.start(CurrentUser.id());
            }
        }
        return Result.ok(toStatus());
    }

    /** 只试连不保存。apiKey 传空串表示用已保存的旧值试连。 */
    @PostMapping("/test")
    public Result<TestResult> test(@RequestBody AiSettings request) {
        TestResult result = new TestResult();
        if (request.getChat() != null) {
            AiSettings.ModelSettings merged = mergeApiKey(request.getChat(), service.current().getChat(), "对话模型");
            result.setChatReply(service.testChat(merged));
        }
        if (request.getEmbedding() != null) {
            AiSettings.ModelSettings merged = mergeApiKey(request.getEmbedding(), service.current().getEmbedding(), "向量模型");
            result.setDimensions(service.testEmbedding(merged));
        }
        if (result.getChatReply() == null && result.getDimensions() == null) {
            throw BusinessException.badRequest("请求里没有要测试的模型连接信息");
        }
        return Result.ok(result);
    }

    /**
     * 拉取该连接下的可用模型列表（GET /v1/models），供设置页的模型下拉。
     * apiKey 传空串表示用已保存的旧值拉取；只读不落盘。
     */
    @PostMapping("/models")
    public Result<java.util.List<String>> models(@RequestBody AiSettings request) {
        AiSettings.ModelSettings target = request.getChat() != null ? request.getChat() : request.getEmbedding();
        if (target == null) {
            throw BusinessException.badRequest("请求里没有连接信息");
        }
        String label = request.getChat() != null ? "对话模型" : "向量模型";
        AiSettings.ModelSettings existing = request.getChat() != null
                ? service.current().getChat()
                : service.current().getEmbedding();
        AiSettings.ModelSettings merged = mergeApiKey(target, existing, label);
        return Result.ok(service.listModels(merged));
    }

    /** 断开对话模型接入。 */
    @DeleteMapping("/chat")
    public Result<AiSettingsStatusVO> resetChat() {
        service.clearChat();
        return Result.ok(toStatus());
    }

    /** 断开向量模型接入。 */
    @DeleteMapping("/embedding")
    public Result<AiSettingsStatusVO> resetEmbedding() {
        service.clearEmbedding();
        return Result.ok(toStatus());
    }

    // ---------- 内部 ----------

    /** apiKey 留空表示沿用旧值；从未保存过密钥却想留空，直接给出明确报错。 */
    private AiSettings.ModelSettings mergeApiKey(AiSettings.ModelSettings incoming,
                                                 AiSettings.ModelSettings existing, String label) {
        if (!StringUtils.hasText(incoming.getApiKey())) {
            if (existing == null || !StringUtils.hasText(existing.getApiKey())) {
                throw BusinessException.badRequest(label + "还没有保存过密钥，请填写 API Key");
            }
            incoming.setApiKey(existing.getApiKey());
        }
        return incoming;
    }

    private AiSettingsStatusVO toStatus() {
        AiSettings settings = service.current();
        AiSettingsStatusVO status = new AiSettingsStatusVO();
        status.setChat(toModelStatus(settings.getChat(), null));
        status.setEmbedding(toModelStatus(settings.getEmbedding(), vectorProperties.getDimensions()));
        return status;
    }

    private AiSettingsStatusVO.ModelStatus toModelStatus(AiSettings.ModelSettings settings, Integer dimensions) {
        AiSettingsStatusVO.ModelStatus status = new AiSettingsStatusVO.ModelStatus();
        boolean configured = settings != null;
        status.setConfigured(configured);
        if (!configured) {
            return status;
        }
        status.setProvider(settings.getProvider());
        status.setBaseUrl(settings.getBaseUrl());
        status.setModel(settings.getModel());
        status.setApiKeyMasked(mask(settings.getApiKey()));
        status.setTemperature(settings.getTemperature());
        status.setVectorDimensions(dimensions);
        return status;
    }

    /** sk-abc***wxyz：保留开头 3 位与末尾 4 位，中间全部打码。 */
    private static String mask(String apiKey) {
        if (!StringUtils.hasText(apiKey)) {
            return null;
        }
        String key = apiKey.trim();
        if (key.length() <= 8) {
            return "***";
        }
        return key.substring(0, 3) + "***" + key.substring(key.length() - 4);
    }

    /** 连接测试的返回：对话模型给回应文本，向量模型给维度。 */
    @lombok.Data
    public static class TestResult {
        /** 对话模型的实际回应（证明链路真的打通）。 */
        private String chatReply;
        /** 向量模型输出的维度。 */
        private Integer dimensions;
    }
}

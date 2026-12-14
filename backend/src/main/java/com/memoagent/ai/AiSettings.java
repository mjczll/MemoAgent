package com.memoagent.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

/**
 * 用户在设置页配置的模型连接信息，持久化到本地 JSON 文件（见 AiSettingsService）。
 * <p>
 * 两个模型通道互不绑定，都可以独立接入 / 独立清除：
 * - chat：对话模型（OpenAI 兼容协议，云端网关或本机 Ollama 都走这一套）
 * - embedding：向量化模型（决定语义检索质量；换了模型且维度变化时需要重建语义索引）
 * <p>
 * 这个类同时充当设置接口的请求体：更新时 api-key 传空串表示「保留已保存的旧值」，
 * 前端不会把脱敏后的占位符传回来，也避免明文密钥在 GET 响应里出现。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class AiSettings {

    /** 对话模型连接。null 表示未接入。 */
    private ModelSettings chat;

    /** 向量模型连接。null 表示未接入。 */
    private ModelSettings embedding;

    /** 单个模型通道的连接参数。 */
    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ModelSettings {

        /** 接口协议形式：openai（OpenAI 兼容）或 anthropic（Anthropic Messages API）。 */
        private String provider = "openai";

        /** 接口地址。不要带 /v1 —— 协议实现会自动补全路径。 */
        private String baseUrl;

        /** API 密钥。本机 Ollama 不校验密钥，填任意非空占位（如 ollama）即可。 */
        private String apiKey;

        /** 模型 ID（如 openrouter 上的 qwen/...、Anthropic 的 claude-...、Ollama 的 bge-m3）。 */
        private String model;

        /** 采样温度（仅对话模型用）。null 表示用服务端默认值。 */
        private Double temperature;
    }

    /** 协议形式常量。 */
    public static final String PROVIDER_OPENAI = "openai";
    public static final String PROVIDER_ANTHROPIC = "anthropic";
}

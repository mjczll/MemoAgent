package com.memoagent.vo;

import lombok.Data;

/**
 * 模型接入状态（设置页 AI 模型面板）。
 * 密钥只回传脱敏形式（保留前缀与末 4 位），明文不出接口。
 */
@Data
public class AiSettingsStatusVO {

    private ModelStatus chat;

    private ModelStatus embedding;

    @Data
    public static class ModelStatus {

        /** 是否已接入。false 时其余字段为空，前端显示引导文案。 */
        private Boolean configured;

        /** 接口协议形式：openai / anthropic。 */
        private String provider;

        private String baseUrl;

        private String model;

        /** 形如 sk-***abcd；未配置时为 null。 */
        private String apiKeyMasked;

        /** 采样温度（仅对话模型）。 */
        private Double temperature;

        /** 向量库的列维度（仅向量模型），换模型时可与此处模型实际输出比对。 */
        private Integer vectorDimensions;
    }
}

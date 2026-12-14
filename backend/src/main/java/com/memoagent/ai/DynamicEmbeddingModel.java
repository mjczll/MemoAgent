package com.memoagent.ai;

import com.memoagent.exception.BusinessException;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.stereotype.Component;

/**
 * 容器里唯一的 EmbeddingModel Bean，与 {@link DynamicChatModel} 同一套委托机制：
 * AiSettingsService 按设置页保存的向量模型连接信息构建内部 delegate，swap 即热生效。
 * <p>
 * 未接入时 Bean 依然存在（PgVectorRepository 等消费方拿到的引用永不为 null），
 * 真正调用时才抛出带引导文案的异常；写入失败的向量会进入既有补偿队列，
 * 接入模型后自动补齐，无需人工干预。
 */
@Component
public class DynamicEmbeddingModel implements EmbeddingModel {

    private volatile OpenAiEmbeddingModel delegate;

    /** 用新配置的向量模型替换当前 delegate，下一次调用立即生效。 */
    public void swap(OpenAiEmbeddingModel next) {
        this.delegate = next;
    }

    /** 向量模型是否已接入。 */
    public boolean ready() {
        return delegate != null;
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        return require().call(request);
    }

    @Override
    public float[] embed(Document document) {
        return require().embed(document);
    }

    @Override
    public float[] embed(String text) {
        return require().embed(text);
    }

    private OpenAiEmbeddingModel require() {
        OpenAiEmbeddingModel current = delegate;
        if (current == null) {
            throw BusinessException.badRequest("向量模型尚未接入：请在「设置 → 高级 → AI 模型」填写向量模型的接口地址、密钥和模型名");
        }
        return current;
    }
}

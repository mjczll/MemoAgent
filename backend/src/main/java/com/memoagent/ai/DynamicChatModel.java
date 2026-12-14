package com.memoagent.ai;

import com.memoagent.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

/**
 * 容器里唯一的 ChatModel Bean：本身不直连任何服务，把调用委托给当前生效的
 * 对话模型实例（由 AiSettingsService 按设置页保存的连接信息构建，
 * 可能是 OpenAiChatModel，也可能是 AnthropicChatModel，取决于选择的协议形式）。
 * <p>
 * 这样做的意义：设置页保存新配置时只需要 swap 内部 delegate，
 * 所有持有 ChatClient 的消费方（对话、日记整理等）无需重建、立即生效，也不用重启应用。
 * <p>
 * 未接入模型时 Bean 依然存在（保证启动不依赖任何外部服务），
 * 但 call/stream 会抛出带引导文案的 BusinessException；
 * available 类检查走 AiSettingsService.chatConfigured()，调用前就会被拦下。
 */
@Slf4j
@Component
public class DynamicChatModel implements ChatModel {

    private volatile ChatModel delegate;

    /** 用新配置的模型替换当前 delegate，下一次调用立即生效。 */
    public void swap(ChatModel next) {
        this.delegate = next;
    }

    /** 对话模型是否已接入。 */
    public boolean ready() {
        return delegate != null;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        return require().call(prompt);
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        return require().stream(prompt);
    }

    @Override
    public ChatOptions getDefaultOptions() {
        ChatModel current = delegate;
        return current != null ? current.getDefaultOptions() : OpenAiChatOptions.builder().build();
    }

    private ChatModel require() {
        ChatModel current = delegate;
        if (current == null) {
            throw BusinessException.badRequest("模型尚未接入：请在「设置 → 高级 → AI 模型」填写对话模型的接口地址、密钥和模型名");
        }
        return current;
    }
}

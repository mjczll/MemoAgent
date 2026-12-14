package com.memoagent.conversation;

import com.memoagent.ai.AiSettingsService;
import com.memoagent.ai.ModelCallRetry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

@Slf4j
@Component
public class SpringAiConversationModel implements ConversationModel {

    private final ChatClient chatClient;
    private final AiSettingsService settings;

    /**
     * ChatClient 持有的是 DynamicChatModel（容器唯一的 ChatModel Bean），
     * 设置页保存新连接时 swap 其内部 delegate 即可全链路生效，无需重建本类。
     */
    public SpringAiConversationModel(ChatClient.Builder builder, AiSettingsService settings) {
        this.chatClient = builder.build();
        this.settings = settings;
    }

    @Override
    public boolean available() {
        return settings.chatConfigured();
    }

    @Override
    public TurnReply reply(String prompt) {
        return ModelCallRetry.call("对话理解", () -> chatClient.prompt()
                .system(ConversationPrompts.TURN)
                .user(prompt)
                .call()
                .entity(TurnReply.class));
    }

    @Override
    public Flux<String> streamReply(String prompt, Object turnTools, Object assetTools) {
        return ModelCallRetry.stream("对话流式回复", chatClient.prompt()
                .system(ConversationPrompts.TURN_STREAM)
                .user(prompt)
                // 本轮的业务工具（TurnTools，带命中候选与 payload 状态）+ 本轮的只读查询工具
                .tools(turnTools, assetTools)
                .stream()
                .content());
    }

    @Override
    public DraftReply draft(String prompt) {
        return ModelCallRetry.call("整理草稿", () -> chatClient.prompt()
                .system(ConversationPrompts.DRAFT)
                .user(prompt)
                .call()
                .entity(DraftReply.class));
    }

    @Override
    public DraftReply draftReview(String prompt) {
        return ModelCallRetry.call("整理复核", () -> chatClient.prompt()
                .system(ConversationPrompts.DRAFT_REVIEW)
                .user(prompt)
                .call()
                .entity(DraftReply.class));
    }

    @Override
    public KnowledgeResponse knowledge(String prompt) {
        return ModelCallRetry.call("知识抽取", () -> chatClient.prompt()
                .system(ConversationPrompts.KNOWLEDGE)
                .user(prompt)
                .call()
                .entity(KnowledgeResponse.class));
    }

    @Override
    public String title(String prompt) {
        return ModelCallRetry.call("标题生成", () -> chatClient.prompt()
                .system(ConversationPrompts.TITLE)
                .user(prompt)
                .call()
                .content());
    }
}

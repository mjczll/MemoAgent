package com.memoagent.ai;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;

@Component
public class SpringAiDiaryGenerationModel implements DiaryGenerationModel {

    private final ChatClient chatClient;
    private final AiSettingsService settings;
    private final String diaryPrompt;
    private final String experiencePrompt;
    private final String knowledgePrompt;

    public SpringAiDiaryGenerationModel(ChatClient.Builder builder, AiSettingsService settings) {
        this.chatClient = builder.build();
        this.settings = settings;
        String core = PromptFiles.load("prompts/core-policy.st") + "\n\n";
        this.diaryPrompt = core + PromptFiles.load("prompts/diary-generation.st");
        this.experiencePrompt = core + PromptFiles.load("prompts/experience-extraction.st");
        this.knowledgePrompt = core + PromptFiles.load("prompts/knowledge-extraction.st");
    }

    @Override
    public boolean available() {
        return settings.chatConfigured();
    }

    @Override
    public DiaryGeneration generate(String source) {
        return ModelCallRetry.call("日记 AI 整理", () -> chatClient.prompt()
                .system(diaryPrompt + "\n\n" + knowledgePrompt)
                .user(source)
                .call()
                .entity(DiaryGeneration.class));
    }

    @Override
    public ExperienceExtraction extract(String title, String content) {
        String user = """
                标题：
                %s

                正文：
                %s
                """.formatted(title == null ? "" : title, content == null ? "" : content);
        return ModelCallRetry.call("经验 AI 提炼", () -> chatClient.prompt()
                .system(experiencePrompt + "\n\n" + knowledgePrompt)
                .user(user)
                .call()
                .entity(ExperienceExtraction.class));
    }
}

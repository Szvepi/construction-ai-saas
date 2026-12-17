package com.buildassist.service;

import com.buildassist.config.AppProperties;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class SpringAiEmailClassificationModel implements EmailClassificationModel {

    private final ChatClient chatClient;
    private final int maxOutputTokens;
    private final String emailClassifyPrompt;

    public SpringAiEmailClassificationModel(
            ChatModel chatModel, AppProperties appProperties, EmailClassificationPrompt prompt) {
        this.chatClient = ChatClient.create(chatModel);
        this.maxOutputTokens = appProperties.getEmailClassification().getMaxOutputTokens();
        this.emailClassifyPrompt = prompt.systemPrompt();
    }

    @Override
    public ClassificationResponse classify(String emailContext) {
        ChatResponse chatResponse = chatClient.prompt()
                .options(OpenAiChatOptions.builder().maxCompletionTokens(maxOutputTokens).build())
                .system(emailClassifyPrompt)
                .user(emailContext)
                .call()
                .chatResponse();
        Usage usage = chatResponse.getMetadata().getUsage();
        return new ClassificationResponse(
                Optional.ofNullable(chatResponse.getResult())
                        .map(Generation::getOutput)
                        .map(AssistantMessage::getText)
                        .orElse(null),
                usage == null ? null : usage.getPromptTokens(),
                usage == null ? null : usage.getCompletionTokens());
    }
}

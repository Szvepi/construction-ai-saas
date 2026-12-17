package com.buildassist.service;

import com.buildassist.config.AppProperties;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.core.io.DefaultResourceLoader;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SpringAiEmailClassificationModelTest {

    @Test
    void configuresCompletionTokenLimitInsteadOfLegacyMaxTokens() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(
                        "{\"category\":\"OTHER\",\"reason\":\"Értesítés.\",\"evidence\":\"\"}")))));
        AppProperties properties = new AppProperties();
        properties.getEmailClassification().setMaxOutputTokens(256);

        SpringAiEmailClassificationModel model =
                new SpringAiEmailClassificationModel(
                        chatModel, properties,
                        new EmailClassificationPrompt(new PromptResourceLoader(new DefaultResourceLoader())));
        var result = model.classify("Teszt email");
        assertEquals("{\"category\":\"OTHER\",\"reason\":\"Értesítés.\",\"evidence\":\"\"}", result.content());

        var promptCaptor = org.mockito.ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(promptCaptor.capture());
        OpenAiChatOptions options = (OpenAiChatOptions) promptCaptor.getValue().getOptions();
        assertEquals(256, options.getMaxCompletionTokens());
        assertNull(options.getMaxTokens());
        assertTrue(promptCaptor.getValue().getInstructions().getFirst().getText()
                .contains("Your only task is to classify the email."));
    }
}

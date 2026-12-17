package com.buildassist.service;

import org.springframework.stereotype.Component;

@Component
public class EmailClassificationPrompt {

    private final String systemPrompt;

    public EmailClassificationPrompt(PromptResourceLoader resourceLoader) {
        systemPrompt = resourceLoader.loadRequired("prompts/email-classification/system.txt");
    }

    public String systemPrompt() {
        return systemPrompt;
    }
}

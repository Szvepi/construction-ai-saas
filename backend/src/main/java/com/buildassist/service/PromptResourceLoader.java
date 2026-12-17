package com.buildassist.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

@Component
public class PromptResourceLoader {

    private final ResourceLoader resourceLoader;

    public PromptResourceLoader(ResourceLoader resourceLoader) {
        this.resourceLoader = resourceLoader;
    }

    public String loadRequired(String path) {
        Resource resource = resourceLoader.getResource("classpath:" + path);
        try (var input = resource.getInputStream()) {
            String content = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            if (content.isBlank()) {
                throw new IllegalStateException("AI prompt resource is empty: " + path);
            }
            return content.stripTrailing();
        } catch (IOException exception) {
            throw new IllegalStateException("AI prompt resource is missing or unreadable: " + path, exception);
        }
    }
}

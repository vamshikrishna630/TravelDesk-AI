package com.traveldesk.api.ai.prompt;

import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Loads and renders versioned Spring AI .st prompt templates from classpath:prompts/.
 * Keeps system instructions separated from untrusted retrieved context and user data.
 */
@Service
public class PromptTemplateRegistry {

    public static final String TRAVEL_ASSISTANT_V1 = "travel-assistant-v1";
    public static final String INTENT_CLASSIFICATION_V1 = "intent-classification-v1";
    public static final String QUERY_REWRITE_V1 = "query-rewrite-v1";
    public static final String TRANSLATION_V1 = "translation-v1";

    private final Map<String, String> cache = new ConcurrentHashMap<>();

    public String loadRawTemplate(String templateName) {
        if (templateName == null || templateName.isBlank() || templateName.contains("..") || templateName.contains("/")) {
            throw new IllegalArgumentException("Invalid prompt template name");
        }
        return cache.computeIfAbsent(templateName, name -> {
            ClassPathResource resource = new ClassPathResource("prompts/" + name + ".st");
            if (!resource.exists()) {
                throw new IllegalArgumentException("Prompt template not found: " + name + ".st");
            }
            try {
                return resource.getContentAsString(StandardCharsets.UTF_8);
            } catch (IOException ex) {
                throw new UncheckedIOException("Failed to load prompt template: " + name, ex);
            }
        });
    }

    public Prompt render(String templateName, Map<String, Object> variables) {
        String raw = loadRawTemplate(templateName);
        PromptTemplate template = new PromptTemplate(raw);
        return template.create(variables != null ? variables : Map.of());
    }

    public String renderText(String templateName, Map<String, Object> variables) {
        String raw = loadRawTemplate(templateName);
        PromptTemplate template = new PromptTemplate(raw);
        return template.render(variables != null ? variables : Map.of());
    }
}

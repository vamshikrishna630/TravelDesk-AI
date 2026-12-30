package com.traveldesk.api.ai;

import com.traveldesk.api.ai.GeminiProviderException.ErrorCode;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/**
 * Central router enforcing logical separation between Model A (Grounded Answer Model)
 * and Model B (Utility Model) on Google Gemini.
 */
@Service
public class ModelRoutingService {

    private final ChatModel groundedChatModel;
    private final ChatModel utilityChatModel;
    private final GeminiExecutionGuard executionGuard;
    private final GeminiProperties properties;

    public ModelRoutingService(
            @Qualifier("groundedChatModel") ChatModel groundedChatModel,
            @Qualifier("utilityChatModel") ChatModel utilityChatModel,
            GeminiExecutionGuard executionGuard,
            GeminiProperties properties
    ) {
        this.groundedChatModel = groundedChatModel;
        this.utilityChatModel = utilityChatModel;
        this.executionGuard = executionGuard;
        this.properties = properties;
    }

    public ModelResult callGrounded(Prompt prompt) {
        return invoke(ModelRole.GROUNDED_ANSWER, groundedChatModel, properties.getGrounded().getModel(), prompt);
    }

    public ModelResult callUtility(Prompt prompt) {
        return invoke(ModelRole.UTILITY, utilityChatModel, properties.getUtility().getModel(), prompt);
    }

    public ModelConfigurationSummary activeConfiguration() {
        return new ModelConfigurationSummary(
                properties.isApiKeyConfigured(),
                properties.getGrounded().getModel(),
                properties.getGrounded().getTemperature(),
                properties.getGrounded().getMaxOutputTokens(),
                properties.getUtility().getModel(),
                properties.getUtility().getTemperature(),
                properties.getUtility().getMaxOutputTokens(),
                properties.getEmbedding().getModel(),
                properties.getEmbedding().getDimensions(),
                properties.getEmbedding().isL2Normalize(),
                properties.getTimeoutSeconds(),
                properties.getMaxRetries()
        );
    }

    private ModelResult invoke(ModelRole role, ChatModel model, String modelName, Prompt prompt) {
        ChatResponse response = executionGuard.execute(role.name(), () -> model.call(prompt));
        if (response.getResult() == null || response.getResult().getOutput() == null) {
            throw new GeminiProviderException(
                    ErrorCode.INVALID_RESPONSE,
                    role.name(),
                    "Gemini returned a response without generation output."
            );
        }
        String text = response.getResult().getOutput().getText();
        if (text == null || text.isBlank()) {
            throw new GeminiProviderException(
                    ErrorCode.INVALID_RESPONSE,
                    role.name(),
                    "Gemini returned empty text content."
            );
        }
        int inputTokens = 0;
        int outputTokens = 0;
        int totalTokens = 0;
        if (response.getMetadata() != null && response.getMetadata().getUsage() != null) {
            var usage = response.getMetadata().getUsage();
            inputTokens = usage.getPromptTokens() != null ? usage.getPromptTokens() : 0;
            outputTokens = usage.getCompletionTokens() != null ? usage.getCompletionTokens() : 0;
            totalTokens = usage.getTotalTokens() != null ? usage.getTotalTokens() : (inputTokens + outputTokens);
        }
        return new ModelResult(role, modelName, text.trim(), inputTokens, outputTokens, totalTokens);
    }

    public enum ModelRole {
        GROUNDED_ANSWER,
        UTILITY
    }

    public record ModelResult(
            ModelRole role,
            String modelName,
            String content,
            int inputTokens,
            int outputTokens,
            int totalTokens
    ) {
    }

    /** Non-secret configuration snapshot (never exposes API key). */
    public record ModelConfigurationSummary(
            boolean geminiApiKeyConfigured,
            String groundedModel,
            double groundedTemperature,
            int groundedMaxOutputTokens,
            String utilityModel,
            double utilityTemperature,
            int utilityMaxOutputTokens,
            String embeddingModel,
            int embeddingDimensions,
            boolean embeddingL2Normalized,
            int timeoutSeconds,
            int maxRetries
    ) {
    }
}

package com.traveldesk.api.ai;

import com.google.genai.Client;
import com.google.genai.types.HttpOptions;
import com.traveldesk.api.ai.GeminiProviderException.ErrorCode;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.ai.google.genai.GoogleGenAiEmbeddingConnectionDetails;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingModel;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingOptions;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.retry.support.RetryTemplate;
import reactor.core.publisher.Flux;

import java.util.List;

/**
 * Wires two logically independent Google Gemini chat models (Model A: Grounded Answer,
 * Model B: Utility) and one MariaDB VECTOR(384)-compatible embedding model using the
 * shared GEMINI_API_KEY environment variable.
 *
 * When GEMINI_API_KEY is absent, fail-closed unconfigured stubs are registered so the
 * application starts safely and automated tests need no live credentials; any live call
 * fails explicitly with GeminiProviderException(API_KEY_MISSING) — never falling back to
 * another provider.
 */
@Configuration
@EnableConfigurationProperties(GeminiProperties.class)
public class GeminiModelConfig {

    public static final int EXPECTED_VECTOR_DIMENSION = 384;

    @Bean
    @Qualifier("groundedChatModel")
    public ChatModel groundedChatModel(GeminiProperties props) {
        return createChatModel("GROUNDED_ANSWER", props, props.getGrounded());
    }

    @Bean
    @Qualifier("utilityChatModel")
    public ChatModel utilityChatModel(GeminiProperties props) {
        return createChatModel("UTILITY", props, props.getUtility());
    }

    @Bean
    @Qualifier("groundedChatClient")
    public ChatClient groundedChatClient(@Qualifier("groundedChatModel") ChatModel groundedChatModel) {
        return ChatClient.builder(groundedChatModel).build();
    }

    @Bean
    @Qualifier("utilityChatClient")
    public ChatClient utilityChatClient(@Qualifier("utilityChatModel") ChatModel utilityChatModel) {
        return ChatClient.builder(utilityChatModel).build();
    }

    @Bean
    @Qualifier("travelDeskEmbeddingModel")
    public EmbeddingModel travelDeskEmbeddingModel(GeminiProperties props) {
        if (props.getEmbedding().getDimensions() != EXPECTED_VECTOR_DIMENSION) {
            throw new GeminiProviderException(
                    ErrorCode.EMBEDDING_DIMENSION_MISMATCH,
                    "EMBEDDING",
                    "Configured embedding dimension " + props.getEmbedding().getDimensions()
                            + " does not match MariaDB VECTOR(" + EXPECTED_VECTOR_DIMENSION + ") schema."
            );
        }
        if (!props.isApiKeyConfigured()) {
            return new UnconfiguredEmbeddingModel(props.getEmbedding().getDimensions());
        }
        Client genAiClient = buildGenAiClient(props);
        GoogleGenAiEmbeddingConnectionDetails connectionDetails = GoogleGenAiEmbeddingConnectionDetails.builder()
                .genAiClient(genAiClient)
                .build();
        GoogleGenAiTextEmbeddingOptions options = GoogleGenAiTextEmbeddingOptions.builder()
                .model(props.getEmbedding().getModel())
                .dimensions(props.getEmbedding().getDimensions())
                .build();
        // NOTE (Spring AI 1.1.4 issue #5966): outputDimensionality is forwarded to EmbedContentConfig,
        // while taskType is not forwarded in 1.1.4. Do not rely on taskType until upgraded.
        return new GoogleGenAiTextEmbeddingModel(
                connectionDetails,
                options,
                RetryTemplate.builder().maxAttempts(1).build(),
                ObservationRegistry.NOOP
        );
    }

    static Client buildGenAiClient(GeminiProperties props) {
        HttpOptions httpOptions = HttpOptions.builder()
                .timeout(props.getTimeoutSeconds() * 1000)
                .build();
        return Client.builder()
                .apiKey(props.getApiKey())
                .httpOptions(httpOptions)
                .build();
    }

    private ChatModel createChatModel(String modelRole, GeminiProperties props, GeminiProperties.ChatModelConfig cfg) {
        GoogleGenAiChatOptions options = GoogleGenAiChatOptions.builder()
                .model(cfg.getModel())
                .temperature(cfg.getTemperature())
                .maxOutputTokens(cfg.getMaxOutputTokens())
                .topP(cfg.getTopP())
                .build();
        if (!props.isApiKeyConfigured()) {
            return new UnconfiguredChatModel(modelRole, options);
        }
        return GoogleGenAiChatModel.builder()
                .genAiClient(buildGenAiClient(props))
                .defaultOptions(options)
                .retryTemplate(RetryTemplate.builder().maxAttempts(1).build())
                .observationRegistry(ObservationRegistry.NOOP)
                .build();
    }

    static final class UnconfiguredChatModel implements ChatModel {
        private final String modelRole;
        private final ChatOptions defaultOptions;

        UnconfiguredChatModel(String modelRole, ChatOptions defaultOptions) {
            this.modelRole = modelRole;
            this.defaultOptions = defaultOptions;
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            throw new GeminiProviderException(
                    ErrorCode.API_KEY_MISSING,
                    modelRole,
                    "GEMINI_API_KEY is not configured for model role " + modelRole + "."
            );
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            return Flux.error(new GeminiProviderException(
                    ErrorCode.API_KEY_MISSING,
                    modelRole,
                    "GEMINI_API_KEY is not configured for model role " + modelRole + "."
            ));
        }

        @Override
        public ChatOptions getDefaultOptions() {
            return defaultOptions;
        }
    }

    static final class UnconfiguredEmbeddingModel implements EmbeddingModel {
        private final int dimensions;

        UnconfiguredEmbeddingModel(int dimensions) {
            this.dimensions = dimensions;
        }

        @Override
        public EmbeddingResponse call(EmbeddingRequest request) {
            throw new GeminiProviderException(
                    ErrorCode.API_KEY_MISSING,
                    "EMBEDDING",
                    "GEMINI_API_KEY is not configured for Gemini embedding generation."
            );
        }

        @Override
        public float[] embed(Document document) {
            throw new GeminiProviderException(
                    ErrorCode.API_KEY_MISSING,
                    "EMBEDDING",
                    "GEMINI_API_KEY is not configured for Gemini embedding generation."
            );
        }

        @Override
        public int dimensions() {
            return dimensions;
        }
    }
}

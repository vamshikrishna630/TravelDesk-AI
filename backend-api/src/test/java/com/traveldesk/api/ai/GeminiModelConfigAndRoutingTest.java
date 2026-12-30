package com.traveldesk.api.ai;

import com.traveldesk.api.ai.GeminiProviderException.ErrorCode;
import com.traveldesk.api.ai.ModelRoutingService.ModelResult;
import com.traveldesk.api.ai.ModelRoutingService.ModelRole;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GeminiModelConfigAndRoutingTest {

    @Test
    void wiresSeparateGroundedAndUtilityModelsWithSharedApiKeyAndFailsClosedWhenUnset() {
        GeminiProperties props = new GeminiProperties();
        props.setApiKey("");
        props.getGrounded().setModel("gemini-2.5-flash");
        props.getUtility().setModel("gemini-2.5-flash-lite");

        GeminiModelConfig config = new GeminiModelConfig();
        ChatModel grounded = config.groundedChatModel(props);
        ChatModel utility = config.utilityChatModel(props);
        EmbeddingModel embedding = config.travelDeskEmbeddingModel(props);

        assertThat(grounded.getDefaultOptions().getModel()).isEqualTo("gemini-2.5-flash");
        assertThat(utility.getDefaultOptions().getModel()).isEqualTo("gemini-2.5-flash-lite");
        assertThat(grounded).isNotSameAs(utility);
        assertThat(embedding.dimensions()).isEqualTo(384);

        assertThatThrownBy(() -> grounded.call(new Prompt("hi")))
                .isInstanceOf(GeminiProviderException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.API_KEY_MISSING);
        assertThatThrownBy(() -> utility.call(new Prompt("hi")))
                .isInstanceOf(GeminiProviderException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.API_KEY_MISSING);
        assertThatThrownBy(() -> embedding.call(new EmbeddingRequest(List.of("hi"), null)))
                .isInstanceOf(GeminiProviderException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.API_KEY_MISSING);
        assertThatThrownBy(() -> embedding.embed(new Document("hi")))
                .isInstanceOf(GeminiProviderException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.API_KEY_MISSING);

        assertThatThrownBy(() -> grounded.stream(new Prompt("hi")).blockFirst())
                .isInstanceOf(GeminiProviderException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.API_KEY_MISSING);

        // Dimension mismatch fails startup/bean creation loudly
        GeminiProperties badDim = new GeminiProperties();
        badDim.getEmbedding().setDimensions(768);
        assertThatThrownBy(() -> config.travelDeskEmbeddingModel(badDim))
                .isInstanceOf(GeminiProviderException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMBEDDING_DIMENSION_MISMATCH);
    }

    @Test
    void modelRoutingService_routesToSeparateModelsAndExtractsUsage() {
        GeminiProperties props = new GeminiProperties();
        props.setApiKey("dummy-test-key");
        props.setMaxRetries(0);

        ChatModel grounded = mock(ChatModel.class);
        ChatModel utility = mock(ChatModel.class);

        ChatResponse groundedResp = new ChatResponse(
                List.of(new Generation(new AssistantMessage("Domestic hotel cap is INR 6,500 [POL-APEX-TRV-2026-001 v1.0 Sec 3.2]."))),
                ChatResponseMetadata.builder().usage(new DefaultUsage(120, 30, 150)).build()
        );
        ChatResponse utilityResp = new ChatResponse(
                List.of(new Generation(new AssistantMessage("{\"intent\":\"POLICY_QUERY\",\"confidence\":0.95}"))),
                ChatResponseMetadata.builder().usage(new DefaultUsage(60, 20, 80)).build()
        );
        when(grounded.call(any(Prompt.class))).thenReturn(groundedResp);
        when(utility.call(any(Prompt.class))).thenReturn(utilityResp);

        ModelRoutingService router = new ModelRoutingService(grounded, utility, new GeminiExecutionGuard(props), props);

        ModelResult gRes = router.callGrounded(new Prompt("Bengaluru hotel cap?"));
        assertThat(gRes.role()).isEqualTo(ModelRole.GROUNDED_ANSWER);
        assertThat(gRes.modelName()).isEqualTo("gemini-2.5-flash");
        assertThat(gRes.inputTokens()).isEqualTo(120);
        assertThat(gRes.outputTokens()).isEqualTo(30);
        assertThat(gRes.totalTokens()).isEqualTo(150);
        verify(grounded).call(any(Prompt.class));
        verifyNoInteractions(utility);

        ModelResult uRes = router.callUtility(new Prompt("Classify"));
        assertThat(uRes.role()).isEqualTo(ModelRole.UTILITY);
        assertThat(uRes.modelName()).isEqualTo("gemini-2.5-flash-lite");
        assertThat(uRes.totalTokens()).isEqualTo(80);

        var summary = router.activeConfiguration();
        assertThat(summary.geminiApiKeyConfigured()).isTrue();
        assertThat(summary.groundedModel()).isEqualTo("gemini-2.5-flash");
        assertThat(summary.utilityModel()).isEqualTo("gemini-2.5-flash-lite");
        assertThat(summary.embeddingModel()).isEqualTo("gemini-embedding-001");
        assertThat(summary.embeddingDimensions()).isEqualTo(384);
    }

    @Test
    void modelRoutingService_rejectsEmptyTextAndMissingGeneration() {
        GeminiProperties props = new GeminiProperties();
        props.setMaxRetries(0);
        ChatModel grounded = mock(ChatModel.class);
        ChatModel utility = mock(ChatModel.class);
        when(grounded.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of()));
        when(utility.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("   ")))));

        ModelRoutingService router = new ModelRoutingService(grounded, utility, new GeminiExecutionGuard(props), props);
        assertThatThrownBy(() -> router.callGrounded(new Prompt("x")))
                .isInstanceOf(GeminiProviderException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_RESPONSE);
        assertThatThrownBy(() -> router.callUtility(new Prompt("x")))
                .isInstanceOf(GeminiProviderException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_RESPONSE);
    }
}

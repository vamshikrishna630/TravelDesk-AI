package com.traveldesk.api.ai;

import com.traveldesk.api.ai.EmbeddingService.EmbeddingVector;
import com.traveldesk.api.ai.GeminiProviderException.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EmbeddingServiceTest {

    @Test
    void generates384DimL2NormalizedVectorsConsistentlyForDocumentsAndQueries() {
        GeminiProperties props = new GeminiProperties();
        props.setMaxRetries(0);
        EmbeddingModel mockModel = mock(EmbeddingModel.class);

        float[] raw = new float[384];
        for (int i = 0; i < 384; i++) {
            raw[i] = (i % 7) + 1.0f;
        }
        when(mockModel.embed(anyString())).thenReturn(raw);

        EmbeddingService service = new EmbeddingService(mockModel, props, new GeminiExecutionGuard(props));

        EmbeddingVector docVec = service.embedDocument("Apex domestic hotel cap is INR 6,500.");
        EmbeddingVector queryVec = service.embedQuery("Bengaluru hotel cap?");

        assertThat(docVec.dimensions()).isEqualTo(384);
        assertThat(queryVec.dimensions()).isEqualTo(384);
        assertThat(docVec.values()).hasSize(384);
        assertThat(docVec.l2Normalized()).isTrue();
        assertThat(docVec.model()).isEqualTo("gemini-embedding-001");
        assertThat(norm(docVec.values())).isCloseTo(1.0, within(1e-5));
        assertThat(norm(queryVec.values())).isCloseTo(1.0, within(1e-5));
        assertThat(service.embeddingMetadata())
                .containsEntry("embeddingModel", "gemini-embedding-001")
                .containsEntry("embeddingDimensions", 384)
                .containsEntry("l2Normalized", true);
    }

    @Test
    void rejectsMismatchedDimensionsWithoutTruncatingOrPadding() {
        GeminiProperties props = new GeminiProperties();
        props.setMaxRetries(0);
        EmbeddingModel mockModel = mock(EmbeddingModel.class);
        when(mockModel.embed(anyString())).thenReturn(new float[768]);

        EmbeddingService service = new EmbeddingService(mockModel, props, new GeminiExecutionGuard(props));

        assertThatThrownBy(() -> service.embedDocument("doc"))
                .isInstanceOf(GeminiProviderException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMBEDDING_DIMENSION_MISMATCH);
    }

    @Test
    void rejectsBlankTextZeroVectorAndNonFiniteValues() {
        GeminiProperties props = new GeminiProperties();
        props.setMaxRetries(0);
        EmbeddingModel mockModel = mock(EmbeddingModel.class);
        EmbeddingService service = new EmbeddingService(mockModel, props, new GeminiExecutionGuard(props));

        assertThatThrownBy(() -> service.embedQuery("  "))
                .isInstanceOf(IllegalArgumentException.class);

        when(mockModel.embed("zero")).thenReturn(new float[384]);
        assertThatThrownBy(() -> service.embedDocument("zero"))
                .isInstanceOf(GeminiProviderException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_RESPONSE);

        float[] bad = new float[384];
        bad[0] = Float.NaN;
        when(mockModel.embed("nan")).thenReturn(bad);
        assertThatThrownBy(() -> service.embedDocument("nan"))
                .isInstanceOf(GeminiProviderException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_RESPONSE);
    }

    private double norm(float[] vector) {
        double sum = 0.0;
        for (float v : vector) {
            sum += (double) v * v;
        }
        return Math.sqrt(sum);
    }
}

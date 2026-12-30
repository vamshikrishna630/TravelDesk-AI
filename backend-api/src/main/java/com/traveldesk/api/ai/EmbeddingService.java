package com.traveldesk.api.ai;

import com.traveldesk.api.ai.GeminiProviderException.ErrorCode;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * Generates embeddings consistently for both document ingestion and query retrieval
 * using the single configured Gemini embedding model (gemini-embedding-001, 384 dims)
 * compatible with MariaDB vector_store.embedding VECTOR(384).
 *
 * Enforces exact dimension equality (never truncates or pads vectors) and applies
 * L2 normalization as recommended by Google AI Studio docs when output_dimensionality < 3072.
 */
@Service
public class EmbeddingService {

    private final EmbeddingModel embeddingModel;
    private final GeminiProperties properties;
    private final GeminiExecutionGuard executionGuard;

    public EmbeddingService(
            @Qualifier("travelDeskEmbeddingModel") EmbeddingModel embeddingModel,
            GeminiProperties properties,
            GeminiExecutionGuard executionGuard
    ) {
        this.embeddingModel = embeddingModel;
        this.properties = properties;
        this.executionGuard = executionGuard;
    }

    public EmbeddingVector embedDocument(String text) {
        return generate("DOCUMENT", text);
    }

    public EmbeddingVector embedQuery(String query) {
        return generate("QUERY", query);
    }

    public int expectedDimensions() {
        return properties.getEmbedding().getDimensions();
    }

    public String modelName() {
        return properties.getEmbedding().getModel();
    }

    public Map<String, Object> embeddingMetadata() {
        return Map.of(
                "embeddingModel", modelName(),
                "embeddingDimensions", expectedDimensions(),
                "l2Normalized", properties.getEmbedding().isL2Normalize()
        );
    }

    private EmbeddingVector generate(String purpose, String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Text for embedding must not be blank");
        }
        int expectedDim = properties.getEmbedding().getDimensions();
        float[] vector = executionGuard.execute("EMBEDDING_" + purpose, () -> embeddingModel.embed(text.trim()));
        if (vector == null || vector.length != expectedDim) {
            int actual = vector == null ? 0 : vector.length;
            throw new GeminiProviderException(
                    ErrorCode.EMBEDDING_DIMENSION_MISMATCH,
                    "EMBEDDING",
                    "Expected embedding dimension " + expectedDim + " for MariaDB VECTOR(" + expectedDim
                            + ") but received " + actual + ". Refusing to truncate or pad."
            );
        }
        float[] finalVector = properties.getEmbedding().isL2Normalize() ? l2Normalize(vector) : vector.clone();
        return new EmbeddingVector(finalVector, modelName(), finalVector.length, properties.getEmbedding().isL2Normalize());
    }

    static float[] l2Normalize(float[] input) {
        double sumSq = 0.0;
        for (float v : input) {
            if (!Float.isFinite(v)) {
                throw new GeminiProviderException(
                        ErrorCode.INVALID_RESPONSE,
                        "EMBEDDING",
                        "Embedding vector contains non-finite value (NaN/Infinity)."
                );
            }
            sumSq += (double) v * v;
        }
        if (sumSq == 0.0) {
            throw new GeminiProviderException(
                    ErrorCode.INVALID_RESPONSE,
                    "EMBEDDING",
                    "Embedding vector has zero magnitude and cannot be L2-normalized."
            );
        }
        double norm = Math.sqrt(sumSq);
        float[] normalized = new float[input.length];
        for (int i = 0; i < input.length; i++) {
            normalized[i] = (float) (input[i] / norm);
        }
        return normalized;
    }

    public record EmbeddingVector(
            float[] values,
            String model,
            int dimensions,
            boolean l2Normalized
    ) {
    }
}

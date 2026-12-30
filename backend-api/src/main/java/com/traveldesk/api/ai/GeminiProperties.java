package com.traveldesk.api.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Strongly-typed configuration for Google Gemini integration using one shared API key
 * and two logically independent model roles (Grounded Answer Model & Utility Model)
 * plus a MariaDB VECTOR(384)-compatible embedding model.
 */
@ConfigurationProperties(prefix = "traveldesk.ai.gemini")
public class GeminiProperties {

    private String apiKey = "";
    private int timeoutSeconds = 30;
    private int maxRetries = 2;
    private long retryBackoffMillis = 500L;
    private ChatModelConfig grounded = new ChatModelConfig("gemini-2.5-flash", 0.2, 2048, 0.9);
    private ChatModelConfig utility = new ChatModelConfig("gemini-2.5-flash-lite", 0.0, 512, 0.8);
    private EmbeddingConfig embedding = new EmbeddingConfig("gemini-embedding-001", 384, true);

    public boolean isApiKeyConfigured() {
        return apiKey != null && !apiKey.isBlank();
    }

    public String getApiKey() { return apiKey; }
    public void setApiKey(String apiKey) { this.apiKey = apiKey != null ? apiKey.trim() : ""; }
    public int getTimeoutSeconds() { return timeoutSeconds; }
    public void setTimeoutSeconds(int timeoutSeconds) { this.timeoutSeconds = Math.max(1, timeoutSeconds); }
    public int getMaxRetries() { return maxRetries; }
    public void setMaxRetries(int maxRetries) { this.maxRetries = Math.max(0, maxRetries); }
    public long getRetryBackoffMillis() { return retryBackoffMillis; }
    public void setRetryBackoffMillis(long retryBackoffMillis) { this.retryBackoffMillis = Math.max(10L, retryBackoffMillis); }
    public ChatModelConfig getGrounded() { return grounded; }
    public void setGrounded(ChatModelConfig grounded) { this.grounded = grounded; }
    public ChatModelConfig getUtility() { return utility; }
    public void setUtility(ChatModelConfig utility) { this.utility = utility; }
    public EmbeddingConfig getEmbedding() { return embedding; }
    public void setEmbedding(EmbeddingConfig embedding) { this.embedding = embedding; }

    public static class ChatModelConfig {
        private String model;
        private double temperature;
        private int maxOutputTokens;
        private double topP;

        public ChatModelConfig() {
        }

        public ChatModelConfig(String model, double temperature, int maxOutputTokens, double topP) {
            this.model = model;
            this.temperature = temperature;
            this.maxOutputTokens = maxOutputTokens;
            this.topP = topP;
        }

        public String getModel() { return model; }
        public void setModel(String model) { this.model = model; }
        public double getTemperature() { return temperature; }
        public void setTemperature(double temperature) { this.temperature = temperature; }
        public int getMaxOutputTokens() { return maxOutputTokens; }
        public void setMaxOutputTokens(int maxOutputTokens) { this.maxOutputTokens = maxOutputTokens; }
        public double getTopP() { return topP; }
        public void setTopP(double topP) { this.topP = topP; }
    }

    public static class EmbeddingConfig {
        private String model = "gemini-embedding-001";
        private int dimensions = 384;
        private boolean l2Normalize = true;

        public EmbeddingConfig() {
        }

        public EmbeddingConfig(String model, int dimensions, boolean l2Normalize) {
            this.model = model;
            this.dimensions = dimensions;
            this.l2Normalize = l2Normalize;
        }

        public String getModel() { return model; }
        public void setModel(String model) { this.model = model; }
        public int getDimensions() { return dimensions; }
        public void setDimensions(int dimensions) { this.dimensions = dimensions; }
        public boolean isL2Normalize() { return l2Normalize; }
        public void setL2Normalize(boolean l2Normalize) { this.l2Normalize = l2Normalize; }
    }
}

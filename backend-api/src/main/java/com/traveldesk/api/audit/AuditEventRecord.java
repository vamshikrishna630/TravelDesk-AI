package com.traveldesk.api.audit;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Immutable Section 4.9 structured audit event record persisted as UTF-8 JSON by FileSystemTools.
 */
public record AuditEventRecord(
        String eventId,
        String conversationId,
        String sessionId,
        String requestId,
        String traceId,
        Instant timestamp,
        String actor,
        String role,
        String stage,
        String redactedInput,
        String redactedOutput,
        String component,
        Timing timing,
        ModelUsage modelUsage,
        RetrievalMetadata retrieval,
        Decision decision,
        String status,
        String error,
        List<String> redactionsApplied
) {

    public record Timing(
            Instant start,
            Instant end,
            long durationMs
    ) {
    }

    public record ModelUsage(
            String model,
            int inputTokens,
            int outputTokens,
            int cachedTokens,
            int totalTokens
    ) {
        public static ModelUsage none() {
            return new ModelUsage("NONE", 0, 0, 0, 0);
        }
    }

    public record RetrievalMetadata(
            List<String> documentIds,
            List<String> chunkIds,
            List<String> versions,
            List<Double> similarityScores,
            Map<String, String> filters,
            double minSimilarity
    ) {
        public static RetrievalMetadata none() {
            return new RetrievalMetadata(List.of(), List.of(), List.of(), List.of(), Map.of(), 0.50);
        }
    }

    public record Decision(
            String outcome,
            String reasonCode,
            String policyNotes
    ) {
    }
}

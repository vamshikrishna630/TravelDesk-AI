package com.traveldesk.api.ai;

import com.traveldesk.api.ai.GeminiProviderException.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Guards all Gemini model calls with bounded timeouts, bounded retries for transient
 * rate-limit / availability errors, invalid-response detection, and explicit error mapping.
 * Never falls back silently to an unrelated provider.
 */
@Service
public class GeminiExecutionGuard {

    private static final Logger log = LoggerFactory.getLogger(GeminiExecutionGuard.class);

    private final GeminiProperties properties;

    public GeminiExecutionGuard(GeminiProperties properties) {
        this.properties = properties;
    }

    public <T> T execute(String modelRole, Supplier<T> operation) {
        int maxAttempts = 1 + Math.max(0, properties.getMaxRetries());
        GeminiProviderException lastFailure = null;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                T result = CompletableFuture.supplyAsync(operation)
                        .get(properties.getTimeoutSeconds(), TimeUnit.SECONDS);
                if (result == null) {
                    throw new GeminiProviderException(
                            ErrorCode.INVALID_RESPONSE,
                            modelRole,
                            "Gemini returned an empty/null response for role " + modelRole + "."
                    );
                }
                return result;
            } catch (TimeoutException ex) {
                lastFailure = new GeminiProviderException(
                        ErrorCode.TIMEOUT,
                        modelRole,
                        "Gemini request timed out after " + properties.getTimeoutSeconds() + "s for role " + modelRole + ".",
                        ex
                );
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new GeminiProviderException(
                        ErrorCode.PROVIDER_UNAVAILABLE,
                        modelRole,
                        "Gemini request interrupted for role " + modelRole + ".",
                        ex
                );
            } catch (ExecutionException ex) {
                Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                GeminiProviderException classified = classify(modelRole, cause);
                if (!isRetryable(classified.getErrorCode())) {
                    throw classified;
                }
                lastFailure = classified;
            } catch (GeminiProviderException ex) {
                if (!isRetryable(ex.getErrorCode())) {
                    throw ex;
                }
                lastFailure = ex;
            }

            if (attempt < maxAttempts) {
                sleepBackoff(attempt);
                log.warn("Retrying Gemini call for role {} (attempt {}/{}) after {}",
                        modelRole, attempt + 1, maxAttempts, lastFailure.getErrorCode());
            }
        }
        throw lastFailure != null
                ? lastFailure
                : new GeminiProviderException(ErrorCode.PROVIDER_UNAVAILABLE, modelRole, "Gemini request failed.");
    }

    GeminiProviderException classify(String modelRole, Throwable cause) {
        if (cause instanceof GeminiProviderException gpe) {
            return gpe;
        }
        String msg = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
        String lower = msg.toLowerCase(Locale.ROOT);
        if (lower.contains("429") || lower.contains("rate limit") || lower.contains("quota") || lower.contains("resource_exhausted")) {
            return new GeminiProviderException(ErrorCode.RATE_LIMITED, modelRole, "Gemini rate limit reached: " + msg, cause);
        }
        if (lower.contains("timeout") || lower.contains("timed out") || lower.contains("deadline")) {
            return new GeminiProviderException(ErrorCode.TIMEOUT, modelRole, "Gemini request timed out: " + msg, cause);
        }
        if (lower.contains("api key") || lower.contains("unauthorized") || lower.contains("401")) {
            return new GeminiProviderException(ErrorCode.API_KEY_MISSING, modelRole, "Gemini API authentication failed: " + msg, cause);
        }
        if (lower.contains("invalid") || lower.contains("malformed") || lower.contains("parse")) {
            return new GeminiProviderException(ErrorCode.INVALID_RESPONSE, modelRole, "Gemini returned an invalid response: " + msg, cause);
        }
        return new GeminiProviderException(ErrorCode.PROVIDER_UNAVAILABLE, modelRole, "Gemini provider unavailable: " + msg, cause);
    }

    private boolean isRetryable(ErrorCode code) {
        return code == ErrorCode.RATE_LIMITED || code == ErrorCode.TIMEOUT || code == ErrorCode.PROVIDER_UNAVAILABLE;
    }

    private void sleepBackoff(int attempt) {
        long delayMs = properties.getRetryBackoffMillis() * attempt;
        try {
            Thread.sleep(Math.min(delayMs, 3000L));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}

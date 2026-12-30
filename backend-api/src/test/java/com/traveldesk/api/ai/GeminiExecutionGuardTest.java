package com.traveldesk.api.ai;

import com.traveldesk.api.ai.GeminiProviderException.ErrorCode;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GeminiExecutionGuardTest {

    @Test
    void retriesOnTransientRateLimitAndSucceeds() {
        GeminiProperties props = new GeminiProperties();
        props.setMaxRetries(2);
        props.setRetryBackoffMillis(10L);
        GeminiExecutionGuard guard = new GeminiExecutionGuard(props);

        AtomicInteger attempts = new AtomicInteger();
        String result = guard.execute("UTILITY", () -> {
            if (attempts.incrementAndGet() < 2) {
                throw new RuntimeException("HTTP 429 RESOURCE_EXHAUSTED rate limit");
            }
            return "ok";
        });

        assertThat(result).isEqualTo("ok");
        assertThat(attempts.get()).isEqualTo(2);
    }

    @Test
    void doesNotRetryNonRetryableApiKeyOrInvalidResponseErrors() {
        GeminiProperties props = new GeminiProperties();
        props.setMaxRetries(3);
        props.setRetryBackoffMillis(10L);
        GeminiExecutionGuard guard = new GeminiExecutionGuard(props);

        AtomicInteger keyAttempts = new AtomicInteger();
        assertThatThrownBy(() -> guard.execute("GROUNDED", () -> {
            keyAttempts.incrementAndGet();
            throw new GeminiProviderException(ErrorCode.API_KEY_MISSING, "GROUNDED", "missing");
        })).isInstanceOf(GeminiProviderException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.API_KEY_MISSING);
        assertThat(keyAttempts.get()).isEqualTo(1);

        assertThatThrownBy(() -> guard.execute("UTILITY", () -> null))
                .isInstanceOf(GeminiProviderException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_RESPONSE);
    }

    @Test
    void enforcesTimeoutAndClassifiesErrors() {
        GeminiProperties props = new GeminiProperties();
        props.setTimeoutSeconds(1);
        props.setMaxRetries(0);
        GeminiExecutionGuard guard = new GeminiExecutionGuard(props);

        assertThatThrownBy(() -> guard.execute("GROUNDED", () -> {
            try {
                Thread.sleep(2500L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            return "late";
        })).isInstanceOf(GeminiProviderException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TIMEOUT);

        assertThat(guard.classify("R", new RuntimeException("429 quota")).getErrorCode()).isEqualTo(ErrorCode.RATE_LIMITED);
        assertThat(guard.classify("R", new RuntimeException("deadline exceeded timed out")).getErrorCode()).isEqualTo(ErrorCode.TIMEOUT);
        assertThat(guard.classify("R", new RuntimeException("401 invalid api key")).getErrorCode()).isEqualTo(ErrorCode.API_KEY_MISSING);
        assertThat(guard.classify("R", new RuntimeException("malformed json parse error")).getErrorCode()).isEqualTo(ErrorCode.INVALID_RESPONSE);
        assertThat(guard.classify("R", new RuntimeException("connection refused")).getErrorCode()).isEqualTo(ErrorCode.PROVIDER_UNAVAILABLE);
    }
}

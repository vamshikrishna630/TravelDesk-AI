package com.traveldesk.api.ai;

/**
 * Explicit typed error raised on Gemini provider failures.
 * TravelDesk AI never silently falls back to an unrelated provider.
 */
public class GeminiProviderException extends RuntimeException {

    private final ErrorCode errorCode;
    private final String modelRole;

    public GeminiProviderException(ErrorCode errorCode, String modelRole, String message) {
        super(message);
        this.errorCode = errorCode;
        this.modelRole = modelRole;
    }

    public GeminiProviderException(ErrorCode errorCode, String modelRole, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
        this.modelRole = modelRole;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public String getModelRole() {
        return modelRole;
    }

    public enum ErrorCode {
        API_KEY_MISSING,
        TIMEOUT,
        RATE_LIMITED,
        PROVIDER_UNAVAILABLE,
        INVALID_RESPONSE,
        EMBEDDING_DIMENSION_MISMATCH
    }
}

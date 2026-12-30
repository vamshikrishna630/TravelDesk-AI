package com.traveldesk.api.audit;

public final class AuditExceptions {

    private AuditExceptions() {
    }

    public static class AuditPathTraversalException extends RuntimeException {
        public AuditPathTraversalException(String message) {
            super(message);
        }
    }

    public static class AuditWriteException extends RuntimeException {
        public AuditWriteException(String message, Throwable cause) {
            super(message, cause);
        }

        public AuditWriteException(String message) {
            super(message);
        }
    }
}

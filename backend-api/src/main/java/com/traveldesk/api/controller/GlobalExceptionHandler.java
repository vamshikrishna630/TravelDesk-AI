package com.traveldesk.api.controller;

import com.traveldesk.api.audit.AuditExceptions.AuditPathTraversalException;
import com.traveldesk.api.audit.AuditExceptions.AuditWriteException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(AuditPathTraversalException.class)
    public ResponseEntity<Map<String, Object>> handlePathTraversal(AuditPathTraversalException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                "status", "BLOCKED",
                "reasonCode", "PATH_TRAVERSAL_BLOCKED",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(AuditWriteException.class)
    public ResponseEntity<Map<String, Object>> handleAuditWriteFailure(AuditWriteException ex) {
        // Never silently drop audit failures or claim success.
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                "status", "AUDIT_FAILURE",
                "reasonCode", "AUDIT_WRITE_FAILED",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Map<String, Object>> handleAccessDenied(AccessDeniedException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                "status", "DENIED",
                "reasonCode", "RBAC_DENIED",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler({IllegalArgumentException.class, MethodArgumentNotValidException.class})
    public ResponseEntity<Map<String, Object>> handleBadRequest(Exception ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                "status", "INVALID",
                "reasonCode", "INVALID_REQUEST",
                "message", ex.getMessage() != null ? ex.getMessage() : "Invalid request"
        ));
    }
}

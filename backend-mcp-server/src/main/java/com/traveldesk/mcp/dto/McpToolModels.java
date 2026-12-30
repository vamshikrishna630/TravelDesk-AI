package com.traveldesk.mcp.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public final class McpToolModels {

    private McpToolModels() {
    }

    public record BookingTransactionRequest(
            String employeeRef,
            String itinerarySummary,
            String origin,
            String destination,
            LocalDate travelDate,
            LocalDate returnDate,
            BigDecimal amount,
            String currency,
            String confirmation,
            String idempotencyKey,
            String actorRole,
            String hitlApprovalRef,
            String policyCheckStatus
    ) {
    }

    public record BookingTransactionResponse(
            String bookingRef,
            String status,
            String idempotencyKey,
            boolean idempotentReplay,
            String employeeRef,
            String itinerarySummary,
            BigDecimal amount,
            String currency,
            String confirmation,
            String policyCheckStatus,
            Instant createdAt,
            String message
    ) {
    }

    public record BookingStatusRequest(
            String bookingRef,
            String requesterRef,
            String requesterRole
    ) {
    }

    public record BookingStatusResponse(
            String bookingRef,
            String status,
            boolean authorized,
            boolean found,
            String employeeRef,
            String itinerarySummary,
            BigDecimal amount,
            String currency,
            Instant lastUpdatedAt,
            String permittedNextAction,
            long historyCount,
            String reasonCode,
            String message
    ) {
    }

    public record EscalationRequest(
            String bookingRef,
            String employeeRef,
            String reason,
            String priority,
            String redactedDetails,
            String actorRole
    ) {
    }

    public record EscalationResponse(
            String escalationRef,
            String bookingRef,
            String status,
            String priority,
            String assignedQueue,
            Instant createdAt,
            String message
    ) {
    }
}

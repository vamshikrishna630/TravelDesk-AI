package com.traveldesk.api.workflow;

import com.traveldesk.api.security.Role;

import java.time.Instant;
import java.util.List;

public final class WorkflowModels {

    private WorkflowModels() {
    }

    public enum WorkflowType {
        NONE,
        BOOKING_APPROVAL,
        CANCELLATION_HITL,
        DISRUPTION_ESCALATION,
        CLARIFICATION
    }

    public enum ApprovalDecisionStatus {
        PENDING,
        APPROVED,
        REJECTED
    }

    public record IntentClassificationResult(
            TravelIntent intent,
            double confidence,
            boolean outOfDomain,
            boolean needsClarification,
            String clarificationQuestion,
            String bookingRef,
            String origin,
            String destination,
            String travelDate,
            String returnDate,
            String cancellationReason,
            String tripType,
            String summary
    ) {
    }

    public record WorkflowRouteResult(
            TravelIntent intent,
            WorkflowType workflowType,
            Role approvalOwner,
            boolean createsApprovalRequest,
            boolean autoExecuteAllowed,
            String reasonCode,
            List<String> missingRequiredFields,
            String guidanceMessage
    ) {
    }

    public record ApprovalTaskRecord(
            String taskId,
            WorkflowType workflowType,
            String bookingRef,
            String requesterEmployeeRef,
            Role assignedRole,
            ApprovalDecisionStatus status,
            String decidedByEmployeeRef,
            Role decidedByRole,
            String decisionRationale,
            Instant createdAt,
            Instant decidedAt
    ) {
    }
}

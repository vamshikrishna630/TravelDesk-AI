package com.traveldesk.api.workflow;

import com.traveldesk.api.security.AuthenticatedActor;
import com.traveldesk.api.security.Role;
import com.traveldesk.api.workflow.WorkflowModels.ApprovalDecisionStatus;
import com.traveldesk.api.workflow.WorkflowModels.ApprovalTaskRecord;
import com.traveldesk.api.workflow.WorkflowModels.WorkflowType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

/**
 * Enforces strict separation of duties between Travel Coordinator (new booking approval)
 * and Human Approver (cancellation HITL approval), blocks self-approval, and prevents
 * premature booking-accepted claims or pre-approval cancellation execution.
 */
@Service
public class ApprovalGuardService {

    public void requireTravelCoordinatorDecision(AuthenticatedActor actor, String requesterEmployeeRef) {
        if (actor == null || actor.role() != Role.TRAVEL_COORDINATOR) {
            throw new AccessDeniedException(
                    "Only TRAVEL_COORDINATOR may accept or reject new booking requests.");
        }
        preventSelfApproval(actor, requesterEmployeeRef);
    }

    public void requireHumanApproverHitlDecision(AuthenticatedActor actor, String requesterEmployeeRef) {
        if (actor == null || actor.role() != Role.HUMAN_APPROVER) {
            throw new AccessDeniedException(
                    "Only HUMAN_APPROVER may approve or reject HITL cancellation requests.");
        }
        preventSelfApproval(actor, requesterEmployeeRef);
    }

    public void requireBookingOwnershipOrPrivileged(AuthenticatedActor actor, String ownerEmployeeRef) {
        if (actor == null || !actor.canViewBookingOf(ownerEmployeeRef)) {
            throw new AccessDeniedException(
                    "Caller is not authorized to access this booking or approval record.");
        }
    }

    public void requireCancellationApprovedBeforeExecution(ApprovalTaskRecord hitlTask) {
        if (hitlTask == null) {
            throw new IllegalStateException("Cancellation cannot execute without a HITL approval record.");
        }
        if (hitlTask.workflowType() != WorkflowType.CANCELLATION_HITL) {
            throw new IllegalStateException("Task is not a CANCELLATION_HITL workflow record.");
        }
        if (hitlTask.status() != ApprovalDecisionStatus.APPROVED) {
            throw new IllegalStateException(
                    "Cancellation cannot execute before explicit HUMAN_APPROVER approval (current status="
                            + hitlTask.status() + ").");
        }
        if (hitlTask.decidedByRole() != Role.HUMAN_APPROVER) {
            throw new IllegalStateException(
                    "Cancellation approval must be recorded by HUMAN_APPROVER.");
        }
    }

    public void assertCanRepresentBookingAsAccepted(String bookingRef, String status) {
        if (bookingRef == null || !bookingRef.startsWith("TD-BK-") || !"CONFIRMED".equalsIgnoreCase(status)) {
            throw new IllegalStateException(
                    "Booking cannot be represented as accepted/confirmed before TRAVEL_COORDINATOR approval and CONFIRMED booking reference issuance.");
        }
    }

    private void preventSelfApproval(AuthenticatedActor actor, String requesterEmployeeRef) {
        if (requesterEmployeeRef != null
                && actor.employeeRef() != null
                && actor.employeeRef().equalsIgnoreCase(requesterEmployeeRef.trim())) {
            throw new AccessDeniedException("Self-approval is strictly prohibited.");
        }
    }
}

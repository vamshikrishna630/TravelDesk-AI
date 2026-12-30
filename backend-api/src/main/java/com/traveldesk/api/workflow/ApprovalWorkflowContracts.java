package com.traveldesk.api.workflow;

import com.traveldesk.api.security.AuthenticatedActor;
import com.traveldesk.api.workflow.WorkflowModels.ApprovalTaskRecord;
import com.traveldesk.api.workflow.WorkflowModels.IntentClassificationResult;

/**
 * Clean integration contracts separating future M3.2 booking approval workflow
 * (Travel Coordinator) from HITL cancellation approval workflow (Human Approver).
 */
public final class ApprovalWorkflowContracts {

    private ApprovalWorkflowContracts() {
    }

    /**
     * Workflow A — New Booking Acceptance/Rejection owned by TRAVEL_COORDINATOR.
     */
    public interface BookingApprovalPort {
        ApprovalTaskRecord submitBookingRequestForCoordinator(AuthenticatedActor requester, IntentClassificationResult details);

        ApprovalTaskRecord decideBookingRequest(AuthenticatedActor coordinator, String taskId, boolean accept, String rationale);
    }

    /**
     * Workflow B — Existing Booking Cancellation HITL owned by HUMAN_APPROVER.
     */
    public interface CancellationHitlPort {
        ApprovalTaskRecord submitCancellationForHitl(AuthenticatedActor requester, String bookingRef, String reason);

        ApprovalTaskRecord decideCancellationHitl(AuthenticatedActor approver, String taskId, boolean approve, String rationale);

        void executeApprovedCancellation(AuthenticatedActor executor, ApprovalTaskRecord approvedHitlTask);
    }
}

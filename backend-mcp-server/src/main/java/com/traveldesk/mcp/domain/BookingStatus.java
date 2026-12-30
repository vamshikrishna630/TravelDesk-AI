package com.traveldesk.mcp.domain;

public enum BookingStatus {
    DRAFT,
    PENDING_HITL,
    CONFIRMED,
    CHANGE_REQUESTED,
    CANCELLED,
    REJECTED,
    ESCALATED,
    COMPLETED;

    public String permittedNextAction() {
        return switch (this) {
            case DRAFT -> "COMPLETE_DETAILS_AND_SUBMIT_POLICY_CHECK";
            case PENDING_HITL -> "AWAIT_COORDINATOR_APPROVAL";
            case CONFIRMED -> "REQUEST_CHANGE_OR_CANCEL_OR_ESCALATE";
            case CHANGE_REQUESTED -> "AWAIT_CHANGE_CONFIRMATION_OR_CANCEL";
            case CANCELLED -> "CREATE_NEW_BOOKING_OR_ESCALATE_REFUND";
            case REJECTED -> "ESCALATE_DISPUTE_OR_SUBMIT_COMPLIANT_ALTERNATIVE";
            case ESCALATED -> "AWAIT_SUPPORT_QUEUE_RESOLUTION";
            case COMPLETED -> "SUBMIT_EXPENSE_REPORT_OR_NO_ACTION";
        };
    }
}

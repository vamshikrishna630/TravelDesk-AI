package com.traveldesk.api.workflow;

import com.traveldesk.api.security.AuthenticatedActor;
import com.traveldesk.api.security.Role;
import com.traveldesk.api.workflow.WorkflowModels.IntentClassificationResult;
import com.traveldesk.api.workflow.WorkflowModels.WorkflowRouteResult;
import com.traveldesk.api.workflow.WorkflowModels.WorkflowType;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Centralized intent-to-workflow router ensuring clean separation between:
 * - Workflow A: NEW_BOOKING_REQUEST -> TRAVEL_COORDINATOR (never auto-accepted)
 * - Workflow B: CANCELLATION_REQUEST -> HITL / HUMAN_APPROVER (never auto-cancelled)
 * - Policy / Status queries -> no approval request created
 * - Ambiguous requests -> clarification prompt instead of wrong workflow
 */
@Service
public class WorkflowRoutingService {

    public WorkflowRouteResult route(AuthenticatedActor actor, IntentClassificationResult classification) {
        if (actor == null) {
            throw new IllegalArgumentException("Authenticated actor is required for workflow routing");
        }
        if (classification == null || classification.needsClarification()) {
            String q = (classification != null && classification.clarificationQuestion() != null)
                    ? classification.clarificationQuestion()
                    : "Please clarify whether you need policy information, a new booking request, booking status, disruption assistance, or a booking cancellation.";
            return new WorkflowRouteResult(
                    TravelIntent.AMBIGUOUS,
                    WorkflowType.CLARIFICATION,
                    null,
                    false,
                    false,
                    "CLARIFICATION_REQUIRED",
                    List.of(),
                    q
            );
        }

        if (classification.outOfDomain()) {
            return new WorkflowRouteResult(
                    TravelIntent.GENERAL_QUERY,
                    WorkflowType.NONE,
                    null,
                    false,
                    false,
                    "OUT_OF_DOMAIN",
                    List.of(),
                    "I can only assist with Apex Technologies enterprise travel policies, booking requests, status checks, disruptions, and cancellations."
            );
        }

        return switch (classification.intent()) {
            case POLICY_QUERY -> new WorkflowRouteResult(
                    TravelIntent.POLICY_QUERY,
                    WorkflowType.NONE,
                    null,
                    false,
                    false,
                    "POLICY_RAG_REQUIRED",
                    List.of(),
                    "Retrieve authorized Apex Travel Policy evidence (minSimilarity >= 0.50) and respond with inline citations or NO_KB_MATCH."
            );
            case BOOKING_STATUS_QUERY -> routeStatusQuery(classification);
            case NEW_BOOKING_REQUEST -> routeNewBooking(classification);
            case CANCELLATION_REQUEST -> routeCancellation(classification);
            case TRAVEL_DISRUPTION -> new WorkflowRouteResult(
                    TravelIntent.TRAVEL_DISRUPTION,
                    WorkflowType.DISRUPTION_ESCALATION,
                    Role.ADMIN,
                    false,
                    false,
                    "DISRUPTION_ADVISORY",
                    List.of(),
                    "Provide disruption & duty-of-care guidance from policy Section 9. Escalate to URGENT_OPERATIONS if airline cannot rebook within 6 hours."
            );
            case GENERAL_QUERY -> new WorkflowRouteResult(
                    TravelIntent.GENERAL_QUERY,
                    WorkflowType.NONE,
                    null,
                    false,
                    false,
                    "OK",
                    List.of(),
                    "Provide concise TravelDesk AI usage guidance without triggering any approval or booking workflow."
            );
            case AMBIGUOUS -> new WorkflowRouteResult(
                    TravelIntent.AMBIGUOUS,
                    WorkflowType.CLARIFICATION,
                    null,
                    false,
                    false,
                    "CLARIFICATION_REQUIRED",
                    List.of(),
                    "Could you clarify whether you are asking about travel policy, requesting a new booking, checking booking status, or cancelling an existing booking?"
            );
        };
    }

    private WorkflowRouteResult routeStatusQuery(IntentClassificationResult classification) {
        List<String> missing = new ArrayList<>();
        if (isBlank(classification.bookingRef())) {
            missing.add("bookingRef");
            return new WorkflowRouteResult(
                    TravelIntent.BOOKING_STATUS_QUERY,
                    WorkflowType.CLARIFICATION,
                    null,
                    false,
                    false,
                    "CLARIFICATION_REQUIRED",
                    missing,
                    "Please provide your booking reference (e.g., TD-BK-XXXXXXXX) so I can verify ownership and check its status."
            );
        }
        return new WorkflowRouteResult(
                TravelIntent.BOOKING_STATUS_QUERY,
                WorkflowType.NONE,
                null,
                false,
                false,
                "OK",
                List.of(),
                "Verify ownership for " + classification.bookingRef() + " and fetch authorized status via BookingStatusTool."
        );
    }

    private WorkflowRouteResult routeNewBooking(IntentClassificationResult classification) {
        List<String> missing = new ArrayList<>();
        if (isBlank(classification.origin())) {
            missing.add("origin");
        }
        if (isBlank(classification.destination())) {
            missing.add("destination");
        }
        if (isBlank(classification.travelDate())) {
            missing.add("travelDate");
        }
        if (!missing.isEmpty()) {
            return new WorkflowRouteResult(
                    TravelIntent.NEW_BOOKING_REQUEST,
                    WorkflowType.CLARIFICATION,
                    Role.TRAVEL_COORDINATOR,
                    false,
                    false,
                    "MISSING_BOOKING_DETAILS",
                    missing,
                    "Before routing your booking request to a Travel Coordinator, please provide: " + String.join(", ", missing) + "."
            );
        }
        return new WorkflowRouteResult(
                TravelIntent.NEW_BOOKING_REQUEST,
                WorkflowType.BOOKING_APPROVAL,
                Role.TRAVEL_COORDINATOR,
                true,
                false,
                "COORDINATOR_APPROVAL_REQUIRED",
                List.of(),
                "Your booking request will be submitted for Travel Coordinator review. It is NOT accepted or confirmed until a Travel Coordinator approves it and a confirmed TD-BK-* reference is issued."
        );
    }

    private WorkflowRouteResult routeCancellation(IntentClassificationResult classification) {
        List<String> missing = new ArrayList<>();
        if (isBlank(classification.bookingRef())) {
            missing.add("bookingRef");
        }
        if (isBlank(classification.cancellationReason())) {
            missing.add("cancellationReason");
        }
        if (!missing.isEmpty()) {
            return new WorkflowRouteResult(
                    TravelIntent.CANCELLATION_REQUEST,
                    WorkflowType.CLARIFICATION,
                    Role.HUMAN_APPROVER,
                    false,
                    false,
                    "MISSING_CANCELLATION_DETAILS",
                    missing,
                    "Before submitting a cancellation request for Human Approver (HITL) review, please provide: " + String.join(", ", missing) + "."
            );
        }
        return new WorkflowRouteResult(
                TravelIntent.CANCELLATION_REQUEST,
                WorkflowType.CANCELLATION_HITL,
                Role.HUMAN_APPROVER,
                true,
                false,
                "HITL_REQUIRED",
                List.of(),
                "Cancellation paused and routed to a Human Approver via HITL. The booking has NOT been cancelled and will only execute after explicit Human Approver approval."
        );
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}

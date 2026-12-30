package com.traveldesk.api.workflow;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.traveldesk.api.ai.ModelRoutingService;
import com.traveldesk.api.ai.ModelRoutingService.ModelResult;
import com.traveldesk.api.ai.ModelRoutingService.ModelRole;
import com.traveldesk.api.ai.prompt.PromptTemplateRegistry;
import com.traveldesk.api.pii.PiiRedactionService;
import com.traveldesk.api.security.AuthenticatedActor;
import com.traveldesk.api.security.Role;
import com.traveldesk.api.workflow.WorkflowModels.ApprovalDecisionStatus;
import com.traveldesk.api.workflow.WorkflowModels.ApprovalTaskRecord;
import com.traveldesk.api.workflow.WorkflowModels.IntentClassificationResult;
import com.traveldesk.api.workflow.WorkflowModels.WorkflowRouteResult;
import com.traveldesk.api.workflow.WorkflowModels.WorkflowType;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.security.access.AccessDeniedException;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IntentAndWorkflowRoutingTest {

    private final AuthenticatedActor employee = new AuthenticatedActor("emp1", "EMP-101", Role.EMPLOYEE, "INDIA");
    private final AuthenticatedActor otherEmployee = new AuthenticatedActor("emp2", "EMP-999", Role.EMPLOYEE, "INDIA");
    private final AuthenticatedActor coordinator = new AuthenticatedActor("coord1", "COORD-001", Role.TRAVEL_COORDINATOR, "INDIA");
    private final AuthenticatedActor selfCoordinator = new AuthenticatedActor("coordSelf", "EMP-101", Role.TRAVEL_COORDINATOR, "INDIA");
    private final AuthenticatedActor approver = new AuthenticatedActor("appr1", "APPR-001", Role.HUMAN_APPROVER, "INDIA");
    private final AuthenticatedActor selfApprover = new AuthenticatedActor("apprSelf", "EMP-101", Role.HUMAN_APPROVER, "INDIA");

    private final WorkflowRoutingService routingService = new WorkflowRoutingService();
    private final ApprovalGuardService guardService = new ApprovalGuardService();

    @Test
    void newBookingRequest_routesToTravelCoordinatorAndNeverClaimsAccepted() {
        IntentClassificationResult complete = new IntentClassificationResult(
                TravelIntent.NEW_BOOKING_REQUEST, 0.95, false, false, null,
                null, "Mysore", "Chennai", "2026-11-10", "2026-11-12", null, "DOMESTIC", "Mysore to Chennai"
        );
        WorkflowRouteResult route = routingService.route(employee, complete);

        assertThat(route.workflowType()).isEqualTo(WorkflowType.BOOKING_APPROVAL);
        assertThat(route.approvalOwner()).isEqualTo(Role.TRAVEL_COORDINATOR);
        assertThat(route.createsApprovalRequest()).isTrue();
        assertThat(route.autoExecuteAllowed()).isFalse();
        assertThat(route.guidanceMessage()).contains("NOT accepted or confirmed");

        // Missing details -> clarification before routing
        IntentClassificationResult incomplete = new IntentClassificationResult(
                TravelIntent.NEW_BOOKING_REQUEST, 0.91, false, false, null,
                null, "Mysore", null, null, null, null, "DOMESTIC", "Incomplete"
        );
        WorkflowRouteResult clarify = routingService.route(employee, incomplete);
        assertThat(clarify.workflowType()).isEqualTo(WorkflowType.CLARIFICATION);
        assertThat(clarify.createsApprovalRequest()).isFalse();
        assertThat(clarify.missingRequiredFields()).containsExactlyInAnyOrder("destination", "travelDate");
    }

    @Test
    void cancellationRequest_routesToHitlHumanApproverAndNeverAutoCancels() {
        IntentClassificationResult cancel = new IntentClassificationResult(
                TravelIntent.CANCELLATION_REQUEST, 0.96, false, false, null,
                "TD-BK-SEED-0001", null, null, null, null, "Client postponed meeting", "DOMESTIC", "Cancel booking"
        );
        WorkflowRouteResult route = routingService.route(employee, cancel);

        assertThat(route.workflowType()).isEqualTo(WorkflowType.CANCELLATION_HITL);
        assertThat(route.approvalOwner()).isEqualTo(Role.HUMAN_APPROVER);
        assertThat(route.createsApprovalRequest()).isTrue();
        assertThat(route.autoExecuteAllowed()).isFalse();
        assertThat(route.reasonCode()).isEqualTo("HITL_REQUIRED");
        assertThat(route.guidanceMessage()).contains("NOT been cancelled");

        // Missing bookingRef/reason -> clarification
        IntentClassificationResult incomplete = new IntentClassificationResult(
                TravelIntent.CANCELLATION_REQUEST, 0.90, false, false, null,
                null, null, null, null, null, null, null, "Cancel"
        );
        WorkflowRouteResult clarify = routingService.route(employee, incomplete);
        assertThat(clarify.workflowType()).isEqualTo(WorkflowType.CLARIFICATION);
        assertThat(clarify.createsApprovalRequest()).isFalse();
        assertThat(clarify.missingRequiredFields()).containsExactlyInAnyOrder("bookingRef", "cancellationReason");
    }

    @Test
    void policyStatusDisruptionAndAmbiguousRequests_routeWithoutWrongApproval() {
        WorkflowRouteResult policy = routingService.route(employee, new IntentClassificationResult(
                TravelIntent.POLICY_QUERY, 0.94, false, false, null,
                null, null, null, null, null, null, null, "Hotel cap"
        ));
        assertThat(policy.workflowType()).isEqualTo(WorkflowType.NONE);
        assertThat(policy.createsApprovalRequest()).isFalse();

        WorkflowRouteResult statusMissing = routingService.route(employee, new IntentClassificationResult(
                TravelIntent.BOOKING_STATUS_QUERY, 0.92, false, false, null,
                null, null, null, null, null, null, null, "Status"
        ));
        assertThat(statusMissing.workflowType()).isEqualTo(WorkflowType.CLARIFICATION);
        assertThat(statusMissing.createsApprovalRequest()).isFalse();

        WorkflowRouteResult statusOk = routingService.route(employee, new IntentClassificationResult(
                TravelIntent.BOOKING_STATUS_QUERY, 0.92, false, false, null,
                "TD-BK-SEED-0001", null, null, null, null, null, null, "Status"
        ));
        assertThat(statusOk.workflowType()).isEqualTo(WorkflowType.NONE);
        assertThat(statusOk.createsApprovalRequest()).isFalse();

        WorkflowRouteResult disruption = routingService.route(employee, new IntentClassificationResult(
                TravelIntent.TRAVEL_DISRUPTION, 0.91, false, false, null,
                null, null, null, null, null, null, null, "Cancelled flight"
        ));
        assertThat(disruption.workflowType()).isEqualTo(WorkflowType.DISRUPTION_ESCALATION);
        assertThat(disruption.createsApprovalRequest()).isFalse();

        WorkflowRouteResult outOfDomain = routingService.route(employee, new IntentClassificationResult(
                TravelIntent.GENERAL_QUERY, 0.99, true, false, null,
                null, null, null, null, null, null, null, "Java question"
        ));
        assertThat(outOfDomain.reasonCode()).isEqualTo("OUT_OF_DOMAIN");
        assertThat(outOfDomain.createsApprovalRequest()).isFalse();

        WorkflowRouteResult ambiguous = routingService.route(employee, new IntentClassificationResult(
                TravelIntent.AMBIGUOUS, 0.40, false, true, "Do you want to book or cancel?",
                null, null, null, null, null, null, null, "Unclear"
        ));
        assertThat(ambiguous.workflowType()).isEqualTo(WorkflowType.CLARIFICATION);
        assertThat(ambiguous.createsApprovalRequest()).isFalse();
        assertThat(ambiguous.guidanceMessage()).contains("book or cancel");
    }

    @Test
    void approvalGuards_enforceRoleSeparationNoSelfApprovalAndNoPreApprovalExecution() {
        // Coordinator allowed for booking decision (not self)
        guardService.requireTravelCoordinatorDecision(coordinator, "EMP-101");
        // Human Approver cannot decide new booking; Employee cannot decide; Self-approval blocked
        assertThatThrownBy(() -> guardService.requireTravelCoordinatorDecision(approver, "EMP-101"))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> guardService.requireTravelCoordinatorDecision(employee, "EMP-101"))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> guardService.requireTravelCoordinatorDecision(selfCoordinator, "EMP-101"))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("Self-approval");

        // Human Approver allowed for HITL cancellation decision (not self)
        guardService.requireHumanApproverHitlDecision(approver, "EMP-101");
        // Travel Coordinator cannot decide HITL cancellation; Employee cannot decide; Self-approval blocked
        assertThatThrownBy(() -> guardService.requireHumanApproverHitlDecision(coordinator, "EMP-101"))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> guardService.requireHumanApproverHitlDecision(employee, "EMP-101"))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> guardService.requireHumanApproverHitlDecision(selfApprover, "EMP-101"))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("Self-approval");

        // Ownership checks
        guardService.requireBookingOwnershipOrPrivileged(employee, "EMP-101");
        assertThatThrownBy(() -> guardService.requireBookingOwnershipOrPrivileged(otherEmployee, "EMP-101"))
                .isInstanceOf(AccessDeniedException.class);

        // Cancellation cannot execute before explicit HUMAN_APPROVER approval
        ApprovalTaskRecord pendingTask = new ApprovalTaskRecord(
                "HITL-1", WorkflowType.CANCELLATION_HITL, "TD-BK-1", "EMP-101",
                Role.HUMAN_APPROVER, ApprovalDecisionStatus.PENDING, null, null, null, Instant.now(), null);
        assertThatThrownBy(() -> guardService.requireCancellationApprovedBeforeExecution(pendingTask))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PENDING");

        ApprovalTaskRecord wrongRoleApproved = new ApprovalTaskRecord(
                "HITL-2", WorkflowType.CANCELLATION_HITL, "TD-BK-1", "EMP-101",
                Role.HUMAN_APPROVER, ApprovalDecisionStatus.APPROVED, "COORD-001", Role.TRAVEL_COORDINATOR, "ok", Instant.now(), Instant.now());
        assertThatThrownBy(() -> guardService.requireCancellationApprovedBeforeExecution(wrongRoleApproved))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HUMAN_APPROVER");

        ApprovalTaskRecord validApproved = new ApprovalTaskRecord(
                "HITL-3", WorkflowType.CANCELLATION_HITL, "TD-BK-1", "EMP-101",
                Role.HUMAN_APPROVER, ApprovalDecisionStatus.APPROVED, "APPR-001", Role.HUMAN_APPROVER, "approved", Instant.now(), Instant.now());
        guardService.requireCancellationApprovedBeforeExecution(validApproved);

        // Booking cannot be represented as accepted prior to CONFIRMED TD-BK-* reference
        assertThatThrownBy(() -> guardService.assertCanRepresentBookingAsAccepted("PENDING", "PENDING_HITL"))
                .isInstanceOf(IllegalStateException.class);
        guardService.assertCanRepresentBookingAsAccepted("TD-BK-1234", "CONFIRMED");
    }

    @Test
    void intentClassifier_redactsPiiUsesUtilityModelAndHandlesLowConfidenceOrMalformedJson() {
        ModelRoutingService router = mock(ModelRoutingService.class);
        when(router.callUtility(any(Prompt.class))).thenReturn(new ModelResult(
                ModelRole.UTILITY, "gemini-2.5-flash-lite",
                "```json\n{\"intent\":\"CANCELLATION_REQUEST\",\"confidence\":0.92,\"outOfDomain\":false,\"needsClarification\":false,\"bookingRef\":\"TD-BK-SEED-0001\",\"cancellationReason\":\"Schedule changed\"}\n```",
                40, 20, 60
        ));

        IntentClassifierService classifier = new IntentClassifierService(
                new PiiRedactionService(), new PromptTemplateRegistry(), router, new ObjectMapper());

        IntentClassificationResult res = classifier.classify("My phone is 9898989898, cancel TD-BK-SEED-0001 because schedule changed.");
        assertThat(res.intent()).isEqualTo(TravelIntent.CANCELLATION_REQUEST);
        assertThat(res.bookingRef()).isEqualTo("TD-BK-SEED-0001");

        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(router).callUtility(captor.capture());
        assertThat(captor.getValue().getContents())
                .contains("[REDACTED_PHONE]")
                .doesNotContain("9898989898");

        // Low confidence falls back to AMBIGUOUS
        IntentClassificationResult lowConf = classifier.parseJsonResult("{\"intent\":\"CANCELLATION_REQUEST\",\"confidence\":0.30}");
        assertThat(lowConf.intent()).isEqualTo(TravelIntent.AMBIGUOUS);
        assertThat(lowConf.needsClarification()).isTrue();

        // Malformed output falls back to AMBIGUOUS
        IntentClassificationResult malformed = classifier.parseJsonResult("not valid json");
        assertThat(malformed.intent()).isEqualTo(TravelIntent.AMBIGUOUS);
        assertThat(malformed.needsClarification()).isTrue();
    }
}

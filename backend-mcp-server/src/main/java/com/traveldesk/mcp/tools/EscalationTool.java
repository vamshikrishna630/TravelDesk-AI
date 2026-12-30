package com.traveldesk.mcp.tools;

import com.traveldesk.mcp.dto.McpToolModels.EscalationRequest;
import com.traveldesk.mcp.dto.McpToolModels.EscalationResponse;
import com.traveldesk.mcp.service.EscalationService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

@Component
public class EscalationTool {

    private final EscalationService escalationService;

    public EscalationTool(EscalationService escalationService) {
        this.escalationService = escalationService;
    }

    @Tool(
            name = "EscalationTool",
            description = "Creates a human-support escalation case linked to a booking (when provided) "
                    + "for policy exceptions, disputes, or repeated failures. Accepts redacted details only."
    )
    public EscalationResponse createEscalation(
            @ToolParam(required = false, description = "Optional linked booking reference") String bookingRef,
            @ToolParam(required = false, description = "Employee reference raising the escalation") String employeeRef,
            @ToolParam(description = "Concise escalation reason") String reason,
            @ToolParam(required = false, description = "Priority: LOW, MEDIUM, HIGH, or CRITICAL") String priority,
            @ToolParam(description = "PII-redacted escalation details") String redactedDetails,
            @ToolParam(required = false, description = "Authenticated actor role") String actorRole
    ) {
        return escalationService.createEscalation(new EscalationRequest(
                bookingRef,
                employeeRef,
                reason,
                priority,
                redactedDetails,
                actorRole
        ));
    }
}

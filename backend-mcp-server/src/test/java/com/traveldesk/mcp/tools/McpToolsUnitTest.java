package com.traveldesk.mcp.tools;

import com.traveldesk.mcp.dto.McpToolModels.BookingStatusResponse;
import com.traveldesk.mcp.dto.McpToolModels.BookingTransactionResponse;
import com.traveldesk.mcp.dto.McpToolModels.EscalationResponse;
import com.traveldesk.mcp.service.BookingService;
import com.traveldesk.mcp.service.EscalationService;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class McpToolsUnitTest {

    @Test
    void toolsExposeExactRequiredNamesAndDelegateProperly() {
        BookingService bookingService = mock(BookingService.class);
        EscalationService escalationService = mock(EscalationService.class);

        BookingTransactionTool txTool = new BookingTransactionTool(bookingService);
        BookingStatusTool statusTool = new BookingStatusTool(bookingService);
        EscalationTool escTool = new EscalationTool(escalationService);

        when(bookingService.createBooking(any())).thenReturn(new BookingTransactionResponse(
                "TD-BK-1", "CONFIRMED", "idem-1", false, "EMP-1",
                "Mysore to Chennai", new BigDecimal("5000"), "INR", "CONF-1",
                "COMPLIANT", Instant.now(), "Created"
        ));
        when(bookingService.getBookingStatus(any())).thenReturn(new BookingStatusResponse(
                "TD-BK-1", "CONFIRMED", true, true, "EMP-1", "Mysore to Chennai",
                new BigDecimal("5000"), "INR", Instant.now(), "REQUEST_CHANGE_OR_CANCEL_OR_ESCALATE",
                1L, "OK", "Retrieved"
        ));
        when(escalationService.createEscalation(any())).thenReturn(new EscalationResponse(
                "TD-ESC-1", "TD-BK-1", "OPEN", "HIGH", "DISPUTES_QUEUE", Instant.now(), "Escalated"
        ));

        assertThat(txTool.createBookingTransaction(
                "EMP-1", "Mysore to Chennai", "Mysore", "Chennai", "2026-11-10", "2026-11-12",
                new BigDecimal("5000"), "INR", "CONF-1", "idem-1", "EMPLOYEE", "HITL-1", "COMPLIANT"
        ).bookingRef()).isEqualTo("TD-BK-1");

        assertThat(statusTool.getBookingStatus("TD-BK-1", "EMP-1", "EMPLOYEE").status())
                .isEqualTo("CONFIRMED");

        assertThat(escTool.createEscalation(
                "TD-BK-1", "EMP-1", "Dispute", "HIGH", "Redacted", "EMPLOYEE"
        ).escalationRef()).isEqualTo("TD-ESC-1");

        McpToolRegistrationConfig config = new McpToolRegistrationConfig();
        ToolCallbackProvider provider = config.travelDeskToolCallbackProvider(txTool, statusTool, escTool);
        String[] toolNames = Arrays.stream(provider.getToolCallbacks())
                .map(ToolCallback::getToolDefinition)
                .map(def -> def.name())
                .toArray(String[]::new);

        assertThat(toolNames).containsExactlyInAnyOrder(
                "BookingTransactionTool",
                "BookingStatusTool",
                "EscalationTool"
        );
    }
}

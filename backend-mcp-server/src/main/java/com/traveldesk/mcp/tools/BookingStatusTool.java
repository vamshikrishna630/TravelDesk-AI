package com.traveldesk.mcp.tools;

import com.traveldesk.mcp.dto.McpToolModels.BookingStatusRequest;
import com.traveldesk.mcp.dto.McpToolModels.BookingStatusResponse;
import com.traveldesk.mcp.service.BookingService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

@Component
public class BookingStatusTool {

    private final BookingService bookingService;

    public BookingStatusTool(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    @Tool(
            name = "BookingStatusTool",
            description = "Retrieves the latest authorized booking status, last-updated timestamp, "
                    + "and permitted next action with strict ownership verification."
    )
    public BookingStatusResponse getBookingStatus(
            @ToolParam(description = "Unique booking reference (e.g., TD-BK-XXXXXXXX)") String bookingRef,
            @ToolParam(description = "Authenticated requester employee reference") String requesterRef,
            @ToolParam(description = "Authenticated requester role (EMPLOYEE, TRAVEL_COORDINATOR, HUMAN_APPROVER, ADMIN)") String requesterRole
    ) {
        return bookingService.getBookingStatus(new BookingStatusRequest(bookingRef, requesterRef, requesterRole));
    }
}

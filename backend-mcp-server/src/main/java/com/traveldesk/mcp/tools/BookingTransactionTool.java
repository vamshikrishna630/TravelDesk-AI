package com.traveldesk.mcp.tools;

import com.traveldesk.mcp.dto.McpToolModels.BookingTransactionRequest;
import com.traveldesk.mcp.dto.McpToolModels.BookingTransactionResponse;
import com.traveldesk.mcp.service.BookingService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;

@Component
public class BookingTransactionTool {

    private final BookingService bookingService;

    public BookingTransactionTool(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    @Tool(
            name = "BookingTransactionTool",
            description = "Creates and persists a confirmed sample travel booking idempotently. "
                    + "Repeating the same idempotencyKey returns the original booking reference without creating a duplicate row."
    )
    public BookingTransactionResponse createBookingTransaction(
            @ToolParam(description = "Employee reference identifier (e.g., EMP-101)") String employeeRef,
            @ToolParam(description = "Summary of the approved itinerary") String itinerarySummary,
            @ToolParam(description = "Origin city or airport code") String origin,
            @ToolParam(description = "Destination city or airport code") String destination,
            @ToolParam(description = "Travel departure date in ISO format YYYY-MM-DD") String travelDate,
            @ToolParam(required = false, description = "Optional return date in ISO format YYYY-MM-DD") String returnDate,
            @ToolParam(description = "Total estimated or confirmed booking amount") BigDecimal amount,
            @ToolParam(required = false, description = "3-letter ISO currency code, defaults to INR") String currency,
            @ToolParam(required = false, description = "Optional external confirmation reference") String confirmation,
            @ToolParam(description = "Unique idempotency key preventing duplicate bookings") String idempotencyKey,
            @ToolParam(required = false, description = "Authenticated actor role") String actorRole,
            @ToolParam(required = false, description = "HITL approval task reference") String hitlApprovalRef,
            @ToolParam(required = false, description = "Policy check result (COMPLIANT, EXCEPTION_APPROVED, PENDING_REVIEW)") String policyCheckStatus
    ) {
        LocalDate parsedTravelDate = LocalDate.parse(travelDate.trim());
        LocalDate parsedReturnDate = (returnDate != null && !returnDate.isBlank())
                ? LocalDate.parse(returnDate.trim())
                : null;

        BookingTransactionRequest request = new BookingTransactionRequest(
                employeeRef,
                itinerarySummary,
                origin,
                destination,
                parsedTravelDate,
                parsedReturnDate,
                amount,
                currency,
                confirmation,
                idempotencyKey,
                actorRole,
                hitlApprovalRef,
                policyCheckStatus
        );
        return bookingService.createBooking(request);
    }
}

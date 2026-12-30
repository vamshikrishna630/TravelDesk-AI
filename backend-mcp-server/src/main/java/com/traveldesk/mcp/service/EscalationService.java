package com.traveldesk.mcp.service;

import com.traveldesk.mcp.domain.BookingStatus;
import com.traveldesk.mcp.domain.BookingTransaction;
import com.traveldesk.mcp.domain.EscalationCase;
import com.traveldesk.mcp.domain.EscalationPriority;
import com.traveldesk.mcp.domain.EscalationStatus;
import com.traveldesk.mcp.dto.McpToolModels.EscalationRequest;
import com.traveldesk.mcp.dto.McpToolModels.EscalationResponse;
import com.traveldesk.mcp.repository.BookingTransactionRepository;
import com.traveldesk.mcp.repository.EscalationCaseRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class EscalationService {

    private static final Pattern EMAIL_PATTERN = Pattern.compile("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}");
    private static final Pattern PHONE_PATTERN = Pattern.compile("(?<!\\d)(?:\\+?\\d{1,3}[\\s-]?)?\\d(?:[\\s-]?\\d){8,11}(?!\\d)");
    private static final Pattern CARD_PATTERN = Pattern.compile("(?<!\\d)\\d(?:[ -]?\\d){12,18}(?!\\d)");

    private final EscalationCaseRepository escalationRepository;
    private final BookingTransactionRepository bookingRepository;
    private final BookingService bookingService;

    public EscalationService(EscalationCaseRepository escalationRepository,
                             BookingTransactionRepository bookingRepository,
                             BookingService bookingService) {
        this.escalationRepository = escalationRepository;
        this.bookingRepository = bookingRepository;
        this.bookingService = bookingService;
    }

    @Transactional
    public EscalationResponse createEscalation(EscalationRequest request) {
        if (request == null || isBlank(request.reason())) {
            throw new IllegalArgumentException("reason is required");
        }
        if (isBlank(request.redactedDetails())) {
            throw new IllegalArgumentException("redactedDetails is required");
        }

        EscalationPriority priority = parsePriority(request.priority());
        String sanitizedDetails = scrubResidualPii(request.redactedDetails().trim());
        String assignedQueue = resolveQueue(request.reason(), priority);
        String employeeRef = isBlank(request.employeeRef()) ? "UNKNOWN" : request.employeeRef().trim();
        String actorRole = isBlank(request.actorRole()) ? "EMPLOYEE" : request.actorRole().trim().toUpperCase(Locale.ROOT);

        EscalationCase escalation = new EscalationCase();
        escalation.setEscalationRef("TD-ESC-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT));
        escalation.setReason(request.reason().trim());
        escalation.setPriority(priority);
        escalation.setStatus(EscalationStatus.OPEN);
        escalation.setAssignedQueue(assignedQueue);
        escalation.setRedactedDetails(sanitizedDetails);
        escalation.setEmployeeRef(employeeRef);

        if (!isBlank(request.bookingRef())) {
            String bookingRef = request.bookingRef().trim();
            escalation.setBookingRef(bookingRef);
            Optional<BookingTransaction> linked = bookingRepository.findByBookingRef(bookingRef);
            if (linked.isPresent()) {
                BookingTransaction booking = linked.get();
                escalation.setBooking(booking);
                if (employeeRef.equals("UNKNOWN")) {
                    escalation.setEmployeeRef(booking.getEmployeeRef());
                }
                BookingStatus previousStatus = booking.getStatus();
                booking.setStatus(BookingStatus.ESCALATED);
                bookingRepository.save(booking);
                bookingService.appendHistory(
                        booking,
                        previousStatus,
                        BookingStatus.ESCALATED,
                        escalation.getEmployeeRef(),
                        actorRole,
                        "ESCALATION_OPENED",
                        "Escalation " + escalation.getEscalationRef() + " created: " + escalation.getReason()
                );
            }
        }

        EscalationCase saved = escalationRepository.save(escalation);
        return new EscalationResponse(
                saved.getEscalationRef(),
                saved.getBookingRef(),
                saved.getStatus().name(),
                saved.getPriority().name(),
                saved.getAssignedQueue(),
                saved.getCreatedAt(),
                "Escalation case created and assigned to " + saved.getAssignedQueue() + "."
        );
    }

    String resolveQueue(String reason, EscalationPriority priority) {
        String lower = reason.toLowerCase(Locale.ROOT);
        if (priority == EscalationPriority.CRITICAL) {
            return "URGENT_OPERATIONS";
        }
        if (lower.contains("dispute") || lower.contains("reject") || lower.contains("disagree")) {
            return "DISPUTES_QUEUE";
        }
        if (lower.contains("policy") || lower.contains("exception") || lower.contains("limit")) {
            return "POLICY_EXCEPTIONS";
        }
        return "GENERAL_SUPPORT";
    }

    String scrubResidualPii(String text) {
        String sanitized = EMAIL_PATTERN.matcher(text).replaceAll("[REDACTED_EMAIL]");
        sanitized = CARD_PATTERN.matcher(sanitized).replaceAll("[REDACTED_CARD]");
        sanitized = PHONE_PATTERN.matcher(sanitized).replaceAll("[REDACTED_PHONE]");
        return sanitized;
    }

    private EscalationPriority parsePriority(String raw) {
        if (isBlank(raw)) {
            return EscalationPriority.MEDIUM;
        }
        try {
            return EscalationPriority.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return EscalationPriority.MEDIUM;
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}

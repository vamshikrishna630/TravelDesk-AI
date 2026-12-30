package com.traveldesk.mcp.service;

import com.traveldesk.mcp.domain.BookingStatus;
import com.traveldesk.mcp.domain.BookingStatusHistory;
import com.traveldesk.mcp.domain.BookingTransaction;
import com.traveldesk.mcp.domain.PolicyCheckStatus;
import com.traveldesk.mcp.dto.McpToolModels.BookingStatusRequest;
import com.traveldesk.mcp.dto.McpToolModels.BookingStatusResponse;
import com.traveldesk.mcp.dto.McpToolModels.BookingTransactionRequest;
import com.traveldesk.mcp.dto.McpToolModels.BookingTransactionResponse;
import com.traveldesk.mcp.repository.BookingStatusHistoryRepository;
import com.traveldesk.mcp.repository.BookingTransactionRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class BookingService {

    private static final Set<String> PRIVILEGED_ROLES = Set.of(
            "TRAVEL_COORDINATOR",
            "HUMAN_APPROVER",
            "ADMIN"
    );

    private final BookingTransactionRepository bookingRepository;
    private final BookingStatusHistoryRepository historyRepository;

    public BookingService(BookingTransactionRepository bookingRepository,
                          BookingStatusHistoryRepository historyRepository) {
        this.bookingRepository = bookingRepository;
        this.historyRepository = historyRepository;
    }

    @Transactional
    public BookingTransactionResponse createBooking(BookingTransactionRequest request) {
        validateCreateRequest(request);

        String idempotencyKey = request.idempotencyKey().trim();
        Optional<BookingTransaction> existing = bookingRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            return toResponse(existing.get(), true, "Existing booking returned for duplicate idempotency key.");
        }

        BookingTransaction tx = new BookingTransaction();
        tx.setBookingRef(generateBookingRef());
        tx.setIdempotencyKey(idempotencyKey);
        tx.setEmployeeRef(request.employeeRef().trim());
        tx.setItinerarySummary(request.itinerarySummary().trim());
        tx.setOrigin(request.origin().trim());
        tx.setDestination(request.destination().trim());
        tx.setTravelDate(request.travelDate());
        tx.setReturnDate(request.returnDate());
        tx.setAmount(request.amount());
        tx.setCurrency(normalizeCurrency(request.currency()));
        tx.setConfirmationRef(request.confirmation() != null && !request.confirmation().isBlank()
                ? request.confirmation().trim()
                : "CONF-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT));
        tx.setStatus(BookingStatus.CONFIRMED);
        tx.setPolicyCheckStatus(parsePolicyStatus(request.policyCheckStatus()));
        tx.setHitlApprovalRef(request.hitlApprovalRef() != null ? request.hitlApprovalRef().trim() : null);
        tx.setActorRole(normalizeRole(request.actorRole()));

        try {
            BookingTransaction saved = bookingRepository.saveAndFlush(tx);
            appendHistory(
                    saved,
                    null,
                    BookingStatus.CONFIRMED,
                    saved.getEmployeeRef(),
                    saved.getActorRole(),
                    "BOOKING_CONFIRMED",
                    "Sample booking created via MCP BookingTransactionTool"
            );
            return toResponse(saved, false, "Confirmed sample booking created.");
        } catch (DataIntegrityViolationException ex) {
            return bookingRepository.findByIdempotencyKey(idempotencyKey)
                    .map(found -> toResponse(found, true, "Existing booking returned after concurrent duplicate idempotency key."))
                    .orElseThrow(() -> ex);
        }
    }

    @Transactional(readOnly = true)
    public BookingStatusResponse getBookingStatus(BookingStatusRequest request) {
        if (request == null || isBlank(request.bookingRef())) {
            throw new IllegalArgumentException("bookingRef is required");
        }
        if (isBlank(request.requesterRef())) {
            throw new IllegalArgumentException("requesterRef is required");
        }

        String bookingRef = request.bookingRef().trim();
        String requesterRef = request.requesterRef().trim();
        String role = normalizeRole(request.requesterRole());

        Optional<BookingTransaction> maybeBooking = bookingRepository.findByBookingRef(bookingRef);
        if (maybeBooking.isEmpty()) {
            return new BookingStatusResponse(
                    bookingRef,
                    "NOT_FOUND",
                    true,
                    false,
                    null,
                    null,
                    null,
                    null,
                    Instant.now(),
                    "VERIFY_BOOKING_REFERENCE",
                    0L,
                    "BOOKING_NOT_FOUND",
                    "No booking found for the requested reference."
            );
        }

        BookingTransaction booking = maybeBooking.get();
        boolean isOwner = booking.getEmployeeRef().equalsIgnoreCase(requesterRef);
        boolean isPrivileged = PRIVILEGED_ROLES.contains(role);
        if (!isOwner && !isPrivileged) {
            return new BookingStatusResponse(
                    bookingRef,
                    "FORBIDDEN",
                    false,
                    true,
                    null,
                    null,
                    null,
                    null,
                    booking.getUpdatedAt(),
                    "CONTACT_TRAVEL_COORDINATOR",
                    0L,
                    "UNAUTHORIZED_ACCESS",
                    "Caller is not authorized to view this booking."
            );
        }

        long historyCount = historyRepository.countByBookingRef(bookingRef);
        return new BookingStatusResponse(
                booking.getBookingRef(),
                booking.getStatus().name(),
                true,
                true,
                booking.getEmployeeRef(),
                booking.getItinerarySummary(),
                booking.getAmount(),
                booking.getCurrency(),
                booking.getUpdatedAt(),
                booking.getStatus().permittedNextAction(),
                historyCount,
                "OK",
                "Latest authorized booking status retrieved."
        );
    }

    public BookingStatusHistory appendHistory(BookingTransaction booking,
                                              BookingStatus previousStatus,
                                              BookingStatus newStatus,
                                              String changedBy,
                                              String changedRole,
                                              String reasonCode,
                                              String remarks) {
        BookingStatusHistory history = new BookingStatusHistory();
        history.setBooking(booking);
        history.setBookingRef(booking.getBookingRef());
        history.setPreviousStatus(previousStatus);
        history.setNewStatus(newStatus);
        history.setChangedBy(changedBy);
        history.setChangedRole(normalizeRole(changedRole));
        history.setReasonCode(reasonCode);
        history.setRemarks(remarks);
        return historyRepository.save(history);
    }

    private void validateCreateRequest(BookingTransactionRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Booking request is required");
        }
        if (isBlank(request.employeeRef())) {
            throw new IllegalArgumentException("employeeRef is required");
        }
        if (isBlank(request.itinerarySummary())) {
            throw new IllegalArgumentException("itinerarySummary is required");
        }
        if (isBlank(request.origin()) || isBlank(request.destination())) {
            throw new IllegalArgumentException("origin and destination are required");
        }
        if (request.travelDate() == null) {
            throw new IllegalArgumentException("travelDate is required");
        }
        if (request.returnDate() != null && request.returnDate().isBefore(request.travelDate())) {
            throw new IllegalArgumentException("returnDate cannot be before travelDate");
        }
        if (request.amount() == null || request.amount().compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("amount must be non-negative");
        }
        if (isBlank(request.idempotencyKey())) {
            throw new IllegalArgumentException("idempotencyKey is required");
        }
    }

    private BookingTransactionResponse toResponse(BookingTransaction tx, boolean replay, String message) {
        return new BookingTransactionResponse(
                tx.getBookingRef(),
                tx.getStatus().name(),
                tx.getIdempotencyKey(),
                replay,
                tx.getEmployeeRef(),
                tx.getItinerarySummary(),
                tx.getAmount(),
                tx.getCurrency(),
                tx.getConfirmationRef(),
                tx.getPolicyCheckStatus().name(),
                tx.getCreatedAt(),
                message
        );
    }

    private String generateBookingRef() {
        return "TD-BK-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
    }

    private String normalizeCurrency(String currency) {
        if (isBlank(currency)) {
            return "INR";
        }
        String normalized = currency.trim().toUpperCase(Locale.ROOT);
        if (normalized.length() != 3) {
            throw new IllegalArgumentException("currency must be a 3-letter ISO code");
        }
        return normalized;
    }

    private String normalizeRole(String role) {
        return isBlank(role) ? "EMPLOYEE" : role.trim().toUpperCase(Locale.ROOT);
    }

    private PolicyCheckStatus parsePolicyStatus(String raw) {
        if (isBlank(raw)) {
            return PolicyCheckStatus.COMPLIANT;
        }
        try {
            return PolicyCheckStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return PolicyCheckStatus.PENDING_REVIEW;
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}

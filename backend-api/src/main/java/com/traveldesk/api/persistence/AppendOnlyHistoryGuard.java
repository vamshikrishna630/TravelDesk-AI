package com.traveldesk.api.persistence;

import com.traveldesk.api.pii.PiiRedactionService;
import com.traveldesk.api.security.AuthenticatedActor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Application-layer append-only persistence guard enforcing immutability
 * and PII redaction before writing to booking_status_history.
 */
@Service
public class AppendOnlyHistoryGuard {

    private final AppendOnlyBookingHistoryRepository historyRepository;
    private final PiiRedactionService piiRedactionService;

    public AppendOnlyHistoryGuard(AppendOnlyBookingHistoryRepository historyRepository,
                                  PiiRedactionService piiRedactionService) {
        this.historyRepository = historyRepository;
        this.piiRedactionService = piiRedactionService;
    }

    @Transactional
    public BookingHistoryRecord append(
            Long bookingId,
            String bookingRef,
            String previousStatus,
            String newStatus,
            AuthenticatedActor actor,
            String reasonCode,
            String remarks
    ) {
        if (bookingId == null || bookingRef == null || bookingRef.isBlank() || newStatus == null || newStatus.isBlank()) {
            throw new IllegalArgumentException("bookingId, bookingRef, and newStatus are required");
        }
        if (actor == null || actor.role() == null) {
            throw new IllegalArgumentException("Authenticated actor is required");
        }
        String safeRemarks = remarks != null ? piiRedactionService.redact(remarks).redactedText() : null;

        BookingHistoryRecord entry = new BookingHistoryRecord();
        entry.setBookingId(bookingId);
        entry.setBookingRef(bookingRef.trim());
        entry.setPreviousStatus(previousStatus);
        entry.setNewStatus(newStatus.trim());
        entry.setChangedBy(actor.employeeRef());
        entry.setChangedRole(actor.role().name());
        entry.setReasonCode(reasonCode != null && !reasonCode.isBlank() ? reasonCode.trim() : "STATUS_UPDATE");
        entry.setRemarks(safeRemarks);
        return historyRepository.save(entry);
    }

    @Transactional(readOnly = true)
    public List<BookingHistoryRecord> listForBooking(String bookingRef) {
        return historyRepository.findByBookingRefOrderByCreatedAtAsc(bookingRef);
    }

    public void update(Long historyId, String newRemarks) {
        throw new UnsupportedOperationException("booking_status_history is append-only; UPDATE is prohibited");
    }

    public void delete(Long historyId) {
        throw new UnsupportedOperationException("booking_status_history is append-only; DELETE is prohibited");
    }
}

package com.traveldesk.api.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.time.Instant;

/**
 * Append-only ledger mirror matching M1 booking_status_history table.
 * Marked @Immutable at Hibernate level and backed by DB UPDATE/DELETE blocking triggers.
 */
@Entity
@Immutable
@Table(name = "booking_status_history")
public class BookingHistoryRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "history_id")
    private Long historyId;

    @Column(name = "booking_id", nullable = false, updatable = false)
    private Long bookingId;

    @Column(name = "booking_ref", nullable = false, updatable = false, length = 64)
    private String bookingRef;

    @Column(name = "previous_status", updatable = false, length = 32)
    private String previousStatus;

    @Column(name = "new_status", nullable = false, updatable = false, length = 32)
    private String newStatus;

    @Column(name = "changed_by", nullable = false, updatable = false, length = 128)
    private String changedBy;

    @Column(name = "changed_role", nullable = false, updatable = false, length = 64)
    private String changedRole;

    @Column(name = "reason_code", nullable = false, updatable = false, length = 64)
    private String reasonCode;

    @Column(name = "remarks", updatable = false, length = 1024)
    private String remarks;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    public Long getHistoryId() { return historyId; }
    public Long getBookingId() { return bookingId; }
    public void setBookingId(Long bookingId) { this.bookingId = bookingId; }
    public String getBookingRef() { return bookingRef; }
    public void setBookingRef(String bookingRef) { this.bookingRef = bookingRef; }
    public String getPreviousStatus() { return previousStatus; }
    public void setPreviousStatus(String previousStatus) { this.previousStatus = previousStatus; }
    public String getNewStatus() { return newStatus; }
    public void setNewStatus(String newStatus) { this.newStatus = newStatus; }
    public String getChangedBy() { return changedBy; }
    public void setChangedBy(String changedBy) { this.changedBy = changedBy; }
    public String getChangedRole() { return changedRole; }
    public void setChangedRole(String changedRole) { this.changedRole = changedRole; }
    public String getReasonCode() { return reasonCode; }
    public void setReasonCode(String reasonCode) { this.reasonCode = reasonCode; }
    public String getRemarks() { return remarks; }
    public void setRemarks(String remarks) { this.remarks = remarks; }
    public Instant getCreatedAt() { return createdAt; }
}

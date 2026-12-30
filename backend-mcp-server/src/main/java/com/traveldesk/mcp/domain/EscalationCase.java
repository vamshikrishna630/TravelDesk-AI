package com.traveldesk.mcp.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

@Entity
@Table(name = "escalation_case")
public class EscalationCase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "escalation_id")
    private Long escalationId;

    @Column(name = "escalation_ref", nullable = false, unique = true, length = 64)
    private String escalationRef;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "booking_id")
    private BookingTransaction booking;

    @Column(name = "booking_ref", length = 64)
    private String bookingRef;

    @Column(name = "employee_ref", nullable = false, length = 128)
    private String employeeRef;

    @Column(name = "reason", nullable = false, length = 256)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(name = "priority", nullable = false, length = 16)
    private EscalationPriority priority = EscalationPriority.MEDIUM;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private EscalationStatus status = EscalationStatus.OPEN;

    @Column(name = "assigned_queue", nullable = false, length = 64)
    private String assignedQueue;

    @Column(name = "redacted_details", nullable = false, columnDefinition = "TEXT")
    private String redactedDetails;

    @Column(name = "resolution_notes", columnDefinition = "TEXT")
    private String resolutionNotes;

    @Column(name = "resolved_by", length = 128)
    private String resolvedBy;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public Long getEscalationId() { return escalationId; }
    public void setEscalationId(Long escalationId) { this.escalationId = escalationId; }
    public String getEscalationRef() { return escalationRef; }
    public void setEscalationRef(String escalationRef) { this.escalationRef = escalationRef; }
    public BookingTransaction getBooking() { return booking; }
    public void setBooking(BookingTransaction booking) { this.booking = booking; }
    public String getBookingRef() { return bookingRef; }
    public void setBookingRef(String bookingRef) { this.bookingRef = bookingRef; }
    public String getEmployeeRef() { return employeeRef; }
    public void setEmployeeRef(String employeeRef) { this.employeeRef = employeeRef; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public EscalationPriority getPriority() { return priority; }
    public void setPriority(EscalationPriority priority) { this.priority = priority; }
    public EscalationStatus getStatus() { return status; }
    public void setStatus(EscalationStatus status) { this.status = status; }
    public String getAssignedQueue() { return assignedQueue; }
    public void setAssignedQueue(String assignedQueue) { this.assignedQueue = assignedQueue; }
    public String getRedactedDetails() { return redactedDetails; }
    public void setRedactedDetails(String redactedDetails) { this.redactedDetails = redactedDetails; }
    public String getResolutionNotes() { return resolutionNotes; }
    public void setResolutionNotes(String resolutionNotes) { this.resolutionNotes = resolutionNotes; }
    public String getResolvedBy() { return resolvedBy; }
    public void setResolvedBy(String resolvedBy) { this.resolvedBy = resolvedBy; }
    public Instant getResolvedAt() { return resolvedAt; }
    public void setResolvedAt(Instant resolvedAt) { this.resolvedAt = resolvedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
}

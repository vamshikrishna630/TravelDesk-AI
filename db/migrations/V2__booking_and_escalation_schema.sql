-- TravelDesk AI v2.0 - V2: Transactional Booking, Append-Only History & Escalation Schema

CREATE TABLE IF NOT EXISTS booking_transaction (
    booking_id BIGINT NOT NULL AUTO_INCREMENT,
    booking_ref VARCHAR(64) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    employee_ref VARCHAR(128) NOT NULL,
    itinerary_summary VARCHAR(1024) NOT NULL,
    origin VARCHAR(128) NOT NULL,
    destination VARCHAR(128) NOT NULL,
    travel_date DATE NOT NULL,
    return_date DATE NULL,
    amount DECIMAL(14, 2) NOT NULL,
    currency VARCHAR(3) NOT NULL DEFAULT 'INR',
    confirmation_ref VARCHAR(128) NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'CONFIRMED',
    policy_check_status VARCHAR(32) NOT NULL DEFAULT 'COMPLIANT',
    hitl_approval_ref VARCHAR(128) NULL,
    actor_role VARCHAR(64) NOT NULL DEFAULT 'EMPLOYEE',
    metadata_json JSON NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (booking_id),
    UNIQUE KEY uq_booking_ref (booking_ref),
    UNIQUE KEY uq_booking_idempotency_key (idempotency_key),
    INDEX idx_booking_employee_ref (employee_ref),
    INDEX idx_booking_status (status),
    INDEX idx_booking_travel_date (travel_date),
    CONSTRAINT chk_booking_amount_non_negative CHECK (amount >= 0),
    CONSTRAINT chk_booking_status CHECK (status IN (
        'DRAFT',
        'PENDING_HITL',
        'CONFIRMED',
        'CHANGE_REQUESTED',
        'CANCELLED',
        'REJECTED',
        'ESCALATED',
        'COMPLETED'
    )),
    CONSTRAINT chk_booking_policy_status CHECK (policy_check_status IN (
        'COMPLIANT',
        'EXCEPTION_APPROVED',
        'VIOLATION',
        'PENDING_REVIEW'
    ))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Append-only status audit ledger for every booking lifecycle transition.
-- Updates and deletes are blocked via database triggers below.
CREATE TABLE IF NOT EXISTS booking_status_history (
    history_id BIGINT NOT NULL AUTO_INCREMENT,
    booking_id BIGINT NOT NULL,
    booking_ref VARCHAR(64) NOT NULL,
    previous_status VARCHAR(32) NULL,
    new_status VARCHAR(32) NOT NULL,
    changed_by VARCHAR(128) NOT NULL,
    changed_role VARCHAR(64) NOT NULL,
    reason_code VARCHAR(64) NOT NULL DEFAULT 'STATUS_UPDATE',
    remarks VARCHAR(1024) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (history_id),
    INDEX idx_history_booking_id (booking_id),
    INDEX idx_history_booking_ref (booking_ref),
    INDEX idx_history_created_at (created_at),
    CONSTRAINT fk_history_booking FOREIGN KEY (booking_id)
        REFERENCES booking_transaction (booking_id)
        ON DELETE RESTRICT
        ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TRIGGER trg_booking_status_history_no_update
BEFORE UPDATE ON booking_status_history
FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'booking_status_history is append-only; UPDATE is prohibited';

CREATE TRIGGER trg_booking_status_history_no_delete
BEFORE DELETE ON booking_status_history
FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'booking_status_history is append-only; DELETE is prohibited';

CREATE TABLE IF NOT EXISTS escalation_case (
    escalation_id BIGINT NOT NULL AUTO_INCREMENT,
    escalation_ref VARCHAR(64) NOT NULL,
    booking_id BIGINT NULL,
    booking_ref VARCHAR(64) NULL,
    employee_ref VARCHAR(128) NOT NULL,
    reason VARCHAR(256) NOT NULL,
    priority VARCHAR(16) NOT NULL DEFAULT 'MEDIUM',
    status VARCHAR(32) NOT NULL DEFAULT 'OPEN',
    assigned_queue VARCHAR(64) NOT NULL,
    redacted_details TEXT NOT NULL,
    resolution_notes TEXT NULL,
    resolved_by VARCHAR(128) NULL,
    resolved_at TIMESTAMP(6) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (escalation_id),
    UNIQUE KEY uq_escalation_ref (escalation_ref),
    INDEX idx_escalation_booking_id (booking_id),
    INDEX idx_escalation_booking_ref (booking_ref),
    INDEX idx_escalation_employee_ref (employee_ref),
    INDEX idx_escalation_status_queue (status, assigned_queue),
    CONSTRAINT fk_escalation_booking FOREIGN KEY (booking_id)
        REFERENCES booking_transaction (booking_id)
        ON DELETE RESTRICT
        ON UPDATE RESTRICT,
    CONSTRAINT chk_escalation_priority CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT chk_escalation_status CHECK (status IN ('OPEN', 'IN_REVIEW', 'AWAITING_INFO', 'RESOLVED', 'CLOSED', 'REJECTED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

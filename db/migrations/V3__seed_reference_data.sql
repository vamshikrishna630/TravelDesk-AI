-- TravelDesk AI v2.0 - V3: Idempotent Seed Reference Data
-- Seeds minimal approved policy catalog metadata and one reference booking record
-- so M1 smoke checks can verify ownership checks, vector table structure, and append-only history.

INSERT IGNORE INTO kb_document (
    document_id, title, filename, content_hash, document_version, approved_version,
    document_status, role_scope, region, effective_date, scan_status, scan_notes,
    chunk_count, uploaded_by, uploaded_role
) VALUES (
    'POL-DOM-2026-001',
    'India Domestic Corporate Travel Policy',
    'india-domestic-travel-policy-v2.md',
    '0000000000000000000000000000000000000000000000000000000000000001',
    '2.0',
    TRUE,
    'ACTIVE',
    'EMPLOYEE,TRAVEL_COORDINATOR,HUMAN_APPROVER,ADMIN',
    'INDIA',
    '2026-01-01',
    'PASSED',
    'Seeded baseline approved policy metadata',
    0,
    'system-seed',
    'ADMIN'
);

INSERT IGNORE INTO booking_transaction (
    booking_ref, idempotency_key, employee_ref, itinerary_summary, origin, destination,
    travel_date, return_date, amount, currency, confirmation_ref, status,
    policy_check_status, hitl_approval_ref, actor_role, metadata_json
) VALUES (
    'TD-BK-SEED-0001',
    'seed-idem-0001',
    'EMP-SEED-001',
    'Reference economy flight BLR -> DEL for policy verification',
    'Bengaluru',
    'New Delhi',
    '2026-11-15',
    '2026-11-17',
    12500.00,
    'INR',
    'CONF-SEED-001',
    'CONFIRMED',
    'COMPLIANT',
    'HITL-SEED-001',
    'EMPLOYEE',
    JSON_OBJECT('seeded', true, 'cabin', 'ECONOMY')
);

INSERT INTO booking_status_history (
    booking_id, booking_ref, previous_status, new_status, changed_by, changed_role, reason_code, remarks
)
SELECT
    bt.booking_id, bt.booking_ref, NULL, 'CONFIRMED', 'system-seed', 'ADMIN', 'SEED_INIT', 'Initial reference booking record'
FROM booking_transaction bt
WHERE bt.booking_ref = 'TD-BK-SEED-0001'
  AND NOT EXISTS (
      SELECT 1 FROM booking_status_history h WHERE h.booking_ref = 'TD-BK-SEED-0001'
  );

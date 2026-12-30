-- TravelDesk AI v2.0 - V1: MariaDB 11.8+ Native Vector Store & KB Governance Schema
-- Requires MariaDB 11.8 LTS or higher for native VECTOR(N) and MHNSW VECTOR INDEX.

CREATE TABLE IF NOT EXISTS vector_store (
    id VARCHAR(36) NOT NULL,
    content LONGTEXT NOT NULL,
    metadata JSON NOT NULL,
    embedding VECTOR(384) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    VECTOR INDEX idx_vector_store_embedding (embedding) M=16 DISTANCE=cosine
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS kb_document (
    document_id VARCHAR(64) NOT NULL,
    title VARCHAR(255) NOT NULL,
    filename VARCHAR(255) NOT NULL,
    content_hash VARCHAR(64) NOT NULL,
    document_version VARCHAR(32) NOT NULL,
    approved_version BOOLEAN NOT NULL DEFAULT FALSE,
    document_status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    role_scope VARCHAR(128) NOT NULL DEFAULT 'EMPLOYEE',
    region VARCHAR(64) NOT NULL DEFAULT 'GLOBAL',
    effective_date DATE NOT NULL,
    expiry_date DATE NULL,
    scan_status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    scan_notes VARCHAR(1024) NULL,
    chunk_count INT NOT NULL DEFAULT 0,
    uploaded_by VARCHAR(128) NOT NULL,
    uploaded_role VARCHAR(64) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (document_id),
    UNIQUE KEY uq_kb_document_hash_version (content_hash, document_version),
    INDEX idx_kb_document_filter (document_status, approved_version, region, effective_date),
    INDEX idx_kb_document_scan (scan_status),
    CONSTRAINT chk_kb_document_status CHECK (document_status IN ('DRAFT', 'ACTIVE', 'DEPRECATED', 'QUARANTINED')),
    CONSTRAINT chk_kb_scan_status CHECK (scan_status IN ('PENDING', 'PASSED', 'QUARANTINED', 'REJECTED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS kb_document_quarantine (
    quarantine_id VARCHAR(64) NOT NULL,
    document_id VARCHAR(64) NULL,
    filename VARCHAR(255) NOT NULL,
    content_hash VARCHAR(64) NOT NULL,
    reason_code VARCHAR(64) NOT NULL,
    matched_rules JSON NOT NULL,
    redacted_excerpt TEXT NOT NULL,
    uploaded_by VARCHAR(128) NOT NULL,
    uploaded_role VARCHAR(64) NOT NULL,
    quarantined_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (quarantine_id),
    INDEX idx_kb_quarantine_hash (content_hash),
    INDEX idx_kb_quarantine_time (quarantined_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

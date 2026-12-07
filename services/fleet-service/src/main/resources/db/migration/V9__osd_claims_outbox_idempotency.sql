-- Additive zero-downtime migration for OS&D Claims Saga, Refund Ledger,
-- Idempotency Keys, and Transactional Outbox.

CREATE TABLE IF NOT EXISTS osd_claims (
    id VARCHAR(64) PRIMARY KEY,
    freight_id VARCHAR(64) NOT NULL UNIQUE,
    trailer_id VARCHAR(64),
    claim_type VARCHAR(24) NOT NULL, -- OVERAGE, SHORTAGE, DAMAGE
    saga_stage VARCHAR(32) NOT NULL, -- INTAKE, HUB_ATTRIBUTION, LIABILITY_RESOLVED, REFUND_DISPATCHED, REPLACEMENT_DISPATCHED, COMPENSATED
    stage_rank INT NOT NULL DEFAULT 1,
    attributed_hub VARCHAR(64),
    attributed_trailer_code VARCHAR(32),
    liable_party VARCHAR(64), -- CARRIER, WAREHOUSE_HUB, SHIPPER
    scan_count INT NOT NULL DEFAULT 0,
    refund_amount_usd DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    refund_issued BOOLEAN NOT NULL DEFAULT FALSE,
    notes TEXT,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_osd_claims_stage ON osd_claims (saga_stage, updated_at DESC);

CREATE TABLE IF NOT EXISTS refund_ledger (
    id VARCHAR(64) PRIMARY KEY,
    claim_id VARCHAR(64) NOT NULL REFERENCES osd_claims(id) ON DELETE CASCADE,
    freight_id VARCHAR(64) NOT NULL,
    idempotency_key VARCHAR(128),
    payout_type VARCHAR(24) NOT NULL, -- REFUND, REPLACEMENT, REVERSAL
    amount_usd DOUBLE PRECISION NOT NULL,
    status VARCHAR(24) NOT NULL, -- DISPATCHED, REVERSED
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_refund_ledger_claim ON refund_ledger (claim_id, created_at DESC);

CREATE TABLE IF NOT EXISTS idempotency_keys (
    idempotency_key VARCHAR(128) PRIMARY KEY,
    freight_id VARCHAR(64) NOT NULL,
    event_type VARCHAR(48) NOT NULL,
    outcome_status VARCHAR(32) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_idempotency_freight ON idempotency_keys (freight_id, created_at DESC);

CREATE TABLE IF NOT EXISTS outbox_events (
    id VARCHAR(64) PRIMARY KEY,
    aggregate_type VARCHAR(48) NOT NULL,
    aggregate_id VARCHAR(64) NOT NULL,
    topic VARCHAR(128) NOT NULL,
    partition_key VARCHAR(64) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    payload TEXT NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING', -- PENDING, PUBLISHED, FAILED
    retry_count INT NOT NULL DEFAULT 0,
    last_error TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX IF NOT EXISTS idx_outbox_pending ON outbox_events (status, created_at ASC);

-- Seed two realistic OS&D claims for immediate Saga & Outbox demo
INSERT INTO osd_claims (
    id, freight_id, trailer_id, claim_type, saga_stage, stage_rank,
    attributed_hub, attributed_trailer_code, liable_party,
    scan_count, refund_amount_usd, refund_issued, notes, version
) VALUES
    ('clm-101', 'frt-101-2', 'trl-in-101', 'SHORTAGE', 'HUB_ATTRIBUTION', 2,
     'HUB-ORD-01', 'HBX-TRL-4821', 'CARRIER',
     3, 1250.00, FALSE, 'Manifest lists 5 skids; only 3 found at Dock IN-01', 0),
    ('clm-102', 'frt-hist-ret1', 'trl-in-102', 'DAMAGE', 'LIABILITY_RESOLVED', 3,
     'HUB-ORD-01', 'HBX-TRL-4904', 'CARRIER',
     4, 890.00, FALSE, 'Tempered glass shattered in transit; ready for refund dispatch', 0)
ON CONFLICT (id) DO NOTHING;

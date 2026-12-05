CREATE TABLE IF NOT EXISTS freight_skids (
    id VARCHAR(64) PRIMARY KEY,
    freight_id VARCHAR(64) NOT NULL REFERENCES freight_items(id) ON DELETE CASCADE,
    skid_number VARCHAR(48) NOT NULL,
    barcode VARCHAR(64) NOT NULL,
    weight_kg DOUBLE PRECISION NOT NULL,
    dimensions_cm VARCHAR(48) NOT NULL DEFAULT '120x100x140',
    stackable BOOLEAN NOT NULL DEFAULT TRUE,
    handling_status VARCHAR(24) NOT NULL,
    scanned_by VARCHAR(64),
    scanned_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_freight_skids_freight ON freight_skids (freight_id);

-- Seed multiple skids per seeded freight item
INSERT INTO freight_skids (
    id, freight_id, skid_number, barcode, weight_kg, dimensions_cm, stackable, handling_status, scanned_by, scanned_at
) VALUES
    -- frt-101-1 (UNLOADED, 320kg -> 2 skids)
    ('skd-101-1a', 'frt-101-1', 'SKD-4821-A1', 'SSCC-0048210101', 160.0, '120x100x130', FALSE, 'UNLOADED', 'DOCK-OP-01', CURRENT_TIMESTAMP - INTERVAL '25 minutes'),
    ('skd-101-1b', 'frt-101-1', 'SKD-4821-A2', 'SSCC-0048210102', 160.0, '120x100x130', FALSE, 'UNLOADED', 'DOCK-OP-01', CURRENT_TIMESTAMP - INTERVAL '24 minutes'),

    -- frt-101-2 (ON_TRAILER, 450kg -> 3 skids)
    ('skd-101-2a', 'frt-101-2', 'SKD-4821-B1', 'SSCC-0048210201', 150.0, '120x100x150', TRUE, 'ON_TRAILER', NULL, NULL),
    ('skd-101-2b', 'frt-101-2', 'SKD-4821-B2', 'SSCC-0048210202', 150.0, '120x100x150', TRUE, 'ON_TRAILER', NULL, NULL),
    ('skd-101-2c', 'frt-101-2', 'SKD-4821-B3', 'SSCC-0048210203', 150.0, '120x100x150', TRUE, 'ON_TRAILER', NULL, NULL),

    -- frt-101-3 (ON_TRAILER, 380kg -> 2 skids)
    ('skd-101-3a', 'frt-101-3', 'SKD-4821-C1', 'SSCC-0048210301', 190.0, '120x100x160', FALSE, 'ON_TRAILER', NULL, NULL),
    ('skd-101-3b', 'frt-101-3', 'SKD-4821-C2', 'SSCC-0048210302', 190.0, '120x100x160', FALSE, 'ON_TRAILER', NULL, NULL),

    -- frt-101-4 (ON_TRAILER, 270kg -> 2 skids)
    ('skd-101-4a', 'frt-101-4', 'SKD-4821-D1', 'SSCC-0048210401', 135.0, '120x100x120', TRUE, 'ON_TRAILER', NULL, NULL),
    ('skd-101-4b', 'frt-101-4', 'SKD-4821-D2', 'SSCC-0048210402', 135.0, '120x100x120', TRUE, 'ON_TRAILER', NULL, NULL),

    -- frt-102-1 (ON_TRAILER, 410kg -> 2 skids)
    ('skd-102-1a', 'frt-102-1', 'SKD-4904-A1', 'SSCC-0049040101', 205.0, '120x100x145', FALSE, 'ON_TRAILER', NULL, NULL),
    ('skd-102-1b', 'frt-102-1', 'SKD-4904-A2', 'SSCC-0049040102', 205.0, '120x100x145', FALSE, 'ON_TRAILER', NULL, NULL),

    -- frt-201-1 (LOADED, 320kg -> 2 skids)
    ('skd-201-1a', 'frt-201-1', 'SKD-7101-A1', 'SSCC-0071010101', 160.0, '120x100x130', FALSE, 'LOADED', 'DOCK-OP-02', CURRENT_TIMESTAMP - INTERVAL '15 minutes'),
    ('skd-201-1b', 'frt-201-1', 'SKD-7101-A2', 'SSCC-0071010102', 160.0, '120x100x130', FALSE, 'LOADED', 'DOCK-OP-02', CURRENT_TIMESTAMP - INTERVAL '14 minutes'),

    -- frt-201-3 (STAGED, 380kg -> 2 skids)
    ('skd-201-3a', 'frt-201-3', 'SKD-7101-C1', 'SSCC-0071010301', 190.0, '120x100x160', FALSE, 'STAGED', NULL, NULL),
    ('skd-201-3b', 'frt-201-3', 'SKD-7101-C2', 'SSCC-0071010302', 190.0, '120x100x160', FALSE, 'STAGED', NULL, NULL),

    -- frt-202-2 (STAGED, 340kg -> 2 skids)
    ('skd-202-2a', 'frt-202-2', 'SKD-7208-B1', 'SSCC-0072080201', 170.0, '120x100x140', TRUE, 'STAGED', NULL, NULL),
    ('skd-202-2b', 'frt-202-2', 'SKD-7208-B2', 'SSCC-0072080202', 170.0, '120x100x140', TRUE, 'STAGED', NULL, NULL),

    -- frt-203-1 (STAGED, 360kg -> 3 skids)
    ('skd-203-1a', 'frt-203-1', 'SKD-7315-A1', 'SSCC-0073150101', 120.0, '120x100x135', TRUE, 'STAGED', NULL, NULL),
    ('skd-203-1b', 'frt-203-1', 'SKD-7315-A2', 'SSCC-0073150102', 120.0, '120x100x135', TRUE, 'STAGED', NULL, NULL),
    ('skd-203-1c', 'frt-203-1', 'SKD-7315-A3', 'SSCC-0073150103', 120.0, '120x100x135', TRUE, 'STAGED', NULL, NULL)
ON CONFLICT (id) DO NOTHING;

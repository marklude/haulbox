ALTER TABLE freight_items ADD COLUMN IF NOT EXISTS expected_skid_count INT NOT NULL DEFAULT 1;
ALTER TABLE freight_items ADD COLUMN IF NOT EXISTS actual_skid_count INT NOT NULL DEFAULT 1;
ALTER TABLE freight_items ADD COLUMN IF NOT EXISTS osd_status VARCHAR(24) NOT NULL DEFAULT 'MATCHED';
ALTER TABLE freight_items ADD COLUMN IF NOT EXISTS osd_notes TEXT;

-- Backfill expected & actual skid counts from existing freight_skids
UPDATE freight_items fi
SET expected_skid_count = GREATEST(1, COALESCE((SELECT COUNT(*) FROM freight_skids fs WHERE fs.freight_id = fi.id), 1)),
    actual_skid_count   = GREATEST(1, COALESCE((SELECT COUNT(*) FROM freight_skids fs WHERE fs.freight_id = fi.id), 1));

-- Example seeded shortage on frt-101-2: manifest lists 5 skids, only 3 physically found on trailer
UPDATE freight_items
SET expected_skid_count = 5,
    actual_skid_count   = 3,
    osd_status          = 'SHORTAGE',
    osd_notes           = 'Manifest lists 5 skids; only 3 physically found on trailer'
WHERE id = 'frt-101-2';

UPDATE trailer_manifests
SET status = 'DISCREPANCY'
WHERE id = 'mnf-in-101';

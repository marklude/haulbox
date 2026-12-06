ALTER TABLE freight_items ADD COLUMN IF NOT EXISTS damaged_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE freight_items ADD COLUMN IF NOT EXISTS remediated_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE freight_items ADD COLUMN IF NOT EXISTS returned_at TIMESTAMP WITH TIME ZONE;

-- Seed realistic damage, remediation (rewrap/repalletize), and return history for live KPIs
INSERT INTO freight_items (
    id, manifest_id, trailer_id, freight_code, sku, description, freight_type,
    quantity, weight_kg, destination_hub, handling_status,
    damage_notes, remediation_action, scanned_by, scanned_at,
    damaged_at, remediated_at, returned_at, created_at
) VALUES
    ('frt-hist-dmg1', 'mnf-in-101', 'trl-in-101', 'FRT-DMG-101', 'ELC-7710', 'Display Panels (Rewrapped)', 'PALLET',
     6, 180.0, 'HUB-EWR-01', 'UNLOADED',
     NULL, 'REWRAPPED', 'PKG-HANDLER-01', CURRENT_TIMESTAMP - INTERVAL '1 hour',
     CURRENT_TIMESTAMP - INTERVAL '1 hour 35 minutes', CURRENT_TIMESTAMP - INTERVAL '1 hour', NULL,
     CURRENT_TIMESTAMP - INTERVAL '2 hours'),
    ('frt-hist-dmg2', 'mnf-out-201', 'trl-out-201', 'FRT-DMG-102', 'IND-9042', 'Hydraulic Valves (Repalletized)', 'CRATE',
     8, 260.0, 'HUB-EWR-01', 'LOADED',
     NULL, 'REPALLETIZED', 'PKG-HANDLER-02', CURRENT_TIMESTAMP - INTERVAL '40 minutes',
     CURRENT_TIMESTAMP - INTERVAL '1 hour 30 minutes', CURRENT_TIMESTAMP - INTERVAL '40 minutes', NULL,
     CURRENT_TIMESTAMP - INTERVAL '2 hours'),
    ('frt-hist-ret1', 'mnf-in-102', 'trl-in-102', 'FRT-RET-201', 'GLS-3301', 'Tempered Glass Sheets (Returned)', 'CRATE',
     4, 195.0, 'HUB-DTW-01', 'RETURNED',
     'Shattered during inbound transit — returned to shipper', NULL, 'PKG-HANDLER-03', CURRENT_TIMESTAMP - INTERVAL '30 minutes',
     CURRENT_TIMESTAMP - INTERVAL '5 hours', NULL, CURRENT_TIMESTAMP - INTERVAL '30 minutes',
     CURRENT_TIMESTAMP - INTERVAL '6 hours')
ON CONFLICT (id) DO NOTHING;

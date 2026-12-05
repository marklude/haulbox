CREATE TABLE IF NOT EXISTS parcels (
    id VARCHAR(64) PRIMARY KEY,
    tracking_number VARCHAR(48) NOT NULL UNIQUE,
    customer_name VARCHAR(128) NOT NULL,
    origin_hub VARCHAR(64) NOT NULL,
    destination_hub VARCHAR(64) NOT NULL,
    weight_kg DOUBLE PRECISION NOT NULL,
    priority VARCHAR(32) NOT NULL DEFAULT 'STANDARD',
    status VARCHAR(32) NOT NULL,
    inbound_dock_door VARCHAR(32),
    outbound_dock_door VARCHAR(32),
    outbound_trailer_id VARCHAR(64),
    outbound_trailer_code VARCHAR(32),
    workflow_id VARCHAR(128),
    estimated_departure TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_parcels_tracking ON parcels (tracking_number);
CREATE INDEX IF NOT EXISTS idx_parcels_trailer ON parcels (outbound_trailer_id);

CREATE TABLE IF NOT EXISTS shipment_timeline (
    id VARCHAR(64) PRIMARY KEY,
    tracking_number VARCHAR(48) NOT NULL,
    status VARCHAR(32) NOT NULL,
    facility VARCHAR(64) NOT NULL,
    dock_door VARCHAR(32),
    trailer_code VARCHAR(32),
    message TEXT NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_timeline_tracking ON shipment_timeline (tracking_number, occurred_at DESC);

-- Seed sample parcels for immediate cross-dock & customer shipment visibility demo
INSERT INTO parcels (
    id, tracking_number, customer_name, origin_hub, destination_hub,
    weight_kg, priority, status, inbound_dock_door, outbound_dock_door,
    outbound_trailer_id, outbound_trailer_code, workflow_id, estimated_departure
) VALUES
    ('pcl-1001', 'HBX-2026-9001', 'Acme Medical Supply', 'HUB-MSP-02', 'HUB-EWR-01',
     14.2, 'EXPRESS', 'CROSS_DOCK_ASSIGNED', 'IN-01', 'OUT-01',
     'trl-out-201', 'HBX-TRL-7101', 'crossdock-HBX-2026-9001', CURRENT_TIMESTAMP + INTERVAL '4 hours'),
    ('pcl-1002', 'HBX-2026-9002', 'Northstar Robotics', 'HUB-DTW-01', 'HUB-DFW-01',
     22.8, 'PRIORITY', 'LOADED_ON_TRAILER', 'IN-02', 'OUT-02',
     'trl-out-202', 'HBX-TRL-7208', 'crossdock-HBX-2026-9002', CURRENT_TIMESTAMP + INTERVAL '3 hours'),
    ('pcl-1003', 'HBX-2026-9003', 'Cascade Outdoor Co.', 'HUB-MSP-02', 'HUB-LAX-01',
     8.5, 'STANDARD', 'DISPATCHED', 'IN-01', 'OUT-03',
     'trl-out-203', 'HBX-TRL-7315', 'crossdock-HBX-2026-9003', CURRENT_TIMESTAMP + INTERVAL '5 hours')
ON CONFLICT (id) DO NOTHING;

INSERT INTO shipment_timeline (id, tracking_number, status, facility, dock_door, trailer_code, message, occurred_at) VALUES
    ('evt-1001-1', 'HBX-2026-9001', 'RECEIVED', 'HUB-ORD-01', 'IN-01', NULL,
     'Parcel scanned off inbound trailer at dock IN-01', CURRENT_TIMESTAMP - INTERVAL '35 minutes'),
    ('evt-1001-2', 'HBX-2026-9001', 'CROSS_DOCK_ASSIGNED', 'HUB-ORD-01', 'OUT-01', 'HBX-TRL-7101',
     'Cross-dock route reserved on outbound trailer HBX-TRL-7101 (Dock OUT-01)', CURRENT_TIMESTAMP - INTERVAL '25 minutes'),
    ('evt-1002-1', 'HBX-2026-9002', 'RECEIVED', 'HUB-ORD-01', 'IN-02', NULL,
     'Parcel scanned off inbound trailer at dock IN-02', CURRENT_TIMESTAMP - INTERVAL '50 minutes'),
    ('evt-1002-2', 'HBX-2026-9002', 'LOADED_ON_TRAILER', 'HUB-ORD-01', 'OUT-02', 'HBX-TRL-7208',
     'Physically loaded onto outbound trailer HBX-TRL-7208 at Dock OUT-02', CURRENT_TIMESTAMP - INTERVAL '18 minutes'),
    ('evt-1003-1', 'HBX-2026-9003', 'RECEIVED', 'HUB-ORD-01', 'IN-01', NULL,
     'Parcel scanned off inbound trailer at dock IN-01', CURRENT_TIMESTAMP - INTERVAL '90 minutes'),
    ('evt-1003-2', 'HBX-2026-9003', 'DISPATCHED', 'HUB-ORD-01', 'OUT-03', 'HBX-TRL-7315',
     'Dispatched from HUB-ORD-01 aboard HBX-TRL-7315 toward HUB-LAX-01', CURRENT_TIMESTAMP - INTERVAL '10 minutes')
ON CONFLICT (id) DO NOTHING;

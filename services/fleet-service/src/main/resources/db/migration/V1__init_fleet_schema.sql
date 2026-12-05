CREATE TABLE IF NOT EXISTS dock_doors (
    id VARCHAR(64) PRIMARY KEY,
    door_code VARCHAR(32) NOT NULL UNIQUE,
    door_type VARCHAR(32) NOT NULL,
    occupied BOOLEAN NOT NULL DEFAULT FALSE,
    current_trailer_id VARCHAR(64),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS trailers (
    id VARCHAR(64) PRIMARY KEY,
    trailer_code VARCHAR(32) NOT NULL UNIQUE,
    carrier VARCHAR(128) NOT NULL,
    direction VARCHAR(16) NOT NULL,
    status VARCHAR(32) NOT NULL,
    dock_door VARCHAR(32),
    origin_hub VARCHAR(64) NOT NULL,
    destination_hub VARCHAR(64) NOT NULL,
    parcel_count INT NOT NULL DEFAULT 0,
    max_parcel_capacity INT NOT NULL DEFAULT 500,
    current_weight_kg DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    max_weight_kg DOUBLE PRECISION NOT NULL DEFAULT 18000.0,
    scheduled_arrival TIMESTAMP WITH TIME ZONE,
    estimated_departure TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_trailers_direction_status_dest
    ON trailers (direction, status, destination_hub);

-- Seed dock doors for Hub ORD-01
INSERT INTO dock_doors (id, door_code, door_type, occupied, current_trailer_id) VALUES
    ('dock-in-01', 'IN-01', 'INBOUND', TRUE, 'trl-in-101'),
    ('dock-in-02', 'IN-02', 'INBOUND', TRUE, 'trl-in-102'),
    ('dock-in-03', 'IN-03', 'INBOUND', FALSE, NULL),
    ('dock-out-01', 'OUT-01', 'OUTBOUND', TRUE, 'trl-out-201'),
    ('dock-out-02', 'OUT-02', 'OUTBOUND', TRUE, 'trl-out-202'),
    ('dock-out-03', 'OUT-03', 'OUTBOUND', TRUE, 'trl-out-203'),
    ('dock-out-04', 'OUT-04', 'OUTBOUND', FALSE, NULL)
ON CONFLICT (id) DO NOTHING;

-- Seed active inbound & outbound trailers
INSERT INTO trailers (
    id, trailer_code, carrier, direction, status, dock_door,
    origin_hub, destination_hub, parcel_count, max_parcel_capacity,
    current_weight_kg, max_weight_kg, scheduled_arrival, estimated_departure
) VALUES
    ('trl-in-101', 'HBX-TRL-4821', 'Midwest Freight Lines', 'INBOUND', 'UNLOADING', 'IN-01',
     'HUB-MSP-02', 'HUB-ORD-01', 142, 450, 2150.5, 18000.0,
     CURRENT_TIMESTAMP - INTERVAL '1 hour', CURRENT_TIMESTAMP + INTERVAL '2 hours'),
    ('trl-in-102', 'HBX-TRL-4904', 'Great Lakes Express', 'INBOUND', 'DOCKED', 'IN-02',
     'HUB-DTW-01', 'HUB-ORD-01', 88, 400, 1340.0, 16000.0,
     CURRENT_TIMESTAMP - INTERVAL '20 minutes', CURRENT_TIMESTAMP + INTERVAL '3 hours'),
    ('trl-out-201', 'HBX-TRL-7101', 'Atlantic Parcel Linehaul', 'OUTBOUND', 'LOADING', 'OUT-01',
     'HUB-ORD-01', 'HUB-EWR-01', 64, 500, 980.0, 18000.0,
     CURRENT_TIMESTAMP - INTERVAL '30 minutes', CURRENT_TIMESTAMP + INTERVAL '4 hours'),
    ('trl-out-202', 'HBX-TRL-7208', 'Sunbelt Express', 'OUTBOUND', 'LOADING', 'OUT-02',
     'HUB-ORD-01', 'HUB-DFW-01', 41, 500, 620.0, 18000.0,
     CURRENT_TIMESTAMP - INTERVAL '45 minutes', CURRENT_TIMESTAMP + INTERVAL '3 hours'),
    ('trl-out-203', 'HBX-TRL-7315', 'Pacific Coast Linehaul', 'OUTBOUND', 'LOADING', 'OUT-03',
     'HUB-ORD-01', 'HUB-LAX-01', 29, 500, 410.0, 18000.0,
     CURRENT_TIMESTAMP - INTERVAL '15 minutes', CURRENT_TIMESTAMP + INTERVAL '5 hours')
ON CONFLICT (id) DO NOTHING;

-- 1. Distribution Centers
CREATE TABLE IF NOT EXISTS distribution_centers (
    id VARCHAR(64) PRIMARY KEY,
    center_code VARCHAR(32) NOT NULL UNIQUE,
    name VARCHAR(128) NOT NULL,
    region VARCHAR(64) NOT NULL,
    city VARCHAR(64) NOT NULL,
    state VARCHAR(32) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 2. Warehouses (each warehouse belongs to a distribution center)
CREATE TABLE IF NOT EXISTS warehouses (
    id VARCHAR(64) PRIMARY KEY,
    warehouse_code VARCHAR(32) NOT NULL UNIQUE,
    name VARCHAR(128) NOT NULL,
    center_id VARCHAR(64) NOT NULL REFERENCES distribution_centers(id),
    city VARCHAR(64) NOT NULL,
    max_dock_doors INT NOT NULL DEFAULT 12,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_warehouses_center ON warehouses (center_id);

-- 3. Associate dock doors & trailers with a warehouse
ALTER TABLE dock_doors ADD COLUMN IF NOT EXISTS warehouse_id VARCHAR(64) REFERENCES warehouses(id);
ALTER TABLE trailers ADD COLUMN IF NOT EXISTS warehouse_id VARCHAR(64) REFERENCES warehouses(id);

-- 4. Trailer Manifests
CREATE TABLE IF NOT EXISTS trailer_manifests (
    id VARCHAR(64) PRIMARY KEY,
    manifest_number VARCHAR(48) NOT NULL UNIQUE,
    trailer_id VARCHAR(64) NOT NULL UNIQUE REFERENCES trailers(id) ON DELETE CASCADE,
    warehouse_id VARCHAR(64) NOT NULL REFERENCES warehouses(id),
    operation_type VARCHAR(16) NOT NULL,
    status VARCHAR(24) NOT NULL,
    bill_of_lading VARCHAR(64) NOT NULL,
    seal_number VARCHAR(48),
    total_pieces INT NOT NULL DEFAULT 0,
    processed_pieces INT NOT NULL DEFAULT 0,
    total_weight_kg DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    processed_weight_kg DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 5. Freight Items on a Trailer Manifest
CREATE TABLE IF NOT EXISTS freight_items (
    id VARCHAR(64) PRIMARY KEY,
    manifest_id VARCHAR(64) NOT NULL REFERENCES trailer_manifests(id) ON DELETE CASCADE,
    trailer_id VARCHAR(64) NOT NULL REFERENCES trailers(id) ON DELETE CASCADE,
    freight_code VARCHAR(48) NOT NULL,
    sku VARCHAR(48) NOT NULL,
    description VARCHAR(255) NOT NULL,
    freight_type VARCHAR(32) NOT NULL DEFAULT 'PALLET',
    quantity INT NOT NULL DEFAULT 1,
    weight_kg DOUBLE PRECISION NOT NULL,
    destination_hub VARCHAR(64) NOT NULL,
    handling_status VARCHAR(24) NOT NULL,
    scanned_by VARCHAR(64),
    scanned_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_freight_manifest ON freight_items (manifest_id);

-- Seed Distribution Centers
INSERT INTO distribution_centers (id, center_code, name, region, city, state) VALUES
    ('ctr-midwest', 'CTR-MIDWEST', 'Midwest Central Distribution Center', 'Midwest', 'Chicago', 'IL'),
    ('ctr-east', 'CTR-EAST', 'Northeast Atlantic Distribution Center', 'Northeast', 'Newark', 'NJ'),
    ('ctr-west', 'CTR-WEST', 'Pacific Southwest Distribution Center', 'West', 'Los Angeles', 'CA')
ON CONFLICT (id) DO NOTHING;

-- Seed Warehouses under Centers
INSERT INTO warehouses (id, warehouse_code, name, center_id, city, max_dock_doors) VALUES
    ('wh-ord-north', 'WH-ORD-NORTH', 'Chicago North Parcel Warehouse', 'ctr-midwest', 'Chicago', 10),
    ('wh-ord-south', 'WH-ORD-SOUTH', 'Chicago South Freight Cross-Dock', 'ctr-midwest', 'Joliet', 8),
    ('wh-ewr-01', 'WH-EWR-01', 'Newark Port Warehouse', 'ctr-east', 'Newark', 12)
ON CONFLICT (id) DO NOTHING;

-- Assign existing dock doors to warehouses
UPDATE dock_doors SET warehouse_id = 'wh-ord-north'
WHERE id IN ('dock-in-01', 'dock-in-02', 'dock-out-01', 'dock-out-02') AND warehouse_id IS NULL;

UPDATE dock_doors SET warehouse_id = 'wh-ord-south'
WHERE id IN ('dock-in-03', 'dock-out-03', 'dock-out-04') AND warehouse_id IS NULL;

-- Assign existing trailers to warehouses
UPDATE trailers SET warehouse_id = 'wh-ord-north'
WHERE id IN ('trl-in-101', 'trl-in-102', 'trl-out-201', 'trl-out-202') AND warehouse_id IS NULL;

UPDATE trailers SET warehouse_id = 'wh-ord-south'
WHERE id IN ('trl-out-203') AND warehouse_id IS NULL;

-- Seed Manifests for existing docked trailers
INSERT INTO trailer_manifests (
    id, manifest_number, trailer_id, warehouse_id, operation_type, status,
    bill_of_lading, seal_number, total_pieces, processed_pieces, total_weight_kg, processed_weight_kg
) VALUES
    ('mnf-in-101', 'MNF-2026-4821', 'trl-in-101', 'wh-ord-north', 'UNLOADING', 'IN_PROGRESS',
     'BOL-MW-88412', 'SEAL-99104', 4, 1, 1420.0, 320.0),
    ('mnf-in-102', 'MNF-2026-4904', 'trl-in-102', 'wh-ord-north', 'UNLOADING', 'OPEN',
     'BOL-GL-77219', 'SEAL-99210', 3, 0, 980.0, 0.0),
    ('mnf-out-201', 'MNF-2026-7101', 'trl-out-201', 'wh-ord-north', 'LOADING', 'IN_PROGRESS',
     'BOL-AT-55101', NULL, 4, 2, 1150.0, 560.0),
    ('mnf-out-202', 'MNF-2026-7208', 'trl-out-202', 'wh-ord-north', 'LOADING', 'IN_PROGRESS',
     'BOL-SB-66208', NULL, 3, 1, 840.0, 290.0),
    ('mnf-out-203', 'MNF-2026-7315', 'trl-out-203', 'wh-ord-south', 'LOADING', 'OPEN',
     'BOL-PC-44315', NULL, 2, 0, 610.0, 0.0)
ON CONFLICT (id) DO NOTHING;

-- Seed Freight Items
INSERT INTO freight_items (
    id, manifest_id, trailer_id, freight_code, sku, description, freight_type,
    quantity, weight_kg, destination_hub, handling_status, scanned_by, scanned_at
) VALUES
    -- Inbound trl-in-101 (UNLOADING)
    ('frt-101-1', 'mnf-in-101', 'trl-in-101', 'FRT-4821-A', 'MED-8801', 'Sterile Surgical Kits (Palletized)', 'COLD_CHAIN',
     12, 320.0, 'HUB-EWR-01', 'UNLOADED', 'DOCK-OP-01', CURRENT_TIMESTAMP - INTERVAL '25 minutes'),
    ('frt-101-2', 'mnf-in-101', 'trl-in-101', 'FRT-4821-B', 'IND-4420', 'CNC Precision Actuators', 'CRATE',
     8, 450.0, 'HUB-DFW-01', 'ON_TRAILER', NULL, NULL),
    ('frt-101-3', 'mnf-in-101', 'trl-in-101', 'FRT-4821-C', 'ELC-1904', 'Server Rack Power Units', 'PALLET',
     20, 380.0, 'HUB-EWR-01', 'ON_TRAILER', NULL, NULL),
    ('frt-101-4', 'mnf-in-101', 'trl-in-101', 'FRT-4821-D', 'RET-3310', 'Apparel Assortment Cartons', 'CARTON',
     45, 270.0, 'HUB-LAX-01', 'ON_TRAILER', NULL, NULL),

    -- Inbound trl-in-102 (DOCKED, ready to unload)
    ('frt-102-1', 'mnf-in-102', 'trl-in-102', 'FRT-4904-A', 'AUT-5120', 'EV Battery Cooling Modules', 'PALLET',
     10, 410.0, 'HUB-DFW-01', 'ON_TRAILER', NULL, NULL),
    ('frt-102-2', 'mnf-in-102', 'trl-in-102', 'FRT-4904-B', 'AUT-5199', 'Brake Caliper Assemblies', 'CRATE',
     16, 360.0, 'HUB-EWR-01', 'ON_TRAILER', NULL, NULL),
    ('frt-102-3', 'mnf-in-102', 'trl-in-102', 'FRT-4904-C', 'PKG-0082', 'Corrugated Hazmat Liners', 'CARTON',
     30, 210.0, 'HUB-ORD-01', 'ON_TRAILER', NULL, NULL),

    -- Outbound trl-out-201 (LOADING -> HUB-EWR-01)
    ('frt-201-1', 'mnf-out-201', 'trl-out-201', 'FRT-7101-A', 'MED-8801', 'Sterile Surgical Kits (Cross-Docked)', 'COLD_CHAIN',
     12, 320.0, 'HUB-EWR-01', 'LOADED', 'DOCK-OP-02', CURRENT_TIMESTAMP - INTERVAL '15 minutes'),
    ('frt-201-2', 'mnf-out-201', 'trl-out-201', 'FRT-7101-B', 'PHR-2201', 'Diagnostic Reagents Box', 'COLD_CHAIN',
     15, 240.0, 'HUB-EWR-01', 'LOADED', 'DOCK-OP-02', CURRENT_TIMESTAMP - INTERVAL '10 minutes'),
    ('frt-201-3', 'mnf-out-201', 'trl-out-201', 'FRT-7101-C', 'ELC-1904', 'Server Rack Power Units', 'PALLET',
     20, 380.0, 'HUB-EWR-01', 'STAGED', NULL, NULL),
    ('frt-201-4', 'mnf-out-201', 'trl-out-201', 'FRT-7101-D', 'OFF-1029', 'Commercial Networking Switches', 'CARTON',
     25, 210.0, 'HUB-EWR-01', 'STAGED', NULL, NULL),

    -- Outbound trl-out-202 (LOADING -> HUB-DFW-01)
    ('frt-202-1', 'mnf-out-202', 'trl-out-202', 'FRT-7208-A', 'ROB-9910', 'Autonomous Picker Arms', 'CRATE',
     6, 290.0, 'HUB-DFW-01', 'LOADED', 'DOCK-OP-03', CURRENT_TIMESTAMP - INTERVAL '12 minutes'),
    ('frt-202-2', 'mnf-out-202', 'trl-out-202', 'FRT-7208-B', 'IND-4420', 'CNC Precision Actuators', 'CRATE',
     8, 340.0, 'HUB-DFW-01', 'STAGED', NULL, NULL),
    ('frt-202-3', 'mnf-out-202', 'trl-out-202', 'FRT-7208-C', 'SOL-7741', 'Inverter Control Boards', 'CARTON',
     18, 210.0, 'HUB-DFW-01', 'STAGED', NULL, NULL),

    -- Outbound trl-out-203 (LOADING -> HUB-LAX-01 at Chicago South)
    ('frt-203-1', 'mnf-out-203', 'trl-out-203', 'FRT-7315-A', 'OUT-6012', 'Alpine Tent Bulk Pallets', 'PALLET',
     14, 360.0, 'HUB-LAX-01', 'STAGED', NULL, NULL),
    ('frt-203-2', 'mnf-out-203', 'trl-out-203', 'FRT-7315-B', 'OUT-6088', 'Insulated Hydration Packs', 'CARTON',
     40, 250.0, 'HUB-LAX-01', 'STAGED', NULL, NULL)
ON CONFLICT (id) DO NOTHING;

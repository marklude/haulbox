ALTER TABLE parcels ADD COLUMN IF NOT EXISTS destination_city VARCHAR(64);
ALTER TABLE parcels ADD COLUMN IF NOT EXISTS delivered_at TIMESTAMP WITH TIME ZONE;

-- Backfill hub city names on existing seeded parcels
UPDATE parcels SET destination_city = 'Newark' WHERE destination_hub = 'HUB-EWR-01' AND destination_city IS NULL;
UPDATE parcels SET destination_city = 'Dallas' WHERE destination_hub = 'HUB-DFW-01' AND destination_city IS NULL;
UPDATE parcels SET destination_city = 'Los Angeles' WHERE destination_hub = 'HUB-LAX-01' AND destination_city IS NULL;
UPDATE parcels SET destination_city = 'Chicago' WHERE destination_hub = 'HUB-ORD-01' AND destination_city IS NULL;

-- Seed completed customer deliveries across hub cities for live delivery analytics
INSERT INTO parcels (
    id, tracking_number, customer_name, origin_hub, destination_hub, destination_city,
    weight_kg, priority, status, inbound_dock_door, outbound_dock_door,
    outbound_trailer_id, outbound_trailer_code, workflow_id,
    created_at, delivered_at, updated_at
) VALUES
    ('pcl-2001', 'HBX-2026-8801', 'Midwest Clinic Network', 'HUB-ORD-01', 'HUB-ORD-01', 'Chicago',
     6.4, 'EXPRESS', 'DELIVERED', 'IN-01', 'OUT-01', 'trl-out-201', 'HBX-TRL-7101', 'crossdock-HBX-2026-8801',
     CURRENT_TIMESTAMP - INTERVAL '6 hours', CURRENT_TIMESTAMP - INTERVAL '2 hours', CURRENT_TIMESTAMP - INTERVAL '2 hours'),
    ('pcl-2002', 'HBX-2026-8802', 'Lakefront Retail Group', 'HUB-ORD-01', 'HUB-ORD-01', 'Chicago',
     11.2, 'STANDARD', 'DELIVERED', 'IN-02', 'OUT-01', 'trl-out-201', 'HBX-TRL-7101', 'crossdock-HBX-2026-8802',
     CURRENT_TIMESTAMP - INTERVAL '8 hours', CURRENT_TIMESTAMP - INTERVAL '2 hours 30 minutes', CURRENT_TIMESTAMP - INTERVAL '2 hours 30 minutes'),
    ('pcl-2003', 'HBX-2026-8803', 'Liberty Pharma Supply', 'HUB-ORD-01', 'HUB-EWR-01', 'Newark',
     9.8, 'EXPRESS', 'DELIVERED', 'IN-01', 'OUT-01', 'trl-out-201', 'HBX-TRL-7101', 'crossdock-HBX-2026-8803',
     CURRENT_TIMESTAMP - INTERVAL '22 hours', CURRENT_TIMESTAMP - INTERVAL '3 hours', CURRENT_TIMESTAMP - INTERVAL '3 hours'),
    ('pcl-2004', 'HBX-2026-8804', 'Hudson Industrial Parts', 'HUB-ORD-01', 'HUB-EWR-01', 'Newark',
     18.5, 'PRIORITY', 'DELIVERED', 'IN-01', 'OUT-01', 'trl-out-201', 'HBX-TRL-7101', 'crossdock-HBX-2026-8804',
     CURRENT_TIMESTAMP - INTERVAL '26 hours', CURRENT_TIMESTAMP - INTERVAL '4 hours', CURRENT_TIMESTAMP - INTERVAL '4 hours'),
    ('pcl-2005', 'HBX-2026-8805', 'LoneStar Solar Tech', 'HUB-ORD-01', 'HUB-DFW-01', 'Dallas',
     15.0, 'PRIORITY', 'DELIVERED', 'IN-02', 'OUT-02', 'trl-out-202', 'HBX-TRL-7208', 'crossdock-HBX-2026-8805',
     CURRENT_TIMESTAMP - INTERVAL '20 hours', CURRENT_TIMESTAMP - INTERVAL '3 hours', CURRENT_TIMESTAMP - INTERVAL '3 hours'),
    ('pcl-2006', 'HBX-2026-8806', 'Metroplex Medical Labs', 'HUB-ORD-01', 'HUB-DFW-01', 'Dallas',
     7.2, 'EXPRESS', 'DELIVERED', 'IN-02', 'OUT-02', 'trl-out-202', 'HBX-TRL-7208', 'crossdock-HBX-2026-8806',
     CURRENT_TIMESTAMP - INTERVAL '18 hours', CURRENT_TIMESTAMP - INTERVAL '4 hours', CURRENT_TIMESTAMP - INTERVAL '4 hours'),
    ('pcl-2007', 'HBX-2026-8807', 'Pacific Robotics Inc.', 'HUB-ORD-01', 'HUB-LAX-01', 'Los Angeles',
     21.4, 'STANDARD', 'DELIVERED', 'IN-01', 'OUT-03', 'trl-out-203', 'HBX-TRL-7315', 'crossdock-HBX-2026-8807',
     CURRENT_TIMESTAMP - INTERVAL '36 hours', CURRENT_TIMESTAMP - INTERVAL '5 hours', CURRENT_TIMESTAMP - INTERVAL '5 hours'),
    ('pcl-2008', 'HBX-2026-8808', 'SoCal Outdoor Gear', 'HUB-ORD-01', 'HUB-LAX-01', 'Los Angeles',
     12.6, 'PRIORITY', 'DELIVERED', 'IN-01', 'OUT-03', 'trl-out-203', 'HBX-TRL-7315', 'crossdock-HBX-2026-8808',
     CURRENT_TIMESTAMP - INTERVAL '32 hours', CURRENT_TIMESTAMP - INTERVAL '4 hours', CURRENT_TIMESTAMP - INTERVAL '4 hours')
ON CONFLICT (id) DO NOTHING;

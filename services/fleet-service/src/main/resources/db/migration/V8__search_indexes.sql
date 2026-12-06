CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- Trailers search & filter indexes
CREATE INDEX IF NOT EXISTS idx_trailers_code_trgm ON trailers USING GIN (trailer_code gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_trailers_carrier_trgm ON trailers USING GIN (carrier gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_trailers_warehouse_status ON trailers (warehouse_id, status);

-- Manifests search indexes (BOL, manifest number, seal)
CREATE INDEX IF NOT EXISTS idx_manifests_number_trgm ON trailer_manifests USING GIN (manifest_number gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_manifests_bol_trgm ON trailer_manifests USING GIN (bill_of_lading gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_manifests_seal_trgm ON trailer_manifests USING GIN (seal_number gin_trgm_ops);

-- Freight items search & OS&D filter indexes
CREATE INDEX IF NOT EXISTS idx_freight_code_trgm ON freight_items USING GIN (freight_code gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_freight_sku_trgm ON freight_items USING GIN (sku gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_freight_desc_trgm ON freight_items USING GIN (description gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_freight_bay_trgm ON freight_items USING GIN (bay_location gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_freight_status_osd ON freight_items (handling_status, osd_status);

-- Freight skids search indexes (skid number, SSCC barcode)
CREATE INDEX IF NOT EXISTS idx_skid_number_trgm ON freight_skids USING GIN (skid_number gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_skid_barcode_trgm ON freight_skids USING GIN (barcode gin_trgm_ops);

-- Warehouses search index
CREATE INDEX IF NOT EXISTS idx_warehouse_name_trgm ON warehouses USING GIN (name gin_trgm_ops);

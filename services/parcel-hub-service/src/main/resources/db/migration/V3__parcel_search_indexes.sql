CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE INDEX IF NOT EXISTS idx_parcels_tracking_trgm ON parcels USING GIN (tracking_number gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_parcels_customer_trgm ON parcels USING GIN (customer_name gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_parcels_city_trgm ON parcels USING GIN (destination_city gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_parcels_trailer_trgm ON parcels USING GIN (outbound_trailer_code gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_parcels_status_updated ON parcels (status, updated_at DESC);

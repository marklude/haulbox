ALTER TABLE freight_items ADD COLUMN IF NOT EXISTS damage_notes TEXT;
ALTER TABLE freight_skids ADD COLUMN IF NOT EXISTS damage_notes TEXT;

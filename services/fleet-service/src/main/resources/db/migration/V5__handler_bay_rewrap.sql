ALTER TABLE freight_items ADD COLUMN IF NOT EXISTS bay_location VARCHAR(48);
ALTER TABLE freight_items ADD COLUMN IF NOT EXISTS remediation_action VARCHAR(32);

ALTER TABLE freight_skids ADD COLUMN IF NOT EXISTS bay_location VARCHAR(48);
ALTER TABLE freight_skids ADD COLUMN IF NOT EXISTS remediation_action VARCHAR(32);

ALTER TABLE appointments ADD COLUMN notes VARCHAR(500);

ALTER TABLE appointments DROP CONSTRAINT chk_appointments_origin;
ALTER TABLE appointments ADD CONSTRAINT chk_appointments_origin
    CHECK (origin IN ('BOT', 'SHEET', 'IMPORT', 'MANUAL'));

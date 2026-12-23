-- Cita «adicional»: se atiende por fuera del horario (antes, después o en el almuerzo). Solo la crea el panel.
ALTER TABLE appointments ADD COLUMN additional BOOLEAN NOT NULL DEFAULT FALSE;

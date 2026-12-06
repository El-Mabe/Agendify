-- Bloqueos de agenda creados por recepción (API). Separado de clinic_holidays,
-- que se reemplaza completo en cada sincronización con la pestaña "Festivos".
CREATE TABLE schedule_blocks (
    id           VARCHAR(64)  PRIMARY KEY,
    block_date   DATE         NOT NULL,
    -- start_time y end_time NULL = día completo. end_time es exclusivo.
    start_time   TIME,
    end_time     TIME,
    -- NULL = ambos consultorios.
    consultorio  VARCHAR(8),
    reason       VARCHAR(200),
    created_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_schedule_blocks_consultorio
        CHECK (consultorio IS NULL OR consultorio IN ('A', 'B')),
    CONSTRAINT chk_schedule_blocks_range
        CHECK ((start_time IS NULL AND end_time IS NULL)
            OR (start_time IS NOT NULL AND end_time IS NOT NULL AND start_time < end_time))
);

CREATE INDEX idx_schedule_blocks_date ON schedule_blocks (block_date);

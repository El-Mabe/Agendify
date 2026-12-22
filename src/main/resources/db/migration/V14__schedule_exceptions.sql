-- Horario especial de un consultorio en una fecha: reemplaza el horario normal (ClinicSchedule) ese día.
CREATE TABLE schedule_exceptions (
    id              VARCHAR(64)  PRIMARY KEY,
    exception_date  DATE         NOT NULL,
    consultorio     VARCHAR(8)   NOT NULL,
    -- end_time es exclusivo: la última cita empieza 20 minutos antes.
    start_time      TIME         NOT NULL,
    end_time        TIME         NOT NULL,
    -- lunch_start y lunch_end NULL = sin almuerzo.
    lunch_start     TIME,
    lunch_end       TIME,
    reason          VARCHAR(200),
    updated_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    -- Usuario del panel que la guardó por última vez.
    updated_by      VARCHAR(64),
    CONSTRAINT uq_schedule_exceptions_office_date UNIQUE (exception_date, consultorio),
    CONSTRAINT chk_schedule_exceptions_consultorio CHECK (consultorio IN ('A', 'B')),
    CONSTRAINT chk_schedule_exceptions_range CHECK (start_time < end_time),
    CONSTRAINT chk_schedule_exceptions_lunch
        CHECK ((lunch_start IS NULL AND lunch_end IS NULL)
            OR (lunch_start IS NOT NULL AND lunch_end IS NOT NULL
                AND start_time < lunch_start AND lunch_start < lunch_end AND lunch_end < end_time))
);

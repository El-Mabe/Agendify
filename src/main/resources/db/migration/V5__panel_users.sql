-- Usuarios del panel web (ocnilentes-web). No hay alta desde el front:
-- el ADMIN inicial se crea al arrancar con PANEL_ADMIN_USERNAME / PANEL_ADMIN_PASSWORD.
CREATE TABLE panel_users (
    id             VARCHAR(64)  PRIMARY KEY,
    username       VARCHAR(60)  NOT NULL,
    password_hash  VARCHAR(100) NOT NULL,
    display_name   VARCHAR(120) NOT NULL,
    role           VARCHAR(20)  NOT NULL,
    consultorio    VARCHAR(8),
    active         BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_panel_users_role
        CHECK (role IN ('ADMIN', 'DOCTOR', 'RECEPCION', 'GESTOR_ORDENES')),
    CONSTRAINT chk_panel_users_consultorio
        CHECK (consultorio IS NULL OR consultorio IN ('A', 'B')),
    -- Un DOCTOR siempre tiene consultorio; los demás roles no.
    CONSTRAINT chk_panel_users_doctor_consultorio
        CHECK ((role = 'DOCTOR' AND consultorio IS NOT NULL)
            OR (role <> 'DOCTOR' AND consultorio IS NULL))
);

CREATE UNIQUE INDEX uq_panel_users_username ON panel_users (LOWER(username));

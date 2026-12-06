-- SUPER_ADMIN gestiona a los ADMIN (pensado para varias sedes a futuro).
ALTER TABLE panel_users DROP CONSTRAINT chk_panel_users_role;
ALTER TABLE panel_users ADD CONSTRAINT chk_panel_users_role
    CHECK (role IN ('SUPER_ADMIN', 'ADMIN', 'DOCTOR', 'RECEPTIONIST', 'ORDER_MANAGER'));

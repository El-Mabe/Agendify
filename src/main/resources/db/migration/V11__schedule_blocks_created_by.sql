-- Usuario del panel que creó el bloqueo (los bloqueos ahora se crean desde el panel con login).
-- NULL en los bloqueos creados antes con el endpoint interno.
ALTER TABLE schedule_blocks ADD COLUMN created_by VARCHAR(64);

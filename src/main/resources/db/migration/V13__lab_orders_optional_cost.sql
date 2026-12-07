-- El costo ya no se pide al registrar la orden (se usará en un reporte de utilidad más adelante).
-- Sin costo, la utilidad queda NULL: no se sabe, que no es lo mismo que 0.
ALTER TABLE lab_orders ALTER COLUMN cost DROP NOT NULL;
ALTER TABLE lab_orders ALTER COLUMN profit DROP NOT NULL;

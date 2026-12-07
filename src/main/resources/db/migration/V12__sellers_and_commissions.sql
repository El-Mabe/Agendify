-- Vendedores: cada uno tiene una casilla; la casilla de una orden entregada dice de quién es la comisión.
CREATE TABLE sellers (
    id            VARCHAR(64)  PRIMARY KEY,
    name          VARCHAR(120) NOT NULL,
    storage_slot  VARCHAR(20)  NOT NULL,
    active        BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Una casilla pertenece a un solo vendedor activo a la vez.
CREATE UNIQUE INDEX uq_sellers_active_slot ON sellers (LOWER(storage_slot)) WHERE active;

-- Vendedor al que se le atribuyó la orden al entregarla. NULL en las entregadas antes de esta versión.
ALTER TABLE lab_orders ADD COLUMN seller_id VARCHAR(64) REFERENCES sellers (id);

-- El reporte de comisiones busca las órdenes entregadas por fecha de entrega.
CREATE INDEX idx_lab_orders_delivered_at ON lab_orders (delivered_at) WHERE status = 'DELIVERED';

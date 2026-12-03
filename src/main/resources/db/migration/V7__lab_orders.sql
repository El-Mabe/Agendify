CREATE TABLE lab_orders (
    id             VARCHAR(64)  PRIMARY KEY,
    order_number   VARCHAR(40)  NOT NULL,
    laboratory     VARCHAR(120) NOT NULL,
    sale_date      DATE         NOT NULL,
    arrival_date   DATE         NOT NULL,
    patient_name   VARCHAR(200) NOT NULL,
    phone          VARCHAR(30)  NOT NULL,
    lens_type      VARCHAR(120) NOT NULL,
    cost           BIGINT       NOT NULL,
    price          BIGINT       NOT NULL,
    profit         BIGINT       NOT NULL,
    storage_slot   VARCHAR(20),
    status         VARCHAR(20)  NOT NULL,
    -- Número, paciente y teléfono en minúsculas y sin tildes, para buscar sin distinguirlas.
    search_text    VARCHAR(400) NOT NULL,
    created_by     VARCHAR(64),
    delivered_at   TIMESTAMP,
    delivered_by   VARCHAR(64),
    version        BIGINT       NOT NULL DEFAULT 0,
    created_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_lab_orders_order_number UNIQUE (order_number),
    CONSTRAINT chk_lab_orders_status CHECK (status IN ('READY', 'DELIVERED')),
    CONSTRAINT chk_lab_orders_amounts CHECK (cost >= 0 AND price >= 0)
);

CREATE INDEX idx_lab_orders_arrival_date ON lab_orders (arrival_date DESC);
CREATE INDEX idx_lab_orders_sale_date ON lab_orders (sale_date DESC);
CREATE INDEX idx_lab_orders_patient_name ON lab_orders (patient_name);

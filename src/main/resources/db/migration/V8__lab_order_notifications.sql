-- WhatsApp notices for lab orders: stage 0 = "order ready", 1..n = pickup reminders.
CREATE TABLE lab_order_notifications (
    id              BIGSERIAL PRIMARY KEY,
    order_id        VARCHAR(64)  NOT NULL REFERENCES lab_orders (id) ON DELETE CASCADE,
    stage           SMALLINT     NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    phone           VARCHAR(30)  NOT NULL,
    template_name   VARCHAR(100) NOT NULL,
    attempts        INTEGER      NOT NULL DEFAULT 0,
    meta_message_id VARCHAR(128),
    error_message   VARCHAR(500),
    sent_at         TIMESTAMP,
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_lab_order_notifications_order_stage UNIQUE (order_id, stage),
    CONSTRAINT ck_lab_order_notifications_stage CHECK (stage >= 0),
    CONSTRAINT ck_lab_order_notifications_status CHECK (status IN ('SENT', 'FAILED', 'SKIPPED'))
);

CREATE INDEX idx_lab_orders_status_arrival ON lab_orders (status, arrival_date);

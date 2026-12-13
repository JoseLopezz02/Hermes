CREATE TABLE IF NOT EXISTS idempotency_key(
    merchant_id uuid NOT NULL,
    key varchar(255) NOT NULL,
    request_hash varchar(255) NOT NULL,
    payment_id uuid,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_idempotency_key_merchant_id UNIQUE (merchant_id, key),
    CONSTRAINT fk_idempotency_key_payment FOREIGN KEY (payment_id) REFERENCES payment_order(id),
    CONSTRAINT fk_idempotency_key_merchant FOREIGN KEY (merchant_id) REFERENCES merchant(id)
);
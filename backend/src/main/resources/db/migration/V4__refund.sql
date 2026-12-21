CREATE TABLE IF NOT EXISTS payment_refund(
    id uuid PRIMARY KEY NOT NULL DEFAULT uuidv7(),
    payment_order_id uuid NOT NULL,
    amount BIGINT NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    status varchar(255) NOT NULL,
    CONSTRAINT fk_refund_payment_order FOREIGN KEY (payment_order_id) REFERENCES payment_order(id)
);
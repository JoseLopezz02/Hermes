CREATE TABLE IF NOT EXISTS merchant(
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    status varchar(50) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    name varchar(100) NOT NULL,
    api_key_hash varchar(255) NOT NULL,
    CONSTRAINT uq_api_key_hash UNIQUE(api_key_hash)
);

CREATE TABLE IF NOT EXISTS payment_order(
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    merchant_id uuid NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    amount BIGINT NOT NULL,
    currency varchar(3) NOT NULL, -- ISO 4217
    status varchar(50) NOT NULL, -- the current status (PaymentOrderStatus)
    CONSTRAINT ck_payment_order_amount CHECK (amount > 0),
    CONSTRAINT fk_payment_order_merchant FOREIGN KEY (merchant_id) REFERENCES merchant(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS merchant_account(
    email varchar(255) NOT NULL UNIQUE,
    password varchar(255) NOT NULL,
    merchant_id uuid NOT NULL,
    avatar varchar (512),
    joined_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT fk_account_merchant FOREIGN KEY (merchant_id) REFERENCES merchant(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS outbox_event(
    id uuid PRIMARY KEY NOT NULL DEFAULT uuidv7(),
    payment_id uuid NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    payload varchar(512),
    event_type varchar (100) NOT NULL,
    status varchar(100) NOT NULL,
    CONSTRAINT fk_outbox_payment FOREIGN KEY (payment_id) REFERENCES payment_order(id)
);

CREATE INDEX idx_outbox_event_payment_id on outbox_event (payment_id);

CREATE TABLE IF NOT EXISTS payment_event(
    id uuid PRIMARY KEY NOT NULL DEFAULT uuidv7(),
    payment_id uuid NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    status varchar(50) NOT NULL, -- the status the payment reached at created_at
    payload varchar(512),
    CONSTRAINT fk_payment_event_payment FOREIGN KEY (payment_id) REFERENCES payment_order(id)
);

CREATE INDEX idx_payment_event_payment_id on payment_event (payment_id);


CREATE TABLE system_log (
            id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
            log_level VARCHAR(16) NOT NULL,
            reason VARCHAR(64) NOT NULL,
            source VARCHAR(150) NOT NULL,
            message VARCHAR(1000) NOT NULL,
            exception_type VARCHAR(255),
            stack_trace TEXT,
            creation_date timestamptz NOT NULL DEFAULT now()
);

-- Triage reads are "newest first", optionally narrowed to one area.
CREATE INDEX idx_system_log_created ON system_log (creation_date DESC);
CREATE INDEX idx_system_log_reason_created ON system_log (reason, creation_date DESC);


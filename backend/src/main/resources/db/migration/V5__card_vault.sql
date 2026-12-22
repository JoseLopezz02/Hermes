CREATE TABLE card_vault(
    token uuid PRIMARY KEY NOT NULL,
    ciphertext bytea NOT NULL CHECK ( octet_length(ciphertext) > 16 ),
    iv bytea NOT NULL CHECK ( octet_length(iv) = 12 ),
    created_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz NOT NULL CHECK ( expires_at > created_at ),
    key_version smallint NOT NULL CHECK ( key_version > 0 )
);

ALTER TABLE payment_order ADD COLUMN card_token uuid;
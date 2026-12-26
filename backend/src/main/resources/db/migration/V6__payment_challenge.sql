-- A 3D Secure challenge that waits for the shopper: one per payment, saved with REQUIRED_ACTION.
-- The browser endpoints find it by token_hash: the SHA-256 of the random token in their URLs,
-- never the token itself, as with API keys.
CREATE TABLE payment_challenge(
    payment_order_id uuid PRIMARY KEY,
    token_hash varchar(64) NOT NULL,
    acs_url text NOT NULL,          -- the issuer's page, where the browser posts the CReq
    creq text NOT NULL,
    message_version varchar(16) NOT NULL, -- the 3D Secure version; Redsys wants it back after the challenge
    return_url text NOT NULL,
    created_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL,
    CONSTRAINT uq_payment_challenge_token_hash UNIQUE (token_hash),
    CONSTRAINT ck_payment_challenge_expiry CHECK (expires_at > created_at),
    CONSTRAINT fk_payment_challenge_payment FOREIGN KEY (payment_order_id) REFERENCES payment_order(id)
);

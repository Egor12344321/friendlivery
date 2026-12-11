ALTER TABLE payments ADD COLUMN payout_mode VARCHAR(32) NOT NULL DEFAULT 'STANDARD';

CREATE TABLE courier_payout_destinations (
    courier_id BIGINT PRIMARY KEY,
    payout_token TEXT NOT NULL CHECK (btrim(payout_token) <> ''),
    last4 VARCHAR(4) NOT NULL CHECK (last4 ~ '^[0-9]{4}$')
);

CREATE TABLE courier_payouts (
    delivery_id BIGINT PRIMARY KEY REFERENCES payments (delivery_id),
    courier_id BIGINT NOT NULL,
    amount NUMERIC(10, 2) NOT NULL,
    mode VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL,
    operation_key VARCHAR(64) NOT NULL UNIQUE,
    payout_token TEXT,
    external_id VARCHAR(255) UNIQUE,
    first_submission_at TIMESTAMPTZ,
    next_attempt_at TIMESTAMPTZ,
    attempts INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX courier_payouts_due_idx ON courier_payouts (mode, next_attempt_at, delivery_id)
    WHERE status IN ('READY', 'SUBMITTING', 'PENDING');

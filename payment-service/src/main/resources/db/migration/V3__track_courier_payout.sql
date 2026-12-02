ALTER TABLE payments
    ADD COLUMN payout_courier_id BIGINT,
    ADD COLUMN payout_completed BOOLEAN NOT NULL DEFAULT FALSE;

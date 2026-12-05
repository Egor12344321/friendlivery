ALTER TABLE payments
    ADD COLUMN external_refund_id VARCHAR(255),
    ADD COLUMN next_refund_check_at TIMESTAMPTZ,
    DROP CONSTRAINT IF EXISTS payments_status_check;

ALTER TABLE payments
    ADD CONSTRAINT payments_status_check
        CHECK (status IN ('PENDING', 'CAPTURED', 'REFUND_PENDING', 'REFUNDED', 'REFUND_FAILED', 'CANCELLED', 'FAILED'));

CREATE INDEX payments_pending_refund_idx
    ON payments (next_refund_check_at, id)
    WHERE status = 'REFUND_PENDING';

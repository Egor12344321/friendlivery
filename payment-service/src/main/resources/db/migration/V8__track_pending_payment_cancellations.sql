ALTER TABLE payments
    ADD COLUMN next_cancellation_check_at TIMESTAMPTZ,
    DROP CONSTRAINT payments_status_check;

ALTER TABLE payments
    ADD CONSTRAINT payments_status_check
        CHECK (status IN ('PENDING', 'CANCELLATION_PENDING', 'CAPTURED', 'REFUND_PENDING',
                          'REFUNDED', 'REFUND_FAILED', 'CANCELLED', 'FAILED'));

CREATE INDEX payments_pending_cancellation_idx ON payments (next_cancellation_check_at, id)
    WHERE status = 'CANCELLATION_PENDING';

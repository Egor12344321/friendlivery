ALTER TABLE payments DROP CONSTRAINT payments_status_check;

ALTER TABLE payments ADD CONSTRAINT payments_status_check
    CHECK (status IN ('PENDING', 'CANCELLATION_PENDING', 'CAPTURED_AT_PICKUP', 'CAPTURED',
                      'REFUND_PENDING', 'REFUNDED', 'REFUND_FAILED', 'CANCELLED', 'FAILED'));

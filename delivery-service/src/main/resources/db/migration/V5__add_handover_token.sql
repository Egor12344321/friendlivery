ALTER TABLE delivery_schema.deliveries
    ADD COLUMN handover_token_hash VARCHAR(64),
    ADD COLUMN handover_token_expires_at TIMESTAMP WITH TIME ZONE;

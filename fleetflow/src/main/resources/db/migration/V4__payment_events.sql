-- Only successful, applied payments belong in this table.
CREATE TABLE payment_events (

    event_id TEXT PRIMARY KEY
        CHECK (TRIM(event_id) <> ''),

    order_id BIGINT NOT NULL UNIQUE
        REFERENCES orders(id),

    amount BIGINT NOT NULL
        CHECK (amount > 0),

    processed_at TIMESTAMP WITH TIME ZONE
        NOT NULL DEFAULT CURRENT_TIMESTAMP
);
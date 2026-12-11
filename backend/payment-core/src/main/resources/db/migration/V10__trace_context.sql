-- Persist the request trace context with the durable event so the outbox worker
-- can continue the trace after the original transaction and process have ended.
ALTER TABLE outbox_events ADD COLUMN traceparent VARCHAR(55)
    CHECK (traceparent IS NULL OR traceparent ~ '^00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}$');

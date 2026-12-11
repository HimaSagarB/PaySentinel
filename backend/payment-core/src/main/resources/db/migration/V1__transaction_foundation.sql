-- Phase 0: schema foundation, not an implemented payment API.
-- Monetary ceiling matches Money.MAX_PAISE. All timestamps represent UTC instants.
CREATE TABLE merchants (
    id UUID PRIMARY KEY,
    business_name VARCHAR(200) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','SUSPENDED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE orders (
    id UUID PRIMARY KEY,
    merchant_id UUID NOT NULL REFERENCES merchants(id),
    merchant_reference VARCHAR(128) NOT NULL,
    amount_paise BIGINT NOT NULL CHECK (amount_paise BETWEEN 1 AND 100000000000),
    currency CHAR(3) NOT NULL DEFAULT 'INR' CHECK (currency = 'INR'),
    description VARCHAR(500) NOT NULL DEFAULT '',
    metadata JSONB NOT NULL DEFAULT '{}',
    status VARCHAR(24) NOT NULL DEFAULT 'CREATED'
        CHECK (status IN ('CREATED','PAYMENT_PENDING','PAID','EXPIRED','CANCELLED')),
    version BIGINT NOT NULL DEFAULT 0 CHECK (version >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ NOT NULL,
    CHECK (expires_at > created_at),
    UNIQUE (merchant_id, merchant_reference),
    UNIQUE (id, merchant_id)
);
CREATE TABLE payments (
    id UUID PRIMARY KEY,
    merchant_id UUID NOT NULL REFERENCES merchants(id),
    order_id UUID NOT NULL,
    amount_paise BIGINT NOT NULL CHECK (amount_paise BETWEEN 1 AND 100000000000),
    currency CHAR(3) NOT NULL DEFAULT 'INR' CHECK (currency = 'INR'),
    method VARCHAR(8) NOT NULL CHECK (method IN ('UPI','CARD')),
    state VARCHAR(24) NOT NULL DEFAULT 'CREATED'
        CHECK (state IN ('CREATED','PROCESSING','AUTHORIZED','CAPTURE_PENDING','CAPTURED','FAILED','UNKNOWN','CANCELLED')),
    version BIGINT NOT NULL DEFAULT 0 CHECK (version >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    FOREIGN KEY (order_id, merchant_id) REFERENCES orders(id, merchant_id),
    UNIQUE (id, merchant_id)
);
-- Includes uncertain attempts: a timeout must not free an order for another debit.
CREATE UNIQUE INDEX one_chargeable_payment_per_order ON payments(order_id)
    WHERE state IN ('CREATED','PROCESSING','AUTHORIZED','CAPTURE_PENDING','UNKNOWN','CAPTURED');
CREATE INDEX merchant_payments_created ON payments(merchant_id, created_at DESC, id);
CREATE TABLE payment_attempts (
    id UUID PRIMARY KEY,
    payment_id UUID NOT NULL REFERENCES payments(id),
    provider VARCHAR(40) NOT NULL,
    operation VARCHAR(16) NOT NULL CHECK (operation IN ('AUTHORIZE','CAPTURE','QUERY')),
    provider_operation_key UUID NOT NULL UNIQUE,
    provider_reference VARCHAR(128),
    outcome VARCHAR(16) NOT NULL CHECK (outcome IN ('PENDING','SUCCEEDED','FAILED','UNKNOWN')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE payment_state_history (
    id UUID PRIMARY KEY,
    payment_id UUID NOT NULL REFERENCES payments(id),
    from_state VARCHAR(24),
    to_state VARCHAR(24) NOT NULL,
    aggregate_version BIGINT NOT NULL CHECK (aggregate_version >= 0),
    reason VARCHAR(500) NOT NULL,
    correlation_id UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (payment_id, aggregate_version)
);
CREATE TABLE idempotency_records (
    id UUID PRIMARY KEY,
    merchant_id UUID NOT NULL REFERENCES merchants(id),
    operation_scope VARCHAR(80) NOT NULL,
    idempotency_key VARCHAR(200) NOT NULL,
    request_hash CHAR(64) NOT NULL CHECK (request_hash ~ '^[0-9a-f]{64}$'),
    status VARCHAR(16) NOT NULL CHECK (status IN ('PROCESSING','COMPLETED')),
    resource_id UUID,
    response_status SMALLINT CHECK (response_status BETWEEN 100 AND 599),
    safe_response JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at TIMESTAMPTZ,
    retain_until TIMESTAMPTZ NOT NULL,
    CHECK (retain_until > created_at),
    CHECK (status <> 'COMPLETED' OR (resource_id IS NOT NULL AND response_status IS NOT NULL AND completed_at IS NOT NULL)),
    UNIQUE (merchant_id, operation_scope, idempotency_key)
);
CREATE TABLE outbox_events (
    id UUID PRIMARY KEY,
    merchant_id UUID NOT NULL REFERENCES merchants(id),
    aggregate_type VARCHAR(40) NOT NULL,
    aggregate_id UUID NOT NULL,
    aggregate_version BIGINT NOT NULL CHECK (aggregate_version >= 0),
    event_type VARCHAR(100) NOT NULL,
    schema_version INTEGER NOT NULL DEFAULT 1 CHECK (schema_version > 0),
    payload JSONB NOT NULL,
    correlation_id UUID NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','CLAIMED','PUBLISHED')),
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    lease_until TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at TIMESTAMPTZ,
    UNIQUE (aggregate_type, aggregate_id, aggregate_version, event_type)
);
CREATE INDEX outbox_due ON outbox_events(next_attempt_at, created_at) WHERE status <> 'PUBLISHED';
-- Ledger, identity, refund, settlement and provider tables are added in their owning phases.
-- The schema alone does not enforce the complete state machine or atomic capture posting yet.

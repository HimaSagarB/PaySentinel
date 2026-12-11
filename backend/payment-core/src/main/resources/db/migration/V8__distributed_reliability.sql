ALTER TABLE outbox_events DROP CONSTRAINT outbox_events_status_check;
ALTER TABLE outbox_events ADD CONSTRAINT outbox_events_status_check
 CHECK(status IN ('PENDING','CLAIMED','PUBLISHED','DEAD_LETTERED'));
ALTER TABLE outbox_events ADD COLUMN last_error VARCHAR(500);
ALTER TABLE outbox_events ADD COLUMN claimed_by UUID;
CREATE INDEX outbox_unfinished ON outbox_events(status,next_attempt_at,lease_until,created_at)
 WHERE status IN ('PENDING','CLAIMED');

CREATE TABLE processed_events (
 event_id UUID PRIMARY KEY REFERENCES outbox_events(id),
 event_type VARCHAR(100) NOT NULL,
 processed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE webhook_endpoints (
 id UUID PRIMARY KEY, merchant_id UUID NOT NULL REFERENCES merchants(id),
 url VARCHAR(500) NOT NULL, subscribed_events TEXT[] NOT NULL,
 secret_ciphertext TEXT NOT NULL, secret_version INTEGER NOT NULL DEFAULT 1,
 status VARCHAR(12) NOT NULL DEFAULT 'ACTIVE' CHECK(status IN ('ACTIVE','DISABLED')),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(), updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 UNIQUE(id,merchant_id)
);
CREATE INDEX webhook_endpoint_merchant ON webhook_endpoints(merchant_id,status);

CREATE TABLE webhook_deliveries (
 id UUID PRIMARY KEY, merchant_id UUID NOT NULL, endpoint_id UUID NOT NULL,
 event_id UUID NOT NULL REFERENCES outbox_events(id),
 status VARCHAR(20) NOT NULL DEFAULT 'PENDING'
  CHECK(status IN ('PENDING','DELIVERING','DELIVERED','RETRY_SCHEDULED','DEAD_LETTERED')),
 attempts INTEGER NOT NULL DEFAULT 0 CHECK(attempts BETWEEN 0 AND 100),
 next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(), lease_until TIMESTAMPTZ,
 claimed_by UUID, last_status INTEGER, last_error VARCHAR(500),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(), delivered_at TIMESTAMPTZ,
 FOREIGN KEY(endpoint_id,merchant_id) REFERENCES webhook_endpoints(id,merchant_id),
 UNIQUE(endpoint_id,event_id)
);
CREATE INDEX webhook_delivery_due ON webhook_deliveries(status,next_attempt_at,lease_until)
 WHERE status IN ('PENDING','DELIVERING','RETRY_SCHEDULED');
CREATE INDEX webhook_delivery_merchant ON webhook_deliveries(merchant_id,created_at DESC,id);
CREATE TABLE webhook_delivery_attempts (
 id UUID PRIMARY KEY, delivery_id UUID NOT NULL REFERENCES webhook_deliveries(id),
 attempt_number INTEGER NOT NULL, http_status INTEGER, error VARCHAR(500),
 attempted_at TIMESTAMPTZ NOT NULL DEFAULT now(), duration_ms BIGINT NOT NULL CHECK(duration_ms>=0)
);

CREATE TABLE recovery_jobs (
 id UUID PRIMARY KEY, merchant_id UUID NOT NULL REFERENCES merchants(id),
 operation_kind VARCHAR(16) NOT NULL CHECK(operation_kind IN ('PAYMENT','REFUND','REMITTANCE','SETTLEMENT')),
 operation_id UUID NOT NULL, status VARCHAR(16) NOT NULL DEFAULT 'PENDING'
  CHECK(status IN ('PENDING','CLAIMED','RESOLVED','ESCALATED')),
 attempts INTEGER NOT NULL DEFAULT 0 CHECK(attempts BETWEEN 0 AND 100),
 next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(), lease_until TIMESTAMPTZ,
 claimed_by UUID, last_error VARCHAR(500),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(), resolved_at TIMESTAMPTZ,
 UNIQUE(operation_kind,operation_id)
);
CREATE INDEX recovery_due ON recovery_jobs(status,next_attempt_at,lease_until)
 WHERE status IN ('PENDING','CLAIMED');
CREATE TABLE recovery_attempts (
 id UUID PRIMARY KEY, job_id UUID NOT NULL REFERENCES recovery_jobs(id),
 attempt_number INTEGER NOT NULL, outcome VARCHAR(16) NOT NULL,
 detail VARCHAR(500), attempted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 UNIQUE(job_id,attempt_number)
);

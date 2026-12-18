CREATE TABLE recovery_advice (
 payment_id UUID PRIMARY KEY REFERENCES payments(id),
 model TEXT NOT NULL, health FLOAT8 NOT NULL, attempts INT NOT NULL,
 retry FLOAT8 NOT NULL, alternative FLOAT8 NOT NULL, organic FLOAT8 NOT NULL,
 recommendation TEXT NOT NULL, created_at TIMESTAMPTZ DEFAULT now()
);
CREATE TABLE intelligence_events (
 id UUID PRIMARY KEY, merchant_id UUID NOT NULL REFERENCES merchants(id),
 kind TEXT NOT NULL, occurred TIMESTAMPTZ NOT NULL, amount BIGINT NOT NULL
);
CREATE INDEX intelligence_window ON intelligence_events(merchant_id,occurred);
CREATE INDEX intelligence_outbox ON outbox_events(created_at,id)
 WHERE event_type IN ('payment.captured','refund.succeeded','settlement.completed');
CREATE TABLE intelligence_cases (
 id UUID PRIMARY KEY, merchant_id UUID NOT NULL REFERENCES merchants(id),
 opened TIMESTAMPTZ DEFAULT now(), model TEXT NOT NULL, score FLOAT8 NOT NULL,
 volume FLOAT8 NOT NULL, refunds FLOAT8 NOT NULL, payouts FLOAT8 NOT NULL,
 state TEXT NOT NULL DEFAULT 'OPEN', reviewer UUID, reason TEXT, reviewed TIMESTAMPTZ
);
CREATE UNIQUE INDEX one_open_case ON intelligence_cases(merchant_id) WHERE state='OPEN';

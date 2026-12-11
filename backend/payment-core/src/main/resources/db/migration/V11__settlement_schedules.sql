CREATE TABLE settlement_schedules (
 merchant_id UUID PRIMARY KEY REFERENCES merchants(id),
 cadence VARCHAR(8) NOT NULL CHECK (cadence IN ('MANUAL','DAILY','WEEKLY')),
 next_run_at TIMESTAMPTZ,
 minimum_paise BIGINT NOT NULL CHECK (minimum_paise BETWEEN 1 AND 100000000000),
 updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 CHECK ((cadence='MANUAL' AND next_run_at IS NULL) OR
        (cadence<>'MANUAL' AND next_run_at IS NOT NULL))
);
CREATE INDEX settlement_schedules_due ON settlement_schedules(next_run_at)
 WHERE cadence<>'MANUAL';

CREATE TABLE settlement_schedule_runs (
 merchant_id UUID NOT NULL REFERENCES merchants(id),
 due_at TIMESTAMPTZ NOT NULL,
 amount_paise BIGINT NOT NULL CHECK (amount_paise BETWEEN 1 AND 100000000000),
 status VARCHAR(12) NOT NULL CHECK (status IN ('PENDING','COMPLETED','SKIPPED')),
 settlement_id UUID REFERENCES settlements(id),
 last_error VARCHAR(300),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 PRIMARY KEY (merchant_id,due_at)
);
CREATE INDEX settlement_schedule_runs_pending ON settlement_schedule_runs(created_at)
 WHERE status='PENDING';

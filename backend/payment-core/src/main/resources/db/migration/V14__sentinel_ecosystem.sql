CREATE TABLE mandate_snapshots (
    id UUID PRIMARY KEY,
    merchant_id UUID NOT NULL REFERENCES merchants(id),
    label TEXT NOT NULL,
    category TEXT NOT NULL,
    amount_paise BIGINT NOT NULL CHECK (amount_paise > 0),
    frequency TEXT NOT NULL DEFAULT 'MONTHLY',
    next_debit DATE NOT NULL,
    status TEXT NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','PAUSED','FLAGGED')),
    unused_days INT NOT NULL DEFAULT 0 CHECK (unused_days >= 0),
    source TEXT NOT NULL DEFAULT 'SYNTHETIC',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX mandate_snapshots_merchant ON mandate_snapshots(merchant_id, next_debit);

CREATE TABLE weekly_shield_digests (
    id UUID PRIMARY KEY,
    merchant_id UUID NOT NULL REFERENCES merchants(id),
    user_id UUID NOT NULL,
    week_start DATE NOT NULL,
    stuck_refund_paise BIGINT NOT NULL DEFAULT 0,
    upcoming_mandates_paise BIGINT NOT NULL DEFAULT 0,
    saved_paise BIGINT NOT NULL DEFAULT 0,
    captured_week_paise BIGINT NOT NULL DEFAULT 0,
    anomaly_score FLOAT8 NOT NULL DEFAULT 0,
    leak_risk TEXT NOT NULL DEFAULT 'LOW',
    pillars JSONB NOT NULL,
    briefing_json JSONB,
    briefing_lang TEXT,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (merchant_id, week_start)
);

CREATE TABLE sentinel_alerts (
    id UUID PRIMARY KEY,
    merchant_id UUID NOT NULL REFERENCES merchants(id),
    ref_id UUID,
    alert_type TEXT NOT NULL,
    severity TEXT NOT NULL,
    channel TEXT NOT NULL,
    payload JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX sentinel_alerts_merchant ON sentinel_alerts(merchant_id, created_at DESC);

DO $$
BEGIN
    IF EXISTS (SELECT FROM pg_roles WHERE rolname = 'paysentinel_app') THEN
        GRANT SELECT, INSERT, UPDATE, DELETE ON mandate_snapshots, weekly_shield_digests TO paysentinel_app;
        GRANT SELECT, INSERT ON sentinel_alerts TO paysentinel_app;
    END IF;
END $$;

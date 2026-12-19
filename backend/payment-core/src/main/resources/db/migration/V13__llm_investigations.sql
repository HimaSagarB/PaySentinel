CREATE TABLE intelligence_investigations (
 id UUID PRIMARY KEY,
 case_id UUID NOT NULL REFERENCES intelligence_cases(id),
 merchant_id UUID NOT NULL REFERENCES merchants(id),
 reviewer_id UUID NOT NULL,
 result JSONB NOT NULL,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX intelligence_investigation_history ON intelligence_investigations(merchant_id,case_id,created_at DESC);

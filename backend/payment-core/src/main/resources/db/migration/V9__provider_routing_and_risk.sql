ALTER TABLE payments ADD COLUMN provider_code VARCHAR(8) NOT NULL DEFAULT 'ALPHA'
 CHECK(provider_code IN ('ALPHA','BETA','GAMMA'));
CREATE FUNCTION guard_provider_choice() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF NEW.provider_code IS DISTINCT FROM OLD.provider_code THEN
  RAISE EXCEPTION 'Payment provider choice is immutable' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER immutable_payment_provider BEFORE UPDATE ON payments
 FOR EACH ROW EXECUTE FUNCTION guard_provider_choice();
CREATE INDEX payments_by_provider ON payments(provider_code,created_at DESC);

CREATE TABLE routing_policies (
 merchant_id UUID PRIMARY KEY REFERENCES merchants(id),
 strategy VARCHAR(16) NOT NULL DEFAULT 'STATIC' CHECK(strategy IN ('STATIC','ROUND_ROBIN','HEALTH_AWARE')),
 preferred_provider VARCHAR(8) NOT NULL DEFAULT 'ALPHA' CHECK(preferred_provider IN ('ALPHA','BETA','GAMMA')),
 updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE provider_configurations (
 merchant_id UUID NOT NULL REFERENCES merchants(id), provider_code VARCHAR(8) NOT NULL
  CHECK(provider_code IN ('ALPHA','BETA','GAMMA')),
 enabled BOOLEAN NOT NULL DEFAULT true, supported_methods TEXT[] NOT NULL DEFAULT ARRAY['UPI','CARD'],
 weight INTEGER NOT NULL DEFAULT 100 CHECK(weight BETWEEN 1 AND 1000),
 cost_basis_points INTEGER NOT NULL DEFAULT 100 CHECK(cost_basis_points BETWEEN 0 AND 10000),
 priority INTEGER NOT NULL DEFAULT 100 CHECK(priority BETWEEN 1 AND 1000),
 updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 PRIMARY KEY(merchant_id,provider_code)
);
CREATE TABLE provider_routing_counters (
 merchant_id UUID PRIMARY KEY REFERENCES merchants(id), next_value BIGINT NOT NULL DEFAULT 0
);
CREATE TABLE provider_routing_decisions (
 payment_id UUID PRIMARY KEY REFERENCES payments(id),merchant_id UUID NOT NULL REFERENCES merchants(id),
 provider_code VARCHAR(8) NOT NULL CHECK(provider_code IN ('ALPHA','BETA','GAMMA')),
 strategy VARCHAR(16) NOT NULL,reason VARCHAR(500) NOT NULL,
 scores JSONB NOT NULL DEFAULT '{}',created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE provider_health_samples (
 id UUID PRIMARY KEY,provider_code VARCHAR(8) NOT NULL CHECK(provider_code IN ('ALPHA','BETA','GAMMA')),
 operation VARCHAR(16) NOT NULL CHECK(operation IN ('AUTHORIZE','CAPTURE','QUERY','HEALTH')),
 outcome VARCHAR(20) NOT NULL CHECK(outcome IN ('SUCCESS','CUSTOMER_DECLINE','INFRA_FAILURE','SLOW','HEALTHY')),
 latency_ms INTEGER NOT NULL CHECK(latency_ms>=0),created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX provider_samples_recent ON provider_health_samples(provider_code,created_at DESC);
CREATE TABLE provider_circuit_events (
 id UUID PRIMARY KEY,provider_code VARCHAR(8) NOT NULL,from_state VARCHAR(16) NOT NULL,
 to_state VARCHAR(16) NOT NULL,reason VARCHAR(500) NOT NULL,created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE risk_policies (
 merchant_id UUID PRIMARY KEY REFERENCES merchants(id),
 enabled BOOLEAN NOT NULL DEFAULT true,
 high_amount_paise BIGINT NOT NULL DEFAULT 100000000 CHECK(high_amount_paise BETWEEN 1 AND 100000000000),
 review_score INTEGER NOT NULL DEFAULT 50 CHECK(review_score BETWEEN 1 AND 100),
 block_score INTEGER NOT NULL DEFAULT 100 CHECK(block_score BETWEEN 1 AND 200),
 merchant_limit INTEGER NOT NULL DEFAULT 500 CHECK(merchant_limit BETWEEN 1 AND 10000),
 instrument_limit INTEGER NOT NULL DEFAULT 300 CHECK(instrument_limit BETWEEN 1 AND 10000),
 ip_limit INTEGER NOT NULL DEFAULT 500 CHECK(ip_limit BETWEEN 1 AND 10000),
 customer_limit INTEGER NOT NULL DEFAULT 300 CHECK(customer_limit BETWEEN 1 AND 10000),
 window_seconds INTEGER NOT NULL DEFAULT 60 CHECK(window_seconds BETWEEN 1 AND 3600),
 updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE risk_decisions (
 id UUID PRIMARY KEY,merchant_id UUID NOT NULL REFERENCES merchants(id),order_id UUID NOT NULL REFERENCES orders(id),
 request_key VARCHAR(200) NOT NULL,decision VARCHAR(8) NOT NULL CHECK(decision IN ('ALLOW','REVIEW','BLOCK')),
 score INTEGER NOT NULL CHECK(score>=0),reasons JSONB NOT NULL DEFAULT '[]',
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 UNIQUE(merchant_id,order_id,request_key)
);
CREATE TABLE risk_reviews (
 id UUID PRIMARY KEY,merchant_id UUID NOT NULL REFERENCES merchants(id),order_id UUID NOT NULL REFERENCES orders(id),
 risk_decision_id UUID NOT NULL UNIQUE REFERENCES risk_decisions(id),
 status VARCHAR(10) NOT NULL DEFAULT 'PENDING' CHECK(status IN ('PENDING','APPROVED','DENIED')),
 resolved_by UUID REFERENCES users(id),reason VARCHAR(1000),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),resolved_at TIMESTAMPTZ,
 UNIQUE(merchant_id,order_id)
);
CREATE TABLE risk_review_history (
 id UUID PRIMARY KEY,review_id UUID NOT NULL REFERENCES risk_reviews(id),actor_id UUID REFERENCES users(id),
 action VARCHAR(16) NOT NULL,reason VARCHAR(1000),created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

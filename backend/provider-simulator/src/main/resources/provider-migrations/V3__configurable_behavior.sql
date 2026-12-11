CREATE TABLE provider_behavior (
 singleton BOOLEAN PRIMARY KEY DEFAULT true CHECK(singleton),
 unavailable BOOLEAN NOT NULL DEFAULT false,
 latency_ms INTEGER NOT NULL DEFAULT 0 CHECK(latency_ms BETWEEN 0 AND 10000),
 decline_percent INTEGER NOT NULL DEFAULT 0 CHECK(decline_percent BETWEEN 0 AND 100),
 lost_response_percent INTEGER NOT NULL DEFAULT 0 CHECK(lost_response_percent BETWEEN 0 AND 100),
 report_amount_offset_paise BIGINT NOT NULL DEFAULT 0 CHECK(report_amount_offset_paise BETWEEN -1000000 AND 1000000),
 seed BIGINT NOT NULL DEFAULT 1,updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
INSERT INTO provider_behavior(singleton) VALUES(true);

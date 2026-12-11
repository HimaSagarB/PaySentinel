CREATE TABLE provider_transactions (
 id UUID PRIMARY KEY, payment_reference UUID NOT NULL UNIQUE,
 authorization_key UUID NOT NULL UNIQUE, capture_key UUID UNIQUE,
 amount_paise BIGINT NOT NULL CHECK(amount_paise BETWEEN 1 AND 100000000000),
 currency CHAR(3) NOT NULL CHECK(currency='INR'), method VARCHAR(8) NOT NULL CHECK(method IN ('UPI','CARD')),
 instrument VARCHAR(40) NOT NULL, state VARCHAR(16) NOT NULL CHECK(state IN ('AUTHORIZED','CAPTURED','DECLINED')),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(), captured_at TIMESTAMPTZ
);
CREATE TABLE customer_debits (
 id UUID PRIMARY KEY, transaction_id UUID NOT NULL UNIQUE REFERENCES provider_transactions(id),
 payment_reference UUID NOT NULL UNIQUE, amount_paise BIGINT NOT NULL CHECK(amount_paise BETWEEN 1 AND 100000000000),
 currency CHAR(3) NOT NULL CHECK(currency='INR'), created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

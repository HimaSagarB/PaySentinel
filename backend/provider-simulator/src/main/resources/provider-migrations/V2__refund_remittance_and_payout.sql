CREATE TABLE provider_refunds (
 id UUID PRIMARY KEY, refund_reference UUID NOT NULL UNIQUE,
 payment_reference UUID NOT NULL REFERENCES provider_transactions(payment_reference),
 operation_key UUID NOT NULL UNIQUE, amount_paise BIGINT NOT NULL CHECK(amount_paise BETWEEN 1 AND 100000000000),
 currency CHAR(3) NOT NULL DEFAULT 'INR' CHECK(currency='INR'),
 scenario VARCHAR(16) NOT NULL CHECK(scenario IN ('success','decline','lost_response')),
 state VARCHAR(16) NOT NULL CHECK(state IN ('SUCCEEDED','DECLINED')),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE customer_credits (
 id UUID PRIMARY KEY, refund_id UUID NOT NULL UNIQUE REFERENCES provider_refunds(id),
 refund_reference UUID NOT NULL UNIQUE, payment_reference UUID NOT NULL,
 amount_paise BIGINT NOT NULL CHECK(amount_paise BETWEEN 1 AND 100000000000),
 currency CHAR(3) NOT NULL DEFAULT 'INR' CHECK(currency='INR'), created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE provider_remittances (
 id UUID PRIMARY KEY, payment_reference UUID NOT NULL UNIQUE REFERENCES provider_transactions(payment_reference),
 operation_key UUID NOT NULL UNIQUE, amount_paise BIGINT NOT NULL CHECK(amount_paise BETWEEN 0 AND 100000000000),
 currency CHAR(3) NOT NULL DEFAULT 'INR' CHECK(currency='INR'), state VARCHAR(16) NOT NULL DEFAULT 'COMPLETED' CHECK(state='COMPLETED'),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE provider_payouts (
 id UUID PRIMARY KEY, settlement_reference UUID NOT NULL UNIQUE, operation_key UUID NOT NULL UNIQUE,
 merchant_reference UUID NOT NULL, amount_paise BIGINT NOT NULL CHECK(amount_paise BETWEEN 1 AND 100000000000),
 currency CHAR(3) NOT NULL DEFAULT 'INR' CHECK(currency='INR'),
 scenario VARCHAR(16) NOT NULL CHECK(scenario IN ('success','decline','lost_response')),
 state VARCHAR(16) NOT NULL CHECK(state IN ('COMPLETED','DECLINED')),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE merchant_credits (
 id UUID PRIMARY KEY, payout_id UUID NOT NULL UNIQUE REFERENCES provider_payouts(id),
 settlement_reference UUID NOT NULL UNIQUE, merchant_reference UUID NOT NULL,
 amount_paise BIGINT NOT NULL CHECK(amount_paise BETWEEN 1 AND 100000000000),
 currency CHAR(3) NOT NULL DEFAULT 'INR' CHECK(currency='INR'), created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

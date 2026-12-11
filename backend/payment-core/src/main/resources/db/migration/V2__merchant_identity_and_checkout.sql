CREATE TABLE users (
 id UUID PRIMARY KEY, email VARCHAR(254) NOT NULL UNIQUE CHECK(email = lower(email)),
 password_hash VARCHAR(100) NOT NULL, created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE roles (name VARCHAR(32) PRIMARY KEY);
INSERT INTO roles VALUES ('MERCHANT'),('FINANCE'),('ENGINEER'),('AUDITOR');
CREATE TABLE user_roles (user_id UUID NOT NULL REFERENCES users(id), role VARCHAR(32) NOT NULL REFERENCES roles(name), PRIMARY KEY(user_id,role));
CREATE TABLE merchant_memberships (
 user_id UUID PRIMARY KEY REFERENCES users(id), merchant_id UUID NOT NULL REFERENCES merchants(id)
);
CREATE TABLE auth_sessions (
 id UUID PRIMARY KEY, user_id UUID NOT NULL REFERENCES users(id),
 access_hash CHAR(64) NOT NULL UNIQUE, refresh_hash CHAR(64) NOT NULL UNIQUE,
 access_expires_at TIMESTAMPTZ NOT NULL, refresh_expires_at TIMESTAMPTZ NOT NULL,
 revoked_at TIMESTAMPTZ, created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE auth_rate_buckets (
 bucket_key CHAR(64) NOT NULL, window_start TIMESTAMPTZ NOT NULL, attempts INTEGER NOT NULL CHECK(attempts > 0),
 PRIMARY KEY(bucket_key,window_start)
);
CREATE TABLE merchant_api_keys (
 id UUID PRIMARY KEY, merchant_id UUID NOT NULL REFERENCES merchants(id),
 name VARCHAR(80) NOT NULL, key_prefix VARCHAR(20) NOT NULL, key_hash CHAR(64) NOT NULL UNIQUE,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(), revoked_at TIMESTAMPTZ
);
CREATE INDEX merchant_keys ON merchant_api_keys(merchant_id,created_at DESC);
CREATE TABLE checkout_sessions (
 id UUID PRIMARY KEY, merchant_id UUID NOT NULL REFERENCES merchants(id), order_id UUID NOT NULL,
 token_hash CHAR(64) NOT NULL UNIQUE, created_at TIMESTAMPTZ NOT NULL DEFAULT now(), expires_at TIMESTAMPTZ NOT NULL,
 FOREIGN KEY(order_id,merchant_id) REFERENCES orders(id,merchant_id), CHECK(expires_at > created_at)
);
ALTER TABLE payments ADD COLUMN instrument VARCHAR(40);
ALTER TABLE payments ADD COLUMN provider_reference UUID;
CREATE TABLE audit_events (
 id UUID PRIMARY KEY, merchant_id UUID REFERENCES merchants(id), actor_id UUID,
 action VARCHAR(100) NOT NULL, resource_id UUID NOT NULL, correlation_id UUID NOT NULL,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX merchant_audit_created ON audit_events(merchant_id,created_at DESC);
CREATE FUNCTION reject_history_mutation() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'History is append only' USING ERRCODE = '23514'; END $$;
CREATE TRIGGER immutable_payment_history BEFORE UPDATE OR DELETE ON payment_state_history
 FOR EACH ROW EXECUTE FUNCTION reject_history_mutation();
CREATE TRIGGER immutable_audit_events BEFORE UPDATE OR DELETE ON audit_events
 FOR EACH ROW EXECUTE FUNCTION reject_history_mutation();
CREATE FUNCTION guard_payment_identity() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE expected_amount BIGINT;
BEGIN
 IF TG_OP = 'INSERT' THEN
   SELECT amount_paise INTO expected_amount FROM orders WHERE id=NEW.order_id AND merchant_id=NEW.merchant_id;
   IF expected_amount IS DISTINCT FROM NEW.amount_paise THEN
     RAISE EXCEPTION 'Payment must match order amount and ownership' USING ERRCODE='23514';
   END IF;
 ELSIF ROW(NEW.order_id,NEW.merchant_id,NEW.amount_paise,NEW.currency,NEW.method,NEW.instrument)
   IS DISTINCT FROM ROW(OLD.order_id,OLD.merchant_id,OLD.amount_paise,OLD.currency,OLD.method,OLD.instrument) THEN
   RAISE EXCEPTION 'Payment financial identity is immutable' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER payment_identity BEFORE INSERT OR UPDATE ON payments
 FOR EACH ROW EXECUTE FUNCTION guard_payment_identity();

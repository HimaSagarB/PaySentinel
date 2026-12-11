-- New financial source types use typed, state-gated SECURITY DEFINER entry points.
ALTER TABLE ledger_accounts DROP CONSTRAINT ledger_accounts_code_check;
ALTER TABLE ledger_accounts DROP CONSTRAINT ledger_accounts_category_check;
ALTER TABLE ledger_accounts DROP CONSTRAINT ledger_accounts_check;
ALTER TABLE ledger_accounts ADD CONSTRAINT ledger_accounts_code_check CHECK(code IN
 ('PROVIDER_RECEIVABLE','MERCHANT_PAYABLE','PLATFORM_FEE_REVENUE','PLATFORM_SETTLEMENT_CASH',
  'REFUND_CLEARING','MERCHANT_SETTLEMENT_CLEARING','MERCHANT_RECEIVABLE'));
ALTER TABLE ledger_accounts ADD CONSTRAINT ledger_accounts_category_check CHECK(category IN
 ('ASSET','LIABILITY','REVENUE','EXPENSE','CLEARING'));
ALTER TABLE ledger_accounts ADD CONSTRAINT ledger_accounts_check CHECK(
 (code='PROVIDER_RECEIVABLE' AND category='ASSET' AND normal_direction='DEBIT') OR
 (code='MERCHANT_PAYABLE' AND category='LIABILITY' AND normal_direction='CREDIT') OR
 (code='PLATFORM_FEE_REVENUE' AND category='REVENUE' AND normal_direction='CREDIT') OR
 (code='PLATFORM_SETTLEMENT_CASH' AND category='ASSET' AND normal_direction='DEBIT') OR
 (code='REFUND_CLEARING' AND category='CLEARING' AND normal_direction='CREDIT') OR
 (code='MERCHANT_SETTLEMENT_CLEARING' AND category='CLEARING' AND normal_direction='CREDIT') OR
 (code='MERCHANT_RECEIVABLE' AND category='ASSET' AND normal_direction='DEBIT'));
ALTER TABLE ledger_journals DROP CONSTRAINT ledger_journals_source_type_check;
ALTER TABLE ledger_journals DROP CONSTRAINT ledger_journals_source_id_merchant_id_fkey;
ALTER TABLE ledger_journals ADD CONSTRAINT ledger_journals_source_type_check CHECK(source_type IN
 ('PAYMENT_CAPTURE','REFUND_RESERVE','REFUND_SUCCEED','REFUND_RELEASE',
  'PROVIDER_REMITTANCE','SETTLEMENT_RESERVE','SETTLEMENT_COMPLETE','SETTLEMENT_RELEASE'));

CREATE TABLE refunds (
 id UUID PRIMARY KEY, merchant_id UUID NOT NULL, payment_id UUID NOT NULL,
 amount_paise BIGINT NOT NULL CHECK(amount_paise BETWEEN 1 AND 100000000000),
 currency CHAR(3) NOT NULL DEFAULT 'INR' CHECK(currency='INR'),
 scenario VARCHAR(16) NOT NULL CHECK(scenario IN ('success','decline','lost_response')),
 status VARCHAR(16) NOT NULL CHECK(status IN ('REQUESTED','RESERVED','PROCESSING','UNKNOWN','SUCCEEDED','FAILED')),
 funding_stage VARCHAR(8) NOT NULL CHECK(funding_stage IN ('PROVIDER','CASH')),
 payable_consumed_paise BIGINT NOT NULL CHECK(payable_consumed_paise>=0),
 receivable_created_paise BIGINT NOT NULL CHECK(receivable_created_paise>=0),
 provider_reference UUID, version BIGINT NOT NULL DEFAULT 0 CHECK(version>=0),
 dispatch_lease_until TIMESTAMPTZ, created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 FOREIGN KEY(payment_id,merchant_id) REFERENCES payments(id,merchant_id),
 UNIQUE(id,merchant_id),
 CHECK(payable_consumed_paise+receivable_created_paise=amount_paise)
);
CREATE INDEX refunds_by_payment ON refunds(payment_id,created_at,id);
CREATE INDEX refunds_by_merchant ON refunds(merchant_id,created_at DESC,id);
CREATE TABLE refund_reservations (
 id UUID PRIMARY KEY, refund_id UUID NOT NULL UNIQUE REFERENCES refunds(id),
 merchant_id UUID NOT NULL REFERENCES merchants(id),
 amount_paise BIGINT NOT NULL CHECK(amount_paise BETWEEN 1 AND 100000000000),
 status VARCHAR(12) NOT NULL CHECK(status IN ('ACTIVE','CONSUMED','RELEASED')),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(), updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE remittances (
 id UUID PRIMARY KEY, merchant_id UUID NOT NULL, payment_id UUID NOT NULL UNIQUE,
 amount_paise BIGINT NOT NULL CHECK(amount_paise BETWEEN 0 AND 100000000000),
 funded_paise BIGINT NOT NULL CHECK(funded_paise BETWEEN 0 AND 100000000000),
 currency CHAR(3) NOT NULL DEFAULT 'INR' CHECK(currency='INR'),
 status VARCHAR(16) NOT NULL CHECK(status IN ('PENDING','UNKNOWN','COMPLETED')),
 provider_reference UUID, version BIGINT NOT NULL DEFAULT 0,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(), updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 FOREIGN KEY(payment_id,merchant_id) REFERENCES payments(id,merchant_id),
 UNIQUE(id,merchant_id), CHECK(funded_paise<=amount_paise)
);
CREATE INDEX remittances_by_merchant ON remittances(merchant_id,created_at,id);
CREATE TABLE settlements (
 id UUID PRIMARY KEY, merchant_id UUID NOT NULL REFERENCES merchants(id),
 business_reference VARCHAR(128) NOT NULL,
 amount_paise BIGINT NOT NULL CHECK(amount_paise BETWEEN 1 AND 100000000000),
 currency CHAR(3) NOT NULL DEFAULT 'INR' CHECK(currency='INR'),
 scenario VARCHAR(16) NOT NULL CHECK(scenario IN ('success','decline','lost_response')),
 status VARCHAR(16) NOT NULL CHECK(status IN ('CREATED','RESERVED','PROCESSING','UNKNOWN','COMPLETED','FAILED')),
 provider_reference UUID, version BIGINT NOT NULL DEFAULT 0,
 dispatch_lease_until TIMESTAMPTZ,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(), updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 UNIQUE(merchant_id,business_reference), UNIQUE(id,merchant_id)
);
CREATE INDEX settlements_by_merchant ON settlements(merchant_id,created_at DESC,id);
CREATE TABLE settlement_items (
 settlement_id UUID NOT NULL REFERENCES settlements(id), remittance_id UUID NOT NULL REFERENCES remittances(id),
 amount_paise BIGINT NOT NULL CHECK(amount_paise BETWEEN 1 AND 100000000000),
 PRIMARY KEY(settlement_id,remittance_id)
);
CREATE TABLE refund_funding_allocations (
 refund_id UUID NOT NULL REFERENCES refunds(id), remittance_id UUID NOT NULL REFERENCES remittances(id),
 amount_paise BIGINT NOT NULL CHECK(amount_paise BETWEEN 1 AND 100000000000),
 PRIMARY KEY(refund_id,remittance_id)
);
CREATE TABLE financial_state_history (
 id UUID PRIMARY KEY, merchant_id UUID NOT NULL REFERENCES merchants(id),
 operation_kind VARCHAR(16) NOT NULL CHECK(operation_kind IN ('REFUND','REMITTANCE','SETTLEMENT')),
 operation_id UUID NOT NULL, from_state VARCHAR(16), to_state VARCHAR(16) NOT NULL,
 aggregate_version BIGINT NOT NULL CHECK(aggregate_version>=0),
 correlation_id UUID NOT NULL, reason VARCHAR(500) NOT NULL,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 UNIQUE(operation_kind,operation_id,aggregate_version)
);
CREATE FUNCTION financial_history_immutable() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Financial history is append only' USING ERRCODE='23514'; END $$;
CREATE TRIGGER immutable_financial_history BEFORE UPDATE OR DELETE ON financial_state_history
 FOR EACH ROW EXECUTE FUNCTION financial_history_immutable();

CREATE FUNCTION lifecycle_post_journal(merchant UUID, kind TEXT, source UUID, correlation UUID,
 codes TEXT[], directions TEXT[], amounts BIGINT[]) RETURNS UUID
 LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public AS $$
DECLARE journal UUID; existing UUID; i INT; account_code TEXT; category TEXT; normal TEXT; account UUID;
BEGIN
 IF cardinality(codes)<2 OR cardinality(codes)<>cardinality(directions) OR cardinality(codes)<>cardinality(amounts)
  THEN RAISE EXCEPTION 'Invalid journal shape' USING ERRCODE='23514'; END IF;
 SELECT id INTO existing FROM public.ledger_journals WHERE source_type=kind AND source_id=source;
 IF FOUND THEN RETURN existing; END IF;
 FOR i IN 1..cardinality(codes) LOOP
  account_code:=codes[i];
  IF amounts[i] IS NULL OR amounts[i]<=0 OR amounts[i]>100000000000 OR directions[i] NOT IN ('DEBIT','CREDIT') THEN
   RAISE EXCEPTION 'Invalid journal line' USING ERRCODE='23514'; END IF;
  IF account_code IN ('PLATFORM_SETTLEMENT_CASH','MERCHANT_RECEIVABLE','PROVIDER_RECEIVABLE') THEN category:='ASSET';normal:='DEBIT';
  ELSIF account_code='MERCHANT_PAYABLE' THEN category:='LIABILITY';normal:='CREDIT';
  ELSIF account_code IN ('REFUND_CLEARING','MERCHANT_SETTLEMENT_CLEARING') THEN category:='CLEARING';normal:='CREDIT';
  ELSE RAISE EXCEPTION 'Invalid lifecycle account' USING ERRCODE='23514'; END IF;
  INSERT INTO public.ledger_accounts(id,merchant_id,code,category,normal_direction,currency)
   VALUES(gen_random_uuid(),merchant,account_code,category,normal,'INR') ON CONFLICT(merchant_id,code,currency) DO NOTHING;
 END LOOP;
 PERFORM 1 FROM public.ledger_accounts WHERE merchant_id=merchant AND ledger_accounts.code=ANY(codes) ORDER BY id FOR UPDATE;
 journal:=gen_random_uuid();
 INSERT INTO public.ledger_journals(id,merchant_id,source_type,source_id,currency,status,correlation_id)
  VALUES(journal,merchant,kind,source,'INR','DRAFT',correlation);
 FOR i IN 1..cardinality(codes) LOOP
  SELECT id INTO STRICT account FROM public.ledger_accounts WHERE merchant_id=merchant AND ledger_accounts.code=codes[i] AND currency='INR';
  INSERT INTO public.ledger_entries(id,journal_id,merchant_id,account_id,currency,direction,amount_paise)
   VALUES(gen_random_uuid(),journal,merchant,account,'INR',directions[i],amounts[i]);
 END LOOP;
 UPDATE public.ledger_journals SET status='POSTED',posted_at=clock_timestamp() WHERE id=journal;
 RETURN journal;
END $$;

CREATE FUNCTION post_refund_reserve(refund_id UUID, correlation UUID) RETURNS UUID
 LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public AS $$
DECLARE r public.refunds%ROWTYPE; codes TEXT[]:='{}'; dirs TEXT[]:='{}'; amounts BIGINT[]:='{}';
BEGIN
 SELECT * INTO STRICT r FROM public.refunds WHERE id=refund_id FOR UPDATE;
 IF r.status NOT IN ('RESERVED','PROCESSING','UNKNOWN') OR NOT EXISTS
  (SELECT FROM public.refund_reservations rr WHERE rr.refund_id=r.id AND rr.status='ACTIVE') THEN
  RAISE EXCEPTION 'Active refund reservation required' USING ERRCODE='23514'; END IF;
 IF r.payable_consumed_paise>0 THEN codes:=array_append(codes,'MERCHANT_PAYABLE');dirs:=array_append(dirs,'DEBIT');amounts:=array_append(amounts,r.payable_consumed_paise);END IF;
 IF r.receivable_created_paise>0 THEN codes:=array_append(codes,'MERCHANT_RECEIVABLE');dirs:=array_append(dirs,'DEBIT');amounts:=array_append(amounts,r.receivable_created_paise);END IF;
 RETURN public.lifecycle_post_journal(r.merchant_id,'REFUND_RESERVE',r.id,correlation,
  array_append(codes,'REFUND_CLEARING'),array_append(dirs,'CREDIT'),array_append(amounts,r.amount_paise));
END $$;
CREATE FUNCTION post_refund_succeed(refund_id UUID, correlation UUID) RETURNS UUID
 LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public AS $$
DECLARE r public.refunds%ROWTYPE;
BEGIN
 SELECT * INTO STRICT r FROM public.refunds WHERE id=refund_id FOR UPDATE;
 IF r.status<>'SUCCEEDED' OR NOT EXISTS(SELECT FROM public.refund_reservations rr WHERE rr.refund_id=r.id AND rr.status='CONSUMED') THEN
  RAISE EXCEPTION 'Confirmed refund required' USING ERRCODE='23514'; END IF;
 RETURN public.lifecycle_post_journal(r.merchant_id,'REFUND_SUCCEED',r.id,correlation,
  ARRAY['REFUND_CLEARING',CASE WHEN r.funding_stage='CASH' THEN 'PLATFORM_SETTLEMENT_CASH' ELSE 'PROVIDER_RECEIVABLE' END],
  ARRAY['DEBIT','CREDIT'],ARRAY[r.amount_paise,r.amount_paise]);
END $$;
CREATE FUNCTION post_refund_release(refund_id UUID, correlation UUID) RETURNS UUID
 LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public AS $$
DECLARE r public.refunds%ROWTYPE; codes TEXT[]:=ARRAY['REFUND_CLEARING'];dirs TEXT[]:=ARRAY['DEBIT'];amounts BIGINT[];
BEGIN
 SELECT * INTO STRICT r FROM public.refunds WHERE id=refund_id FOR UPDATE;
 IF r.status<>'FAILED' OR NOT EXISTS(SELECT FROM public.refund_reservations rr WHERE rr.refund_id=r.id AND rr.status='RELEASED') THEN
  RAISE EXCEPTION 'Definitively failed refund required' USING ERRCODE='23514'; END IF;
 amounts:=ARRAY[r.amount_paise];
 IF r.payable_consumed_paise>0 THEN codes:=array_append(codes,'MERCHANT_PAYABLE');dirs:=array_append(dirs,'CREDIT');amounts:=array_append(amounts,r.payable_consumed_paise);END IF;
 IF r.receivable_created_paise>0 THEN codes:=array_append(codes,'MERCHANT_RECEIVABLE');dirs:=array_append(dirs,'CREDIT');amounts:=array_append(amounts,r.receivable_created_paise);END IF;
 RETURN public.lifecycle_post_journal(r.merchant_id,'REFUND_RELEASE',r.id,correlation,codes,dirs,amounts);
END $$;
CREATE FUNCTION post_provider_remittance(remittance_id UUID,correlation UUID) RETURNS UUID
 LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public AS $$
DECLARE r public.remittances%ROWTYPE;
BEGIN
 SELECT * INTO STRICT r FROM public.remittances WHERE id=remittance_id FOR UPDATE;
 IF r.status<>'COMPLETED' OR r.provider_reference IS NULL OR r.amount_paise<=0 THEN
  RAISE EXCEPTION 'Positive confirmed remittance required' USING ERRCODE='23514'; END IF;
 RETURN public.lifecycle_post_journal(r.merchant_id,'PROVIDER_REMITTANCE',r.id,correlation,
  ARRAY['PLATFORM_SETTLEMENT_CASH','PROVIDER_RECEIVABLE'],ARRAY['DEBIT','CREDIT'],
  ARRAY[r.amount_paise,r.amount_paise]);
END $$;
CREATE FUNCTION post_settlement_reserve(settlement_id UUID,correlation UUID) RETURNS UUID
 LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public AS $$
DECLARE s public.settlements%ROWTYPE;
BEGIN
 SELECT * INTO STRICT s FROM public.settlements WHERE id=settlement_id FOR UPDATE;
 IF s.status NOT IN ('RESERVED','PROCESSING','UNKNOWN') OR
  (SELECT coalesce(sum(amount_paise),0) FROM public.settlement_items WHERE settlement_items.settlement_id=s.id)<>s.amount_paise THEN
  RAISE EXCEPTION 'Fully allocated settlement reservation required' USING ERRCODE='23514'; END IF;
 RETURN public.lifecycle_post_journal(s.merchant_id,'SETTLEMENT_RESERVE',s.id,correlation,
  ARRAY['MERCHANT_PAYABLE','MERCHANT_SETTLEMENT_CLEARING'],ARRAY['DEBIT','CREDIT'],
  ARRAY[s.amount_paise,s.amount_paise]);
END $$;
CREATE FUNCTION post_settlement_complete(settlement_id UUID,correlation UUID) RETURNS UUID
 LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public AS $$
DECLARE s public.settlements%ROWTYPE;
BEGIN
 SELECT * INTO STRICT s FROM public.settlements WHERE id=settlement_id FOR UPDATE;
 IF s.status<>'COMPLETED' OR s.provider_reference IS NULL THEN RAISE EXCEPTION 'Confirmed payout required' USING ERRCODE='23514'; END IF;
 RETURN public.lifecycle_post_journal(s.merchant_id,'SETTLEMENT_COMPLETE',s.id,correlation,
  ARRAY['MERCHANT_SETTLEMENT_CLEARING','PLATFORM_SETTLEMENT_CASH'],ARRAY['DEBIT','CREDIT'],
  ARRAY[s.amount_paise,s.amount_paise]);
END $$;
CREATE FUNCTION post_settlement_release(settlement_id UUID,correlation UUID) RETURNS UUID
 LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public AS $$
DECLARE s public.settlements%ROWTYPE;
BEGIN
 SELECT * INTO STRICT s FROM public.settlements WHERE id=settlement_id FOR UPDATE;
 IF s.status<>'FAILED' THEN RAISE EXCEPTION 'Definitive payout failure required' USING ERRCODE='23514'; END IF;
 RETURN public.lifecycle_post_journal(s.merchant_id,'SETTLEMENT_RELEASE',s.id,correlation,
  ARRAY['MERCHANT_SETTLEMENT_CLEARING','MERCHANT_PAYABLE'],ARRAY['DEBIT','CREDIT'],
  ARRAY[s.amount_paise,s.amount_paise]);
END $$;

REVOKE ALL ON FUNCTION lifecycle_post_journal(UUID,TEXT,UUID,UUID,TEXT[],TEXT[],BIGINT[]) FROM PUBLIC;
REVOKE ALL ON FUNCTION post_refund_reserve(UUID,UUID),post_refund_succeed(UUID,UUID),post_refund_release(UUID,UUID),
 post_provider_remittance(UUID,UUID),post_settlement_reserve(UUID,UUID),post_settlement_complete(UUID,UUID),
 post_settlement_release(UUID,UUID) FROM PUBLIC;
DO $$ BEGIN IF EXISTS(SELECT FROM pg_roles WHERE rolname='paysentinel_app') THEN
 GRANT EXECUTE ON FUNCTION post_refund_reserve(UUID,UUID),post_refund_succeed(UUID,UUID),post_refund_release(UUID,UUID),
  post_provider_remittance(UUID,UUID),post_settlement_reserve(UUID,UUID),post_settlement_complete(UUID,UUID),
  post_settlement_release(UUID,UUID) TO paysentinel_app;
 REVOKE INSERT,UPDATE,DELETE,TRUNCATE ON public.ledger_accounts,public.ledger_journals,public.ledger_entries,public.balance_projections FROM paysentinel_app;
END IF; END $$;

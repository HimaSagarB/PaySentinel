-- Existing Phase 0/1 payments stay explicitly outside the new accounting book.
ALTER TABLE payments ADD COLUMN accounting_version SMALLINT NOT NULL DEFAULT 0;
ALTER TABLE payments ALTER COLUMN accounting_version SET DEFAULT 1;
ALTER TABLE payments ADD COLUMN fee_basis_points INTEGER;
ALTER TABLE payments ADD COLUMN fee_paise BIGINT;
ALTER TABLE payments ADD COLUMN dispatch_lease_until TIMESTAMPTZ;
ALTER TABLE payments ADD CONSTRAINT capture_fee_snapshot CHECK (
 (accounting_version=0 AND fee_basis_points IS NULL AND fee_paise IS NULL) OR
 (accounting_version=1 AND fee_basis_points IS NOT NULL AND fee_basis_points BETWEEN 0 AND 10000
  AND fee_paise IS NOT NULL AND fee_paise=trunc(amount_paise::numeric*fee_basis_points/10000)
  AND fee_paise BETWEEN 0 AND amount_paise));
CREATE TABLE ledger_accounts (
 id UUID PRIMARY KEY, merchant_id UUID NOT NULL REFERENCES merchants(id),
 code VARCHAR(50) NOT NULL CHECK(code IN ('PROVIDER_RECEIVABLE','MERCHANT_PAYABLE','PLATFORM_FEE_REVENUE')),
 category VARCHAR(16) NOT NULL CHECK(category IN ('ASSET','LIABILITY','REVENUE')),
 normal_direction VARCHAR(6) NOT NULL CHECK(normal_direction IN ('DEBIT','CREDIT')),
 currency CHAR(3) NOT NULL CHECK(currency='INR'), created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 UNIQUE(merchant_id,code,currency), UNIQUE(id,merchant_id,currency),
 CHECK((code='PROVIDER_RECEIVABLE' AND category='ASSET' AND normal_direction='DEBIT') OR
       (code='MERCHANT_PAYABLE' AND category='LIABILITY' AND normal_direction='CREDIT') OR
       (code='PLATFORM_FEE_REVENUE' AND category='REVENUE' AND normal_direction='CREDIT'))
);
CREATE TABLE ledger_journals (
 id UUID PRIMARY KEY, merchant_id UUID NOT NULL REFERENCES merchants(id),
 source_type VARCHAR(40) NOT NULL CHECK(source_type='PAYMENT_CAPTURE'), source_id UUID NOT NULL,
 currency CHAR(3) NOT NULL CHECK(currency='INR'), status VARCHAR(8) NOT NULL CHECK(status IN ('DRAFT','POSTED')),
 correlation_id UUID NOT NULL, created_at TIMESTAMPTZ NOT NULL DEFAULT now(), posted_at TIMESTAMPTZ,
 FOREIGN KEY(source_id,merchant_id) REFERENCES payments(id,merchant_id),
 UNIQUE(source_type,source_id), UNIQUE(id,merchant_id,currency),
 CHECK((status='DRAFT' AND posted_at IS NULL) OR (status='POSTED' AND posted_at IS NOT NULL))
);
CREATE INDEX merchant_journals_created ON ledger_journals(merchant_id,created_at DESC,id);
CREATE TABLE ledger_entries (
 id UUID PRIMARY KEY, journal_id UUID NOT NULL, merchant_id UUID NOT NULL,
 account_id UUID NOT NULL, currency CHAR(3) NOT NULL CHECK(currency='INR'),
 direction VARCHAR(6) NOT NULL CHECK(direction IN ('DEBIT','CREDIT')),
 amount_paise BIGINT NOT NULL CHECK(amount_paise BETWEEN 1 AND 100000000000),
 FOREIGN KEY(journal_id,merchant_id,currency) REFERENCES ledger_journals(id,merchant_id,currency),
 FOREIGN KEY(account_id,merchant_id,currency) REFERENCES ledger_accounts(id,merchant_id,currency),
 UNIQUE(journal_id,account_id)
);
CREATE INDEX entries_by_account ON ledger_entries(account_id,journal_id);
CREATE TABLE balance_projections (
 account_id UUID PRIMARY KEY REFERENCES ledger_accounts(id),
 debit_paise NUMERIC(30,0) NOT NULL DEFAULT 0 CHECK(debit_paise>=0),
 credit_paise NUMERIC(30,0) NOT NULL DEFAULT 0 CHECK(credit_paise>=0),
 version BIGINT NOT NULL DEFAULT 0 CHECK(version>=0)
);
CREATE FUNCTION ledger_account_immutable() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Ledger accounts are immutable' USING ERRCODE='23514'; END $$;
CREATE TRIGGER immutable_ledger_accounts BEFORE UPDATE OR DELETE ON ledger_accounts
 FOR EACH ROW EXECUTE FUNCTION ledger_account_immutable();
CREATE FUNCTION ledger_entry_guard() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP<>'INSERT' THEN RAISE EXCEPTION 'Ledger entries are append only' USING ERRCODE='23514'; END IF;
 IF TG_OP<>'DELETE' THEN
  -- Serialize entry changes with posting: no concurrent entry may race the balance check.
  PERFORM 1 FROM public.ledger_journals WHERE id=NEW.journal_id AND status='DRAFT' FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Entries require a draft journal' USING ERRCODE='23514'; END IF;
  RETURN NEW;
 END IF;
 RETURN OLD;
END $$;
CREATE TRIGGER guard_ledger_entry BEFORE INSERT OR UPDATE OR DELETE ON ledger_entries
 FOR EACH ROW EXECUTE FUNCTION ledger_entry_guard();
CREATE FUNCTION journal_post_guard() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE debits NUMERIC; credits NUMERIC; entry_count BIGINT;
BEGIN
 IF TG_OP<>'INSERT' AND OLD.status='POSTED' THEN
  RAISE EXCEPTION 'Posted journals are immutable' USING ERRCODE='23514'; END IF;
 IF TG_OP='DELETE' THEN RETURN OLD; END IF;
 IF NEW.status='POSTED' THEN
  SELECT count(*),coalesce(sum(amount_paise) FILTER(WHERE direction='DEBIT'),0),
     coalesce(sum(amount_paise) FILTER(WHERE direction='CREDIT'),0)
   INTO entry_count,debits,credits FROM public.ledger_entries WHERE journal_id=NEW.id;
  IF entry_count<2 OR debits<>credits OR debits<=0 THEN
   RAISE EXCEPTION 'A posted journal must contain balanced positive entries' USING ERRCODE='23514'; END IF;
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER guard_journal_post BEFORE INSERT OR UPDATE OR DELETE ON ledger_journals
 FOR EACH ROW EXECUTE FUNCTION journal_post_guard();
CREATE FUNCTION journal_project_balances() RETURNS TRIGGER LANGUAGE plpgsql SECURITY DEFINER
 SET search_path=pg_catalog,public AS $$
DECLARE line RECORD;
BEGIN
 IF NEW.status='POSTED' AND OLD.status='DRAFT' THEN
  FOR line IN SELECT account_id,
    coalesce(sum(amount_paise) FILTER(WHERE direction='DEBIT'),0) debit,
    coalesce(sum(amount_paise) FILTER(WHERE direction='CREDIT'),0) credit
    FROM public.ledger_entries WHERE journal_id=NEW.id GROUP BY account_id ORDER BY account_id
  LOOP
   INSERT INTO public.balance_projections(account_id,debit_paise,credit_paise,version)
    VALUES(line.account_id,line.debit,line.credit,1)
    ON CONFLICT(account_id) DO UPDATE SET debit_paise=public.balance_projections.debit_paise+EXCLUDED.debit_paise,
      credit_paise=public.balance_projections.credit_paise+EXCLUDED.credit_paise,version=public.balance_projections.version+1;
  END LOOP;
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER project_journal AFTER UPDATE ON ledger_journals FOR EACH ROW EXECUTE FUNCTION journal_project_balances();
CREATE FUNCTION journal_commit_guard() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF EXISTS(SELECT FROM public.ledger_journals WHERE id=NEW.id AND status<>'POSTED') THEN
  RAISE EXCEPTION 'Draft journals cannot survive commit' USING ERRCODE='23514'; END IF;
 RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER journal_posted_at_commit AFTER INSERT OR UPDATE ON ledger_journals
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION journal_commit_guard();
CREATE FUNCTION post_payment_capture(payment_id UUID, correlation UUID) RETURNS UUID LANGUAGE plpgsql
 SECURITY DEFINER SET search_path=pg_catalog,public AS $$
DECLARE p public.payments%ROWTYPE; existing_id UUID; journal UUID; account UUID; row RECORD;
BEGIN
 -- Same lock ordering as the application: order, payment, sorted accounts.
 PERFORM 1 FROM public.orders WHERE id=(SELECT order_id FROM public.payments WHERE id=payment_id) FOR UPDATE;
 SELECT * INTO STRICT p FROM public.payments WHERE id=payment_id FOR UPDATE;
 IF p.accounting_version<>1 OR p.state<>'CAPTURED' OR p.provider_reference IS NULL THEN
  RAISE EXCEPTION 'A confirmed current-book capture is required' USING ERRCODE='23514'; END IF;
 SELECT id INTO existing_id FROM public.ledger_journals WHERE source_type='PAYMENT_CAPTURE' AND source_id=payment_id;
 IF FOUND THEN RETURN existing_id; END IF;
 INSERT INTO public.ledger_accounts(id,merchant_id,code,category,normal_direction,currency)
  VALUES(gen_random_uuid(),p.merchant_id,'PROVIDER_RECEIVABLE','ASSET','DEBIT','INR'),
        (gen_random_uuid(),p.merchant_id,'MERCHANT_PAYABLE','LIABILITY','CREDIT','INR'),
        (gen_random_uuid(),p.merchant_id,'PLATFORM_FEE_REVENUE','REVENUE','CREDIT','INR')
  ON CONFLICT(merchant_id,code,currency) DO NOTHING;
 PERFORM 1 FROM public.ledger_accounts WHERE merchant_id=p.merchant_id ORDER BY id FOR UPDATE;
 journal:=gen_random_uuid();
 INSERT INTO public.ledger_journals(id,merchant_id,source_type,source_id,currency,status,correlation_id)
  VALUES(journal,p.merchant_id,'PAYMENT_CAPTURE',p.id,'INR','DRAFT',correlation);
 FOR row IN SELECT id,code FROM public.ledger_accounts WHERE merchant_id=p.merchant_id ORDER BY id LOOP
  IF row.code='PROVIDER_RECEIVABLE' THEN
   INSERT INTO public.ledger_entries VALUES(gen_random_uuid(),journal,p.merchant_id,row.id,'INR','DEBIT',p.amount_paise);
  ELSIF row.code='MERCHANT_PAYABLE' AND p.amount_paise-p.fee_paise>0 THEN
   INSERT INTO public.ledger_entries VALUES(gen_random_uuid(),journal,p.merchant_id,row.id,'INR','CREDIT',p.amount_paise-p.fee_paise);
  ELSIF row.code='PLATFORM_FEE_REVENUE' AND p.fee_paise>0 THEN
   INSERT INTO public.ledger_entries VALUES(gen_random_uuid(),journal,p.merchant_id,row.id,'INR','CREDIT',p.fee_paise);
  END IF;
 END LOOP;
 UPDATE public.ledger_journals SET status='POSTED',posted_at=clock_timestamp() WHERE id=journal;
 INSERT INTO public.outbox_events(id,merchant_id,aggregate_type,aggregate_id,aggregate_version,event_type,schema_version,payload,correlation_id)
  VALUES(gen_random_uuid(),p.merchant_id,'payment',p.id,p.version,'payment.captured',1,
   jsonb_build_object('paymentId',p.id,'orderId',p.order_id,'merchantId',p.merchant_id,'amountPaise',p.amount_paise,
    'currency',p.currency,'feePaise',p.fee_paise,'journalId',journal,'providerReference',p.provider_reference),correlation);
 RETURN journal;
END $$;
REVOKE ALL ON FUNCTION post_payment_capture(UUID,UUID),journal_project_balances() FROM PUBLIC;
REVOKE INSERT,UPDATE,DELETE,TRUNCATE ON ledger_accounts,ledger_journals,ledger_entries,balance_projections FROM PUBLIC;
DO $$ BEGIN
 IF EXISTS(SELECT FROM pg_roles WHERE rolname='paysentinel_app') THEN
  REVOKE INSERT,UPDATE,DELETE,TRUNCATE ON ledger_accounts,ledger_journals,ledger_entries,balance_projections FROM paysentinel_app;
  GRANT SELECT ON ledger_accounts,ledger_journals,ledger_entries,balance_projections TO paysentinel_app;
  GRANT EXECUTE ON FUNCTION post_payment_capture(UUID,UUID) TO paysentinel_app;
 END IF;
END $$;

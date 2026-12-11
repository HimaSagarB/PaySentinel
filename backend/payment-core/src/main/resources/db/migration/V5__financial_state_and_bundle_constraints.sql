CREATE FUNCTION payment_transition_allowed(previous TEXT, target TEXT) RETURNS BOOLEAN
 LANGUAGE sql IMMUTABLE AS $$ SELECT CASE previous
 WHEN 'CREATED' THEN target IN ('PROCESSING','CANCELLED')
 WHEN 'PROCESSING' THEN target IN ('AUTHORIZED','FAILED','UNKNOWN')
 WHEN 'AUTHORIZED' THEN target='CAPTURE_PENDING'
 WHEN 'CAPTURE_PENDING' THEN target IN ('CAPTURED','FAILED','UNKNOWN')
 WHEN 'UNKNOWN' THEN target IN ('AUTHORIZED','CAPTURED','FAILED') ELSE false END $$;
CREATE FUNCTION payment_financial_guard() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Payment history cannot be deleted' USING ERRCODE='23514'; END IF;
 IF TG_OP='INSERT' THEN
  IF NEW.accounting_version<>1 OR NEW.state<>'CREATED' OR NEW.version<>0 THEN
   RAISE EXCEPTION 'New payments must start in the current book at CREATED version zero' USING ERRCODE='23514'; END IF;
 ELSE
  IF ROW(NEW.accounting_version,NEW.fee_basis_points,NEW.fee_paise) IS DISTINCT FROM ROW(OLD.accounting_version,OLD.fee_basis_points,OLD.fee_paise)
    OR (OLD.provider_reference IS NOT NULL AND NEW.provider_reference IS DISTINCT FROM OLD.provider_reference) THEN
   RAISE EXCEPTION 'Accounting snapshots and known provider references are immutable' USING ERRCODE='23514'; END IF;
  IF NEW.state<>OLD.state THEN
   IF NOT public.payment_transition_allowed(OLD.state,NEW.state) OR NEW.version<>OLD.version+1 THEN
    RAISE EXCEPTION 'Invalid or stale payment state transition' USING ERRCODE='23514'; END IF;
  ELSIF NEW.version<>OLD.version THEN RAISE EXCEPTION 'State version may only advance with a transition' USING ERRCODE='23514'; END IF;
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER financial_payment_guard BEFORE INSERT OR UPDATE OR DELETE ON payments
 FOR EACH ROW EXECUTE FUNCTION payment_financial_guard();
CREATE FUNCTION payment_history_guard() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE previous TEXT;
BEGIN
 IF NEW.aggregate_version=0 THEN
  IF NEW.from_state IS NOT NULL OR NEW.to_state<>'CREATED' THEN
   RAISE EXCEPTION 'Invalid initial payment history' USING ERRCODE='23514'; END IF;
 ELSE
  SELECT to_state INTO previous FROM public.payment_state_history WHERE payment_id=NEW.payment_id AND aggregate_version=NEW.aggregate_version-1;
  IF previous IS NULL OR previous IS DISTINCT FROM NEW.from_state OR NOT public.payment_transition_allowed(previous,NEW.to_state) THEN
   RAISE EXCEPTION 'Invalid or discontinuous state history' USING ERRCODE='23514'; END IF;
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER validate_state_history BEFORE INSERT ON payment_state_history FOR EACH ROW EXECUTE FUNCTION payment_history_guard();
CREATE FUNCTION verify_payment_bundle(payment_id UUID) RETURNS VOID LANGUAGE plpgsql AS $$
DECLARE p public.payments%ROWTYPE; journal UUID; history_count BIGINT; latest_state TEXT; latest_version BIGINT;
        gross NUMERIC; net NUMERIC; fee NUMERIC; line_count BIGINT; event_count BIGINT;
BEGIN
 SELECT * INTO p FROM public.payments WHERE id=payment_id;
 IF NOT FOUND OR p.accounting_version=0 THEN RETURN; END IF;
 SELECT count(*),max(aggregate_version) INTO history_count,latest_version FROM public.payment_state_history WHERE payment_state_history.payment_id=p.id;
 SELECT to_state INTO latest_state FROM public.payment_state_history WHERE payment_state_history.payment_id=p.id AND aggregate_version=p.version;
 IF history_count<>p.version+1 OR latest_version IS DISTINCT FROM p.version OR latest_state IS DISTINCT FROM p.state THEN
  RAISE EXCEPTION 'Payment and contiguous history must commit together' USING ERRCODE='23514'; END IF;
 SELECT id INTO journal FROM public.ledger_journals WHERE source_type='PAYMENT_CAPTURE' AND source_id=p.id AND merchant_id=p.merchant_id AND status='POSTED';
 IF p.state<>'CAPTURED' THEN
  IF journal IS NOT NULL THEN RAISE EXCEPTION 'Uncaptured payment cannot have a capture journal' USING ERRCODE='23514'; END IF;
  RETURN;
 END IF;
 IF journal IS NULL OR p.provider_reference IS NULL OR NOT EXISTS(SELECT FROM public.orders WHERE id=p.order_id AND merchant_id=p.merchant_id AND status='PAID') THEN
  RAISE EXCEPTION 'Capture requires provider reference, journal and paid order' USING ERRCODE='23514'; END IF;
 SELECT count(*),
  coalesce(sum(e.amount_paise) FILTER(WHERE a.code='PROVIDER_RECEIVABLE' AND e.direction='DEBIT'),0),
  coalesce(sum(e.amount_paise) FILTER(WHERE a.code='MERCHANT_PAYABLE' AND e.direction='CREDIT'),0),
  coalesce(sum(e.amount_paise) FILTER(WHERE a.code='PLATFORM_FEE_REVENUE' AND e.direction='CREDIT'),0)
 INTO line_count,gross,net,fee FROM public.ledger_entries e JOIN public.ledger_accounts a ON a.id=e.account_id WHERE e.journal_id=journal;
 IF gross<>p.amount_paise OR net<>p.amount_paise-p.fee_paise OR fee<>p.fee_paise
   OR line_count<>(1+CASE WHEN p.amount_paise>p.fee_paise THEN 1 ELSE 0 END+CASE WHEN p.fee_paise>0 THEN 1 ELSE 0 END) THEN
  RAISE EXCEPTION 'Capture allocations must match the immutable fee snapshot' USING ERRCODE='23514'; END IF;
 SELECT count(*) INTO event_count FROM public.outbox_events WHERE aggregate_type='payment' AND aggregate_id=p.id
  AND aggregate_version=p.version AND merchant_id=p.merchant_id AND event_type='payment.captured'
  AND payload->>'journalId'=journal::text AND payload->>'paymentId'=p.id::text
  AND payload->>'amountPaise'=p.amount_paise::text AND payload->>'feePaise'=p.fee_paise::text;
 IF event_count<>1 THEN RAISE EXCEPTION 'Capture and matching durable outbox event must commit together' USING ERRCODE='23514'; END IF;
END $$;
CREATE FUNCTION payment_bundle_commit() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN PERFORM public.verify_payment_bundle(NEW.id); RETURN NULL; END $$;
CREATE CONSTRAINT TRIGGER payment_bundle_at_commit AFTER INSERT OR UPDATE ON payments
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION payment_bundle_commit();
CREATE FUNCTION history_bundle_commit() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN PERFORM public.verify_payment_bundle(NEW.payment_id); RETURN NULL; END $$;
CREATE CONSTRAINT TRIGGER history_bundle_at_commit AFTER INSERT ON payment_state_history
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION history_bundle_commit();
CREATE FUNCTION journal_bundle_commit() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN PERFORM public.verify_payment_bundle(NEW.source_id); RETURN NULL; END $$;
CREATE CONSTRAINT TRIGGER journal_bundle_at_commit AFTER INSERT OR UPDATE ON ledger_journals
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION journal_bundle_commit();
CREATE FUNCTION captured_event_guard() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP<>'INSERT' AND OLD.event_type='payment.captured' THEN
  IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Capture event cannot be deleted' USING ERRCODE='23514'; END IF;
  IF ROW(NEW.id,NEW.merchant_id,NEW.aggregate_type,NEW.aggregate_id,NEW.aggregate_version,NEW.event_type,NEW.schema_version,NEW.payload,NEW.correlation_id,NEW.created_at)
    IS DISTINCT FROM ROW(OLD.id,OLD.merchant_id,OLD.aggregate_type,OLD.aggregate_id,OLD.aggregate_version,OLD.event_type,OLD.schema_version,OLD.payload,OLD.correlation_id,OLD.created_at) THEN
   RAISE EXCEPTION 'Financial event identity is immutable' USING ERRCODE='23514'; END IF;
 END IF;
 IF TG_OP='INSERT' AND NEW.event_type='payment.captured' THEN
  IF NEW.aggregate_type<>'payment' OR NOT EXISTS(SELECT FROM public.payments WHERE id=NEW.aggregate_id AND merchant_id=NEW.merchant_id AND version=NEW.aggregate_version AND accounting_version=1 AND state='CAPTURED') THEN
   RAISE EXCEPTION 'Capture event must identify the current confirmed capture' USING ERRCODE='23514'; END IF;
 END IF;
 IF TG_OP='DELETE' THEN RETURN OLD; END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER immutable_financial_event BEFORE INSERT OR UPDATE OR DELETE ON outbox_events
 FOR EACH ROW EXECUTE FUNCTION captured_event_guard();

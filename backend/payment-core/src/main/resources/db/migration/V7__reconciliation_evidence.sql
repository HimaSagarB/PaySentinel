CREATE TABLE reconciliation_reports (
 id UUID PRIMARY KEY, merchant_id UUID NOT NULL REFERENCES merchants(id),
 source VARCHAR(16) NOT NULL CHECK(source IN ('PROVIDER_FETCH','CSV_IMPORT')),
 report_name VARCHAR(200) NOT NULL, sha256 CHAR(64) NOT NULL CHECK(sha256 ~ '^[0-9a-f]{64}$'),
 raw_evidence TEXT NOT NULL, imported_by UUID REFERENCES users(id),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(), UNIQUE(merchant_id,sha256), UNIQUE(id,merchant_id)
);
CREATE TABLE reconciliation_report_rows (
 id UUID PRIMARY KEY, report_id UUID NOT NULL REFERENCES reconciliation_reports(id),
 row_number INTEGER NOT NULL CHECK(row_number>0),
 provider_transaction_id VARCHAR(128) NOT NULL,
 merchant_reference VARCHAR(128), payment_reference UUID,
 transaction_type VARCHAR(16) NOT NULL CHECK(transaction_type IN ('PAYMENT','REFUND','REMITTANCE','PAYOUT')),
 amount_paise BIGINT NOT NULL CHECK(amount_paise BETWEEN 0 AND 100000000000),
 currency CHAR(3) NOT NULL CHECK(currency='INR'), transaction_status VARCHAR(24) NOT NULL,
 settlement_reference UUID, occurred_at TIMESTAMPTZ NOT NULL,
 UNIQUE(report_id,row_number)
);
CREATE INDEX report_rows_by_reference ON reconciliation_report_rows(report_id,payment_reference,transaction_type);
CREATE TABLE reconciliation_runs (
 id UUID PRIMARY KEY, merchant_id UUID NOT NULL,
 report_id UUID NOT NULL, status VARCHAR(12) NOT NULL DEFAULT 'COMPLETED' CHECK(status='COMPLETED'),
 row_count INTEGER NOT NULL CHECK(row_count>=0), discrepancy_count INTEGER NOT NULL CHECK(discrepancy_count>=0),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 FOREIGN KEY(report_id,merchant_id) REFERENCES reconciliation_reports(id,merchant_id)
);
CREATE INDEX reconciliation_runs_merchant ON reconciliation_runs(merchant_id,created_at DESC,id);
CREATE TABLE reconciliation_discrepancies (
 id UUID PRIMARY KEY, merchant_id UUID NOT NULL REFERENCES merchants(id),run_id UUID NOT NULL REFERENCES reconciliation_runs(id),
 report_row_id UUID REFERENCES reconciliation_report_rows(id),
 classification VARCHAR(40) NOT NULL CHECK(classification IN
  ('MISSING_INTERNAL_TRANSACTION','MISSING_PROVIDER_TRANSACTION','AMOUNT_MISMATCH','STATUS_MISMATCH',
   'DUPLICATE_REPORT_ENTRY','MISSING_REFUND','SETTLEMENT_MISMATCH','UNMATCHED_REFERENCE',
   'PENDING_TIMING_DIFFERENCE','LEDGER_PROJECTION_MISMATCH')),
 reference VARCHAR(128) NOT NULL, affected_amount_paise BIGINT NOT NULL DEFAULT 0 CHECK(affected_amount_paise BETWEEN 0 AND 100000000000),
 severity VARCHAR(8) NOT NULL CHECK(severity IN ('LOW','MEDIUM','HIGH')),
 status VARCHAR(12) NOT NULL DEFAULT 'OPEN' CHECK(status IN ('OPEN','RESOLVED')),
 evidence JSONB NOT NULL DEFAULT '{}', created_at TIMESTAMPTZ NOT NULL DEFAULT now(), resolved_at TIMESTAMPTZ
);
CREATE INDEX discrepancies_by_merchant ON reconciliation_discrepancies(merchant_id,status,created_at DESC,id);
CREATE TABLE reconciliation_resolutions (
 id UUID PRIMARY KEY, discrepancy_id UUID NOT NULL UNIQUE REFERENCES reconciliation_discrepancies(id),
 resolved_by UUID NOT NULL REFERENCES users(id),
 action VARCHAR(20) NOT NULL CHECK(action IN ('ACKNOWLEDGE','TIMING_RESOLVED','ESCALATED')),
 reason VARCHAR(1000) NOT NULL CHECK(length(trim(reason))>=10),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE reconciliation_case_history (
 id UUID PRIMARY KEY, discrepancy_id UUID NOT NULL REFERENCES reconciliation_discrepancies(id),
 actor_id UUID REFERENCES users(id), action VARCHAR(32) NOT NULL,
 detail VARCHAR(1000) NOT NULL, created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

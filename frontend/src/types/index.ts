export type Profile = {
  userId: string;
  merchantId: string;
  email: string;
  businessName: string;
  roles: string[];
};
export type Order = {
  id: string;
  merchantReference: string;
  amountPaise: number;
  currency: string;
  description: string;
  status: string;
  createdAt: string;
  expiresAt: string;
};
export type Payment = {
  id: string;
  orderId: string;
  amountPaise: number;
  method: string;
  state: string;
  providerReference: string | null;
  accountingVersion: number;
  feeBasisPoints: number | null;
  feePaise: number | null;
  journalId: string | null;
  createdAt: string;
};
export type LedgerBalance = {
  accountId: string;
  code: string;
  currency: string;
  debitPaise: string;
  creditPaise: string;
  balancePaise: string;
  version: number;
};
export type LedgerJournal = {
  id: string;
  sourceType: string;
  sourceId: string;
  currency: string;
  status: string;
  debitPaise: string;
  creditPaise: string;
  entryCount: number;
  postedAt: string;
};
export type Refund = {
  id: string;
  paymentId: string;
  merchantId: string;
  amountPaise: number;
  currency: string;
  scenario: string;
  status: string;
  fundingStage: string;
  payableConsumedPaise: number;
  receivableCreatedPaise: number;
  providerReference: string | null;
  version: number;
  createdAt: string;
  reservationJournalId: string;
  outcomeJournalId: string | null;
};
export type Remittance = {
  id: string;
  merchantId: string;
  paymentId: string;
  amountPaise: number;
  fundedPaise: number;
  currency: string;
  status: string;
  providerReference: string | null;
  version: number;
  createdAt: string;
  journalId: string | null;
};
export type Settlement = {
  id: string;
  merchantId: string;
  businessReference: string;
  amountPaise: number;
  currency: string;
  scenario: string;
  status: string;
  providerReference: string | null;
  version: number;
  createdAt: string;
  reservationJournalId: string;
  outcomeJournalId: string | null;
};
export type ReconciliationReport = {
  id: string;
  merchantId: string;
  source: string;
  reportName: string;
  sha256: string;
  createdAt: string;
  rowCount: number;
};
export type ReconciliationRun = {
  id: string;
  merchantId: string;
  reportId: string;
  rowCount: number;
  discrepancyCount: number;
  createdAt: string;
};
export type Discrepancy = {
  id: string;
  run_id: string;
  classification: string;
  reference: string;
  affected_amount_paise: number;
  severity: string;
  status: string;
  evidence: Record<string, unknown>;
  created_at: string;
};
export type LedgerEntry = {
  id: string;
  accountId: string;
  accountCode: string;
  direction: string;
  amountPaise: string;
};
export type LedgerDetail = { journal: LedgerJournal; entries: LedgerEntry[] };
export type LedgerInvariants = {
  checks: Record<
    string,
    {
      status: string;
      checked: number;
      failures: string[];
      detail: string | null;
    }
  >;
  legacyCapturedExcluded: number;
};
export type Page<T> = {
  items: T[];
  total: number;
  limit: number;
  offset: number;
};
export type ApiKey = {
  id: string;
  name: string;
  prefix: string;
  createdAt: string;
  revokedAt: string | null;
};
export type IssuedKey = {
  id: string;
  name: string;
  prefix: string;
  secret: string;
};
export type Checkout = {
  order: Order;
  businessName: string;
  payments: Payment[];
};
export type CheckoutSession = {
  id: string;
  checkoutUrl: string;
  expiresAt: string;
};
export type Transition = {
  from_state: string | null;
  to_state: string;
  reason: string;
  created_at: string;
};

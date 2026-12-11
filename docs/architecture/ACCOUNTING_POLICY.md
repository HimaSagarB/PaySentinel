# Accounting policy v2 — capture and funded lifecycle implemented through Phase 3

All instruments and transfers are synthetic. INR is the sole supported currency. Store money as Java long / PostgreSQL BIGINT paise. Transaction amounts range from 1 to 100,000,000,000 paise; zero is allowed only for balances/calculation results. Aggregate journal sums use checked arithmetic or PostgreSQL NUMERIC; individual entries remain bounded BIGINT. Never use floating point for fees or money.

Initial fee: 200 basis points (2%), rounded down to paise per capture, recognized on capture and non-refundable. Record the actual applied rate and fee so configuration changes cannot change history. This is a modeling policy, not a statement about real payment-provider pricing or tax obligations. No tax model is included.

## Capture

For gross G and fee F: debit provider receivable G; credit merchant payable G-F; credit platform fee revenue F. The capture journal, payment/order update and outbox event must share one transaction and a unique source-operation reference. Authorization has no ledger effect; it is not capture.

## Provider remittance

Debit platform settlement cash for the actual provider remittance; credit provider receivable for the same amount. A successful refund before remittance reduces the receivable and the provider remits the remaining gross. Maintain funding allocations per capture/remittance so only obligations backed by received funds are eligible for payout. A pending remittance is not cash.

## Refund reservation and confirmation

Processing fees remain earned. Merchant funds the gross refund R. Reserve under locks against both payment refundable capacity and the merchant's available payable. Debit merchant payable R; credit refund clearing R. On definitive provider completion, debit refund clearing R; credit provider receivable R if the funds remain with the provider, or platform settlement cash R if remitted and funded from platform cash. Funding allocations must identify the source; split entries if mixed. UNKNOWN retains the reservation.

On definitive failure, reverse the reservation: debit refund clearing R; credit merchant payable R. Use a new compensating journal, never edit the original. Total completed plus reserved refunds must never exceed captured gross.

## Refund after payout or insufficient payable

Never debit an unsupported negative merchant payable. Split reservation: debit available merchant payable A and merchant receivable R-A; credit refund clearing R. The platform may only fund the receivable portion from unallocated platform cash with an explicit synthetic credit limit; otherwise reject/defer before provider dispatch. Initially the configurable credit limit defaults to zero. A full refund of a capture whose fee consumed available payable therefore requires explicit prefunding/credit or sufficient other payable; do not silently waive fees.

Future merchant earnings offset the receivable via debit merchant payable / credit merchant receivable, with explicit allocation. Merchant receivables are not available for payout. Tests must cover a zero credit limit and insufficient funds before enabling this policy.

## Merchant settlement

Eligible amount excludes refund reservations, other settlement reservations and merchant receivable offsets, and must be backed by remitted unallocated cash. At reservation: debit merchant payable P; credit merchant settlement clearing P. At confirmed payout: debit merchant settlement clearing P; credit platform settlement cash P. On definitive failure: reverse reservation. UNKNOWN retains the clearing liability and is queried using the original payout identifier.

## Reconciliation and corrections

A discrepancy opens a case with report provenance and evidence. It never silently rewrites a capture, refund or journal. Authorized resolution may post a separately referenced reversal/adjustment; approval, reason and evidence are audited. Journals are balanced, posted atomically, append-only under restricted application credentials, and correctable only through compensating entries. Database administrators remain privileged; application immutability is not protection from DBA tampering.

Phases 2 and 3 implement capture and lifecycle journals, account projections, fee snapshots, append-only journal/entry enforcement, atomic posting/outbox storage, and refund/settlement funding allocations. The zero credit limit is currently fixed; positive merchant credit/prefund and offset accounting remain future work. Investigation decisions do not post compensating adjustments yet. Existing Phase 1 captures are marked accounting_version=0 and are excluded from current-book balances; no historical provider evidence or journal is fabricated.

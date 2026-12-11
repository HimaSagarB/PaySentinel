# Phase 3 API

All routes use `/api/v1`. Browser writes require a session and CSRF header. Merchant data is scoped to the authenticated merchant. `/operations/**` requires FINANCE or ENGINEER. Money is integer INR paise. Synthetic scenarios are `success`, `decline`, or `lost_response`.

## Refunds

- `POST /payments/{paymentId}/refunds` requires `Idempotency-Key`; JSON `{ "amountPaise": 20000, "scenario": "success" }`. The amount may be partial or full, subject to remaining captured amount and available merchant funds. Returns `Refund` and HTTP 200 for definitive outcome or 202 for pending/unknown.
- `GET /refunds`, `GET /refunds/{id}` list or retrieve tenant-scoped refunds.
- `POST /refunds/{id}/recheck` queries the original provider refund reference. Retry this operation for UNKNOWN rather than creating another refund.

## Provider remittance and merchant payout

- `POST /operations/remittances/{paymentId}/run` remits the captured provider balance after successful pre-remittance refunds. It is stable per payment; `POST /operations/remittances/{id}/recheck` queries the same provider operation.
- `GET /remittances`, `GET /remittances/{id}` expose remittance state and funding.
- `POST /operations/settlements/run` requires `Idempotency-Key`; JSON `{ "businessReference": "SET-2026-001", "amountPaise": 78000, "scenario": "success" }`. It reserves merchant payable and allocations from completed remittances. The reference is unique per merchant. `POST /operations/settlements/{id}/recheck` queries the original payout.
- `GET /settlements`, `GET /settlements/{id}`, `GET /settlements/{id}/items` provide batch state and constituent remittance allocations. `GET /settlements/report.csv` exports tenant settlements.

## Reconciliation

- `POST /operations/reconciliation/fetch` retrieves the independent provider report and filters by tenant-owned payment/payout references.
- `POST /operations/reconciliation/import` accepts `text/csv`, with optional `X-Report-Name`. Header: `provider_transaction_id,merchant_reference,payment_reference,transaction_type,amount_paise,currency,transaction_status,settlement_reference,occurred_at`. Import is checksum-idempotent per merchant.
- `GET /operations/reconciliation/reports` lists evidence; `POST /operations/reconciliation/run` with `{ "reportId": "..." }` compares it with internal operations and account projections. `GET /operations/reconciliation/runs/{id}` retrieves counts.
- `GET /operations/reconciliation/discrepancies` and `GET /operations/reconciliation/discrepancies/{id}/history` expose cases. `POST /operations/reconciliation/discrepancies/{id}/resolve` records `{ "action": "ACKNOWLEDGE", "reason": "...at least ten characters..." }`; `TIMING_RESOLVED` and `ESCALATED` are also accepted. Resolution records a decision and audit history; it does not mutate a journal.

The [OpenAPI document](openapi.json) lists the routes. Refund, remittance, settlement and reconciliation responses include stable IDs, state, amount, provider reference when known, and timestamps. Unknown outcomes must be rechecked by original reference.

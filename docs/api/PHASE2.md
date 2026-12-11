# Phase 2 API additions

Base path `/api/v1`. See [OpenAPI JSON](openapi.json) for request and response schemas.

`POST /payments` and `POST /checkout/payments` now require `Idempotency-Key` (8–200 visible ASCII characters). The key is merchant scoped and durable. Reuse the same key and body after a network failure. Changed content returns 409. A terminal replay returns the saved payment response; an unresolved retry returns the existing payment and may query the original provider after its dispatch lease expires. A new key for the same active payment cannot create another debit. A definitive decline permits a new attempt with a new key.

Payment responses include `accountingVersion`, `feeBasisPoints`, `feePaise`, and `journalId`. A current-book CAPTURED payment has a posted `journalId`; Phase 1 rows report `accountingVersion: 0` with null fee/journal fields. Amounts in payment responses remain bounded integer paise.

Merchant sessions and merchant API keys may call:

| Endpoint | Response |
| --- | --- |
| `GET /ledger/accounts` | Current-book merchant account metadata |
| `GET /ledger/balances` | Current-book debit, credit and normal-direction balances as decimal paise **strings** |
| `GET /ledger/journals?limit=20&offset=0` | Tenant-scoped page of journals with exact paise strings |
| `GET /ledger/journals/{id}` | One journal and its entries; another merchant's ID returns 404 |
| `GET /ledger/invariants` | Read-only current-book checks; provider evidence INCONCLUSIVE, future lifecycle NOT_APPLICABLE |

The server uses string totals so JavaScript clients can display aggregate sums without precision loss. The React ledger page formats them with `BigInt`. For independent provider evidence on the local stack, run `python3 scripts/check-financial-invariants.py --quiescent` when writes are paused. That script reads both databases directly and exits nonzero for a failed check.

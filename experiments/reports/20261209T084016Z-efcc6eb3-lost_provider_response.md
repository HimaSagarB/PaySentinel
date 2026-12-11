# Lost Provider Response

Result: **PASS**

Run: `20261209T084016Z-efcc6eb3-lost_provider_response`
Seed: `7`

## Observed metrics

```json
{
  "paymentId": "0eec4d85-e12a-417a-9c89-f5050025ef23",
  "initialState": "UNKNOWN",
  "finalState": "CAPTURED",
  "providerDebits": 1
}
```

## Independent invariants

- balancedJournals: **PASS**; checked 1 records
- paymentUniqueness: **PASS**; checked 1 records
- providerDebitUniqueness: **PASS**; checked 1 records
- refundBounds: **NOT_APPLICABLE**; checked 0 records
- ledgerProjection: **PASS**; checked 3 records
- settlementCorrectness: **NOT_APPLICABLE**; checked 0 records
- stateTransitions: **PASS**; checked 1 records
- financialEvents: **PASS**; checked 1 records
- consumerIdempotency: **PASS**; checked 10 records
- merchantIsolation: **PASS**; checked 4 records
- providerReconciliation: **NOT_APPLICABLE**; checked 0 records
- boundedRecovery: **NOT_APPLICABLE**; checked 0 records

## Timeline

- 2026-12-09T08:40:41.031107+00:00: provider_behavior
- 2026-12-09T08:40:41.038406+00:00: provider_behavior
- 2026-12-09T08:40:41.045384+00:00: provider_behavior
- 2026-12-09T08:40:42.102161+00:00: merchant_created
- 2026-12-09T08:40:42.280960+00:00: unknown_recovered

## Limits

Synthetic isolated Compose services; snapshots are atomic within each database. Cross-database checks run after the scenario reaches quiescence.

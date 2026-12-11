# Concurrent Settlements

Result: **PASS**

Run: `20261209T084016Z-efcc6eb3-concurrent_settlements`
Seed: `7`

## Observed metrics

```json
{
  "paymentId": "1538b659-60fb-4d6b-be1d-6ba56a86e21b",
  "fundedPaise": 98000,
  "completedSettlements": 1,
  "rejectedJobs": 1,
  "paidPaise": 98000
}
```

## Independent invariants

- balancedJournals: **PASS**; checked 4 records
- paymentUniqueness: **PASS**; checked 1 records
- providerDebitUniqueness: **PASS**; checked 1 records
- refundBounds: **NOT_APPLICABLE**; checked 0 records
- ledgerProjection: **PASS**; checked 5 records
- settlementCorrectness: **PASS**; checked 1 records
- stateTransitions: **PASS**; checked 1 records
- financialEvents: **PASS**; checked 3 records
- consumerIdempotency: **PASS**; checked 60 records
- merchantIsolation: **PASS**; checked 13 records
- providerReconciliation: **PASS**; checked 2 records
- boundedRecovery: **NOT_APPLICABLE**; checked 0 records

## Timeline

- 2026-12-09T08:42:19.111816+00:00: provider_behavior
- 2026-12-09T08:42:19.124252+00:00: provider_behavior
- 2026-12-09T08:42:19.133310+00:00: provider_behavior
- 2026-12-09T08:42:20.165783+00:00: merchant_created

## Limits

Synthetic isolated Compose services; snapshots are atomic within each database. Cross-database checks run after the scenario reaches quiescence.

# Mixed Workload

Result: **PASS**

Run: `20261209T084016Z-efcc6eb3-mixed_workload`
Seed: `7`

## Observed metrics

```json
{
  "requests": 20,
  "initialUnknown": 4,
  "captured": 20,
  "refunds": 5,
  "settledPaise": 1910000,
  "durationSeconds": 1.576,
  "throughputPaymentsPerSecond": 12.694,
  "latency": {
    "p50Ms": 91.53545799199492,
    "p95Ms": 143.7056249997113,
    "p99Ms": 143.7056249997113,
    "maxMs": 148.32491698325612
  }
}
```

## Independent invariants

- balancedJournals: **PASS**; checked 52 records
- paymentUniqueness: **PASS**; checked 20 records
- providerDebitUniqueness: **PASS**; checked 20 records
- refundBounds: **PASS**; checked 5 records
- ledgerProjection: **PASS**; checked 6 records
- settlementCorrectness: **PASS**; checked 1 records
- stateTransitions: **PASS**; checked 20 records
- financialEvents: **PASS**; checked 46 records
- consumerIdempotency: **PASS**; checked 146 records
- merchantIsolation: **PASS**; checked 176 records
- providerReconciliation: **PASS**; checked 26 records
- boundedRecovery: **NOT_APPLICABLE**; checked 0 records

## Timeline

- 2026-12-09T08:42:26.236722+00:00: provider_behavior
- 2026-12-09T08:42:26.249977+00:00: provider_behavior
- 2026-12-09T08:42:26.263680+00:00: provider_behavior
- 2026-12-09T08:42:27.260888+00:00: merchant_created
- 2026-12-09T08:42:27.266994+00:00: provider_behavior
- 2026-12-09T08:42:29.075710+00:00: provider_behavior

## Limits

Synthetic isolated Compose services; snapshots are atomic within each database. Cross-database checks run after the scenario reaches quiescence.

# Duplicate Payment Storm

Result: **PASS**

Run: `20261209T084016Z-efcc6eb3-duplicate_payment_storm`
Seed: `7`

## Observed metrics

```json
{
  "paymentId": "5768e601-0b42-47df-afe4-b9e556906eba",
  "initialCaptureBeforeStorm": true,
  "duplicateRequestsSubmitted": 1000,
  "concurrency": 64,
  "accepted": 1000,
  "transportOrHttpFailures": 0,
  "logicalPayments": 1,
  "providerDebits": 1,
  "captureJournals": 1,
  "latency": {
    "p50Ms": 55.09,
    "p95Ms": 128.63,
    "p99Ms": 159.35,
    "maxMs": 187.91
  }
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
- consumerIdempotency: **PASS**; checked 4 records
- merchantIsolation: **PASS**; checked 4 records
- providerReconciliation: **NOT_APPLICABLE**; checked 0 records
- boundedRecovery: **NOT_APPLICABLE**; checked 0 records

## Timeline

- 2026-12-09T08:40:32.878699+00:00: provider_behavior
- 2026-12-09T08:40:32.905285+00:00: provider_behavior
- 2026-12-09T08:40:32.930781+00:00: provider_behavior
- 2026-12-09T08:40:33.992551+00:00: merchant_created
- 2026-12-09T08:40:35.465959+00:00: storm_completed

## Limits

Synthetic isolated Compose services; snapshots are atomic within each database. Cross-database checks run after the scenario reaches quiescence.

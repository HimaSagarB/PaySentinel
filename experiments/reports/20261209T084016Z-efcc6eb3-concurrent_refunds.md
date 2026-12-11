# Concurrent Refunds

Result: **PASS**

Run: `20261209T084016Z-efcc6eb3-concurrent_refunds`
Seed: `7`

## Observed metrics

```json
{
  "paymentId": "e0815081-76eb-4408-8c72-b007f4afc2e8",
  "successfulRefunds": 1,
  "rejectedRefunds": 1,
  "refundedPaise": 70000
}
```

## Independent invariants

- balancedJournals: **PASS**; checked 3 records
- paymentUniqueness: **PASS**; checked 1 records
- providerDebitUniqueness: **PASS**; checked 1 records
- refundBounds: **PASS**; checked 1 records
- ledgerProjection: **PASS**; checked 4 records
- settlementCorrectness: **NOT_APPLICABLE**; checked 0 records
- stateTransitions: **PASS**; checked 1 records
- financialEvents: **PASS**; checked 2 records
- consumerIdempotency: **PASS**; checked 32 records
- merchantIsolation: **PASS**; checked 10 records
- providerReconciliation: **PASS**; checked 1 records
- boundedRecovery: **NOT_APPLICABLE**; checked 0 records

## Timeline

- 2026-12-09T08:41:52.080936+00:00: provider_behavior
- 2026-12-09T08:41:52.092460+00:00: provider_behavior
- 2026-12-09T08:41:52.101074+00:00: provider_behavior
- 2026-12-09T08:41:53.119779+00:00: merchant_created
- 2026-12-09T08:41:53.288039+00:00: refund_race_completed

## Limits

Synthetic isolated Compose services; snapshots are atomic within each database. Cross-database checks run after the scenario reaches quiescence.

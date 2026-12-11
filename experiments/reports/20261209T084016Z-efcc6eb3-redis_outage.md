# Redis Outage

Result: **PASS**

Run: `20261209T084016Z-efcc6eb3-redis_outage`
Seed: `7`

## Observed metrics

```json
{
  "oldPaymentId": "37b786b1-b680-474b-a012-d7bd6a643178",
  "replayStatusDuringOutage": 200,
  "newPaymentStatusDuringOutage": 503,
  "newPaymentAfterRecovery": "CAPTURED"
}
```

## Independent invariants

- balancedJournals: **PASS**; checked 2 records
- paymentUniqueness: **PASS**; checked 2 records
- providerDebitUniqueness: **PASS**; checked 2 records
- refundBounds: **NOT_APPLICABLE**; checked 0 records
- ledgerProjection: **PASS**; checked 3 records
- settlementCorrectness: **NOT_APPLICABLE**; checked 0 records
- stateTransitions: **PASS**; checked 2 records
- financialEvents: **PASS**; checked 2 records
- consumerIdempotency: **PASS**; checked 39 records
- merchantIsolation: **PASS**; checked 8 records
- providerReconciliation: **NOT_APPLICABLE**; checked 0 records
- boundedRecovery: **NOT_APPLICABLE**; checked 0 records

## Timeline

- 2026-12-09T08:41:54.957805+00:00: provider_behavior
- 2026-12-09T08:41:54.968400+00:00: provider_behavior
- 2026-12-09T08:41:54.976929+00:00: provider_behavior
- 2026-12-09T08:41:55.993849+00:00: merchant_created
- 2026-12-09T08:41:56.464360+00:00: redis_stopped
- 2026-12-09T08:42:04.246551+00:00: redis_restored

## Limits

Synthetic isolated Compose services; snapshots are atomic within each database. Cross-database checks run after the scenario reaches quiescence.

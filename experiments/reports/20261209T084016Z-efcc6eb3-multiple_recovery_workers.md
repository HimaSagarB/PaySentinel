# Multiple Recovery Workers

Result: **PASS**

Run: `20261209T084016Z-efcc6eb3-multiple_recovery_workers`
Seed: `7`

## Observed metrics

```json
{
  "paymentId": "db52100d-deec-4749-a647-672e35f6dab3",
  "workerResponses": [
    409,
    409
  ],
  "finalState": "CAPTURED",
  "providerDebits": 1,
  "captureJournals": 1,
  "recoverySeconds": 1.337,
  "deadlineSeconds": 30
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
- consumerIdempotency: **PASS**; checked 66 records
- merchantIsolation: **PASS**; checked 4 records
- providerReconciliation: **NOT_APPLICABLE**; checked 0 records
- boundedRecovery: **PASS**; checked 1 records

## Timeline

- 2026-12-09T08:42:22.045319+00:00: provider_behavior
- 2026-12-09T08:42:22.053251+00:00: provider_behavior
- 2026-12-09T08:42:22.061359+00:00: provider_behavior
- 2026-12-09T08:42:23.105829+00:00: merchant_created

## Limits

Synthetic isolated Compose services; snapshots are atomic within each database. Cross-database checks run after the scenario reaches quiescence.

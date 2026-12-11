# Crash After Financial Commit

Result: **PASS**

Run: `20261209T084016Z-efcc6eb3-crash_after_financial_commit`
Seed: `7`

## Observed metrics

```json
{
  "paymentId": "dc18a2f3-483a-49fd-abff-d7ed927025e3",
  "beforeCrashEvent": "PENDING",
  "afterRestartEvent": "PUBLISHED",
  "captureJournals": 1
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
- consumerIdempotency: **PASS**; checked 20 records
- merchantIsolation: **PASS**; checked 4 records
- providerReconciliation: **NOT_APPLICABLE**; checked 0 records
- boundedRecovery: **NOT_APPLICABLE**; checked 0 records

## Timeline

- 2026-12-09T08:40:51.875888+00:00: provider_behavior
- 2026-12-09T08:40:51.886197+00:00: provider_behavior
- 2026-12-09T08:40:51.897121+00:00: provider_behavior
- 2026-12-09T08:40:55.904447+00:00: merchant_created
- 2026-12-09T08:40:56.971631+00:00: kafka_stopped
- 2026-12-09T08:40:58.418955+00:00: gateway_stopped_after_commit
- 2026-12-09T08:41:08.523629+00:00: event_published_after_restart

## Limits

Synthetic isolated Compose services; snapshots are atomic within each database. Cross-database checks run after the scenario reaches quiescence.

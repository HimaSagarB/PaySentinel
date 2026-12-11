# Kafka Outage

Result: **PASS**

Run: `20261209T084016Z-efcc6eb3-kafka_outage`
Seed: `7`

## Observed metrics

```json
{
  "paymentId": "cd65e73b-f0c1-4992-8bf7-a179802e4f85",
  "outboxDuringOutage": "PENDING",
  "outboxAfterRecovery": "PUBLISHED",
  "consumerMarkers": 1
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
- consumerIdempotency: **PASS**; checked 46 records
- merchantIsolation: **PASS**; checked 4 records
- providerReconciliation: **NOT_APPLICABLE**; checked 0 records
- boundedRecovery: **NOT_APPLICABLE**; checked 0 records

## Timeline

- 2026-12-09T08:42:06.002395+00:00: provider_behavior
- 2026-12-09T08:42:06.013203+00:00: provider_behavior
- 2026-12-09T08:42:06.022151+00:00: provider_behavior
- 2026-12-09T08:42:07.044716+00:00: merchant_created
- 2026-12-09T08:42:08.052123+00:00: kafka_stopped
- 2026-12-09T08:42:14.366491+00:00: kafka_restored

## Limits

Synthetic isolated Compose services; snapshots are atomic within each database. Cross-database checks run after the scenario reaches quiescence.

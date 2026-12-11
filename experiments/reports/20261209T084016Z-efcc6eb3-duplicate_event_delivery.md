# Duplicate Event Delivery

Result: **PASS**

Run: `20261209T084016Z-efcc6eb3-duplicate_event_delivery`
Seed: `7`

## Observed metrics

```json
{
  "eventId": "c46a05a7-a184-4bc2-b40f-90794aa9b8d6",
  "duplicatesInjected": 3,
  "consumerMarkers": 1,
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
- consumerIdempotency: **PASS**; checked 28 records
- merchantIsolation: **PASS**; checked 4 records
- providerReconciliation: **NOT_APPLICABLE**; checked 0 records
- boundedRecovery: **NOT_APPLICABLE**; checked 0 records

## Timeline

- 2026-12-09T08:41:10.161952+00:00: provider_behavior
- 2026-12-09T08:41:10.169916+00:00: provider_behavior
- 2026-12-09T08:41:10.178826+00:00: provider_behavior
- 2026-12-09T08:41:11.274706+00:00: merchant_created
- 2026-12-09T08:41:50.416786+00:00: duplicate_events_delivered

## Limits

Synthetic isolated Compose services; snapshots are atomic within each database. Cross-database checks run after the scenario reaches quiescence.

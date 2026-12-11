# Settlement Discrepancy

Result: **PASS**

Run: `20261209T084016Z-efcc6eb3-settlement_discrepancy`
Seed: `7`

## Observed metrics

```json
{
  "paymentId": "25320781-1200-4063-84fa-cf22f4c2b4c8",
  "reportId": "5c2a5bb3-9861-462b-b028-77f74f11bcab",
  "runId": "1930b091-35c4-41c9-8bf8-d10312f9b093",
  "classifications": [
    "AMOUNT_MISMATCH",
    "DUPLICATE_REPORT_ENTRY"
  ],
  "discrepancyCount": 2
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
- consumerIdempotency: **PASS**; checked 53 records
- merchantIsolation: **PASS**; checked 4 records
- providerReconciliation: **NOT_APPLICABLE**; checked 0 records
- boundedRecovery: **NOT_APPLICABLE**; checked 0 records

## Timeline

- 2026-12-09T08:42:16.315737+00:00: provider_behavior
- 2026-12-09T08:42:16.325644+00:00: provider_behavior
- 2026-12-09T08:42:16.333799+00:00: provider_behavior
- 2026-12-09T08:42:17.338746+00:00: merchant_created

## Limits

Synthetic isolated Compose services; snapshots are atomic within each database. Cross-database checks run after the scenario reaches quiescence.

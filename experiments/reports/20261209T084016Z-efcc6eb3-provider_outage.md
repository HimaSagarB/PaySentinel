# Provider Outage

Result: **PASS**

Run: `20261209T084016Z-efcc6eb3-provider_outage`
Seed: `7`

## Observed metrics

```json
{
  "fallbackProvider": "BETA",
  "unknownProvider": "BETA",
  "unknownFinalState": "CAPTURED",
  "betaDebits": 1,
  "gammaDebits": 0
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
- consumerIdempotency: **PASS**; checked 20 records
- merchantIsolation: **PASS**; checked 8 records
- providerReconciliation: **NOT_APPLICABLE**; checked 0 records
- boundedRecovery: **NOT_APPLICABLE**; checked 0 records

## Timeline

- 2026-12-09T08:40:43.925092+00:00: provider_behavior
- 2026-12-09T08:40:43.937413+00:00: provider_behavior
- 2026-12-09T08:40:43.946173+00:00: provider_behavior
- 2026-12-09T08:40:44.962936+00:00: merchant_created
- 2026-12-09T08:40:44.996077+00:00: provider_behavior
- 2026-12-09T08:40:50.008953+00:00: provider_behavior
- 2026-12-09T08:40:50.042829+00:00: provider_behavior
- 2026-12-09T08:40:50.239983+00:00: provider_behavior
- 2026-12-09T08:40:50.240000+00:00: outage_recovered

## Limits

Synthetic isolated Compose services; snapshots are atomic within each database. Cross-database checks run after the scenario reaches quiescence.

# Network Latency And Interruption

Result: **PASS**

Run: `20261209T084016Z-efcc6eb3-network_latency_and_interruption`
Seed: `7`

## Observed metrics

```json
{
  "latencyToxicMs": 400,
  "observedPurchaseMs": 852.33,
  "slowPaymentId": "13450f51-6e2b-4049-947e-67c9ebfdece1",
  "fallbackPaymentId": "63a1f30c-3d93-4579-9828-6f3765c22b59",
  "fallbackProvider": "BETA"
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
- consumerIdempotency: **PASS**; checked 212 records
- merchantIsolation: **PASS**; checked 8 records
- providerReconciliation: **NOT_APPLICABLE**; checked 0 records
- boundedRecovery: **NOT_APPLICABLE**; checked 0 records

## Timeline

- 2026-12-09T08:42:54.001037+00:00: provider_behavior
- 2026-12-09T08:42:54.008383+00:00: provider_behavior
- 2026-12-09T08:42:54.013316+00:00: provider_behavior
- 2026-12-09T08:42:55.030694+00:00: merchant_created
- 2026-12-09T08:42:55.910216+00:00: network_proxy_disabled
- 2026-12-09T08:42:59.043362+00:00: network_proxy_restored

## Limits

Synthetic isolated Compose services; snapshots are atomic within each database. Cross-database checks run after the scenario reaches quiescence.

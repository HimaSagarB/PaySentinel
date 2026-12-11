# Out Of Order Callbacks

Result: **PASS**

Run: `20261209T084016Z-efcc6eb3-out_of_order_callbacks`
Seed: `7`

## Observed metrics

```json
{
  "paymentId": "192459f0-ef99-4c06-9a4d-9a67a4d629b9",
  "callbackObservedState": "AUTHORIZED",
  "terminalStateAfterCallback": "CAPTURED",
  "versionBefore": 4,
  "versionAfter": 4,
  "invalidTokenStatus": 401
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
- consumerIdempotency: **PASS**; checked 204 records
- merchantIsolation: **PASS**; checked 4 records
- providerReconciliation: **NOT_APPLICABLE**; checked 0 records
- boundedRecovery: **NOT_APPLICABLE**; checked 0 records

## Timeline

- 2026-12-09T08:42:51.143754+00:00: provider_behavior
- 2026-12-09T08:42:51.154263+00:00: provider_behavior
- 2026-12-09T08:42:51.163362+00:00: provider_behavior
- 2026-12-09T08:42:52.168369+00:00: merchant_created

## Limits

Synthetic isolated Compose services; snapshots are atomic within each database. Cross-database checks run after the scenario reaches quiescence.

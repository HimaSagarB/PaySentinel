# Webhook Signature Modification

Result: **PASS**

Run: `20261209T084016Z-efcc6eb3-webhook_signature_modification`
Seed: `7`

## Observed metrics

```json
{
  "paymentId": "b0f1ae6a-8bb3-46cb-9efd-41b29e8799bb",
  "tamperedStatus": 401,
  "invalidSignatures": 1,
  "acceptedCapturedEvents": 2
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
- consumerIdempotency: **PASS**; checked 200 records
- merchantIsolation: **PASS**; checked 4 records
- providerReconciliation: **NOT_APPLICABLE**; checked 0 records
- boundedRecovery: **NOT_APPLICABLE**; checked 0 records

## Timeline

- 2026-12-09T08:42:47.356799+00:00: provider_behavior
- 2026-12-09T08:42:47.364017+00:00: provider_behavior
- 2026-12-09T08:42:47.370401+00:00: provider_behavior
- 2026-12-09T08:42:48.385300+00:00: merchant_created

## Limits

Synthetic isolated Compose services; snapshots are atomic within each database. Cross-database checks run after the scenario reaches quiescence.

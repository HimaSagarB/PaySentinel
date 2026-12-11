# Merchant Endpoint Outage

Result: **PASS**

Run: `20261209T084016Z-efcc6eb3-merchant_endpoint_outage`
Seed: `7`

## Observed metrics

```json
{
  "paymentId": "df90714d-bcc1-454e-aea2-0798ec2b2e2f",
  "failedWebhookAttempts": 1,
  "validWebhookRequests": 2,
  "deliveredEvents": 1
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
- consumerIdempotency: **PASS**; checked 196 records
- merchantIsolation: **PASS**; checked 4 records
- providerReconciliation: **NOT_APPLICABLE**; checked 0 records
- boundedRecovery: **NOT_APPLICABLE**; checked 0 records

## Timeline

- 2026-12-09T08:42:34.254148+00:00: provider_behavior
- 2026-12-09T08:42:34.264139+00:00: provider_behavior
- 2026-12-09T08:42:34.271150+00:00: provider_behavior
- 2026-12-09T08:42:35.259108+00:00: merchant_created
- 2026-12-09T08:42:45.597770+00:00: merchant_receiver_restored

## Limits

Synthetic isolated Compose services; snapshots are atomic within each database. Cross-database checks run after the scenario reaches quiescence.

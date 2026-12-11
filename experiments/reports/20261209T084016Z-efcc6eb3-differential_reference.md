# Differential Reference

Result: **PASS**

Run: `20261209T084016Z-efcc6eb3-differential_reference`
Seed: `7`

## Observed metrics

```json
{
  "workload": {
    "concurrentPaymentRequests": 20,
    "concurrentRefunds": 2
  },
  "defective": {
    "source": "actual isolated SQLite records",
    "orderAmountPaise": 100000,
    "captures": 20,
    "providerDebits": 20,
    "refundedPaise": 140000,
    "captureOutboxEvents": 0,
    "checks": {
      "singleCapture": false,
      "singleDebit": false,
      "refundBound": false,
      "durableCaptureEvent": false
    },
    "violations": [
      "singleCapture",
      "singleDebit",
      "refundBound",
      "durableCaptureEvent"
    ]
  },
  "corrected": {
    "paymentId": "5083f231-21de-4b43-b3f7-c38f535b7a1d",
    "initialCaptureBeforeStorm": false,
    "duplicateRequestsSubmitted": 20,
    "concurrency": 20,
    "accepted": 20,
    "transportOrHttpFailures": 0,
    "logicalPayments": 1,
    "providerDebits": 1,
    "captureJournals": 1,
    "refundedPaise": 70000,
    "captureOutboxEvents": 1,
    "checks": {
      "singleCapture": true,
      "singleDebit": true,
      "refundBound": true,
      "durableCaptureEvent": true
    },
    "refundStatuses": [
      200,
      409
    ]
  },
  "rootCauses": [
    "read-check-write idempotency race",
    "missing refund reservation",
    "missing transactional outbox"
  ],
  "corrections": [
    "unique durable payment key and provider operation",
    "locked refund capacity reservation",
    "atomic capture journal and outbox"
  ]
}
```

## Independent invariants

- balancedJournals: **PASS**; checked 3 records
- paymentUniqueness: **PASS**; checked 1 records
- providerDebitUniqueness: **PASS**; checked 1 records
- refundBounds: **PASS**; checked 1 records
- ledgerProjection: **PASS**; checked 4 records
- settlementCorrectness: **NOT_APPLICABLE**; checked 0 records
- stateTransitions: **PASS**; checked 1 records
- financialEvents: **PASS**; checked 2 records
- consumerIdempotency: **PASS**; checked 192 records
- merchantIsolation: **PASS**; checked 10 records
- providerReconciliation: **PASS**; checked 1 records
- boundedRecovery: **NOT_APPLICABLE**; checked 0 records

## Timeline

- 2026-12-09T08:42:30.740991+00:00: provider_behavior
- 2026-12-09T08:42:30.752180+00:00: provider_behavior
- 2026-12-09T08:42:30.762823+00:00: provider_behavior
- 2026-12-09T08:42:31.968155+00:00: merchant_created
- 2026-12-09T08:42:32.399753+00:00: storm_completed

## Limits

Synthetic isolated Compose services; snapshots are atomic within each database. Cross-database checks run after the scenario reaches quiescence.

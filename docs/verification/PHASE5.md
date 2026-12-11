# Phase 5 verification

Phase 5 adds independent Alpha, Beta, and Gamma provider simulators backed by separate PostgreSQL databases. A payment stores its provider choice immutably, and later capture, status lookup, refund, and remittance use that choice. Payouts use the platform treasury provider, Alpha. Routing policies are `STATIC`, `ROUND_ROBIN`, or `HEALTH_AWARE`; every new payment records its selection, reason, and scores. Health polling checks each simulator's authenticated health endpoint. Circuit breakers and bulkheads are independent per provider. Synthetic provider behavior can set availability, latency, decline percentage, lost capture response percentage, and report amount offset in each simulator's durable database.

Risk enforcement is enabled for local and Compose runtime but disabled for a merchant until finance or engineering saves a policy. The Redis Lua script checks merchant, instrument, IP, and customer sliding-window counters together, then inserts the request into all counters atomically. Redis failure returns 503 for a new payment; existing risk decisions are durable and reusable. A high amount can produce a review, while velocity excess blocks a payment. A pending review prevents provider dispatch; a finance or engineering user must approve it with a reason before the same idempotency key can continue. Denials stay denied. Policy edits and resolutions are audited.

The independent checker reads all three provider databases and verifies that captured payments, refunds, and remittances match the stored provider code. Cross-database evidence requires quiescent writes.

Verification commands:

```sh
make infra
./scripts/mvn.sh -B -ntp verify
npm run lint --prefix frontend
npm run build --prefix frontend
python3 scripts/check-financial-invariants.py --quiescent
```

Limits: a payment already in UNKNOWN remains tied to its original provider even if another provider is healthy. The provider simulators are synthetic. Runtime resilience measurements and the reliability laboratory belong to later phases.

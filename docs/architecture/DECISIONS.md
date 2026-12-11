# Engineering decisions and trade-offs

Each decision states the context, options, chosen implementation, consequence and current limit. [Diagrams](DIAGRAMS.md), [accounting policy](ACCOUNTING_POLICY.md) and [verification](../verification/PHASE8.md) give the supporting detail.

| # | Context and options | Selected approach and consequence | Limit |
| --- | --- | --- | --- |
| 1 | Repeated client requests: memory cache, Redis, durable database | Merchant-scoped durable idempotency key and request fingerprint; repeat returns the same logical result | Keys require retention policy |
| 2 | Lost provider response: fail, retry new debit, or preserve uncertainty | `UNKNOWN` plus original-provider lookup using stable operation identity; avoids blind duplicate debit | Provider evidence can stay inconclusive |
| 3 | Payment concurrency: optimistic retries or row locks | Short gateway row-lock reservation and uniqueness constraints; one chargeable payment per order | Contention can raise tail latency |
| 4 | Gateway/provider consistency: shared DB or independent records | Separate provider process and PostgreSQL; realistic distributed failure boundary | No atomic cross-database commit |
| 5 | Financial record: mutable balance or journals | Append-only balanced double-entry journals with projections | DBA compromise remains outside app immutability |
| 6 | Fee treatment: compute later or snapshot | Capture-time fee snapshot; deterministic reversal and reporting | Policy changes need versioning |
| 7 | Refund capacity: trust provider or reserve locally | Merchant-locked bounded reservation before provider call | UNKNOWN refunds tie up capacity |
| 8 | Merchant payout: pay first or require funding | Remittance-backed payable allocation before payout | Positive credit limits are not implemented |
| 9 | State/event dual write: publish inline or outbox | Payment state, journal and outbox commit together; leased publisher follows | Kafka consumers still see duplicates |
| 10 | Event delivery: exactly-once claim or idempotent effects | Consumer event markers and merchant webhook event IDs | External receiver must deduplicate |
| 11 | Webhook trust: unsigned callback or HMAC | Per-endpoint signing secret, timestamp and constant-time verification | DNS-pinned delivery is implemented; host egress policy still pending |
| 12 | Provider selection: random or explainable policy | Static/round-robin/health-aware decisions persisted; UNKNOWN sticks to original | Health is a sampled signal, not certainty |
| 13 | Risk velocity: database or Redis atomic counter | Redis Lua atomic limit with configured outage policy | Redis is auxiliary and local default lacks auth |
| 14 | Reliability tests: mutate live data or isolate | Disposable lab runs with seeded faults and independent invariants | Lab is host-only and not a production load test |
| 15 | Monitoring: logs alone or correlated signals | Metrics, trace context and six dashboards | Local single-node stack has no managed retention |
| 16 | Deployment: Kubernetes or initial single VM | Planned Compute Engine multi-container demo with HTTPS/private stores | Not yet deployed or highly available |

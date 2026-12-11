# Phase 7 interfaces and observability

The merchant workspace now has a backend-derived overview, payment search by order reference/status/method/UTC date, CSV export, and a transaction inspector. The inspector combines risk and routing decisions, state history, provider attempts, posted journals, refunds, outbox events, webhook deliveries and recovery jobs for one tenant-scoped payment. Financial users can inspect balances, journals, reconciliation cases and case history, risk reviews, routing policy and audit actions. Engineers can inspect provider samples, circuit transitions, recovery/outbox queues, laboratory reports and monitoring dashboards. An auditor account sees read-only overview, payments and ledger routes. The API enforces the same role boundaries independently of navigation.

The laboratory UI lists reports written by the isolated Phase 6 runner. An ENGINEER can launch one bounded scenario at a time only when `LAB_EXECUTION_ENABLED=true` and the backend runs on the development host with the checked-in `experiments/lab.py` and Docker available. Scenario names are allowlisted, the workload count is 1–1000, seed is bounded, and timeout is 60–900 seconds. The duplicate storm and mixed workload expose amount, target provider and concurrency; mixed workload also exposes routing strategy, and network interruption exposes injected latency. Other scenarios retain their fixed fault configuration. Containerized payment-core serves the saved reports read-only; it has no Docker socket or experiment execution permission. The Python runner remains responsible for unique Compose project creation and teardown. JSON and Markdown exports retain the seed, configuration, timeline, measurements, invariant checks and environment fingerprint.

## Local monitoring

Container mode, with the engineering lab read-only:

```sh
make observability
make frontend
```

Host mode, with the engineering lab launch controls:

```sh
make infra
make build
make provider        # terminal 1
make provider-beta   # terminal 2
make provider-gamma  # terminal 3
make observability-host
OTLP_TRACING_ENABLED=true make backend   # terminal 4
make frontend        # terminal 5
```

Stop a containerized payment-core before starting the host backend on port 8080. Grafana is at `http://127.0.0.1:3000`, Prometheus at `http://127.0.0.1:9090`, and the frontend at `http://127.0.0.1:5173`. The local synthetic Grafana credentials are in `.env.example`; replace them outside local development. Six provisioned Grafana dashboards cover payments, providers, event workers, webhooks, financial integrity and resources. Prometheus scrapes the authenticated `/actuator/prometheus` endpoint with a local synthetic header token. If changing `METRICS_SCRAPE_TOKEN`, update the selected Prometheus configuration to match. The monitoring ports bind to loopback.

Micrometer provides HTTP, JVM, Hikari and business gauges. The business gauges query durable payment, outbox, webhook, provider, recovery, reconciliation and ledger records at scrape time. Timers measure provider and recovery durations. OpenTelemetry spans cover HTTP requests, provider calls, ledger posting, outbox publishing, Kafka producer/consumer, webhook delivery and recovery. A W3C trace context is stored alongside an outbox event in the same transaction, then continued by the publisher; Kafka observation propagates it to the consumer. Webhook attempts and recovery jobs continue the stored event context when present. Correlation IDs are also stored in payment history and exposed by the transaction inspector. OTLP export is disabled by default and enabled by the monitoring targets above.

The independent 12-check financial invariant tool remains the source of cross-database financial verification. Prometheus exposes selected fast, database-local integrity gauges; these are not a substitute for the independent checker. Laboratory metrics are synthetic local measurements and should not be treated as production capacity results.

## Verification

- Backend: `./scripts/mvn.sh -B -ntp verify` with Docker Desktop available.
- Frontend: `npm run build --prefix frontend` and `npm run lint --prefix frontend`.
- Compose: `docker compose --profile app --profile monitor config --quiet`.
- Runtime: rebuilt payment-core healthy with V10 trace-context migration, Prometheus target UP, authenticated business metrics exposed, six Grafana dashboards provisioned, Tempo `/ready` healthy, live merchant overview and transaction inspector verified in the browser.
- Configurable lab: a fresh isolated duplicate storm with Provider Beta, 120,000 paise and four workers passed: 10 accepted requests, one provider debit, one capture journal and zero transport/HTTP failures. [Machine-readable report](../../experiments/reports/20261209T133712Z-e50de01c-duplicate_payment_storm.json).
- A four-payment mixed workload with Provider Beta and two workers passed, including refunds and settlement. A network interruption run with 600 ms injected latency passed. Both used 120,000 paise synthetic payments. [Mixed workload report](../../experiments/reports/20261209T133828Z-31f5a45c-mixed_workload.json), [network report](../../experiments/reports/20261209T133909Z-10a0518e-network_latency_and_interruption.json).

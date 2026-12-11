# Reproducible synthetic demonstration

## Setup (about 10 minutes after dependencies are installed)

Use Java 21, Node from `.node-version`, npm, Make and Docker Compose. All funds and instruments are synthetic. From the repository root:

```sh
make setup
make infra
make build
# Start these in separate terminals:
make provider
make provider-beta
make provider-gamma
make backend
make frontend
```

Open `http://127.0.0.1:5173` and register a new merchant with a unique synthetic password. Keep the hostname `127.0.0.1` consistent for cookies. To use containers instead of the four host Java processes, after `make infra` run `docker compose --profile app up -d --build --wait`; keep `make frontend` for the UI. Do not run host and container services on the same ports. `make stop` retains data.

## Live walkthrough (about 12 minutes)

1. **Capture and evidence (3 min):** Create an INR 1,200 order, open hosted checkout and choose a successful synthetic UPI/card instrument. In Payments, open the transaction inspector. Show the single provider attempt, state history, fee snapshot, balanced capture journal, outbox event and routing explanation. In Ledger, show balances. The [captured browser image](images/payment-inspector.png) is a reference.
2. **Lost confirmation (2 min):** Create another order and choose the lost-confirmation instrument. The independent provider persists a debit but the gateway shows `UNKNOWN`. Use **Recheck original provider** (or wait for the recovery worker). The gateway queries the same provider with the same operation identity, then posts the capture once. Explain why a fresh debit request would be unsafe.
3. **Idempotency (1 min):** Retry the original checkout key or run the [Phase 2 duplicate test](verification/PHASE2.md). Show one logical payment, one provider debit, one capture journal. The 1,000-request case is a correctness experiment, not a throughput claim.
4. **Refund and accounting (2 min):** In Refunds, select the captured payment and refund INR 100. Show reservation/success journals and the bounded refundable amount. A repeat refund key returns the same operation.
5. **Reliability and monitoring (2 min):** In Engineering, inspect recovery/outbox/webhook state. Open the [17 isolated lab runs](verification/PHASE6.md). With `make observability`, view Grafana dashboards and trace links; monitoring is local and optional. The [overview image](images/merchant-overview.png) shows the merchant view.
6. **Financial lifecycle (2 min):** The synthetic [Phase 3 smoke test](../tests/integration/phase3-smoke.py) demonstrates provider remittance, funded settlement and reconciliation with an authorized FINANCE test role; it creates disposable synthetic records. Explain discrepancy cases and the independent two-database checker. Run `python3 scripts/check-financial-invariants.py --quiescent` after writes settle.

To demonstrate the independent merchant integration, create a scoped API key and webhook secret in the UI, then follow [merchant-demo/README.md](../merchant-demo/README.md). Its server keeps the API key and signing secret private, stores orders in SQLite, and verifies signed event IDs.

## Evidence and limits

`make test-integration` runs the backend unit/property and real database integration suite. `make test-e2e` runs the merchant browser journey against the live local stack. [Phase 8](verification/PHASE8.md) records 52 passing backend tests, browser verification and dependency review. The [benchmark report](benchmarks/PHASE8.md) links raw 10-second k6 results; quote the workload and machine with every number. The [project status](../PROJECT_STATUS.md) identifies unfinished public-deployment controls and Phase 3 enhancements. No real payment network, production SLA or public cloud deployment is demonstrated.

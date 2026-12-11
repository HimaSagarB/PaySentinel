# Phase 3 verification — 2026-12-08

All money movement is synthetic. PostgreSQL 17.7 databases for the gateway and Provider Alpha are independent. The gateway runtime uses a restricted role; migrations use a separate role.

## Automated and live evidence

`./scripts/mvn.sh -B -ntp verify` passed: **12 unit + 30 integration = 42 tests**, zero failures, errors or skips. Integration cases include concurrent refunds bounded by one captured payment, definitive refund decline, post-commit lost refund response and original-provider recheck, remittance after refund, cash-funded payout, insufficient funding rejection, checksum-deduplicated reconciliation import, and synthetic duplicate/amount discrepancy detection. These use disposable PostgreSQL databases and Provider Alpha over HTTP.

Frontend TypeScript/Vite build and zero-warning lint passed. The gateway migrated the persistent local database from V5 to V7; the provider migrated from V1 to V2. Both reported HTTP health UP. `tests/integration/phase1-smoke.py` passed against the new binaries. `tests/integration/phase3-smoke.py` then registered a synthetic merchant, captured 100000 paise, refunded 20000, remitted 80000, paid out the eligible 78000, fetched Provider Alpha's independently generated report, and reconciled it with **zero discrepancies**. The synthetic finance role was granted only to that test merchant in the local database.

After writes stopped, `python3 scripts/check-financial-invariants.py --quiescent --output docs/verification/phase3-local-check.json` returned PASS. It checked 9 balanced journals, 4 current-book capture allocations, 15 account projections, 1 refund capacity and journal pair, 1 remittance journal, 1 payout funding allocation and journal pair, and 3 provider lifecycle operations against the separate provider database. [Exact machine-readable result](phase3-local-check.json).

## Limits

- `--quiescent` is an operator assertion; the two databases do not provide a shared atomic snapshot. Provider comparisons without that assertion are marked INCONCLUSIVE.
- Unknown refund/payout outcomes retain their reservations and support manual original-provider recheck. Automatic recovery workers, outbox publication and signed webhooks are Phase 4.
- The default merchant credit limit is zero. Refunds after payout or without sufficient merchant payable are rejected before provider dispatch. Positive credit/prefund limits, offset accounting and a compensating correction approval workflow are not implemented.
- At the time of this Phase 3 run, settlement execution was manual. Daily/weekly/manual schedules were added later; see [Phase 9 verification](PHASE9.md).
- The live smoke covers one successful lifecycle. The disposable integration suite covers concurrent refunds and uncertain/failed refunds, but does not provide a large network throughput benchmark or full browser E2E coverage.

# Phase 8 local benchmark — 2026-12-10

## Method

These are synthetic local measurements, not production capacity claims. `scripts/benchmark-local.py` creates a fresh merchant and API key for each run, then starts pinned `grafana/k6:2.4.0` against an already running Compose stack. The published table was rerun on the patched Phase 8 backend images on 2026-12-11. Each workload used a 10-second constant-VU period, no explicit warm-up, and the same local Docker Desktop host (Darwin arm64, Docker Engine 29.10.1, 10 assigned CPUs, 8.32 GB assigned memory). PostgreSQL was `17.7-alpine`. The tests used the synthetic successful UPI instrument and 100,000 paise orders. Unique-payment iterations create an order and checkout session, then capture once; duplicate iterations replay an already captured payment key. Status-read iterations fetch the authenticated merchant overview.

The reported p50/p95/p99 values are **per HTTP request**, while iterations/s count complete workload iterations. One unique-payment iteration makes three HTTP requests. The runs did not use a production network, external provider or sustained duration. Other jobs were stopped for the final sequential 10- and 50-client unique-payment comparison. Raw [k6 summaries and console output](raw/) are preserved with the exact scripts in `tests/benchmarks/`.

| Workload | Clients | Completed iterations | Iterations/s | HTTP p50 | HTTP p95 | HTTP p99 | Failed checks |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Merchant overview reads | 10 | 48,422 | 4,841.00 | 1.71 ms | 3.97 ms | 6.38 ms | 0 |
| Duplicate captured-payment replay, isolated repeat | 10 | 22,384 | 2,237.54 | 4.27 ms | 6.82 ms | 9.13 ms | 0 |
| Unique order + checkout + payment | 10 | 2,049 | 204.26 | 3.50 ms | 50.69 ms | 69.69 ms | 0 |
| Unique order + checkout + payment | 50 | 2,323 | 85.92 | 48.37 ms | 166.13 ms | 212.47 ms | 0 |

The first observed bottleneck is in the unique-payment path: raising concurrency from 10 to 50 lowered completed iterations/s and raised p95 request latency from 50.69 to 166.13 ms. The final Prometheus observation window showed at most seven active Hikari connections, zero pending connections at scrape time and process CPU below 28%, so this run does **not** establish pool exhaustion or CPU saturation as the cause. Provider HTTP timing, database query/lock waits and worker contention need isolated profiling before changing pool sizes. The 50-client run had zero failed checks and zero HTTP failures. The shared database had accumulated prior synthetic workload, and the short windows make these numbers sensitive to background work.

The combined `make benchmark` duplicate-replay run saw 10 client-side 20-second timeouts (0.12% of 7,810 requests) after the overview-read burst. The k6 HTTP failure threshold remained below 1%, so the command exited zero, but those are failed correctness checks and are retained in the [sequence-run summary](raw/duplicate_payment_requests-10vu-10s-sequence.json) and log. The isolated repeat shown in the table had zero failures. The timing suggests cross-workload interference, but the precise cause is unproven. `make benchmark` now leaves a 10-second pause between workloads. No duplicate debit or journal was inferred from the HTTP result alone.

The independent checker returned **PASS for all 19 applicable checks** after writes stopped, including journal balance, capture allocation, provider debit matching and tenant isolation. [Raw invariant result](raw/financial-invariants.json).

## Repeat and limits

Run `make benchmark` for the three 10-client workloads, or `python3 scripts/benchmark-local.py --workload unique_payments --vus 50 --duration-seconds 10` for the 50-client comparison. Results are written under ignored `.tools/benchmarks/`; review a run before copying it into versioned evidence. The current runs are short and single-host. They do not establish p99 under steady load, recovery behavior during provider degradation, or a production service-level objective. The laboratory's 1,000-request duplicate storm is separate correctness evidence.

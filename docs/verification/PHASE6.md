# Phase 6 reliability laboratory

The local laboratory is a CLI runner in `experiments/lab.py`. It creates a uniquely named Compose project with independent PostgreSQL volumes for the gateway and three providers, Redis, Kafka, gateway, provider simulators, and a synthetic merchant webhook receiver. It never mounts the Docker socket into an application container. The gateway's HTTP lab receiver allowlist is off by default and set only by the isolated runner. Public deployments retain the normal HTTPS destination policy.

Run a single scenario:

```sh
make build
python3 experiments/lab.py --scenario lost_provider_response --seed 7 --count 1
```

Run the 15 mandatory scenarios, network fault case, and differential comparison:

```sh
make experiment
```

Replay a saved scenario with `python3 experiments/lab.py --replay experiments/reports/<run-id>.json`. The runner accepts only predefined scenarios and the saved bounded seed/count.

Reports are written as JSON and Markdown under `experiments/reports/`. These append-only, run-ID-named artifacts and suite indexes are the laboratory equivalent of experiment definition/run/fault/invariant/artifact tables: experiment databases are intentionally disposable, while reports survive project teardown. Each report records a reproducible configuration, isolated Compose project, UTC timeline, actual metrics, and 12 named financial checks from the independent read-only checker. A suite index lists all scenario results. A scenario is PASS only if its own assertions and the independent checker pass. Checks with no applicable records remain NOT_APPLICABLE. Cross-database verification runs after the scenario reaches quiescence; each database snapshot is internally consistent, but there is no distributed snapshot transaction.

Safety controls: scenario names are allowlisted; counts are bounded to 1–1000; destructive faults are limited to the new lab project; default cleanup removes that project's containers and volumes. Ctrl-C initiates cleanup. If a run must be stopped from another terminal, use `python3 experiments/lab.py --stop-project paysentinel_lab_<10-hex-character-id>`. Only names matching that isolated-project pattern are accepted. `--keep` preserves a lab project for debugging and requires later explicit cleanup.

The defective reference is a separate SQLite implementation in `experiments/defective_reference.py`. It deliberately uses a read-check-write race, lacks refund reservation, and omits a capture outbox event. The differential run executes the same bounded payment/refund workload against it and PaySentinel, then computes violations from actual records. No unsafe mode is introduced into the gateway.

The local lab is synthetic. The 1,000-request CLI storm first establishes a captured payment, then submits 1,000 duplicate-key requests through 64 concurrent HTTP workers and reports transport failures separately from financial safety. The existing Testcontainers integration test also runs 1,000 simultaneous virtual-thread requests. The lab also includes a pinned [Toxiproxy 2.13.0 sidecar](https://github.com/Shopify/toxiproxy/pkgs/container/toxiproxy) for network latency and interruption on the Alpha provider path; its control API is bound to a random loopback port.

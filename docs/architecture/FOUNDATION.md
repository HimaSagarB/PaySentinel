# Phase 0 architecture

## Central problem

An external debit can commit while its response disappears. Retrying as a new payment risks a duplicate debit; declaring failure loses financial truth. PaySentinel must preserve uncertain outcomes, resolve the original operation and update its own accounting once. Independent provider records provide evidence beyond API responses.

## Boundaries and stack

Core: Java 21, Spring Boot 3.5.16, Maven 3.9.11, Spring Web/Security/Data JPA/JDBC/Validation, Flyway and PostgreSQL 17.7. Frontend: React 19.3.1, TypeScript 6.0.3, Vite 8.4.1, Tailwind 4.3.5, TanStack Query 5.108.6 and Lucide 1.88.0. Redis 7.4.12 is present but no feature depends on it yet. Full exact frontend versions are in package.json and package-lock.json; backend transitive versions are controlled by the Spring Boot BOM.

Future components from the master specification: Resilience4j, Kafka KRaft, React Router, accessible component primitives, React Hook Form/Zod, Recharts, Micrometer/Prometheus/Grafana/OpenTelemetry/tracing, jqwik/Awaitility/Playwright/k6/Toxiproxy. Their versions will be selected and verified at introduction, rather than claiming an untested dependency matrix now.

Use a modular monolith. Only payment-core is an active Maven module in Phase 0. Empty service shells are deliberately not registered as executable services. Provider simulator, worker and laboratory directories describe their pending phase. JPA is available for ordinary persistence; critical operations will use explicit JDBC/SQL transactions. Enforced cross-module boundaries are pending before orchestration expands.

## Runtime topology

The browser uses Vite's same-origin development proxy. The core connects to the gateway database. Provider Alpha will own a distinct database and credentials; the core may only call its API, never alter its rows. Later workers share core financial persistence through controlled module APIs. Kafka is introduced in Phase 4, after accounting is tested.

## Payment state model

| From | Permitted next states | Evidence |
| --- | --- | --- |
| CREATED | PROCESSING, CANCELLED | Local eligibility and version check |
| PROCESSING | AUTHORIZED, FAILED, UNKNOWN | Provider proof for authorization/failure; timeout yields UNKNOWN |
| AUTHORIZED | CAPTURE_PENDING | Local capture reservation |
| CAPTURE_PENDING | CAPTURED, FAILED, UNKNOWN | Definitive provider proof for capture/failure |
| UNKNOWN | AUTHORIZED, CAPTURED, FAILED | Definitive status from original provider |
| CAPTURED, FAILED, CANCELLED | none | Terminal within payment lifecycle |

A definitive capture failure terminates that attempt. Another attempt requires order eligibility and provider evidence that no chargeable authorization remains; that orchestration is not implemented yet. Refund and settlement states remain separate. Duplicate observations are handled by version/idempotency logic rather than making a self-transition.

```mermaid
stateDiagram-v2
    [*] --> CREATED
    CREATED --> PROCESSING
    CREATED --> CANCELLED
    PROCESSING --> AUTHORIZED
    PROCESSING --> FAILED
    PROCESSING --> UNKNOWN
    AUTHORIZED --> CAPTURE_PENDING
    CAPTURE_PENDING --> CAPTURED
    CAPTURE_PENDING --> FAILED
    CAPTURE_PENDING --> UNKNOWN
    UNKNOWN --> AUTHORIZED
    UNKNOWN --> CAPTURED
    UNKNOWN --> FAILED
```

The pure Java transition primitive exists and is unit tested. Persistence transitions, provider evidence validation, automatic history and atomic capture posting are pending. The schema has state CHECK constraints and a partial unique index preventing overlapping chargeable payments, including UNKNOWN; it does not yet enforce the entire transition matrix.

## Transaction design for forthcoming phases

1. In a short READ COMMITTED transaction, reserve merchant/scope/idempotency key using an atomic insert with uniqueness; lock the order and reserve the operation plus stable provider operation key.
2. Commit before making provider calls. Never hold a database transaction or row lock over a network wait.
3. In another short transaction, lock/revalidate payment and order versions, apply evidence, post a balanced journal and insert the outbox event atomically.
4. Recovery leases and queries the original provider. Unknown outcomes block new chargeable attempts.

Lock order: merchant financial position, order, payment, refund/settlement reservation, accounts sorted by ID. Review this order as concrete operations are introduced. Deadlock/serialization retries must be bounded and reuse operation identifiers.

## Initial API surface

Only GET /actuator/health and its readiness/liveness paths are public. Readiness includes a real PostgreSQL connectivity check; liveness does not depend on database health. Other paths are denied. No merchant endpoints or auth bypass exists. No credential-generating default user is configured. Financial and engineering APIs will require tenant-aware authorization and role checks when added.

## Acceptance and sequencing

Phase 0 acceptance requires real backend startup, frontend startup, PostgreSQL readiness, successful Flyway migration and initial tests. Phase 1 begins only after all are verified. Phase 2 proves accounting/idempotency/concurrency before Kafka. The status tracker records evidence and every subsequent phase.

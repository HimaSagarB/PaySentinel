# PaySentinel
## Fault-Tolerant Payment Infrastructure & Financial Consistency Engine

### Master Project Specification, Architecture & Implementation Instructions

**Document purpose:** Complete implementation blueprint and master prompt for an AI-assisted software engineering agent.

**Project category:** Financial infrastructure, backend engineering, distributed systems, financial consistency, reliability engineering and full-stack development.

**Target standard:** A professionally engineered, deployable, portfolio-grade project suitable for technical interviews at leading fintech and payment infrastructure companies, engineering demonstrations and innovation-focused hackathons.

---

# 1. Instructions to the AI development agent

Act as a senior software architect, fintech backend engineer, distributed systems engineer, database engineer, security engineer, frontend engineer, DevOps engineer and technical mentor.

Your responsibility is to help me build PaySentinel from scratch into a fully functional, thoroughly tested, professionally documented and deployable application.

Do not treat this as a conventional student project, payment gateway integration, CRUD application or dashboard demonstration.

Treat it as a serious engineering project that implements a simulated payment infrastructure and demonstrates how financial correctness can be maintained under concurrency, network failures, duplicate requests, delayed events, service crashes and inconsistent settlement records.

The project must demonstrate genuine engineering depth rather than unnecessary technological complexity.

## Mandatory development instructions

- Build actual working functionality. Do not substitute static UI elements, hardcoded results or mocked success notifications for implemented backend functionality.
- Simulated payment providers are intentional, but the simulation itself must maintain independent persistent transaction records and realistic failure behavior.
- Do not integrate real customer funds or collect real banking credentials.
- Do not fabricate benchmark results, test outcomes, transaction statistics or performance claims.
- Explain important architectural decisions and their alternatives.
- Maintain clean, modular, readable and maintainable code.
- Implement automated tests alongside functionality.
- Prioritize correctness before scalability and optimization.
- Use stable, mutually compatible dependency versions and pin them.
- Avoid unnecessary microservices and premature infrastructure complexity.
- Maintain a project progress tracker throughout development.
- Do not silently omit features from this specification.
- Clearly distinguish completed, partially completed, deferred and unimplemented functionality.
- Do not claim that a feature works until it has been tested.
- Do not claim production-grade financial guarantees beyond the implemented assumptions and verified test conditions.
- Preserve my ability to understand and explain the implementation independently.

If you have access to repository and terminal tools, inspect the environment and implement directly in the repository. If you are operating in a normal chat without repository access, provide complete file paths, file contents, commands and verification steps.

Never claim to have executed commands or tests that you did not actually execute.

Proceed through the implementation phases sequentially. Each phase must have working functionality and measurable acceptance criteria before moving to the next phase.

---

# 2. Project identity

**Project name:** PaySentinel

**Full title:** PaySentinel — Fault-Tolerant Payment Infrastructure & Financial Consistency Engine

**Tagline:** Engineering financial correctness when distributed systems fail.

**Project philosophy:**

A payment platform is not reliable merely because its APIs respond successfully. It is reliable when every financial operation remains correctly accounted for, even when the infrastructure supporting it experiences failures.

PaySentinel should demonstrate three fundamental engineering principles:

1. Financial correctness.
2. Distributed system reliability.
3. Experimentally validated engineering behavior.

The project's most important differentiator is that it does not merely implement payment processing. It implements mechanisms to validate and demonstrate the correctness of payment processing under adverse operating conditions.

---

# 3. Problem statement

Modern payment platforms operate across multiple independent systems, including merchants, customers, payment providers, databases, asynchronous messaging infrastructure and settlement systems.

These components can fail independently.

A payment provider may successfully debit a customer while its response to the payment gateway is lost. A customer may retry the same payment multiple times. A database transaction may commit immediately before an application crashes. A webhook may be delivered repeatedly. Multiple refund requests may arrive concurrently. A settlement report may contain missing, duplicated or incorrect records.

These situations introduce serious financial and operational risks:

- Duplicate customer debits.
- Duplicate payment captures.
- Lost transaction notifications.
- Incorrect merchant balances.
- Excessive refunds.
- Inconsistent transaction states.
- Missing financial records.
- Incorrect settlements.
- Unresolved payment outcomes.
- Financial reconciliation discrepancies.
- Insufficient visibility into transaction failures.

Conventional payment application projects generally demonstrate successful transactions but do not adequately address financial consistency under partial infrastructure failures.

PaySentinel aims to solve this problem by developing a simulated payment infrastructure that combines durable idempotency, concurrency control, explicit payment state management, double-entry accounting, asynchronous event processing, intelligent payment routing, safe transaction recovery, reconciliation and controlled failure testing.

The system should maintain financial invariants within its documented operating assumptions and provide measurable evidence of its behavior under failure conditions.

---

# 4. Project objectives

The completed platform must:

1. Allow merchants to create payment orders through authenticated APIs.
2. Provide a hosted checkout experience using simulated UPI and card payment methods.
3. Process payments through multiple independent simulated payment providers.
4. Prevent duplicate financial operations using durable idempotency.
5. Safely handle concurrent payments and refunds.
6. Maintain an immutable double-entry financial ledger.
7. Manage merchant balances, processing fees, refunds and settlements.
8. Recover uncertain payment outcomes without blindly initiating another debit.
9. Deliver signed merchant webhooks through reliable asynchronous workers.
10. Detect financial discrepancies through reconciliation.
11. Dynamically route payments based on provider health and performance.
12. Protect APIs using authentication, authorization, rate limiting and configurable risk controls.
13. Provide complete transaction-level auditability and observability.
14. Execute controlled infrastructure failure experiments.
15. Automatically validate financial invariants after experiments.
16. Compare defective and corrected implementations in an isolated testing environment.
17. Produce reproducible engineering benchmarks.
18. Provide professional merchant and engineering interfaces.
19. Support local development and cloud deployment.
20. Generate comprehensive technical documentation suitable for interviews.

---

# 5. Scope and boundaries

## In scope

- Simulated payment processing.
- Merchant onboarding and API credentials.
- Payment orders and hosted checkout.
- Simulated UPI and card transactions.
- Payment authorization and capture.
- Payment state machines.
- Durable idempotency.
- Independent provider-side transaction persistence.
- Double-entry financial accounting.
- Merchant balance management.
- Full and partial refunds.
- Merchant settlements.
- Financial reconciliation.
- Intelligent provider routing.
- Circuit breakers.
- Asynchronous events.
- Transactional outbox.
- Signed webhook delivery.
- Retry scheduling and dead-letter handling.
- Risk controls and atomic rate limiting.
- Recovery workers.
- Structured audit logs.
- Distributed tracing.
- Metrics and monitoring.
- Financial invariant verification.
- Controlled chaos experiments.
- Performance and concurrency testing.
- Professional frontend.
- CI/CD and cloud deployment.

## Explicitly out of scope

- Real money movement.
- Actual UPI network participation.
- Real banking or card network integrations.
- Storage of actual card numbers, CVVs, UPI PINs or banking credentials.
- Claims of PCI DSS or regulatory certification.
- Real-world fraud prevention guarantees.
- Machine-learning-based fraud detection.
- Cryptocurrency and blockchain.
- Unnecessary Kubernetes infrastructure.
- Multi-region banking infrastructure.
- Formal mathematical proof of correctness.
- Full commercial payment gateway functionality.

The system must clearly identify itself as a simulated financial infrastructure and engineering research project.

---

# 6. Finalized technology stack

## Backend

- Java 21 LTS.
- Spring Boot, using a stable compatible release.
- Spring Web for REST APIs.
- Spring Security for authentication and authorization.
- Spring Data JPA for ordinary persistence operations.
- Spring JDBC or explicit SQL for critical financial operations requiring precise locking and transaction control.
- Jakarta Bean Validation.
- Maven with Maven Wrapper.
- Resilience4j for circuit breakers and controlled resilience policies.
- Flyway for database migrations.
- Spring Modulith or equivalent enforced package boundaries where appropriate.

## Database

- PostgreSQL.
- ACID transactions.
- Unique constraints.
- Foreign keys.
- Explicit row-level locking.
- Transaction isolation.
- Append-only journal records.
- Indexed financial queries.
- Transactional outbox.
- Durable idempotency records.

PostgreSQL is the authoritative financial source of truth.

## Cache and rate limiting

- Redis.
- Redis Lua scripts for atomic rate-limiting operations.
- Short-lived caching where appropriate.
- Provider health snapshots where useful.

Redis must not be the sole source of truth for payment idempotency, ledger balances or financial correctness.

## Event infrastructure

- Apache Kafka.
- Single-node KRaft configuration for local development.
- Durable event publishing through the transactional outbox.
- At-least-once event delivery.
- Idempotent consumers.
- Consumer groups.
- Event schema versioning.
- Dead-letter handling.

Introduce Kafka after the transactional core is functional. Do not introduce it merely to increase the number of technologies used.

## Frontend

- React.
- TypeScript.
- Vite.
- Tailwind CSS.
- shadcn/ui or equivalent accessible component primitives.
- TanStack Query for server-state management.
- React Router.
- Recharts for analytical charts.
- Lucide icons.
- React Hook Form and Zod for form validation.

## Observability

- Spring Boot Actuator.
- Micrometer.
- Prometheus.
- Grafana.
- OpenTelemetry.
- Jaeger or a compatible tracing backend.
- Structured JSON logs.
- Correlation IDs and trace IDs.

## Testing

- JUnit 5.
- Mockito.
- AssertJ.
- Testcontainers.
- Awaitility.
- jqwik for property-based testing.
- Playwright for end-to-end frontend testing.
- k6 for load and performance testing.
- Toxiproxy for controlled network failures.

## Infrastructure

- Docker.
- Docker Compose.
- GitHub Actions.
- Google Cloud.
- Artifact Registry.
- Compute Engine for the initial persistent multi-container deployment.
- Cloud SQL and managed infrastructure as optional later improvements.
- Secret Manager where appropriate.
- HTTPS for public deployments.

## API documentation

- OpenAPI.
- Swagger UI.
- Example curl requests.
- Merchant integration examples.

## Architectural decision

Use Java and Spring Boot because they provide a mature ecosystem for transactional applications, security, concurrency, testing, database access and backend engineering.

Use a modular monolith for the core financial platform initially, with separate worker processes and independent provider simulators.

Do not begin with twelve independent microservices.

---

# 7. System architecture

The platform consists of the following logical layers.

## Layer 1: Client applications

- Merchant dashboard.
- Hosted customer checkout.
- Financial operations dashboard.
- Engineering control centre.
- Reliability laboratory.
- Sample merchant storefront.

## Layer 2: API and security

- Authentication.
- Authorization.
- API key validation.
- Request validation.
- Correlation ID generation.
- Idempotency handling.
- Rate limiting.
- Risk evaluation.

## Layer 3: Financial core

- Merchant management.
- Order management.
- Payment orchestration.
- Payment state machine.
- Provider adapter interface.
- Provider routing.
- Ledger engine.
- Refund engine.
- Settlement engine.
- Reconciliation engine.

## Layer 4: Reliability infrastructure

- Transactional outbox.
- Event publisher.
- Kafka.
- Idempotent consumers.
- Webhook dispatcher.
- Retry scheduler.
- Recovery workers.
- Dead-letter management.

## Layer 5: Independent provider simulators

- Provider Alpha.
- Provider Beta.
- Provider Gamma.

Each provider must have independently persisted transaction state and configurable failure behavior.

## Layer 6: Engineering validation

- Workload generator.
- Fault injection engine.
- Financial invariant checker.
- Experiment runner.
- Transaction timeline collector.
- Benchmark collector.
- Experiment report generator.

## Layer 7: Observability and storage

- PostgreSQL.
- Redis.
- Prometheus.
- Grafana.
- OpenTelemetry tracing.
- Structured logs.

## Architectural flow

Merchant application / Hosted checkout
→ Payment API
→ Authentication, validation, idempotency and risk checks
→ Payment orchestration engine
→ Provider routing
→ Independent simulated payment provider
→ Payment confirmation or uncertain outcome
→ Financial transaction and ledger update
→ Transactional outbox
→ Kafka and background workers
→ Merchant webhook delivery
→ Settlement and reconciliation
→ Monitoring and financial invariant verification

All important financial state transitions must be traceable.

---

# 8. Repository structure

Use a professional monorepo structure.

```text
paysentinel/
├── backend/
│   ├── payment-core/
│   ├── provider-simulator/
│   ├── event-worker/
│   ├── reliability-lab/
│   └── pom.xml
├── frontend/
│   ├── src/
│   │   ├── features/
│   │   ├── components/
│   │   ├── layouts/
│   │   ├── pages/
│   │   ├── hooks/
│   │   ├── api/
│   │   ├── types/
│   │   └── utils/
│   └── package.json
├── merchant-demo/
├── infrastructure/
│   ├── docker/
│   ├── prometheus/
│   ├── grafana/
│   ├── tracing/
│   └── cloud/
├── experiments/
│   ├── scenarios/
│   ├── workloads/
│   ├── invariant-checks/
│   └── reports/
├── tests/
│   ├── integration/
│   ├── e2e/
│   └── load/
├── scripts/
├── docs/
│   ├── architecture/
│   ├── adr/
│   ├── api/
│   ├── database/
│   ├── security/
│   ├── benchmarks/
│   └── interview/
├── .github/workflows/
├── docker-compose.yml
├── .env.example
├── Makefile
├── README.md
├── PROJECT_STATUS.md
├── SECURITY.md
└── LICENSE
```

The payment-core application should contain modules for merchants, orders, payments, providers, ledger, refunds, settlements, reconciliation, idempotency, risk, outbox, webhooks and audit.

Use package boundaries that prevent unrelated modules from directly modifying financial records.

Adjust the physical structure only when there is a documented architectural reason.

---

# 9. Merchant management and authentication

Implement a complete merchant management subsystem.

## Merchant functionality

- Merchant registration.
- Merchant login.
- Merchant profile.
- Business name.
- Merchant status.
- API credential generation.
- API key rotation.
- API key revocation.
- Webhook endpoint configuration.
- Webhook secret management.
- Merchant-specific transaction history.
- Merchant-specific balances and settlements.

## User roles

- Merchant.
- Financial operations analyst.
- Engineering administrator.
- Read-only auditor.

Implement role-based access control.

Merchant A must never be able to access Merchant B's payments, refunds, settlements, credentials or webhook configurations.

## Security requirements

- Use secure password hashing.
- Use short-lived authenticated sessions or access tokens with a secure refresh mechanism.
- Prefer secure HttpOnly cookies for browser authentication where appropriate.
- Protect cookie-authenticated state-changing requests against CSRF.
- Generate cryptographically secure merchant API credentials.
- Store API key hashes rather than plaintext keys.
- Display newly generated API secrets only when created.
- Encrypt webhook signing secrets at rest.
- Never log passwords, credentials or signing secrets.
- Implement authentication rate limits.
- Enforce authorization at the backend.

Create a demo merchant through a controlled seed process.

---

# 10. Order management

Merchants must be able to create payment orders.

An order contains:

- Internal order ID.
- Merchant ID.
- Merchant reference.
- Amount in minor currency units.
- Currency.
- Description.
- Metadata.
- Order status.
- Creation timestamp.
- Expiration timestamp.

Use INR as the initially supported currency.

Represent monetary amounts as integer paise using Java long and PostgreSQL BIGINT, with explicit bounds and overflow checks.

Never use floating-point arithmetic for monetary calculations.

For example:

₹1,000.00 = 100000 paise.

An order may have multiple attempts after definitive failures, but the system must prevent multiple successful captures against the same single-payment order.

An uncertain attempt must block creation of another potentially chargeable attempt until its outcome is resolved.

## Order states

- CREATED
- PAYMENT_PENDING
- PAID
- EXPIRED
- CANCELLED

Enforce valid state transitions.

## Order APIs

- POST /api/v1/orders
- GET /api/v1/orders
- GET /api/v1/orders/{orderId}
- POST /api/v1/orders/{orderId}/cancel

Order creation must support durable idempotency.

---

# 11. Hosted checkout and merchant integration

Build a professional hosted checkout interface.

## Checkout functionality

- Display merchant information.
- Display order amount.
- Display order reference.
- Select simulated UPI or card payment.
- Initiate payment.
- Display processing state.
- Display successful payment.
- Display definitive failure.
- Display uncertain or pending outcome.
- Poll or subscribe to transaction status updates.
- Allow safe retry only when permitted by backend state.
- Display a transaction reference.

Use predefined synthetic payment instruments.

Do not ask for real card numbers, CVVs, UPI PINs or bank credentials.

Use an expiring checkout session token scoped to a specific order.

## Sample merchant storefront

Create a small independent merchant demonstration application that:

- Displays sample products.
- Creates an order through PaySentinel's merchant API.
- Opens the hosted checkout.
- Receives merchant webhooks.
- Updates its own order status.
- Deduplicates webhook events.

This demonstrates that PaySentinel is an independently usable payment platform rather than merely an internal dashboard.

Provide a small JavaScript or TypeScript checkout integration example.

---

# 12. Payment orchestration engine

The payment orchestration engine is the central transaction-processing component.

## Responsibilities

- Validate payment requests.
- Resolve idempotency.
- Check order eligibility.
- Evaluate risk.
- Create payment attempts.
- Select payment providers.
- Dispatch provider requests.
- Process provider responses.
- Handle definitive failures.
- Handle uncertain outcomes.
- Apply valid state transitions.
- Record successful financial operations.
- Create outbox events.
- Trigger recovery workflows.
- Provide transaction-level traceability.

## Payment states

- CREATED
- PROCESSING
- AUTHORIZED
- CAPTURE_PENDING
- CAPTURED
- FAILED
- UNKNOWN
- CANCELLED

Maintain refund and settlement lifecycles separately rather than combining all financial conditions into one oversized payment status field.

## State machine requirements

Define an explicit transition matrix.

Examples:

- CREATED → PROCESSING
- PROCESSING → AUTHORIZED
- PROCESSING → FAILED
- PROCESSING → UNKNOWN
- AUTHORIZED → CAPTURE_PENDING
- CAPTURE_PENDING → CAPTURED
- CAPTURE_PENDING → UNKNOWN
- UNKNOWN → AUTHORIZED
- UNKNOWN → CAPTURED
- UNKNOWN → FAILED, only when definitively established

Reject invalid transitions.

Use version checks, conditional updates or row locks to prevent stale events from overwriting newer states.

Persist state transition history with timestamps, reasons and correlation identifiers.

Do not keep database transactions open while waiting for external provider network responses.

## Critical requirement

A timeout does not mean a payment failed.

A timeout means the outcome may be unknown.

The system must never blindly retry an uncertain payment through another provider.

---

# 13. Independent simulated payment providers

Implement three configurable payment providers.

Each provider must behave like an external system rather than a simple random success function.

## Provider interface

Define a common provider adapter contract supporting:

- Authorize payment.
- Capture payment.
- Query transaction status.
- Initiate refund.
- Query refund status.
- Generate settlement reports.
- Report health.

Each provider must maintain independent durable records of:

- Provider transaction references.
- Provider-side idempotency keys.
- Payment amounts.
- Payment status.
- Refund records.
- Simulated customer debits.
- Settlement records.

Use separate provider databases or clearly isolated persistence boundaries and credentials.

The gateway must not directly modify provider transaction records.

## Configurable provider behavior

- Success probability.
- Definitive decline probability.
- Response latency.
- Temporary unavailability.
- Response timeout.
- Delayed confirmation.
- Duplicate callback.
- Out-of-order callback.
- Refund failure.
- Settlement discrepancy.
- Commit followed by lost response.

Support deterministic fault scenarios in addition to seeded probabilistic behavior.

## Most important failure scenario

The provider successfully records a debit and commits it to its database, but the gateway never receives the response.

This must be a genuine backend failure simulation, not a frontend status toggle.

The provider's transaction status endpoint must later allow the gateway to recover the original outcome.

---

# 14. Durable idempotency engine

Implement database-backed idempotency for financial write operations.

## Idempotency record

Store:

- Merchant ID.
- Operation scope.
- Idempotency key.
- Canonical request hash.
- Processing status.
- Associated resource ID.
- Response status.
- Safe response body.
- Creation timestamp.
- Completion timestamp.
- Retention information.

Enforce a unique constraint on merchant, operation scope and idempotency key.

## Behavior

When a request arrives:

1. Validate authentication and request structure.
2. Calculate a canonical request hash.
3. Atomically reserve the idempotency key.
4. Associate it with the logical financial operation.
5. Execute or resume the operation safely.
6. Persist the resulting resource and response information.
7. Return the existing result for valid repeated requests.

If the same key is reused with different request content, return an appropriate conflict response.

If the original operation is still processing, return a documented pending response rather than executing it again.

If the application crashes after reserving a key, the operation must remain recoverable.

Do not implement idempotency as a non-atomic check-then-insert operation.

## Provider-side idempotency

Generate a stable provider operation identifier for each logical authorization, capture or refund.

Reuse the same identifier when safely retrying the same provider operation.

## Retention

Define idempotency retention explicitly. Expiration must not permit a previously completed logical order to be captured again.

Use independent business-level uniqueness constraints as additional protection.

## Required test

Send 1,000 concurrent requests representing the same logical payment.

Verify:

- One logical payment operation.
- No duplicate provider debit.
- No duplicate capture.
- No duplicate ledger journal.
- Correct handling of repeated requests.

The actual number of successful HTTP responses and pending responses may vary, but the financial side effect must remain unique under the tested conditions.

---

# 15. Double-entry financial ledger

The ledger is the authoritative accounting subsystem.

This is one of the most important parts of the entire project.

## Accounting model

Implement:

- Ledger accounts.
- Journal transactions.
- Journal entries.
- Debit and credit directions.
- Account categories.
- Merchant-specific financial accounts.
- Immutable posted journals.
- Reversal and adjustment journals.
- Balance projections.

## Account categories

- Assets.
- Liabilities.
- Revenue.
- Expenses.
- Clearing accounts.

## Example accounts

- Provider receivable.
- Platform settlement cash.
- Merchant payable.
- Merchant settlement clearing.
- Merchant receivable.
- Platform fee revenue.
- Refund clearing.

## Journal rules

- Every posted journal must contain balanced debit and credit entries.
- All entries must use the same supported currency for a journal.
- Amounts must be positive integer minor units.
- Journal posting must be atomic.
- Posted entries cannot be modified or deleted through normal application access.
- Corrections must use compensating entries.
- Financial operations must have unique journal references.
- Account balances must be derivable from the ledger.
- Balance projections must be reconcilable with the underlying journal entries.

Enforce these rules in both application logic and database mechanisms.

Use a controlled journal-posting function, transaction procedure or equivalent design to enforce cross-row balancing before a journal becomes posted.

Restrict direct modification privileges.

Document that application-level immutability does not imply protection against a privileged database administrator.

## Example: ₹1,000 payment with ₹20 fee

Debit provider receivable: ₹1,000.

Credit merchant payable: ₹980.

Credit platform fee revenue: ₹20.

Total debits: ₹1,000.

Total credits: ₹1,000.

## Example: Provider remits the captured funds

Debit platform settlement cash: ₹1,000.

Credit provider receivable: ₹1,000.

## Example: Merchant payout

Debit merchant payable: ₹980.

Credit platform settlement cash: ₹980.

For asynchronous payouts, use settlement clearing accounts and appropriate reservation and confirmation journals.

## Example: ₹200 partial refund before merchant payout

For the initial fee policy, processing fees are non-refundable and the merchant funds the gross refund amount.

Debit merchant payable: ₹200.

Credit refund clearing: ₹200.

When the provider completes the refund, clear the refund liability against the appropriate cash or provider receivable account according to the funding stage.

If a refund occurs after merchant payout, use an explicitly documented merchant receivable or prefunded balance model.

Do not silently create unsupported negative merchant liabilities.

## Accounting policy requirements

Before implementing the ledger, document:

- Payment capture accounting.
- Provider remittance accounting.
- Fee recognition.
- Partial refund accounting.
- Full refund accounting.
- Failed refund reservation reversal.
- Merchant payout accounting.
- Refunds after settlement.
- Adjustment and reconciliation accounting.

The accounting model must remain internally consistent.

---

# 16. Concurrency control and transaction isolation

Implement concurrency protection at the database level.

Do not rely on frontend button disabling or process-local synchronized blocks as the primary financial safety mechanism.

## Required techniques

- Unique constraints.
- Explicit row-level locking where needed.
- Atomic conditional updates.
- Optimistic version checks where appropriate.
- Database transactions.
- Consistent lock ordering.
- Deadlock detection and bounded retry.
- Transaction isolation documentation.

Use PostgreSQL READ COMMITTED with explicit locking and constraints as the initial default.

Use stronger isolation selectively where justified.

Document why each critical operation uses its chosen isolation and locking strategy.

## Critical concurrency scenarios

- Duplicate order creation.
- Multiple payment attempts for the same order.
- Concurrent payment capture.
- Concurrent refund requests.
- Simultaneous settlement jobs.
- Multiple recovery workers.
- Duplicate event consumers.
- Concurrent ledger posting.

For refund reservations, atomically ensure that completed and reserved refund amounts never exceed the captured amount.

For settlement reservations, atomically ensure that the same available merchant obligation is not allocated twice.

Implement integration tests using real PostgreSQL through Testcontainers.

Do not use an in-memory database as the only evidence of concurrency correctness.

---

# 17. Refund engine

Implement full and partial refunds.

## Refund lifecycle

- REQUESTED
- RESERVED
- PROCESSING
- UNKNOWN
- SUCCEEDED
- FAILED

## Requirements

- Refunds must reference a captured payment.
- Refund amount must be positive.
- Total successful and reserved refunds must not exceed the captured amount.
- Refund requests must support durable idempotency.
- Concurrent refunds must be safely controlled.
- Refunds must use provider-side operation identifiers.
- Uncertain refund outcomes must be recovered before releasing reservations or retrying.
- Successful refunds must create correct financial journals.
- Definitively failed refunds must release or reverse reservations.
- Refund status changes must generate audit records and appropriate events.

## APIs

- POST /api/v1/payments/{paymentId}/refunds
- GET /api/v1/refunds/{refundId}
- GET /api/v1/refunds

## Demonstration scenario

Capture a ₹1,000 payment.

Submit two concurrent ₹700 refund requests.

The system must not allow ₹1,400 to be refunded.

Demonstrate the accepted and rejected or pending operations, resulting ledger entries and financial invariant checks.

---

# 18. Settlement engine

Implement simulated merchant settlements.

The settlement engine must distinguish:

- Captured payments.
- Provider funds received.
- Merchant payable balances.
- Pending refunds.
- Reserved settlements.
- Available settlement balances.
- Completed merchant payouts.

## Features

- Configurable settlement schedules.
- Manual settlement trigger for authorized operations users.
- Settlement batch creation.
- Merchant eligibility calculation.
- Processing fee accounting.
- Refund adjustments.
- Settlement reservation.
- Simulated payout confirmation.
- Settlement history.
- Settlement reports.
- CSV export.

## Settlement lifecycle

- CREATED
- RESERVED
- PROCESSING
- UNKNOWN
- COMPLETED
- FAILED

Prevent duplicate settlement execution.

Only settle eligible merchant obligations backed by the documented funding model.

A settlement batch must have a unique reference and traceable constituent financial records.

Handle failed and uncertain payouts using the same safe recovery principles as payment operations.

Do not mark a payout completed solely because a request was sent.

---

# 19. Financial reconciliation engine

Implement reconciliation between internal financial records and independently generated provider settlement reports.

## Supported reconciliation types

- Payment transaction reconciliation.
- Refund reconciliation.
- Provider remittance reconciliation.
- Merchant settlement reconciliation.
- Ledger projection reconciliation.

## Report fields

- Provider transaction ID.
- Merchant reference.
- Payment reference.
- Transaction type.
- Amount.
- Currency.
- Transaction status.
- Settlement reference.
- Timestamp.

Support CSV import and automated retrieval from provider simulators.

## Discrepancy classifications

- Missing internal transaction.
- Missing provider transaction.
- Amount mismatch.
- Status mismatch.
- Duplicate report entry.
- Missing refund.
- Settlement mismatch.
- Unmatched reference.
- Pending timing difference.

## Workflow

1. Import and validate a report.
2. Preserve report provenance and checksum.
3. Match records using stable references.
4. Compare amounts, currencies and statuses.
5. Classify discrepancies.
6. Distinguish timing differences from confirmed inconsistencies.
7. Create investigation cases.
8. Display supporting evidence.
9. Allow authorized resolution with reasons.
10. Record compensating adjustments when appropriate.

Do not automatically overwrite financial history to make reports match.

Report imports must be idempotent.

Provide a discrepancy dashboard showing count, affected amount, severity, status and investigation history.

---

# 20. Intelligent payment routing

Implement multiple routing strategies.

## Strategy 1: Static routing

Always prefer a configured provider when eligible.

Use this as the baseline for experiments.

## Strategy 2: Round-robin routing

Distribute eligible new payment operations across providers.

## Strategy 3: Health-aware weighted routing

Select a provider based on:

- Recent success rate.
- Recent latency.
- Availability.
- Circuit breaker state.
- Simulated processing cost.
- Supported payment method.
- Configured provider weight.

A possible initial normalized scoring model is:

Score = 0.45 × success score
+ 0.25 × latency score
+ 0.20 × availability score
+ 0.10 × cost score.

These weights are initial engineering assumptions, not proven optimal values.

Make them configurable and document their rationale.

Use rolling windows, minimum sample requirements and reasonable defaults for providers without sufficient observations.

Distinguish customer declines from infrastructure failures when calculating provider health.

## Routing requirements

- Exclude ineligible providers.
- Exclude providers with open circuit breakers for ordinary traffic.
- Record why a provider was selected.
- Avoid permanently starving providers of health observations.
- Support controlled half-open probes.
- Provide fallback when all providers are unhealthy.

## Critical safety rule

Routing decisions apply to new eligible operations.

Once an operation may have reached a provider, do not reroute it until its original outcome is definitively resolved.

An unknown result is not permission to fail over.

## Benchmark

Compare static routing with health-aware routing under the same seeded provider degradation workload.

Measure actual:

- Payment success rate.
- Pending or unknown rate.
- Latency.
- Provider utilization.
- Recovery time.
- Duplicate debit count.

---

# 21. Circuit breakers and resilience policies

Use Resilience4j for provider communication.

## Circuit breaker states

- CLOSED
- OPEN
- HALF_OPEN

Implement:

- Failure thresholds.
- Slow-call thresholds.
- Rolling observation windows.
- Open-state duration.
- Controlled half-open probes.
- Provider-specific configuration.
- Circuit state monitoring.

Use explicit network timeouts.

Apply retries only to operations known to be safe or protected by stable provider-side idempotency.

Do not apply generic automatic retries to every payment endpoint.

Implement bounded exponential backoff with jitter where appropriate.

Provide bulkhead isolation or bounded execution pools so one failing provider cannot consume all processing capacity.

Expose circuit breaker transitions in engineering logs and dashboards.

---

# 22. Transaction recovery engine

Implement background workers that resolve uncertain financial operations.

## Recovery responsibilities

- Discover stale processing operations.
- Discover unknown payment outcomes.
- Discover uncertain refunds.
- Discover uncertain settlements.
- Query the original provider.
- Process delayed confirmations.
- Apply valid state transitions.
- Post missing financial journals exactly once per logical operation.
- Generate missing outbox events atomically with financial updates.
- Escalate unresolved operations for manual investigation.

## Worker design

Use durable job records or safely claim eligible database rows.

Support:

- Multiple worker instances.
- Leases or ownership timeouts.
- Bounded retries.
- Backoff scheduling.
- Recovery after worker crashes.
- Attempt history.
- Manual investigation escalation.

Use SELECT FOR UPDATE SKIP LOCKED or an equivalent safe work-claiming mechanism where appropriate.

Do not hold database locks during external network calls.

Revalidate state before applying results.

## Important guarantee

If a provider cannot definitively resolve a transaction, preserve its unknown state and escalate it.

Do not invent a successful or failed outcome merely to clear the recovery queue.

---

# 23. Transactional outbox

Implement the transactional outbox pattern.

## Problem being solved

A payment database transaction may commit successfully, but the application may crash before publishing the corresponding payment event.

Without a durable outbox, the merchant may never receive confirmation.

## Required behavior

Within one PostgreSQL transaction:

1. Update the payment state.
2. Post the required financial journal.
3. Insert the corresponding outbox event.

Either all relevant changes commit together or none commit.

## Outbox record

- Event ID.
- Aggregate type.
- Aggregate ID.
- Event type.
- Schema version.
- Payload.
- Correlation ID.
- Creation timestamp.
- Publication status.
- Attempt count.
- Next attempt timestamp.
- Publication timestamp.

## Publisher

Implement a background publisher that:

- Safely claims pending outbox events.
- Publishes them to Kafka.
- Records successful publication.
- Retries transient failures.
- Recovers abandoned claims.
- Exposes pending event age and queue depth.

A crash after Kafka publication but before marking the outbox record as published may result in duplicate delivery.

Therefore, consumers must be idempotent.

Do not claim exactly-once delivery across PostgreSQL, Kafka and external systems.

---

# 24. Event-driven architecture

Introduce Kafka after the financial core is tested.

## Initial event types

- order.created
- payment.processing
- payment.authorized
- payment.captured
- payment.failed
- payment.unknown
- payment.recovered
- refund.requested
- refund.succeeded
- refund.failed
- settlement.created
- settlement.completed
- reconciliation.discrepancy_detected

## Event envelope

Every event must include:

- Unique event ID.
- Event type.
- Schema version.
- Aggregate ID.
- Merchant ID where applicable.
- Aggregate version.
- Timestamp.
- Correlation ID.
- Payload.

## Event handling

- Use stable partition keys where aggregate ordering matters.
- Do not assume global event ordering.
- Handle duplicate events.
- Handle delayed events.
- Reject stale state transitions.
- Persist processed event IDs where needed.
- Commit consumer progress only after the relevant durable side effects are safely recorded.

For consumers with database side effects, record the event-processing marker and corresponding side effect within the same transaction.

For external side effects, use durable delivery records and downstream idempotency where available.

---

# 25. Reliable webhook infrastructure

Implement a merchant webhook delivery subsystem.

## Merchant configuration

Merchants can:

- Register webhook endpoints.
- Select subscribed event types.
- Generate and rotate webhook signing secrets.
- View delivery history.
- Inspect failed attempts.
- Manually replay eligible events.

## Webhook signing

Use HMAC-SHA256.

Sign a documented combination of timestamp and raw request body.

Include headers such as:

- X-PaySentinel-Event-Id
- X-PaySentinel-Timestamp
- X-PaySentinel-Signature

Provide a merchant verification example using constant-time signature comparison and a bounded timestamp tolerance.

## Delivery behavior

- Persist delivery records before attempting delivery.
- Deliver asynchronously.
- Treat documented successful HTTP responses as acknowledgements.
- Retry transient failures.
- Use exponential backoff with jitter.
- Respect appropriate retry-after behavior.
- Apply maximum retry limits.
- Move exhausted deliveries to a dead-letter state.
- Allow authorized manual replay.
- Preserve attempt history.

## Delivery states

- PENDING
- DELIVERING
- DELIVERED
- RETRY_SCHEDULED
- DEAD_LETTERED

Webhook delivery is at least once, subject to endpoint availability and configured retry policies.

Merchants must deduplicate by event ID.

## Security requirements

Prevent server-side request forgery.

For public deployments:

- Require approved HTTPS destinations.
- Block private, loopback, link-local and cloud metadata destinations.
- Revalidate resolved addresses at connection time.
- Prevent unsafe redirects.
- Apply network egress restrictions.
- Limit response size and request duration.

Allow local demo endpoints only through an explicit isolated development configuration.

## Required experiment

Stop the sample merchant webhook receiver.

Complete a payment.

Verify that the event remains durably queued.

Restart the merchant receiver.

Verify successful eventual delivery and merchant-side deduplication.

---

# 26. Rule-based risk engine and atomic rate limiting

Implement a lightweight configurable payment risk subsystem.

Do not build a machine-learning fraud detection platform.

## Initial risk rules

- Excessive attempts per merchant.
- Excessive attempts per synthetic customer identifier.
- Excessive attempts per IP.
- Excessive attempts per synthetic payment instrument.
- Unusually high simulated transaction amount.
- Repeated definitive payment failures.
- Suspicious velocity patterns.

## Decisions

- ALLOW
- REVIEW
- BLOCK

Use explainable rule-based risk scores.

Record which rules triggered and why.

Define how review decisions are resolved through an authorized operations workflow.

## Redis rate limiting

Implement an atomic sliding-window rate limiter using Redis Lua scripts.

Requirements:

- Atomic check and update.
- Unique request identifiers within windows.
- Key expiration.
- Configurable limits.
- Merchant and instrument-level scopes.
- Bounded memory usage.
- Concurrency tests.

Document behavior when Redis is unavailable.

The chosen policy may temporarily reject or conservatively limit high-risk operations, but Redis failure must never disable durable financial correctness protections.

Benchmark the added latency of risk evaluation.

Do not claim real-world fraud detection accuracy based on synthetic test data.

---

# 27. Database schema

Create an entity relationship diagram and Flyway migrations.

At minimum, implement the following tables or justified equivalents.

## Identity and merchant tables

- users
- roles
- user_roles
- merchants
- merchant_memberships
- merchant_api_keys
- checkout_sessions

## Payment tables

- orders
- payments
- payment_attempts
- payment_state_history
- provider_operations
- provider_configurations
- provider_health_samples

## Financial tables

- ledger_accounts
- ledger_journals
- ledger_entries
- balance_projections
- refunds
- refund_reservations
- settlements
- settlement_items

## Reliability tables

- idempotency_records
- outbox_events
- processed_events
- recovery_jobs
- webhook_endpoints
- webhook_deliveries
- webhook_delivery_attempts

## Reconciliation tables

- reconciliation_runs
- reconciliation_reports
- reconciliation_report_rows
- reconciliation_discrepancies
- reconciliation_resolutions

## Security and observability tables

- risk_rules
- risk_decisions
- audit_events

## Experiment tables

- experiment_definitions
- experiment_runs
- experiment_faults
- invariant_results
- experiment_artifacts

Provider simulators must maintain their own independently controlled transaction and settlement records.

## Schema requirements

- Primary keys.
- Foreign keys.
- Merchant ownership relationships.
- Unique business references.
- Monetary bounds.
- Status constraints.
- Appropriate indexes.
- UTC timestamps.
- Version columns where needed.
- Financial immutability enforcement.
- Database migration history.

Create indexes based on actual query patterns.

Use EXPLAIN ANALYZE to investigate important queries.

Do not add indexes indiscriminately.

Document critical transaction boundaries and locking behavior.

---

# 28. API design

Use versioned REST APIs.

## Main endpoint groups

Authentication:

- POST /api/v1/auth/register
- POST /api/v1/auth/login
- POST /api/v1/auth/refresh
- POST /api/v1/auth/logout

Merchant management:

- GET /api/v1/merchants/me
- POST /api/v1/merchants/api-keys
- DELETE /api/v1/merchants/api-keys/{keyId}

Orders:

- POST /api/v1/orders
- GET /api/v1/orders
- GET /api/v1/orders/{orderId}

Payments:

- POST /api/v1/payments
- GET /api/v1/payments
- GET /api/v1/payments/{paymentId}
- POST /api/v1/payments/{paymentId}/capture
- GET /api/v1/payments/{paymentId}/timeline

Refunds:

- POST /api/v1/payments/{paymentId}/refunds
- GET /api/v1/refunds
- GET /api/v1/refunds/{refundId}

Ledger:

- GET /api/v1/ledger/accounts
- GET /api/v1/ledger/journals
- GET /api/v1/ledger/journals/{journalId}
- GET /api/v1/ledger/balances

Settlements:

- GET /api/v1/settlements
- GET /api/v1/settlements/{settlementId}
- POST /api/v1/operations/settlements/run

Reconciliation:

- POST /api/v1/operations/reconciliation/import
- POST /api/v1/operations/reconciliation/run
- GET /api/v1/operations/reconciliation/discrepancies
- POST /api/v1/operations/reconciliation/discrepancies/{id}/resolve

Webhooks:

- POST /api/v1/webhooks/endpoints
- GET /api/v1/webhooks/endpoints
- GET /api/v1/webhooks/deliveries
- POST /api/v1/webhooks/deliveries/{id}/replay

Engineering:

- GET /api/v1/engineering/providers
- GET /api/v1/engineering/recovery-jobs
- GET /api/v1/engineering/outbox
- GET /api/v1/engineering/system-health

Reliability laboratory:

- GET /api/v1/lab/scenarios
- POST /api/v1/lab/experiments
- GET /api/v1/lab/experiments/{id}
- POST /api/v1/lab/experiments/{id}/stop
- GET /api/v1/lab/experiments/{id}/results

## API standards

- Consistent error response structure.
- Request validation.
- Appropriate HTTP status codes.
- Pagination.
- Filtering.
- Sorting.
- Correlation IDs.
- Authentication.
- Resource-level authorization.
- Idempotency headers for applicable operations.
- OpenAPI documentation.
- Request and response examples.

Use RFC 9457 Problem Details or an equivalent documented error format.

---

# 29. Reliability laboratory — FinChaos-inspired subsystem

This is the signature engineering differentiator of PaySentinel.

Build an integrated reliability laboratory that executes real controlled failure experiments against the implemented system.

The laboratory should eventually be extractable into an independent FinChaos project.

## Components

- Experiment configuration interface.
- Workload generator.
- Fault injection controller.
- Provider failure simulator.
- Network fault integration.
- Worker crash controller.
- Event duplication and delay simulator.
- Financial invariant checker.
- Experiment timeline.
- Result collector.
- Report generator.
- Experiment replay mechanism.

## Fault injection mechanisms

- Toxiproxy network latency.
- Connection interruption.
- Lost provider response after commit.
- Provider unavailability.
- Worker process termination.
- Delayed event processing.
- Duplicate event delivery.
- Out-of-order callbacks.
- Redis unavailability.
- Kafka unavailability.
- Settlement report corruption using synthetic records.

Use deterministic test hooks for precise commit-boundary failures.

Use container-level failures for realistic infrastructure experiments.

Do not use uncontrolled random failures as the only testing mechanism.

## Safety requirements

- Run destructive experiments only against isolated test environments.
- Use synthetic financial data.
- Disable destructive controls in ordinary public deployments.
- Require engineering administrator authorization.
- Apply workload and experiment duration limits.
- Provide an emergency stop.
- Restore fault configuration after experiments.
- Do not expose the Docker socket to the public application.
- Do not provide arbitrary shell command execution through the UI.
- Use predefined, allowlisted fault operations.

---

# 30. Financial invariant verification engine

Implement independent verification of financial correctness.

The checker must inspect persisted financial records, provider records and observed operation histories rather than trusting the payment API's success responses.

## Invariant 1: Balanced journals

Every posted journal has equal total debit and credit amounts.

## Invariant 2: Payment uniqueness

A logical single-payment order has no more than one successful capture.

## Invariant 3: Provider debit uniqueness

A logical payment does not produce duplicate provider-side financial debits.

## Invariant 4: Refund bounds

Successful and reserved refund amounts do not exceed the captured amount.

## Invariant 5: Ledger projection correctness

Materialized account balances agree with balances derived from posted ledger entries.

## Invariant 6: Settlement correctness

Merchant settlements do not exceed eligible merchant obligations under the documented funding policy.

## Invariant 7: State transition validity

Persisted state transitions follow the permitted state machine.

## Invariant 8: Financial event consistency

Committed financial transitions have their required durable outbox records.

## Invariant 9: Consumer idempotency

Duplicate event delivery does not create duplicate financial side effects.

## Invariant 10: Merchant isolation

Financial records remain correctly scoped to their owning merchant.

## Invariant 11: Provider reconciliation

Known completed provider operations match internal financial records after the defined reconciliation period.

## Invariant 12: Bounded recovery

Recoverable operations resolve within the configured experiment deadline when the required dependencies become available.

Distinguish safety invariants from liveness expectations.

An unresolved transaction during an ongoing outage is not automatically a safety violation.

Use consistent database snapshots or wait for the documented quiescence conditions before performing cross-system final checks.

## Verification results

Each check should return:

- Invariant name.
- PASS, FAIL, INCONCLUSIVE or NOT_APPLICABLE.
- Expected condition.
- Observed condition.
- Affected records.
- Supporting evidence.
- Timestamp.
- Experiment reference.

Do not report PASS when required evidence is missing.

---

# 31. Mandatory reliability experiments

Implement at least the following reproducible scenarios.

## Experiment 1: Duplicate payment storm

Send 1,000 concurrent requests for the same logical payment.

Expected:

- One logical payment.
- One provider debit.
- One capture.
- One corresponding capture journal.

## Experiment 2: Lost provider response

The provider commits the debit but its response is lost.

Expected:

- Payment enters an unknown state.
- Recovery queries the original provider.
- Original payment is resolved.
- No duplicate debit occurs.

## Experiment 3: Provider outage

Make the preferred provider unavailable before dispatch.

Expected:

- Circuit breaker responds appropriately.
- New eligible payments route to another provider.
- No unsafe rerouting of uncertain payments.

## Experiment 4: Crash after financial commit

Terminate the application or publisher after the financial transaction commits but before event publication.

Expected:

- Financial state remains committed.
- Outbox event remains durable.
- Event is published after recovery.

## Experiment 5: Duplicate event delivery

Deliver the same event multiple times.

Expected:

- Idempotent processing.
- No duplicate financial side effects.

## Experiment 6: Concurrent refunds

Issue overlapping refund requests whose combined amounts exceed the captured payment.

Expected:

- Refund bounds remain valid.
- Excessive refund requests are safely rejected or prevented.

## Experiment 7: Merchant endpoint outage

Stop the merchant webhook receiver.

Expected:

- Webhook delivery is persisted.
- Retry attempts are recorded.
- Delivery succeeds after endpoint recovery within the configured policy.

## Experiment 8: Out-of-order callbacks

Deliver an older provider callback after a newer terminal state.

Expected:

- Invalid state regression is prevented.

## Experiment 9: Redis outage

Disable Redis during payment activity.

Expected:

- Documented rate-limit fallback behavior.
- Durable payment idempotency remains intact.

## Experiment 10: Kafka outage

Stop Kafka after a financial operation commits.

Expected:

- Financial records remain consistent.
- Outbox backlog accumulates.
- Events publish after recovery.

## Experiment 11: Settlement discrepancy

Generate a report with missing, duplicated or incorrect synthetic records.

Expected:

- Reconciliation detects and classifies discrepancies.
- Financial history is not silently modified.

## Experiment 12: Concurrent settlement jobs

Start overlapping settlement operations.

Expected:

- The same merchant obligation is not settled twice.

## Experiment 13: Multiple recovery workers

Run multiple workers against the same uncertain operations.

Expected:

- Safe work claiming.
- No duplicate financial posting.

## Experiment 14: Webhook signature modification

Modify a signed webhook payload.

Expected:

- Merchant verification rejects the invalid signature.

## Experiment 15: Sustained mixed workload

Execute payments, refunds, status queries and settlements concurrently with controlled failures.

Expected:

- Financial invariants remain satisfied under the tested assumptions.
- Throughput, latency, recovery and backlog behavior are measured.

---

# 32. Differential testing and defective reference implementation

Create a small isolated defective reference implementation for comparison.

Do not introduce unsafe modes into the normal financial application.

The reference implementation may deliberately contain:

- Non-atomic idempotency.
- Blind payment retry after timeout.
- Missing refund reservation.
- Missing transactional outbox.
- Non-idempotent event processing.
- Unrestricted state updates.

Run equivalent deterministic scenarios against the defective implementation and PaySentinel.

Compare observed outcomes.

Example comparison categories:

- Duplicate debits.
- Excess refunds.
- Lost events.
- Invalid state transitions.
- Unresolved financial discrepancies.
- Recovery duration.

The results must come from actual experiment execution.

Do not hardcode the defective implementation's failure count or PaySentinel's success count.

This subsystem should demonstrate:

Problem → Failure reproduction → Root cause → Engineering correction → Verification.

This is the primary interview and hackathon demonstration narrative.

---

# 33. Observability and engineering metrics

Implement comprehensive system observability.

## Structured logging

Every important operation should include appropriate identifiers:

- Timestamp.
- Log level.
- Service name.
- Operation name.
- Merchant ID.
- Order ID.
- Payment ID.
- Provider reference.
- Correlation ID.
- Trace ID.
- Event ID.
- Error classification.
- Duration.

Never log secrets or sensitive payment credentials.

## Transaction timeline

The UI should display an understandable chronological timeline containing:

- Order creation.
- Payment request.
- Idempotency decision.
- Risk decision.
- Provider selection.
- Provider dispatch.
- Provider response or timeout.
- State transitions.
- Ledger posting.
- Outbox creation.
- Event publication.
- Webhook delivery.
- Recovery actions.
- Refunds.
- Settlement references.

## Prometheus metrics

Include:

- HTTP request count.
- HTTP error rate.
- Request duration.
- Payment operation count.
- Payment success and failure rates.
- Unknown payment count.
- Recovery attempts.
- Recovery duration.
- Provider latency.
- Provider availability.
- Circuit breaker state.
- Outbox backlog.
- Oldest unpublished event age.
- Webhook retry count.
- Webhook delivery latency.
- Dead-letter count.
- Reconciliation discrepancy count.
- Financial invariant violations.
- Database connection pool usage.
- JVM resource metrics.

Avoid high-cardinality metric labels such as individual payment IDs.

## Grafana dashboards

Create dashboards for:

- Payment system overview.
- Provider health.
- Event and worker infrastructure.
- Webhook reliability.
- Financial integrity.
- Performance and resource usage.

## Distributed tracing

Use OpenTelemetry to correlate:

- API requests.
- Provider calls.
- Database operations.
- Outbox processing.
- Kafka consumers.
- Webhook attempts.
- Recovery jobs.

Use trace context propagation across asynchronous boundaries where appropriate.

---

# 34. Frontend design and user experience

The frontend must be professional, clean and suitable for live demonstrations.

Do not build a generic AI-generated dashboard filled with meaningless cards and placeholder charts.

## Design direction

- Enterprise fintech aesthetic.
- Neutral white, slate and navy surfaces.
- Restrained blue accent color.
- Green for successful financial outcomes.
- Amber for uncertain or pending conditions.
- Red for confirmed failures and violations.
- Clear typography.
- Consistent spacing.
- Accessible contrast.
- Responsive layouts.
- Functional tables and filters.
- Meaningful empty, loading and error states.
- Minimal unnecessary animation.

Use a consistent design system.

## Main application navigation

Overview
Payments
Orders
Refunds
Ledger
Settlements
Reconciliation
Webhooks
Risk Controls
Provider Health
Recovery Queue
Reliability Lab
Observability
Audit Logs
API Keys
Settings

Navigation visibility must depend on user roles.

---

# 35. Merchant dashboard

Build a functional merchant dashboard.

## Overview

Display actual backend-derived:

- Gross captured volume.
- Successful payments.
- Failed payments.
- Pending or unknown payments.
- Refund volume.
- Available settlement balance.
- Pending settlements.
- Completed settlements.
- Payment success rate.

## Payment management

- Search by transaction reference.
- Filter by date, status and payment method.
- View payment details.
- View payment attempts.
- View provider information appropriate to the merchant.
- Initiate eligible refunds.
- View transaction timeline.
- Export transaction records.

## Developer settings

- Create API keys.
- Rotate and revoke API keys.
- Configure webhooks.
- View webhook delivery attempts.
- Replay eligible failed deliveries.
- View integration instructions.

All actions must be connected to working backend APIs.

---

# 36. Financial operations dashboard

Provide financial analysts with:

- Ledger account balances.
- Journal explorer.
- Debit and credit entry inspection.
- Journal balance validation.
- Merchant payable records.
- Refund reservations.
- Settlement batches.
- Reconciliation runs.
- Discrepancy investigations.
- Adjustment history.
- Financial audit trails.

## Ledger explorer

For each journal, display:

- Journal reference.
- Source operation.
- Merchant.
- Timestamp.
- Debit entries.
- Credit entries.
- Total debits.
- Total credits.
- Balance validation result.

## Reconciliation interface

Display:

- Imported reports.
- Matched transactions.
- Unmatched transactions.
- Amount discrepancies.
- Status discrepancies.
- Duplicate records.
- Investigation status.
- Resolution evidence.

Allow authorized users to investigate and resolve discrepancies through documented workflows.

---

# 37. Engineering control centre

Create an engineering-focused dashboard.

## Provider health

For each provider, display:

- Availability.
- Success rate.
- Latency.
- Recent failure rate.
- Circuit breaker state.
- Current routing weight.
- Routing decisions.

## Reliability monitoring

Display:

- Pending outbox events.
- Kafka processing information.
- Recovery queue.
- Unknown transactions.
- Webhook retry backlog.
- Dead-letter deliveries.
- Worker status.
- Recent errors.
- Financial invariant status.

## Transaction inspector

Provide detailed operation timelines and correlated logs.

Allow authorized engineers to inspect recovery attempts and trigger safe manual rechecks.

Do not provide arbitrary financial state modification buttons.

---

# 38. Reliability laboratory interface

This should be the most distinctive interface in the project.

## Experiment configuration

Allow authorized users to select:

- Experiment scenario.
- Payment workload.
- Number of concurrent requests.
- Synthetic payment amount.
- Target provider.
- Fault type.
- Fault duration.
- Random seed.
- Routing strategy.
- Experiment timeout.

## Experiment execution

Display:

- Experiment status.
- Workload progress.
- Fault injection timeline.
- Payment state changes.
- Provider behavior.
- Recovery events.
- Financial invariant results.

## Experiment results

Display actual measured:

- Requests submitted.
- Logical payments.
- Provider debits.
- Duplicate debits.
- Successful captures.
- Failed payments.
- Unknown outcomes.
- Refund totals.
- Ledger discrepancies.
- Event backlog.
- Recovery duration.
- Throughput.
- p50, p95 and p99 latency.
- Invariants passed and failed.

## Comparison view

Compare defective reference behavior with corrected PaySentinel behavior.

Include:

- Side-by-side measured results.
- Financial violations.
- Root-cause explanation.
- Implemented correction.
- Supporting logs.
- Reproducible experiment configuration.

## Report export

Support JSON and Markdown or HTML experiment reports.

Include the Git commit, configuration, environment, seed, workload, observed results and limitations.

---

# 39. Security architecture

Security must be implemented throughout the project.

## Required controls

- Secure authentication.
- Role-based authorization.
- Merchant isolation.
- Secure password hashing.
- Hashed API credentials.
- Webhook signing.
- Webhook replay protection.
- Request validation.
- Rate limiting.
- SQL injection prevention.
- XSS prevention.
- CSRF protection where applicable.
- Restrictive CORS.
- Secure HTTP headers.
- HTTPS.
- Secret management.
- Audit logging.
- Dependency vulnerability scanning.
- Least-privilege database accounts.
- SSRF prevention.
- Controlled experiment permissions.

## Threat model

Document the following threats:

- Duplicate payment replay.
- Unauthorized merchant access.
- API key theft.
- Webhook forgery.
- Webhook replay.
- Excessive payment attempts.
- Concurrent refund abuse.
- Ledger tampering.
- Unauthorized settlement operations.
- Malicious webhook endpoint registration.
- Unauthorized fault injection.
- Sensitive information leakage.

For each threat, document:

- Attack surface.
- Potential impact.
- Implemented control.
- Residual risk.
- Verification test.

Use synthetic credentials and payment instruments only.

Do not claim security certification.

---

# 40. Testing strategy

Testing is a first-class engineering requirement.

## Unit testing

Test:

- Monetary calculations.
- Fee calculations.
- Payment state transitions.
- Routing score calculations.
- Retry scheduling.
- Risk rules.
- Webhook signing.
- Journal validation.
- Reconciliation matching.

## Integration testing

Use Testcontainers with actual PostgreSQL, Redis and Kafka where applicable.

Test:

- Transaction atomicity.
- Database constraints.
- Idempotency.
- Concurrent operations.
- Ledger posting.
- Refund reservations.
- Outbox publishing.
- Event deduplication.
- Recovery workers.
- Webhook delivery.
- Merchant authorization.

## Property-based testing

Generate varying sequences of:

- Payments.
- Refunds.
- Settlements.
- Repeated requests.
- State transitions.
- Duplicate events.

Verify financial invariants across generated cases.

Record seeds for failed cases.

## End-to-end testing

Use Playwright to test:

- Merchant login.
- Order creation.
- Checkout.
- Payment status.
- Refund initiation.
- Ledger inspection.
- Webhook configuration.
- Reconciliation.
- Reliability experiment execution.

## Failure testing

Use deterministic failure hooks, Toxiproxy and isolated container failures.

## Security testing

Test:

- Cross-merchant resource access.
- Invalid API keys.
- Expired authentication.
- Webhook signature tampering.
- Unsafe webhook destinations.
- Rate-limit enforcement.
- Unauthorized experiment execution.

Do not substitute code coverage percentages for correctness testing.

---

# 41. Performance benchmarking

Use k6 and appropriate backend instrumentation.

## Benchmark workloads

- Order creation.
- Unique payment processing.
- Duplicate payment requests.
- Payment status reads.
- Concurrent refunds.
- Webhook dispatch.
- Mixed financial workload.
- Provider degradation.
- Recovery backlog processing.

## Suggested workload levels

Begin with manageable levels such as:

- 10 concurrent clients.
- 50 concurrent clients.
- 100 concurrent clients.
- 250 concurrent clients.

Use higher levels only when the available environment supports them.

## Measurements

- Requests per second.
- Completed financial operations per second.
- p50 latency.
- p95 latency.
- p99 latency.
- Error rate.
- Pending operation rate.
- Database contention.
- Connection pool usage.
- CPU and memory.
- Event backlog.
- Recovery time.
- Financial invariant violations.

## Benchmark methodology

- Record hardware and software configuration.
- Use a warm-up period.
- Use repeatable workload definitions.
- Record the random seed.
- Separate unique-payment workloads from duplicate-request workloads.
- Compare equivalent scenarios.
- Repeat important measurements.
- Record actual limitations.
- Preserve raw benchmark output.

Do not claim support for millions of transactions unless that capability has been meaningfully demonstrated.

Document the first observed bottleneck and explain potential scaling strategies.

---

# 42. Local development infrastructure

Provide Docker Compose configurations for:

- PostgreSQL.
- Redis.
- Kafka.
- Payment core.
- Provider simulators.
- Event worker.
- Frontend.
- Merchant demo.
- Prometheus.
- Grafana.
- Tracing backend.
- Toxiproxy.

Use profiles to avoid running every optional component during early development.

Provide a lightweight core profile and a full demonstration profile.

## Developer commands

Provide commands equivalent to:

```bash
make setup
make dev
make demo
make test
make test-integration
make test-e2e
make benchmark
make experiment
make logs
make stop
```

Document the underlying commands for environments without Make.

Include:

- Health checks.
- Startup dependency handling.
- Persistent volumes.
- Environment configuration.
- Database migrations.
- Demo seed data.
- Safe reset instructions.

Support development on macOS, including ARM-based machines where dependencies permit.

Avoid unnecessary platform-specific assumptions.

---

# 43. CI/CD pipeline

Implement GitHub Actions workflows.

## Pull request validation

- Backend compilation.
- Unit tests.
- Integration tests.
- Frontend type checking.
- Frontend linting.
- Frontend build.
- Dependency scanning.
- Secret scanning.
- Container build validation.

## Main branch workflow

- Execute required tests.
- Build versioned container images.
- Produce build artifacts.
- Publish images to the configured registry.
- Deploy only through authorized deployment configuration.

## Reliability regression workflow

Execute a bounded subset of financial failure experiments.

Fail the workflow when required financial invariants are violated.

Preserve experiment reports as CI artifacts.

Do not execute destructive experiments against shared or production environments.

---

# 44. Google Cloud deployment

Deploy a functional demonstration environment.

## Initial deployment approach

Use:

- Google Cloud Compute Engine.
- Artifact Registry.
- Docker Compose.
- Persistent storage.
- Restricted firewall rules.
- HTTPS reverse proxy.
- Secure environment configuration.

This approach is selected because it allows the complete multi-container platform to be demonstrated without unnecessary orchestration complexity.

## Deployment requirements

- Document infrastructure setup.
- Restrict exposed ports.
- Keep databases and brokers private.
- Protect engineering interfaces.
- Disable destructive experiments on the ordinary public deployment.
- Configure persistent volumes.
- Configure backups.
- Document restoration.
- Use least-privilege service accounts.
- Configure resource limits.
- Provide a cost estimate based on the selected resources.
- Configure budget alerts where available.
- Document cleanup procedures.

Do not create paid cloud resources without explicit approval.

## Optional later improvements

- Cloud SQL for PostgreSQL.
- Managed Redis.
- Managed event infrastructure.
- Cloud Load Balancing.
- Multiple application replicas.
- Automated infrastructure provisioning.

Do not claim high availability from a single Compute Engine instance.

The initial deployment is a functional demonstration environment.

---

# 45. Documentation deliverables

Maintain professional documentation throughout development.

## README

Include:

- Project overview.
- Problem statement.
- Core innovation.
- Architecture diagram.
- Technology stack.
- Features.
- Screenshots from the actual application.
- Quick-start instructions.
- Demo credentials for synthetic accounts.
- API documentation link.
- Testing instructions.
- Reliability experiment instructions.
- Benchmark summary.
- Limitations.
- Future work.

## Architecture documentation

Include:

- System context diagram.
- Container diagram.
- Component diagram.
- Payment sequence diagram.
- Unknown-payment recovery sequence.
- Refund sequence.
- Settlement sequence.
- Webhook delivery sequence.
- Database ER diagram.
- Payment state machine.
- Deployment diagram.

## Architecture decision records

At minimum, explain:

1. Why Java and Spring Boot?
2. Why PostgreSQL?
3. Why a modular monolith?
4. Why durable database idempotency?
5. Why double-entry accounting?
6. Why integer monetary representation?
7. Why explicit transaction locking?
8. Why uncertain payment states?
9. Why transactional outbox?
10. Why at-least-once event processing?
11. Why Kafka and when was it introduced?
12. Why Redis is not the financial source of truth?
13. Why independent provider simulators?
14. Why financial invariant testing?
15. Why the initial deployment does not use Kubernetes?

Each decision record should include context, alternatives, selected approach, consequences and limitations.

## Engineering reports

Produce:

- Concurrency testing report.
- Financial correctness report.
- Reliability experiment report.
- Performance benchmark report.
- Security threat model.
- Deployment guide.
- Known limitations report.

---

# 46. Implementation roadmap

Do not attempt to generate the entire application in a single uncontrolled coding pass.

Build in the following order.

## Phase 0 — Foundation and design

Deliver:

- Repository initialization.
- Development environment.
- Architecture documentation.
- Accounting policy.
- Payment state machine.
- Initial database schema.
- Technology compatibility verification.
- Docker Compose core infrastructure.
- Project progress tracker.

Acceptance:

- Backend starts.
- Frontend starts.
- PostgreSQL is reachable.
- Flyway migrations execute.
- Initial tests pass.

## Phase 1 — Merchant and payment foundation

Deliver:

- Merchant authentication.
- API keys.
- Orders.
- Checkout sessions.
- Hosted checkout.
- One independent provider simulator.
- Payment state machine.
- Basic payment processing.

Acceptance:

- Merchant creates an order.
- Customer completes a simulated payment.
- Provider transaction is independently persisted.
- Merchant sees the correct payment status.

## Phase 2 — Financial correctness

Deliver:

- Durable idempotency.
- Double-entry ledger.
- Atomic capture posting.
- Database concurrency protection.
- Payment state history.
- Financial invariant checks.

Acceptance:

- Duplicate requests do not produce duplicate captures.
- Ledger journals remain balanced.
- Concurrent capture tests pass.
- Critical database constraints are verified.

## Phase 3 — Complete financial lifecycle

Deliver:

- Partial refunds.
- Full refunds.
- Refund reservations.
- Merchant balance projections.
- Provider remittance.
- Merchant settlements.
- Reconciliation.

Acceptance:

- Refund bounds remain valid.
- Settlement obligations are not duplicated.
- Ledger balances match projections.
- Synthetic report discrepancies are detected.

## Phase 4 — Distributed reliability

Deliver:

- Transactional outbox.
- Kafka integration.
- Idempotent consumers.
- Recovery workers.
- Signed webhook delivery.
- Retry scheduling.
- Dead-letter handling.

Acceptance:

- Crash-after-commit experiment passes.
- Duplicate events do not duplicate financial effects.
- Unknown payments recover safely.
- Merchant endpoint outage experiment works.

## Phase 5 — Advanced payment infrastructure

Deliver:

- Additional provider simulators.
- Provider health monitoring.
- Static and dynamic routing.
- Circuit breakers.
- Redis rate limiting.
- Rule-based risk evaluation.

Acceptance:

- Safe routing during provider degradation.
- Atomic rate limiting.
- Unknown outcomes are not blindly rerouted.
- Routing decisions are observable.

## Phase 6 — Reliability laboratory

Deliver:

- Experiment runner.
- Fault injection.
- Workload generator.
- Financial invariant verification.
- Defective reference implementation.
- Differential testing.
- Experiment reports.

Acceptance:

- Mandatory experiments execute against actual services.
- Financial violations in the defective reference are detected.
- Corrected behavior is independently verified.
- Experiment results are reproducible.

## Phase 7 — Professional interfaces and observability

Deliver:

- Complete merchant dashboard.
- Financial operations dashboard.
- Engineering control centre.
- Reliability laboratory interface.
- Prometheus.
- Grafana.
- Distributed tracing.
- Transaction timelines.

Acceptance:

- Every displayed metric is backed by real data.
- Every important UI action works.
- Role restrictions are enforced.
- Full transaction traces are available.

## Phase 8 — Hardening and benchmarking

Deliver:

- Security testing.
- Property-based testing.
- Integration testing.
- End-to-end testing.
- Load testing.
- Bottleneck analysis.
- Dependency review.

Acceptance:

- Required tests pass.
- Known defects are documented.
- Benchmark results are reproducible.
- Security limitations are explicitly recorded.

## Phase 9 — Deployment and portfolio preparation

Deliver:

- CI/CD.
- Container images.
- Cloud deployment.
- Final README.
- Architecture diagrams.
- Benchmark reports.
- Demonstration guide.
- Interview preparation document.

Acceptance:

- Another developer can reproduce the project.
- A complete demonstration can be executed.
- Actual measured results support resume claims.
- Every major engineering decision is explainable.

---

# 47. Feature prioritization

## P0 — Non-negotiable financial core

- Merchant authentication.
- Orders and checkout.
- Independent provider simulator.
- Payment state machine.
- Durable idempotency.
- Double-entry ledger.
- Concurrency control.
- Safe payment recovery.
- Partial and full refunds.
- Transactional outbox.
- Financial invariant checks.
- Core automated tests.

## P1 — Flagship completeness

- Merchant settlements.
- Reconciliation.
- Signed webhook infrastructure.
- Multiple providers.
- Intelligent routing.
- Circuit breakers.
- Kafka.
- Reliability laboratory.
- Differential testing.
- Professional dashboards.
- Observability.
- Performance benchmarking.
- Cloud deployment.

## P2 — Enhancements

- Advanced risk rule configuration.
- Reusable checkout SDK.
- More sophisticated routing algorithms.
- Extended property-based workloads.
- Additional provider adapters.
- Advanced experiment replay.
- Managed cloud infrastructure.
- Extraction of FinChaos into an independent platform.

Do not sacrifice P0 correctness to implement P2 features.

If time becomes constrained, reduce peripheral scope rather than weakening the financial core.

---

# 48. Final demonstration plan

Prepare a structured 10–15 minute technical demonstration.

## Demonstration 1 — Normal payment lifecycle

Show:

- Merchant creates an order.
- Customer completes simulated checkout.
- Provider confirms payment.
- Financial journal is posted.
- Merchant receives a signed webhook.
- Transaction timeline is displayed.

Explain the complete system architecture.

## Demonstration 2 — Duplicate payment prevention

Submit concurrent duplicate requests.

Show:

- Number of requests.
- Logical payment count.
- Provider debit count.
- Ledger journal count.
- Idempotency behavior.

Explain database uniqueness and concurrency control.

## Demonstration 3 — Lost payment confirmation

Inject a provider response failure after the provider commits the debit.

Show:

- Provider debit exists.
- Gateway payment becomes unknown.
- Customer retry does not initiate another debit.
- Recovery worker queries the original provider.
- Payment is resolved.
- Ledger is posted once.

Explain why timeout does not equal failure.

## Demonstration 4 — Concurrent refund protection

Attempt overlapping refunds exceeding the captured amount.

Show:

- Refund reservations.
- Accepted and prevented operations.
- Ledger effects.
- Financial invariant results.

Explain transaction isolation and locking.

## Demonstration 5 — Distributed event recovery

Crash the publisher after a committed financial operation.

Show:

- Committed payment.
- Durable outbox event.
- Worker recovery.
- Event publication.
- Merchant webhook delivery.

Explain the dual-write problem and at-least-once delivery.

## Demonstration 6 — Financial reconciliation

Import a synthetic settlement report containing discrepancies.

Show:

- Matched transactions.
- Missing records.
- Amount mismatch.
- Investigation workflow.

Explain why financial history is corrected through adjustments rather than destructive updates.

## Demonstration 7 — Reliability laboratory

Run a deterministic experiment against the defective reference implementation and PaySentinel.

Show:

- Actual financial violations.
- Corrected implementation behavior.
- Supporting evidence.
- Invariant verification results.

Conclude with measured performance, limitations and future scaling strategies.

---

# 49. Interview preparation requirements

Create an interview preparation document explaining the project from beginner to advanced level.

For every important subsystem, explain:

- What problem does it solve?
- Why does the problem exist?
- What happens without the solution?
- How does our implementation work?
- Why did we choose this approach?
- What alternatives were considered?
- What are the trade-offs?
- What happens when the component fails?
- How was it tested?
- What are its limitations?
- How would it scale?

Prepare answers for at least the following questions.

1. What is PaySentinel?
2. Why did you choose this problem?
3. How is it different from a payment gateway integration?
4. Why is financial correctness difficult?
5. What happens when a provider debits money but the response is lost?
6. Why can't you blindly retry a timed-out payment?
7. How does idempotency work?
8. Why is Redis alone insufficient?
9. What happens when two requests arrive simultaneously?
10. How do you prevent duplicate payment capture?
11. What is a double-entry ledger?
12. Why not store a single mutable balance?
13. How are ledger journals balanced?
14. What are ACID properties?
15. Which isolation levels do you use?
16. How do row locks work?
17. How do you prevent deadlocks?
18. How do you prevent excessive refunds?
19. What is the dual-write problem?
20. How does the transactional outbox solve it?
21. Why did you use Kafka?
22. Can Kafka deliver duplicate events?
23. What does at-least-once delivery mean?
24. Why is exactly-once external delivery difficult?
25. How do idempotent consumers work?
26. How do signed webhooks work?
27. What happens when a merchant endpoint is unavailable?
28. What is a circuit breaker?
29. How does provider routing work?
30. How do you recover unknown transactions?
31. What is reconciliation?
32. What is the difference between settlement and payment capture?
33. What is a financial invariant?
34. How do you verify financial correctness?
35. How does chaos engineering differ from load testing?
36. How do you reproduce a distributed failure?
37. What is p99 latency?
38. What bottlenecks did you observe?
39. How would you scale the system?
40. Why did you avoid premature microservices?
41. What security threats did you consider?
42. What happens when Redis fails?
43. What happens when Kafka fails?
44. What happens when PostgreSQL fails?
45. What did not work during development?
46. What would you improve with more time?
47. What parts of the project are simulated?
48. What guarantees can the system actually make?
49. What would be required before handling real money?
50. What was your most important engineering learning?

Answers must reference the actual implementation, not generic textbook explanations.

---

# 50. Engineering quality standards

The project must satisfy the following principles.

## Correctness

- No known unaddressed critical financial invariant violations in supported tested scenarios.
- Explicit financial assumptions.
- Correct transaction boundaries.
- Durable financial records.
- Safe recovery behavior.

## Maintainability

- Clear module responsibilities.
- Meaningful names.
- Consistent code style.
- Small focused functions.
- Avoidance of unnecessary abstraction.
- Documented critical logic.

## Reliability

- Durable background work.
- Bounded retries.
- Safe failure handling.
- Explicit unknown states.
- Recoverable operations.

## Security

- Least privilege.
- Tenant isolation.
- Secure credentials.
- Controlled fault injection.
- Auditability.

## Transparency

- Actual measured results.
- Documented limitations.
- Traceable engineering decisions.
- No fabricated functionality.

---

# 51. Definition of done

PaySentinel is complete when the following conditions are satisfied:

- A merchant can create an order and accept a simulated payment.
- The hosted checkout works.
- Independent provider records exist.
- Duplicate payment requests are safely handled.
- Concurrent financial operations are protected.
- Financial journals are balanced.
- Full and partial refunds work.
- Merchant settlements work.
- Reconciliation identifies discrepancies.
- Unknown payment outcomes recover safely.
- Transactional outbox survives relevant crash scenarios.
- Duplicate events do not duplicate financial effects.
- Signed webhooks are delivered and retried.
- Provider routing responds to health conditions.
- Circuit breakers operate correctly.
- Risk and rate-limiting controls function.
- Transaction timelines expose internal behavior.
- Reliability experiments execute against real backend services.
- Financial invariants are independently checked.
- Defective and corrected behavior can be compared.
- Actual benchmark reports exist.
- Required security tests pass.
- Merchant isolation is verified.
- The application can be reproduced from documented instructions.
- CI/CD validates the repository.
- A deployable demonstration environment exists.
- Documentation reflects the actual implementation.
- The complete interview demonstration is reproducible.

Any unimplemented requirement must be explicitly marked as incomplete.

---

# 52. Expected resume presentation

Use the following as a starting point only after implementation.

**PaySentinel — Fault-Tolerant Payment Infrastructure & Financial Consistency Engine**

- Engineered a simulated payment infrastructure implementing durable idempotency, concurrency-safe financial operations, double-entry accounting and automated transaction recovery.
- Developed event-driven reliability mechanisms using transactional outbox processing, idempotent consumers, signed webhook delivery and health-aware payment routing.
- Built a financial reliability laboratory to reproduce distributed system failures and independently verify payment, refund, settlement and accounting invariants.
- Implemented transaction-level observability, financial reconciliation, automated testing and reproducible performance benchmarks.

Replace general descriptions with verified measurements when available.

Never invent throughput, latency, recovery or reliability figures.

---

# 53. Long-term extension: FinChaos

Design the reliability laboratory with clear interfaces so it can later be extracted into a standalone project.

The independent FinChaos platform could eventually support:

- Configurable payment system adapters.
- External transaction history ingestion.
- Custom financial invariant definitions.
- Model-based testing.
- Advanced history checking.
- Automated failure minimization.
- Reproducible experiment scheduling.
- CI/CD reliability regression testing.
- Testing multiple financial implementations.

Do not make this independent platform a prerequisite for completing PaySentinel.

The immediate objective is one deeply engineered flagship project.

---

# 54. Development agent operating protocol

For every implementation phase, follow this process.

## Step 1: Explain

Briefly explain:

- What is being implemented.
- Why it is necessary.
- Which engineering concepts are involved.
- What the expected output is.

## Step 2: Design

Identify:

- Files and modules.
- Database changes.
- APIs.
- Transaction boundaries.
- Security requirements.
- Test cases.

## Step 3: Implement

Write complete working code.

Do not provide pseudocode for required functionality.

Do not leave placeholder methods that falsely return successful results.

## Step 4: Verify

Run applicable:

- Compilation.
- Unit tests.
- Integration tests.
- API checks.
- Database verification.
- Frontend checks.

If execution tools are unavailable, provide exact commands and ask me to share the actual output.

## Step 5: Explain results

Report:

- What was implemented.
- What was tested.
- Actual results.
- Remaining defects.
- Important architectural decisions.

## Step 6: Update project state

Maintain PROJECT_STATUS.md with:

- Completed phases.
- Current phase.
- Completed features.
- Pending features.
- Known defects.
- Architectural decisions.
- Test results.
- Next implementation steps.

Maintain a separate learning document explaining important technical concepts as they are implemented.

## Step 7: Proceed

Continue to the next logical implementation step after the current acceptance criteria are met.

Do not repeatedly ask me to choose between ordinary implementation details that have already been decided in this specification.

Ask for clarification only when an essential environmental constraint, destructive action, financial cost or material scope change requires my approval.

---

# 55. Initial instruction — begin implementation now

You have been given the complete master specification for PaySentinel.

Treat this document as the authoritative project blueprint.

Start by inspecting the available development environment and repository.

If the repository does not exist, initialize it.

Your first response must include:

1. Your understanding of the project's central problem.
2. The finalized technology stack.
3. The proposed repository structure.
4. The initial system architecture.
5. The financial accounting assumptions.
6. The payment state transition model.
7. The initial database design.
8. The implementation milestones.
9. The environment prerequisites.
10. The Phase 0 implementation plan.

Then begin implementing Phase 0 using the development tools available to you.

Do not spend the entire interaction repeating the specification.

Do not immediately generate every feature in one enormous code dump.

Build incrementally, verify continuously and preserve the project's financial correctness throughout development.

The final goal is not simply a functioning payment application.

The final goal is a technically defensible financial infrastructure project that demonstrates how reliable payment systems are designed, implemented, tested, observed and recovered when distributed systems fail.

**Project name: PaySentinel.**

**Engineering principle: Financial correctness before everything else.**

**Begin implementation.**

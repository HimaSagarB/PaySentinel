# PaySentinel architecture diagrams

These diagrams describe the implemented local system unless a section says **planned**. All payments and provider effects are synthetic.

## System context

```mermaid
flowchart LR
  Merchant[Merchant] --> UI[PaySentinel workspace]
  Customer[Synthetic customer] --> Checkout[Hosted checkout]
  Finance[Finance operator] --> UI
  Engineer[Engineer] --> UI
  MerchantApp[Independent merchant storefront] --> API[Gateway API]
  UI --> API
  Checkout --> API
  API --> Providers[Independent provider simulators]
  API --> MerchantApp
```

## Containers and components

```mermaid
flowchart LR
  Browser[React workspace and checkout] --> Core[Spring Boot payment core]
  Demo[Node merchant demo] --> Core
  Core --> PG[(Gateway PostgreSQL)]
  Core --> Redis[(Redis velocity limits)]
  Core --> Kafka[(Kafka)]
  Core --> Alpha[Provider Alpha] --> APG[(Alpha PostgreSQL)]
  Core --> Beta[Provider Beta] --> BPG[(Beta PostgreSQL)]
  Core --> Gamma[Provider Gamma] --> GPG[(Gamma PostgreSQL)]
  Kafka --> Core
  Core --> Webhook[Signed merchant webhook]
  Prom[Prometheus] --> Core
  Prom --> Grafana[Grafana]
  Core --> Tempo[Tempo traces]
```

```mermaid
flowchart TB
  HTTP[Auth, orders, checkout and operations controllers] --> Services[Payment, lifecycle and risk services]
  Services --> State[Payment state and idempotency]
  Services --> Ledger[Typed ledger posting]
  Services --> Routing[Provider routing and recovery]
  State --> DB[(Gateway PostgreSQL)]
  Ledger --> DB
  Routing --> DB
  DB --> Outbox[Leased outbox publisher]
  Outbox --> Kafka[(Kafka)]
  Kafka --> Consumer[Idempotent event consumer]
  Consumer --> Delivery[Signed webhook worker]
```

## Payment and uncertain-outcome sequences

```mermaid
sequenceDiagram
  participant M as Merchant
  participant G as Gateway
  participant DB as Gateway DB
  participant P as Provider DB/API
  M->>G: Create order and checkout session
  G->>DB: Commit order and scoped token
  M->>G: Pay with idempotency key
  G->>DB: Reserve one logical payment
  G->>P: Authorize and capture outside DB lock
  P->>P: Persist one synthetic debit
  P-->>G: Definitive capture
  G->>DB: Atomically post state, journal, outbox and key result
  G-->>M: Captured payment and journal reference
```

```mermaid
sequenceDiagram
  participant G as Gateway
  participant P as Original provider
  participant DB as Gateway DB
  participant R as Recovery worker
  G->>P: Capture with stable operation key
  P->>P: Persist debit
  P--xG: Confirmation lost
  G->>DB: Store UNKNOWN and recovery job
  R->>DB: Lease job
  R->>P: Query original provider and operation
  P-->>R: Definitive captured evidence
  R->>DB: Post capture once and resolve job
```

## Refund, settlement and webhook sequences

```mermaid
sequenceDiagram
  participant F as Finance/Merchant
  participant G as Gateway
  participant DB as Gateway DB
  participant P as Original provider
  F->>G: Request bounded refund with key
  G->>DB: Lock merchant capacity and reserve funds
  G->>P: Refund outside DB lock
  P-->>G: Credit evidence or UNKNOWN
  G->>DB: Post success/release journal or retain reservation
  G-->>F: Refund state
```

```mermaid
sequenceDiagram
  participant F as Finance
  participant G as Gateway
  participant P as Provider
  participant DB as Gateway DB
  F->>G: Run remittance and funded settlement
  G->>P: Obtain remittance and merchant credit evidence
  P-->>G: Definitive results
  G->>DB: Post remittance, payout and allocation journals
  G-->>F: Settlement reference and balances
```

```mermaid
sequenceDiagram
  participant DB as Gateway DB
  participant O as Outbox publisher
  participant K as Kafka
  participant C as Consumer
  participant W as Webhook worker
  participant M as Merchant receiver
  DB->>O: Lease committed event
  O->>K: Publish with trace context
  K->>C: At-least-once delivery
  C->>DB: Deduplicate event and create delivery
  W->>DB: Lease delivery
  W->>M: Signed HTTP event
  M-->>W: Acknowledge or Retry-After
  W->>DB: Record attempt and retry/delivered state
```

## Financial records and state

```mermaid
erDiagram
  MERCHANT ||--o{ ORDER : owns
  ORDER ||--o{ PAYMENT : requests
  PAYMENT ||--o{ PAYMENT_ATTEMPT : dispatches
  PAYMENT ||--o{ REFUND : reverses
  MERCHANT ||--o{ LEDGER_ACCOUNT : owns
  LEDGER_JOURNAL ||--|{ LEDGER_ENTRY : balances
  LEDGER_ACCOUNT ||--o{ LEDGER_ENTRY : receives
  PAYMENT ||--o{ OUTBOX_EVENT : emits
  OUTBOX_EVENT ||--o{ WEBHOOK_DELIVERY : fans_out
  PAYMENT ||--o{ RECOVERY_JOB : may_require
```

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

## Deployment boundary

```mermaid
flowchart TB
  subgraph Local[Implemented local Compose demonstration]
    Loopback[Loopback-bound frontend and API] --> App[Gateway and providers]
    App --> Stores[(Private Compose databases, Kafka and Redis)]
    Monitor[Local Prometheus, Grafana and Tempo] --> App
  end
  subgraph Planned[Planned Google Cloud Compute Engine demonstration]
    HTTPS[HTTPS reverse proxy] --> PrivateApp[Private gateway and providers]
    PrivateApp --> PrivateStores[(Private persistent stores)]
    Backups[Encrypted backups] --> PrivateStores
  end
```

The planned cloud boundary is **not deployed**. [Security blockers](../../SECURITY.md) must be closed before it becomes public. See the [deployment guide](../deployment/README.md) for the exact gate.

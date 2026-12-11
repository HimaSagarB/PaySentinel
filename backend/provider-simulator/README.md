# Provider Alpha simulator

Independent Java 21/Spring Boot application. Own PostgreSQL service and credentials, Flyway migrations, durable authorizations, unique provider operation keys, customer debit records and status queries. Gateway code accesses it through authenticated HTTP, never its tables.

Run make infra, make build, then make provider. Default bind: 127.0.0.1:8081, provider PostgreSQL: 127.0.0.1:54330/provider_alpha. Main entry sets spring.config.name=provider so it never loads gateway configuration. Executable image uses the -exec.jar classifier; the normal jar is only a test dependency for a separately started application context in integration tests.

X-Provider-Token is required except GET /actuator/health. Local defaults are synthetic; set PROVIDER_TOKEN and database credentials before any nonlocal environment. The lost_response instrument commits the debit/capture in the service transaction, then returns HTTP 504 from the controller. Status lookup recovers the original record. It simulates lost confirmation, not a literal network drop.

UPI/card success and decline are implemented; latency distributions, probabilistic faults, callbacks, refunds, reports, additional providers, circuit breakers and full failure controls remain later-phase work. Provider schema/runtime credential separation is still pending before public deployment.

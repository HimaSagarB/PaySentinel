.PHONY: setup infra backend frontend dev test test-integration test-e2e benchmark check logs stop provider provider-beta provider-gamma build format smoke experiment observability observability-host
setup:
	@test -f .env || cp .env.example .env
	cd frontend && npm ci
infra:
	docker compose up -d --wait postgres redis provider-db beta-db gamma-db kafka
	./scripts/provision-local-runtime.sh
backend:
	SPRING_FLYWAY_USER=$${POSTGRES_USER:-paysentinel_migrator} SPRING_FLYWAY_PASSWORD=$${POSTGRES_PASSWORD:-local-migration-only} RELIABILITY_ENABLED=true SETTLEMENT_SCHEDULES_ENABLED=true WEBHOOK_ALLOW_LOOPBACK=true ROUTING_HEALTH_POLL_ENABLED=true RISK_ENABLED=true LAB_EXECUTION_ENABLED=true LAB_REPO_ROOT=$(CURDIR) METRICS_SCRAPE_TOKEN=$${METRICS_SCRAPE_TOKEN:-local-synthetic-metrics-token} ./scripts/java.sh -jar backend/payment-core/target/payment-core-0.1.0-SNAPSHOT.jar
provider:
	./scripts/java.sh -jar backend/provider-simulator/target/provider-simulator-0.1.0-SNAPSHOT-exec.jar
provider-beta:
	PROVIDER_NAME=BETA PROVIDER_PORT=8082 PROVIDER_DATABASE_URL=jdbc:postgresql://127.0.0.1:54331/provider_beta PROVIDER_DATABASE_USER=provider_beta PROVIDER_DATABASE_PASSWORD=$${BETA_DATABASE_PASSWORD:-local-beta-only} ./scripts/java.sh -jar backend/provider-simulator/target/provider-simulator-0.1.0-SNAPSHOT-exec.jar
provider-gamma:
	PROVIDER_NAME=GAMMA PROVIDER_PORT=8083 PROVIDER_DATABASE_URL=jdbc:postgresql://127.0.0.1:54332/provider_gamma PROVIDER_DATABASE_USER=provider_gamma PROVIDER_DATABASE_PASSWORD=$${GAMMA_DATABASE_PASSWORD:-local-gamma-only} ./scripts/java.sh -jar backend/provider-simulator/target/provider-simulator-0.1.0-SNAPSHOT-exec.jar
build:
	./scripts/mvn.sh -DskipTests package
frontend:
	cd frontend && npm run dev
dev: infra
	@echo "Run 'make build', then 'make provider', 'make backend' and 'make frontend' in separate terminals."
test:
	./scripts/mvn.sh test
	cd frontend && npm run typecheck && npm run lint && npm run build
test-integration:
	./scripts/mvn.sh verify
test-e2e:
	npm run test:e2e --prefix frontend
benchmark:
	python3 scripts/benchmark-local.py --workload status_reads --vus 10 --duration-seconds 10
	sleep 10
	python3 scripts/benchmark-local.py --workload duplicate_payment_requests --vus 10 --duration-seconds 10
	sleep 10
	python3 scripts/benchmark-local.py --workload unique_payments --vus 10 --duration-seconds 10
format:
	python3 scripts/format-java.py
	cd frontend && npm run format
smoke:
	python3 tests/integration/phase1-smoke.py
experiment:
	docker compose --profile app build provider-alpha provider-beta provider-gamma payment-core
	python3 experiments/lab.py --all --seed 7
observability:
	OTLP_TRACING_ENABLED=true docker compose --profile app --profile monitor up -d --wait
observability-host:
	PROMETHEUS_CONFIG_PATH=infrastructure/observability/prometheus-host.yml docker compose --profile monitor up -d --wait prometheus tempo grafana
check: test test-integration
logs:
	docker compose logs -f
stop:
	docker compose stop

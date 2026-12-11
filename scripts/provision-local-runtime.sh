#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
# Local development role only. This script never resets existing data.
docker compose exec -T postgres psql -v ON_ERROR_STOP=1 -U "${POSTGRES_USER:-paysentinel_migrator}" -d "${POSTGRES_DB:-paysentinel}" --set=app_password="${DATABASE_PASSWORD:-local-app-only}" <<'SQL'
SELECT format('CREATE ROLE paysentinel_app LOGIN PASSWORD %L', :'app_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname='paysentinel_app')\gexec
SELECT format('GRANT CONNECT ON DATABASE %I TO paysentinel_app', current_database())\gexec
GRANT USAGE ON SCHEMA public TO paysentinel_app;
GRANT SELECT,INSERT,UPDATE,DELETE ON ALL TABLES IN SCHEMA public TO paysentinel_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT,INSERT,UPDATE,DELETE ON TABLES TO paysentinel_app;
SELECT 'REVOKE ALL ON public.flyway_schema_history FROM paysentinel_app' WHERE to_regclass('public.flyway_schema_history') IS NOT NULL\gexec
SELECT format('REVOKE UPDATE,DELETE ON public.%I FROM paysentinel_app', table_name)
FROM information_schema.tables WHERE table_schema='public' AND table_name IN ('audit_events','payment_state_history','financial_state_history')\gexec
SELECT format('REVOKE INSERT,UPDATE,DELETE,TRUNCATE ON public.%I FROM paysentinel_app',table_name)
FROM information_schema.tables WHERE table_schema='public' AND table_name IN ('ledger_accounts','ledger_journals','ledger_entries','balance_projections')\gexec
SQL

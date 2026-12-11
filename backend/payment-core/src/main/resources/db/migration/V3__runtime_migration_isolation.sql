-- Provision the runtime role outside Flyway. On a fresh database default grants may
-- also have covered Flyway's newly created metadata table; revoke that access here.
DO $$
BEGIN
 IF EXISTS (SELECT FROM pg_roles WHERE rolname='paysentinel_app') THEN
   REVOKE ALL ON flyway_schema_history FROM paysentinel_app;
   REVOKE UPDATE,DELETE ON audit_events,payment_state_history FROM paysentinel_app;
 END IF;
END $$;

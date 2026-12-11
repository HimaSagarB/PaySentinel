CREATE ROLE paysentinel_app LOGIN PASSWORD 'isolated-test-app';
GRANT CONNECT ON DATABASE gateway_test TO paysentinel_app;
GRANT USAGE ON SCHEMA public TO paysentinel_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT,INSERT,UPDATE,DELETE ON TABLES TO paysentinel_app;

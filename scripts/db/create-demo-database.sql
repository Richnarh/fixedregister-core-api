-- A separate database for the demo data (the API's `demo` profile), next to the main one, run as a PostgreSQL
-- superuser after create-roles.sql (the roles are cluster-wide, so they already exist):
--   psql -U postgres -f scripts/db/create-demo-database.sql
-- Then start the API with DB_NAME=asset_demo and SPRING_PROFILES_ACTIVE=local,demo (docs/DEMO-DATA.md).
-- To start the demo again from scratch: DROP DATABASE asset_demo; then run this script again.

CREATE DATABASE asset_demo OWNER asset_owner;
\connect asset_demo
ALTER SCHEMA public OWNER TO asset_owner;
REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO asset_app, asset_platform, asset_readonly;

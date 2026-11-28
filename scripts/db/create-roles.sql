-- One-time setup of the database and its roles, run as a PostgreSQL superuser:
--   psql -U postgres -v owner_pw="'...'" -v app_pw="'...'" -v platform_pw="'...'" -v readonly_pw="'...'" -f create-roles.sql
-- Locally the defaults in application-local.yml are asset_owner_local / asset_app_local.
-- Run it before the API's first start: Flyway (as asset_owner) then grants rights to these roles in V7.

\if :{?owner_pw} \else \set owner_pw '''asset_owner_local''' \endif
\if :{?app_pw} \else \set app_pw '''asset_app_local''' \endif
\if :{?platform_pw} \else \set platform_pw '''asset_platform_local''' \endif
\if :{?readonly_pw} \else \set readonly_pw '''asset_readonly_local''' \endif

-- Owns the schema; used only by Flyway migrations
CREATE ROLE asset_owner LOGIN PASSWORD :owner_pw;
-- The running API: never the owner, never BYPASSRLS, so row-level security always applies
CREATE ROLE asset_app LOGIN PASSWORD :app_pw NOSUPERUSER NOBYPASSRLS;
-- Platform admin features: organisation status and verification only (rights granted in V7)
CREATE ROLE asset_platform LOGIN PASSWORD :platform_pw NOSUPERUSER NOBYPASSRLS;
-- Backups (pg_dump) and reporting checks: read only, and must see every row
CREATE ROLE asset_readonly LOGIN PASSWORD :readonly_pw NOSUPERUSER BYPASSRLS;

CREATE DATABASE asset OWNER asset_owner;
\connect asset
ALTER SCHEMA public OWNER TO asset_owner;
REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO asset_app, asset_platform, asset_readonly;

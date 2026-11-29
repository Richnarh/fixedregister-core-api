#!/usr/bin/env bash
# The quarterly restore test (spec: "Test a restore every quarter"). Restores one backup into a NEW, empty database
# on a scratch PostgreSQL 16 (never the live database), checks it, reports the time it took, and drops it.
#
#   AGE_IDENTITY=~/asset-backup.key \
#   PGHOST=<scratch server> PGUSER=postgres \
#   ./asset-db-restore-test.sh asset-prod-20270301T013512Z.dump.age
#
# The backup: download it first (rclone copy offsite:asset-backups/prod/<name> .), check it with
# `sha256sum -c <name>.sha256`. A plain .dump (no .age) is restored as it is.
# PGUSER must be a superuser of the scratch server: the tenant tables FORCE row-level security, so any other role
# would count no rows (row_security is off below, so it fails loudly instead). The policies name the asset roles, so
# the script creates any that are missing (NOLOGIN) before restoring.
# PGHOST must be set, and a server that has a database named "asset" (a live one) is refused unless
# ALLOW_LIVE_CLUSTER=1: the test adds load and disk to the server it runs on.
# KEEP_DB=1 keeps the restored database for a look; it is named in the output.
# Write the result (date, backup, duration, counts) in the operations log: the spec's checklist asks for it.
set -Eeuo pipefail
umask 077

backup="${1:?usage: asset-db-restore-test.sh <backup.dump.age | backup.dump>}"
[[ -f "${backup}" ]] || { echo "no such file: ${backup}" >&2; exit 1; }

: "${PGHOST:?PGHOST: the scratch server (never the live one)}"
if [[ "${ALLOW_LIVE_CLUSTER:-0}" != "1" ]] \
   && [[ "$(psql --no-psqlrc --tuples-only --no-align --dbname=postgres -c "SELECT count(*) FROM pg_database WHERE datname = 'asset'")" != "0" ]]; then
    echo "${PGHOST} has a database named asset: run this on a scratch server (or set ALLOW_LIVE_CLUSTER=1)" >&2
    exit 1
fi

work="$(mktemp -d)"
db="asset_restore_$(date -u +%Y%m%d%H%M%S)"
cleanup() {
    rm -rf -- "${work}"
    if [[ "${KEEP_DB:-0}" != "1" ]]; then dropdb --if-exists "${db}" 2>/dev/null || true; fi
}
trap cleanup EXIT

started=$(date +%s)
dump="${backup}"
if [[ "${backup}" == *.age ]]; then
    : "${AGE_IDENTITY:?AGE_IDENTITY: the private key file that decrypts the backups}"
    dump="${work}/backup.dump"
    age --decrypt --identity "${AGE_IDENTITY}" --output "${dump}" "${backup}"
fi

createdb "${db}"
# the policies (TO asset_app, TO asset_platform) need their roles; owners and grants are skipped (--no-owner/--no-acl)
psql --no-psqlrc --quiet --dbname="${db}" --set ON_ERROR_STOP=1 <<'SQL'
DO $$
DECLARE r text;
BEGIN
    FOREACH r IN ARRAY ARRAY['asset_owner', 'asset_app', 'asset_platform', 'asset_readonly'] LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = r) THEN
            EXECUTE format('CREATE ROLE %I NOLOGIN', r);
        END IF;
    END LOOP;
END
$$;
SQL
pg_restore --exit-on-error --no-owner --no-acl --jobs=2 --dbname="${db}" "${dump}"
restored=$(date +%s)

psql --no-psqlrc --quiet --tuples-only --dbname="${db}" --set ON_ERROR_STOP=1 <<'SQL'
SET row_security = off;
\echo 'Last migration:'
SELECT '  V' || version || ' ' || description || CASE WHEN success THEN '' ELSE ' (FAILED)' END
FROM flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank DESC LIMIT 1;
\echo 'Rows:'
SELECT format('  %-22s %s', t, n) FROM (
    SELECT 'organisation' t, count(*) n FROM organisation UNION ALL
    SELECT 'app_user', count(*) FROM app_user UNION ALL
    SELECT 'membership', count(*) FROM membership UNION ALL
    SELECT 'branch', count(*) FROM branch UNION ALL
    SELECT 'audit_log', count(*) FROM audit_log
) counts;
\echo 'Newest audit entry:'
SELECT '  ' || coalesce(max(occurred_at)::text, '(none)') FROM audit_log;
SQL

echo "Restored ${backup} into ${db} in $(( restored - started )) s."
if [[ "${KEEP_DB:-0}" == "1" ]]; then echo "Kept: drop it with  dropdb ${db}"; fi

#!/usr/bin/env bash
# Nightly backup of the asset database (run by asset-db-backup.service, as assetbackup, settings from
# /etc/asset-api/backup.env):
#   1. pg_dump as asset_readonly, custom format (pg_restore can pick tables and run in parallel);
#   2. check that the archive reads back (pg_restore --list);
#   3. encrypt it with age to AGE_RECIPIENT (the private key is not on this server) and delete the clear dump;
#   4. copy the encrypted file and its checksum off-site with rclone, which verifies the upload;
#   5. drop local copies older than KEEP_LOCAL_DAYS; record the time of the last success.
# Lines start with a syslog priority (<3> error, <6> info), so `journalctl -u asset-db-backup -p err` shows failures.
set -Eeuo pipefail
umask 077

: "${PGDATABASE:?PGDATABASE is not set}"
: "${AGE_RECIPIENT:?AGE_RECIPIENT is not set}"
: "${OFFSITE:?OFFSITE is not set}"
BACKUP_DIR="${BACKUP_DIR:-/var/backups/asset}"
KEEP_LOCAL_DAYS="${KEEP_LOCAL_DAYS:-7}"

stamp="$(date -u +%Y%m%dT%H%M%SZ)"
name="asset-${ENVIRONMENT:-db}-${stamp}"
clear="${BACKUP_DIR}/${name}.dump"
sealed="${clear}.age"

cleanup() { rm -f -- "${clear}" "${clear}.part"; }
trap cleanup EXIT
trap 'echo "<3>backup ${name} failed (line ${LINENO}): see the lines above" >&2' ERR

started=$(date +%s)
echo "<6>backup ${name}: dumping ${PGDATABASE} on ${PGHOST:-localhost} as ${PGUSER:-?}"
pg_dump --format=custom --compress=6 --no-password --file="${clear}.part"
mv -- "${clear}.part" "${clear}"

tables=$(pg_restore --list "${clear}" | grep -c ' TABLE DATA ' || true)
if [[ "${tables}" -lt 1 ]]; then
    echo "<3>backup ${name}: the archive holds no table data" >&2
    exit 1
fi

age --encrypt --recipient "${AGE_RECIPIENT}" --output "${sealed}" "${clear}"
rm -f -- "${clear}"
(cd "${BACKUP_DIR}" && sha256sum "${name}.dump.age" > "${name}.dump.age.sha256")
size=$(stat -c %s "${sealed}")

rclone copyto --config "${RCLONE_CONFIG:-/etc/asset-api/rclone.conf}" "${sealed}" "${OFFSITE}/${name}.dump.age"
rclone copyto --config "${RCLONE_CONFIG:-/etc/asset-api/rclone.conf}" "${sealed}.sha256" "${OFFSITE}/${name}.dump.age.sha256"

find "${BACKUP_DIR}" -maxdepth 1 -type f -name 'asset-*.dump.age*' -mtime "+${KEEP_LOCAL_DAYS}" -delete
date -u +%Y-%m-%dT%H:%M:%SZ > "${BACKUP_DIR}/last-success"

echo "<6>backup ${name}: ${tables} tables, ${size} bytes encrypted, copied to ${OFFSITE} in $(( $(date +%s) - started )) s"

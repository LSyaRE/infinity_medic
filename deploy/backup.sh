#!/usr/bin/env bash
# F2 T5, A07, R-23, R-33: daily dump of the compose's own PostgreSQL (self-hosted only; a managed PostgreSQL's PITR
# replaces it). Runbook: docs/operacion/despliegue.md. Host cron, e.g.:
#   30 2 * * * /opt/infinity-clinic/deploy/backup.sh >> /var/log/clinic-backup.log 2>&1
# Dumps and their copy go on encrypted disks (R-23): this script does not encrypt, the runbook checks the disks.
# Settings (environment, else deploy/.env): BACKUP_DIR (/var/backups/clinic), BACKUP_COPY_HOST_DIR (off-site copy),
# BACKUP_RETENTION_DAYS (35).
set -euo pipefail
cd "$(dirname "$0")"

env_value() { [ -f .env ] && grep -E "^$1=" .env | tail -n 1 | cut -d= -f2- || true; }
dir="${BACKUP_DIR:-$(env_value BACKUP_DIR)}"; dir="${dir:-/var/backups/clinic}"
copy="${BACKUP_COPY_HOST_DIR:-$(env_value BACKUP_COPY_HOST_DIR)}"
days="${BACKUP_RETENTION_DAYS:-$(env_value BACKUP_RETENTION_DAYS)}"; days="${days:-35}"

mkdir -p "$dir"
chmod 700 "$dir"
name="clinic-$(date -u +%Y%m%d-%H%M%S).dump"
trap 'rm -f "$dir/$name.tmp"' EXIT

docker compose exec -T postgres sh -c 'pg_dump -Fc -U "$POSTGRES_USER" -d "$POSTGRES_DB"' > "$dir/$name.tmp"
# A dump pg_restore cannot read is no backup: fail now, not on the day it is needed.
docker compose exec -T postgres pg_restore --list < "$dir/$name.tmp" > /dev/null
mv "$dir/$name.tmp" "$dir/$name"
echo "Dump written: $dir/$name"

# R-33: nothing older than the retention stays (-mtime +N means more than N+1 days).
if [ -n "$copy" ] && [ "${copy#<}" = "$copy" ]; then
    cp "$dir/$name" "$copy/$name.tmp"
    mv "$copy/$name.tmp" "$copy/$name"
    find "$copy" -maxdepth 1 -name 'clinic-*.dump' -mtime +"$((days - 1))" -delete
    echo "Copied off this machine: $copy/$name"
else
    echo "WARNING: BACKUP_COPY_HOST_DIR is not set: the dump stays on this machine only" >&2
fi
find "$dir" -maxdepth 1 -name 'clinic-*.dump' -mtime +"$((days - 1))" -delete

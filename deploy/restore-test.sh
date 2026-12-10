#!/usr/bin/env bash
# A07, R-23: weekly restore test of the newest dump of deploy/backup.sh (self-hosted PostgreSQL). Its result goes to
# ops_checks('backup_restore_test') in the live database, and A12 alerts if it fails or stops running.
# Runbook: docs/operacion/despliegue.md. Host cron, e.g.:
#   0 4 * * 0 /opt/infinity-clinic/deploy/restore-test.sh >> /var/log/clinic-restore-test.log 2>&1
set -euo pipefail
cd "$(dirname "$0")"

env_value() { [ -f .env ] && grep -E "^$1=" .env | tail -n 1 | cut -d= -f2- || true; }
dir="${BACKUP_DIR:-$(env_value BACKUP_DIR)}"; dir="${dir:-/var/backups/clinic}"
test_db=clinic_restore_test

pg() { docker compose exec -T postgres sh -c "$1"; }
pg "dropdb --if-exists -U \"\$POSTGRES_USER\" $test_db && createdb -U \"\$POSTGRES_USER\" $test_db"
trap 'pg "dropdb --if-exists -U \"\$POSTGRES_USER\" $test_db" || true' EXIT

latest="$(ls -1 "$dir"/clinic-*.dump 2>/dev/null | sort | tail -n 1 || true)"
if [ -z "$latest" ]; then
    echo "No dump in $dir: the check is recorded as failed" >&2
elif ! pg "pg_restore --no-owner -U \"\$POSTGRES_USER\" -d $test_db" < "$latest"; then
    echo "pg_restore of $latest failed: the check is recorded as failed" >&2
fi

# Always runs, so a missing or broken dump is recorded as a failure instead of going unseen.
docker compose run --rm -T server verify-restore "jdbc:postgresql://postgres:5432/$test_db"

#!/usr/bin/env bash
# Run from the project root on a Linux deployment host.
set -euo pipefail
umask 077
backup_dir="${GATE_BACKUP_DIR:-$PWD/backups/server}"
mkdir -p "$backup_dir"
archive="$backup_dir/gate-$(date -u +%Y%m%dT%H%M%SZ)-$$.dump"
docker compose --env-file .env.demo -f compose.demo.yml exec -T postgres pg_dump -U gate -d gate --format=custom --no-owner --no-privileges > "$archive"
test -s "$archive"
sha256sum "$archive" > "$archive.sha256"
printf 'Backup created: %s\n' "$archive"

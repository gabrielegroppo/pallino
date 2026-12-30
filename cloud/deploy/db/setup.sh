#!/bin/bash
# Creates the passwords that are missing and starts the stack. Safe to run again: it never replaces a password.
# With DATA_VOLUME naming a restored cluster, set-passwords gives its roles the passwords in ./secrets.
# Usage (root): ./setup.sh [set-passwords]
set -euo pipefail
cd "$(dirname "$0")"
umask 077
mkdir -p secrets admin
for role in superuser pallino backup_wal backup_dump; do
  [ -s "secrets/$role" ] || openssl rand -hex 24 | tr -d '\n' > "secrets/$role"
done
chown -R 999:999 secrets # postgres in the image
chmod 700 secrets admin
chmod 400 secrets/*
if [ "${1:-}" = set-passwords ]; then
  docker compose up -d --wait postgres
  docker compose exec -T -u postgres postgres bash -c 'psql -v ON_ERROR_STOP=1 -XqAt -U postgres \
    -v s="$(cat /run/secrets/superuser)" -v a="$(cat /run/secrets/pallino)" \
    -v w="$(cat /run/secrets/backup_wal)" -v d="$(cat /run/secrets/backup_dump)"' <<'SQL'
SET log_statement = 'none';
ALTER ROLE postgres PASSWORD :'s';
ALTER ROLE pallino PASSWORD :'a';
ALTER ROLE backup_wal PASSWORD :'w';
ALTER ROLE backup_dump PASSWORD :'d';
SQL
  echo "passwords set"
fi
docker compose up -d --wait
docker compose ps --format '{{.Service}}: {{.Status}}'

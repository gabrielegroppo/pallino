#!/bin/bash
# Run once, when the cluster is created: the roles, the database and the access the backups need.
set -euo pipefail
psql -v ON_ERROR_STOP=1 --no-psqlrc -U postgres -d postgres \
  -v app="$(cat /run/secrets/pallino)" -v wal="$(cat /run/secrets/backup_wal)" -v dump="$(cat /run/secrets/backup_dump)" <<'SQL'
CREATE ROLE pallino LOGIN PASSWORD :'app';
CREATE DATABASE pallino OWNER pallino;
REVOKE ALL ON DATABASE pallino FROM PUBLIC;
-- Physical backups and the WAL stream: replication, no access to the tables.
CREATE ROLE backup_wal LOGIN REPLICATION PASSWORD :'wal';
GRANT EXECUTE ON FUNCTION pg_switch_wal() TO backup_wal;
GRANT CONNECT ON DATABASE pallino TO backup_wal;
-- Logical dumps: read only.
CREATE ROLE backup_dump LOGIN PASSWORD :'dump';
GRANT pg_read_all_data TO backup_dump;
GRANT CONNECT ON DATABASE pallino TO backup_dump;
SQL
echo 'host replication backup_wal samenet scram-sha-256' >> "$PGDATA/pg_hba.conf"

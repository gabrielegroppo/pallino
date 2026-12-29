#!/bin/bash
# Rebuilds the cluster from Databasus's backups, starts it without a network and asks it a question. It never writes to
# the volume in use: without -v everything is thrown away (a drill), with -v the result stays in that new volume, which
# docs/RUNBOOK.md says how to put in use.
# Usage (root): ./restore.sh [-t 'YYYY-MM-DD HH:MM:SS' (UTC; default: the latest)] [-v new-volume] [-q query]
set -euo pipefail
cd "$(dirname "$0")"
at='' volume='' keep=''
query="select 'users', count(*) from users union all select 'notes', count(*) from notes union all select 'tasks', count(*) from tasks"
while getopts t:v:q: o; do case $o in t) at=$OPTARG ;; v) volume=$OPTARG ;; q) query=$OPTARG ;; *) exit 2 ;; esac; done
if [ -n "$at" ] && ! [[ $at =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}\ [0-9]{2}:[0-9]{2}:[0-9]{2}(\.[0-9]+)?$ ]]; then
  echo "-t takes a UTC time like '2026-12-29 14:51:16'" >&2; exit 2
fi
if [ -n "$volume" ] && docker volume inspect "$volume" >/dev/null 2>&1; then
  echo "the volume $volume exists already: name a new one" >&2; exit 2
fi
image=$(docker compose config --images postgres | grep postgres)
work=$(mktemp -d /var/tmp/pallino-restore.XXXXXX)
target=${volume:-$(basename "$work" | tr . -)}
cleanup() { rm -rf "$work"; [ -n "$keep" ] || docker volume rm "$target" >/dev/null 2>&1 || true; }
trap cleanup EXIT
./databasus.py download "$work" ${at:+"$at"}
chmod 755 "$work"; chmod 644 "$work"/*
echo "downloaded $(stat -c %s "$work/set.tar") bytes"
docker volume create "$target" >/dev/null
docker run --rm -i --network none --user postgres -v "$work:/in:ro" -v "$target:/var/lib/postgresql" \
  -e AT="$at" -e Q="$query" "$image" bash -s <<'C'
set -euo pipefail
bin=/usr/lib/postgresql/18/bin
cd /tmp
sh /in/recovery.sh --pg-bin $bin --verify-backups ${AT:+--target-time "$AT+00"} /in/set.tar /var/lib/postgresql > log 2>&1 ||
  { tail -20 log; exit 1; }
data=/var/lib/postgresql/18/docker
test -s $data/PG_VERSION && chmod 700 $data
$bin/pg_ctl -D $data -o "-c listen_addresses='' -c unix_socket_directories=/tmp" -l pg.log -w -t 600 start > /dev/null ||
  { tail -20 pg.log; exit 1; }
for _ in $(seq 1200); do [ "$(psql -h /tmp -XAtc 'select pg_is_in_recovery()')" = f ] && break; sleep 0.5; done
[ "$(psql -h /tmp -XAtc 'select pg_is_in_recovery()')" = f ]
grep -E 'recovery stopping|last completed transaction|recovery complete' pg.log || true
psql -h /tmp -XAt -d pallino -c "$Q"
$bin/pg_ctl -D $data -m fast -w stop > /dev/null
C
if [ -n "$volume" ]; then keep=1; echo "RESTORED in the volume $volume"; else echo "DRILL PASSED, nothing kept"; fi

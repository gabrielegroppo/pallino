#!/bin/bash
# Takes the images of notes back from Databasus's backup and checks every one: the name of a file is the SHA-256 of its
# content. Without -v everything is thrown away (a drill); with -v the images that volume lacks, or has spoiled, are put
# in it. Nothing else in it is touched, so it can be the volume in use, with the API running.
# Usage (root): ./restore-images.sh [-t 'YYYY-MM-DD HH:MM:SS' (UTC; default: the latest backup)] [-v volume]
set -euo pipefail
cd "$(dirname "$0")"
at='' volume=''
while getopts t:v: o; do case $o in t) at=$OPTARG ;; v) volume=$OPTARG ;; *) exit 2 ;; esac; done
if [ -n "$at" ] && ! [[ $at =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}\ [0-9]{2}:[0-9]{2}:[0-9]{2}$ ]]; then
  echo "-t takes a UTC time like '2026-12-29 14:51:16'" >&2; exit 2
fi
if [ -n "$volume" ] && ! docker volume inspect "$volume" >/dev/null 2>&1; then
  echo "no volume $volume: docker volume create $volume" >&2; exit 2
fi
work=$(mktemp -d /var/tmp/pallino-images.XXXXXX)
trap 'rm -rf "$work"' EXIT
./databasus.py download-images "$work" ${at:+"$at"}
# Which images the notes have, as the database knows them now
docker compose exec -T -u postgres postgres psql -XAt -d pallino \
  -c "select distinct encode(sha256, 'hex') from blobs order by 1" > "$work/known"
chown -R 10001:10001 "$work"
docker run --rm -i --network none --read-only --cap-drop ALL -v "$work:/work" \
  ${volume:+--mount "type=volume,source=$volume,target=/images"} pallino-db-images sh -s "${volume:+put}" <<'C'
set -eu
umask 077
mkdir /work/new && cd /work/new
tar -xzf ../images.tar.gz
# The files that are what their name says, as "hash path"; the others are counted and left out
find . -type f -exec sha256sum {} + > ../sums
awk '{ n = split($2, p, "/"); if (p[n] == $1) print }' ../sums | sort > ../good
total=$(wc -l < ../sums) good=$(wc -l < ../good)
echo "$good images in the backup, $((total - good)) spoiled"
cut -d' ' -f1 ../good > ../have
if [ "${1:-}" = put ]; then
  put=0
  mkdir -p /images/tmp
  while read -r hash file; do
    to=/images/$(echo "$hash" | cut -c1-2)/$(echo "$hash" | cut -c3-4)
    if [ -f "$to/$hash" ] && [ "$(sha256sum < "$to/$hash" | cut -d' ' -f1)" = "$hash" ]; then continue; fi
    mkdir -p "$to"
    cp "$file" "/images/tmp/restore-$hash" && chmod 600 "/images/tmp/restore-$hash" && mv "/images/tmp/restore-$hash" "$to/$hash"
    put=$((put + 1))
  done < ../good
  echo "$put put in the volume"
  find /images -type f -not -path '/images/tmp/*' | sed 's,.*/,,' | sort > ../have
fi
missing=$(grep -vxFf ../have ../known | wc -l)
echo "$(wc -l < ../known) images in the database, $missing of them not here"
[ "$good" = "$total" ]
C
if [ -n "$volume" ]; then echo "RESTORED in the volume $volume"; else echo "DRILL PASSED, nothing kept"; fi

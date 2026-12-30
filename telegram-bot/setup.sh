#!/bin/bash
# Asks for the settings that are missing, without showing the secret ones, writes them in ./.env and starts the bot.
# Safe to run again. A setting named on the command line is asked for again, to replace it.
# Usage (root): ./setup.sh [TELEGRAM_TOKEN] [TELEGRAM_OWNER_ID] [PALLINO_KEY]
set -euo pipefail
cd "$(dirname "$0")"
umask 077
touch .env

# ask <name> <what it is> <pattern> [secret]
ask() {
  local name=$1 what=$2 pattern=$3 silent=() value
  if grep -q "^$name=." .env && [[ " $again " != *" $name "* ]]; then return; fi
  [ -z "${4:-}" ] || silent=(-s)
  while true; do
    read -r "${silent[@]}" -p "$what: " value
    [ -z "${4:-}" ] || echo
    value=${value//[[:space:]]/}
    [[ ! $value =~ $pattern ]] || break
    echo "  that doesn't look right: try again"
  done
  # a new file put in its place, so that a stop halfway leaves the old one
  { grep -v "^$name=" .env || true; printf '%s=%s\n' "$name" "$value"; } > .env.new
  mv .env.new .env
}

again=$*
ask TELEGRAM_TOKEN "Token of the bot, from @BotFather (hidden)" '^[0-9]+:[A-Za-z0-9_-]{30,}$' secret
ask TELEGRAM_OWNER_ID "Your numeric Telegram ID" '^[0-9]+$'
ask PALLINO_KEY "API key of Pallino, only Tasks: Create (hidden)" '^pallino_[A-Za-z0-9_-]+$' secret

chmod 644 bot.mjs # the container reads it as another user
since=$(date +%s)
docker compose up -d --force-recreate
for _ in $(seq 30); do
  log=$(docker compose logs --no-log-prefix --since "$since" bot)
  if [[ $log == *"è pronto"* ]]; then echo "$log"; exit 0; fi
  if [[ $log == *" fermo"* ]]; then break; fi
  sleep 1
done
echo "$log"
docker compose stop
echo "The bot didn't start: the lines above say why. ./setup.sh NAME asks for that setting again." >&2
exit 1

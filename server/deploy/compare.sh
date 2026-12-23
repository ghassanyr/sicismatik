#!/usr/bin/env bash
# Checks that the update from 0.6 kept everything. Only reads.
#   compare.sh <data.db from before> <data.db from after>
set -euo pipefail
old=$1 new=$2 status=0
same() {
  local a b
  a=$(sqlite3 -readonly "$old" "$2") b=$(sqlite3 -readonly "$new" "${3:-$2}")
  if [[ $a == "$b" ]]; then echo "ok      $1: $(grep -c . <<<"$a" || true)"; else echo "DIFFERS $1"; diff <(echo "$a") <(echo "$b") || true; status=1; fi
}
# The four fixed players of 0.6 that nobody ever used are left out.
players="SELECT id, name, color, photo, position FROM players WHERE name != '' OR id IN (SELECT player FROM logs) ORDER BY id"
week="date(at, '+3 hours', 'weekday 0', '-6 days')"
same players "$players"
same logs 'SELECT id, player, by, type, at, deleted, note, size, rating, duration, created FROM logs ORDER BY id'
same reactions 'SELECT id, log, player, emoji, deleted FROM reactions ORDER BY id'
same "scores per week and player" "SELECT week, player, shits, pisses, points FROM week_scores ORDER BY week, player" \
  "SELECT $week AS week, player, sum(type = 'shit'), sum(type = 'piss'), sum(CASE type WHEN 'shit' THEN 3 ELSE 1 END) FROM logs WHERE deleted = FALSE GROUP BY week, player ORDER BY week, player"
strays=$(sqlite3 -readonly "$new" "SELECT (SELECT count(*) FROM logs WHERE \`group\` NOT IN (SELECT id FROM groups)) + (SELECT count(*) FROM players WHERE \`group\` NOT IN (SELECT id FROM groups))")
[[ $strays == 0 ]] && echo "ok      everything is in a group" || { echo "DIFFERS $strays without a group"; status=1; }
exit $status

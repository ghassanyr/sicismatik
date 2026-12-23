#!/usr/bin/env bash
# Succeeds when a database is from before there were groups. When in doubt it says yes, because that is the careful answer.
#   is-0.6.sh <data.db>
[[ -e $1 ]] || exit 1 # nothing there yet, so nothing to lose
[[ $(sqlite3 -readonly "$1" "SELECT count(*) FROM sqlite_master WHERE type = 'table' AND name = 'groups'" 2>/dev/null) != 1 ]]

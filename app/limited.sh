#!/usr/bin/env bash
# Runs a command so that it cannot hurt the live services on this machine:
#   ./limited.sh <megabytes> <seconds> <command...>
# It won't start when memory is short, and it is killed at the memory or time limit.
set -euo pipefail
limit=$1 seconds=$2
shift 2
spare() { awk '/^MemAvailable/ { print int($2 / 1024) }' /proc/meminfo; }
# The step before this one may still be giving its memory back.
for _ in {1..15}; do (( $(spare) >= limit + 250 )) && break; sleep 1; done
if (( $(spare) < limit + 250 )); then
  echo "Only $(spare) MB of memory is free, this needs $limit MB plus some room. Not starting." >&2
  exit 75
fi
exec systemd-run --user --scope --quiet \
  -p MemoryMax="${limit}M" -p RuntimeMaxSec="$seconds" -p CPUWeight=20 -p IOWeight=20 \
  -- choom -n 1000 -- nice -n 10 "$@"

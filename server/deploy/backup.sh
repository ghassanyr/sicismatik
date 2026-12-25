#!/usr/bin/env bash
# PocketBase makes a backup every night, but inside the folder it is a backup of. This copies the newest one
# to where only root can reach it, after checking that it is whole. Installed by install.sh, runs every night.
#
# To bring one back:
#   systemctl stop @NAME@ && mv /var/lib/@NAME@ /var/lib/@NAME@.old
#   install -d -m 700 /var/lib/@NAME@ && unzip -q /var/backups/@NAME@/<day>.zip -d /var/lib/@NAME@
#   chown -R sicmatik:sicmatik /var/lib/@NAME@ && systemctl start @NAME@
set -euo pipefail
from=/var/lib/@NAME@/backups to=/var/backups/@NAME@
newest=$(find "$from" -name '*.zip' -mmin -1500 -printf '%T@ %p\n' | sort -n | tail -1 | cut -d' ' -f2-)
[[ -n $newest ]] || { echo "no backup was made in the last day" >&2; exit 1; }

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
unzip -q "$newest" -d "$tmp"
[[ $(sqlite3 "$tmp/data.db" 'PRAGMA integrity_check') == ok ]] || { echo "$newest is damaged" >&2; exit 1; }

install -d -m 700 "$to"
install -m 600 "$newest" "$to/$(date +%F).zip"
find "$to" -name '*.zip' -mtime +7 -delete # the privacy page promises that deleted accounts are gone in 10 days
echo "$to/$(date +%F).zip: $(sqlite3 "$tmp/data.db" 'SELECT count(*) FROM logs') logs"

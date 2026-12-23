#!/usr/bin/env bash
# The move from 0.6 to accounts, once. Ends the old app for everyone.
#   sudo ./switch.sh <domain>          move, compare, and go back to 0.6 if anything differs
#   sudo ./switch.sh back <backup>     go back later. What was logged in between stays in /var/lib/<name>.1.0-...
set -euo pipefail
name=sicmatik
here=$(cd "$(dirname "$0")" && pwd)
data=/var/lib/$name

newest() { find /var/backups -maxdepth 1 -name "$name-0.6-*" ! -name '*.part' | sort | tail -1; }

back() {
  local backup=$1
  [[ -d $backup/data && -d $backup/app ]] || { echo "$backup is not a complete backup" >&2; exit 1; }
  systemctl disable --quiet --now "$name-backup.timer" 2>/dev/null || true
  systemctl stop "$name"
  mv "$data" "$data.1.0-$(date +%Y%m%d-%H%M%S)"
  rm -rf "/opt/$name"
  cp -a "$backup/data" "$data"
  cp -a "$backup/app" "/opt/$name"
  cp -a "$backup/unit" "/etc/systemd/system/$name.service"
  cp -a "$backup/site" "/etc/nginx/sites-available/$name"
  systemctl daemon-reload
  systemctl start "$name"
  nginx -t 2>/dev/null && systemctl reload nginx
  echo "0.6 is back"
}

if [[ $1 == back ]]; then back "$2"; exit; fi

domain=$1 last=$(newest)
"$here/is-0.6.sh" "$data/data.db" || { echo "the live server isn't 0.6 any more" >&2; exit 1; }
if SWITCH=yes "$here/install.sh" "$domain" live && "$here/compare.sh" "$(newest)/data/data.db" "$data/data.db"; then
  # The test server had the domain until now.
  systemctl disable --quiet --now sicmatik-test sicmatik-test-backup.timer 2>/dev/null || true
  rm -f /etc/nginx/sites-enabled/sicmatik-test
  systemctl reload nginx
  echo "moved. To go back: $here/switch.sh back $(newest)"
else
  echo "something went wrong, going back" >&2
  if [[ $(newest) != "$last" ]]; then back "$(newest)"; else systemctl start "$name"; fi
  exit 1
fi

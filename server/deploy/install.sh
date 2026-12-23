#!/usr/bin/env bash
# Installs or updates the server. Safe to run again.
#   sudo ./install.sh <domain> test     a second server next to the live one, with its own data
#   sudo ./install.sh <domain> live     the real one. Coming from 0.6 this ends the old app, see below.
#
# GOOGLE_CLIENT_ID=... in /etc/sicmatik/env is the "web" client ID that sign-ins are for.
set -euo pipefail
usage="usage: install.sh <domain> test|live"
domain=${1:?$usage} which=${2:?$usage}
case $which in
  live) name=sicmatik port=8090 ;;
  test) name=sicmatik-test port=8091 ;;
  *) echo "$usage" >&2; exit 2 ;;
esac
version=0.43.3
sha256=9e34bd66faa6fbb972d17964f980a47947c1f1e8175edaecc9ad02845f07f607
here=$(cd "$(dirname "$0")" && pwd)
app=/opt/$name data=/var/lib/$name

# From shared key to accounts: every phone with the old app stops working, and only a backup leads back.
if [[ $which == live ]] && "$here/is-0.6.sh" "$data/data.db"; then
  if [[ ${SWITCH:-} != yes ]]; then
    echo "The live server still has version 0.6. Updating it ends the old app for everyone. If today is the day: SWITCH=yes" >&2
    exit 1
  fi
  systemctl stop "$name"
  backup=/var/backups/$name-0.6-$(date +%Y%m%d-%H%M%S)
  install -d -m 700 "$backup.part"
  cp -a "$data" "$backup.part/data"
  cp -a "$app" "$backup.part/app"
  cp -a "/etc/systemd/system/$name.service" "$backup.part/unit"
  cp -a "/etc/nginx/sites-available/$name" "$backup.part/site"
  mv "$backup.part" "$backup" # the name without .part means that it is complete
  echo "backup in $backup"
fi

id sicmatik &>/dev/null || useradd --system --home-dir /var/lib/sicmatik --shell /usr/sbin/nologin sicmatik
install -d -m 755 "$app" /etc/sicmatik
[[ -f /etc/sicmatik/env ]] || install -m 644 /dev/null /etc/sicmatik/env

if ! "$app/pocketbase" --version 2>/dev/null | grep -q " $version\$"; then
  tmp=$(mktemp -d)
  trap 'rm -rf "$tmp"' EXIT
  curl -fsSL -o "$tmp/pb.zip" \
    "https://ganigeorgiev.com/meta/pocketbase/pocketbase/download/v$version/pocketbase_${version}_linux_amd64.zip"
  echo "$sha256  $tmp/pb.zip" | sha256sum --check --quiet
  unzip -q "$tmp/pb.zip" pocketbase -d "$tmp"
  install -m 755 "$tmp/pocketbase" "$app/pocketbase.new"
  mv "$app/pocketbase.new" "$app/pocketbase"
fi

rm -rf "$app/pb_hooks" "$app/pb_migrations" "$app/web"
cp -r "$here/../pb_hooks" "$here/../pb_migrations" "$here/../web" "$app/"
chown -R root:root "$app"
chmod -R u=rwX,go=rX "$app"

fill() { sed -e "s|@NAME@|$name|g" -e "s|@PORT@|$port|g" -e "s|@DOMAIN@|$domain|g" "$here/$1"; }

fill sicmatik.service > "/etc/systemd/system/$name.service"
systemctl daemon-reload
systemctl enable --quiet "$name"
systemctl restart "$name"
for _ in $(seq 50); do
  curl -fsS -o /dev/null "http://127.0.0.1:$port/api/health" 2>/dev/null && break
  sleep 0.2
done
curl -fsS -o /dev/null "http://127.0.0.1:$port/api/health" || { journalctl -u "$name" -n 30 --no-pager; exit 1; }
echo "$name runs PocketBase $version on port $port"

fill command.sh | install -m 755 /dev/stdin "/usr/local/bin/$name"
fill backup.sh | install -m 755 /dev/stdin "$app/backup"
cat > "/etc/systemd/system/$name-backup.service" <<EOF
[Service]
Type=oneshot
ExecStart=$app/backup
EOF
cat > "/etc/systemd/system/$name-backup.timer" <<EOF
[Timer]
OnCalendar=*-*-* 01:20 UTC
Persistent=true
[Install]
WantedBy=timers.target
EOF
systemctl daemon-reload
systemctl enable --quiet --now "$name-backup.timer"
grep -q '^GOOGLE_CLIENT_ID=.' /etc/sicmatik/env || echo "TO DO: nobody can sign in until GOOGLE_CLIENT_ID is in /etc/sicmatik/env"

# --- the outside ---------------------------------------------------------------
if ! getent ahostsv4 "$domain" | awk '{ print $1 }' | grep -qxFf <(hostname -I | tr ' ' '\n' | grep .); then
  echo "TO DO: $domain doesn't point to this machine yet. Run this again when it does."
  exit 0
fi

# Puts a site file in place. If nginx rejects it, takes it out again and leaves nginx as it was.
site() {
  local file=/etc/nginx/sites-available/$name old
  old=$(mktemp)
  cp "$file" "$old" 2>/dev/null || rm -f "$old"
  cat > "$file"
  ln -sfn "$file" "/etc/nginx/sites-enabled/$name"
  if ! check=$(nginx -t 2>&1); then
    echo "$check" >&2
    if [[ -f $old ]]; then mv "$old" "$file"; else rm -f "/etc/nginx/sites-enabled/$name" "$file"; fi
    exit 1
  fi
  rm -f "$old"
  systemctl reload nginx
}

acme=/var/www/sicmatik-acme
install -d -m 755 "$acme"
if [[ ! -f /etc/letsencrypt/live/$domain/fullchain.pem ]]; then
  fill nginx-sicmatik.conf | sed '/^# --- https/,$d' | site # only the part without a certificate
  certbot certonly -n --webroot -w "$acme" -d "$domain" --deploy-hook "systemctl reload nginx"
fi
fill nginx-sicmatik.conf | site
echo "installed on https://$domain"

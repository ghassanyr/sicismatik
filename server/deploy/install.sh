#!/usr/bin/env bash
# Installs or updates the server. Safe to run again.
#   sudo ./install.sh <public-ip>
set -euo pipefail
ip=${1:?usage: install.sh <public-ip>}
version=0.43.3
sha256=9e34bd66faa6fbb972d17964f980a47947c1f1e8175edaecc9ad02845f07f607
here=$(cd "$(dirname "$0")" && pwd)
app=/opt/sicmatik

id sicmatik &>/dev/null || useradd --system --home-dir /var/lib/sicmatik --shell /usr/sbin/nologin sicmatik
install -d -m 755 "$app"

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

rm -rf "$app/pb_hooks" "$app/pb_migrations"
cp -r "$here/../pb_hooks" "$here/../pb_migrations" "$app/"
chown -R root:root "$app"
chmod -R u=rwX,go=rX "$app"

"$here/make-cert.sh" "$ip"

# The shared key the app signs in with.
if [[ ! -f /etc/sicmatik/group-key ]]; then
  (umask 077; openssl rand -hex 24 > /etc/sicmatik/group-key)
fi

install -m 644 "$here/sicmatik.service" /etc/systemd/system/sicmatik.service
systemctl daemon-reload
systemctl enable --quiet sicmatik
systemctl restart sicmatik
for _ in $(seq 50); do
  curl -fsS -o /dev/null http://127.0.0.1:8090/api/health 2>/dev/null && break
  sleep 0.2
done
curl -fsS -o /dev/null http://127.0.0.1:8090/api/health || { journalctl -u sicmatik -n 30 --no-pager; exit 1; }

(cd / && runuser -u sicmatik -- "$app/pocketbase" group-key "$(cat /etc/sicmatik/group-key)" \
  --dir=/var/lib/sicmatik --hooksDir="$app/pb_hooks" --migrationsDir="$app/pb_migrations" --automigrate=false)

# One new site file. If nginx rejects it, take it out again and leave nginx as it was.
install -m 644 "$here/nginx-sicmatik.conf" /etc/nginx/sites-available/sicmatik
ln -sfn /etc/nginx/sites-available/sicmatik /etc/nginx/sites-enabled/sicmatik
if ! check=$(nginx -t 2>&1); then
  echo "$check"
  rm -f /etc/nginx/sites-enabled/sicmatik
  exit 1
fi
systemctl reload nginx
echo "installed, PocketBase $version on https://$ip:8443"

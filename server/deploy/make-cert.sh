#!/usr/bin/env bash
# Creates the self-signed certificate for the server's IP. Does nothing if one exists:
# replacing it means every phone needs a new APK.
#   sudo ./make-cert.sh <ip>
set -euo pipefail
ip=${1:?usage: make-cert.sh <ip>}
dir=/etc/sicmatik/tls

if [[ -f $dir/server.key ]]; then
  echo "certificate already exists, keeping it"
  exit 0
fi
install -d -m 755 /etc/sicmatik
install -d -m 700 "$dir"
umask 077
openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:prime256v1 -nodes -days 9125 \
  -keyout "$dir/server.key" -out "$dir/cert.pem" \
  -subj "/CN=Sicmatik" -addext "subjectAltName=IP:$ip" \
  -addext "extendedKeyUsage=serverAuth" 2>/dev/null
echo "created certificate for $ip"

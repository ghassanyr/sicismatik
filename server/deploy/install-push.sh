#!/usr/bin/env bash
# Turns on push messages with a Firebase service account key.
#   sudo ./install-push.sh <service-account.json>
set -euo pipefail
file=${1:?usage: install-push.sh <service-account.json>}
dir=/etc/sicmatik/push

install -d -m 750 -g sicmatik "$dir"
(umask 077; python3 -I - "$file" "$dir" <<'PY'
import json, sys
account, folder = json.load(open(sys.argv[1])), sys.argv[2]
open(f"{folder}/key.pem", "w").write(account["private_key"])
json.dump({k: account[k] for k in ("project_id", "client_email", "token_uri")}, open(f"{folder}/config.json", "w"))
PY
)
chown root:sicmatik "$dir"/key.pem "$dir"/config.json
chmod 640 "$dir"/key.pem "$dir"/config.json
systemctl restart sicmatik
echo "push is on for $(python3 -I -c 'import json,sys; print(json.load(open(sys.argv[1]))["project_id"])' "$dir/config.json")"

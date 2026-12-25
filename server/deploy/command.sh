#!/bin/sh
# Runs a PocketBase command on this server's own data. Installed by install.sh.
#   sudo @NAME@ reports                      what people reported
#   sudo @NAME@ reports <id> ok|clear|ban    leaves it, takes it away, or closes the account
#   sudo @NAME@ moderator <name>             sends new reports to someone's phone
#   sudo @NAME@ claim-codes                  codes for players from before there were accounts
cd /
set -a
. /etc/sicmatik/env
PUSH_DIR=/etc/sicmatik/push
set +a
exec runuser -u sicmatik -- /opt/@NAME@/pocketbase "$@" --dir=/var/lib/@NAME@ --hooksDir=/opt/@NAME@/pb_hooks --migrationsDir=/opt/@NAME@/pb_migrations --automigrate=false

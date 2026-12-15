#!/bin/sh
set -eu
[ "$RENEWED_LINEAGE" = /etc/letsencrypt/live/ezcall-signal ] || exit 0
cd /opt/ezcall
nginx -t
for f in fullchain.pem privkey.pem; do
  install -m 0640 -g 65534 "$RENEWED_LINEAGE/$f" "turn/$f.next"
  mv "turn/$f.next" "turn/$f"
done
systemctl reload nginx
docker compose restart turn

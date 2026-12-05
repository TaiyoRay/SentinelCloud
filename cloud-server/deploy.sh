#!/usr/bin/env bash
# Run from the laptop:  bash cloud-server/deploy.sh
# Copies the server to ~/apps/sentinel-cloud on the home server, rebuilds and restarts it, and checks health.
# Never touches ./data on the box.
# The box's ssh address comes from $SENTINEL_CLOUD_HOST, or from cloud-server/.deploy-host (git-ignored,
# one line, e.g. user@host) — it is kept out of the repo.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
HOST="${SENTINEL_CLOUD_HOST:-$(cat "$here/.deploy-host" 2>/dev/null || true)}"
[ -n "$HOST" ] || { echo "Set SENTINEL_CLOUD_HOST=user@host or write it to cloud-server/.deploy-host"; exit 1; }
ssh "$HOST" 'mkdir -p ~/apps/sentinel-cloud/data'
scp -q "$here"/{server.mjs,db.mjs,cli.mjs,Dockerfile,docker-compose.yml} "$HOST":apps/sentinel-cloud/
ssh "$HOST" 'cd ~/apps/sentinel-cloud && docker compose up -d --build 2>&1 | tail -3 && for i in $(seq 1 20); do curl -fsS -m 3 http://127.0.0.1:4700/api/v1/health && exit 0; sleep 1; done; echo "NOT HEALTHY"; docker logs --tail 30 sentinel-cloud; exit 1'

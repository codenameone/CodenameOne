#!/usr/bin/env bash
# Start (or restart) the Codename One backend arm in a Linux container: 2 CPUs, 128 MB, on 127.0.0.1:18080.
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
podman rm -f wb-htmx >/dev/null 2>&1 || true
podman run -d --rm --name wb-htmx --cpus 2 --memory 128m -p 127.0.0.1:18080:8080 -v "$HERE/htmx/target:/app:ro" localhost/cn1-headless \
  sh -c 'cp /app/webbench-htmx /tmp/s && chmod +x /tmp/s && cd /tmp && exec ./s' >/dev/null
up=0; for i in $(seq 50); do if curl -sf -o /dev/null http://127.0.0.1:18080/; then up=1; break; fi; sleep 0.2; done
[ $up = 1 ] || { echo "server did not start" >&2; exit 1; }
sleep 1; mkdir -p "$HERE/build"
podman exec wb-htmx awk '/VmRSS/{print $2}' /proc/1/status > "$HERE/build/htmx-idle-rss-kb.txt"   # idle, after one page load

#!/bin/bash
# audit/run.sh <arm> <conns,...> [SECS]: needs a server container first, as orders_grid.py starts it:
#   podman run -d --rm --name ax-srv --cpus 3 --memory 128m -v $WORK/apps:/apps:ro localhost/cn1-headless sh -c "mkdir /arms && cp -r /apps/. /arms/ && sleep 7200"
# strace.sh runs the same way in an image with strace and oha (--pid/--network container:ax-srv --cap-add SYS_PTRACE).
S=${WORK:?dir with apps/<arm>/run}
podman exec -d ax-srv sh -c "cd /tmp && exec taskset -c 0,1 /arms/$1/run"
podman run --rm --name ax-load --network container:ax-srv --pid container:ax-srv -v $(cd $(dirname $0) && pwd):/ax -e SECS=${3:-4} localhost/cn1-headless sh -c "[ -x /ax/lc ] || gcc -O2 -pthread -o /ax/lc /ax/lc.c; python3 /ax/probe.py $1 $2" 2>&1
podman exec ax-srv pkill -f /arms/$1/app; sleep 1

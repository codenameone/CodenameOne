#!/usr/bin/env bash
# Runs the headless comparison and prints one line per run:
#
#   <runtime> <cold|warm> start_ms idle_pss_kb idle_private_kb mapped_kb mapped_files \
#       steady_cpu_pct steady_pss_kb peak_rps peak_p99_ms peak_pss_kb
#
#   run.sh <codenameone-binary> [runs]
#
# RUNTIMES (default: every one) names the runtimes to run, space separated; they
# always run in the order below. CI's performance gate runs "codenameone rust go".
#
# Needs a privileged container (docker run --privileged) to drop the page cache
# before a cold start.
#
#   start     process start to the first answered GET /json
#   idle      memory two seconds after that, with nothing to do
#   steady    a constant 200 requests per second for 10 s, which is a busy
#             gateway: CPU over the window, memory at its end
#   peak      as many requests as 32 connections can drive for 10 s
#
# Every server is pinned to cores 0-1 (a small board's share) and the load
# generator to the rest, so the two never compete for a core. Memory is PSS and
# private from /proc/<pid>/smaps_rollup, summed over the process tree; mapped is
# every distinct file the tree maps, counted once at full size.
set -uo pipefail
RUNS="${2:-5}"
WARMUP_S="${WARMUP_S:-45}"
RUNTIMES="${RUNTIMES:-codenameone go rust node python spring quarkus quarkus-native micronaut micronaut-native spring-native aspnet-core}"
PORT=8080
URL="http://127.0.0.1:$PORT/json"
SERVER_CPUS=0-1
LOAD_CPUS=2-$(( $(nproc) - 1 ))

# Read from the container's own disk, not a bind mount (see ../run.sh).
mkdir -p /opt/cn1 && cp "$1" /opt/cn1/server

# One JDK (Temurin 25) and one heap cap for every JVM arm. Native arms have no heap flag.
JAVA="/opt/jdk/bin/java -Xmx256m"
echo "# host: $(nproc) vCPU container on $(uname -m); server pinned to cores $SERVER_CPUS; JAVA=$JAVA"

now() { date +%s%3N; }

drop_caches() {
    sync
    echo 3 > /proc/sys/vm/drop_caches 2>/dev/null || { echo "run.sh: cannot drop caches; use --privileged" >&2; exit 2; }
}

tree() {
    local c
    echo "$1"
    for c in $(pgrep -P "$1"); do tree "$c"; done
}

memory() {
    local files="" p
    for p in "$@"; do [ -r /proc/$p/smaps_rollup ] && files="$files /proc/$p/smaps_rollup"; done
    [ -n "$files" ] || { echo "0 0"; return; }
    awk '/^Pss:/{pss+=$2} /^Private_(Clean|Dirty):/{priv+=$2} END{printf "%d %d", pss, priv}' $files
}

footprint() {
    local p
    for p in "$@"; do awk '$6 ~ /^\// {print $6}' /proc/$p/maps 2>/dev/null; done | sort -u \
        | while read -r f; do [ -f "$f" ] && stat -c %s "$f"; done \
        | awk '{s+=$1; n++} END{printf "%d %d", s/1024, n}'
}

cpu_ticks() {
    local p t=0
    for p in "$@"; do t=$((t + $(awk '{print $14 + $15}' /proc/$p/stat 2>/dev/null || echo 0))); done
    echo $t
}

run_one() {
    local name="$1" mode="$2"; shift 2
    case " $RUNTIMES " in *" $name "*) ;; *) return ;; esac
    local t0 pid start pids idle fp c0 c1 steady peak rps p99
    if [ "$mode" = cold ]; then
        drop_caches
        # The harness's own tools were just evicted too. Their first exec would be
        # billed to the server's start (curl alone pulls in libcurl, TLS and
        # a dozen more libraries from disk), the same fixed charge for every
        # arm that hid the real difference between a 3 MB binary and a 130 MB
        # JDK. Page them back in; the server's files stay cold.
        curl -s -o /dev/null --max-time 1 "http://127.0.0.1:1/" ; sleep 0.001; date +%s%3N >/dev/null; taskset -c 0 true
    fi
    # A fixed bit of CPU work on a server core and on a load core, timed before every
    # run: the host (a laptop VM) is shared, so a run that overlapped other work shows
    # up as a slow calibration, and summary.py drops it rather than average it in.
    echo "# calib $name $mode $(c0=$(now); taskset -c 0 awk 'BEGIN{for(i=0;i<3000000;i++)s+=i}'; echo $(( $(now) - c0 ))) $(c0=$(now); taskset -c $LOAD_CPUS awk 'BEGIN{for(i=0;i<3000000;i++)s+=i}'; echo $(( $(now) - c0 )))"
    t0=$(now)
    PORT=$PORT taskset -c $SERVER_CPUS "$@" >/tmp/server.log 2>&1 &
    pid=$!
    until curl -sf -o /dev/null --max-time 1 "$URL"; do
        kill -0 $pid 2>/dev/null || { echo "$name $mode failed: $(tail -3 /tmp/server.log)"; return; }
        sleep 0.005
    done
    start=$(( $(now) - t0 ))
    sleep 2
    pids=$(tree $pid)
    idle=$(memory $pids)
    # Where the idle footprint lives, largest mappings first, so a footprint that
    # differs between hosts can be traced to a region (heap, stacks, libc, binary).
    if [ "$name" = codenameone ]; then
        awk '/^[0-9a-f]+-[0-9a-f]+ /{m=$6; if(m=="") m="[anon " $1 "]"} /^Pss:/{p[m]+=$2} END{for(k in p) if(p[k]>=64) print p[k], k}' /proc/$pid/smaps 2>/dev/null \
            | sort -rn | head -12 | sed "s/^/# $mode smaps_kb /" >&2
        echo "# $mode threads=$(ls /proc/$pid/task 2>/dev/null | wc -l)" >&2
    fi
    fp=$(footprint $pids)

    # JIT warm-up for every arm (the native ones just idle through it equally):
    # load for WARMUP_S seconds before anything below is measured. A cold run is
    # about start-up, so it skips the warm-up and its load figures are unwarmed.
    [ "$mode" = warm ] && taskset -c $LOAD_CPUS oha -z ${WARMUP_S}s --no-tui -c 32 "$URL" >/dev/null 2>&1
    c0=$(cpu_ticks $(tree $pid))
    taskset -c $LOAD_CPUS oha -q 200 -z 10s --no-tui -c 4 "$URL" >/dev/null 2>&1
    c1=$(cpu_ticks $(tree $pid))
    steady="$(( (c1 - c0) * 100 / 10 / 100 )).$(( (c1 - c0) % 10 ))"
    local steadyMem; steadyMem=$(memory $(tree $pid) | cut -d' ' -f1)

    taskset -c $LOAD_CPUS oha -z 10s --no-tui -c 32 --output-format json "$URL" >/tmp/peak.json 2>/dev/null &
    local loader=$!
    sleep 8
    local peakMem; peakMem=$(memory $(tree $pid) | cut -d' ' -f1)
    wait $loader
    rps=$(python3 -c "import json;print(int(json.load(open('/tmp/peak.json'))['summary']['requestsPerSec']))" 2>/dev/null || echo '?')
    p99=$(python3 -c "import json;print('%.2f' % (json.load(open('/tmp/peak.json'))['latencyPercentiles']['p99'] * 1000))" 2>/dev/null || echo '?')

    for p in $(tree $pid); do kill -TERM $p 2>/dev/null; done
    wait $pid 2>/dev/null
    while kill -0 $pid 2>/dev/null; do sleep 0.2; done
    sleep 2
    echo "$name $mode $start $idle $fp $steady $steadyMem $rps $p99 $peakMem"
}

for i in $(seq "$RUNS"); do
    # The host is never quiet: record its load average with every round (summary.py prints them).
    echo "# round $i loadavg $(cut -d' ' -f1-3 /proc/loadavg)"
    for mode in cold warm; do
        # The demo's handler is written as an application's is, with no switches.
        run_one codenameone $mode /opt/cn1/server
        run_one go $mode /bench/go/gobench
        run_one rust $mode /bench/rust/target/release/axumbench
        run_one node $mode node /bench/node/server.js
        run_one python $mode /opt/py/bin/uvicorn --app-dir /bench/python --host 127.0.0.1 --port $PORT --log-level warning app:app
        run_one spring $mode $JAVA -jar /bench/spring/target/springbench.jar --server.port=$PORT
        run_one quarkus $mode $JAVA -jar /bench/quarkus/target/quarkus-app/quarkus-run.jar
        run_one quarkus-native $mode /bench/quarkus/target/quarkusbench-1-runner
        run_one micronaut $mode $JAVA -jar /bench/micronaut/target/microbench.jar
        run_one micronaut-native $mode /bench/micronaut-native/target/microbench
        run_one spring-native $mode /bench/spring-native/target/springnative --server.port=$PORT
        run_one aspnet-core $mode /opt/dotnet/dotnet /bench/aspnet-core/out/aspnetbench.dll
    done
done

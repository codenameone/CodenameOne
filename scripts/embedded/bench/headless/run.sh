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
#   start     process start to the first answered GET /json, polled for every
#             half millisecond by a process that forks nothing (see launch)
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
# Codename One prints when it reaches main, the constant pool, listening, its first
# accept, read and write, each with the wall clock; run_one prints them against the
# start's t0. Each is one line to stderr, once per process. Other servers ignore it.
export CN1_STARTUP_PHASES=1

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

# Times a start. The poll used to fork curl and then sleep, and on CI's arm64
# runner one turn of that took about 12 ms, so a start was read in steps of one
# turn: Rust read 8 (answered at the first try), Codename One 20 (the second) and,
# now and then, 33 (the third). The performance gate's ceiling, Rust's start
# times 1.5 plus 20, sat at 32, inside that step, so a start that took one more
# turn than usual failed a job.
#
# The step did not explain everything it was blamed for. One job's warm starts
# read 22, 34 and 35 while its cold starts read 20 to 22, and with this poller
# the same shape came back as 12.6, 37.4 and 37.1 against cold starts of 15 to
# 18: a real delay in the warm starts after the first round, not a late turn.
# CN1_STARTUP_PHASES (below) is set for that reason, so such a start says where
# it spent the time.
#
# This poller is started once, on the load cores, before anything is timed; it
# is handed a sequence number, t0 and the server's pid and answers with that
# number and the milliseconds to the first 2xx answer to GET /json, or "failed"
# once the server has exited. It tries every half millisecond and forks nothing,
# so a start is read to under a millisecond and the poll takes no time from the
# server's cores. The number is what keeps a late answer -- one for a start that
# was given up on -- from being read as the next start's.
POLL_PY='
import socket, sys, time
port = int(sys.argv[1])
request = b"GET /json HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n"
def answered():
    s = socket.socket()
    s.settimeout(1)
    try:
        s.connect(("127.0.0.1", port))
        s.sendall(request)
        head = b""
        while b"\r\n" not in head:
            chunk = s.recv(256)
            if not chunk:
                break
            head += chunk
        status = head.split(None, 2)
        return len(status) > 1 and status[1][:1] == b"2"
    except OSError:
        return False
    finally:
        s.close()
def running(pid):
    try:
        with open("/proc/%d/stat" % pid) as stat:
            return stat.read().rsplit(")", 1)[1].split()[0] != "Z"
    except (OSError, IndexError):
        return False
print("ready", flush=True)
for line in sys.stdin:
    seq, t0, pid = line.split()
    while not answered():
        if not running(int(pid)):
            print(seq, "failed", flush=True)
            break
        time.sleep(0.0005)
    else:
        print(seq, "%.1f" % ((time.time() - float(t0)) * 1000), flush=True)
'
coproc POLLER { taskset -c $LOAD_CPUS python3 -I -c "$POLL_PY" $PORT; }
read -r -t 30 poller <&"${POLLER[0]}" && [ "$poller" = ready ] \
    || { echo "run.sh: the start poller did not start" >&2; exit 2; }

# Reads the poller's answer to request $1 into start, within $2 seconds, passing
# over any answer to an earlier request.
POLL_SEQ=0
poll_answer() {
    local deadline=$((SECONDS + $2)) seq reply left
    while [ $SECONDS -lt $deadline ]; do
        # At least a second: SECONDS can tick between the test and here, and `read -t 0`
        # only asks whether input is waiting -- it fails at once on an answer still coming.
        left=$((deadline - SECONDS))
        [ $left -ge 1 ] || left=1
        read -r -t $left seq reply <&"${POLLER[0]}" || return 1
        if [ "$seq" = "$1" ]; then start=$reply; return 0; fi
    done
    return 1
}

# Starts the server and waits for its first answer: sets pid, and start in ms.
launch() {
    local t0
    t0=$EPOCHREALTIME
    launch_t0=$t0
    PORT=$PORT taskset -c $SERVER_CPUS "$@" >/tmp/server.log 2>&1 &
    pid=$!
    POLL_SEQ=$((POLL_SEQ + 1))
    echo "$POLL_SEQ $t0 $pid" >&"${POLLER[1]}"
    if ! poll_answer $POLL_SEQ 60; then
        # Running and never answering. Stopped here, so this is one failed row and not a
        # job that waits out its own timeout; the poller then answers "failed". If even
        # that is late, the next start passes over it by its number.
        stop_server $pid
        poll_answer $POLL_SEQ 30
        return 1
    fi
    [ "$start" != failed ]
}

# Stops a server and everything it started, and waits until it is gone.
stop_server() {
    local p
    for p in $(tree "$1"); do kill -TERM $p 2>/dev/null; done
    wait "$1" 2>/dev/null
    while kill -0 "$1" 2>/dev/null; do sleep 0.2; done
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
        # billed to what is timed next (taskset starts the server, date times the
        # calibration), the same fixed charge for every arm. The poller is a
        # running process and keeps its pages. Page them back in; the server's
        # files stay cold.
        sleep 0.001; date +%s%3N >/dev/null; taskset -c 0 true
    fi
    # A fixed bit of CPU work on a server core and on a load core, timed before every
    # run: the host (a laptop VM) is shared, so a run that overlapped other work shows
    # up as a slow calibration, and summary.py drops it rather than average it in.
    echo "# calib $name $mode $(c0=$(now); taskset -c 0 awk 'BEGIN{for(i=0;i<3000000;i++)s+=i}'; echo $(( $(now) - c0 ))) $(c0=$(now); taskset -c $LOAD_CPUS awk 'BEGIN{for(i=0;i<3000000;i++)s+=i}'; echo $(( $(now) - c0 )))"
    launch "$@" || { echo "$name $mode failed: $(tail -3 /tmp/server.log)"; return; }
    sleep 2
    pids=$(tree $pid)
    idle=$(memory $pids)
    # Where the idle footprint lives, largest mappings first, so a footprint that
    # differs between hosts can be traced to a region (heap, stacks, libc, binary).
    if [ "$name" = codenameone ]; then
        awk '/^[0-9a-f]+-[0-9a-f]+ /{m=$6; if(m=="") m="[anon " $1 "]"} /^Pss:/{p[m]+=$2} END{for(k in p) if(p[k]>=64) print p[k], k}' /proc/$pid/smaps 2>/dev/null \
            | sort -rn | head -12 | sed "s/^/# $mode smaps_kb /" >&2
        echo "# $mode threads=$(ls /proc/$pid/task 2>/dev/null | wc -l)" >&2
        awk -v t0="$launch_t0" -v mode="$mode" '/^BENCH:PHASE-AT / {
            for (i = 3; i <= NF; i++) if ($i ~ /^epoch_ms=/) {
                printf "# %s phase %s %.2f ms\n", mode, $2, substr($i, 10) - t0 * 1000
            }
        }' /tmp/server.log >&2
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

    stop_server $pid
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
kill "$POLLER_PID" 2>/dev/null

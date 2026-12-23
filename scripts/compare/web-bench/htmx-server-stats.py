#!/usr/bin/env python3
"""htmx-server-stats.py out.json -- server side of the htmx arm, read from the running wb-htmx container:
RSS (idle, after the whole benchmark, peak), and per-request server time measured with oha at concurrency 1
from a second container on the server's own network namespace (loopback, so no VM port-forward in it)."""
import json, subprocess, sys, os
def sh(*a): return subprocess.run(a, capture_output=True, text=True).stdout
here = os.path.dirname(os.path.abspath(__file__))
st = sh("podman", "exec", "wb-htmx", "sh", "-c", "grep -E 'VmRSS|VmHWM' /proc/1/status")
kv = {l.split(':')[0]: int(l.split()[1]) for l in st.splitlines()}
out = {"binary_mb": os.path.getsize(here + "/htmx/target/webbench-htmx") / 1048576, "rss_idle_kb": int(open(here + "/build/htmx-idle-rss-kb.txt").read()), "rss_after_bench_kb": kv["VmRSS"], "rss_peak_kb": kv["VmHWM"],
       "cgroup_memory_events": sh("podman", "exec", "wb-htmx", "cat", "/sys/fs/cgroup/memory.events").split(), "per_request_ms": {}}
for name, path in [("page_1000_rows", "/"), ("filter_fragment_an", "/list?q=an"), ("filter_fragment_empty_1000_rows", "/list"), ("detail_fragment", "/detail/5")]:
    r = sh("podman", "run", "--rm", "--network", "container:wb-htmx", "localhost/cn1-headless", "oha", "-n", "4000", "-c", "1", "--no-tui", "--output-format", "json", "http://127.0.0.1:8080" + path)
    j = json.loads(r); p = j["latencyPercentiles"]
    out["per_request_ms"][name] = {"p50": p["p50"] * 1000, "p99": p["p99"] * 1000, "mean": j["summary"]["average"] * 1000, "ok": j["statusCodeDistribution"]}
json.dump(out, open(sys.argv[1], "w"), indent=1); print(json.dumps(out)[:600])

# Summarises an orders_grid.py run whose rounds were all taken on a busy host.
#   python3 -I samerun_summary.py orders-samerun-rounds.json > orders-samerun-results.json
#
# orders_grid.py keeps only the rounds whose calibration loop ran within 1.5x of
# the fastest, which suits absolute rates. On a host shared with other jobs that
# filter kept one round in six. This summary keeps every round and leads with
# ratios instead: in each round, Codename One's rate over each arm's rate for the
# same cell, then the median of those per-round ratios. The arms of one cell run
# back to back in a rotated order, so a slow stretch of the host lands on
# different arms in different rounds rather than always on one. Absolute medians
# are reported too and are lower than a quiet host gives.
import json, statistics as st, sys

R = json.load(open(sys.argv[1] if len(sys.argv) > 1 else __file__.replace("samerun_summary.py", "orders-samerun-rounds.json")))["rounds"]
arms = list(R[0]["cells"].keys())
cells = [k for k in R[0]["cells"]["cn1"] if "_c" in k]


def cell(r, a, c):
    return r["cells"][a].get(c, {})


def rps(r, a, c):
    v = cell(r, a, c).get("cell", {})
    return v.get("rps", 0) if v.get("errors", 0) == 0 and v.get("server_alive", True) else 0


WORDS = {9: "nine", 10: "ten", 11: "eleven", 12: "twelve"}
out = {"what": "Orders service, " + WORDS.get(len(arms), str(len(arms))) + " arms in one interleaved run of " + str(len(R)) + " rounds; arm64 Linux container, 3 CPUs, 128 MB, server on 2 pinned cores, load generator on 2 others. The host was busy with other work throughout, so absolute rates are below a quiet host's; every ratio is taken inside one round, then the median over rounds.",
       "rounds": len(R), "host_load_avg_1m": [round(r["load_avg_1m"], 1) for r in R], "arms": {}}
for a in arms:
    A = {}
    allc = [cell(r, a, c) for r in R for c in cells]
    s = [x["startup_ms"] for x in allc if x.get("startup_ms")]
    A["startup_ms"] = round(st.median(s)) if s else None
    A["idle_rss_mb"] = round(st.median([x["idle_rss_mb"] for x in allc if "idle_rss_mb" in x]), 1)
    A["oom_cells"] = sum(1 for x in allc if x.get("oom_kills") or x.get("java_oom"))
    for c in cells:
        v = [rps(r, a, c) for r in R]
        rat = [rps(r, "cn1", c) / rps(r, a, c) for r in R if rps(r, a, c) > 0]
        p = [cell(r, a, c).get("cell", {}).get("p99_ms") for r in R if rps(r, a, c) > 0]
        A[c] = {"rps_median": round(st.median(v)), "rounds_served": len(rat),
                "cn1_over_arm_median": round(st.median(rat), 2) if rat else None,
                "cn1_over_arm_min": round(min(rat), 2) if rat else None,
                "p99_ms_median": round(st.median(p), 2) if p else None}
    out["arms"][a] = A
json.dump(out, sys.stdout, indent=1)

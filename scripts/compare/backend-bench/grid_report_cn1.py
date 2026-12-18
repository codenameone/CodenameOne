# Tables for the CN1 re-run of the orders grid (CN1 + Actix, Go net/http, ASP.NET AOT): orders-grid-cn1-results.json -> stdout, and with --write into results.json
# (key orders_grid.cn1_rerun). Same method as grid_report.py.
#   python3 -I grid_report_cn1.py [--write]
import json, os, sys
H = os.path.dirname(os.path.abspath(__file__)); R = json.load(open(H + "/orders-grid-cn1-results.json")); M = R["medians"]; ARMS = R["arms"]
SIZE_KB = {"cn1": 12837, "actix": 3589, "go-std": 5312, "dotnet": 11037}; DEPS = {"cn1": 0, "actix": 156, "go-std": 0, "dotnet": 0}
LABEL = {"cn1": "Codename One backend (ParparVM, musl)", "actix": "Actix Web 4 (Rust)", "go-std": "Go net/http + encoding/json", "dotnet": "ASP.NET Core 8 minimal API, Native AOT"}
def f(x, d=0): return "-" if x is None else ("{:,.%df}" % d).format(x)
CELLS = [("POST_orders_c1", "POST c1"), ("POST_orders_c8", "POST c8"), ("POST_orders_c64", "POST c64"), ("GET_orders_500_c1", "GET c1"), ("GET_orders_500_c8", "GET c8"),
         ("GET_orders_500_c64", "GET c64"), ("GET_orders_list_c1", "list c1"), ("GET_orders_list_c8", "list c8"), ("GET_orders_list_c64", "list c64")]
out = ["| Arm | start ms | idle RSS / PSS MB | steady 200 req/s: CPU% / PSS MB | OOM or dead cells | artifact MB | runtime deps |", "|---|---|---|---|---|---|---|"]
for a in ARMS:
    m = M[a]; out.append("| %s | %s | %s / %s | %s / %s | %d of %d | %s | %s |" % (LABEL[a], f(m["startup_ms"]), f(m["idle_rss_mb"], 1), f(m["idle_pss_mb"], 1), f(m["steady"]["cpu_pct"], 1),
        f(m["steady"]["pss_mb"], 1), m["oom_cells"], m["cells_run"], f(SIZE_KB[a] / 1024.0, 1), DEPS[a]))
for t, k, d in (("req/s (median)", "rps", 0), ("p99 latency ms (median)", "p99_ms", 2)):
    out += ["", t, "", "| Arm | " + " | ".join(l for _, l in CELLS) + " |", "|---|" + "---|" * len(CELLS)]
    for a in ARMS: out.append("| %s | %s |" % (LABEL[a], " | ".join(f(M[a][c][k], d) for c, _ in CELLS)))
print("\n".join(out))
if "--write" in sys.argv:
    J = json.load(open(H + "/results.json")); J["orders_grid"]["cn1"] = "see cn1_rerun"
    J["orders_grid"]["cn1_rerun"] = {"rounds_run": R["rounds_run"], "rounds_kept": R["rounds_kept"], "arms": ARMS, "medians": M, "runtime_commit": os.environ.get("RT_COMMIT", ""),
        "artifact_kb": SIZE_KB, "deps": DEPS, "before_runtime_fixes": "orders-cells-results.json (e.g. POST c8 22,338 req/s, list c8 1,348 req/s)",
        "earlier_rerun": "an intermediate runtime (5 rounds): POST c8 42,469, GET c8 181,932, list c8 4,412 req/s; idle RSS 28.1 MB; steady 1.9% CPU / 51.9 MB PSS; Actix, Go, ASP.NET beside it"}
    json.dump(J, open(H + "/results.json", "w"), indent=1)

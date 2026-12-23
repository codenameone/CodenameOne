# Merge orders-grid-results.json + grid-meta.json into results.json (key "orders_grid") and print the RESULTS.md tables.
#   python3 -I grid_report.py [--write]
import json, os, sys
H = os.path.dirname(os.path.abspath(__file__)); R = json.load(open(H + "/orders-grid-results.json")); Mt = json.load(open(H + "/grid-meta.json"))
M = R["medians"]; ARMS = R["arms"]
LABEL = {"actix": "Actix Web 4 (Rust)", "go-std": "Go net/http + encoding/json", "gin": "Gin (Go)", "express": "Express 4 (Node 18)", "nest": "NestJS 10 (Node 18)",
         "fastapi": "FastAPI + uvicorn (Py 3.11)", "dotnet": "ASP.NET Core 8 minimal API, Native AOT", "spring-jvm": "Spring Boot 3.3 (JVM 21)", "spring-native": "Spring Boot 3.3 (GraalVM native)",
         "quarkus-jvm": "Quarkus 3.15 (JVM 21)", "quarkus-native": "Quarkus 3.15 (GraalVM native)", "micronaut-jvm": "Micronaut 4.6 (JVM 21)",
         "micronaut-native": "Micronaut 4.6 (GraalVM native)", "helidon-jvm": "Helidon 4.1 SE (JVM 21)", "helidon-native": "Helidon 4.1 SE (GraalVM native)",
         "javalin-jvm": "Javalin 6.3 (JVM 21)", "vertx-jvm": "Vert.x 4.5 Web (JVM 21)", "ktor-jvm": "Ktor 2.3 Netty (JVM 21)", "dropwizard-jvm": "Dropwizard 4.0 (JVM 21)",
         "jakarta-jvm": "Jakarta EE 10 on Open Liberty 24 (JVM 21)"}
def f(x, d=0): return "-" if x is None else ("{:,.%df}" % d).format(x)
CELLS = [("POST_orders_c1", "POST c1"), ("POST_orders_c8", "POST c8"), ("POST_orders_c64", "POST c64"), ("GET_orders_500_c1", "GET c1"), ("GET_orders_500_c8", "GET c8"), ("GET_orders_500_c64", "GET c64"),
         ("GET_orders_list_c1", "list c1"), ("GET_orders_list_c8", "list c8"), ("GET_orders_list_c64", "list c64")]
out = ["| Arm | start ms | idle RSS / PSS MB | steady 200 req/s: CPU% / PSS MB | OOM or dead cells | artifact MB | app LOC | runtime deps |", "|---|---|---|---|---|---|---|---|"]
for a in ARMS:
    m = M[a]; t = Mt.get(a, {})
    out.append("| %s | %s | %s / %s | %s / %s | %d of %d | %s | %s | %s |" % (LABEL[a], f(m["startup_ms"]), f(m["idle_rss_mb"], 1), f(m["idle_pss_mb"], 1), f(m["steady"]["cpu_pct"], 1), f(m["steady"]["pss_mb"], 1),
               m["oom_cells"], m["cells_run"], f(t.get("artifact_kb", 0) / 1024.0, 1) if t else "-", t.get("loc", "-"), t.get("deps", "-")))
out += ["", "req/s (median)", "", "| Arm | " + " | ".join(l for _, l in CELLS) + " |", "|---|" + "---|" * len(CELLS)]
for a in ARMS: out.append("| %s | %s |" % (LABEL[a], " | ".join(f(M[a][c]["rps"]) for c, _ in CELLS)))
out += ["", "p99 latency ms (median)", "", "| Arm | " + " | ".join(l for _, l in CELLS) + " |", "|---|" + "---|" * len(CELLS)]
for a in ARMS: out.append("| %s | %s |" % (LABEL[a], " | ".join(f(M[a][c]["p99_ms"], 2) for c, _ in CELLS)))
print("\n".join(out))
if "--write" in sys.argv:
    J = json.load(open(H + "/results.json")); J["orders_grid"] = {"rounds_run": R["rounds_run"], "rounds_kept": R["rounds_kept"], "arms": ARMS, "medians": M, "meta": Mt,
        "cn1": "pending re-run after runtime fixes; previous numbers are in orders-cells-results.json"}
    json.dump(J, open(H + "/results.json", "w"), indent=1)

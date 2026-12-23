import json, os, subprocess, sys, time, socket, threading, resource, urllib.request, urllib.error, hashlib
SECS = float(os.environ.get("SECS", "4")); TCK = os.sysconf("SC_CLK_TCK")
def body(n=20, sku="SKU-WIDGET-%06d", qty=2):
    return json.dumps({"customer": "Ada Lovelace", "email": "ada@example.com",
        "address": {"street": "12 Analytical Engine Way", "city": "London", "region": "Greater London", "postalCode": "N1 9GU", "country": "GB"},
        "lines": [{"sku": (sku % j) if "%" in sku else sku, "description": "Widget number %d for the difference engine" % j, "quantity": qty, "unitPrice": 9.5 + j} for j in range(n)]}, separators=(",", ":"))
def ticks(pid):
    f = open("/proc/%d/stat" % pid).read().rsplit(")", 1)[1].split(); return (int(f[11]) + int(f[12])) / TCK
def lo():
    for l in open("/proc/net/dev"):
        if l.strip().startswith("lo:"): f = l.split(":")[1].split(); return int(f[0]), int(f[1])
def call(port, method, path, data=None):
    req = urllib.request.Request("http://127.0.0.1:%d%s" % (port, path), data=data, method=method, headers={"content-type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=2) as r: return r.status, r.read(), dict(r.headers)
    except urllib.error.HTTPError as e: return e.code, e.read(), dict(e.headers)
def threads(pid):
    al = {}; n = 0
    for t in os.listdir("/proc/%d/task" % pid):
        n += 1
        for l in open("/proc/%d/task/%s/status" % (pid, t)):
            if l.startswith("Cpus_allowed_list"): al[l.split()[1]] = al.get(l.split()[1], 0) + 1
    return n, al
def measure(pid, cmd):
    t0 = ticks(pid); b0 = lo(); r0 = resource.getrusage(resource.RUSAGE_CHILDREN); w0 = time.perf_counter()
    o = subprocess.run(cmd, capture_output=True, text=True).stdout
    w = time.perf_counter() - w0; r1 = resource.getrusage(resource.RUSAGE_CHILDREN); b1 = lo(); t1 = ticks(pid)
    return o, {"srv_cpu_s": t1 - t0, "cli_cpu_s": (r1.ru_utime + r1.ru_stime) - (r0.ru_utime + r0.ru_stime), "wall": w, "lo_bytes": b1[0] - b0[0], "lo_pkts": b1[1] - b0[1]}
def oha(pid, port, method, path, c, data=None):
    cmd = ["taskset", "-c", "2", "oha", "--no-tui", "--output-format", "json", "-z", "%gs" % SECS, "-c", str(c), "-m", method]
    if data is not None: cmd += ["-H", "content-type: application/json", "-d", data]
    o, m = measure(pid, cmd + ["http://127.0.0.1:%d%s" % (port, path)])
    j = json.loads(o); s = j["summary"]; sc = j.get("statusCodeDistribution", {}); n = sum(sc.values())
    out = {"rps": round(s["requestsPerSec"]), "status": sc, "err": j.get("errorDistribution", {}), "oha_bytes_per_resp": round(s.get("sizePerRequest") or 0),
           "p99_ms": round(j["latencyPercentiles"]["p99"] * 1000, 3), "n": n}
    fin(out, m, n); return out
def fin(out, m, n):
    if n:
        out["srv_cpu_s_per_100k"] = round(m["srv_cpu_s"] / n * 1e5, 2); out["srv_cores_used"] = round(m["srv_cpu_s"] / m["wall"], 2)
        out["cli_cores_used"] = round(m["cli_cpu_s"] / m["wall"], 2); out["lo_bytes_per_req"] = round(m["lo_bytes"] / n); out["lo_pkts_per_req"] = round(m["lo_pkts"] / n, 2)
        out["lo_MBps"] = round(m["lo_bytes"] / m["wall"] / 1e6)
def capture():
    srv = socket.socket(); srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); srv.bind(("127.0.0.1", 19999)); srv.listen(1); got = {}
    def acc():
        c, _ = srv.accept(); b = b""
        while b"\r\n\r\n" not in b or len(b.split(b"\r\n\r\n", 1)[1]) < len(body()): b += c.recv(65536)
        got["b"] = b; c.sendall(b"HTTP/1.1 200 OK\r\ncontent-length: 2\r\n\r\n{}"); c.close()
    th = threading.Thread(target=acc); th.start()
    subprocess.run(["oha", "--no-tui", "-n", "1", "-c", "1", "-m", "POST", "-H", "content-type: application/json", "-d", body(), "http://127.0.0.1:19999/orders"], capture_output=True)
    th.join(); h, b = got["b"].split(b"\r\n\r\n", 1)
    print("OHA_REQUEST head:", h.decode().replace("\r\n", " | "), "| body_len", len(b), "body==data", b == body().encode(), flush=True)
def main(arm, cs):
    port = 18091 if arm.startswith("actix") else 18080; data = body()
    class P: pass
    p = P(); p.pid = None
    for _ in range(400):
        for d in os.listdir("/proc"):
            try:
                if d.isdigit() and open("/proc/%s/cmdline" % d).read().split("\0")[0] == "/arms/%s/app" % arm: p.pid = int(d)
            except Exception: pass
        if p.pid: break
        time.sleep(0.01)
    for _ in range(2000):
        try:
            if call(port, "GET", "/hello")[0] == 200: break
        except Exception: time.sleep(0.005)
    try:
        s, b, h = call(port, "POST", "/orders", data.encode()); j = json.loads(b)
        print(arm, "SAMPLE POST", s, "req_bytes", len(data), "resp_bytes", len(b), "lines", len(j["lines"]), "total", j["total"], "id", j.get("id"), "hdr", {k: v for k, v in h.items() if k.lower() != "date"}, "tail", b[-90:].decode())
        s, b, h = call(port, "GET", "/orders/500"); print(arm, "SAMPLE GET", s, "resp_bytes", len(b)); s, b, h = call(port, "GET", "/orders?limit=100"); print(arm, "SAMPLE LIST", s, "resp_bytes", len(b))
        for nm, d in (("qty0", body(qty=0)), ("malformed", data[:-1]), ("truncated", data[:1200]), ("emptysku", body(sku=""))):
            s, b, h = call(port, "POST", "/orders", d.encode()); print(arm, "SAMPLE BAD", nm, s, b[:60])
        oha(p.pid, port, "POST", "/orders", 4, data)
        for c in cs:
            print(arm, "POST c%d" % c, json.dumps(oha(p.pid, port, "POST", "/orders", c, data)), flush=True)
        print(arm, "threads", threads(p.pid))
        print(arm, "GET c8", json.dumps(oha(p.pid, port, "GET", "/orders/500", 8)), flush=True)
        print(arm, "LIST c8", json.dumps(oha(p.pid, port, "GET", "/orders?limit=100", 8)), flush=True)
        print(arm, "HELLO c8", json.dumps(oha(p.pid, port, "GET", "/hello", 8)), flush=True)
        for nm, d in (("qty0", body(qty=0)), ("malformed", data[:-1]), ("truncated", data[:1200])):
            r = oha(p.pid, port, "POST", "/orders", 8, d); print(arm, "BAD c8", nm, json.dumps({k: r[k] for k in ("rps", "status", "err", "oha_bytes_per_resp")}), flush=True)
        open("/tmp/req.bin", "wb").write(("POST /orders HTTP/1.1\r\nhost: 127.0.0.1:%d\r\ncontent-type: application/json\r\naccept: */*\r\ncontent-length: %d\r\n\r\n" % (port, len(data))).encode() + data.encode())
        for c in cs:
            o, m = measure(p.pid, ["taskset", "-c", "2", "/ax/lc", str(port), str(c), str(SECS), "/tmp/req.bin"]); j = json.loads(o); fin(j, m, j["n"]); print(arm, "LC POST c%d" % c, json.dumps(j), flush=True)
    finally: pass
if sys.argv[1] == "capture": capture()
else: main(sys.argv[1], [int(x) for x in sys.argv[2].split(",")])

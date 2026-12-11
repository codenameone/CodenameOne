#!/usr/bin/env python3
"""Drives VtWait: N concurrent requests on each of "/" (Semaphore), "/latch",
"/queue", "/lock", "/monitor" and "/timed";
exit 1 unless every one answers 200 within the timeout.
Usage: vtwait.py BINARY [requests] [concurrency]"""
import socket, subprocess, sys, time, urllib.request, concurrent.futures as cf
binary = sys.argv[1]
total = int(sys.argv[2]) if len(sys.argv) > 2 else 24
conc = int(sys.argv[3]) if len(sys.argv) > 3 else 12
s = socket.socket(); s.bind(("127.0.0.1", 0)); port = s.getsockname()[1]; s.close()
proc = subprocess.Popen([binary, str(port)])
for _ in range(300):
    try:
        urllib.request.urlopen("http://127.0.0.1:%d/slow" % port, timeout=5).read(); break
    except Exception:
        time.sleep(0.1)
def go(path):
    try:
        return urllib.request.urlopen("http://127.0.0.1:%d%s" % (port, path), timeout=20).status
    except urllib.error.HTTPError as e:
        return e.code
    except Exception as e:
        return type(e).__name__
t0 = time.time()
with cf.ThreadPoolExecutor(conc) as ex:
    paths = ["/", "/latch", "/queue", "/lock", "/monitor", "/timed"]
    res = list(ex.map(go, [p for p in paths for _ in range(total)]))
alive = proc.poll() is None
proc.kill()
summary = {}
for r in res:
    summary[r] = summary.get(r, 0) + 1
print("vtwait: alive=%s %.1fs %s" % (alive, time.time() - t0, summary))
sys.exit(0 if alive and summary.get(200, 0) == len(paths) * total else 1)

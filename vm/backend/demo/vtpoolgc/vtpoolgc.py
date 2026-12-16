#!/usr/bin/env python3
"""Drives VtPoolGc: concurrent requests, exit 1 on any non-200 or a dead server.
Usage: vtpoolgc.py BINARY DB_URL [requests] [concurrency]
The database needs table r(id INT PK, name VARCHAR, body TEXT) holding rows
1..200 with name 'name-<id>' and body REPEAT('b<id>-', 40)."""
import socket, subprocess, sys, time, urllib.request, concurrent.futures as cf
binary, url = sys.argv[1], sys.argv[2]
total = int(sys.argv[3]) if len(sys.argv) > 3 else 3000
conc = int(sys.argv[4]) if len(sys.argv) > 4 else 30
s = socket.socket(); s.bind(("127.0.0.1", 0)); port = s.getsockname()[1]; s.close()
proc = subprocess.Popen([binary, str(port), url])
for _ in range(300):
    try:
        urllib.request.urlopen("http://127.0.0.1:%d/" % port, timeout=5).read(); break
    except Exception:
        time.sleep(0.1)
def go(_):
    try:
        return urllib.request.urlopen("http://127.0.0.1:%d/" % port, timeout=30).status
    except urllib.error.HTTPError as e:
        return "%d:%s" % (e.code, e.read().decode()[:60])
    except Exception as e:
        return type(e).__name__
with cf.ThreadPoolExecutor(conc) as ex:
    res = list(ex.map(go, range(total)))
alive = proc.poll() is None
proc.kill()
summary = {}
for r in res:
    summary[r] = summary.get(r, 0) + 1
print("vtpoolgc: alive=%s %s" % (alive, summary))
sys.exit(0 if alive and summary.get(200, 0) == total else 1)

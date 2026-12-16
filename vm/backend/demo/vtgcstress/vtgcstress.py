#!/usr/bin/env python3
"""Drives VtGcStress: a slow upstream, then concurrent requests. Exit 1 on any
non-200 answer or a dead server. Usage: vtgcstress.py BINARY [requests] [conc]"""
import socket, subprocess, sys, threading, time, urllib.request, concurrent.futures as cf
binary = sys.argv[1]; total = int(sys.argv[2]) if len(sys.argv) > 2 else 6000
conc = int(sys.argv[3]) if len(sys.argv) > 3 else 32
up = socket.socket(); up.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
up.bind(("127.0.0.1", 0)); up.listen(512); upPort = up.getsockname()[1]
body = bytes(ord('A') + i % 26 for i in range(64))
def serve(c):
    try:
        c.recv(1); time.sleep(0.004); c.sendall(body[:20]); time.sleep(0.002); c.sendall(body[20:])
    finally:
        c.close()
def accept():
    while True:
        c, _ = up.accept(); threading.Thread(target=serve, args=(c,), daemon=True).start()
threading.Thread(target=accept, daemon=True).start()
s = socket.socket(); s.bind(("127.0.0.1", 0)); port = s.getsockname()[1]; s.close()
proc = subprocess.Popen([binary, str(port), str(upPort)])
for _ in range(200):
    try:
        urllib.request.urlopen("http://127.0.0.1:%d/" % port, timeout=5).read(); break
    except Exception:
        time.sleep(0.1)
def go(_):
    try:
        r = urllib.request.urlopen("http://127.0.0.1:%d/" % port, timeout=30); return r.status
    except urllib.error.HTTPError as e:
        return "500:" + e.read().decode()[:60]
    except Exception as e:
        return type(e).__name__
with cf.ThreadPoolExecutor(conc) as ex:
    res = list(ex.map(go, range(total)))
alive = proc.poll() is None
proc.kill()
bad = [r for r in res if r != 200]
summary = {}
for r in res:
    summary[r] = summary.get(r, 0) + 1
print("vtgcstress: alive=%s %s" % (alive, summary))
sys.exit(0 if alive and not bad else 1)

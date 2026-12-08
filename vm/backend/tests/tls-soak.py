import ssl, socket, sys, time, os, base64, struct, subprocess
port=int(sys.argv[1]); pid=sys.argv[2]; N=int(sys.argv[3]); SILENT=int(sys.argv[4]); DUR=int(sys.argv[5])
ctx=ssl.create_default_context(); ctx.check_hostname=False; ctx.verify_mode=ssl.CERT_NONE
def tls():
    s=socket.create_connection(("127.0.0.1",port),timeout=10); return ctx.wrap_socket(s)
def frame(txt):
    p=txt.encode(); m=os.urandom(4); hdr=bytes([0x81,0x80|len(p)])+m
    return hdr+bytes(b^m[i%4] for i,b in enumerate(p))
def recvframe(s):
    h=s.recv(2); n=h[1]&0x7f; d=b""
    while len(d)<n: d+=s.recv(n-len(d))
    return d.decode()
def ws():
    s=tls(); k=base64.b64encode(os.urandom(16)).decode()
    s.sendall(f"GET /ws HTTP/1.1\r\nHost: x\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: {k}\r\nSec-WebSocket-Version: 13\r\n\r\n".encode())
    r=b""
    while b"\r\n\r\n" not in r: r+=s.recv(4096)
    assert b" 101 " in r, r[:80]; return s
def get():
    t=time.time(); s=tls(); s.sendall(b"GET / HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n")
    r=b""
    while True:
        c=s.recv(4096)
        if not c: break
        r+=c
    s.close(); assert b" 200 " in r and r.endswith(b"ok"), r[:80]; return time.time()-t
def threads():
    return int(subprocess.run(["sh","-c",f"ps -M -p {pid} | tail -n +2 | wc -l"],capture_output=True,text=True).stdout)
print("baseline get %.3fs threads %d"%(get(),threads()))
socks=[ws() for _ in range(N)]
silent=[tls() for _ in range(SILENT)]           # handshake done, never send a byte
raw=[socket.create_connection(("127.0.0.1",port)) for _ in range(SILENT)]  # no handshake at all
print("opened %d ws + %d silent TLS + %d silent TCP, threads %d"%(N,SILENT,SILENT,threads()))
# pipelined: two requests in ONE TLS record -> second is decrypted-but-pending
s=tls(); s.sendall(b"GET /a HTTP/1.1\r\nHost: x\r\n\r\nGET /b HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n")
s.settimeout(5); r=b""
try:
    while r.count(b" 200 ")<2:
        c=s.recv(4096)
        if not c: break
        r+=c
    print("pipelined: %d/2 responses"%r.count(b" 200 "))
except socket.timeout: print("pipelined: TIMEOUT with %d/2 responses (pending bytes stranded)"%r.count(b" 200 "))
end=time.time()+DUR; worst=0; rounds=0; bad=0
while time.time()<end:
    worst=max(worst,get())
    for i in range(0,N,max(1,N//20)):
        socks[i].sendall(frame("p%d"%i))
        if recvframe(socks[i])!="p%d"%i: bad+=1
    rounds+=1; time.sleep(1)
print("soak %ds: %d rounds, worst get %.3fs, echo mismatches %d, threads %d"%(DUR,rounds,worst,bad,threads()))
alive=0
for i,x in enumerate(socks):
    try: x.sendall(frame("z")); alive+= recvframe(x)=="z"
    except Exception: pass
print("ws still alive after soak: %d/%d"%(alive,N))

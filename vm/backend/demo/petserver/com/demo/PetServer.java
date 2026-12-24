/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.demo;

import java.io.IOException;
import java.io.OutputStream;
import java.util.LinkedHashMap;
import java.util.Map;

import com.codename1.backend.ByteSink;
import com.codename1.backend.WebSocket;
import com.codename1.backend.WebSocketSession;
import com.codename1.backend.Db;
import com.codename1.backend.DbPool;
import com.codename1.backend.HttpServer;
import com.codename1.backend.Json;
import com.codename1.backend.Signals;
import com.codename1.backend.FileIo;
import com.codename1.backend.StaticFiles;
import com.codename1.backend.Tls;
import com.codename1.backend.WebClient;

/**
 * The same contract, the same service, a different front end.
 *
 * Nothing about GreeterApi, GreeterApiDispatcher, PetJson or GreeterService knows
 * whether it is behind a Lambda or a socket -- which is the point of generating the
 * dispatcher from the contract rather than writing a router per deployment. Greeter
 * (the Lambda) and this file are the only two things that differ, and both are
 * transport glue.
 */
public class PetServer {
    /// Gates /drip-release has opened; see /drip and /spin.
    static final java.util.Set<String> DRIP_GATES = new java.util.HashSet<String>();

    public static void main(String[] args) throws Exception {
        Signals.installShutdownHandler();
        int port = envInt("CN1_PORT", 8080);
        int workers = envInt("CN1_WORKERS", 16);
        String dbPath = System.getenv("CN1_DB_PATH");

        final DbPool pool;
        final GreeterService service;
        if(dbPath == null || ":memory:".equals(dbPath)) {
            // An in-memory database cannot be pooled: each connection would get its
            // own. One shared connection is correct here -- and Db serializes a
            // whole transaction, which is the part SQLite does NOT do for you: it
            // serializes each call, so without that a second request could execute
            // between another's BEGIN and COMMIT.
            pool = null;
            service = new GreeterService(Db.open(":memory:"));
        } else {
            // The POOL, not one connection out of it. Borrowing one here and sharing
            // it left the rest of the pool idle and let concurrent requests interleave
            // on the same connection -- a plain insert could land inside another
            // request's transaction and be rolled back with it.
            pool = DbPool.open(dbPath, Math.max(2, workers / 4), 5000);
            service = new GreeterService(pool);
        }
        final GreeterApiDispatcher dispatcher = new GreeterApiDispatcher(service);

        // Static files are served from CN1_STATIC_ROOT when it is set. They are
        // tried only AFTER the API, so a file can never shadow a route.
        String staticRoot = System.getenv("CN1_STATIC_ROOT");
        final StaticFiles files = staticRoot == null ? null
                : new StaticFiles(staticRoot, "/static", "index.html", "public, max-age=3600");
        if(files != null) {
            System.out.println("serving " + staticRoot + " at /static"
                    + (StaticFiles.isZeroCopy() ? " (sendfile)" : " (read/write)"));
        }

        // TLS is terminated here when a certificate is configured. Plaintext is the
        // right default behind a load balancer that already terminated it.
        String certPath = System.getenv("CN1_TLS_CERT");
        String keyPath = System.getenv("CN1_TLS_KEY");
        // HTTP/2 is advertised through ALPN; there is no other way to reach it over
        // TLS. Set CN1_HTTP2=0 to offer only http/1.1.
        boolean offerHttp2 = !"0".equals(System.getenv("CN1_HTTP2"));
        Tls tls = certPath == null || keyPath == null ? null
                : Tls.create(certPath, keyPath, offerHttp2);

        // The handler needs the server to report its own metrics, and the server
        // needs the handler to be constructed: one holder breaks the cycle.
        final HttpServer[] serverRef = new HttpServer[1];
        final HttpServer server = HttpServer.start(null, port, 512, workers, new HttpServer.Handler() {
            public HttpServer.Response handle(final HttpServer.Request request) throws Exception {
                String method = request.getMethod();
                String target = request.getTarget();
                // What the parser made of the body: text or bytes, its length, and
                // the parts of a multipart form. The binary, gzip and multipart
                // paths live in HttpServer, so this is where the translated server
                // proves them.
                if("/bodyecho".equals(stripQuery(target))) {
                    StringBuilder sb = new StringBuilder();
                    byte[] bytes = request.getBodyBytes();
                    sb.append("length=").append(bytes == null ? 0 : bytes.length);
                    int sum = 0;
                    for(int iter = 0 ; bytes != null && iter < bytes.length ; iter++) {
                        sum = sum * 31 + (bytes[iter] & 0xff);
                    }
                    sb.append(" sum=").append(sum);
                    java.util.List parts = request.getParts();
                    for(int iter = 0 ; iter < parts.size() ; iter++) {
                        HttpServer.Part part = (HttpServer.Part) parts.get(iter);
                        sb.append(" part=").append(part.getName()).append('/')
                                .append(part.getFilename()).append('/').append(part.getSize());
                    }
                    String field = request.param("field");
                    if(field != null) {
                        sb.append(" field=").append(field);
                    }
                    return HttpServer.Response.text(200, sb.toString());
                }
                // Answers after ms milliseconds. BackendHttpIntegrationTest
                // sends one long and several short ones as streams of ONE h2
                // connection: the short ones must not wait for the long one
                // (issue 6456, where they were served one after the other).
                // A streamed body: one event at once, the next ms milliseconds
                // later. Its writer must not hold the h2 connection while it
                // waits, or the streams beside it are served after it again.
                // Reads one byte from a local port through the backend's own
                // socket natives -- what a database driver or an outbound call
                // does. On a single host its virtual thread must park while it
                // waits, or every other stream on the server waits with it.
                if("/slowread".equals(stripQuery(target))) {
                    int readPort = Integer.parseInt(request.queryParam("port"));
                    com.codename1.backend.Tcp tcp = com.codename1.backend.Tcp.connect("127.0.0.1", readPort, 10000);
                    try {
                        byte[] one = new byte[1];
                        int got = tcp.read(one, 0, 1);
                        return HttpServer.Response.text(200, "read " + got);
                    } finally {
                        tcp.close();
                    }
                }
                if("/drip-release".equals(stripQuery(target))) {
                    synchronized(DRIP_GATES) {
                        String gate = request.queryParam("gate");
                        if(gate != null) {
                            DRIP_GATES.add(gate);
                        }
                    }
                    return HttpServer.Response.text(200, "released");
                }
                if("/drip".equals(stripQuery(target))) {
                    String dripMs = request.queryParam("ms");
                    final long pause = dripMs == null ? 0 : Long.parseLong(dripMs);
                    // With a gate the writer waits, after its first event, for the
                    // client to call /drip-release -- which a client can only do once
                    // it HAS that event. A server that held the event until the
                    // writer returned therefore ends the stream with "timeout"
                    // instead of "b", with no clock on the client side to misjudge.
                    final String gate = request.queryParam("gate");
                    return HttpServer.Response.stream(200, "text/event-stream",
                            new HttpServer.BodyWriter() {
                        public void writeTo(java.io.OutputStream out) throws java.io.IOException {
                            out.write("data: a\n\n".getBytes("UTF-8"));
                            out.flush();
                            boolean released = true;
                            try {
                                if(gate != null) {
                                    // Polled with sleep, not Object.wait: a virtual
                                    // thread's wait blocks its host, and the release
                                    // request may need that host to run at all.
                                    long end = System.currentTimeMillis() + 10000;
                                    while(true) {
                                        synchronized(DRIP_GATES) {
                                            if(DRIP_GATES.remove(gate)) {
                                                break;
                                            }
                                        }
                                        if(System.currentTimeMillis() >= end) {
                                            released = false;
                                            break;
                                        }
                                        Thread.sleep(5);
                                    }
                                }
                                Thread.sleep(pause);
                            } catch(InterruptedException err) {
                                throw new java.io.InterruptedIOException("drip");
                            }
                            out.write((released ? "data: b\n\n" : "data: timeout\n\n").getBytes("UTF-8"));
                        }
                    });
                }
                if("/sleep".equals(stripQuery(target))) {
                    String ms = request.queryParam("ms");
                    Thread.sleep(ms == null ? 0 : Long.parseLong(ms));
                    return HttpServer.Response.text(200, "slept");
                }
                // Computes for `ms`, or until /drip-release opens its gate, reading
                // its own request over and over: a header that changes on the way is
                // another request's. BackendHttpIntegrationTest wants everything else
                // on the host served meanwhile (see CN1_VT_SLICE_POLL). `pass` puts a
                // plain loop of that many steps into each round, where nothing asks
                // whether the turn is over. Answers how many rounds it took. `garbage` is
                // how many KB it allocates and drops first, which waits for the collector
                // when the process is short of memory, and gives up the host for it.
                // `as` says where: in the handler, in the rendering of a JSON value or in
                // the writer of a streamed body, which are the application's code as well.
                if("/spin".equals(stripQuery(target))) {
                    String as = request.queryParam("as");
                    if("json".equals(as)) {
                        return HttpServer.Response.jsonValue(200, new Json.Writable() {
                            public void writeTo(ByteSink out) {
                                Json.write(spin(request), out);
                            }
                        });
                    }
                    if("stream".equals(as)) {
                        return HttpServer.Response.stream(200, "text/plain",
                                new HttpServer.BodyWriter() {
                            public void writeTo(OutputStream out) throws IOException {
                                out.write(spin(request).getBytes("UTF-8"));
                            }
                        });
                    }
                    return HttpServer.Response.text(200, spin(request));
                }
                // A query that keeps SQLite busy for seconds, on a pooled
                // connection. BackendHttpIntegrationTest holds it in flight and
                // asks /healthz on the same single-host server: the step runs on
                // the native I/O pool with this virtual thread parked, so the
                // host answers meanwhile. If anything on the path blocks the host
                // again -- a native that stops offloading, a synchronized Db, a
                // pool that wait()s -- /healthz answers only after this does.
                if("/slowquery".equals(stripQuery(target)) && pool != null) {
                    String n = request.param("n");
                    final long rows = n == null ? 20000000L : Long.parseLong(n);
                    Object sum = pool.withConnection(new Db.Work() {
                        public Object run(Db db) throws Exception {
                            return db.query("WITH RECURSIVE c(x) AS (SELECT 1 UNION ALL "
                                    + "SELECT x + 1 FROM c WHERE x < " + rows
                                    + ") SELECT sum(x) AS s FROM c", null);
                        }
                    });
                    return HttpServer.Response.text(200, String.valueOf(sum));
                }
                // GC STRESS FOR THE I/O POOL. A pool thread writes into a byte[]
                // that only the parked virtual thread's frame references; a
                // collection running meanwhile (gcchurn, on another virtual
                // thread of the same host) must neither free nor corrupt it.
                // Every buffer is fresh garbage-to-be, so a missed root shows as
                // a wrong byte or a crash. gcchurn only gives the host up at the end
                // of its slices, so on one host it collects while the gcfile requests
                // sit parked with their jobs on the pool.
                if("/gcfile".equals(stripQuery(target))) {
                    String kbParam = request.param("kb");
                    int kb = kbParam == null ? 256 : Integer.parseInt(kbParam);
                    int fd = FileIo.createTemp(null);
                    if(fd < 0) {
                        return HttpServer.Response.text(500, "createTemp failed");
                    }
                    try {
                        for(int block = 0 ; block < kb / 4 ; block++) {
                            byte[] out = new byte[4096];
                            for(int i = 0 ; i < out.length ; i++) {
                                out[i] = (byte)(block * 31 + i);
                            }
                            if(!FileIo.write(fd, out, 0, out.length)) {
                                return HttpServer.Response.text(500, "write failed");
                            }
                        }
                        for(int block = 0 ; block < kb / 4 ; block++) {
                            byte[] in = new byte[4096];
                            int got = FileIo.pread(fd, in, 0, in.length, block * 4096L);
                            if(got != in.length) {
                                return HttpServer.Response.text(500, "short pread " + got);
                            }
                            for(int i = 0 ; i < in.length ; i++) {
                                if(in[i] != (byte)(block * 31 + i)) {
                                    return HttpServer.Response.text(500,
                                            "corrupt at " + (block * 4096L + i));
                                }
                            }
                        }
                    } finally {
                        FileIo.close(fd);
                    }
                    return HttpServer.Response.text(200, "ok " + kb);
                }
                if("/gcchurn".equals(stripQuery(target))) {
                    String msParam = request.param("ms");
                    long until = System.currentTimeMillis()
                            + (msParam == null ? 2000 : Long.parseLong(msParam));
                    long made = 0;
                    while(System.currentTimeMillis() < until) {
                        Object[] junk = new Object[256];
                        for(int i = 0 ; i < junk.length ; i++) {
                            junk[i] = new byte[512];
                        }
                        made += junk.length;
                        System.gc();
                    }
                    return HttpServer.Response.text(200, "churned " + made);
                }
                // One sqlite3_step per row, so this prices the per-call hop to the
                // native I/O pool against the inline build (CN1_BACKEND_NO_IO_OFFLOAD).
                if("/rows".equals(stripQuery(target)) && pool != null) {
                    String n = request.param("n");
                    final long rows = n == null ? 10000L : Long.parseLong(n);
                    Object list = pool.withConnection(new Db.Work() {
                        public Object run(Db db) throws Exception {
                            return db.query("WITH RECURSIVE c(x) AS (SELECT 1 UNION ALL "
                                    + "SELECT x + 1 FROM c WHERE x < " + rows
                                    + ") SELECT x FROM c", null);
                        }
                    });
                    return HttpServer.Response.text(200,
                            String.valueOf(((java.util.List) list).size()));
                }
                if("/healthz".equals(stripQuery(target))) {
                    return HttpServer.Response.json(200, Json.write(serverRef[0].getMetrics()));
                }
                // The DEFERRED json form: respondJson hands the value over
                // unserialised so the HTTP/1 writer can render it straight into
                // the connection buffer, which leaves response.body empty. Any
                // code that measures that array instead of rendering the value
                // reports zero for a representation that is not, and only a
                // handler shaped like this one can show it.
                if("/deferred".equals(stripQuery(target))) {
                    Map value = new LinkedHashMap();
                    value.put("name", "deferred");
                    value.put("digits", "1234567890");
                    // ?big=N pads the answer past the size at which the server
                    // stops copying a body into the head buffer and writes it
                    // separately. The padding is a run of one character so a
                    // truncated or doubled write is visible as a length.
                    String big = request.queryParam("big");
                    if(big != null) {
                        int n = 0;
                        try {
                            n = Integer.parseInt(big);
                        } catch (NumberFormatException ignored) {
                            n = 0;
                        }
                        if(n > 0 && n <= 4 * 1024 * 1024) {
                            StringBuilder pad = new StringBuilder();
                            for(int iter = 0 ; iter < n ; iter++) {
                                pad.append('x');
                            }
                            value.put("pad", pad.toString());
                        }
                    }
                    return request.respondJson(200, value);
                }
                // Deliberately a body on a status that cannot carry one. A handler
                // is allowed to build this -- the Response constructor takes any
                // status and any bytes -- and suppressing it is the server's job,
                // because writing it would leave the client reading those bytes as
                // the start of the next reply on a keep-alive connection.
                if("/nocontent".equals(stripQuery(target))) {
                    return new HttpServer.Response(204, "text/plain",
                            "junk".getBytes("UTF-8"));
                }
                // Also deliberately malformed, and for the same reason: a handler
                // can put anything in extraHeaders, and what it must never do is
                // reach the wire. A name with a space in it is not a field name,
                // and a name with a LEADING space is obsolete line folding, which
                // appends both to whatever header came before -- so a header the
                // handler could not have meant would silently rewrite one the
                // server owns.
                // 205 with bytes, for the same reason /nocontent exists: a
                // handler may build it, and RFC 9110 ends a Reset Content
                // response at the header section, so writing them would leave a
                // keep-alive client reading them as the next reply.
                // Echoes the VERB back, so a client can prove which one arrived
                // rather than which one it believes it sent. HttpServer routes
                // seven methods; this answers for any of them.
                if("/echo".equals(stripQuery(target))) {
                    String echoed = request.getBody();
                    return new HttpServer.Response(200, "text/plain",
                            ("method=" + method + " len="
                                    + (echoed == null ? 0 : echoed.length())).getBytes("UTF-8"));
                }
                // A body whose size the caller picks, so a test can ask for more
                // than one serialisation buffer's worth and check that every byte
                // still arrives. Deliberately NOT file-backed: the point is the
                // in-memory DATA-frame path, which is where the output buffer sits.
                if("/bulk".equals(stripQuery(target))) {
                    String sizeText = request.queryParam("size");
                    int size = sizeText == null ? 1024 : Integer.parseInt(sizeText);
                    byte[] payload = new byte[size];
                    for(int iter = 0 ; iter < size ; iter++) {
                        payload[iter] = (byte)('a' + (iter % 26));
                    }
                    return new HttpServer.Response(200, "text/plain", payload);
                }
                // Says whether a named request header REACHED THE HANDLER, as a
                // status a client that reads no body can still see. An HTTP/2
                // request may end with a trailer section, and a field that arrives
                // there must not become a request header: a proxy that
                // authenticates by setting one in the initial block, and stripping
                // whatever the client sent, is defeated if the client can put the
                // same name after the body instead. The HTTP/1.1 path discards its
                // trailer section, so this is how the two are shown to agree.
                if("/headerprobe".equals(stripQuery(target))) {
                    String name = request.queryParam("name");
                    String seen = name == null ? null : request.getHeader(name);
                    return new HttpServer.Response(seen == null ? 200 : 409,
                            "text/plain",
                            (seen == null ? "absent" : "present:" + seen).getBytes("UTF-8"));
                }
                // The five fields RFC 9113 8.2.2 forbids in HTTP/2, all set by a
                // HANDLER -- which is how they really arrive: response metadata
                // forwarded from somewhere else. Over HTTP/1.1 they are ordinary;
                // over h2 the writer has to drop them, or the peer resets a
                // response that was otherwise fine and the same handler works on
                // one protocol and not the other.
                if("/hopbyhop".equals(stripQuery(target))) {
                    Map extra = new LinkedHashMap();
                    extra.put("Connection", "close");
                    extra.put("Keep-Alive", "timeout=5");
                    extra.put("Proxy-Connection", "keep-alive");
                    extra.put("Transfer-Encoding", "chunked");
                    extra.put("Upgrade", "h2c");
                    extra.put("X-Kept", "yes");
                    return new HttpServer.Response(200, "text/plain",
                            "hop".getBytes("UTF-8"), extra);
                }
                // The same response WITHOUT the forbidden five, so a test can
                // compare header counts instead of decoding names: the two blocks
                // must come out the same size once the writer has done its job.
                if("/hopbyhopcontrol".equals(stripQuery(target))) {
                    Map extra = new LinkedHashMap();
                    extra.put("X-Kept", "yes");
                    return new HttpServer.Response(200, "text/plain",
                            "hop".getBytes("UTF-8"), extra);
                }
                if("/reset".equals(stripQuery(target))) {
                    return new HttpServer.Response(205, "text/plain",
                            "junk".getBytes("UTF-8"));
                }
                if("/rawheader".equals(stripQuery(target))) {
                    Map extra = new LinkedHashMap();
                    extra.put("X-Good", "ok");
                    extra.put("X Bad", "space-in-name");
                    extra.put(" X-Fold", "obsolete-folding");
                    extra.put("X:Colon", "colon-in-name");
                    // A value taken STRAIGHT FROM THE REQUEST. The four above are
                    // malformed names the handler wrote itself; this is the shape
                    // the value rule actually exists for -- a handler reflecting a
                    // parameter into a header -- and it is the only one a client
                    // controls. ?v=%C4%8A decodes to U+010A, which is not '\n' to
                    // a char test and is byte 0x0A once narrowed for the wire.
                    String reflected = request.queryParam("v");
                    if(reflected != null) {
                        extra.put("X-Reflected", reflected);
                    }
                    return new HttpServer.Response(200, "text/plain",
                            "raw".getBytes("UTF-8"), extra);
                }
                // A non-ASCII parameter NAME, spelled as an escape so this source
                // stays ASCII. Every client percent-encodes such a name as its
                // UTF-8 octets, so the server has to compare it that way round.
                if("/accent".equals(stripQuery(target))) {
                    String value = request.queryParam("caf\u00e9");
                    return new HttpServer.Response(200, "text/plain",
                            ("caf\u00e9=" + value).getBytes("UTF-8"));
                }
                if(!dispatcher.hasRoute(method, target)) {
                    if(files != null) {
                        HttpServer.Response served = files.handle(request);
                        if(served != null) {
                            return served;
                        }
                    }
                    return HttpServer.Response.json(404,
                            "{\"error\":\"no route for " + method + " " + target + "\"}");
                }
                Object body = decodeBody(request.getBody());
                Object result;
                try {
                    result = dispatcher.dispatch(method, target, request.getHeaders(), body);
                } catch (SecurityException err) {
                    // Authentication or authorisation failed. A 500 here would be
                    // both wrong and unactionable for the client.
                    return HttpServer.Response.json(401, errorJson(err.getMessage()));
                } catch (IllegalArgumentException err) {
                    // The handler rejected the input; that is a 400, not a 500.
                    return HttpServer.Response.json(400, errorJson(err.getMessage()));
                }
                if(result == null) {
                    return HttpServer.Response.json(404, "{\"error\":\"not found\"}");
                }
                return HttpServer.Response.json(200, Json.write(result));
            }
        }, tls, new HttpServer.WebSocketRoutes() {
            public void register(HttpServer.WebSocketRegistry registry) {
                registry.route("/abort", new Quiet(true));
                registry.route("/quiet", new Quiet(false));
            }
        });
        serverRef[0] = server;
        System.out.println("listening on port " + server.getPort()
                + " with " + workers + " workers"
                + (tls == null ? " (plaintext)" : " (TLS)"));
        Signals.onShutdown(new Runnable() {
            public void run() {
                server.stop(envInt("CN1_STOP_MILLIS", 10000));
                if(pool != null) {
                    pool.close();
                }
                System.out.println("stopped");
                // Signals ends the process once this returns. Exiting from here
                // would deadlock under the JavaSE implementation, where the same
                // body runs from a JVM shutdown hook.
            }
        });
        // Hold main here. The reactor and workers are detached threads, so a main
        // that returns ends the process with status 0 and no message.
        server.awaitTermination();
    }

    private static String stripQuery(String target) {
        int q = target == null ? -1 : target.indexOf('?');
        return q < 0 ? target : target.substring(0, q);
    }

    private static Object decodeBody(String raw) {
        if(raw == null || raw.length() == 0) {
            return null;
        }
        try {
            return Json.parse(raw);
        } catch (Exception err) {
            // Not JSON: hand it through as text so a @Body String still works.
            return raw;
        }
    }

    private static String errorJson(String message) {
        Map out = new LinkedHashMap();
        out.put("error", message == null ? "bad request" : message);
        return Json.write(out);
    }

    /// The computing of /spin: "spun", unless another request's bytes turned up in this one.
    /// `held` has it done inside `synchronized`, where a turn cannot end, by a handler that
    /// computes ("computing"), sleeps ("asleep") or waits for the answer of `url` ("calling").
    private static String spin(HttpServer.Request request) {
        String held = request.queryParam("held");
        if(held == null) {
            return spinUntil(request, false);
        }
        synchronized(PetServer.class) {
            if("calling".equals(held)) {
                WebClient client = new WebClient().setReadTimeoutMillis(300000)
                        .setRequestTimeoutMillis(300000);
                try {
                    return "spun " + request.getHeader("x-id") + " status="
                            + client.get(request.queryParam("url")).getStatus();
                } catch(IOException err) {
                    return "failed: " + err;
                } finally {
                    client.close();
                }
            }
            return spinUntil(request, "asleep".equals(held));
        }
    }

    /// A websocket that says nothing. With `abort` another thread aborts it a moment after
    /// it opened, whether or not its client is still there.
    private static final class Quiet implements WebSocket {
        private final boolean abort;

        Quiet(boolean abort) {
            this.abort = abort;
        }

        public void onClose(WebSocketSession session, int code, String reason) {
            System.out.println("websocket closed");
        }

        public void onOpen(final WebSocketSession session) {
            if (!abort) {
                return;
            }
            new Thread(new Runnable() {
                public void run() {
                    try {
                        Thread.sleep(150);
                    } catch (InterruptedException err) {
                        Thread.currentThread().interrupt();
                    }
                    session.abort();
                }
            }).start();
        }

        public void onText(WebSocketSession session, String message) {
        }

        public void onBinary(WebSocketSession session, byte[] message, int offset, int length) {
        }
    }

    private static String spinUntil(HttpServer.Request request, boolean asleep) {
        long until = System.currentTimeMillis() + Long.parseLong(request.queryParam("ms"));
        String gate = request.queryParam("gate");
        String pass = request.queryParam("pass");
        int steps = pass == null ? 0 : Integer.parseInt(pass);
        String id = request.getHeader("x-id");
        int rounds = 0;
        long sum = 1;
        String garbage = request.queryParam("garbage");
        for(int i = garbage == null ? 0 : Integer.parseInt(garbage) ; i > 0 ; i--) {
            byte[] piece = new byte[1024];
            piece[i & 1023] = 1;
            sum += piece[i / 2 & 1023];
        }
        if(!id.equals(request.getHeader("x-id"))) {
            return id + " became " + request.getHeader("x-id");
        }
        while(System.currentTimeMillis() < until) {
            if(gate != null) {
                synchronized(DRIP_GATES) {
                    if(DRIP_GATES.contains(gate)) {
                        break;
                    }
                }
            }
            rounds++;
            if(asleep) {
                try {
                    Thread.sleep(1000);
                } catch(InterruptedException err) {
                    return "interrupted";
                }
                continue;
            }
            for(int i = 0 ; i < steps ; i++) {
                sum = sum * 31 + i;
            }
            for(int i = 0 ; i < 200 ; i++) {
                String now = request.getHeader("x-id");
                if(!id.equals(now)) {
                    return id + " became " + now;
                }
            }
        }
        // The sum is in the answer so that its loop has to run.
        return "spun " + id + " rounds=" + rounds + " sum=" + sum;
    }

    private static int envInt(String name, int fallback) {
        String v = System.getenv(name);
        if(v == null || v.length() == 0) {
            return fallback;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException err) {
            return fallback;
        }
    }
}

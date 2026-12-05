/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.backend;

import com.codename1.backend.grpc.GrpcChannel;
import com.codename1.backend.grpc.GrpcContext;
import com.codename1.backend.grpc.GrpcException;
import com.codename1.backend.grpc.GrpcMethod;
import com.codename1.backend.grpc.GrpcServer;
import com.codename1.backend.grpc.GrpcStatus;
import com.codename1.backend.grpc.StreamObserver;
import com.codename1.io.grpc.ProtoCodec;
import com.codename1.io.grpc.ProtoReader;
import com.codename1.io.grpc.ProtoWriter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// gRPC end to end on the JavaSE runtime: the HTTP server's HTTP/2 path and
/// gRPC-Web path against the pure-Java client, every RPC shape and the error
/// paths a real client depends on.
class GrpcEndToEndTest {
    /// A message with one string field, number 1.
    static final ProtoCodec<String> TEXT = new ProtoCodec<String>() {
        @Override
        public void write(ProtoWriter w, String value) throws IOException {
            w.writeString(1, value);
        }

        @Override
        public String read(ProtoReader r) throws IOException {
            String out = "";
            while (!r.isAtEnd()) {
                int tag = r.readTag();
                if (tag >>> 3 == 1) {
                    out = r.readString();
                } else {
                    r.skipField(tag);
                }
            }
            return out;
        }
    };

    private static final String SVC = "test.Echo";

    /// The handler a Backend gives the server, reduced to what this needs.
    static final class Hosting implements HttpServer.Handler, HttpServer.GrpcHosting {
        final GrpcServer grpc;

        Hosting(GrpcServer grpc) {
            this.grpc = grpc;
        }

        @Override
        public HttpServer.Response handle(HttpServer.Request request) throws Exception {
            HttpServer.Response r = grpc.handle(request);
            return r != null ? r : HttpServer.Response.text(404, "no");
        }

        @Override
        public GrpcServer grpcServer() {
            return grpc;
        }
    }

    private HttpServer server;
    private GrpcChannel channel;

    @BeforeEach
    void start() throws Exception {
        GrpcServer grpc = new GrpcServer()
                .add(GrpcMethod.unary(SVC, "Say", TEXT, TEXT, (req, ctx) -> {
                    String s = (String) req;
                    if (s.startsWith("fail:")) {
                        throw new GrpcException(GrpcStatus.INVALID_ARGUMENT, s.substring(5));
                    }
                    if (s.equals("boom")) {
                        throw new IllegalStateException("secret internals");
                    }
                    if (s.equals("slow")) {
                        Thread.sleep(400);
                    }
                    String who = ctx.get("x-who");
                    ctx.addTrailer("x-done", "yes");
                    return "hello " + s + (who == null ? "" : " from " + who);
                }))
                .add(GrpcMethod.serverStreaming(SVC, "Count", TEXT, TEXT, (req, out, ctx) -> {
                    int n = Integer.parseInt((String) req);
                    for (int i = 0; i < n; i++) {
                        out.onNext("n" + i);
                    }
                    if (n == 2) {
                        out.onError(new GrpcException(GrpcStatus.ABORTED, "stopped at two"));
                        return;
                    }
                    out.onCompleted();
                }))
                .add(GrpcMethod.clientStreaming(SVC, "Join", TEXT, TEXT, (reqs, ctx) -> {
                    StringBuilder b = new StringBuilder();
                    while (reqs.hasNext()) {
                        b.append(reqs.next());
                    }
                    return b.toString();
                }))
                .add(GrpcMethod.bidiStreaming(SVC, "Chat", TEXT, TEXT, (reqs, out, ctx) -> {
                    while (reqs.hasNext()) {
                        out.onNext("re:" + reqs.next());
                    }
                }));
        server = HttpServer.start("127.0.0.1", 0, 16, 2, new Hosting(grpc));
        channel = GrpcChannel.forTarget("http://127.0.0.1:" + server.getPort());
    }

    @AfterEach
    void stop() {
        server.stop(1000);
    }

    @Test
    void aPeerThatStallsFailsTheCallAtItsDeadline() throws Exception {
        // Accepts the connection and never answers: the call must end at its
        // deadline instead of blocking on the socket forever.
        ServerSocket silent = new ServerSocket(0);
        try {
            GrpcChannel stalled = GrpcChannel.forTarget("http://127.0.0.1:" + silent.getLocalPort())
                    .withDeadlineMillis(300);
            long start = System.nanoTime();
            GrpcException e = assertThrows(GrpcException.class,
                    () -> stalled.unary("/test.Echo/Unary", new byte[] {1}));
            assertEquals(GrpcStatus.DEADLINE_EXCEEDED, e.getStatus());
            assertTrue(System.nanoTime() - start < 10000000000L);
        } finally {
            silent.close();
        }
    }

    @Test
    void grpcWebIsNotTakenForNativeGrpc() {
        assertTrue(GrpcServer.isGrpc("application/grpc"));
        assertTrue(GrpcServer.isGrpc("application/grpc+proto"));
        assertTrue(GrpcServer.isGrpc("application/grpc;charset=utf-8"));
        assertFalse(GrpcServer.isGrpc("application/grpc-web+proto"));
        assertFalse(GrpcServer.isGrpc("application/grpcfoo"));
    }

    @Test
    void unary() {
        assertEquals("hello you", channel.unary("/test.Echo/Say", TEXT, TEXT, "you"));
        assertEquals("hello me from tester", channel.withMetadata("x-who", "tester")
                .unary("/test.Echo/Say", TEXT, TEXT, "me"));
    }

    @Test
    void manyCallsInARow() {
        for (int i = 0; i < 50; i++) {
            assertEquals("hello " + i, channel.unary("/test.Echo/Say", TEXT, TEXT, "" + i));
        }
    }

    @Test
    void largeMessagesBothWays() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 300000; i++) {
            b.append((char) ('a' + i % 26));
        }
        String big = b.toString();
        assertEquals("hello " + big, channel.unary("/test.Echo/Say", TEXT, TEXT, big));
        assertEquals("hello " + big, channel.withGzip(true).unary("/test.Echo/Say", TEXT, TEXT, big));
    }

    @Test
    void statusesAndTrailers() {
        GrpcException e = assertThrows(GrpcException.class,
                () -> channel.unary("/test.Echo/Say", TEXT, TEXT, "fail:bad input %"));
        assertEquals(GrpcStatus.INVALID_ARGUMENT, e.getStatus());
        assertEquals("bad input %", e.getMessage());
        e = assertThrows(GrpcException.class, () -> channel.unary("/test.Echo/Say", TEXT, TEXT, "boom"));
        assertEquals(GrpcStatus.UNKNOWN, e.getStatus());
        assertFalse(String.valueOf(e.getMessage()).contains("secret"));
        e = assertThrows(GrpcException.class, () -> channel.unary("/test.Echo/Nope", TEXT, TEXT, "x"));
        assertEquals(GrpcStatus.UNIMPLEMENTED, e.getStatus());
    }

    @Test
    void deadline() {
        GrpcException e = assertThrows(GrpcException.class, () -> channel.withDeadlineMillis(100)
                .unary("/test.Echo/Say", TEXT, TEXT, "slow"));
        assertEquals(GrpcStatus.DEADLINE_EXCEEDED, e.getStatus());
    }

    @Test
    void serverStreaming() {
        GrpcChannel.Call<String, String> call = channel.serverStreaming("/test.Echo/Count", TEXT, TEXT, "4");
        List<String> got = new ArrayList<String>();
        while (call.hasNext()) {
            got.add(call.next());
        }
        call.close();
        assertEquals(Arrays.asList("n0", "n1", "n2", "n3"), got);
        call = channel.serverStreaming("/test.Echo/Count", TEXT, TEXT, "2");
        assertEquals("n0", call.next());
        assertEquals("n1", call.next());
        GrpcChannel.Call<String, String> failing = call;
        GrpcException e = assertThrows(GrpcException.class, failing::hasNext);
        assertEquals(GrpcStatus.ABORTED, e.getStatus());
        call.close();
    }

    @Test
    void clientStreaming() {
        Iterator<String> parts = Arrays.asList("a", "b", "c").iterator();
        assertEquals("abc", channel.clientStreaming("/test.Echo/Join", TEXT, TEXT, parts));
        assertEquals("", channel.clientStreaming("/test.Echo/Join", TEXT, TEXT,
                new ArrayList<String>().iterator()));
    }

    @Test
    void bidi() {
        GrpcChannel.Call<String, String> call = channel.bidiStreaming("/test.Echo/Chat", TEXT, TEXT);
        try {
            call.send("one");
            call.send("two");
            call.complete();
            assertTrue(call.hasNext());
            assertEquals("re:one", call.next());
            assertEquals("re:two", call.next());
            assertFalse(call.hasNext());
            assertEquals("0", call.getTrailers().get("grpc-status"));
        } finally {
            call.close();
        }
    }

    @Test
    void grpcWebOverHttp1() throws Exception {
        URL url = new URL("http://127.0.0.1:" + server.getPort() + "/test.Echo/Say");
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setDoOutput(true);
        c.setRequestMethod("POST");
        c.setRequestProperty("content-type", "application/grpc-web+proto");
        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        TEXT.write(new ProtoWriter(msg), "web");
        byte[] body = msg.toByteArray();
        try (OutputStream o = c.getOutputStream()) {
            o.write(new byte[] {0, 0, 0, 0, (byte) body.length});
            o.write(body);
        }
        assertEquals(200, c.getResponseCode());
        byte[] all;
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                b.write(buf, 0, n);
            }
            all = b.toByteArray();
        }
        assertEquals(0, all[0]);
        int len = ((all[1] & 0xff) << 24) | ((all[2] & 0xff) << 16) | ((all[3] & 0xff) << 8) | (all[4] & 0xff);
        assertEquals("hello web", TEXT.read(new ProtoReader(Arrays.copyOfRange(all, 5, 5 + len))));
        assertEquals((byte) 0x80, all[5 + len]);
        String trailer = new String(all, 10 + len, all.length - 10 - len, "UTF-8");
        assertTrue(trailer.contains("grpc-status:0"), trailer);
        assertTrue(trailer.contains("x-done:yes"), trailer);
    }

    // ---------------------------------------------------------------- interop
    // Against gRPC C-core (grpcio), with vm/backend/grpc-interop/interop.py.
    // Set CN1_GRPC_INTEROP_PYTHON to a python that has grpcio installed.

    private static String interopPython() {
        String py = System.getenv("CN1_GRPC_INTEROP_PYTHON");
        assumeTrue(py != null && py.length() > 0, "CN1_GRPC_INTEROP_PYTHON is not set");
        return py;
    }

    private static File interopScript() {
        File f = new File("../../vm/backend/grpc-interop/interop.py").getAbsoluteFile();
        assertTrue(f.isFile(), f.toString());
        return f;
    }

    private static String drain(Process p) throws IOException {
        StringBuilder b = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"))) {
            String line;
            while ((line = r.readLine()) != null) {
                b.append(line).append('\n');
            }
        }
        return b.toString();
    }

    @Test
    void grpcCoreClientAgainstThisServer() throws Exception {
        String py = interopPython();
        Process p = new ProcessBuilder(py, interopScript().getPath(), "client",
                "127.0.0.1:" + server.getPort()).redirectErrorStream(true).start();
        String out = drain(p);
        assertEquals(0, p.waitFor(), out);
        assertTrue(out.contains("INTEROP OK"), out);
    }

    @Test
    void thisClientAgainstGrpcCoreServer() throws Exception {
        String py = interopPython();
        int port;
        try (ServerSocket probe = new ServerSocket(0)) {
            port = probe.getLocalPort();
        }
        Process p = new ProcessBuilder(py, interopScript().getPath(), "server", "" + port)
                .redirectErrorStream(true).start();
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
            assertEquals("READY", r.readLine());
            GrpcChannel c = GrpcChannel.forTarget("http://127.0.0.1:" + port);
            assertEquals("hello py", c.unary("/test.Echo/Say", TEXT, TEXT, "py"));
            assertEquals("hello m from j", c.withMetadata("x-who", "j")
                    .unary("/test.Echo/Say", TEXT, TEXT, "m"));
            StringBuilder big = new StringBuilder();
            for (int i = 0; i < 300000; i++) {
                big.append('y');
            }
            assertEquals("hello " + big, c.withGzip(true).unary("/test.Echo/Say", TEXT, TEXT,
                    big.toString()));
            GrpcException e = assertThrows(GrpcException.class,
                    () -> c.unary("/test.Echo/Say", TEXT, TEXT, "fail:bad input %"));
            assertEquals(GrpcStatus.INVALID_ARGUMENT, e.getStatus());
            assertEquals("bad input %", e.getMessage());
            e = assertThrows(GrpcException.class, () -> c.unary("/test.Echo/Nope", TEXT, TEXT, "x"));
            assertEquals(GrpcStatus.UNIMPLEMENTED, e.getStatus());
            GrpcChannel.Call<String, String> s = c.serverStreaming("/test.Echo/Count", TEXT, TEXT, "3");
            List<String> got = new ArrayList<String>();
            while (s.hasNext()) {
                got.add(s.next());
            }
            s.close();
            assertEquals(Arrays.asList("n0", "n1", "n2"), got);
            GrpcChannel.Call<String, String> two = c.serverStreaming("/test.Echo/Count", TEXT, TEXT, "2");
            two.next();
            two.next();
            e = assertThrows(GrpcException.class, two::hasNext);
            assertEquals(GrpcStatus.ABORTED, e.getStatus());
            two.close();
            assertEquals("abc", c.clientStreaming("/test.Echo/Join", TEXT, TEXT,
                    Arrays.asList("a", "b", "c").iterator()));
            GrpcChannel.Call<String, String> chat = c.bidiStreaming("/test.Echo/Chat", TEXT, TEXT);
            chat.send("one");
            assertEquals("re:one", chat.next());
            chat.send("two");
            assertEquals("re:two", chat.next());
            chat.complete();
            assertFalse(chat.hasNext());
            chat.close();
        } finally {
            p.destroyForcibly();
        }
    }

    /// Counts the top-level field-1 entries of an OTLP export request
    /// (resource_spans or resource_metrics) and answers an empty response.
    static ProtoCodec<Integer> countingCodec() {
        return new ProtoCodec<Integer>() {
            @Override
            public void write(ProtoWriter w, Integer value) {
            }

            @Override
            public Integer read(ProtoReader r) throws IOException {
                int n = 0;
                while (!r.isAtEnd()) {
                    int tag = r.readTag();
                    if (tag >>> 3 == 1) {
                        r.readBytes();
                        n++;
                    } else {
                        r.skipField(tag);
                    }
                }
                return Integer.valueOf(n);
            }
        };
    }

    @Test
    void otlpExportsTracesOverGrpc() throws Exception {
        final java.util.concurrent.atomic.AtomicInteger spans =
                new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicReference<String> auth =
                new java.util.concurrent.atomic.AtomicReference<String>();
        ProtoCodec<Integer> c = countingCodec();
        GrpcServer collector = new GrpcServer()
                .add(GrpcMethod.unary("opentelemetry.proto.collector.trace.v1.TraceService",
                        "Export", c, c, (req, ctx) -> {
                            auth.set(ctx.get("authorization"));
                            spans.addAndGet(((Integer) req).intValue());
                            return Integer.valueOf(0);
                        }))
                .add(GrpcMethod.unary("opentelemetry.proto.collector.metrics.v1.MetricsService",
                        "Export", c, c, (req, ctx) -> Integer.valueOf(0)));
        HttpServer collectorServer = HttpServer.start("127.0.0.1", 0, 16, 2, new Hosting(collector));
        int port;
        try (ServerSocket ss = new ServerSocket(0)) {
            port = ss.getLocalPort();
        }
        java.util.Properties settings = new java.util.Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        settings.setProperty("cn1.otel.protocol", "grpc");
        settings.setProperty("cn1.otel.endpoint", "http://127.0.0.1:" + collectorServer.getPort());
        settings.setProperty("cn1.otel.headers", "Authorization=Bearer t0ken");
        settings.setProperty("cn1.otel.export.delayMillis", "100");
        Backend backend = Backend.builder(Config.of(settings, "test")).quiet()
                .tracing(new com.codename1.backend.otel.OtlpTracer())
                .handler(request -> HttpServer.Response.text(200, "ok"))
                .start();
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/x")
                    .openConnection();
            assertEquals(200, conn.getResponseCode());
            long deadline = System.currentTimeMillis() + 15000;
            while (spans.get() == 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(50);
            }
            assertTrue(spans.get() > 0, "no span reached the gRPC collector");
            assertEquals("Bearer t0ken", auth.get());
        } finally {
            backend.stop();
            collectorServer.stop();
        }
    }
}

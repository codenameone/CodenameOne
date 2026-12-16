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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// The streams of one HTTP/2 connection are served concurrently (issue 6456), on
/// the JavaSE server. Two consequences a deployment relies on: a browser tab's
/// parallel requests now really do write one session at the same time, and a
/// connection's streams must never take the workers that accept and serve
/// everyone else.
class Http2StreamConcurrencyTest {

    @Test
    @DisplayName("parallel streams of one connection each write a session attribute, and none is lost")
    void parallelStreamsWriteOneSession(@TempDir File dir) throws Exception {
        DataSource pool = DataSource.open(new File(dir, "s.db").getAbsolutePath(), 4, 5000, 10000);
        HttpServer server = null;
        try {
            final Sessions.Db store = new Sessions.Db(pool);
            long now = System.currentTimeMillis();
            HttpSession created = new HttpSession("tab", now, now, 1800);
            created.markNew();
            store.save(created, null);
            server = HttpServer.start("127.0.0.1", 0, 16, 16, request -> {
                String k = request.queryParam("k");
                HttpSession mine = store.load("tab");
                mine.setAttribute("k" + k, "v" + k);
                store.save(mine, null);
                return HttpServer.Response.text(200, "ok");
            });
            int n = 8;
            List<String> paths = new ArrayList<String>();
            for (int i = 0; i < n; i++) {
                paths.add("/?k=" + i);
            }
            Set<Integer> answered = sendAll(server.getPort(), paths, 30000);
            assertEquals(n, answered.size(), "every stream answered 200");
            HttpSession merged = store.load("tab");
            for (int i = 0; i < n; i++) {
                assertEquals("v" + i, merged.getAttribute("k" + i), "lost attribute k" + i);
            }
        } finally {
            if (server != null) {
                server.stop(1000);
            }
            pool.close();
        }
    }

    @Test
    @DisplayName("idle h2 connections and slow streams do not starve a new connection")
    void slowStreamsDoNotStarveAccept() throws Exception {
        // BuildCloud was once rolled back when a fixed pool filled with idle
        // connections and new clients timed out. Here a pool of four workers,
        // twenty idle h2 connections, and one connection whose streams all
        // sleep: a new HTTP/1.1 client must still be answered promptly.
        HttpServer server = HttpServer.start("127.0.0.1", 0, 64, 4, request -> {
            String ms = request.queryParam("ms");
            if (ms != null) {
                Thread.sleep(Long.parseLong(ms));
            }
            return HttpServer.Response.text(200, "ok");
        });
        List<Socket> idle = new ArrayList<Socket>();
        Socket slow = null;
        try {
            for (int i = 0; i < 20; i++) {
                Socket s = new Socket();
                s.connect(new InetSocketAddress("127.0.0.1", server.getPort()), 5000);
                OutputStream out = s.getOutputStream();
                out.write("PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                out.write(frame(4, 0, 0, new byte[0]));
                out.flush();
                idle.add(s);
            }
            slow = new Socket();
            slow.connect(new InetSocketAddress("127.0.0.1", server.getPort()), 5000);
            OutputStream out = slow.getOutputStream();
            out.write("PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            out.write(frame(4, 0, 0, new byte[0]));
            for (int i = 0; i < 6; i++) {
                out.write(frame(1, 0x05, 1 + 2 * i, headers("/?ms=4000")));
            }
            out.flush();
            Thread.sleep(300);
            long start = System.currentTimeMillis();
            Socket fresh = new Socket();
            try {
                fresh.connect(new InetSocketAddress("127.0.0.1", server.getPort()), 5000);
                fresh.setSoTimeout(10000);
                fresh.getOutputStream().write(("GET / HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                byte[] head = readExactly(fresh.getInputStream(), 12);
                assertNotNull(head, "the new connection was closed unanswered");
                assertEquals("HTTP/1.1 200", new String(head, StandardCharsets.US_ASCII));
            } finally {
                fresh.close();
            }
            long took = System.currentTimeMillis() - start;
            assertTrue(took < 2000, "a new client waited " + took
                    + "ms behind the slow streams; they hold every worker");
        } finally {
            for (Socket s : idle) {
                s.close();
            }
            if (slow != null) {
                slow.close();
            }
            server.stop(1000);
        }
    }

    @Test
    @DisplayName("a connection that ends does not wait for an idle event-stream writer")
    void closedConnectionDetachesIdleStreamWriter() throws Exception {
        // An event stream's writer sits in its own code between events, where it
        // cannot see that its stream was cancelled. With four workers, two such
        // connections closed by their clients must not keep their turns waiting
        // on the writers -- that is all four workers -- and the requests must be
        // released exactly once when the writers do end.
        final java.util.concurrent.CountDownLatch gate = new java.util.concurrent.CountDownLatch(1);
        HttpServer server = HttpServer.start("127.0.0.1", 0, 64, 4, request -> {
            if (request.queryParam("events") == null) {
                return HttpServer.Response.text(200, "ok");
            }
            return HttpServer.Response.stream(200, "text/event-stream", output -> {
                output.write("data: a\n\n".getBytes(StandardCharsets.US_ASCII));
                output.flush();
                try {
                    gate.await();
                } catch (InterruptedException err) {
                    Thread.currentThread().interrupt();
                }
                output.write("data: b\n\n".getBytes(StandardCharsets.US_ASCII));
            });
        });
        try {
            for (int c = 0; c < 2; c++) {
                Socket s = new Socket();
                s.connect(new InetSocketAddress("127.0.0.1", server.getPort()), 5000);
                s.setSoTimeout(5000);
                try {
                    OutputStream out = s.getOutputStream();
                    out.write("PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                    out.write(frame(4, 0, 0, new byte[0]));
                    out.write(frame(1, 0x05, 1, headers("/?events=1")));
                    out.flush();
                    InputStream in = s.getInputStream();
                    boolean data = false;
                    while (!data) {
                        byte[] header = readExactly(in, 9);
                        assertNotNull(header, "closed before the first event");
                        int length = ((header[0] & 0xff) << 16) | ((header[1] & 0xff) << 8) | (header[2] & 0xff);
                        assertNotNull(length == 0 ? new byte[0] : readExactly(in, length));
                        data = (header[3] & 0xff) == 0 && length > 0;
                    }
                } finally {
                    s.close();
                }
            }
            Thread.sleep(500);
            long start = System.currentTimeMillis();
            Socket fresh = new Socket();
            try {
                fresh.connect(new InetSocketAddress("127.0.0.1", server.getPort()), 5000);
                fresh.setSoTimeout(10000);
                fresh.getOutputStream().write(("GET / HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                byte[] head = readExactly(fresh.getInputStream(), 12);
                assertNotNull(head, "the new connection was closed unanswered");
                assertEquals("HTTP/1.1 200", new String(head, StandardCharsets.US_ASCII));
            } finally {
                fresh.close();
            }
            long took = System.currentTimeMillis() - start;
            assertTrue(took < 2000, "a new client waited " + took
                    + "ms: closed connections are still waiting on their writers");
            gate.countDown();
            long deadline = System.currentTimeMillis() + 5000;
            while (server.getActiveRequests() != 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }
            assertEquals(0, server.getActiveRequests(), "the detached requests were not released once each");
        } finally {
            gate.countDown();
            server.stop(1000);
        }
    }

    @Test
    @DisplayName("streamed bodies past cn1.http2.body.writers are reset, not queued")
    void bodyWriterCapIsConfigurable() throws Exception {
        final java.util.concurrent.CountDownLatch gate = new java.util.concurrent.CountDownLatch(1);
        HttpServer.configureHttp2BodyWriters(1);
        HttpServer server = null;
        try {
            server = HttpServer.start("127.0.0.1", 0, 64, 4, request ->
                    HttpServer.Response.stream(200, "text/event-stream", output -> {
                        output.write("data: a\n\n".getBytes(StandardCharsets.US_ASCII));
                        output.flush();
                        try {
                            gate.await();
                        } catch (InterruptedException err) {
                            Thread.currentThread().interrupt();
                        }
                    }));
            Socket s = new Socket();
            s.connect(new InetSocketAddress("127.0.0.1", server.getPort()), 5000);
            s.setSoTimeout(10000);
            try {
                OutputStream out = s.getOutputStream();
                out.write("PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                out.write(frame(4, 0, 0, new byte[0]));
                out.write(frame(1, 0x05, 1, headers("/?events=1")));
                out.write(frame(1, 0x05, 3, headers("/?events=2")));
                out.flush();
                InputStream in = s.getInputStream();
                boolean data = false;
                int reset = 0;
                while (!data || reset == 0) {
                    byte[] header = readExactly(in, 9);
                    assertNotNull(header, "closed before one stream wrote and the other was reset");
                    int length = ((header[0] & 0xff) << 16) | ((header[1] & 0xff) << 8) | (header[2] & 0xff);
                    int type = header[3] & 0xff;
                    int streamId = ((header[5] & 0x7f) << 24) | ((header[6] & 0xff) << 16)
                            | ((header[7] & 0xff) << 8) | (header[8] & 0xff);
                    assertNotNull(length == 0 ? new byte[0] : readExactly(in, length));
                    if (type == 0 && length > 0) {
                        data = true;
                    }
                    if (type == 3) {
                        assertEquals(0, reset, "more than one stream was reset");
                        reset = streamId;
                    }
                }
                assertTrue(reset == 1 || reset == 3, "an unknown stream was reset: " + reset);
            } finally {
                s.close();
            }
        } finally {
            gate.countDown();
            HttpServer.configureHttp2BodyWriters(-1);
            if (server != null) {
                server.stop(1000);
            }
        }
    }

    /// Sends one GET stream per path on ONE connection, all at once, and answers
    /// the stream ids that ended with status 200.
    private static Set<Integer> sendAll(int port, List<String> paths, int timeout) throws IOException {
        Socket socket = new Socket();
        socket.connect(new InetSocketAddress("127.0.0.1", port), 5000);
        socket.setSoTimeout(timeout);
        try {
            OutputStream out = socket.getOutputStream();
            out.write("PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            out.write(frame(4, 0, 0, new byte[0]));
            for (int i = 0; i < paths.size(); i++) {
                out.write(frame(1, 0x05, 1 + 2 * i, headers(paths.get(i))));
            }
            out.flush();
            Set<Integer> ok = new HashSet<Integer>();
            Set<Integer> ended = new HashSet<Integer>();
            InputStream in = socket.getInputStream();
            while (ended.size() < paths.size()) {
                byte[] header = readExactly(in, 9);
                assertNotNull(header, "the connection closed before every stream was answered");
                int length = ((header[0] & 0xff) << 16) | ((header[1] & 0xff) << 8) | (header[2] & 0xff);
                int type = header[3] & 0xff;
                int flags = header[4] & 0xff;
                int streamId = ((header[5] & 0x7f) << 24) | ((header[6] & 0xff) << 16)
                        | ((header[7] & 0xff) << 8) | (header[8] & 0xff);
                byte[] payload = length == 0 ? new byte[0] : readExactly(in, length);
                assertNotNull(payload, "the connection closed inside a frame");
                if (type == 7) {
                    fail("the server sent GOAWAY");
                }
                if (type == 3) {
                    fail("stream " + streamId + " was reset");
                }
                if (type == 1 && payload.length > 0 && (payload[0] & 0xff) == 0x88) {
                    ok.add(Integer.valueOf(streamId));    // :status 200, indexed
                }
                if ((type == 0 || type == 1) && (flags & 0x01) != 0 && streamId > 0) {
                    ended.add(Integer.valueOf(streamId));
                }
            }
            return ok;
        } finally {
            socket.close();
        }
    }

    private static byte[] headers(String path) {
        ByteArrayOutputStream block = new ByteArrayOutputStream();
        hpackLiteral(block, ":method", "GET");
        hpackLiteral(block, ":path", path);
        hpackLiteral(block, ":scheme", "http");
        hpackLiteral(block, ":authority", "127.0.0.1");
        return block.toByteArray();
    }

    private static byte[] frame(int type, int flags, int streamId, byte[] payload) {
        byte[] out = new byte[9 + payload.length];
        out[0] = (byte) ((payload.length >>> 16) & 0xff);
        out[1] = (byte) ((payload.length >>> 8) & 0xff);
        out[2] = (byte) (payload.length & 0xff);
        out[3] = (byte) type;
        out[4] = (byte) flags;
        out[5] = (byte) ((streamId >>> 24) & 0x7f);
        out[6] = (byte) ((streamId >>> 16) & 0xff);
        out[7] = (byte) ((streamId >>> 8) & 0xff);
        out[8] = (byte) (streamId & 0xff);
        System.arraycopy(payload, 0, out, 9, payload.length);
        return out;
    }

    private static void hpackLiteral(ByteArrayOutputStream out, String name, String value) {
        byte[] n = name.getBytes(StandardCharsets.ISO_8859_1);
        byte[] v = value.getBytes(StandardCharsets.ISO_8859_1);
        out.write(0x00);
        out.write(n.length);
        out.write(n, 0, n.length);
        out.write(v.length);
        out.write(v, 0, v.length);
    }

    private static byte[] readExactly(InputStream in, int count) throws IOException {
        byte[] out = new byte[count];
        int filled = 0;
        while (filled < count) {
            int n = in.read(out, filled, count - filled);
            if (n < 0) {
                return null;
            }
            filled += n;
        }
        return out;
    }
}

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
package com.codename1.backend;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.Socket;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Pool mode with 4 workers: request bodies that arrive slowly wait in the
/// reactor between packets, never on a worker, and still reach the handler
/// byte for byte.
class PooledSlowClientTest {
    private static HttpServer server;
    private static int port;
    private static final byte[] BIG = new byte[6 * 1024 * 1024];
    private static java.io.File bigFile;

    @BeforeAll
    static void startServer() throws Exception {
        new Random(42).nextBytes(BIG);
        bigFile = java.io.File.createTempFile("pooled-download", ".bin");
        bigFile.deleteOnExit();
        java.io.FileOutputStream file = new java.io.FileOutputStream(bigFile);
        try {
            file.write(BIG);
        } finally {
            file.close();
        }
        server = HttpServer.start("127.0.0.1", 0, 64, 4, new HttpServer.Handler() {
            public HttpServer.Response handle(HttpServer.Request request) {
                if ("/big".equals(request.getTarget())) {
                    return new HttpServer.Response(200, "application/octet-stream", BIG);
                }
                if ("/flushstream".equals(request.getTarget())) {
                    return HttpServer.Response.stream(200, "application/octet-stream", output -> {
                        for (int at = 0 ; at < BIG.length ; at += 10000) {
                            output.write(BIG, at, Math.min(10000, BIG.length - at));
                            if (at % 100000 == 0) {
                                output.flush();
                            }
                        }
                        output.flush();
                    });
                }
                if ("/bigstream".equals(request.getTarget())) {
                    return HttpServer.Response.stream(200, "application/octet-stream", output -> {
                        for (int at = 0 ; at < BIG.length ; at += 10000) {
                            output.write(BIG, at, Math.min(10000, BIG.length - at));
                        }
                        // Writers close their stream (a ZIP writer in try-with-
                        // resources does); that must not discard the spooled body.
                        output.close();
                    });
                }
                if ("/bigfile".equals(request.getTarget())) {
                    int fd = FileIo.openRead(bigFile.getAbsolutePath());
                    return HttpServer.Response.file(200, "application/octet-stream", fd, 0,
                            BIG.length, null);
                }
                if (!"POST".equals(request.getMethod())) {
                    return HttpServer.Response.text(200, "ok");
                }
                try {
                    InputStream in = request.getBodyStream();
                    MessageDigest digest = MessageDigest.getInstance("SHA-256");
                    byte[] buffer = new byte[8192];
                    long length = 0;
                    if (in != null) {
                        int n;
                        while ((n = in.read(buffer)) > 0) {
                            digest.update(buffer, 0, n);
                            length += n;
                        }
                    }
                    return HttpServer.Response.text(200, length + ":" + hex(digest.digest()));
                } catch (Exception err) {
                    return HttpServer.Response.text(500, String.valueOf(err));
                }
            }
        }, null, null);
        port = server.getPort();
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            server.stop(2000);
        }
    }

    static String hex(byte[] data) {
        StringBuilder out = new StringBuilder();
        for (int iter = 0 ; iter < data.length ; iter++) {
            out.append(Integer.toHexString((data[iter] & 0xff) | 0x100).substring(1));
        }
        return out.toString();
    }

    static String expected(byte[] body) throws Exception {
        return body.length + ":" + hex(MessageDigest.getInstance("SHA-256").digest(body));
    }

    static long uploadBudgetInUse() throws Exception {
        Field field = HttpServer.class.getDeclaredField("http1UploadBytes");
        field.setAccessible(true);
        return ((AtomicLong) field.get(null)).get();
    }

    /// One slow client: the head, then the body in `pieces` writes with a pause
    /// after each, optionally chunked, optionally waiting for 100 Continue.
    static final class SlowUpload extends Thread {
        final byte[] body;
        final boolean chunked;
        final boolean expect;
        final String type;
        final int pieces;
        final long pauseMillis;
        volatile String result;
        volatile Throwable failure;

        SlowUpload(int size, boolean chunked, boolean expect, String type, int pieces,
                long pauseMillis, long seed) {
            this.body = new byte[size];
            new Random(seed).nextBytes(body);
            if (type.startsWith("text/")) {
                for (int iter = 0 ; iter < body.length ; iter++) {
                    body[iter] = (byte) ('a' + (body[iter] & 15));
                }
            }
            this.chunked = chunked;
            this.expect = expect;
            this.type = type;
            this.pieces = pieces;
            this.pauseMillis = pauseMillis;
            setDaemon(true);
        }

        public void run() {
            Socket socket = null;
            try {
                socket = new Socket("127.0.0.1", port);
                socket.setSoTimeout(30000);
                OutputStream out = socket.getOutputStream();
                InputStream in = socket.getInputStream();
                String head = "POST /upload HTTP/1.1\r\nHost: x\r\nContent-Type: " + type + "\r\n"
                        + (chunked ? "Transfer-Encoding: chunked\r\n"
                                   : "Content-Length: " + body.length + "\r\n")
                        + (expect ? "Expect: 100-continue\r\n" : "") + "\r\n";
                out.write(head.getBytes("ISO-8859-1"));
                out.flush();
                if (expect) {
                    String interim = readHead(in);
                    if (!interim.startsWith("HTTP/1.1 100")) {
                        throw new IOException("expected 100 Continue, got " + interim);
                    }
                }
                int step = (body.length + pieces - 1) / pieces;
                for (int at = 0 ; at < body.length ; at += step) {
                    int count = Math.min(step, body.length - at);
                    if (chunked) {
                        // Split the chunk header from its data, and the data
                        // itself, so the scanner sees every boundary mid-read.
                        out.write((Integer.toHexString(count) + "\r\n").getBytes("ISO-8859-1"));
                        out.flush();
                        Thread.sleep(pauseMillis / 3);
                        out.write(body, at, count / 2);
                        out.flush();
                        Thread.sleep(pauseMillis / 3);
                        out.write(body, at + count / 2, count - count / 2);
                        out.write("\r\n".getBytes("ISO-8859-1"));
                    } else {
                        out.write(body, at, count);
                    }
                    out.flush();
                    Thread.sleep(pauseMillis);
                }
                if (chunked) {
                    out.write("0\r\n".getBytes("ISO-8859-1"));
                    out.flush();
                    Thread.sleep(pauseMillis / 3);
                    out.write("X-Trailer: done\r\n\r\n".getBytes("ISO-8859-1"));
                    out.flush();
                }
                String response = readHead(in);
                if (!response.startsWith("HTTP/1.1 200")) {
                    throw new IOException("upload answered " + response);
                }
                int length = Integer.parseInt(header(response, "content-length"));
                byte[] content = new byte[length];
                int at = 0;
                while (at < length) {
                    int n = in.read(content, at, length - at);
                    if (n <= 0) {
                        throw new IOException("short response");
                    }
                    at += n;
                }
                result = new String(content, "ISO-8859-1");
            } catch (Throwable err) {
                failure = err;
            } finally {
                if (socket != null) {
                    try {
                        socket.close();
                    } catch (IOException ignored) {
                    }
                }
            }
        }
    }

    static String readHead(InputStream in) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int matched = 0;
        while (matched < 4) {
            int b = in.read();
            if (b < 0) {
                throw new IOException("closed after " + head);
            }
            head.write(b);
            matched = (b == '\r' || b == '\n') ? (b == "\r\n\r\n".charAt(matched) ? matched + 1 : 0) : 0;
        }
        return head.toString("ISO-8859-1");
    }

    static String header(String head, String name) {
        String[] lines = head.split("\r\n");
        for (int iter = 1 ; iter < lines.length ; iter++) {
            int colon = lines[iter].indexOf(':');
            if (colon > 0 && lines[iter].substring(0, colon).trim().equalsIgnoreCase(name)) {
                return lines[iter].substring(colon + 1).trim();
            }
        }
        return null;
    }

    static long timedGet() throws Exception {
        long start = System.currentTimeMillis();
        Socket socket = new Socket("127.0.0.1", port);
        socket.setSoTimeout(10000);
        try {
            socket.getOutputStream().write("GET /ping HTTP/1.1\r\nHost: x\r\n\r\n".getBytes("ISO-8859-1"));
            socket.getOutputStream().flush();
            String head = readHead(socket.getInputStream());
            assertTrue(head.startsWith("HTTP/1.1 200"), head);
        } finally {
            socket.close();
        }
        return System.currentTimeMillis() - start;
    }

    @Test
    @DisplayName("12 slow uploads on 4 workers: every body intact, GETs served throughout")
    void slowUploadsDoNotHoldWorkers() throws Exception {
        List uploads = new ArrayList();
        String[] types = {"application/octet-stream", "text/plain"};
        int[] sizes = {300, 64 * 1024, 1536 * 1024};
        long seed = 1;
        for (int iter = 0 ; iter < 12 ; iter++) {
            boolean chunked = (iter & 1) == 1;
            boolean expect = (iter & 2) == 2;
            uploads.add(new SlowUpload(sizes[iter % 3], chunked, expect, types[(iter / 3) & 1],
                    6, 250, seed++));
        }
        for (int iter = 0 ; iter < uploads.size() ; iter++) {
            ((Thread) uploads.get(iter)).start();
        }
        Thread.sleep(300);
        long worst = 0;
        boolean anyAlive = true;
        int probes = 0;
        while (anyAlive) {
            worst = Math.max(worst, timedGet());
            probes++;
            Thread.sleep(100);
            anyAlive = false;
            for (int iter = 0 ; iter < uploads.size() ; iter++) {
                anyAlive |= ((Thread) uploads.get(iter)).isAlive();
            }
        }
        for (int iter = 0 ; iter < uploads.size() ; iter++) {
            SlowUpload upload = (SlowUpload) uploads.get(iter);
            upload.join(30000);
            if (upload.failure != null) {
                throw new AssertionError("upload " + iter + " (chunked=" + upload.chunked
                        + " expect=" + upload.expect + " size=" + upload.body.length + ")",
                        upload.failure);
            }
            assertEquals(expected(upload.body), upload.result, "upload " + iter + " body");
        }
        assertTrue(probes > 5, "probes " + probes);
        assertTrue(worst < 1000, "a GET waited " + worst + "ms behind slow uploads");
        Thread.sleep(200);
        assertEquals(0, uploadBudgetInUse(), "upload budget still charged after the uploads");
    }

    @Test
    @DisplayName("a client that leaves mid-body releases its budget")
    void abandonedUploadReleasesBudget() throws Exception {
        List held = new ArrayList();
        for (int iter = 0 ; iter < 8 ; iter++) {
            Socket socket = new Socket("127.0.0.1", port);
            OutputStream out = socket.getOutputStream();
            out.write(("POST /upload HTTP/1.1\r\nHost: x\r\nContent-Type: application/octet-stream\r\n"
                    + "Content-Length: 4000000\r\n\r\n").getBytes("ISO-8859-1"));
            out.write(new byte[200000]);
            out.flush();
            held.add(socket);
        }
        Thread.sleep(300);
        assertTrue(timedGet() < 1000, "GET behind 8 stalled uploads");
        assertTrue(uploadBudgetInUse() > 0, "the stalled bodies should be charged");
        for (int iter = 0 ; iter < held.size() ; iter++) {
            ((Socket) held.get(iter)).close();
        }
        long deadline = System.currentTimeMillis() + 5000;
        while (uploadBudgetInUse() != 0 && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        assertEquals(0, uploadBudgetInUse(), "budget not released after the clients left");
    }

    @Test
    @DisplayName("40 clients that sent only \"P\" do not hold workers (HTTP/2 preface detection)")
    void prefaceDetectionParks() throws Exception {
        List held = new ArrayList();
        try {
            for (int iter = 0 ; iter < 40 ; iter++) {
                Socket socket = new Socket("127.0.0.1", port);
                socket.getOutputStream().write('P');
                socket.getOutputStream().flush();
                held.add(socket);
            }
            Thread.sleep(300);
            long took = timedGet();
            assertTrue(took < 1000, "a GET waited " + took + "ms behind 40 one-byte clients");
            Socket resumed = (Socket) held.get(0);
            resumed.setSoTimeout(5000);
            resumed.getOutputStream().write("OST /x HTTP/1.1\r\nHost: x\r\nContent-Length: 3\r\n\r\nabc"
                    .getBytes("ISO-8859-1"));
            resumed.getOutputStream().flush();
            String head = readHead(resumed.getInputStream());
            assertTrue(head.startsWith("HTTP/1.1 200"), "resumed POST: " + head);
        } finally {
            for (int iter = 0 ; iter < held.size() ; iter++) {
                ((Socket) held.get(iter)).close();
            }
        }
    }
    @Test
    @DisplayName("16 clients reading 6MB downloads slowly on 4 workers: GETs served, bodies intact, keep-alive reused")
    void slowDownloadsDoNotHoldWorkers() throws Exception {
        final List clients = new ArrayList();
        final String want = hex(MessageDigest.getInstance("SHA-256").digest(BIG));
        for (int iter = 0 ; iter < 16 ; iter++) {
            final String path = (iter & 1) == 0 ? "/big" : "/bigfile";
            final String[] outcome = new String[1];
            Thread client = new Thread() {
                public void run() {
                    try {
                        Socket socket = new Socket("127.0.0.1", port);
                        socket.setReceiveBufferSize(16 * 1024);
                        socket.setSoTimeout(30000);
                        try {
                            OutputStream out = socket.getOutputStream();
                            InputStream in = socket.getInputStream();
                            out.write(("GET " + path + " HTTP/1.1\r\nHost: x\r\n\r\n").getBytes("ISO-8859-1"));
                            out.flush();
                            String head = readHead(in);
                            int length = Integer.parseInt(header(head, "content-length"));
                            MessageDigest digest = MessageDigest.getInstance("SHA-256");
                            byte[] buffer = new byte[64 * 1024];
                            int got = 0;
                            long slowUntil = System.currentTimeMillis() + 2000;
                            while (got < length) {
                                int n = in.read(buffer, 0, Math.min(buffer.length, length - got));
                                if (n <= 0) {
                                    throw new IOException("closed at " + got);
                                }
                                digest.update(buffer, 0, n);
                                got += n;
                                if (System.currentTimeMillis() < slowUntil) {
                                    Thread.sleep(100);     // a slow link for the first 2s
                                }
                            }
                            String body = hex(digest.digest());
                            // The same connection serves the next request.
                            out.write("GET /ping HTTP/1.1\r\nHost: x\r\n\r\n".getBytes("ISO-8859-1"));
                            out.flush();
                            String again = readHead(in);
                            outcome[0] = body + (again.startsWith("HTTP/1.1 200") ? "" : " keepalive:" + again);
                        } finally {
                            socket.close();
                        }
                    } catch (Throwable err) {
                        outcome[0] = "failed: " + err;
                    }
                }
                public String toString() {
                    return outcome[0];
                }
            };
            client.setDaemon(true);
            clients.add(client);
            client.start();
        }
        Thread.sleep(400);
        long worst = 0;
        for (int probe = 0 ; probe < 10 ; probe++) {
            worst = Math.max(worst, timedGet());
            Thread.sleep(100);
        }
        for (int iter = 0 ; iter < clients.size() ; iter++) {
            Thread client = (Thread) clients.get(iter);
            client.join(60000);
            assertEquals(want, client.toString(), "download " + iter);
        }
        assertTrue(worst < 1000, "a GET waited " + worst + "ms behind slow downloads");
    }
    /// Reads one response slowly for the first 2s; Content-Length or chunked.
    static String slowDownload(String path) {
        try {
            Socket socket = new Socket("127.0.0.1", port);
            socket.setReceiveBufferSize(16 * 1024);
            socket.setSoTimeout(30000);
            try {
                OutputStream out = socket.getOutputStream();
                InputStream in = new java.io.BufferedInputStream(socket.getInputStream());
                out.write(("GET " + path + " HTTP/1.1\r\nHost: x\r\n\r\n").getBytes("ISO-8859-1"));
                out.flush();
                String head = readHead(in);
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                long slowUntil = System.currentTimeMillis() + 2000;
                String length = header(head, "content-length");
                if (length != null) {
                    copySlowly(in, digest, Integer.parseInt(length.trim()), slowUntil);
                } else {
                    for (;;) {
                        String size = readLine(in);
                        int n = Integer.parseInt(size.trim(), 16);
                        if (n == 0) {
                            readLine(in);
                            break;
                        }
                        copySlowly(in, digest, n, slowUntil);
                        readLine(in);
                    }
                }
                return hex(digest.digest());
            } finally {
                socket.close();
            }
        } catch (Throwable err) {
            return "failed: " + err;
        }
    }

    static void copySlowly(InputStream in, MessageDigest digest, int length, long slowUntil)
            throws Exception {
        byte[] buffer = new byte[64 * 1024];
        int got = 0;
        while (got < length) {
            int n = in.read(buffer, 0, Math.min(buffer.length, length - got));
            if (n <= 0) {
                throw new IOException("closed at " + got);
            }
            digest.update(buffer, 0, n);
            got += n;
            if (System.currentTimeMillis() < slowUntil) {
                Thread.sleep(100);
            }
        }
    }

    static String readLine(InputStream in) throws IOException {
        StringBuilder line = new StringBuilder();
        int c;
        while ((c = in.read()) >= 0 && c != '\n') {
            if (c != '\r') {
                line.append((char) c);
            }
        }
        return line.toString();
    }

    static Thread[] startDownloads(final String path, int count, final String[] results) {
        Thread[] threads = new Thread[count];
        for (int iter = 0 ; iter < count ; iter++) {
            final int slot = iter;
            threads[iter] = new Thread(() -> results[slot] = slowDownload(path));
            threads[iter].setDaemon(true);
            threads[iter].start();
        }
        return threads;
    }

    @Test
    @DisplayName("16 slow readers of a 6MB streamed (BodyWriter) response on 4 workers: GETs served, bodies intact")
    void slowStreamedDownloadsDoNotHoldWorkers() throws Exception {
        String want = hex(MessageDigest.getInstance("SHA-256").digest(BIG));
        String[] spooled = new String[8];
        String[] live = new String[8];
        Thread[] a = startDownloads("/bigstream", 8, spooled);
        Thread[] b = startDownloads("/flushstream", 8, live);
        Thread.sleep(400);
        long worst = 0;
        for (int probe = 0 ; probe < 10 ; probe++) {
            worst = Math.max(worst, timedGet());
            Thread.sleep(100);
        }
        for (int iter = 0 ; iter < 8 ; iter++) {
            a[iter].join(60000);
            b[iter].join(60000);
            assertEquals(want, spooled[iter], "spooled download " + iter);
            assertEquals(want, live[iter], "flushed (live) download " + iter);
        }
        assertTrue(worst < 1000, "a GET waited " + worst + "ms behind slow streamed downloads");
    }

    @Test
    @DisplayName("A stream past the spool cap falls back to direct chunked writing, intact")
    void streamPastSpoolCapIsIntact() throws Exception {
        long saved = HttpServer.streamSpoolBytes;
        HttpServer.streamSpoolBytes = 1024 * 1024;
        try {
            String want = hex(MessageDigest.getInstance("SHA-256").digest(BIG));
            String[] results = new String[2];
            Thread[] threads = startDownloads("/bigstream", 2, results);
            for (int iter = 0 ; iter < threads.length ; iter++) {
                threads[iter].join(60000);
                assertEquals(want, results[iter], "download " + iter);
            }
        } finally {
            HttpServer.streamSpoolBytes = saved;
        }
    }
}

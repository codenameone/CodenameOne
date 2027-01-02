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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// An answer given before the request was read whole reaches the client, and the
/// connection it waited on does not stay.
class EarlyAnswerTest {
    private static final String TOO_LARGE = "POST /x HTTP/1.1\r\nHost: h\r\n"
            + "Content-Type: application/json\r\nContent-Length: 900000000\r\n\r\n";
    private static HttpServer server;

    @BeforeAll
    static void startServer() throws Exception {
        server = start();
    }

    private static HttpServer start() throws IOException {
        return HttpServer.start("127.0.0.1", 0, 64, 4, new HttpServer.Handler() {
            @Override
            public HttpServer.Response handle(HttpServer.Request request) {
                return HttpServer.Response.text(200, "ok");
            }
        }, null, new HttpServer.WebSocketRoutes() {
            @Override
            public void register(HttpServer.WebSocketRegistry registry) {
                registry.route("/socket", new WebSocket() {
                    // No handshake of these tests gets as far as any of them.
                    @Override
                    public void onOpen(WebSocketSession session) {
                    }

                    @Override
                    public void onText(WebSocketSession session, String message) {
                    }

                    @Override
                    public void onBinary(WebSocketSession session, byte[] message, int offset, int length) {
                    }
                });
            }
        });
    }

    @AfterAll
    static void stopServer() {
        server.stop(1000);
    }

    private static Socket send(HttpServer to, String head) throws IOException {
        Socket socket = new Socket("127.0.0.1", to.getPort());
        socket.setSoTimeout(10000);
        socket.getOutputStream().write(head.getBytes(StandardCharsets.US_ASCII));
        return socket;
    }

    private static BufferedReader reader(Socket socket) throws IOException {
        return new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
    }

    private static void awaitOpen(HttpServer of, int count, long millis) throws InterruptedException {
        long until = System.currentTimeMillis() + millis;
        while (of.getOpenConnections() != count && System.currentTimeMillis() < until) {
            Thread.sleep(20);
        }
        assertEquals(count, of.getOpenConnections());
    }

    @Test
    @DisplayName("a 413 is read by a client that is still sending")
    void refusedUploadReadsItsAnswer() throws Exception {
        byte[] part = new byte[400000];
        for (int attempt = 0 ; attempt < 50 ; attempt++) {
            try (Socket socket = send(server, TOO_LARGE)) {
                Thread.sleep(2);        // the 413 is out: these bytes met a closed socket
                OutputStream out = socket.getOutputStream();
                out.write(part);
                assertEquals("HTTP/1.1 413 Content Too Large", reader(socket).readLine(),
                        "attempt " + attempt);
            }
        }
        awaitOpen(server, 0, 3000);
    }

    @Test
    @DisplayName("a refused websocket handshake is read by a client that is still sending")
    void refusedHandshakeReadsItsAnswer() throws Exception {
        String head = "GET /socket HTTP/1.1\r\nHost: h\r\nConnection: Upgrade\r\n"
                + "Upgrade: websocket\r\nSec-WebSocket-Version: 7\r\n\r\n";
        for (int attempt = 0 ; attempt < 20 ; attempt++) {
            try (Socket socket = send(server, head)) {
                Thread.sleep(2);
                socket.getOutputStream().write(new byte[100000]);
                assertEquals("HTTP/1.1 426 Upgrade Required", reader(socket).readLine(),
                        "attempt " + attempt);
            }
        }
    }

    @Test
    @DisplayName("a client that never closes is closed, and the answer ends at once")
    void aSilentClientIsClosed() throws Exception {
        HttpServer own = start();
        try (Socket socket = send(own, TOO_LARGE)) {
            long asked = System.currentTimeMillis();
            BufferedReader in = reader(socket);
            String line = in.readLine();
            assertEquals("HTTP/1.1 413 Content Too Large", line);
            while (line != null) {
                line = in.readLine();
            }
            assertNull(line);
            assertTrue(System.currentTimeMillis() - asked < LingeringClose.IDLE_MILLIS - 1000,
                    "the end of the answer does not wait for the client");
            assertEquals(1, own.getOpenConnections());
            awaitOpen(own, 0, LingeringClose.IDLE_MILLIS + 3000);
        } finally {
            own.stop(1000);
        }
    }

    @Test
    @DisplayName("stop() closes what is waiting for its client")
    void stopClosesThem() throws Exception {
        HttpServer own = start();
        try (Socket socket = send(own, TOO_LARGE)) {
            assertEquals("HTTP/1.1 413 Content Too Large", reader(socket).readLine());
            own.stop(1000);
            awaitOpen(own, 0, 1000);
        }
    }
}

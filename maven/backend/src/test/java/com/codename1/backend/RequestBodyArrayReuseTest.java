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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

/// A connection copies a body into the array of its previous request when the
/// lengths match, and that is only sound for an array no handler was given. A
/// handler that keeps what getBodyBytes() answered -- a webhook queueing its
/// payload -- must find the first body in it after the second request arrived.
class RequestBodyArrayReuseTest {
    private Backend backend;
    private final List kept = new ArrayList();

    @AfterEach
    void stop() {
        if (backend != null) {
            backend.stop();
        }
    }

    private int start() throws Exception {
        int port;
        ServerSocket probe = new ServerSocket(0);
        try {
            port = probe.getLocalPort();
        } finally {
            probe.close();
        }
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        backend = Backend.builder(Config.of(settings, "test")).quiet()
                .handler(new HttpServer.Handler() {
                    public HttpServer.Response handle(HttpServer.Request request) {
                        synchronized (kept) {
                            kept.add(request.getTarget().startsWith("/borrow")
                                    ? request.borrowBodyBytes() : request.getBodyBytes());
                        }
                        return HttpServer.Response.text(200, "ok");
                    }
                }).start();
        return port;
    }

    /// Two POSTs of one length on one keep-alive connection; answers the arrays
    /// the handler was given.
    private byte[][] twoPosts(String path, String contentType) throws Exception {
        int port = start();
        Socket socket = new Socket("127.0.0.1", port);
        try {
            socket.setSoTimeout(10000);
            post(socket, path, contentType, "{\"order\":\"first-body\"}");
            post(socket, path, contentType, "{\"order\":\"other-body\"}");
        } finally {
            socket.close();
        }
        synchronized (kept) {
            assertEquals(2, kept.size());
            return new byte[][] {(byte[]) kept.get(0), (byte[]) kept.get(1)};
        }
    }

    private static void post(Socket socket, String path, String contentType, String body)
            throws Exception {
        byte[] payload = body.getBytes("UTF-8");
        OutputStream out = socket.getOutputStream();
        out.write(("POST " + path + " HTTP/1.1\r\nHost: localhost\r\nContent-Type: " + contentType
                + "\r\nContent-Length: " + payload.length + "\r\n\r\n").getBytes("UTF-8"));
        out.write(payload);
        out.flush();
        // The whole answer, so the next request is not pipelined behind this one:
        // "ok" is the last two bytes of it.
        InputStream in = socket.getInputStream();
        int before = 0;
        for (;;) {
            int value = in.read();
            if (value < 0) {
                throw new java.io.EOFException("closed before the response ended");
            }
            if (before == 'o' && value == 'k') {
                return;
            }
            before = value;
        }
    }

    @Test
    void aTextBodyAHandlerKeptIsNotOverwrittenByTheNextRequest() throws Exception {
        byte[][] seen = twoPosts("/keep", "application/json");
        assertNotSame(seen[0], seen[1]);
        assertEquals("{\"order\":\"first-body\"}", new String(seen[0], "UTF-8"));
        assertEquals("{\"order\":\"other-body\"}", new String(seen[1], "UTF-8"));
    }

    @Test
    void aBinaryBodyAHandlerKeptIsNotOverwrittenByTheNextRequest() throws Exception {
        byte[][] seen = twoPosts("/keep", "application/octet-stream");
        assertNotSame(seen[0], seen[1]);
        assertEquals("{\"order\":\"first-body\"}", new String(seen[0], "UTF-8"));
        assertEquals("{\"order\":\"other-body\"}", new String(seen[1], "UTF-8"));
    }

    /// What the reuse is for: the generated router's codec borrows the array and
    /// keeps nothing, so the second body of one length arrives in the same one.
    @Test
    void aBorrowedBodyArrayIsTheNextRequestsOfTheSameLength() throws Exception {
        byte[][] seen = twoPosts("/borrow", "application/json");
        assertSame(seen[0], seen[1]);
        assertEquals("{\"order\":\"other-body\"}", new String(seen[1], "UTF-8"));
    }
}

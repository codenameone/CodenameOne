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
package com.codename1.backend.mail;

import com.codename1.backend.Config;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/// A one-connection fake mail server playing a transcript: `S:` lines are
/// sent (with CR LF), `C:` lines must be what the client sends next.
final class ScriptedMailServer implements AutoCloseable {
    private final ServerSocket server;
    private final Thread thread;
    private volatile Throwable failure;
    private final java.util.concurrent.atomic.AtomicInteger step = new java.util.concurrent.atomic.AtomicInteger();

    ScriptedMailServer(final String... script) throws Exception {
        server = new ServerSocket(0);
        thread = new Thread(() -> {
            try (Socket s = server.accept()) {
                s.setSoTimeout(10000);
                InputStream in = s.getInputStream();
                OutputStream out = s.getOutputStream();
                for (String line : script) {
                    if (line.startsWith("S: ")) {
                        out.write((line.substring(3) + "\r\n").getBytes(StandardCharsets.UTF_8));
                        out.flush();
                    } else {
                        String want = line.substring(3);
                        String got = readLine(in);
                        if (!want.equals(got)) {
                            throw new AssertionError("expected client to send [" + want
                                    + "] but got [" + got + "]");
                        }
                    }
                    step.incrementAndGet();
                }
            } catch (Throwable t) {
                failure = t;
            }
        });
        thread.setDaemon(true);
        thread.start();
    }

    private static String readLine(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != '\n') {
            if (c < 0) {
                return null;
            }
            if (c != '\r') {
                b.write(c);
            }
        }
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    int port() {
        return server.getLocalPort();
    }

    Config config(String protocol, boolean allowInsecure) {
        return config(protocol, allowInsecure, 0);
    }

    /// As above, with `cn1.mail.store.maxMessageSize` when `maxMessageSize` is positive.
    Config config(String protocol, boolean allowInsecure, int maxMessageSize) {
        Properties p = new Properties();
        if (maxMessageSize > 0) {
            p.setProperty("cn1.mail.store.maxMessageSize", String.valueOf(maxMessageSize));
        }
        p.setProperty("cn1.mail.store.protocol", protocol);
        p.setProperty("cn1.mail.store.host", "127.0.0.1");
        p.setProperty("cn1.mail.store.port", String.valueOf(port()));
        p.setProperty("cn1.mail.store.security", "none");
        p.setProperty("cn1.mail.store.username", "bob");
        p.setProperty("cn1.mail.store.password", "s3cret");
        p.setProperty("cn1.mail.store.allowInsecureAuth", String.valueOf(allowInsecure));
        return Config.of(p, "test");
    }

    /// Waits for the transcript to end and rethrows what went wrong in it.
    void verify(int expectedSteps) throws Throwable {
        thread.join(10000);
        if (failure != null) {
            throw failure;
        }
        if (step.get() != expectedSteps) {
            throw new AssertionError("transcript stopped at step " + step + " of "
                    + expectedSteps);
        }
    }

    @Override
    public void close() throws Exception {
        server.close();
    }
}

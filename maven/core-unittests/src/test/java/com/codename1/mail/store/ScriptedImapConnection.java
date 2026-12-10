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
package com.codename1.mail.store;

import com.codename1.io.StreamConnection;
import com.codename1.mail.MailServerSettings;
import com.codename1.mail.StreamConnector;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// An IMAP server in memory: each line the client writes must equal the next
/// expected line, and the reply scripted for it is then queued for reading.
public final class ScriptedImapConnection implements StreamConnection, StreamConnector {
    private final String[] script;
    private int next;
    private final StringBuilder pending = new StringBuilder();
    private final ByteArrayOutputStream lineBuf = new ByteArrayOutputStream();
    private final List<String> mismatches = new ArrayList<String>();
    private int readTimeout = -1;
    private boolean closed;

    /// `greeting`, then pairs of an expected client line and the reply to it
    /// (CR LF separated lines, or "" for none).
    public ScriptedImapConnection(String greeting, String... script) {
        this.script = script;
        pending.append(greeting).append("\r\n");
    }

    public MailServerSettings settings() {
        return new MailServerSettings("imap.example.com", this)
                .setSecurity(MailServerSettings.Security.NONE)
                .setAllowInsecureAuth(true)
                .setCredentials("u", "p");
    }

    @Override
    public StreamConnection connect(String host, int port, int connectTimeoutMillis) {
        return this;
    }

    /// Queues a reply nobody asked for, as a server does during IDLE.
    synchronized void push(String reply) {
        pending.append(reply).append("\r\n");
        notifyAll();
    }

    public synchronized List<String> mismatches() {
        if (next < script.length) {
            mismatches.add("unused script from: " + script[next]);
        }
        return mismatches;
    }

    synchronized int getReadTimeout() {
        return readTimeout;
    }

    @Override
    public synchronized int read(byte[] buffer, int offset, int length) throws IOException {
        long until = System.currentTimeMillis() + 5000;
        while (pending.length() == 0 && !closed) {
            long left = until - System.currentTimeMillis();
            if (left <= 0) {
                throw new IOException("scripted server has nothing more to say");
            }
            try {
                wait(left);
            } catch (InterruptedException err) {
                throw new IOException("interrupted");
            }
        }
        if (closed) {
            return -1;
        }
        int n = 0;
        while (n < length && pending.length() > 0) {
            buffer[offset + n++] = (byte) pending.charAt(0);
            pending.deleteCharAt(0);
        }
        return n;
    }

    @Override
    public synchronized void write(byte[] buffer, int offset, int length) {
        for (int i = offset; i < offset + length; i++) {
            lineBuf.write(buffer[i]);
            int size = lineBuf.size();
            byte[] b = lineBuf.toByteArray();
            if (size >= 2 && b[size - 2] == '\r' && b[size - 1] == '\n') {
                line(new String(b, 0, size - 2, java.nio.charset.StandardCharsets.ISO_8859_1));
                lineBuf.reset();
            }
        }
        notifyAll();
    }

    private void line(String l) {
        if (next + 1 >= script.length + 1 || next >= script.length) {
            mismatches.add("unexpected: " + l);
            return;
        }
        if (!script[next].equals(l)) {
            mismatches.add("expected <" + script[next] + "> got <" + l + ">");
        }
        String reply = script[next + 1];
        next += 2;
        if (reply.length() > 0) {
            pending.append(reply).append("\r\n");
        }
    }

    @Override
    public void startTls(String host) {
    }

    @Override
    public boolean isSecure() {
        return false;
    }

    @Override
    public synchronized void setReadTimeout(int millis) {
        readTimeout = millis;
    }

    @Override
    public synchronized void close() {
        closed = true;
        notifyAll();
    }
}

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
package com.codename1.mail.store;

import com.codename1.io.ByteSink;
import com.codename1.io.StreamConnection;
import com.codename1.mail.MailServerSettings;
import com.codename1.mail.MailAuthenticationException;
import com.codename1.mail.MailException;
import com.codename1.impl.backend.WireBuffer;
import java.io.IOException;

/// What POP3 and IMAP share: the settings, the socket, CR LF lines, the
/// STARTTLS upgrade and the refusal to sign in over a connection that is not
/// encrypted.
@com.codename1.impl.SharedWithBackend
abstract class StoreConnection {
    final StreamConnection tcp;
    WireBuffer wire;
    final String host;
    final boolean allowInsecureAuth;
    final int maxMessageSize;
    boolean closed;

    StoreConnection(StreamConnection tcp, String host, boolean allowInsecureAuth,
            int maxMessageSize) {
        this.tcp = tcp;
        this.wire = new WireBuffer(tcp);
        this.host = host;
        this.allowInsecureAuth = allowInsecureAuth;
        this.maxMessageSize = maxMessageSize;
    }

    /// Opens the connection the settings describe, encrypted from the start
    /// when they ask for [MailServerSettings.Security#TLS].
    static StreamConnection connect(MailServerSettings settings, int port) throws IOException {
        StreamConnection tcp = settings.getConnector().connect(settings.getHost(), port,
                settings.getConnectTimeout());
        try {
            if (settings.getReadTimeout() > 0) {
                tcp.setReadTimeout(settings.getReadTimeout());
            }
            if (settings.getSecurity() == MailServerSettings.Security.TLS) {
                tcp.startTls(settings.getHost());
            }
            return tcp;
        } catch (IOException err) {
            tcp.close();
            throw err;
        }
    }

    final void upgrade() throws IOException {
        if (wire.hasBuffered()) {
            throw new MailException("The mail server sent data after agreeing to STARTTLS "
                    + "and before the handshake; that is a response injected in the clear, "
                    + "and the connection was dropped");
        }
        tcp.startTls(host);
        wire = new WireBuffer(tcp);
    }

    /// Refuses to send credentials in the clear unless configured to.
    final void checkAuthAllowed() throws IOException {
        if (!tcp.isSecure() && !allowInsecureAuth) {
            throw new MailAuthenticationException("The connection to the mail server is not "
                    + "encrypted, and credentials are not sent over one that is not. Use TLS or "
                    + "STARTTLS, or allow insecure authentication explicitly", 0);
        }
    }

    final void command(String line) throws IOException {
        wire.writeBytes(WireBuffer.utf8(line));
        wire.writeByte('\r');
        wire.writeByte('\n');
        wire.flush();
    }

    /// Writes `data` as it is, as a literal is sent.
    final void writeRaw(byte[] data) throws IOException {
        wire.writeBytes(data);
        wire.flush();
    }

    final String readLine() throws IOException {
        return wire.readLine();
    }

    /// Reads one line as bytes, without its CR LF, into `out` (emptied first).
    final void readRawLine(ByteSink out) throws IOException {
        out.reset();
        boolean cr = false;
        while (true) {
            int b = wire.read();
            if (b == '\n') {
                return;
            }
            if (cr) {
                out.put('\r');
            }
            cr = b == '\r';
            if (cr) {
                continue;
            }
            if (out.length() > maxMessageSize) {
                throw new MailException("A line from the mail server is longer than "
                        + "the maximum message size");
            }
            out.put(b);
        }
    }

    /// Server text quoted in an exception, capped so it cannot fill a log.
    static String quote(String text) {
        return text.length() > 200 ? text.substring(0, 200) : text;
    }

    final void closeSocket() {
        closed = true;
        tcp.close();
    }
}

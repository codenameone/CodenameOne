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
package com.codename1.backend.mail.store;

import com.codename1.backend.ByteSink;
import com.codename1.backend.Config;
import com.codename1.backend.Tcp;
import com.codename1.backend.mail.MailAuthenticationException;
import com.codename1.backend.mail.MailException;
import com.codename1.impl.backend.WireBuffer;
import java.io.IOException;

/// What POP3 and IMAP share: the settings, the socket, CR LF lines, the
/// STARTTLS upgrade and the refusal to sign in over a connection that is not
/// encrypted.
abstract class StoreConnection {
    final Tcp tcp;
    WireBuffer wire;
    final String host;
    final String caFile;
    final boolean allowInsecureAuth;
    final int maxMessageSize;
    boolean closed;

    StoreConnection(Tcp tcp, String host, String caFile, boolean allowInsecureAuth,
            int maxMessageSize) {
        this.tcp = tcp;
        this.wire = new WireBuffer(tcp);
        this.host = host;
        this.caFile = caFile;
        this.allowInsecureAuth = allowInsecureAuth;
        this.maxMessageSize = maxMessageSize;
    }

    /// The `cn1.mail.store.security` setting, checked: `tls`, `starttls` or
    /// `none`.
    static String security(Config config) throws IOException {
        String s = config.get("cn1.mail.store.security", "tls");
        if ("tls".equalsIgnoreCase(s) || "starttls".equalsIgnoreCase(s)
                || "none".equalsIgnoreCase(s)) {
            return s;
        }
        throw new MailException("cn1.mail.store.security=" + s + " is not one of tls, "
                + "starttls and none");
    }

    static String host(Config config) throws IOException {
        String host = config.get("cn1.mail.store.host");
        if (host == null || host.length() == 0) {
            throw new MailException("cn1.mail.store.host is not set");
        }
        return host;
    }

    /// Connects, with TLS from the first byte when `security` is `tls`.
    static Tcp connect(Config config, String host, int port, String security)
            throws IOException {
        Tcp tcp = Tcp.connect(host, port, config.getInt("cn1.mail.store.connectTimeout",
                10000));
        try {
            int read = config.getInt("cn1.mail.store.readTimeout", 60000);
            if (read > 0) {
                tcp.setReadTimeout(read);
            }
            if ("tls".equalsIgnoreCase(security)) {
                secure(tcp, host, config.get("cn1.mail.store.caFile"));
            }
            return tcp;
        } catch (IOException err) {
            tcp.close();
            throw err;
        }
    }

    private static void secure(Tcp tcp, String host, String caFile) throws IOException {
        if (caFile != null) {
            tcp.startTls(host, caFile);
        } else {
            tcp.startTls(host);
        }
    }

    /// Upgrades after the server agreed to STARTTLS / STLS. Bytes already
    /// waiting are a response injected in the clear, and end the session.
    final void upgrade() throws IOException {
        if (wire.hasBuffered()) {
            throw new MailException("The mail server sent data after agreeing to STARTTLS "
                    + "and before the handshake; that is a response injected in the clear, "
                    + "and the connection was dropped");
        }
        secure(tcp, host, caFile);
        wire = new WireBuffer(tcp);
    }

    /// Refuses to send credentials in the clear unless configured to.
    final void checkAuthAllowed() throws IOException {
        if (!tcp.isSecure() && !allowInsecureAuth) {
            throw new MailAuthenticationException("The connection to the mail server is not "
                    + "encrypted, and credentials are not sent over one that is not. Set "
                    + "cn1.mail.store.security to tls or starttls, or "
                    + "cn1.mail.store.allowInsecureAuth=true", 0);
        }
    }

    final void command(String line) throws IOException {
        wire.writeBytes(WireBuffer.utf8(line));
        wire.writeByte('\r');
        wire.writeByte('\n');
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
                        + "cn1.mail.store.maxMessageSize");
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
